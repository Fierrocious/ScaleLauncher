# ScaleLauncher

**An Android gaming launcher and floating gaming assistant.**

[![Version](https://img.shields.io/badge/version-2.3.2-blue)](#release-information)
[![Platform](https://img.shields.io/badge/platform-Android-green)](#requirements)
[![Minimum SDK](https://img.shields.io/badge/Android-10%2B-brightgreen)](#requirements)
[![Build](https://img.shields.io/badge/build-GitHub%20Actions-2088FF?logo=github-actions&logoColor=white)](#building-from-source)

ScaleLauncher brings your installed games and useful in-game controls together in one place. It includes a game library, a customizable floating assistant, an FPS monitor, display and audio controls, and Shizuku-powered tools.

> **Current release: 2.3.2 — Screenshot Hotfix**

---

## Contents

- [Features](#features)
- [Screenshots](#screenshots)
- [Requirements](#requirements)
- [Installation](#installation)
- [Shizuku setup](#shizuku-setup)
- [Screenshot location](#screenshot-location)
- [Building from source](#building-from-source)
- [Known limitations](#known-limitations)
- [Release information](#release-information)
- [License and permissions](#license-and-permissions)
- [Credits](#credits)

## Features

### Game library and launcher

- Detects installed applications that Android identifies as games. Detection depends on the category information supplied by each app.
- Launch games directly from the library.
- Provides a **Play Now** action and per-game settings, including supported resolution controls.
- Keeps the Menu and Game Library views separate.

### Floating gaming assistant

- Opens a floating sidebar and in-game control panel while a selected game is in the foreground.
- Lets you customize the floating assistant/sidebar colors and the app accent color.
- Includes adjustable dimmer and translucent color-filter overlays.
- Provides in-game media-volume and screen-brightness controls. Brightness adjustment requires the relevant Android system-settings permission.
- Includes a crosshair overlay and supports imported crosshair images.
- Offers an option to disable liquid-glow animations.

### FPS and device monitoring

- Displays live FPS while a supported game is running.
- Offers an optional detailed meter with frame-time information and available CPU, GPU, temperature, and network-ping readings.
- Supports multiple FPS-meter visual designs, fonts, and colors.
- Includes device diagnostics and chipset identification based on information reported by Android.

**Important:** The FPS meter is a read-only monitor. ScaleLauncher does not include an FPS limiter or claim to increase device performance. Hardware telemetry availability varies by device and Android version.

### Screenshot capture

- Captures the game screen through Shizuku shell access.
- Temporarily detaches ScaleLauncher floating and visual overlay windows before capture, then restores them afterward.
- Saves screenshots as PNG files in the `GameScreenshots` folder.

### Additional tools

- Internet speed test with download, upload, ping, and jitter results.
- Optional network-ping display in the FPS meter.
- Backup and restore tools.
- Per-game controls and supported Shizuku operations.

## Screenshots

Add screenshots of the actual 2.3.2 application to the `screenshots/` directory in this repository, then replace the examples below with the exact image filenames. GitHub displays these images directly in the README.

<!-- Replace these placeholders after adding your screenshots. -->

| Game Library | Floating Assistant |
|:--:|:--:|
| `screenshots/game-library.png` | `screenshots/floating-assistant.png` |

| FPS Monitor | In-game Controls |
|:--:|:--:|
| `screenshots/fps-monitor.png` | `screenshots/game-panel.png` |

Example image syntax:

```md
![Game Library](screenshots/game-library.png)
```

## Requirements

- Android 10 (API 29) or later.
- Shizuku for features that require shell-level operations, including screenshot capture and certain game/device controls.
- Android permissions as requested by the features you enable. Depending on use, these can include display-over-other-apps, Usage Access, Modify system settings, and notification/foreground-service permissions.
- Internet access for the internet speed test and network-ping checks.

Some features are optional and can be unavailable on devices that do not expose the required system capability.

## Installation

1. Open the repository's **Releases** page.
2. Download the APK attached to the release you want to install.
3. Open the downloaded APK on your Android device.
4. If Android asks, allow installation from that file manager or browser.
5. Complete the requested in-app permission setup. Start Shizuku if you intend to use Shizuku-dependent features.

> If the repository does not yet have a published GitHub Release, the APK is not available from the Releases page yet. Publish a release and attach the tested APK before directing users here to download it.

## Shizuku setup

Shizuku is used for operations that require Android shell-level access. It is not required for every ScaleLauncher feature.

1. Install and start **Shizuku** using its official setup instructions.
2. On Android versions that support it, start Shizuku using Wireless debugging. A computer and ADB can also be used where appropriate.
3. Open ScaleLauncher and follow its Shizuku connection guide.
4. Approve ScaleLauncher when Shizuku requests permission.
5. Return to ScaleLauncher and check that the Shizuku connection is active.

If Shizuku stops, restart its service and reconnect ScaleLauncher. Shizuku authorization does not mean that every device-specific command or telemetry source will be available.

Official Shizuku project: <https://github.com/RikkaApps/Shizuku>

## Screenshot location

Screenshots are saved to:

```text
Internal storage/Download/GameScreenshots/
```

Most Android file managers display this as:

```text
Downloads/GameScreenshots/
```

The screenshot tile requires an active Shizuku connection and the necessary authorization. If capture fails, verify that Shizuku is running and ScaleLauncher is authorized.

## Building from source

### Build environment

- Android Studio or a compatible Gradle environment.
- JDK 17.
- Android SDK with Android 35 platform/build tools available.
- Gradle 8.9 (the included GitHub Actions workflow uses this version).

### Build with GitHub Actions

The repository includes a workflow at `.github/workflows/build.yml`.

1. Push the project to GitHub.
2. Open the repository's **Actions** tab.
3. Select **Build APK**.
4. Run the workflow with **Run workflow**, or trigger it by pushing a commit.
5. When the workflow completes, open the workflow run and download the `ScaleLauncher-apk` artifact.

The workflow builds a release APK and uploads it as an artifact. To sign builds with your own release key, configure these repository secrets: `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, and `KEY_PASSWORD` (optionally `KEYSTORE_TYPE`, defaulting to `PKCS12`). The workflow validates the decoded keystore and alias and fails rather than silently producing a debug-signed release. For the generated key supplied separately with this project, use alias `scalelauncher`; its store and key passwords are the same. Never upload the keystore or password file to the repository. Do not commit a private keystore or password to the repository.

### Build locally

Open the repository root in Android Studio, allow Gradle synchronization to finish, then build the `app` release variant. You can also run:

```bash
gradle assembleDebug
```

The Android application ID is `com.scalelauncher.app`.

## Known limitations

- Overlay behavior, background execution, and foreground-game detection can vary across Android versions and device manufacturers.
- Android may restrict overlays or foreground services, and it may stop background processes. Continuous operation cannot be guaranteed on every device.
- FPS is estimated from available SurfaceFlinger frame information. The displayed frame time is derived from the measured FPS (`1000 / FPS`), not a direct hardware frame-present timestamp.
- GPU utilization and temperature are not exposed consistently. Values may be unavailable on some devices.
- Network ping is an approximate network measurement, not necessarily the latency to the game server. It is not sampled once per rendered frame.
- The internet speed test uses Cloudflare's public speed-test service. Results depend on connection quality, server distance, and network conditions.
- Usage and storage statistics depend on Android access and reporting behavior and may not include every separately stored game asset.
- Screen color presets are translucent overlays; they are not true pixel-level grayscale, contrast, or shader processing of the game image.
- Some games or device firmware may block, restrict, or behave differently with overlays.
- Automatic game detection depends on Android's app-category metadata. Some games may not be identified automatically.
- Chipset names are inferred from Android-reported identifiers. Ambiguous identifiers are intentionally not treated as exact marketing-model confirmations.

## Release information

### 2.3.2 — Screenshot Hotfix

- Fixed clean screenshot capture by synchronously detaching ScaleLauncher overlay windows before running Android's screen-capture command, then restoring the overlays after capture.
- Refined Game Library detection and navigation behavior.
- Improved theme-matched sliders and compact in-game controls with live values.
- Sidebar tap toggles the game panel.
- Refined ping display thresholds: green at 0–90 ms, yellow at 91–198 ms, and red at 199 ms or higher.

See [`CHANGELOG.md`](CHANGELOG.md) for the project change history.

## License and permissions

ScaleLauncher is **not currently offered as an open-source project under a standard open-source license**. The repository's [`LICENSE.txt`](LICENSE.txt) reserves the author's rights and requires written permission for source-code reuse, modification, rebranding, or publication of modified versions. It permits free sharing of unmodified APK copies subject to the notice in that file.

Do not assume that public visibility of this repository grants permission to copy, modify, redistribute modified builds, or use its branding. Read `LICENSE.txt` and contact the author for permission where required.

## Credits

- **Developer:** Jed Bryan Fierro
- **Language:** Kotlin
- **Android integration:** Shizuku by the Shizuku project
- **Build automation:** GitHub Actions

---

<p align="center">Made for a more convenient Android gaming experience.</p>
