# Build status – Scale Launcher 2.3.2

This is an updated source package based on the previously working 2.2.2 project. Version code is 19 and version name is 2.3.2. The source has not yet been validated by a complete Android Gradle release build in this environment. Run the GitHub Actions workflow before installing or distributing it.

## Changes in 2.3.2
- Removed FPS limiting from per-game settings, GameCommands, and the in-game panel. The FPS meter remains read-only.
- Added floating assistant/sidebar color customization and six additional accent colors.
- Added Shizuku-backed screenshot capture to `/sdcard/Download/GameScreenshots`.
- Renamed the Games tab to Menu; Game Library visibility can now be controlled per app.
- Added Play Now and a Cloudflare-based internet speed test with a download gauge, ping, download/upload speeds, and jitter.
- Added optional asynchronous ping monitoring to the FPS meter. Probes run off the overlay polling thread and are spaced at five-second intervals.
- Added a UI option to disable liquid glow animations and made carousel snapping less abrupt.

## Important capability notes
- Screenshot capture uses Shizuku shell access. The tile is disabled when Shizuku is unavailable; ordinary game launching remains available in Standard mode.
- Internet speed tests require internet access and send test traffic to Cloudflare's public speed-test service. Results vary with server distance, signal, congestion, and device conditions.
- Ping monitoring is an approximate HTTPS round-trip measurement, not a game-server-specific ping. It displays `n/a` when the probe cannot reach the service.
- Android's `/sdcard/Download` directory is normally presented as **Downloads** by file managers. Screenshots are saved in `Downloads/GameScreenshots`.
- Android security scanners independently assess the APK. The app does not attempt to alter or bypass those assessments.

## Required device tests
1. Run the GitHub Actions Release build and resolve any compile errors.
2. Verify FPS limit controls and command paths are absent while the read-only FPS meter still works.
3. Test assistant/sidebar colors and ensure the selected color is applied to the floating button, sidebar, and panel outline.
4. Test screenshot capture with Shizuku connected; verify the PNG exists and opens in the Gallery/file manager.
5. Test Menu vs Game Library visibility, Play Now, and adding/removing apps.
6. Test internet speed test on Wi-Fi and mobile data, including offline behavior and retry.
7. Enable ping monitor and verify the overlay shows latency online and `n/a` offline; check that it does not interrupt FPS sampling.
8. Disable liquid glow effects and verify looping UI animations stop.
9. Test carousel swipes at slow and fast speeds, both directions, and on narrow screens.
10. Verify overlays remain hidden after leaving the game and return when the game is foregrounded.

Compilation and real-device testing are required before calling this a production release.


## 2.3.2 revisions

The Game Library now lists detected installed games automatically (Android category metadata dependent). The settings Back action returns to the originating tab. All standard sliders use the active theme accent, FPS-meter sliders use the selected meter color, and in-game sliders use the assistant accent. Game-panel tiles and Quick Display controls are more compact and display live percentage values. Sidebar tap toggles the panel. Screenshot capture synchronously detaches the floating assistant, FPS meter, and shared visual overlay window before capture, then restores them and confirms the result. Ping color bands are green at 0–90 ms, yellow at 91–198 ms, and red at 199 ms or higher. Network ping checks are asynchronous and sampled about every three seconds; this is intentionally not a per-frame network poll to avoid unnecessary radio/network activity.
