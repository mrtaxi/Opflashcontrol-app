# OnePlus Flash Control — Modern UI fork

A fork of [Bartixxx32/Opflashcontrol-app](https://github.com/Bartixxx32/Opflashcontrol-app)
with a modern Material 3 Compose UI for OnePlus devices with dual-tone flash
LEDs (and a CameraManager fallback on non-rooted Android 13+ devices).

## What is different in this fork

- **Dark-only Material 3 Compose UI** with one-handed layout.
- **Three tabs:** Controls, Advanced and About.
- **Power button and master brightness** stay in the thumb zone.
- **Advanced tab** keeps safety settings, Quad-LED mode, light cycles and
  Eye Destroyer out of the main flow.
- **Eye Destroyer** has a warning, 3-second countdown with Cancel, a short
  300 ms pulse, 5-second cooldown and full LED cleanup.
- **Languages:** English, Polish and Ukrainian, selected through the Android
  system per-app language setting (no in-app language picker).
- **Camera LED trigger fix** included: writing `0` to LED brightness no longer
  detaches the camera torch/flash triggers, so the system Quick Settings
  flashlight keeps working after using the app.
- **Supporters** screen with credits to the original author and supporters.

## Download

Download the latest fork build from the
[Releases section](https://github.com/mrtaxi/Opflashcontrol-app/releases/latest).

Preview builds are test-signed. Because the signing certificate differs from
the official F-Droid/GitHub releases and between preview builds, uninstall any
previously installed OnePlus Flash Control before installing a fork build.
Switching back to the official app also requires an uninstall.

## Features

### Rooted devices

- Master brightness control with individual White/Yellow fine tuning and
  optional Quad-LED channels.
- Save current brightness as default (also used by the Quick Settings tile).
- Brightness safety limit: brightness above 120 is reduced to 80 after
  20 seconds unless explicitly disabled in Advanced.
- Light cycles in Advanced: White/Yellow alternate and brightness cycle with
  adjustable delay and brightness.
- Eye Destroyer in Advanced with warnings and safeguards.

### Non-rooted devices (Android 13+)

- Basic flashlight control through CameraManager torch strength levels
  (typically 1–5 levels).
- Root-only controls are hidden; white/yellow fine tuning, Eye Destroyer and
  advanced safety settings require root.

### Quick Settings tile

- Single tap cycles through brightness levels.
- Double tap turns the flashlight on at the default brightness or off.
- The system flashlight continues to work after leaving the app because LED
  triggers are restored during cleanup.

## Build

Fork builds are built by GitHub Actions (`.github/workflows/android.yml`):

```bash
./gradlew testDebugUnitTest assembleDebug --stacktrace
```

The debug APK is uploaded as the `opflashcontrol-debug-apk` workflow artifact.

## Engineering notes

Sanitized engineering history, measurements and device notes are in
[docs/ENGINEERING.md](docs/ENGINEERING.md).

## Credits and license

Based on OnePlus Flash Control by Bartixxx32. Licensed under GPL-3.0; see
[LICENSE.md](LICENSE.md). This fork keeps the original attribution and does
not include the upstream donation UI.
