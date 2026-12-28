package com.scalelauncher.app

import android.content.pm.PackageManager
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import rikka.shizuku.Shizuku
import java.util.Locale
import kotlin.concurrent.thread

private const val PC_STEPS = "Turn on USB debugging and connect the cable. In Shizuku, view the command " +
    "under \"Start by connecting to a computer\". Run it in PowerShell (not CMD) from the platform-tools " +
    "folder, typing .\\adb instead of adb."
private const val PHONE_STEPS = "With Wi-Fi connected, turn on Wireless debugging. In Shizuku tap Pairing, then Start."

@Composable
private fun Window(onClose: () -> Unit, scroll: Boolean = true, content: @Composable ColumnScope.() -> Unit) {
    Dialog(onClose) {
        Surface(
            modifier = Modifier.widthIn(max = 520.dp).fillMaxWidth(),
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Column(
                Modifier.then(if (scroll) Modifier.verticalScroll(rememberScrollState()) else Modifier).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                content = content
            )
        }
    }
}

@Composable
fun Popups(app: MainActivity) {
    val close = { app.popup = null }
    when (val popup = app.popup) {
        null -> {}
        is Popup.Message -> Window(close) {
            SectionTitle(popup.title)
            Text(popup.text)
            popup.action?.let { ActionButton(it, primary = true) { app.popup = null; popup.run() } }
            ActionButton("Close", onClick = close)
        }
        is Popup.Game -> GameSheet(app, popup.app, popup.returnTab)
        Popup.PickApp -> PickApp(app)
        Popup.Walkthrough -> Walkthrough(app)
        Popup.ChoosePath -> Window(close) {
            SectionTitle("Choose your path")
            Text("How will you start Shizuku?")
            listOf("On this phone (Wi-Fi, Android 11+)", "With a PC (ADB)").forEachIndexed { i, name ->
                ActionButton(name) {
                    app.prefs.edit { putInt("path", i) }
                    app.popup = Popup.Walkthrough
                }
            }
            ActionButton("Skip", onClick = close)
        }
        Popup.SpeedTest -> SpeedTest(app)
    }
}

@Composable
private fun Walkthrough(app: MainActivity) {
    val close = { app.popup = null }
    val revision = app.prefs.revision
    var checks by remember { mutableIntStateOf(0) }
    val done = remember(revision, checks) {
        val installed = app.packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api") != null
        val running = Shizuku.pingBinder()
        listOf(
            installed, running,
            running && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED,
            Settings.canDrawOverlays(app)
        )
    }
    val step = done.indexOf(false)
    val names = listOf("Shizuku installed", "Shizuku running", "Access allowed", "Display over other apps (optional)")
    Window(close) {
        SectionTitle("Setup")
        names.forEachIndexed { i, name -> Text((if (done[i]) "✅ " else "⬜ ") + name) }
        Note(listOf(
            "Install the Shizuku app, then check again.",
            if (app.prefs.int("path", 0) == 1) PC_STEPS else PHONE_STEPS,
            "Tap the button and choose Allow.",
            "Needed for the FPS meter and crosshair.",
            "You're ready. Add a game and press PLAY."
        )[if (step < 0) 4 else step])
        if (step == 1) ActionButton("Open Shizuku", primary = true) { app.openShizuku() }
        if (step == 2) ActionButton("Allow access", primary = true) { app.connectShizuku() }
        if (step == 3) ActionButton("Open permission", primary = true) { app.openOverlayPermission() }
        if (step >= 0) ActionButton("Check again") { checks++ }
        ActionButton("Change path") { app.popup = Popup.ChoosePath }
        ActionButton("Close", onClick = close)
    }
}

