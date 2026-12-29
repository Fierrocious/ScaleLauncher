package com.scalelauncher.app

import android.view.View
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.TextView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

private val PAGES = listOf(
    Triple("Animations", "Motion, blur and launch effect", R.drawable.tile_motion),
    Triple("FPS meter", "Size, color, font and readings", R.drawable.tile_meter),
    Triple("Crosshair", "Shape, color and position", R.drawable.tile_cross),
    Triple("Floating assistant", "Button, sidebar and panel", R.drawable.tile_bolt),
    Triple("Backup", "Export and import settings", R.drawable.tile_backup),
    Triple("Device Information", "Hardware and graphics", R.drawable.tile_tools),
    Triple("Guide and Setup", "Shizuku instructions", R.drawable.tile_terms),
    Triple("Maintenance", "Reset and walkthrough", R.drawable.tile_restart),
    Triple("About the developer", "Contact and signature", R.drawable.tile_author),
    Triple("Terms", "Sharing rules", R.drawable.tile_terms)
)

private fun hex(value: String) = Color(android.graphics.Color.parseColor(value))
private val SWATCHES = OVERLAY_COLORS.map { hex(it.second) }
private val NAMES = OVERLAY_COLORS.map { it.first }

@Composable
fun SettingsScreen(app: MainActivity) {
    val page = app.settingsPage
    // A fresh scroll position for every page.
    key(page) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (PAGES.none { it.first == page }) {
                Header("SETTINGS")
                val motion = Motion.level(app.prefs.raw)
                PAGES.forEach { (name, detail, icon) ->
                    PressCard(motion, Modifier.fillMaxWidth(), { app.settingsPage = name }) {
                        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(painterResource(icon), null, Modifier.size(28.dp), tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(16.dp))
                            Column(Modifier.weight(1f)) {
                                Text(name, style = MaterialTheme.typography.titleMedium)
                                Note(detail)
                            }
                            Text("›", style = MaterialTheme.typography.titleLarge)
                        }
                    }
                }
            } else {
                TextButton({ app.settingsPage = "" }) { Text("‹  Back to Settings") }
                SectionTitle(page)
                when (page) {
                    "Animations" -> AnimationPage(app.prefs)
                    "FPS meter" -> MeterPage(app.prefs)
                    "Crosshair" -> CrosshairPage(app)
                    "Floating assistant" -> FloatingPage(app.prefs)
                    "Backup" -> {
                        InfoCard("Save or move your settings", "Export saves your app settings and per-game settings to the Downloads folder. Copy that file to another phone and import it there.")
                        ActionButton("Export to Downloads", primary = true) { app.exportBackup() }
                        ActionButton("Import a backup file") { app.pickBackup() }
                    }
                    "Device Information" -> DevicePage(app)
                    "Guide and Setup" -> GuidePage(app)
                    "Maintenance" -> {
                        ActionButton("Reset all games") {
                            app.message("RESET ALL", "Restores resolution and presets for every game, and turns battery saver off. Your app list stays.", "Reset all") { app.resetAll() }
                        }
                        ActionButton("Setup walkthrough") { app.walkthrough() }
                        ActionButton("Reset app to default") {
                            app.message("RESET APP", "Erases your game list and app settings. Use Reset all games first, so no game keeps changed settings.", "Erase") { app.resetApp() }
                        }
                    }
                    "About the developer" -> {
                        InfoCard("About", "Scale Launcher ${BuildConfig.VERSION_NAME}\nDeveloper: Jed Bryan Fierro\nCore launcher features work offline. Internet speed testing requires a connection; Standard mode needs no root.")
                        InfoCard("Signature", remember { if (Official.signedByDeveloper(app)) "Official release." else "Test build: not signed with the release key." })
                        InfoCard("Contact", "Email: fierrojed24@gmail.com")
                        ActionButton("Send an email", primary = true) { app.sendEmail() }
                        ActionButton("Copy email address") { app.copyEmail() }
                    }
                    "Terms" -> InfoCard("Terms", "THIS APP IS NOT FOR SALE.\nYou may share unmodified copies at no charge. Ask the developer before modifying it.")
                }
            }
        }
    }
}

