# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## What this is

OnAir TV: a minimal IPTV player for Google TV / Android TV, in the spirit of TiviMate. Loads an M3U
playlist (e.g. iptv-org lists), browses channels by group, and plays full-screen with remote-control
zapping. Stack: Kotlin, Jetpack Compose for TV (`androidx.tv:tv-material`), Media3 ExoPlayer
(HLS/DASH/TS), OkHttp, Coil.

## Commands

```bash
./gradlew assembleDebug           # build debug APK
./gradlew installDebug            # build + install on a connected/adb-connected device
./gradlew test                    # run all unit tests (app/src/test)
# --tests needs the concrete task, not the `test` lifecycle task:
./gradlew testDebugUnitTest --tests "dev.onairtv.app.data.M3uParserTest"          # one test class
./gradlew testDebugUnitTest --tests "dev.onairtv.app.data.M3uParserTest.parsesAllChannels"  # one method
```

CI (`.github/workflows/ci.yml`) runs `testDebugUnitTest assembleSideload` on every pull request and on
pushes to `main`. `.github/workflows/release.yml`, run by hand from `main` with a patch/minor/major
choice, raises the latest `vX.Y.Z` tag and publishes a signed APK as a GitHub release with the new tag.
So the version isn't in the code: Gradle reads `VERSION_NAME`, and other builds are `dev`. `assembleRelease`
always gives an unsigned APK: the workflow's `sign` job, the only one with the release key, signs it with
`apksigner` and checks the certificate. Keep Gradle and repo code out of that job.
Its last job has Cloudflare rebuild the website (the `onair-tv-website` repo), which shows the version;
if that fails it only warns, as the release is already out.

**Required before every release:** add the new version to the website's changelog, and merge that to the
website's `main` before running `release.yml`, because the release rebuilds the site. The entry goes at the
top of `src/data/changelog.ts` in the `onair-tv-website` repo (checked out next to this one): the version the
release will get, the date, and what changed in words for people who watch TV with the app, not pull request
titles. Without it the site only links to the version's notes on GitHub.

`.github/workflows/dependencies.yml` sends the libraries in the release APK to GitHub on every push to
`main`, for Dependabot alerts.

There is no emulator/instrumented test suite — only JVM unit tests under `app/src/test`. The pure
pieces (`M3uParser`, `ChannelSearch`, `SavedPlaylists`, `Epg`, `XmltvParser`, and the
`GuideGrid.kt` / `visibleChannels` / `recentChannels` / `zapPosition` / `isHlsUrl` / EPG-formatting helpers pulled out of the screens)
are plain JUnit. `PlaylistRepositoryTest` and
`MainViewModelTest` run under Robolectric (needs the JDK 21 below) with OkHttp's `MockWebServer`
standing in for the playlist host. The ViewModel tests set `Dispatchers.Main` to an
`UnconfinedTestDispatcher` and wait for loads by joining `viewModelScope`'s child jobs, since
`download` runs on the real `Dispatchers.IO`. There is no linter configured (no ktlint/detekt).

To sideload onto a real Google TV: `adb connect <tv-ip>:5555` then `./gradlew installSideload` (see
README for the developer-options / pairing steps). The `sideload` build type is `release` signed with
the debug key: it isn't debuggable, so ART can precompile it. After each install run
`adb shell cmd package compile -m speed -f dev.onairtv.app`, and judge UI smoothness on that, never on a
debug build. An install compiles nothing by itself: Android does it later, when idle, from the APK's
baseline profile. `app/src/main/baseline-prof.txt` adds all of our code to the libraries' own rules.

## Running in the emulator

**JDK:** Build with JDK 21, which the build and the Robolectric tests are verified on. Gradle 9.9.4
itself also starts on Homebrew's default `openjdk` (27), but the tests haven't been run there.
Use Homebrew's `openjdk@21` (installed, not linked). `local.properties` points at the SDK.

```bash
export ANDROID_HOME=~/Library/Android/sdk
export PATH="$ANDROID_HOME/platform-tools:$ANDROID_HOME/emulator:$PATH"
export JAVA_HOME=/opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home

# 1. Start the Google TV AVD (API 36) in the background, wait for full boot
nohup emulator -avd Television_4K > /tmp/onairtv-emulator.log 2>&1 &
adb wait-for-device
until [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = "1" ]; do sleep 5; done

# 2. Build, install, launch (TV apps use the LEANBACK_LAUNCHER category)
./gradlew installDebug
adb shell monkey -p dev.onairtv.app -c android.intent.category.LEANBACK_LAUNCHER 1

# 3. Verify: screenshot + crash log
adb shell input keyevent KEYCODE_WAKEUP   # display sleeps → screencap is all black otherwise
adb exec-out screencap -p > /tmp/onairtv.png
adb logcat -d -b crash | tail
```

