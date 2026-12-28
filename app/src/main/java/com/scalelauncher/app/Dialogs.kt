package com.scalelauncher.app

import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlin.concurrent.thread
import kotlin.math.roundToInt

private const val PC_STEPS = "Turn on USB debugging and connect the cable. In Shizuku, view the command " +
    "under \"Start by connecting to a computer\". Run it in PowerShell (not CMD) from the platform-tools " +
    "folder, typing .\\adb instead of adb."
private const val PHONE_STEPS = "With Wi-Fi connected, turn on Wireless debugging. In Shizuku tap Pairing, then Start."

@Composable
fun AppDialogs(act: MainActivity) {
    val dialog = act.dialog ?: return
    val close = { act.dialog = null }
    // A new key for each dialog, so one never inherits another's state.
    key(dialog) {
        when (dialog) {
            is AppDialog.Message -> MessageDialog(dialog, close)
            is AppDialog.Game -> GameDialog(act, dialog.app, close)
            AppDialog.AddApp -> AddAppDialog(act, close)
            AppDialog.SpeedTest -> SpeedTestDialog(close)
            AppDialog.Walkthrough -> WalkthroughDialog(act, close)
            AppDialog.ChoosePath -> ChoosePathDialog(act, close)
        }
    }
}

@Composable
private fun MessageDialog(dialog: AppDialog.Message, close: () -> Unit) {
    Sheet(close) {
        Heading(dialog.title)
        Text(dialog.text)
        if (dialog.action != null) ScaleButton(dialog.action, primary = true) { close(); dialog.run() }
        ScaleButton("Close") { close() }
    }
}

@Composable
private fun AddAppDialog(act: MainActivity, close: () -> Unit) {
    var query by remember { mutableStateOf("") }
    val added = act.store.set("added")
    val shown = act.apps.values
        .filter { it.pkg !in added && it.name.contains(query.trim(), ignoreCase = true) }
        .sortedWith(compareBy<GameApp> { !it.isGame }.thenBy { it.name.lowercase() })
    val listHeight = (LocalConfiguration.current.screenHeightDp * 0.5f).dp
    Sheet(close, scroll = false) {
        Heading("ADD APP")
        OutlinedTextField(value = query, onValueChange = { query = it }, modifier = Modifier.fillMaxWidth(),
            singleLine = true, label = { Text("Search") }, leadingIcon = { Icon(Icons.Filled.Search, null) })
        LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false).heightIn(max = listHeight)) {
            items(shown, key = { it.pkg }) { app ->
                Row(
                    Modifier.fillMaxWidth().clickable { act.addApp(app.pkg); close() }.padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AppImage(app.pkg, Modifier.size(46.dp))
                    Column(Modifier.padding(start = 14.dp)) {
                        Text(app.name)
                        if (!app.isGame) Note("(not marked as game)")
                    }
                }
            }
        }
    }
}

private val PRESET_NOTES = listOf(
    "No extra changes.",
    "Battery saver off (requires Shizuku).",
    "Performance mode and one-time game optimization (requires Shizuku).",
    "Phone battery saver while the game is in front. It may not turn on while charging."
)

@Composable
private fun GameDialog(act: MainActivity, app: GameApp, close: () -> Unit) {
    val pkg = app.pkg
    val prefs = act.prefs
    val min = GameCommands.minPercent
    var percent by remember { mutableIntStateOf(prefs.getInt(pkg, 100).coerceIn(min, 100)) }
    var preset by remember { mutableIntStateOf(prefs.getInt("preset:$pkg", 0).coerceIn(0, PRESETS.lastIndex)) }
    var meter by remember { mutableStateOf(prefs.getBoolean("meter:$pkg", false)) }
    var cross by remember { mutableStateOf(prefs.getBoolean("cross:$pkg", false)) }
    var favorite by remember { mutableStateOf(prefs.getBoolean("fav:$pkg", false)) }
    var floating by remember { mutableStateOf(prefs.getBoolean("float:$pkg", false)) }
    val connected = act.connected

    fun save() {
        prefs.edit().putInt(pkg, percent)
            .putInt("preset:$pkg", preset).putBoolean("meter:$pkg", meter)
            .putBoolean("cross:$pkg", cross).putBoolean("fav:$pkg", favorite)
            .putBoolean("float:$pkg", floating).apply()
    }

    fun flip(on: Boolean): Boolean {
        if (on) act.burst()
        return on
    }

    Sheet(close) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AppImage(pkg, Modifier.size(56.dp))
            Text(app.name, Modifier.padding(start = 14.dp), style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
        }
        if (act.tunable(app)) {
            if (!connected) Note("Advanced resolution controls require Shizuku. You can still launch this game in Standard mode.")
            Heading("RESOLUTION")
            Text(if (percent == 100) "Full resolution" else "$percent% resolution")
            val steps = (100 - min) / 5
            Slider(
                value = ((percent - min) / 5).toFloat(),
                onValueChange = { percent = min + it.roundToInt() * 5 },
                valueRange = 0f..steps.toFloat(),
                steps = steps - 1,
                enabled = connected
            )
        } else Note(
            if (app.isGame) "Resolution scaling needs Android 12 or newer."
            else "This app is not listed as a game, so resolution scaling is unavailable."
        )
        Heading("PRESET")
        ChoiceChips(PRESETS, preset, enabled = connected) { preset = it }
        Note(PRESET_NOTES[preset])
        ToggleRow("Live FPS meter", meter) { meter = it }
        ToggleRow("Crosshair", cross) { cross = flip(it) }
        ToggleRow("★ Favorite", favorite) { favorite = flip(it) }
        ToggleRow("Floating assistant", floating) { floating = flip(it) }
        ScaleButton("▶ PLAY", primary = true) { save(); close(); act.play(app) }
        ScaleButton("Save") { save(); close() }
        ScaleButton("Remove") { close(); act.remove(pkg) }
        ScaleButton("Back") { close() }
    }
}