@Composable
private fun AnimationPage(prefs: Prefs) {
    Panel {
        Text("Animation level", style = MaterialTheme.typography.titleMedium)
        Choices(ANIMATION_LEVELS, prefs.revision.let { Motion.level(prefs.raw) }) {
            prefs.edit { putInt("motion", it); remove("calm") }
        }
        Note("Light stops the looping effects to save battery. Off removes transitions.")
    }
    Panel {
        Text("Artwork blur", style = MaterialTheme.typography.titleMedium)
        Choices(BLUR_LEVELS, prefs.int("blur", 0)) { prefs.edit { putInt("blur", it) } }
        Note("Blur needs Android 12 or newer. Older phones show a soft tint instead.")
    }
    Panel {
        Text("Launch effect", style = MaterialTheme.typography.titleMedium)
        Choices(LAUNCH_EFFECTS, prefs.int("launchFx", 0)) { prefs.edit { putInt("launchFx", it) } }
    }
}

@Composable
private fun Setting(
    prefs: Prefs, title: String, key: String, range: IntRange, start: Int,
    color: Color = MaterialTheme.colorScheme.primary
) {
    IntSlider(title, prefs.int(key, start), range, color) { prefs.edit { putInt(key, it) } }
}

@Composable
private fun Stage(content: @Composable () -> Unit) {
    Box(
        Modifier.fillMaxWidth().height(120.dp).clip(RoundedCornerShape(18.dp)).background(Color(0xFF333844)),
        contentAlignment = Alignment.Center
    ) { content() }
}

@Composable
private fun MeterPage(prefs: Prefs) {
    val color = SWATCHES[prefs.int("meterColor", 0).coerceIn(0, SWATCHES.lastIndex)]
    Stage {
        AndroidView(factory = { TextView(it) }, update = {
            prefs.revision
            OverlayLook.meter(it, prefs.raw, 60)
        })
    }
    Panel {
        Setting(prefs, "Size", "panel", 10..28, 14, color)
        Setting(prefs, "Opacity %", "meterOpacity", 20..100, 90, color)
        Text("Color")
        Choices(NAMES, prefs.int("meterColor", 0), dots = SWATCHES) { prefs.edit { putInt("meterColor", it) } }
    }
    Panel {
        Text("Font style")
        Choices(listOf("Mono", "Condensed", "Serif", "Sans"), prefs.int("meterFont", 0)) { prefs.edit { putInt("meterFont", it) } }
        Text("Meter design")
        Choices(listOf("Neon", "Minimal", "Solid", "HUD Outline"), prefs.int("meterStyle", 0)) { prefs.edit { putInt("meterStyle", it) } }
    }
    Panel {
        listOf(
            "showCpu" to "CPU usage", "showTemp" to "Battery temperature",
            "showMs" to "Frame time (ms/frame)", "pingMonitor" to "Ping monitor"
        ).forEach { (key, name) ->
            ToggleRow(name, prefs.bool(key)) { prefs.edit { putBoolean(key, it) } }
        }
        Note("Ping checks internet latency every few seconds while the overlay is active. It displays n/a when offline. CPU readings depend on device access and Shizuku support.")
    }
}

@Composable
private fun CrosshairPage(app: MainActivity) {
    val prefs = app.prefs
    val color = SWATCHES[prefs.int("crossColor", 1).coerceIn(0, SWATCHES.lastIndex)]
    Note("Turn it on per game. Some games forbid overlays, so check their rules.")
    Stage {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { FrameLayout(it).apply { addView(CrosshairView(it)) } },
            update = { frame ->
                prefs.revision
                val view = frame.getChildAt(0) as CrosshairView
                val side = OverlayLook.crosshair(view, prefs.raw, app)
                view.layoutParams = FrameLayout.LayoutParams(side, side, Gravity.CENTER)
                view.alpha = prefs.raw.getInt("crossOpacity", 80) / 100f
            }
        )
    }
    Panel {
        Choices(CROSSHAIR_SHAPES, prefs.int("crossShape", 1)) { prefs.edit { putInt("crossShape", it) } }
        Setting(prefs, "Size", "crossSize", 12..64, 28, color)
        Setting(prefs, "Thickness", "crossThick", 1..8, 3, color)
        Setting(prefs, "Opacity % (80 max so taps pass through)", "crossOpacity", 20..80, 80, color)
        Setting(prefs, "Move left / right", "crossX", -100..100, 0, color)
        Setting(prefs, "Move up / down", "crossY", -100..100, 0, color)
        Text("Color")
        Choices(NAMES, prefs.int("crossColor", 1), dots = SWATCHES) { prefs.edit { putInt("crossColor", it) } }
    }
    ActionButton("Import custom crosshair image") { app.pickCrosshair() }
    ActionButton("Remove imported image") { prefs.edit { remove("crossImageUri") } }
}