- A cold boot of `Television_4K` takes ~8 min, and the first Gradle build takes ~11 min (dependency
  download). Both are much faster afterwards. Keep the emulator running between builds and just re-run step 2.
- A black screenshot usually means the display is asleep, not a crash. Wake it first (see above).
- In the emulator window, the keyboard acts as the remote: arrows = D-pad, Enter = OK, Esc = Back.

**Shutting down gracefully.** Do this instead of killing the process. It lets the emulator save its
`default_boot` snapshot, so the next start is a quick boot rather than an 8-minute cold boot:

```bash
adb emu kill                  # graceful: saves quickboot snapshot, then exits
./gradlew --stop              # optional: stop the Gradle daemon to free memory
```

Avoid `kill -9` on the emulator process. It skips the snapshot save and can corrupt the AVD, which then
forces a cold boot (or a wipe via Device Manager → Wipe Data).

## Architecture

Single-module app (`:app`), no DI framework — one `PlaylistRepository` is instantiated directly by
`MainViewModel`. Data flows one way: `PlaylistRepository` → `MainViewModel` (`StateFlow<PlaylistState>`)
→ `MainActivity`'s `OnAirTvApp` composable, which switches screens based on state.

- **`PlaylistState`** (sealed interface in `MainViewModel.kt`): `NotConfigured` → `Loading` →
  `Ready(channels, groups)` | `Failed(message)`. `MainViewModel` shows the on-disk cached playlist
  immediately, then refreshes from the network in the background, swapping in the fresh list only if
  it differs — this is why the UI can go from `Ready` back to a *different* `Ready` without a `Loading`
  flash in between.
- **`M3uParser`** (`data/M3uParser.kt`) turns raw M3U text into `List<Channel>`. It's a pure function
  with no Android dependencies, and has the most detailed tests. It resolves per-channel
  `User-Agent`/`Referer` from three possible sources, in priority order: `#EXTVLCOPT` lines, `#EXTINF`
  attributes, then Kodi-style `url|User-Agent=...&Referer=...` suffixes on the stream URL itself.
- **`PlaylistRepository`** (`data/PlaylistRepository.kt`) owns both the disk cache (one file per
  playlist, `filesDir/playlists/<sha256(url)>.m3u`) and `SharedPreferences` (saved playlists, current
  playlist URL, last-watched channel URL, favorite channel URLs). It and `Updater` are the only places
  that talk to `OkHttpClient`. On first run after upgrading it migrates the old single
  `playlist_url` + `filesDir/playlist.m3u` into the saved list.
