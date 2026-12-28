<p align="center">
  <img src="docs/logo.svg" alt="OnAir TV logo" width="320">
</p>

<p align="center">
  <b>Your playlist. Your remote. Live TV that feels like TV.</b><br>
  A fast, minimal, open-source IPTV player for Google TV and Android TV.
</p>

![Illustration: a television showing the OnAir TV guide](docs/tv-guide.png)

Give OnAir TV an M3U playlist and it becomes a proper TV: a guide with a live preview, instant
channel zapping, and everything within reach of the D-pad.

> OnAir TV is only a player: it provides no channels or content. You are responsible for the
> playlists you add and for having the right to watch their streams.

## Why you'll like it

- 📺 **A real TV guide.** Browse up to a day of programmes on a timeline while your last channel
  keeps playing in the preview. Press OK and it goes full screen without reconnecting.
- ⚡ **Opens straight to your channels.** Playlists are cached on the TV and refresh in the background.
- 🎮 **Made for the remote.** Zap with ▲/▼, type a channel number, or hold OK to add a favorite.
- 🔎 **Search that finds what's on.** Look up channels by name and programmes by title, ignoring case
  and accents.
- 🗂️ **All your playlists together.** Save as many as you like and switch between them from the menu.
- 🎨 **Six themes.** On air, Midnight, Pure black, Forest, Plum and Daylight, each previewed live as
  you move through the list.

## Your remote, while watching

| Press | What happens |
|---|---|
| ▲ / ▼ or CH+ / CH− | Switch channel within the list you picked from |
| 0–9 | Jump to a channel by its number in the list |
| OK | Player bar: now and next, stream details, recent channels |
| Hold OK | Add or remove a favorite (works in the guide too) |
| ◀ | Channel list over the video; ◀ again for groups |
| ▶ | Options: audio, subtitles, quality, picture size, favorite, reload |
| Info | Show the player bar briefly |
| Back | Return to the guide, on the channel you were watching |

In the guide, ▲/▼ move between channels, ◀/▶ move through time, and Back returns to now. From any
browsing screen, Back opens the side menu, and Back again leaves the app.

## Good to know

- **Playlists:** add one by URL, or start with an [iptv-org](https://github.com/iptv-org/iptv) preset
  (India, Malayalam, News or All). The "All" list has many thousands of channels, so a country or
  language list loads much faster.
- **Guide data:** comes from the XMLTV guide your playlist advertises (`url-tvg`), or a URL you set
  yourself, and refreshes every 6 hours. Channels match on `tvg-id`, then on name. Groups with no
  guide data show a plain channel list.
- **List or grid:** channels are a list by default. Choose *Grid view* in the side menu to see them as
  tiles with logos, and *List view* to go back. The TV remembers your choice.
- **Favorites and Recent:** these get their own groups. Recent keeps the last 20 channels you watched
  for at least 5 seconds.
- **Streams:** plays HLS, DASH and TS, and retries URLs with no file extension as HLS if the first
  attempt fails. Many IPTV streams are plain `http://`, so the app allows cleartext traffic.
- **Custom headers:** per-channel `User-Agent` and `Referer` are read from `#EXTVLCOPT` lines,
  `#EXTINF` attributes, or Kodi-style `url|User-Agent=…` suffixes.

## Put it on your TV

Download **[onair-tv.apk](https://github.com/jasmedia/onair-tv/releases/latest/download/onair-tv.apk)**,
or pick a version from [Releases](https://github.com/jasmedia/onair-tv/releases). You need a TV running
**Android 7.0 or later**, and a computer with `adb` (part of the Android SDK Platform-Tools).

1. On the TV, go to **Settings → System → About** and click **Android TV OS build** 7 times
   to enable Developer options.
2. In **Settings → System → Developer options**, turn on **USB debugging** and
   **Wireless / network debugging**.
3. Find the TV's IP address under **Settings → Network**. Then, from the folder with the APK:

   ```bash
   adb connect <tv-ip>:5555        # accept the prompt on the TV
   adb install -r onair-tv.apk
   # precompile the app (about a minute); repeat after every install, or the UI stutters at first
   adb shell cmd package compile -m speed -f dev.onairtv.app
   ```

**Updates** after that need no computer (in versions newer than v0.1.3). Once a day the app asks GitHub
for the latest release, and a newer one shows up in the side menu as *Update to v…*. Press OK to install
it. The first time, the TV asks you to allow OnAir TV to install apps. The app closes when the update is
done, so open it again; your playlists and favorites stay. It may stutter a little until the TV has
compiled the new version, which it does by itself when idle.

Newer Google TV builds may ask for a pairing code. In that case, run `adb pair <ip>:<port>` with the
code shown on the TV, then `adb connect`.

To install your own build instead, run `./gradlew installSideload` from this folder (it needs the
Android SDK and JDK 21). It's signed with a different key from the downloads, so uninstall one before
installing the other. That clears your playlists and favorites.

## Hack on it

**Built with** Kotlin, Jetpack Compose for TV, Media3 ExoPlayer, OkHttp and Coil.

Open the folder in a recent stable **Android Studio**, let Gradle sync, and press **Run ▶** on a
**TV** emulator. Your keyboard is the remote: arrow keys, Enter for OK, Esc for Back.

```bash
./gradlew installDebug    # build and install on a connected device or emulator
./gradlew test            # run the unit tests
```

Debug builds are noticeably slower on a real TV, so use `installSideload` there. Both are signed with
your local debug key, so either one updates the other and keeps your playlists.

The code is one small module in `app/src/main/java/dev/onairtv/app/`: `data/` handles playlists,
guides and search, and `ui/` has the screens and the player.

**To release a version,** open the
[Release workflow](https://github.com/jasmedia/onair-tv/actions/workflows/release.yml), press
**Run workflow** and choose patch, minor or major. It raises the last released version, tests and signs
the APK, and publishes it with a new tag. It needs two secrets in the `release` environment:
`KEYSTORE_BASE64` (the keystore, with its key under the alias `onairtv`) and `KEYSTORE_PASSWORD`.
It then rebuilds [the website](https://onairtv.inferxgate.com), which shows the version, through the
Cloudflare deploy hook in the repository secret `WEBSITE_DEPLOY_HOOK`.
From v0.1.1 on, `gh attestation verify onair-tv.apk --repo jasmedia/onair-tv` checks that a download
came from this workflow.

**Before publishing to the Play Store,** remove the `PRESETS` in `SetupScreens.kt`. The app should
ship as a pure player with no bundled channel links.

**Next up:** settings for buffer size, decoder preference and stream timeouts.

## License

OnAir TV is licensed under the [GNU Affero General Public License v3.0](LICENSE) (AGPL-3.0).
