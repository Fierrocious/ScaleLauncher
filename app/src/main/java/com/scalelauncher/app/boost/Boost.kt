package com.scalelauncher.app.boost

import android.content.Context
import android.content.pm.PackageManager
import android.hardware.display.DisplayManager
import android.os.Build
import android.provider.Settings
import android.util.AtomicFile
import android.view.Display
import com.scalelauncher.app.GameCommands
import com.scalelauncher.app.Shell
import java.io.File

class AndroidSys(context: Context) : Sys {
    private val app = context.applicationContext
    private val resolver = app.contentResolver

    override val hasShell get() = Shell.service != null

    override fun shell(command: List<String>): Pair<Boolean, String>? {
        val service = Shell.service ?: return null
        val result = runCatching { service.run(command.toTypedArray()) }.getOrNull() ?: return null
        val text = result.substringAfter('\n')
        val failed = listOf("Exception", "Error:", "Unknown command", "not supported", "Permission Denial", "does not have permission")
        return (result.substringBefore('\n') == "0" && failed.none { it in text }) to text
    }

    override fun get(namespace: String, key: String): String? {
        // Android hides some keys from apps, so ask the shell first.
        shell(listOf("settings", "get", namespace, key))?.let { (ok, text) ->
            if (ok) return text.trim().takeIf { it != "null" }
        }
        return runCatching {
            when (namespace) {
                "system" -> Settings.System.getString(resolver, key)
                "secure" -> Settings.Secure.getString(resolver, key)
                else -> Settings.Global.getString(resolver, key)
            }
        }.getOrNull()
    }

    override fun put(namespace: String, key: String, value: String?): Boolean {
        val command = if (value == null) listOf("settings", "delete", namespace, key)
        else listOf("settings", "put", namespace, key, value)
        if (shell(command)?.first == true) return true
        // Without a shell, permissions can still cover it. This is what lets a restore work after a reboot.
        return runCatching {
            when (namespace) {
                "system" -> Settings.System.putString(resolver, key, value)
                "secure" -> Settings.Secure.putString(resolver, key, value)
                else -> Settings.Global.putString(resolver, key, value)
            }
        }.getOrDefault(false)
    }
}

enum class Outcome { APPLIED, ALREADY, SKIPPED, FAILED }

/** The app-facing side of the tweaks. Everything that touches the shell must run off the main thread. */
object Boost {
    /** All changes to the phone are made one at a time on this thread. */
    val worker: java.util.concurrent.ExecutorService = java.util.concurrent.Executors.newSingleThreadExecutor()

    fun prefs(context: Context) = context.getSharedPreferences("boost", Context.MODE_PRIVATE)

    fun engine(context: Context): Engine {
        val file = AtomicFile(File(context.applicationContext.filesDir, "restore-journal"))
        return Engine(AndroidSys(context), object : JournalStore {
            override fun read() = runCatching { String(file.readFully()) }.getOrDefault("")
            override fun write(text: String) {
                val stream = file.startWrite()
                runCatching { stream.write(text.toByteArray()); file.finishWrite(stream) }
                    .onFailure { file.failWrite(stream); throw it }
            }
        })
    }

    @Suppress("DEPRECATION")
    fun device(context: Context): Device {
        val display = context.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
        val p = prefs(context)
        return Device(
            Build.VERSION.SDK_INT, Build.MANUFACTURER,
            display?.supportedModes?.maxOfOrNull { Math.round(it.refreshRate) } ?: 60,
            p.getInt("brightnessPercent", 80) * 255 / 100,
            p.getInt("timeoutMinutes", 10) * 60000,
            com.scalelauncher.app.adb.AdbManager.shell == null && Shell.service != null
        )
    }

    fun secureGranted(context: Context) =
        context.checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS") == PackageManager.PERMISSION_GRANTED