private val GOOD = Color(0xFF2DD273)
private val FAIR = Color(0xFFE6B432)
private val BAD = Color(0xFFEB4141)

@Composable
private fun SpeedTestDialog(close: () -> Unit) {
    var running by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<NetworkProbe.Result?>(null) }

    @Composable
    fun reading(name: String, value: String?, color: Color) {
        ScaleCard(Modifier.fillMaxWidth()) {
            Text("$name     " + (if (running) "Testing…" else value ?: "--"), color = color)
        }
    }

    Sheet(close) {
        Heading("INTERNET SPEED TEST")
        Note("Measures your connection using Cloudflare's public speed-test service. Results depend on network conditions and server distance.")
        Note(if (running) "TEST IN PROGRESS" else if (result != null) "TEST FINISHED" else "READY")
        if (running) LinearProgressIndicator(Modifier.fillMaxWidth())
        else LinearProgressIndicator(progress = { if (result != null) 1f else 0f }, modifier = Modifier.fillMaxWidth())
        val accent = MaterialTheme.colorScheme.primary
        val done = result
        val ping = done?.pingMs
        reading("PING", done?.let { ping?.let { "$it ms" } ?: "n/a" },
            if (ping == null) accent else if (ping <= 90L) GOOD else if (ping <= 198L) FAIR else BAD)
        reading("DOWNLOAD", done?.let { r -> r.downloadMbps?.let { String.format(Locale.US, "%.2f Mbps", it) } ?: "Failed" }, accent)
        reading("UPLOAD", done?.let { r -> r.uploadMbps?.let { String.format(Locale.US, "%.2f Mbps", it) } ?: "Failed" }, accent)
        reading("JITTER", done?.let { r -> r.jitterMs?.let { String.format(Locale.US, "%.1f ms", it) } ?: "n/a" }, accent)
        Note(
            if (running) "Testing connection… keep this window open."
            else if (done == null) "Ready to test"
            else if (done.downloadMbps == null && done.uploadMbps == null) "Test failed. Check your internet connection and try again."
            else "Test complete."
        )
        ScaleButton("START TEST", primary = true, enabled = !running) {
            running = true
            result = null
            thread {
                val measured = runCatching { NetworkProbe.test() }.getOrDefault(NetworkProbe.Result(null, null, null, null))
                // Compose state can safely be written from a background thread.
                result = measured
                running = false
            }
        }
        ScaleButton("BACK") { close() }
    }
}

@Composable
private fun WalkthroughDialog(act: MainActivity, close: () -> Unit) {
    var checks by remember { mutableIntStateOf(0) }
    val refresh = act.resumeTick + checks
    val connected = act.connected
    val done = remember(refresh, connected) {
        listOf(act.shizukuInstalled(), rikka.shizuku.Shizuku.pingBinder(), act.shizukuReady(),
            Settings.canDrawOverlays(act))
    }
    val names = listOf("Shizuku installed", "Shizuku running", "Access allowed", "Display over other apps (optional)")
    val step = done.indexOf(false)
    Sheet(close) {
        Heading("SETUP")
        Text(names.indices.joinToString("\n") { (if (done[it]) "✅ " else "⬜ ") + names[it] })
        Note(
            listOf(
                "Install the Shizuku app, then check again.",
                if (act.store.int("path", 0) == 1) PC_STEPS else PHONE_STEPS,
                "Tap the button and choose Allow.",
                "Needed for the FPS meter and crosshair.",
                "You're ready. Add a game and press PLAY."
            )[if (step < 0) 4 else step]
        )
        if (step == 1) ScaleButton("Open Shizuku", primary = true) { act.openShizuku() }
        if (step == 2) ScaleButton("Allow access", primary = true) { act.connectShizuku() }
        if (step == 3) ScaleButton("Open permission", primary = true) { act.openOverlayPermission() }
        if (step >= 0) ScaleButton("Check again") { checks++ }
        ScaleButton("Change path") { act.dialog = AppDialog.ChoosePath }
        ScaleButton("Close") { close() }
    }
}

@Composable
private fun ChoosePathDialog(act: MainActivity, close: () -> Unit) {
    Sheet(close) {
        Heading("CHOOSE YOUR PATH")
        Text("How will you start Shizuku?")
        listOf("On this phone (Wi-Fi, Android 11+)", "With a PC (ADB)").forEachIndexed { index, name ->
            ScaleButton(name) {
                act.store.edit { it.putInt("path", index) }
                act.dialog = AppDialog.Walkthrough
            }
        }
        ScaleButton("Skip") { close() }
    }
}
