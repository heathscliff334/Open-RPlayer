# Google Play

Package `com.laurenscodes.open_rplayer`, developer "Laurenscodes". Play Console app id `4975668194749064231`.

## Build

```bash
./gradlew :app:bundleRelease   # app/build/outputs/bundle/release/app-release.aab
```

Signing reads `~/Developments/keys/open-rplayer/key.properties` (upload key, not in the repo; back it up).
Without that file the release build is unsigned. Raise `versionCode` for every upload.

## Store listing

- Name: `Open RPlayer`
- Category: Video Players & Editors
- Contact: kevin@laurenscodes.space
- Privacy policy: https://laurenscodes.space/privacy-policy/open-rplayer
- Short description: `Ad-free video player for your files and links. Subtitles, speed and PiP.`
- Full description:

```
Open RPlayer is a calm, dark video player for the files on your phone and the video links you open. No ads, no accounts, no analytics.

PLAY WHAT YOU HAVE
• MKV, MP4, WebM, AVI, MOV and more, without converting
• Open a file from your phone, or from another app with "Open with"
• Paste an http or https video address to stream it

MAKE IT COMFORTABLE
• Pick audio and subtitle tracks, or load your own .srt or .ass subtitle file
• Playback speed from 0.5x to 2x
• Swipe for brightness, volume and seeking; double-tap to skip 10 seconds
• Lock the controls so a stray touch does nothing
• Picture-in-picture while you use other apps

PICK UP WHERE YOU STOPPED
Recent videos keep their position for 30 days. The history stays on your device, and you can clear it at any time.

OPEN SOURCE
Built on libmpv. The app is distributed under GPL-3.0-or-later.
Source: https://github.com/heathscliff334/Open-RPlayer

Open RPlayer does not provide any videos. It plays files and addresses that you choose.
```

## Assets (`store/`)

- `icon-512.png`, `feature-graphic.png`
- `phone-1..5-*.jpg` (9:16 and 16:9, from the Pixel 4 emulator)
- `poster-portrait.png`: for social media, not uploaded to Play
- `demo-still-*.jpg`: source footage for the screenshots

## Declarations

- Privacy policy as above. Ads: no. App access: everything works without sign-in.
- Data safety: no data collected or shared.
- Target audience: 18+. Advertising ID: no. Government, financial, health: no.

## Status (24 Dec 2026)

- Internal testing: `2 (0.1.0)` published, testers "Tombolo testers".
- Closed testing - Alpha: all countries, same tester list, release `2 (0.1.0)` saved.
- Store listing, store settings and all App content declarations filled. Not submitted: "Submit 15 changes for review" in Publishing overview.
- Before submitting: commit and push these sources, so the public repo matches the binary (GPL).
- Production access needs 12 testers opted in for 14 days.
