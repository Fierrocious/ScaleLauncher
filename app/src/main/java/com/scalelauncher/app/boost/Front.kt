package com.scalelauncher.app.boost

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Process
import com.scalelauncher.app.Shell

/** Which app is on screen, and whether a game has been closed. */
class Front(private val context: Context) {
    private var last: String? = null
    private var since = 0L

    fun current(): String? {
        if (hasUsageAccess(context)) {
            val now = System.currentTimeMillis()
            val events = context.getSystemService(UsageStatsManager::class.java)
                .queryEvents(if (since == 0L) now - 3_600_000 else since - 2000, now)
            val event = UsageEvents.Event()
            while (events.hasNextEvent()) {
                events.getNextEvent(event)
                @Suppress("DEPRECATION")
                if (event.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND) last = event.packageName
            }
            since = now
            return last
        }
        val out = sh("dumpsys activity activities | grep -E 'topResumedActivity|mResumedActivity'") ?: return null
        return Regex(" u\\d+ ([A-Za-z0-9_.]+)/").find(out)?.groupValues?.get(1)
    }

    /** True only when a shell confirms the process ended or the recents card is gone. */
    fun closed(pkg: String): Boolean {
        if (!pkg.matches(Regex("[A-Za-z0-9_.]+"))) return false
        val pid = sh("pidof $pkg || echo none") ?: return false
        if (pid.trim() == "none") return true
        val recents = sh("dumpsys activity recents") ?: return false
        val cards = recents.lines().filter { "Recent #" in it }
        val name = Regex("(?<![A-Za-z0-9_.])" + Regex.escape(pkg) + "(?![A-Za-z0-9_.])")
        return cards.isNotEmpty() && cards.none { name.containsMatchIn(it) }
    }

    private fun sh(line: String): String? {
        val service = Shell.service ?: return null
        val result = runCatching { service.run(arrayOf("sh", "-c", line)) }.getOrNull() ?: return null
        return result.substringAfter('\n')
    }

    companion object {
        @Suppress("DEPRECATION")
        fun hasUsageAccess(context: Context) = context.getSystemService(AppOpsManager::class.java)
            .checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName) == AppOpsManager.MODE_ALLOWED
    }
}
