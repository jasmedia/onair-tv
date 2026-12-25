<img src="docs/logo.svg" alt="OnAir TV logo" width="320">

# OnAir TV: a minimal IPTV player for Google TV / Android TV

An MVP IPTV player in the spirit of TiviMate. It loads any M3U playlist (including the
[iptv-org](https://github.com/iptv-org/iptv) lists), shows channels by group in a TV
guide with a live preview, and plays them full-screen with remote-control zapping.

![OnAir TV guide with a live preview, on Google TV](docs/screenshot-guide.png)

**Stack:** Kotlin · Jetpack Compose for TV (`androidx.tv:tv-material`) · Media3 ExoPlayer (HLS/DASH/TS) · OkHttp · Coil

> OnAir TV is only a player: it provides no channels or content. You are responsible for the
> playlists you add and for having the right to watch their streams.

## Features in this MVP

- Add a playlist by URL, or pick one of the iptv-org presets (India, Malayalam, News, All).
- Side menu with Search, TV, Playlists and Theme. Press ◀ from a screen, or Back, to open it; Back
  again leaves the app.
- Multiple saved playlists: **Playlists** (in the side menu) switches between them, adds new ones, sets a TV guide URL, or removes them (press ▶ on a playlist to reach those buttons).
- Each playlist is cached on disk, so the app opens instantly and refreshes in the background.
- Channel browser: groups with channel counts on the left (your other playlists are below them). On
  the right, a live preview of the channel you watched last, and below it the group's channels as a
  TV guide. Notes in a name, like `(1080p)` or `[Geo-blocked]`, become badges.
  - ▲/▼ move between channels and ◀/▶ between programmes, up to a day ahead. Back returns to now.
  - OK opens the channel full screen; the preview's stream carries on without reconnecting.
  - A group the guide has nothing for shows a plain list of channels instead.
- Favorites: hold OK on a channel (in the list or while watching) to star it. Starred channels
  appear in the **★ Favorites** group.
- Search: find channels by name across the whole playlist, and programmes by title in the TV guide,
  ignoring case and accents. Each word must match, in any order. Closing the
  keyboard goes on to the results.
- TV guide: **now / next** with a progress bar in the player bar and its channel list, and a
  timeline with programme details in the channel browser, from the XMLTV guide the playlist advertises (`url-tvg`) or one you enter yourself. Channels are
  matched on `tvg-id`, then on display name; a channel the guide doesn't cover shows its groups as
  before. The guide is cached and refreshed every 6 hours.
- Full-screen playback:
  - ▲/▼ or CH+/CH− switch channels. Quick presses are debounced.
  - Number keys jump to a channel by the number shown in the list. It switches after 2 seconds, or
    at once on OK or when the last possible digit is typed; Back cancels.
  - OK opens the player bar: what's on now and next, picture and sound details, and shortcuts to
    the channel list, the options and the last channels you watched. Info shows it briefly.
  - ◀ opens the channel list over the video, focused on the current channel. ◀ again reaches the
    groups; Back closes it.
  - ▶ opens the options: audio track, subtitles and video quality (each only when the channel has a
    choice), picture size, favorite, and reload. Track choices last until you switch channels.
  - Hold OK to add or remove the channel from favorites (in the channel list too).
  - Zapping stays inside the list you last picked from (a group, Favorites, or search results).
  - Back returns to the list, focused on the channel you were watching.
- Per-channel `User-Agent` / `Referer`, from `#EXTVLCOPT` lines, attributes, or Kodi-style `url|User-Agent=…`.
- URLs with no file extension are retried as HLS if the first attempt fails.
- The app remembers the last channel you watched, and lists the last 20 in the **Recent** group. A
  channel counts as watched after 5 seconds.
- Six colour themes: On air, Midnight, Pure black, Forest, Plum and Daylight. **Theme** (in the
  side menu) previews each one as you move through them; OK keeps it, Back cancels.

## Project layout

```
app/src/main/java/dev/onairtv/app/
├── MainActivity.kt          # entry point + simple screen navigation
├── MainViewModel.kt         # playlist state (NotConfigured / Loading / Failed / Ready)
├── data/
│   ├── M3uParser.kt         # extended-M3U parser → List<Channel>
│   ├── ChannelLabel.kt      # splits "Name (1080p) [Geo-blocked]" into title + badges
│   ├── ChannelSearch.kt     # channel and programme search (case/accent-insensitive)
│   ├── SavedPlaylists.kt    # saved-playlist list: storage format, default names
│   ├── Epg.kt               # programmes, now/next lookup, XMLTV time parsing
│   ├── XmltvParser.kt       # streaming SAX parse of an XMLTV guide
│   └── PlaylistRepository.kt# download, disk cache, preferences, favorites, guides
└── ui/
    ├── SetupScreens.kt      # add/edit-playlist, loading, error screens
    ├── PlaylistsScreen.kt   # saved playlists: switch, add, set guide, remove
    ├── SideMenu.kt          # side menu around the browsing screens
    ├── ChannelsScreen.kt    # groups, beside the guide
    ├── GuidePane.kt         # live preview, programme details, timeline (D-pad handling)
    ├── GuideGrid.kt         # which programmes go where, and where the focus moves
    ├── SearchScreen.kt      # channel and programme search
    ├── CompactRows.kt       # one-line rows and badges
    ├── Focus.kt             # D-pad and Back helpers
    ├── Theme.kt             # colour themes → Material colours
    ├── ThemePicker.kt       # theme list with live preview
    ├── EpgUi.kt             # the now/next clock, row content, time formatting
    ├── TvPlayer.kt          # the ExoPlayer shared by the preview and the full screen
    ├── PlayerScreen.kt      # full screen: zapping, which panel is open
    ├── PlayerBar.kt         # now/next bar with shortcuts and recent channels
    ├── PlayerChannelList.kt # groups + channels over the video
    ├── PlayerOptions.kt     # options panel
    └── PlayerTracks.kt      # audio / subtitle / quality choices from the stream's tracks
```

## Architecture

A single-module app with no DI framework. Data flows one way: repository → view model → Compose UI.
The player streams directly from the channel URLs and does not go through the repository.

```mermaid
flowchart TB
    subgraph Remote["Network"]
        PL[("M3U playlist URL")]
        ST[("Stream servers<br/>HLS / DASH / TS")]
    end

    subgraph Data["data/"]
        REPO["PlaylistRepository<br/>OkHttp download"]
        PARSER["M3uParser<br/>text → List&lt;Channel&gt;<br/>+ User-Agent / Referer"]
        CACHE[("filesDir/playlists/&lt;sha256(url)&gt;.m3u")]
        PREFS[("SharedPreferences<br/>saved playlists, current URL,<br/>last channel, recents, favorites")]
    end

    VM["MainViewModel<br/>StateFlow&lt;PlaylistState&gt;"]

    subgraph UI["MainActivity · OnAirTvApp (local Compose navigation)"]
        SETUP["SetupScreen /<br/>LoadingScreen / ErrorScreen"]
        PLS["PlaylistsScreen<br/>switch / add / remove"]
        CH["ChannelsScreen / SearchScreen<br/>groups, channels, programmes"]
        PLAYER["TvPlayer / PlayerScreen<br/>ExoPlayer, zapping, panels"]
    end

    PL -- "download" --> REPO
    REPO <--> CACHE
    REPO <--> PREFS
    REPO -- "raw text" --> PARSER
    PARSER -- "channels" --> REPO
    REPO -- "cached, then fresh list" --> VM
    VM -- "state" --> UI
    SETUP -- "addPlaylist(url)" --> VM
    PLS -- "selectPlaylist() / removePlaylist()" --> VM
    CH -- "visible list + position" --> PLAYER
    PLAYER -- "rememberChannel() / markWatched()" --> VM
    ST -- "Media3 DefaultHttpDataSource<br/>per-channel headers" --> PLAYER
```

`OnAirTvApp` chooses the screen from `PlaylistState` and a few pieces of local state
(`showSetup`, `section`, `selectedGroup`, `playback`):

```mermaid
stateDiagram-v2
    [*] --> NotConfigured: no saved URL
    [*] --> Loading: saved URL
    NotConfigured --> Loading: addPlaylist(url)
    Ready --> Loading: switch playlist
    Loading --> Ready: parsed channels
    Loading --> Failed: network / parse error
    Failed --> Loading: retry()

    state Ready {
        [*] --> Channels
        Channels --> Player: OK on a channel
        Player --> Player: ▲/▼ zap (300 ms debounce)
        Player --> Player: ◀ channel list → pick channel
        Player --> Channels: Back (refocus last channel)
    }
    note right of Ready
        A background refresh swaps in
        the fresh list only if it changed
    end note
```

## Build and run

1. Install **Android Studio** (a recent stable version). Choose **Open** and select this folder,
   then let Gradle sync. It downloads the Android SDK pieces and dependencies it needs.
2. **Emulator:** open Device Manager, choose Create device, pick the **TV** category (Google TV 1080p),
   and select an API 34 or 35 image. Your PC keyboard's arrow keys, Enter and Esc act as the remote.
3. Press **Run ▶**. The app appears on the TV home screen as "OnAir TV".

## Install on a real Google TV (sideload)

1. On the TV, go to **Settings → System → About** and click **Android TV OS build** 7 times
   to enable Developer options.
2. In **Settings → System → Developer options**, turn on **USB debugging** and **Wireless / network debugging**.
3. Find the TV's IP address under **Settings → Network**. Then, from your computer:
   ```bash
   adb connect <tv-ip>:5555        # accept the prompt on the TV
   ./gradlew installSideload       # or: adb install -r app/build/outputs/apk/sideload/app-sideload.apk
   # precompile the app (about a minute); repeat after every install, or the UI stutters at first
   adb shell cmd package compile -m speed -f dev.onairtv.app
   ```
   Newer Google TV builds may use a pairing code instead. In that case run `adb pair <ip>:<port>`
   with the code shown on the TV, then `adb connect`.

   `installDebug` works too, but debug builds are noticeably slower on a TV. Both are signed with your
   local debug key, so either one updates the other and keeps your playlists.

## Notes

- `usesCleartextTraffic="true"` is set because many IPTV streams are plain `http://`.
- The full `index.m3u` has many thousands of channels. It works, but a country or language
  playlist loads much faster.
- **Before publishing to the Play Store,** remove the `PRESETS` in `SetupScreens.kt`. The app
  should ship as a pure player with no bundled channel links.

## Next steps

1. Full EPG grid.
2. Settings: buffer size, decoder preference, stream timeouts.

## License

OnAir TV is licensed under the [GNU Affero General Public License v3.0](LICENSE) (AGPL-3.0).
