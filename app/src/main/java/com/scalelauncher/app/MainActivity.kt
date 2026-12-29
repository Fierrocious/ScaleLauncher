/*
 * ScaleLauncher, Copyright (c) 2026 Jed Bryan Fierro. All rights reserved.
 * Free to share unmodified. Not for sale. Ask the developer before modifying. See LICENSE.txt.
 */
package com.scalelauncher.app

import android.app.AlertDialog
import android.app.AppOpsManager
import android.app.usage.StorageStatsManager
import android.app.usage.UsageStatsManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.storage.StorageManager
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import rikka.shizuku.Shizuku
import kotlin.concurrent.thread

class App(val pkg: String, val name: String, val isGame: Boolean, val updated: Long) {
    val art get() = AppArt(pkg, updated)
}

/** The one popup that can be open at a time. */
sealed interface Popup {
    class Message(val title: String, val text: String, val action: String? = null, val run: () -> Unit = {}) : Popup
    class Game(val app: App, val returnTab: Int) : Popup
    data object PickApp : Popup
    data object Walkthrough : Popup
    data object ChoosePath : Popup
    data object SpeedTest : Popup
}

val PRESETS = listOf("Standard", "Performance", "Max", "Battery saver")
private var appCache: Map<String, App> = emptyMap()

class MainActivity : ComponentActivity() {
    lateinit var prefs: Prefs
        private set
    var apps by mutableStateOf<Map<String, App>>(emptyMap())
        private set
    var tab by mutableIntStateOf(0)
    var settingsPage by mutableStateOf("")
    var popup by mutableStateOf<Popup?>(null)
    var launching by mutableStateOf<App?>(null)
        private set
    var librarySelectedPkg = ""
    private val main = Handler(Looper.getMainLooper())

    private val binderDead = Shizuku.OnBinderDeadListener { runOnUiThread { prefs.touch() } }
    private val binderReceived = Shizuku.OnBinderReceivedListener { Shell.connect(false); runOnUiThread { prefs.touch() } }
    private val permissionResult = Shizuku.OnRequestPermissionResultListener { _, result ->
        if (result == PackageManager.PERMISSION_GRANTED) Shell.connect(false)
        runOnUiThread { prefs.touch() }
    }

    // Lifecycle
    private fun blockUnofficial() {
        AlertDialog.Builder(this)
            .setTitle("Not the official app")
            .setMessage("This app is not signed by the original developer so it will not work.")
            .setCancelable(false)
            .setPositiveButton("Okay") { _, _ -> finishAndRemoveTask() }
            .show()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Official.allowed(this)) {
            blockUnofficial()
            return
        }
        prefs = Prefs(getSharedPreferences("games", MODE_PRIVATE))
        tab = savedInstanceState?.getInt("tab") ?: 0
        settingsPage = savedInstanceState?.getString("settings") ?: ""
        val bars = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(bars, bars)
        setContent { ScaleTheme { LauncherUi(this) } }
        Shell.onChange = { runOnUiThread { onShellChange() } }
        Shizuku.addRequestPermissionResultListener(permissionResult)
        Shizuku.addBinderReceivedListenerSticky(binderReceived)
        Shizuku.addBinderDeadListener(binderDead)
        loadApps()
        if (!prefs.raw.getBoolean("welcomed", false)) {
            prefs.edit { putBoolean("welcomed", true) }
            walkthrough()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt("tab", tab)
        outState.putString("settings", settingsPage)
        super.onSaveInstanceState(outState)
    }

    override fun onResume() {
        super.onResume()
        if (!::prefs.isInitialized) return
        launching = null
        Shell.connect(false)
        prefs.touch()
        if (apps.isNotEmpty()) loadApps()
        val shell = Shell.service
        if (shell != null && prefs.raw.getBoolean("saverByUs", false)) {
            prefs.edit { remove("saverByUs") }
            thread { runCatching { shell.run(GameCommands.batterySaverOff.toTypedArray()) } }
        }
    }

    override fun onDestroy() {
        Shell.onChange = null
        Shizuku.removeBinderDeadListener(binderDead)
        Shizuku.removeBinderReceivedListener(binderReceived)
        Shizuku.removeRequestPermissionResultListener(permissionResult)
        super.onDestroy()
    }