    /** Why it cannot be used right now, or null. Used to grey controls out. */
    fun blocked(context: Context, tweak: Tweak, device: Device = device(context)): String? {
        tweak.unsupported(device)?.let { return it }
        val shell = Shell.service != null
        return when (tweak.access) {
            Access.SYSTEM_SETTING -> if (shell || Settings.System.canWrite(context)) null else "Needs ADB, Shizuku or Modify system settings"
            Access.SECURE_SETTING -> if (shell || secureGranted(context)) null else "Needs ADB or Shizuku"
            Access.SHELL -> if (shell) null else "Needs ADB or Shizuku"
            Access.SHIZUKU -> if (device.viaShizuku) null else "Needs Shizuku (and ADB disconnected)"
        }
    }

    fun selected(context: Context, pkg: String): Set<String> =
        prefs(context).getStringSet("tweaks:$pkg", emptySet())!!.toSet()

    fun select(context: Context, pkg: String, ids: Set<String>) =
        prefs(context).edit().putStringSet("tweaks:$pkg", ids).apply()

    fun active(context: Context, id: String) = engine(context).pending().any { it.tweak == id }

    /** Applies one tweak for [pkg], snapshotting first. */
    fun apply(context: Context, id: String, pkg: String): Outcome {
        val tweak = Tweaks.find(id) ?: return Outcome.SKIPPED
        val device = device(context)
        if (blocked(context, tweak, device) != null || (tweak.perGame && pkg.isEmpty())) return Outcome.SKIPPED
        val games = context.getSharedPreferences("games", Context.MODE_PRIVATE)
        // Conflicts with choices made on the game itself.
        if (id == "game_mode" && games.getInt(pkg, 100) < 100 && GameCommands.scalingSupported) return Outcome.SKIPPED
        if (id == "saver_off" && games.getInt("preset:$pkg", 0) == 3) return Outcome.SKIPPED
        val changes = runCatching { tweak.plan(AndroidSys(context), device, pkg) }.getOrNull() ?: return Outcome.FAILED
        if (changes.isEmpty()) return Outcome.ALREADY
        val engine = engine(context)
        val owner = if (tweak.manual) Change.MANUAL else pkg.ifEmpty { "session" }
        for (change in changes) {
            if (!engine.apply(change.copy(owner = owner, tweak = id))) {
                engine.restore { it.tweak == id }
                return Outcome.FAILED
            }
        }
        return Outcome.APPLIED
    }

    fun applyProfile(context: Context, pkg: String): List<String> = synchronized(this) {
        val failed = selected(context, pkg).filter { apply(context, it, pkg) == Outcome.FAILED }
        prefs(context).edit().putString("lastFailed", failed.joinToString(",")).apply()
        failed
    }

    /** Marks [pkg] as the running session before changes are made, so the monitor does not undo them. */
    fun claim(context: Context, pkg: String) = prefs(context).edit().putString("session", pkg).commit()

    /** Undoes what other games left behind. */
    fun restoreOthers(context: Context, pkg: String) =
        engine(context).restore { it.owner != Change.MANUAL && it.owner != pkg }

    fun revert(context: Context, id: String) = engine(context).restore { it.tweak == id }.isEmpty()

    /** Ends the game session. Manual changes stay. */
    fun restoreSession(context: Context) = engine(context).restore { it.owner != Change.MANUAL }

    fun restoreAll(context: Context) = engine(context).restore()

    /** Closes background processes. Nothing to restore. Returns free RAM in MB before and after. */
    fun freeRam(context: Context): Pair<Long, Long>? {
        val sys = AndroidSys(context)
        val stats = com.scalelauncher.app.Stats(context)
        val before = stats.freeRamMb()
        if (sys.shell(listOf("am", "kill-all"))?.first != true) return null
        Thread.sleep(800)
        return before to stats.freeRamMb()
    }

    /** Lets restores keep working without a shell, for example after a reboot. */
    fun grantSecureSettings(context: Context) {
        if (!secureGranted(context)) AndroidSys(context).shell(
            listOf("pm", "grant", context.packageName, "android.permission.WRITE_SECURE_SETTINGS"))
    }
}

/** Drops a saved original without restoring it. Only for entries that can never be restored. */
fun forget(context: Context, id: String) = Boost.engine(context).forget(id)
