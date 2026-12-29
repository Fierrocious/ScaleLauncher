# ScaleLauncher 2.4.0: GameZ integration report

## Read first
- **No APK was built and nothing ran on a phone.** Build it with GitHub Actions, then use the device checklist below.
- **GameZ is closed source today.** Its source was public under the **MIT License** (not Apache 2.0) for a few beta releases. Only code from that period was used; see `THIRD_PARTY_NOTICES.md`.
- **New screens use Android Views, not Compose.** The existing app is all Views, and Compose could not be compiled where this was written.

## Verification
| Check | Result |
|---|---|
| All Kotlin type-checked (Kotlin 2.0.21, Android 35 platform) | Pass, with stand-ins for Shizuku, Conscrypt, AIDL and R |
| Gradle build, resource linking, APK | **Not run** |
| Pairing cryptography against Google's BoringSSL | Pass, 200 of 200 |
| ADB packet and shell protocol against a fake daemon (no TLS) | Pass |
| Restore engine, tweaks, session timing (10 tests, `app/src/test`) | Pass, against a simulated phone |
| Real pairing, TLS, overlays, services, any system setting | **Not tested** |

## Features
"Shell" means built-in ADB or Shizuku. "Secure" means shell, or the permission the app grants itself once a shell connects.

| Feature | Needs | Status |
|---|---|---|
| Disable animations | Secure | Implemented |
| Battery Saver off (only if on) | Shell | Implemented |
| Free RAM (`am kill-all`, background processes only) | Shell | Implemented |
| Samsung CPU responsiveness | Secure, Samsung | Experimental |
| Ignore thermal status | Shell | Experimental, off by default |
| Fixed performance mode (Android 11+) | Shell | Experimental |
| Presets: Focus, Performance, Competitive | per item | Implemented |
| Manual brightness, landscape lock, screen timeout | Shell or Modify system settings | Implemented |
| Maximum refresh rate | Shell, screen above 60 Hz | Experimental |
| Window blur off (Android 12+) | Secure | Implemented |
| Hide navigation bar | Secure, **Android 10 only** | Greyed out on newer |
| Stay awake while charging | Secure | Implemented |
| Adaptive Battery off | Secure | Implemented |
| Cached-app freezer off (Android 11+) | Secure | Experimental, needs reboot, manual |
| Data Saver | Shell | Implemented |
| Wi-Fi off | **Shizuku only** (would cut built-in ADB) | Implemented |
| Mobile data off | Shell | Experimental (dual SIM) |
| Do Not Disturb | Shell | Implemented |
| Heads-up pop-ups off | Secure | Implemented; some makers ignore it |
| Hardware overlays off, 4x MSAA, ANGLE | Shell (ANGLE: Secure) | Experimental |
| Game Mode: Performance (Android 12+) | Shell | Implemented; skipped if resolution scaling is set |
| Per-game render scale | Shell | Already in ScaleLauncher |
| Unrestricted battery for the game | Shell | Implemented |
| FPS counter, 540p rendering | | Already covered by the FPS meter and resolution changer |
| Command dock: sections, live toggles, side, opacity | | Added to the existing panel |
| Game detection, profiles, re-apply, restore, Restore All | Usage access or shell | Implemented |
| Monitor service, notification, boot receiver, QS tile | | Implemented |
| Frame Generation | | Excluded as requested |
| Sharpness, HDR vibrance | | Not integrated: part of the screen-processing pipeline |
| Private game vault, session reports | | Not integrated: not in your categories A to J |
| Update lock, follow gate | | Deliberately left out |

## ADB and Shizuku
- Built-in ADB needs Android 11+, Wi-Fi, and Wireless debugging switched on. Pair once; after a reboot switch Wireless debugging on again.
- When both are connected, ADB is used. Disconnect it (Forget) to use Wi-Fi off through Shizuku.
- Existing features (resolution, screenshot, force stop, FPS) use whichever is connected.
- Neither gives root. Nothing here needs root.

## How restore works
The original value is written to disk before each change. It is restored when the game process ends, its recents card is removed (both need a shell), or you are away 15 seconds. Manual "Restore all" is in the boost page, notification, panel and tile. After a crash it restores on service restart or app open; after a reboot, settings restore through the self-granted permission and command-based ones (Data Saver, DND) wait for ADB or Shizuku.

**Limits:** it cannot restore while the phone is off, while the app is force-stopped (until reopened), or after uninstalling. Restore all before uninstalling. A value you change yourself during a session is put back to the pre-game value, except brightness adjusted in the panel, which is still restored but not forced during play.

## Device compatibility
Android 10 to 15 targeted (same minimum as before). Manufacturer behaviour (Samsung, Xiaomi, Oppo, vivo and others) is **unknown until tested**. Xiaomi phones may also need "USB debugging (Security settings)". The new Conscrypt library makes the APK several MB larger.

## Device test checklist
1. Build succeeds; existing library, launch, panel, FPS meter, crosshair, resolution and screenshot work with Shizuku.
2. Pair ADB from the notification; repeat step 1 with Shizuku stopped.
3. Note brightness, timeout, DND and animation scale. Apply "Performance", play, leave; all return.
4. Repeat, swiping the game from recents; then force-stopping ScaleLauncher and reopening it; then rebooting mid-session.
5. Turn on automatic boost and open a game from the home screen.
6. Try each experimental switch one at a time.
7. Turn Wireless debugging off mid-session: the app should report changes waiting, then restore after reconnecting.