@Composable
private fun FloatingPage(prefs: Prefs) {
    val picked = prefs.int("assistantColor", -1).coerceIn(-1, SWATCHES.lastIndex)
    val color = if (picked < 0) Brand else SWATCHES[picked]
    Stage {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { FrameLayout(it) },
            update = { frame ->
                prefs.revision
                val side = Floating.bubblePixels(frame.context, prefs.raw)
                val dp = frame.resources.displayMetrics.density
                frame.removeAllViews()
                val style = prefs.raw.getInt("assistantStyle", 0)
                if (style == 0) {
                    frame.addView(Floating.bubble(frame.context, prefs.raw), FrameLayout.LayoutParams(side, side, Gravity.CENTER))
                } else frame.addView(
                    View(frame.context).apply {
                        setBackgroundColor(Floating.assistantColor(prefs.raw))
                        alpha = prefs.raw.getInt("bubbleOpacity", 90) / 100f
                    },
                    FrameLayout.LayoutParams(
                        ((if (style == 2) 5 else 18) * dp).toInt(),
                        side + ((if (style == 2) 16 else 40) * dp).toInt(), Gravity.CENTER
                    )
                )
            }
        )
    }
    Panel {
        Text("Panel shape")
        Choices(listOf("Cut Corners", "Rounded", "Sharp", "Soft Rounded"), prefs.int("panelShape", 0)) { prefs.edit { putInt("panelShape", it) } }
        Text("Open it with")
        Choices(listOf("Floating button", "Sidebar", "Beacon bar"), prefs.int("assistantStyle", 0)) { prefs.edit { putInt("assistantStyle", it) } }
        Note("Sidebar is a slim tab and Beacon bar is a small line, both on the left edge. Tap or swipe right to open the panel. Drag up or down to move it.")
        Setting(prefs, "Size", "bubbleSize", 36..80, 48, color)
        Setting(prefs, "Opacity % (10 is the lowest)", "bubbleOpacity", 10..100, 90, color)
    }
    Panel {
        Text("Floating window / sidebar color")
        Choices(listOf("Default") + NAMES, picked + 1, dots = listOf<Color?>(Brand) + SWATCHES) {
            prefs.edit { putInt("assistantColor", it - 1) }
        }
    }
    InfoCard("How to use", "Turn on the floating assistant inside a game's settings. While playing, tap the floating assistant to open its panel, or drag it to move it. Resolution changes need Apply, which restarts the game.")
}

@Composable
private fun DevicePage(app: MainActivity) {
    Note("Read-only hardware and graphics information. Values are reported by Android and may be unavailable on some devices.")
    val items = remember { DeviceDiagnostics.collect(app) }
    Panel {
        items.forEach {
            Column {
                Note(it.label.uppercase())
                Text(it.value)
            }
        }
    }
}

@Composable
private fun GuidePage(app: MainActivity) {
    InfoCard("If Shizuku keeps stopping", "1. Set Shizuku battery use to Unrestricted and allow it to autostart.\n2. Keep USB debugging on.\n3. Do not swipe Shizuku away from recent apps.\nStart it again after every reboot.")
    ActionButton("Open Shizuku app settings") { app.openShizukuSettings() }
    InfoCard("You need", "• Shizuku app\n• For PC: USB cable and SDK Platform-Tools")
    InfoCard("With PC (use PowerShell, not CMD)",
        "1. Phone: turn on Developer options and USB debugging.\n" +
        "2. Connect the cable and allow the prompt.\n" +
        "3. In Shizuku, open \"Start by connecting to a computer\" and view the command.\n" +
        "4. PC: open the platform-tools folder in PowerShell.\n" +
        "5. Run that command, typing .\\adb instead of adb.\n" +
        "6. Unplug. Leave USB debugging on.")
    InfoCard("Without PC (needs Wi-Fi connected)", "In Shizuku, use Wireless debugging: Pairing, then Start.")
    InfoCard("Then", "Menu tab > tap the status card > Allow.\nAdd an app, open its settings, then press PLAY.")
    InfoCard("Remember", "Start Shizuku again after every reboot.\nDeveloper options: tap Build number 7 times.")
}