    private fun onShellChange() {
        if (Shell.service != null && !prefs.raw.getBoolean("everConnected", false))
            prefs.edit { putBoolean("everConnected", true) }
        else prefs.touch()
    }

    private fun appOf(info: ApplicationInfo, name: String) = App(
        info.packageName, name, info.category == ApplicationInfo.CATEGORY_GAME,
        runCatching { packageManager.getPackageInfo(info.packageName, 0).lastUpdateTime }.getOrDefault(0L)
    )

    /** Shows added games first, then scans the other apps in the background. */
    private fun loadApps() {
        apps = appCache
        val wanted = added()
        thread {
            if (appCache.isEmpty()) {
                val first = wanted.mapNotNull { pkg ->
                    runCatching {
                        val info = packageManager.getApplicationInfo(pkg, 0)
                        appOf(info, info.loadLabel(packageManager).toString())
                    }.getOrNull()
                }.associateBy { it.pkg }
                runOnUiThread { if (apps.isEmpty()) apps = first }
            }
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val found = packageManager.queryIntentActivities(intent, 0)
                .filter { it.activityInfo.packageName != packageName }
                .distinctBy { it.activityInfo.packageName }
                .map { appOf(it.activityInfo.applicationInfo, it.loadLabel(packageManager).toString()) }
                .associateBy { it.pkg }
            runOnUiThread {
                appCache = found
                apps = found
            }
        }
    }

    fun added(): Set<String> {
        val saved = prefs.set("added")
        val installed = saved.filterTo(linkedSetOf()) { pkg ->
            runCatching { packageManager.getApplicationInfo(pkg, 0) }.isSuccess
        }
        // Plain write: this is also called while the screen is being drawn.
        if (installed != saved) prefs.raw.edit().putStringSet("added", installed).apply()
        return installed
    }

    fun addApp(pkg: String) {
        val list = added() + pkg
        val hidden = prefs.set("hiddenGames") - pkg
        prefs.edit { putStringSet("added", list); putStringSet("hiddenGames", hidden) }
    }

    fun tunable(app: App?) = app?.isGame == true && GameCommands.scalingSupported

