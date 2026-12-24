# Open RPlayer

A Rust rewrite of [Open MPlayer](https://github.com/heathscliff334/open-mplayer) for macOS and Windows,
built with [GPUI](https://gpui.rs), [GPUI Component](https://github.com/longbridge/gpui-kit) and
[libmpv](https://mpv.io). There is also an [Android app](#android-app), built with Kotlin, Jetpack Compose and
libmpv.

## Screenshots

### macOS and Windows

<p align="center">
  <img src="screenshots/player.png" width="49%" alt="Playing a video, with the playback controls">
  <img src="screenshots/speed-menu.png" width="49%" alt="Speed menu">
</p>
<p align="center">
  <img src="screenshots/welcome.png" width="49%" alt="Start screen: drop a video file here">
  <img src="screenshots/mini-window.png" width="49%" alt="Mini window with its controls">
</p>

### Android

<p align="center">
  <img src="screenshots/android-player.png" width="100%" alt="Playing a video on a phone held sideways">
</p>
<p align="center">
  <img src="screenshots/android-home.png" width="40%" alt="Home screen: continue watching and recent files (sample data)">
  <img src="screenshots/android-tracks.png" width="40%" alt="Choosing the speed, audio track and subtitles (sample data)">
</p>

<sub>Video shown: <a href="https://peach.blender.org">Big Buck Bunny</a> © 2008 Blender Foundation,
<a href="https://creativecommons.org/licenses/by/3.0/">CC BY 3.0</a>.</sub>

## Install

Download from the [latest release](https://github.com/heathscliff334/Open-RPlayer/releases/latest).

- **macOS (Apple Silicon, macOS 15+):** open the `.dmg`, drag Open RPlayer to Applications. It is not
  notarised, so the first time go to System Settings → Privacy & Security and press **Open Anyway**.
- **Windows 10/11 x64:** run the `-setup.exe`. It is not code-signed; on the SmartScreen warning press
  **More info → Run anyway**.
- **Android:** coming to Google Play. Until then, [build it from source](#android-app).

Nothing else needs installing. On start, an installed desktop copy looks for a newer release and asks before
updating (on macOS also: menu **Open RPlayer → Check for Updates...**).

## Features (macOS and Windows)

- Plays what mpv plays (MKV, AVI, WebM, MP4, ...) directly, with no conversion step
- Drag and drop, open file (Cmd/Ctrl+O), open HTTP/HTTPS URL (Cmd/Ctrl+U)
- Embedded and same-name subtitles, as selected by mpv's defaults
- Resumes where you left off (30 days, between 5% and 95%)
- Drag on the video: sideways seeks, up/down changes volume. Double-click for full screen
- Mini window (picture in picture): floats over other apps and Spaces, with close, return,
  10 second skips, play/pause and a timeline
- The same menu bar as Open MPlayer; on macOS, closing the window keeps the app running

| Key | Action |
|-----|--------|
| Space | Play / pause |
| Left / Right | Seek 5 s |
| Up / Down | Volume |
| `[` / `]` / `\` | Slower / faster / normal speed |
| F | Full screen |
| Esc | Close dialog, message or menu; leave full screen |

## Android app

The app is in [open-rplayer-mobile](open-rplayer-mobile/README.md) and needs Android 8.0 or newer. It is
in testing on Google Play and not public yet; so far it has been tried on a Galaxy S22 and emulators.

- Plays files, HTTP/HTTPS addresses and videos opened from other apps, with hardware decoding
- Choose the audio track, subtitles and speed (0.5× to 2×); load an external `.srt` or `.ass`
- Drag sideways to seek, up/down on the left for brightness and on the right for volume; double-tap to
  skip 10 seconds
- Picture in picture, screen lock against accidental touches, rotation
- Continue watching, with the same resume rules as the desktop app

To build it (JDK 17+ and Android SDK platform 37), then install it on a connected phone:

```bash
cd open-rplayer-mobile
./gradlew :app:installDebug
```

## Build from source (macOS and Windows)

macOS:

```bash
brew install mpv
cargo run --release              # or: cargo run --release -- /path/to/video.mkv
sh scripts/bundle-macos.sh       # self-contained .app and .dmg in target/release
```

Windows: see the `windows` job in [release.yml](.github/workflows/release.yml), which lists the exact
steps (libmpv download, import library, build, installer).

Test with `cargo test`.

## Release a new desktop version

```bash
# 1. set the new version in Cargo.toml, then
cargo check                       # updates Cargo.lock
git commit -am "Release 0.2.0"
git tag v0.2.0
git push origin main v0.2.0
```

The tag builds both installers, signs them and publishes the release. It must match `Cargo.toml`.

Updates are only installed if signed with the key whose public half is in
[minisign.pub](packaging/minisign.pub). The private half is the `MINISIGN_SECRET_KEY` repository
secret. **Keep a backup of it:** without it, installed copies cannot be updated any more.

## Not done yet

- A public Android release
- The mini window is drawn by this app, not macOS's Picture-in-Picture, so it does not snap to
  screen corners
- The Open dialog is not limited to media files
- Apple notarisation and Windows code signing (both need paid certificates)
- Intel Macs
- Single instance on Windows, and a way to check for updates there other than restarting
- Choosing subtitle and audio tracks in the interface
- GPU video path: frames are currently scaled on the CPU, roughly one core for 4K30
  and 1.5 to 2 cores for 4K60 on an M1 Pro

## Licence

MIT for this code. The installers and the Android app also contain libmpv and FFmpeg, which are GPL, so
the built packages as a whole are under the GPL; see [the notices](packaging/THIRD-PARTY-NOTICES.md).
