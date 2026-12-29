## 2.3.2 — Screenshot capture hotfix
- Fixed clean screenshot capture by synchronously detaching Scale Launcher overlay windows before running Android screencap, then restoring them after capture.

# Changelog

## 3.1.0
Cut-corner launcher design, rocket logo, sliding game panel, vibrant color, beacon bar. Fixed dark text and the assistant not reappearing after Turn off. Removed GPU usage readings.

## 2.1.0 – Official release candidate
- Consolidated full-screen dimmer, tint, and crosshair visuals into one pass-through overlay window capped below Android's obscuring-opacity threshold to restore game touch input.
- Made overlay windows explicitly non-modal where appropriate so touches outside the sidebar/panel can reach the game.
- Smoothed floating panel open/close animations and prevented unnecessary panel teardown when opening.
- Changed Game Library swipe interaction to follow the user's finger and animate to the next/previous game; enlarged the selected game tile and icon.
- Hide the Usage Access request button after Android reports that usage access is granted.
- Added Qualcomm SoC family identification, including the vivo Y100 4G / V2342 Snapdragon 685 mapping while avoiding unsupported exact-model guesses for other SM6225 devices.
- Added safe top inset spacing for full-screen/cutout devices and a bottom Back to Settings control on settings detail pages.
- Removed the Facebook/support prompts from the About page.

## 2.0 Preview
Overlay lifecycle recovery, FPS meter details (ms/frame, sampled 1% low, battery and clock), dimmer and eye-comfort overlays, auto-brightness lock, selectable floating panel shapes, launch branding, whirlpool launch effect, horizontal Game Library, device diagnostics, and imported crosshair images. Android permissions and device capability limitations are documented in README.md.

## 1.0 Hotfix
Energy core guide button, glowing assistant panel with live FPS graph, effects, matching icon colors, signature check, Shizuku tips.
## 3.9
Resolution arrows in game, sidebar option, tile shapes, outlines follow the accent color, contact details.
## 3.8
Red theme and logo, redesigned floating assistant, settings tiles, per-game only, backup and import.
## 3.0
Floating assistant, detailed FPS meter, settings pages, faster game list, new designs and logo.
## 2.0
Reset app, setup path choice, faster FPS meter, Android 10+ install, fix for removing apps that are not games.
## 0.4 (not released)
Walkthrough, reconnect help, Reset all, favorites and sorting, designs, reduced animations,
FPS meter styling, crosshair, release signing, terms.
## 0.3.2
Fixed crash on startup.
## 0.3
FPS meter, performance presets, themes.
## 0.2
Tiles, search, booster.
## 0.1
First version.


## 2.0.1 Preview – UI and overlay refinements
- Removed the hexagonal floating-panel animation shape.
- Added immersive full-screen launcher mode and edge-flush sidebar placement.
- Fixed dimmer slider interaction by keeping its non-touchable full-screen layer attached and avoiding window creation/removal or reordering during slider movement.
- Changed Game Library to a single focused game card with faded previous/next app icons and swipe navigation.
- Removed 1% low FPS, battery percentage, current time, and 24-hour clock controls from the FPS meter.
- Added FPS meter font and design customization.
- Removed the Support section and Facebook message prompt from Terms.
- Added selectable warm, cool, sepia-style, green, and violet screen tint presets.
- Added chipset-family identification badge and selected-game icon artwork backdrop.


## 2.2.0
- Full-display color-filter/dimmer layer and safer foreground-game overlay lifecycle.
- Continuous finger-following game carousel with in-place card transitions.
- Theme-reactive lightning logo, clearer labels, adaptive tile sizing, and duplicate settings-heading cleanup.
- Game Library memory-maintenance action with honest Shizuku/cache-trim reporting.
- In-game media volume and screen-brightness controls; color-filter previous/next controls.
- Expanded conservative SoC identification, including MediaTek Helio variants when Android reports their model codes.


## 2.3.0
- Removed FPS limiting from per-game settings, GameCommands, and the in-game panel; the read-only FPS meter remains.
- Removed RAM/cache cleanup and the associated memory-maintenance action.
- Added floating assistant/sidebar color customization and additional accent colors.
- Added Shizuku screenshot capture to Downloads/GameScreenshots.
- Renamed the Games tab to Menu and separated Menu apps from Game Library visibility.
- Added per-app Game Library visibility, Play Now, and a Cloudflare-based internet speed test with gauge, ping, download, upload, and jitter.
- Added optional asynchronous ping monitoring to the FPS meter.
- Added a switch to disable liquid glow animations and improved carousel snapping.

### 2.3.0 UI refinement patch
- Replaced the static internet speed gauge with an indeterminate progress bar while tests run, plus a completed state.
- Reordered Game Library details so Play Now is the first action; it uses the saved per-game resolution and performance preset. Added a return-to-library action in game settings.
- Pruned uninstalled package names from the saved app list so stale imported entries no longer inflate the library count.
- Added adjustable color-filter intensity in the in-game panel and synchronized volume/brightness sliders with system values while the panel is open.
- Lowered the floating assistant/sidebar opacity minimum to 10%, added a scroll-discovery hint, refined button depth, and renamed About the Author to About the Developer.


## 2.3.1

- Renamed the game-settings navigation action to Back and placed it after Remove; it returns to the tab from which settings were opened.
- Game Library now automatically lists installed apps classified by Android as games; removed the per-app library visibility switch.
- Applied theme/selected colors to app and overlay sliders.
- Reduced game-panel tile and Quick Display control heights; added live percentage readouts.
- Sidebar tap now toggles the game panel open/closed.
- Screenshot capture temporarily hides the assistant, FPS meter, and visual overlays, then restores them with a save confirmation.
- Internet ping bands: green 0–90 ms, yellow 91–198 ms, red 199+ ms. Download, upload, and jitter retain neutral accent coloring. FPS-meter ping uses the same thresholds.
- Increased standard tile outline thickness.
- Ping monitor now probes asynchronously about every three seconds; network latency cannot be measured at FPS frame cadence without excessive network activity.

## 3.0.0 – Compose redesign (not yet build-tested)
- Main app rebuilt with Jetpack Compose and Material 3; artwork loaded with Coil.
- New bottom navigation, dashboard, swipeable game library, settings pages and dialogs.
- Floating assistant panel rebuilt in Compose.
- System bars stay visible and the layout respects cutouts and the gesture area (replaces immersive mode).
- New blur setting (Full / Light / Off).
- Removed app theme, design, shape, accent and icon color options. FPS meter, crosshair and assistant colors remain.
- Removed the liquid glow and glow burst switches together with those effects.
- New app logo.