@Composable
private fun PickApp(app: MainActivity) {
    var search by remember { mutableStateOf("") }
    val added = app.added()
    val shown = app.apps.values
        .filter { it.pkg !in added && it.name.contains(search.trim(), ignoreCase = true) }
        .sortedWith(compareBy<App> { !it.isGame }.thenBy { it.name.lowercase() })
    Window({ app.popup = null }, scroll = false) {
        SectionTitle("Add app")
        OutlinedTextField(search, { search = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Search") })
        LazyColumn(Modifier.heightIn(max = 420.dp)) {
            items(shown, key = { it.pkg }) { item ->
                Row(
                    Modifier.fillMaxWidth().clickable { app.addApp(item.pkg); app.popup = null }.padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AppIconImage(item.art, 48.dp)
                    Spacer(Modifier.width(14.dp))
                    Column {
                        Text(item.name)
                        if (!item.isGame) Note("Not marked as game")
                    }
                }
            }
        }
    }
}

@Composable
private fun GameSheet(app: MainActivity, game: App, returnTab: Int) {
    val prefs = app.prefs
    val raw = prefs.raw
    val pkg = game.pkg
    val min = GameCommands.minPercent
    var percent by remember(pkg) { mutableIntStateOf(raw.getInt(pkg, 100).coerceIn(min, 100)) }
    var preset by remember(pkg) { mutableIntStateOf(raw.getInt("preset:$pkg", 0).coerceIn(0, 3)) }
    var meter by remember(pkg) { mutableStateOf(raw.getBoolean("meter:$pkg", false)) }
    var cross by remember(pkg) { mutableStateOf(raw.getBoolean("cross:$pkg", false)) }
    var favorite by remember(pkg) { mutableStateOf(raw.getBoolean("fav:$pkg", false)) }
    var floating by remember(pkg) { mutableStateOf(raw.getBoolean("float:$pkg", false)) }
    val connected = prefs.revision.let { Shell.service != null }

    fun save() {
        prefs.edit {
            putInt(pkg, percent)
            putInt("preset:$pkg", preset)
            putBoolean("meter:$pkg", meter)
            putBoolean("cross:$pkg", cross)
            putBoolean("fav:$pkg", favorite)
            putBoolean("float:$pkg", floating)
        }
    }

    Window({ app.popup = null }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AppIconImage(game.art, 56.dp)
            Spacer(Modifier.width(12.dp))
            Text(game.name, style = MaterialTheme.typography.titleLarge)
        }
        if (app.tunable(game)) {
            if (!connected) Note("Advanced resolution controls require Shizuku. You can still launch this game in Standard mode.")
            SectionTitle("Resolution")
            IntSlider(
                "Render resolution", percent, min..100, step = 5, enabled = connected,
                valueText = if (percent == 100) "Full" else "$percent%"
            ) { percent = it }
        } else Note(
            if (game.isGame) "Resolution scaling needs Android 12 or newer."
            else "This app is not listed as a game, so resolution scaling is unavailable."
        )
        SectionTitle("Preset")
        Choices(PRESETS, preset, enabled = connected) { preset = it }
        Note(listOf(
            "No extra changes.",
            "Battery saver off (requires Shizuku).",
            "Performance mode and one-time game optimization (requires Shizuku).",
            "Phone battery saver while the game is in front. It may not turn on while charging."
        )[preset])
        ToggleRow("Live FPS meter", meter) { meter = it }
        ToggleRow("Crosshair", cross) { cross = it }
        ToggleRow("★ Favorite", favorite) { favorite = it }
        ToggleRow("Floating assistant", floating) { floating = it }
        ActionButton("▶  PLAY", primary = true) { save(); app.popup = null; app.play(game) }
        ActionButton("Save") { save(); app.popup = null }
        ActionButton("Remove") { app.popup = null; app.remove(pkg) }
        ActionButton("Back") { app.popup = null; app.tab = returnTab }
    }
}

private fun pingColor(ms: Long) = when {
    ms <= 90L -> Color(0xFF41DC82)
    ms <= 198L -> Color(0xFFF5C837)
    else -> Color(0xFFF54B50)
}

@Composable
private fun SpeedTest(app: MainActivity) {
    var running by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<NetworkProbe.Result?>(null) }
    fun format(value: Double?, unit: String, missing: String) =
        value?.let { String.format(Locale.US, "%.2f $unit", it) } ?: missing

    Window({ app.popup = null }) {
        SectionTitle("Internet speed test")
        Note("Measures your connection using Cloudflare's public speed-test service. Results depend on network conditions and server distance.")
        if (running) LinearProgressIndicator(Modifier.fillMaxWidth())
        else LinearProgressIndicator({ if (result == null) 0f else 1f }, Modifier.fillMaxWidth())
        val r = result
        Panel {
            Reading("Ping", if (running) "Testing…" else if (r == null) "-- ms" else r.pingMs?.let { "$it ms" } ?: "n/a",
                r?.pingMs?.let { pingColor(it) })
            Reading("Download", if (running) "Testing…" else if (r == null) "-- Mbps" else format(r.downloadMbps, "Mbps", "Failed"))
            Reading("Upload", if (running) "Testing…" else if (r == null) "-- Mbps" else format(r.uploadMbps, "Mbps", "Failed"))
            Reading("Jitter", if (running) "Testing…" else if (r == null) "-- ms" else format(r.jitterMs, "ms", "n/a"))
        }
        Note(
            when {
                running -> "Testing connection… keep this window open."
                r == null -> "Ready to test"
                r.downloadMbps == null && r.uploadMbps == null -> "Test failed. Check your internet connection and try again."
                else -> "Test complete."
            }
        )
        Spacer(Modifier.height(4.dp))
        ActionButton("Start test", primary = true, enabled = !running) {
            running = true
            result = null
            thread {
                val measured = NetworkProbe.test()
                app.runOnUiThread {
                    result = measured
                    running = false
                }
            }
        }
        ActionButton("Back") { app.popup = null }
    }
}

@Composable
private fun Reading(name: String, value: String, color: Color? = null) {
    Row(Modifier.fillMaxWidth()) {
        Text(name, Modifier.weight(1f))
        Text(value, color = color ?: MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleMedium)
    }
}
