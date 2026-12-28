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
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.storage.StorageManager
import android.provider.Settings
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import rikka.shizuku.Shizuku
import kotlin.concurrent.thread

data class GameApp(val pkg: String, val name: String, val isGame: Boolean)

/** The dialog currently on screen. */
sealed interface AppDialog {
    data class Message(val title: String, val text: String, val action: String? = null,
                       val run: () -> Unit = {}) : AppDialog
    data class Game(val app: GameApp) : AppDialog
    data object AddApp : AppDialog
    data object SpeedTest : AppDialog
    data object Walkthrough : AppDialog
    data object ChoosePath : AppDialog
}

private var appCache: Map<String, GameApp> = emptyMap()
val PRESETS = listOf("Standard", "Performance", "Max", "Battery saver")
private const val SHIZUKU = "moe.shizuku.privileged.api"

/** Holds the app's state and actions. The screens are in the Compose files. */
class MainActivity : ComponentActivity() {
    val prefs by lazy { getSharedPreferences("games", MODE_PRIVATE) }
    lateinit var store: PrefStore
        private set

    var apps by mutableStateOf(appCache)
        private set
    var tab by mutableIntStateOf(0)
    var settingsPage by mutableStateOf("")
    var dialog by mutableStateOf<AppDialog?>(null)
    var launching by mutableStateOf<GameApp?>(null)
        private set
    var connected by mutableStateOf(false)
        private set
    var resumeTick by mutableIntStateOf(0)
        private set
    var burstTick by mutableIntStateOf(0)
        private set
    var librarySelected = ""

    private var ready = false
    private val main = Handler(Looper.getMainLooper())

    private val binderDead = Shizuku.OnBinderDeadListener { runOnUiThread { refreshConnection(); resumeTick++ } }
    private val binderReceived = Shizuku.OnBinderReceivedListener { Shell.connect(false); resumeTick++ }
    private val permissionResult = Shizuku.OnRequestPermissionResultListener { _, result ->
        if (result == PackageManager.PERMISSION_GRANTED) Shell.connect(false)
        resumeTick++
    }

