package com.scalelauncher.app.boost

import android.Manifest
import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import com.scalelauncher.app.MainActivity
import com.scalelauncher.app.R
import com.scalelauncher.app.Shell
import com.scalelauncher.app.adb.AdbKeys
import com.scalelauncher.app.adb.AdbManager
import com.scalelauncher.app.adb.PairingService

private fun MainActivity.task(job: () -> String?) {
    Boost.worker.execute {
        val message = runCatching(job).getOrElse { it.message ?: "That did not work" }
        runOnUiThread { message?.let { toast(it) }; if (!isFinishing) showPage() }
    }
}

private fun MainActivity.settingsScreen(action: String, forApp: Boolean = true) {
    val intent = Intent(action)
    if (forApp) intent.data = Uri.parse("package:$packageName")
    runCatching { startActivity(intent) }.onFailure { toast("Open this in Android Settings") }
}

fun MainActivity.askNotifications() {
    if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
        requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 7)
    }
}

private fun MainActivity.boostCard(title: String, build: LinearLayout.() -> Unit) {
    page.addView(column().apply {
        background = box()
        setPadding(14.dp(), 12.dp(), 14.dp(), 14.dp())
        addView(heading(title))
        build()
    }, full(12))
}

fun MainActivity.boostPage() {
    val prefs = Boost.prefs(this)
    val engine = Boost.engine(this)
    val pending = engine.pending()

    boostCard("RESTORE") {
        addView(label(if (pending.isEmpty()) "Nothing is changed right now." else
            "${pending.size} change(s) waiting to be restored:\n" + pending.joinToString("\n") {
                "• " + (Tweaks.find(it.tweak)?.title ?: it.tweak) + if (it.isSetting) " (${it.key})" else ""
            }, 13f), full(6))
        addView(button("RESTORE ALL", pending.isNotEmpty()) {
            BoostService.restoreAll(this@boostPage)
            task {
                val left = Boost.restoreAll(this@boostPage)
                if (left.isEmpty()) "Everything restored" else "${left.size} could not be restored. Connect ADB or Shizuku."
            }
        }, full(8))
        if (pending.isNotEmpty()) addView(button("Forget the saved originals") {
            message("FORGET ORIGINALS", "Only use this if a restore can never succeed. The current values will stay as they are.", "Forget") {
                task { engine.pending().forEach { c -> com.scalelauncher.app.boost.forget(this@boostPage, c.id) }; "Forgotten" }
            }
        }, full(8))
    }

    boostCard("ADB CONNECTION") {
        val paired = AdbKeys(this@boostPage).isPaired
        addView(label(
            "Using: ${Shell.source ?: "none"}\nBuilt-in ADB: " + when {
                AdbManager.shell != null -> "connected"
                !paired -> "not paired"
                AdbManager.state == AdbManager.State.CONNECTING -> "connecting…"
                else -> "disconnected"
            } + (if (AdbManager.problem.isNotEmpty()) "\n${AdbManager.problem}" else "") +
                "\nRestore after reboot: " + if (Boost.secureGranted(this@boostPage)) "settings can be restored without ADB" else "needs ADB or Shizuku",
            13f), full(6))
        if (Build.VERSION.SDK_INT < 30) addView(label("Wireless debugging needs Android 11. Use Shizuku on this phone.", 12f, muted), full(6))
        else {
            addView(button(if (paired) "Pair again" else "Pair with Wireless debugging", !paired) {
                askNotifications()
                startForegroundService(Intent(this@boostPage, PairingService::class.java))
                message("PAIRING", "1. Stay connected to Wi-Fi.\n2. In Developer options turn on Wireless debugging.\n3. Tap \"Pair device with pairing code\" and keep it open.\n4. Pull down the notification and type the 6-digit code.",
                    "Open Developer options") { settingsScreen(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS, false) }
            }, full(8))
            if (paired) {
                addView(button("Connect") {
                    AdbManager.connect(this@boostPage) { ok ->
                        if (ok) Boost.worker.execute { Boost.grantSecureSettings(this@boostPage) }
                        if (!isFinishing) showPage()
                    }
                }, full(8))
                addView(button("Forget ADB pairing") { AdbManager.forget(this@boostPage); showPage() }, full(8))
            }
        }
        addView(button("Use Shizuku instead") { Shell.connect(true)?.let { toast(it) } }, full(8))
    }

    boostCard("AUTOMATIC BOOST") {
        addView(toggle("Detect games and apply their profile", prefs.getBoolean("monitor", false)) { on ->
            prefs.edit().putBoolean("monitor", on).apply()
            if (on) { askNotifications(); BoostService.check(this@boostPage) }
        }, full(6))
        addView(label("Applies to games with \"Auto\" switched on in their boost profile, however they are opened. Restores when you close the game, swipe it from recents (needs ADB or Shizuku) or leave it for 15 seconds.", 12f, muted), full(4))
        if (Build.VERSION.SDK_INT >= 33) addView(button("Add Quick Settings tile") {
            getSystemService(StatusBarManager::class.java).requestAddTileService(
                ComponentName(this@boostPage, BoostTile::class.java), "Game boost",
                Icon.createWithResource(this@boostPage, R.drawable.tile_bolt), mainExecutor) {}
        }, full(8))
    }

    boostCard("GAME PROFILES") {
        val games = added().toList()
        if (games.isEmpty()) addView(label("Add games to the library first.", 13f, muted), full(6))
        games.forEach { pkg ->
            val name = apps[pkg]?.name ?: pkg
            val count = Boost.selected(this@boostPage, pkg).size
            val auto = if (prefs.getBoolean("auto:$pkg", false)) " · Auto" else ""
            addView(button("$name  ($count$auto)") { profileSheet(pkg, name) }, full(6))
        }
    }

    boostCard("TOOLS") {
        addView(button("Free RAM now") {
            task {
                Boost.freeRam(this@boostPage)?.let { "Free RAM: ${it.first} MB → ${it.second} MB" }
                    ?: "Needs ADB or Shizuku"
            }
        }, full(6))
        addView(label("Boost brightness level (%)", 13f), full(10))
        val level = label("${prefs.getInt("brightnessPercent", 80)}%", 12f, muted)
        addView(level)
        addView(slider(90, prefs.getInt("brightnessPercent", 80) - 10) {
            prefs.edit().putInt("brightnessPercent", it + 10).apply()
            level.text = "${it + 10}%"
        }, full(4))
        addView(label("Boost screen timeout", 13f), full(10))
        val minutes = listOf(2, 5, 10, 30)
        addView(choices(minutes.map { "$it min" }, minutes.indexOf(prefs.getInt("timeoutMinutes", 10)).coerceAtLeast(0), 4) {
            prefs.edit().putInt("timeoutMinutes", minutes[it]).apply()
        }, full(4))
    }

    boostCard("ALWAYS-ON TWEAKS") {
        Tweaks.all.filter { it.manual }.forEach { tweak ->
            val why = Boost.blocked(this@boostPage, tweak)
            val on = Boost.active(this@boostPage, tweak.id)
            val row = toggle(tweak.title + if (tweak.experimental) "  · EXPERIMENTAL" else "", on) { want ->
                task {
                    if (want) when (Boost.apply(this@boostPage, tweak.id, "")) {
                        Outcome.APPLIED -> "Saved. Restart the phone to use it."
                        Outcome.ALREADY -> "Already set on this phone"
                        else -> "This phone did not accept it"
                    } else if (Boost.revert(this@boostPage, tweak.id)) "Restored" else "Could not restore yet"
                }
            }
            row.isEnabled = why == null || on
            row.alpha = if (row.isEnabled) 1f else 0.38f
            addView(row, full(6))
            addView(label(why ?: tweak.note, 12f, muted), full(2))
        }
    }

    boostCard("PERMISSIONS") {
        fun row(name: String, granted: Boolean, ask: () -> Unit) =
            addView(button((if (granted) "✓ " else "○ ") + name, false, ask), full(6))
        row("Display over other apps", Settings.canDrawOverlays(this@boostPage)) { settingsScreen(Settings.ACTION_MANAGE_OVERLAY_PERMISSION) }
        row("Modify system settings", Settings.System.canWrite(this@boostPage)) { settingsScreen(Settings.ACTION_MANAGE_WRITE_SETTINGS) }
        row("Usage access (game detection)", Front.hasUsageAccess(this@boostPage)) { settingsScreen(Settings.ACTION_USAGE_ACCESS_SETTINGS, false) }
        row("Notifications", Build.VERSION.SDK_INT < 33 ||
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) { askNotifications() }
        row("Unrestricted battery for this app", getSystemService(android.os.PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)) {
            settingsScreen(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS, false)
        }
    }
}

