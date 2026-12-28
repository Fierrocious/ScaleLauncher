package com.scalelauncher.app

import android.widget.FrameLayout
import android.widget.TextView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

private class SettingsEntry(val name: String, val icon: Int)

private val ENTRIES = listOf(
    SettingsEntry("Theme", R.drawable.tile_theme),
    SettingsEntry("Design", R.drawable.tile_design),
    SettingsEntry("Animations and blur", R.drawable.tile_motion),
    SettingsEntry("FPS meter", R.drawable.tile_meter),
    SettingsEntry("Crosshair", R.drawable.tile_cross),
    SettingsEntry("Floating assistant", R.drawable.tile_bolt),
    SettingsEntry("Backup", R.drawable.tile_backup),
    SettingsEntry("Device Information", R.drawable.tile_tools),
    SettingsEntry("Guide and Setup", R.drawable.tile_terms),
    SettingsEntry("Maintenance", R.drawable.tile_tools),
    SettingsEntry("About the developer", R.drawable.tile_author),
    SettingsEntry("Terms", R.drawable.tile_terms)
)

@Composable
fun SettingsScreen(act: MainActivity, page: String) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (ENTRIES.none { it.name == page }) {
            Hero("SETTINGS", "SCALE LAUNCHER")
            ENTRIES.chunked(2).forEach { pair ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    pair.forEach { entry ->
                        ScaleCard(Modifier.weight(1f), onClick = { act.settingsPage = entry.name }) {
                            Icon(painterResource(entry.icon), null,
                                Modifier.size(34.dp).align(Alignment.CenterHorizontally),
                                tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.height(8.dp))
                            Text(entry.name, Modifier.fillMaxWidth(), textAlign = TextAlign.Center, minLines = 2)
                        }
                    }
                }
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { act.settingsPage = "" }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back to settings")
                }
                Text(page, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            }
            when (page) {
                "Theme" -> ThemePage(act)
                "Design" -> DesignPage(act)
                "Animations and blur" -> AnimationPage(act)
                "FPS meter" -> MeterPage(act)
                "Crosshair" -> CrosshairPage(act)
                "Floating assistant" -> FloatingPage(act)
                "Backup" -> BackupPage(act)
                "Device Information" -> DevicePage(act)
                "Guide and Setup" -> GuidePage(act)
                "Maintenance" -> MaintenancePage(act)
                "About the developer" -> AboutPage(act)
                else -> SectionCard("TERMS", "THIS APP IS NOT FOR SALE.\nYou may share unmodified copies at no charge. Ask the developer before modifying it.")
            }
            ScaleButton("‹  BACK TO SETTINGS") { act.settingsPage = "" }
        }
    }
}

/** A chip group bound to one saved number. */
@Composable
private fun SavedChoice(act: MainActivity, key: String, fallback: Int, names: List<String>) {
    ChoiceChips(names, act.store.int(key, fallback)) { picked -> act.store.edit { it.putInt(key, picked) } }
}

@Composable
private fun SavedToggle(act: MainActivity, title: String, key: String, fallback: Boolean = false) {
    ToggleRow(title, act.store.bool(key, fallback)) { on ->
        act.store.edit { it.putBoolean(key, on) }
        if (on) act.burst()
    }
}

@Composable
private fun SavedSlider(act: MainActivity, title: String, key: String, min: Int, max: Int, fallback: Int, color: Color? = null) {
    SettingSlider(title, act.store.int(key, fallback), min, max, color) { value -> act.store.edit { it.putInt(key, value) } }
}

@Composable
private fun ThemePage(act: MainActivity) {
    SavedChoice(act, "theme", 0, listOf("Device", "Dark", "Light"))
}

@Composable
private fun DesignPage(act: MainActivity) {
    SavedChoice(act, "style", 0, Style.all.map { it.name })
    ScaleButton("Match the app icon to these colors") { act.matchIcon() }
    Heading("TILE AND BUTTON SHAPE")
    SavedChoice(act, "shape", 0, SHAPES)
    Heading("ACCENT COLOR")
    SavedChoice(act, "accent", 0, listOf("Design") + OVERLAY_COLORS.map { it.first })
}