    private val pickCrosshair = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) runCatching {
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            prefs.edit().putString("crossImageUri", uri.toString()).apply()
            toast("Custom crosshair imported")
        }.onFailure { toast("Could not import this image") }
    }

    private val pickBackup = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) confirmImport(uri)
    }

    // Lifecycle
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Official.allowed(this)) {
            AlertDialog.Builder(this)
                .setTitle("Not the official app")
                .setMessage("This app is not signed by the original developer so it will not work.")
                .setCancelable(false)
                .setPositiveButton("Okay") { _, _ -> finishAndRemoveTask() }
                .show()
            return
        }
        tab = savedInstanceState?.getInt("tab") ?: 0
        settingsPage = savedInstanceState?.getString("settings") ?: ""
        librarySelected = savedInstanceState?.getString("selected") ?: ""
        store = PrefStore(prefs)
        ready = true

        WindowCompat.setDecorFitsSystemWindows(window, false)
        if (Build.VERSION.SDK_INT >= 28) {
            val attributes = window.attributes
            attributes.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            window.attributes = attributes
        }
        setContent { ScaleTheme(store) { MainScreen(this) } }
        applyImmersiveMode()

        Shell.onChange = { runOnUiThread { refreshConnection() } }
        Shizuku.addRequestPermissionResultListener(permissionResult)
        Shizuku.addBinderReceivedListenerSticky(binderReceived)
        Shizuku.addBinderDeadListener(binderDead)
        refreshConnection()
        loadApps()
        if (!prefs.getBoolean("welcomed", false)) {
            prefs.edit().putBoolean("welcomed", true).apply()
            walkthrough()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt("tab", tab)
        outState.putString("settings", settingsPage)
        outState.putString("selected", librarySelected)
        super.onSaveInstanceState(outState)
    }

    override fun onResume() {
        super.onResume()
        if (!ready) return
        launching = null
        Shell.connect(false)
        refreshConnection()
        resumeTick++
        if (apps.isNotEmpty()) loadApps()
        val shell = Shell.service
        if (shell != null && prefs.getBoolean("saverByUs", false)) {
            prefs.edit().remove("saverByUs").apply()
            thread { runCatching { shell.run(GameCommands.batterySaverOff.toTypedArray()) } }
        }
    }

    override fun onDestroy() {
        if (ready) {
            Shell.onChange = null
            Shizuku.removeBinderDeadListener(binderDead)
            Shizuku.removeBinderReceivedListener(binderReceived)
            Shizuku.removeRequestPermissionResultListener(permissionResult)
            store.dispose()
        }
        super.onDestroy()
    }

    /** Full screen; swiping from an edge shows the system bars for a moment. */
    private fun applyImmersiveMode() {
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && ready) applyImmersiveMode()
    }

    private fun refreshConnection() {
        connected = Shell.service != null
        if (connected && !prefs.getBoolean("everConnected", false))
            prefs.edit().putBoolean("everConnected", true).apply()
    }

    /** Shows added games first, then scans the other apps in the background. */
    private fun loadApps() {
        val wanted = added()
        thread {
            if (appCache.isEmpty()) {
                val first = wanted.mapNotNull { pkg ->
                    runCatching {
                        val info = packageManager.getApplicationInfo(pkg, 0)
                        GameApp(pkg, info.loadLabel(packageManager).toString(),
                            info.category == ApplicationInfo.CATEGORY_GAME)
                    }.getOrNull()
                }.associateBy { it.pkg }
                runOnUiThread { if (apps.isEmpty()) apps = first }
            }
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val old = appCache
            val found = packageManager.queryIntentActivities(intent, 0)
                .filter { it.activityInfo.packageName != packageName }
                .distinctBy { it.activityInfo.packageName }
                .map {
                    val pkg = it.activityInfo.packageName
                    old[pkg] ?: GameApp(pkg, it.loadLabel(packageManager).toString(),
                        it.activityInfo.applicationInfo.category == ApplicationInfo.CATEGORY_GAME)
                }
                .associateBy { it.pkg }
            runOnUiThread {
                appCache = found
                apps = found
            }
        }
    }

    /** Added apps that are still installed. Call from actions, not while drawing. */
    private fun added(): Set<String> {
        val saved = prefs.getStringSet("added", emptySet())!!.toSet()
        val installed = saved.filterTo(linkedSetOf()) { pkg ->
            runCatching { packageManager.getApplicationInfo(pkg, 0) }.isSuccess
        }
        if (installed != saved) prefs.edit().putStringSet("added", installed).apply()
        return installed
    }

    fun tunable(app: GameApp?) = app?.isGame == true && GameCommands.scalingSupported

    // Actions used by the screens
    fun connectShizuku() { Shell.connect(true)?.let { toast(it) } }

    fun shizukuReady() = Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED

    fun burst() {
        if (Motion.level(prefs) != 2 && prefs.getBoolean("burst", true)) burstTick++
    }

    fun message(title: String, text: String, action: String? = null, run: () -> Unit = {}) {
        dialog = AppDialog.Message(title, text, action, run)
    }

    fun walkthrough() {
        dialog = if (prefs.contains("path")) AppDialog.Walkthrough else AppDialog.ChoosePath
    }

    fun addApp(pkg: String) {
        val hidden = prefs.getStringSet("hiddenGames", emptySet())!!.toSet()
        prefs.edit().putStringSet("added", added() + pkg).putStringSet("hiddenGames", hidden - pkg).apply()
    }

    fun openShizuku() {
        val intent = packageManager.getLaunchIntentForPackage(SHIZUKU)
        if (intent == null) toast("Shizuku is not installed") else startActivity(intent)
    }

    fun shizukuInstalled() = packageManager.getLaunchIntentForPackage(SHIZUKU) != null

    fun openShizukuSettings() {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$SHIZUKU"))
        runCatching { startActivity(intent) }.onFailure { toast("Shizuku is not installed") }
    }

    fun openOverlayPermission() {
        runCatching {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }.onFailure { toast("Overlay settings are unavailable on this device") }
    }

    fun openUsageAccess() {
        runCatching { startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }
            .onFailure { toast("Usage Access settings are unavailable on this device") }
    }

    fun importCrosshair() {
        runCatching { pickCrosshair.launch(arrayOf("image/*")) }.onFailure { toast("Image picker unavailable") }
    }

    fun importBackup() {
        runCatching { pickBackup.launch(arrayOf("*/*")) }.onFailure { toast("File picker unavailable") }
    }

    fun exportBackup() {
        runCatching { Backup.export(this, prefs) }
            .onSuccess { message("SAVED", "Downloads/$it") }
            .onFailure { message("EXPORT FAILED", it.message ?: "Unknown error") }
    }

    private fun confirmImport(uri: Uri) {
        message("IMPORT", "This replaces your current settings. Tip: use Reset all games first.", "Import") {
            runCatching { Backup.import(this, prefs, uri) }
                .onSuccess { toast("Settings imported") }
                .onFailure { message("IMPORT FAILED", it.message ?: "That file could not be read") }
        }
    }

    fun matchIcon() {
        message("APP ICON", "Changes the icon to the closest color. Your launcher may take a moment, and a home screen shortcut may need to be added again.", "Change icon") {
            runCatching { AppIcon.match(this, Look.accent(prefs, true)) }
                .onSuccess { toast("App icon updated") }
                .onFailure { toast("Could not change the icon") }
        }
    }

    fun email() {
        val mail = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:fierrojed24@gmail.com"))
        runCatching { startActivity(mail) }.onFailure { toast("No email app found") }
    }

    fun copyEmail() {
        getSystemService(ClipboardManager::class.java)
            .setPrimaryClip(ClipData.newPlainText("email", "fierrojed24@gmail.com"))
        toast("Email copied")
    }

    fun resetApp() {
        stopService(Intent(this, FpsService::class.java))
        Foreground.stopWatching()
        prefs.edit().clear().apply()
        tab = 0
        settingsPage = ""
    }

    fun resetAll() {
        stopService(Intent(this, FpsService::class.java))
        Foreground.stopWatching()
        val games = added()
        val commands = games.filter { tunable(apps[it]) }.flatMap { GameCommands.reset(it) } +
            listOf(GameCommands.batterySaverOff)
        fun clear() {
            val edit = prefs.edit().remove("saverByUs")
            games.forEach { pkg ->
                listOf("", "preset:", "meter:", "cross:", "float:", "compiled:", "library:").forEach { edit.remove(it + pkg) }
            }
            edit.apply()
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

    // Usage details
    fun hasUsageAccess(): Boolean = runCatching {
        val ops = getSystemService(AppOpsManager::class.java)
        ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), packageName) ==
            AppOpsManager.MODE_ALLOWED
    }.getOrDefault(false)

    fun gameUsageTime(pkg: String): String = runCatching {
        val usage = getSystemService(UsageStatsManager::class.java)
        val end = System.currentTimeMillis()
        val millis = usage.queryAndAggregateUsageStats(end - 30L * 24 * 60 * 60 * 1000, end)[pkg]?.totalTimeInForeground
        if (millis == null) "No usage data / permission needed"
        else "${millis / 60000 / 60} h ${millis / 60000 % 60} min"
    }.getOrDefault(if (hasUsageAccess()) "No usage data available" else "Grant Usage Access")

    fun gameStorageSize(pkg: String): String = runCatching {
        val storage = getSystemService(StorageStatsManager::class.java)
        val stats = storage.queryStatsForPackage(StorageManager.UUID_DEFAULT, pkg, Process.myUserHandle())
        val bytes = stats.appBytes + stats.dataBytes + stats.cacheBytes
        String.format(java.util.Locale.getDefault(), "%.1f MB", bytes / (1024.0 * 1024.0))
    }.getOrDefault(if (hasUsageAccess()) "Unavailable on this device" else "Grant Usage Access")

    // Actions
    fun play(app: GameApp) {
        val pkg = app.pkg
        val preset = prefs.getInt("preset:$pkg", 0)
        val commands = mutableListOf<List<String>>()
        if (tunable(app)) commands += GameCommands.apply(pkg, prefs.getInt(pkg, 100))
        if (preset == 1 || preset == 2) {
            commands += GameCommands.batterySaverOff
        }
        if (preset == 2 && !prefs.getBoolean("compiled:$pkg", false)) commands += GameCommands.compile(pkg)
        if (preset == 3) commands += GameCommands.batterySaverOn
        else if (preset == 0 && prefs.getBoolean("saverByUs", false)) commands += GameCommands.batterySaverOff

        // Standard mode always launches the selected app. Shizuku-only tuning is skipped
        // when the user has not connected or authorized Shizuku.
        if (Shell.service == null) {
            val wanted = prefs.getBoolean("meter:$pkg", false) || prefs.getBoolean("cross:$pkg", false) ||
                Floating.enabled(prefs, pkg)
            if (wanted && Settings.canDrawOverlays(this)) startOverlay(pkg)
            open(pkg)
            prefs.edit().putLong("last:$pkg", System.currentTimeMillis())
                .putInt("plays:$pkg", prefs.getInt("plays:$pkg", 0) + 1).apply()
            if (commands.isNotEmpty()) toast("Launched in Standard mode. Connect Shizuku to use advanced tuning.")
            else if (wanted && !Settings.canDrawOverlays(this)) toast("Game launched. Allow overlay permission to use floating tools.")
            return
        }
        val meter = prefs.getBoolean("meter:$pkg", false)
        val crosshair = prefs.getBoolean("cross:$pkg", false)
        val floating = Floating.enabled(prefs, pkg)
        val overlays = meter || crosshair || floating
        if (overlays) commands += listOf("appops", "set", packageName, "SYSTEM_ALERT_WINDOW", "allow")

        launching = app
        val started = System.currentTimeMillis()
        runShell(commands, pkg, { launching = null }) {
            if (preset == 2) prefs.edit().putBoolean("compiled:$pkg", true).apply()
            if (preset == 3) {
                prefs.edit().putBoolean("saverByUs", true).apply()
                val saved = prefs
                Foreground.restoreSaverAfter(pkg) { saved.edit().remove("saverByUs").apply() }
            } else {
                Foreground.stopWatching()
                prefs.edit().remove("saverByUs").apply()
            }
            val wait = (900 - (System.currentTimeMillis() - started)).coerceAtLeast(0)
            main.postDelayed({
                val ready = if (overlays) startOverlay(pkg) else {
                    stopService(Intent(this, FpsService::class.java))
                    true
                }
                if (ready) {
                    prefs.edit().putLong("last:$pkg", System.currentTimeMillis())
                        .putInt("plays:$pkg", prefs.getInt("plays:$pkg", 0) + 1).apply()
                    open(pkg)
                }
                else launching = null
                Unit
            }, wait)
        }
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
        val needsReset = tunable(apps[pkg]) && prefs.getInt(pkg, 100) < 100
        fun forget() {
            prefs.edit().putStringSet("added", added() - pkg)
                .putStringSet("hiddenGames", prefs.getStringSet("hiddenGames", emptySet())!!.toSet() + pkg)
                .remove(pkg).remove("library:$pkg")
                .remove("preset:$pkg").remove("meter:$pkg").remove("compiled:$pkg")
                .remove("cross:$pkg").remove("float:$pkg").remove("fav:$pkg").remove("last:$pkg").remove("plays:$pkg").apply()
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

    private fun copy(text: String) {
        getSystemService(ClipboardManager::class.java)
            .setPrimaryClip(ClipData.newPlainText("adb commands", text))
        toast("Copied")
    }

    fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
}