- **Multiple playlists.** Saved playlists are an ordered `List<SavedPlaylist>` (name + URL, keyed by
  URL), stored as `name<TAB>url` lines by `SavedPlaylists` (a pure object, under test).
  `MainViewModel.open(url)` is the single load path (startup, add, switch, retry): it cancels any
  in-flight load, shows the cached copy, then refreshes. Favorites and last-watched are global, not
  per playlist (they're stream URLs). `PlaylistsScreen` switches/adds/removes; each row is a
  `ListItem` plus a `Remove` button reached with ▶.
- **Favorites and search.** Favorites are a `Set` of stream URLs (like last-watched, keyed by URL so
  they survive playlist refreshes), exposed as `MainViewModel.favorites` and toggled by holding OK
  (`ListItem.onLongClick` in the list, key `repeatCount == 1` in the player). `FAVORITES` is a virtual
  group next to `ALL_CHANNELS`. The search query is hoisted into `OnAirTvApp` (so it survives a trip
  into the player) and cleared when the section changes. `SearchScreen` runs `ChannelSearch` (pure,
  under test) off the main thread, over channel names and the guide's programme titles.
- **Side menu.** `SideMenuScaffold` wraps the browsing screens and is a 56 dp strip until focused. It
  slides the screen with `graphicsLayer`, not padding, so opening it doesn't lay the lists out again.
  Each screen attaches `contentFocus` to where ▶ from the menu should land; `menuFocus` is the
  current section's item. Back goes screen → menu → out of the app, through `onBackKey`.
- **Channel names.** `channelLabel` splits trailing `(720p)` / `[Not 24/7]` notes off for badges. It's
  display-only: `Channel.name` stays raw, since the guide lookup and search use it.
- **Navigation is local `Composable` state, not a nav library.** `OnAirTvApp` in `MainActivity.kt` holds
  `showSetup`, `section` (`Search` / `Tv` / `Playlists`), `selectedGroup`, `searchQuery`, and `playback: Playback?` (`Playback` = the current channel list +
  position) as plain `remember`/`rememberSaveable` state, and decides which screen to show with a
  `when`. Going from the channel list into the player passes the *whole visible channel list* plus a
  position, so zapping (▲/▼) moves through that same filtered/group list without re-querying state.
- **`TvPlayer`** (`ui/TvPlayer.kt`) owns the one `ExoPlayer`, its status and tracks, the background
  pause, and error recovery in `onPlayerError`: `recoveryFrom` (`PlaybackRecovery.kt`, pure, under
  test) decides whether to reconnect after a growing delay, retry an extension-less URL as HLS, or
  give up. Live streams rejoin at live after a reconnect or a trip Home. ExoPlayer handles audio
  focus; losing it for good sets `PlayerStatus.Paused`, which OK resumes, as there is no pause
  button. `TvPlayer` is created in `OnAirTvApp` and shared by the guide's preview and `PlayerScreen`,
  each with its own `PlayerView` (`TvVideo`), so moving between them keeps the stream: `PlayerScreen`
  skips tuning when `tv.isOn(channel)`. `OnAirTvApp` calls `tv.stop()` on every screen that shows no
  video.
- **Logo.** `Logo` (`ui/Logo.kt`) draws it in the theme's colours. `LoadingLogo` pulses it and is the
  loading indicator everywhere (`LoadingScreen`, and `TvVideo` while a channel connects or rebuffers).
  The shapes are repeated in
  `ic_launcher_foreground.xml`, `ic_launcher.xml` (before Android 8) and `banner.xml`, so change all four (and `docs/logo.svg`, for the README).
  `launch_screen.xml` shows it before the app draws; it's placed to match `LoadingScreen`.
- **`PlayerScreen`** debounces rapid zapping with a 300ms delay before actually tuning, so holding
  ▲/▼ doesn't load every channel in between. `tv.clear()` goes first, so events from the old stream
  aren't taken for the new channel's. `onChannelStarted` is how the last-watched channel gets
  persisted back through `MainViewModel.rememberChannel` into `PlaylistRepository`.
- **Guide.** `GuidePane` is the right side of `ChannelsScreen`: preview, details, and the group's
  channels on a timeline, or as a plain list when the guide covers none of them. The grid is *one*
  focusable that draws its own highlight from `GuideFocus` (row + time, where a null time means now
  and follows the clock); its rows aren't focusable, so don't add clickable things to them. The
  layout and movement rules are pure functions in `GuideGrid.kt`, under test. The preview starts the
  last-watched channel by itself, also at launch.
- **Grid view.** `MainViewModel.gridView` (saved, off by default, switched from the side menu while on
  TV) makes `GuidePane` draw tiles in a `LazyVerticalGrid` with its own `gridState`, instead of the
  timeline or list. It's still the same single focusable, and `GuideFocus.row` is still a channel's
  position, not a line. A line of tiles takes a TV longer than the 50 ms between key repeats, so holding
  ▲/▼ is paced (`LINE_HOLD_MILLIS`) and `LinePrefetch` gets the next lines ready in between: Compose's
  own prefetch doesn't run for D-pad jumps.
- **Player panels.** `PlayerScreen` holds one `Panel` (`None`, `Bar`, `Channels`, `Options`), opened
  with OK, ◀ and ▶. While one is open the player's `onKeyEvent` returns `false` so the panel gets the
  D-pad. OK opens the bar on key-*up*, so holding OK (favorite toggle on the first key repeat) never
  does. ◀/▶ ignore key repeats, so one long press can't close a panel and open the next. Back is
  handled in each panel's `onPreviewKeyEvent`, not a `BackHandler`: with a row focused, Compose
  consumes Back to move focus out of it, so the back dispatcher never fires. Panels close after 10 s
  without a key press (slow `screencap`s on the emulator can use that up).
- **`PlayerChannelList`** browses other groups without touching playback. Picking a channel calls
  `onPlay(list, position, group)`, which replaces the list being zapped through. `Playback.group` is
  null for search results.
- **`PlayerTracks.kt`** turns ExoPlayer's `Tracks` into option lists; an empty list hides the option.
  It skips the closed-caption track ExoPlayer invents for streams that don't declare any. Track
  overrides are cleared on every channel switch; subtitles on/off and picture size carry over.
- **Recent channels.** `RECENT` is a virtual group like `FAVORITES`, from `MainViewModel.recents`
  (stream URLs, newest first, max 20). `markWatched` is called after 5 s of playback, separately from
  `rememberChannel`, which fires as soon as a channel starts.
- **Number keys.** `PlayerScreen` collects digits in `dialed` and jumps to that 1-based position in
  the *current* `channels` list (the number `ChannelRow` shows, not a playlist-wide one). The rules
  are pure helpers under test (`digitForKeyCode`, `dialDigit`, `isDialComplete`, `dialedPosition`).
  Digits are handled before the open-panel check, so they also work with a panel open.
- **EPG ("now / next").** A second, independent flow: `MainViewModel.guide: StateFlow<EpgGuide>`,
  loaded by its own `epgJob` at the end of `open`'s load job, never a field on `PlaylistState.Ready`
  — a guide that fails or is slow cannot then break or delay the playlist. The guide URL comes from
  `url-tvg` / `x-tvg-url` on the `#EXTM3U` header (`M3uParser.tvgUrl`, deliberately *not* part of
  `parse`, whose result is compared to decide whether to swap in a fresh playlist), overridden by
  `SavedPlaylist.epgUrl` when the user sets one. `XmltvParser` is a streaming SAX parse that is
  handed the playlist's channels and drops every other channel's programmes, and anything outside a
  24 h horizon (or over for 30 min), at parse time — real guides are 10–100 MB on a ~192 MB heap. It uses
  `javax.xml.parsers` rather than `android.util.Xml` so it stays plain-JUnit testable (the
  `org.xmlpull` classes in the stubbed `android.jar` are Robolectric-only), and installs an
  `EntityResolver` returning nothing, because guides open with `<!DOCTYPE tv SYSTEM "xmltv.dtd">`
  and Xerces would otherwise fetch it. `PlaylistRepository` caches the raw response bytes (still
  gzipped if that's how they arrived) at `filesDir/epg/<sha256(epgUrl)>.xml`, refreshing when the
  file's mtime is over 6 h old and returning null rather than throwing at every step.
- **The EPG clock lives in the composition, not the ViewModel** (`rememberEpgClock` in `ui/EpgUi.kt`,
  called once in `OnAirTvApp`). Two reasons: an always-on coroutine in `viewModelScope` would hang
  every ViewModel test, which waits for the scope to go idle; and passing the tick down as an unread
  `State<Long>` inside `EpgSource` means only the rows that call `rememberNowNext` resubscribe, so a
  tick recomposes ~10 visible rows instead of the whole tree. `PlayerBar` looks its own
  programme up internally for the same reason — reading the clock in `PlayerScreen` would recompose
  the `AndroidView` every 30 s.
- **Updates.** `Updater` (`data/Updater.kt`) asks GitHub for the latest release, at most once a day
  (the last reply is kept, so an update stays on offer), and streams its APK into a `PackageInstaller`
  session. `parseRelease` / `isNewerVersion` / `isUpdateCheckDue` (`AppUpdate.kt`) are the rules, under
  test. It relies on the release workflow's `vX.Y.Z` tags and `.apk` asset. `dev` builds never check, as
  releases have another key; to try it, build with `VERSION_NAME` set and point `LATEST_RELEASE` at a
  local server. `MainViewModel.onAppShown` checks on every activity start, and goes on with an update
  after the user has allowed installs. A successful install kills the app. Google Play forbids
  self-updating, so a Play build must leave this out, with its two permissions.
- **Themes.** `AppTheme` (`ui/Theme.kt`) is an enum of small `Palette`s that `colorScheme()` maps onto
  Material roles; its `id` is stored in `SharedPreferences`, so never change one. Take colours from
  `MaterialTheme.colorScheme` rather than hardcoding them, and use `ThemedButton` /
  `ThemedOutlinedButton` / `themedListItemColors()`, since tv-material's defaults ignore the theme's
  highlight colour. Everything over video is wrapped in `PlayerTheme`, whose palette is always dark
  (Daylight has a separate one). A highlight can equal the accent (Pure black, Daylight), so don't
  draw accent-coloured things on a focused row. `ThemePicker` previews by setting `preview` in
  `MainActivity`, above the `MaterialTheme`. `ThemeTest` checks every palette's contrast.
- Focus handling for D-pad navigation is manual in a few places (`FocusRequester` +
  `LaunchedEffect { requestFocus() }` wrapped in `runCatching`), notably to restore focus to the
  last-watched channel row when returning to `ChannelsScreen` from the player.

## Notes for changes here

- `SetupScreens.kt` bundles hardcoded iptv-org preset playlists (`PRESETS`). The README says these
  must be removed before any Play Store release — the app should ship as a pure player with no
  bundled channel links. Don't add more presets; ask before removing them.
- `usesCleartextTraffic="true"` in the manifest is intentional (many IPTV streams are plain `http://`).