fun MainActivity.profileSheet(pkg: String, name: String) {
    val prefs = Boost.prefs(this)
    val chosen = Boost.selected(this, pkg).toMutableSet()
    val device = Boost.device(this)
    val content = column().apply { setPadding(16.dp(), 16.dp(), 16.dp(), 16.dp()) }
    content.addView(label("$name · Boost profile", 18f, cyan))
    val switches = column()
    fun draw() {
        switches.removeAllViews()
        for (section in Section.values()) {
            val tweaks = Tweaks.all.filter { it.section == section && !it.manual }
            switches.addView(heading(section.title.uppercase()), full(14))
            for (tweak in tweaks) {
                val why = Boost.blocked(this, tweak, device)
                val row = toggle(tweak.title + if (tweak.experimental) "  · EXPERIMENTAL" else "", why == null && tweak.id in chosen) { on ->
                    if (on) chosen.add(tweak.id) else chosen.remove(tweak.id)
                    // The two radio switches cannot both be chosen.
                    if (on && (tweak.id == "wifi_off" || tweak.id == "data_off")) {
                        if (chosen.remove(if (tweak.id == "wifi_off") "data_off" else "wifi_off")) switches.post { draw() }
                    }
                }
                row.isEnabled = why == null
                row.alpha = if (why == null) 1f else 0.38f
                switches.addView(row, full(6))
                switches.addView(label(why ?: tweak.note, 11f, muted), full(1))
            }
        }
    }
    content.addView(heading("PRESET"), full(10))
    content.addView(choices(Tweaks.presets.map { it.first }, Tweaks.presets.indexOfFirst { it.second == chosen }, 2) {
        chosen.clear()
        chosen.addAll(Tweaks.presets[it].second)
        draw()
    })
    val auto = toggle("Auto: apply whenever this game is opened", prefs.getBoolean("auto:$pkg", false)) {}
    content.addView(auto, full(10))
    draw()
    content.addView(switches)
    val dialog = sheet(content)
    content.addView(button("Save", true) {
        Boost.select(this, pkg, chosen)
        prefs.edit().putBoolean("auto:$pkg", auto.isChecked).apply()
        dialog.dismiss()
        if (auto.isChecked && !prefs.getBoolean("monitor", false)) toast("Also switch on automatic boost in Settings › Game boost")
        showPage()
    }, full(16))
    content.addView(button("Cancel") { dialog.dismiss() }, full(8))
}