    // Information
    fun hasUsageAccess(): Boolean = runCatching {
        val ops = getSystemService(AppOpsManager::class.java)
        ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), packageName) ==
            AppOpsManager.MODE_ALLOWED
    }.getOrDefault(false)

    fun gameUsageTime(pkg: String): String = runCatching {
        val usage = getSystemService(UsageStatsManager::class.java)
        val end = System.currentTimeMillis()
        val millis = usage.queryAndAggregateUsageStats(end - 30L * 24 * 60 * 60 * 1000, end)[pkg]
            ?.totalTimeInForeground
        if (millis == null) "No usage data / permission needed"
        else "${millis / 3600000} h ${millis / 60000 % 60} min"
    }.getOrDefault(if (hasUsageAccess()) "No usage data available" else "Grant Usage Access")

    fun gameStorageSize(pkg: String): String = runCatching {
        val storage = getSystemService(StorageStatsManager::class.java)
        val stats = storage.queryStatsForPackage(StorageManager.UUID_DEFAULT, pkg, Process.myUserHandle())
        val bytes = stats.appBytes + stats.dataBytes + stats.cacheBytes
        String.format(java.util.Locale.getDefault(), "%.1f MB", bytes / (1024.0 * 1024.0))
    }.getOrDefault(if (hasUsageAccess()) "Unavailable on this device" else "Grant Usage Access")

    fun versionName(pkg: String): String =
        runCatching { packageManager.getPackageInfo(pkg, 0).versionName }.getOrNull() ?: "Unavailable"

    // System screens
    private fun start(intent: Intent, failure: String) {
        runCatching { startActivity(intent) }.onFailure { toast(failure) }
    }

    fun openUsageAccess() =
        start(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS), "Usage Access settings are unavailable on this device")

    fun openShizuku() {
        val intent = packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api")
        if (intent == null) toast("Shizuku is not installed") else startActivity(intent)
    }

    fun openShizukuSettings() = start(
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:moe.shizuku.privileged.api")),
        "Shizuku is not installed"
    )

    fun openOverlayPermission() = start(
        Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")),
        "Overlay settings are unavailable on this device"
    )

    fun connectShizuku() {
        Shell.connect(true)?.let { toast(it) }
        prefs.touch()
    }

    fun sendEmail() =
        start(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:fierrojed24@gmail.com")), "No email app found")

    fun copyEmail() {
        getSystemService(ClipboardManager::class.java)
            .setPrimaryClip(ClipData.newPlainText("email", "fierrojed24@gmail.com"))
        toast("Email copied")
    }

    private fun copy(text: String) {
        getSystemService(ClipboardManager::class.java)
            .setPrimaryClip(ClipData.newPlainText("adb commands", text))
        toast("Copied")
    }

    fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()

    fun message(title: String, text: String, action: String? = null, run: () -> Unit = {}) {
        popup = Popup.Message(title, text, action, run)
    }

    fun walkthrough() {
        popup = if (prefs.raw.contains("path")) Popup.Walkthrough else Popup.ChoosePath
    }

    // Backup, crosshair image
    fun exportBackup() {
        runCatching { Backup.export(this, prefs.raw) }
            .onSuccess { message("SAVED", "Downloads/$it") }
            .onFailure { message("EXPORT FAILED", it.message ?: "Unknown error") }
    }

    fun pickBackup() {
        val pick = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
        @Suppress("DEPRECATION")
        runCatching { startActivityForResult(pick, 7) }.onFailure { toast("File picker unavailable") }
    }

    fun pickCrosshair() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType("image/*")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        @Suppress("DEPRECATION")
        runCatching { startActivityForResult(intent, 4102) }.onFailure { toast("Image picker unavailable") }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data
        if (resultCode != RESULT_OK || uri == null) return
        if (requestCode == 4102) {
            runCatching {
                contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                prefs.edit { putString("crossImageUri", uri.toString()) }
                toast("Custom crosshair imported")
            }.onFailure { toast("Could not import this image") }
            return
        }
        if (requestCode != 7) return
        message("IMPORT", "This replaces your current settings. Tip: use Reset all games first.", "Import") {
            runCatching { Backup.import(this, prefs.raw, uri) }
                .onSuccess {
                    toast("Settings imported")
                    recreate()
                }
                .onFailure { message("IMPORT FAILED", it.message ?: "That file could not be read") }
        }
    }

    // Maintenance
    fun resetAll() {
        stopService(Intent(this, FpsService::class.java))
        Foreground.stopWatching()
        val games = added()
        val commands = games.filter { tunable(apps[it]) }.flatMap { GameCommands.reset(it) } +
            listOf(GameCommands.batterySaverOff)
        fun clear() {
            prefs.edit {
                remove("saverByUs")
                games.forEach { pkg ->
                    listOf("", "preset:", "meter:", "cross:", "float:", "vibrant:", "compiled:", "library:").forEach { remove(it + pkg) }
                }
            }
            toast("All games reset")
        }
        val service = Shell.service
        if (service == null) {
            message("NOT CONNECTED", "Copy the reset commands and run them in PowerShell.", "Copy commands") {
                copy(commands.joinToString("\n") { ".\\adb shell " + it.joinToString(" ") })
                clear()
            }
            return
        }
        thread {
            // Keep going if one game fails, for example because it was uninstalled.
            val failures = commands.count {
                runCatching { !service.run(it.toTypedArray()).startsWith("0") }.getOrDefault(true)
            }
            runOnUiThread {
                clear()
                if (failures > 0) message("RESET", "$failures command(s) failed. Uninstalled games or charging can cause this.")
            }
        }
    }

    fun resetApp() {
        stopService(Intent(this, FpsService::class.java))
        Foreground.stopWatching()
        prefs.edit { clear() }
        recreate()
    }

    // Actions
    fun play(app: App) {
        val pkg = app.pkg
        val raw = prefs.raw
        val preset = raw.getInt("preset:$pkg", 0)
        val commands = mutableListOf<List<String>>()
        if (tunable(app)) commands += GameCommands.apply(pkg, raw.getInt(pkg, 100))
        if (preset == 1 || preset == 2) commands += GameCommands.batterySaverOff
        if (preset == 2 && !raw.getBoolean("compiled:$pkg", false)) commands += GameCommands.compile(pkg)
        if (preset == 3) commands += GameCommands.batterySaverOn
        else if (preset == 0 && raw.getBoolean("saverByUs", false)) commands += GameCommands.batterySaverOff

        val meter = raw.getBoolean("meter:$pkg", false)
        val crosshair = raw.getBoolean("cross:$pkg", false)
        val overlays = meter || crosshair || Floating.enabled(raw, pkg)

        // Standard mode always launches the selected app. Shizuku-only tuning is skipped
        // when the user has not connected or authorized Shizuku.
        if (Shell.service == null) {
            if (overlays && Settings.canDrawOverlays(this)) startOverlay(pkg)
            open(pkg)
            played(pkg)
            if (commands.isNotEmpty()) toast("Launched in Standard mode. Connect Shizuku to use advanced tuning.")
            else if (overlays && !Settings.canDrawOverlays(this)) toast("Game launched. Allow overlay permission to use floating tools.")
            return
        }
        if (overlays) commands += listOf("appops", "set", packageName, "SYSTEM_ALERT_WINDOW", "allow")

        launching = app
        val started = System.currentTimeMillis()
        runShell(commands, pkg, { launching = null }) {
            if (preset == 2) prefs.edit { putBoolean("compiled:$pkg", true) }
            if (preset == 3) {
                prefs.edit { putBoolean("saverByUs", true) }
                val saved = prefs.raw
                Foreground.restoreSaverAfter(pkg) { saved.edit().remove("saverByUs").apply() }
            } else {
                Foreground.stopWatching()
                prefs.edit { remove("saverByUs") }
            }
            val wait = (900 - (System.currentTimeMillis() - started)).coerceAtLeast(0)
            main.postDelayed({
                val ready = if (overlays) startOverlay(pkg) else {
                    stopService(Intent(this, FpsService::class.java))
                    true
                }
                if (ready) {
                    played(pkg)
                    open(pkg)
                } else launching = null
            }, wait)
        }
    }

    private fun played(pkg: String) {
        val count = prefs.raw.getInt("plays:$pkg", 0) + 1
        prefs.edit { putLong("last:$pkg", System.currentTimeMillis()); putInt("plays:$pkg", count) }
    }

    private fun startOverlay(pkg: String): Boolean {
        if (!Settings.canDrawOverlays(this)) {
            toast("Allow \"display over other apps\", then press Play again")
            openOverlayPermission()
            return false
        }
        startForegroundService(Intent(this, FpsService::class.java).putExtra("pkg", pkg))
        return true
    }

    /** Always removes the entry. A game's settings are restored when possible. */
    fun remove(pkg: String) {
        val needsReset = tunable(apps[pkg]) && prefs.raw.getInt(pkg, 100) < 100
        fun forget() {
            val list = added() - pkg
            val hidden = prefs.set("hiddenGames") + pkg
            prefs.edit {
                putStringSet("added", list)
                putStringSet("hiddenGames", hidden)
                listOf("", "library:", "preset:", "meter:", "compiled:", "cross:", "float:", "vibrant:", "fav:", "last:", "plays:")
                    .forEach { remove(it + pkg) }
            }
        }
        val service = Shell.service
        if (needsReset && service == null) {
            message("NOT CONNECTED", "This game may still have changed settings. Connect Shizuku to restore them, or remove it anyway.",
                "Remove anyway") { forget() }
            return
        }
        if (needsReset && service != null) thread {
            GameCommands.reset(pkg).forEach { runCatching { service.run(it.toTypedArray()) } }
        }
        forget()
    }

    private fun runShell(commands: List<List<String>>, pkg: String, failed: () -> Unit, done: () -> Unit) {
        val service = Shell.service ?: return
        thread {
            val error = runCatching {
                // Close the game first so new settings apply when it starts again.
                for (command in listOf(listOf("am", "force-stop", pkg)) + commands) {
                    val result = service.run(command.toTypedArray())
                    val ok = result.substringBefore('\n') == "0" &&
                        "Exception" !in result && "not supported" !in result
                    // Optional extras must not stop the game from opening.
                    val optional = command[0] == "am" || command[1] == "power" || command[1] == "package"
                    check(ok || optional) {
                        command.joinToString(" ") + "\n" + result.substringAfter('\n').take(600)
                    }
                }
            }.exceptionOrNull()
            runOnUiThread {
                if (error == null) done()
                else {
                    failed()
                    message("COMMAND FAILED", error.message ?: "Unknown error")
                }
            }
        }
    }

    private fun open(pkg: String) {
        val intent = packageManager.getLaunchIntentForPackage(pkg)
        if (intent == null) toast("Cannot open this app") else startActivity(intent)
    }
}
