# Open RPlayer Mobile — Design Specification

**Direction:** Locked Cinema Dark + **Rust Ember** accent (approved 2026-12-24)
**Design system:** Material 3 (Jetpack Compose) adapted to match desktop Open RPlayer minimalism

---

## 1. Visual References

### Landscape Fullscreen Player & Gesture HUDs
![Open RPlayer Android — Landscape Player & Gesture Controls](assets/landscape-player-mockup.jpg)

### Portrait Screens — Home & Resume, Tracks & Speed, Picture-in-Picture
![Open RPlayer Android — Portrait Screens](assets/portrait-screens-mockup.png)

> Note: `landscape-player-mockup.jpg` is the approved AI-generated concept render; `portrait-screens-mockup.png` is the approved vector HTML/SVG layout mockup for the three portrait flows. `app-icon.svg` is copied directly from desktop `../packaging/macos/AppIcon.svg`.

---

## 2. Design Principles

1. **Video first, chrome invisible:** Edge-to-edge video frame with soft dark gradient scrims only when controls are shown; zero heavy toolbars or neon clutter.
2. **Cohesive desktop DNA:** Shares Open RPlayer's warm obsidian dark tone, crisp white transport icons, thin progress scrubber, and Ribbon-R ember-orange identity.
3. **One-handed friendly, landscape optimized:** Primary library actions sit at the bottom thumb zone; playback gestures work anywhere on the canvas with clean vertical HUD feedback.
4. **High legibility:** Subtitles, timestamps, and metadata use strong contrast over dark scrims/shadows so they stay readable on bright HDR scenes.

---

## 3. Color Tokens

Derived directly from [app-icon.svg](assets/app-icon.svg) and desktop dark player surfaces:

| Token | Hex / Value | Usage |
|---|---|---|
| `bgCanvas` | `#111010` | App background, phone root surface |
| `bgElevated` | `#1A1817` | Bottom sheet surface (Tracks & Speed), dialogs |
| `bgSurface` | `#1C1917` | Outlined buttons ("Open URL"), subtle cards |
| `bgChip` | `#262322` | Inactive speed chips |
| `bgIconTop` | `#25211F` | Adaptive icon radial gradient center |
| `borderSubtle` | `rgba(255, 255, 255, 0.10–0.14)` | Dividers, outlined buttons, card rims |
| `accentPrimary` | `#F97316` | **Rust Ember** — active chips, scrubber fill, progress bars, radio dots, "Open File" CTA |
| `accentHighlight` | `#FBBF24` | Secondary warm amber — icon ribbon highlight, "+ Load external .srt/.ass" action |
| `accentDeep` | `#EA580C` | Icon ribbon lower leg gradient |
| `accentContainer` | `rgba(249, 115, 22, 0.12)` | Selected track row tint |
| `textPrimary` | `#FAFAFA` / `#FFFFFF` | Titles, icons, subtitles, active timestamps |
| `textSecondary` | `#A1A1AA` | Section headers, metadata, total duration |
| `scrimTop` / `scrimBottom` | `#000000` @ `0.55–0.70` → `0.0` | Smooth linear gradients behind player overlay bars |
| `hudGlass` | `rgba(17, 16, 16, 0.58)` + 1dp subtle white border | Center transport buttons, vertical gesture pills |

> **Why locked dark (no Material You dynamic color in v1)?** A cinema-dark palette avoids washed-out video framing and keeps the Rust Ember brand consistent with desktop. Dynamic color can be offered later as an optional setting if requested.

---

## 4. Typography

- **Font family:** System default geometric sans (`Roboto` on Android; clean Inter-like hierarchy).
- **Timestamps & badges:** Use `fontFeatureSettings = "tnum"` (tabular numerals) so elapsed time (`01:45 / 10:34`) never jitters while playing.

| Role | Size | Weight | Notes |
|---|---|---|---|
| Brand title (`Open RPlayer`) | `18sp` | Bold (`700`) | Tight tracking (`-0.02em`) |
| Section label (`Continue Watching`, `Recent Files`) | `13sp` | SemiBold (`600`) | `textSecondary` |
| Video title (overlay & hero) | `15–16sp` | SemiBold (`600`) | Single-line ellipsis |
| Metadata (`08:49 left · 4K HDR · MKV`) | `12sp` | Regular (`400`) | `textSecondary`, middle-dot separator |
| Sheet group headers | `11sp` | SemiBold (`600`) | Uppercase, `0.06em` letter spacing |
| Subtitle overlay | `16–18sp` (scalable) | Medium (`500`) | White fill with dark drop shadow / optional translucent box |
| Scrubber timestamps | `12–13sp` | Medium (`500`) | Tabular numerals (`tnum`) |

---

## 5. Screen Specifications

### 5.1 Home & Resume (Portrait)
- **Top App Bar:** Rounded-square Ribbon-R app icon + `Open RPlayer` title on left; Search & Settings icons on right.
- **Continue Watching (Hero Card):** Shown when at least one resumable file (5%–95% progress, ≤30 days) exists.
  - `16:9.2` rounded thumbnail card (`16dp` radius) with dark bottom scrim.
  - Title + metadata (`<time left> · <res/HDR> · <ext>`) on bottom-left; circular white Play button (`40–44dp`) on bottom-right.
  - Thin `3dp` Rust Ember (`#F97316`) progress bar flush along the bottom edge.