@Composable
private fun AnimationPage(act: MainActivity) {
    Heading("ANIMATION LEVEL")
    ChoiceChips(ANIMATION_LEVELS, act.store.motion) { picked ->
        act.store.edit { it.putInt("motion", picked).remove("calm") }
    }
    Note("Full: springy transitions and looping glow. Light: short fades, no loops. Off: no animations.")
    Heading("BLUR")
    ChoiceChips(BLUR_LEVELS, act.store.blur) { picked -> act.store.edit { it.putInt("blur", picked) } }
    Note("Blurs behind dialogs and the in-game panel. Needs Android 12 or newer, and some phones turn it off in battery saver. Off uses the least graphics power.")
    Heading("LAUNCH EFFECT")
    SavedChoice(act, "launchFx", 0, LAUNCH_EFFECTS)
    Note("Launch effects other than Fade show at the Full animation level.")
    SavedToggle(act, "Liquid glow effects in the UI", "glowUi", true)
    SavedToggle(act, "Glow burst when switching or applying", "burst", true)
}

private fun overlayColor(index: Int) =
    Color(android.graphics.Color.parseColor(OVERLAY_COLORS[index.coerceIn(0, OVERLAY_COLORS.lastIndex)].second))

@Composable
private fun MeterPage(act: MainActivity) {
    val tint = overlayColor(act.store.int("meterColor", 0))
    AndroidView(
        factory = { TextView(it) },
        update = { view ->
            act.store.version // Redraw the preview when a setting changes.
            OverlayLook.meter(view, act.prefs, 60)
        }
    )
    SavedSlider(act, "Size", "panel", 10, 28, 14, tint)
    SavedSlider(act, "Opacity %", "meterOpacity", 20, 100, 90, tint)
    SavedChoice(act, "meterColor", 0, OVERLAY_COLORS.map { it.first })
    Heading("FONT STYLE")
    SavedChoice(act, "meterFont", 0, listOf("Mono", "Condensed", "Serif", "Sans"))
    Heading("METER DESIGN")
    SavedChoice(act, "meterStyle", 0, listOf("Neon", "Minimal", "Solid", "HUD Outline"))
    Heading("DETAILS")
    SavedToggle(act, "CPU usage", "showCpu")
    SavedToggle(act, "GPU usage", "showGpu")
    SavedToggle(act, "Battery temperature", "showTemp")
    SavedToggle(act, "Frame time (ms/frame)", "showMs")
    SavedToggle(act, "Ping monitor", "pingMonitor")
    Note("Ping checks internet latency every few seconds while the overlay is active. It displays n/a when offline. CPU/GPU readings depend on device access and Shizuku support.")
}

private val STAGE = Color(0xFF333844)

@Composable
private fun CrosshairPage(act: MainActivity) {
    Note("Turn it on per game. Some games forbid overlays, so check their rules.")
    val side = act.store.int("crossSize", 28).coerceIn(12, 64)
    Box(Modifier.fillMaxWidth().height(100.dp).clip(LocalTileShape.current).background(STAGE),
        contentAlignment = Alignment.Center) {
        AndroidView(
            factory = { CrosshairView(it) },
            modifier = Modifier.size(side.dp),
            update = { view ->
                act.store.version
                OverlayLook.crosshair(view, act.prefs, view.context)
                view.alpha = act.prefs.getInt("crossOpacity", 80) / 100f
            }
        )
    }
    SavedChoice(act, "crossShape", 1, CROSSHAIR_SHAPES)
    SavedSlider(act, "Size", "crossSize", 12, 64, 28)
    SavedSlider(act, "Thickness", "crossThick", 1, 8, 3)
    SavedSlider(act, "Opacity % (80 max so taps pass through)", "crossOpacity", 20, 80, 80)
    SavedSlider(act, "Move left / right", "crossX", -100, 100, 0)
    SavedSlider(act, "Move up / down", "crossY", -100, 100, 0)
    SavedChoice(act, "crossColor", 1, OVERLAY_COLORS.map { it.first })
    ScaleButton("Import custom crosshair image") { act.importCrosshair() }
    ScaleButton("Remove imported image") { act.store.edit { it.remove("crossImageUri") } }
}