- **Recent Files:** Compact vertical list (`64–72dp` row height) with `16:10` rounded thumbnail, bottom-right duration badge, filename (1-line ellipsis), metadata, and subtle `2dp` ember progress bar for partially watched files.
- **Bottom Action Bar:** Fixed bottom thumb-zone row with 2 pill buttons (`50/50` split):
  - **Open File** — filled `#F97316` with `#111010` icon/label (triggers SAF picker).
  - **Open URL** — `#1C1917` with subtle border and `#FAFAFA` icon/label (opens URL dialog).

### 5.2 Landscape Fullscreen Player & Gesture Controls
- **Canvas:** Edge-to-edge video (`ContentScale.Fit` default), immersive hidden status/nav bars, display-cutout safe insets applied only to overlay controls.
- **Top Overlay Bar (auto-hide):**
  - Left: Back arrow, filename (`Alpine_Horizon_4K.mkv`), subtle pill badge (`HDR · 10-bit`).
  - Right: Screen Lock toggle, Aspect/Fit mode icon, More (`⋮`) menu.
- **Center Controls:** Three circular dark-glass buttons — `-10s`, larger Play/Pause, `+10s`.
- **Gesture HUDs (appear only during drag):**
  - Left edge vertical frosted pill: Sun icon + vertical brightness fill bar.
  - Right edge vertical frosted pill: Speaker icon + vertical volume fill bar + percentage label (`75%`).
  - Horizontal drag: Centered preview timestamp delta (`+00:15 → 02:00`).
- **Subtitles:** Rendered crisply above the bottom timeline scrubber, lifting smoothly when controls are visible so they never collide.
- **Bottom Overlay Bar:**
  - Full-width thin scrubber track (`#FFFFFF` @ 30%), `#F97316` filled track, crisp white thumb dot.
  - Left: tabular timestamp (`01:45 / 10:34`).
  - Right: speed pill (`1.00x`), `CC` subtitles button, audio-track button, PiP button, rotate/fullscreen button.

### 5.3 Tracks & Speed Bottom Sheet (Portrait / Half-height Overlay)
- Paused/dimmed video remains visible in the upper ~40% of the screen.
- Rounded Material 3 `ModalBottomSheet` (`#1A1817`, `24dp` top corner radius, centered drag handle pill).
- **Playback Speed:** 2×3 pill chip grid (`0.5×`, `0.75×`, `1.0×`, `1.25×`, `1.5×`, `2.0×`). Active chip uses `#F97316` fill with `#111010` bold text.
- **Audio Track:** Radio list showing language + codec/channels (`English · 5.1 AC3`, `Original · Stereo AAC`). Selected row has subtle `rgba(249,115,22,0.12)` background and orange radio dot.
- **Subtitles:** Radio list showing embedded tracks + `Off`, plus amber `+ Load external .srt / .ass` text button triggering SAF file picker.

### 5.4 Picture-in-Picture (PiP)
- Native Android system PiP window (`16:9` aspect ratio matching video aspect when available).
- Minimal `RemoteAction` controls: `-10s`, Play/Pause, `+10s` (system provides Close `✕` and Expand/Return).
- Returning from PiP restores full player state seamlessly without restarting `libmpv`.

---

## 6. Touch Gesture Matrix

| Gesture | Zone | Action | Feedback |
|---|---|---|---|
| Single tap | Anywhere (unlocked) | Toggle overlay controls visibility | Fade scrims & bars (`~180ms`) |
| Double tap | Left third | Seek `-10s` | Subtle ripple + `-10s` indicator |
| Double tap | Center third | Play / Pause | Brief Play/Pause icon pulse |
| Double tap | Right third | Seek `+10s` | Subtle ripple + `+10s` indicator |
| Vertical drag | Left half | Adjust window brightness | Left vertical frosted pill HUD |
| Vertical drag | Right half | Adjust media volume | Right vertical frosted pill HUD (`0%–100%`) |
| Horizontal drag | Center area | Scrub playback position | Live time/delta preview above center |
| Tap Lock icon | Top bar | Lock all controls & gestures | Only small unlock chip visible on tap |

---

## 7. Icon & Asset Inventory

- **App Icon source:** [assets/app-icon.svg](assets/app-icon.svg) — convert into Android Adaptive Icon (`foreground` Ribbon-R vector + `background` dark `#25211F → #111010` gradient) plus monochrome layer for themed Android launchers.
- **Reusable playback icons from parent repo (`../assets/icons/`):**
  `back-10.svg`, `forward-10.svg`, `play.svg`, `pause.svg`, `pip-enter.svg`, `pip-exit.svg`, `fullscreen.svg`, `speaker-1.svg`, `speaker-2.svg`, `speaker-3.svg`, `speaker-mute.svg`, `chevron-down.svg`, `xmark.svg` (convert to Android Vector Drawable XML when implementing).
- **Additional icons needed (Material Symbols Rounded):** Lock/Unlock, Search, Settings, Folder, Link, Subtitles (`CC`), Audio Track, Aspect Fit, Rotate, More Vert, Sun/Brightness.

---

## 8. Accessibility & Ergonomics

- Minimum touch target size: `48dp × 48dp` for all interactive icons/buttons (even when visual glyph is `20–24dp`).
- Proper `contentDescription` labels for TalkBack on every icon-only button (`Play`, `Pause`, `Skip back 10 seconds`, `Enter Picture-in-Picture`, `Lock controls`, etc.).
- Maintain contrast ≥ 4.5:1 for primary/secondary text on `#111010` / `#1A1817` surfaces (`#111010` dark text on `#F97316` button fill passes contrast cleanly).
- Respect system display cutouts and gesture navigation bar insets (`WindowInsets.safeDrawing`).