@Composable
private fun FloatingPage(act: MainActivity) {
    val selected = act.store.int("assistantColor", -1)
    val tint = if (selected < 0) MaterialTheme.colorScheme.primary else overlayColor(selected)
    Box(Modifier.fillMaxWidth().height(110.dp).clip(LocalTileShape.current).background(STAGE),
        contentAlignment = Alignment.Center) {
        AndroidView(
            factory = { FrameLayout(it) },
            update = { stage ->
                act.store.version
                val pixels = Floating.bubblePixels(stage.context, act.prefs)
                stage.removeAllViews()
                stage.addView(Floating.bubble(stage.context, act.prefs), FrameLayout.LayoutParams(pixels, pixels))
            }
        )
    }
    Heading("PANEL SHAPE")
    SavedChoice(act, "panelShape", 0, listOf("Cut Corners", "Rounded", "Sharp", "Soft Rounded"))
    Heading("OPEN IT WITH")
    SavedChoice(act, "assistantStyle", 0, listOf("Floating button", "Sidebar"))
    SectionCard("SIDEBAR", "A slim tab on the left edge. Tap it or swipe it to the right to open the panel. Drag it up or down to move it.")
    SavedSlider(act, "Size", "bubbleSize", 36, 80, 48, tint)
    SavedSlider(act, "Opacity % (10 is the lowest)", "bubbleOpacity", 10, 100, 90, tint)
    Heading("FLOATING WINDOW / SIDEBAR COLOR")
    ChoiceChips(listOf("Theme accent") + OVERLAY_COLORS.map { it.first }, selected + 1) { picked ->
        act.store.edit { it.putInt("assistantColor", picked - 1) }
    }
    SectionCard("HOW TO USE", "Turn on the floating assistant inside a game's settings. While playing, tap the floating assistant to open its panel, or drag it to move it. Resolution changes need Apply, which restarts the game.")
}

@Composable
private fun BackupPage(act: MainActivity) {
    SectionCard("SAVE OR MOVE YOUR SETTINGS", "Export saves your app settings and per-game settings to the Downloads folder. Copy that file to another phone and import it there.")
    ScaleButton("Export to Downloads", primary = true) { act.exportBackup() }
    ScaleButton("Import a backup file") { act.importBackup() }
}

@Composable
private fun DevicePage(act: MainActivity) {
    Note("Read-only hardware and graphics information. Values are reported by Android and may be unavailable on some devices.")
    val items = remember { DeviceDiagnostics.collect(act) }
    items.forEach { item ->
        ScaleCard(Modifier.fillMaxWidth(), lit = item.label == "Chipset / SoC") {
            Text(item.label.uppercase(), style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary)
            Text(item.value)
        }
    }
}

@Composable
private fun GuidePage(act: MainActivity) {
    SectionCard("IF SHIZUKU KEEPS STOPPING", "1. Set Shizuku battery use to Unrestricted and allow it to autostart.\n2. Keep USB debugging on.\n3. Do not swipe Shizuku away from recent apps.\nStart it again after every reboot.")
    ScaleButton("Open Shizuku app settings") { act.openShizukuSettings() }
    SectionCard("YOU NEED", "• Shizuku app\n• For PC: USB cable and SDK Platform-Tools")
    SectionCard("WITH PC (use PowerShell, not CMD)",
        "1. Phone: turn on Developer options and USB debugging.\n" +
            "2. Connect the cable and allow the prompt.\n" +
            "3. In Shizuku, open \"Start by connecting to a computer\" and view the command.\n" +
            "4. PC: open the platform-tools folder in PowerShell.\n" +
            "5. Run that command, typing .\\adb instead of adb.\n" +
            "6. Unplug. Leave USB debugging on.")
    SectionCard("WITHOUT PC (needs Wi-Fi connected)", "In Shizuku, use Wireless debugging: Pairing, then Start.")
    SectionCard("THEN", "Menu tab > tap the status bar > Allow.\nAdd an app, open its settings, then press PLAY.")
    SectionCard("REMEMBER", "Start Shizuku again after every reboot.\nDeveloper options: tap Build number 7 times.")
}

@Composable
private fun MaintenancePage(act: MainActivity) {
    ScaleButton("Reset all games") {
        act.message("RESET ALL", "Restores resolution and presets for every game, and turns battery saver off. Your app list stays.", "Reset all") { act.resetAll() }
    }
    ScaleButton("Setup walkthrough") { act.walkthrough() }
    ScaleButton("Reset app to default") {
        act.message("RESET APP", "Erases your game list and app settings. Use Reset all games first, so no game keeps changed settings.", "Erase") { act.resetApp() }
    }
}

@Composable
private fun AboutPage(act: MainActivity) {
    SectionCard("ABOUT", "Scale Launcher ${BuildConfig.VERSION_NAME}\nDeveloper: Jed Bryan Fierro\nCore launcher features work offline. Internet speed testing requires a connection; Standard mode needs no root.")
    SectionCard("SIGNATURE", if (Official.signedByDeveloper(act)) "Official release." else "Test build: not signed with the release key.")
    SectionCard("CONTACT", "Email: fierrojed24@gmail.com")
    ScaleButton("Send an email", primary = true) { act.email() }
    ScaleButton("Copy email address") { act.copyEmail() }
}
