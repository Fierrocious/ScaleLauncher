package com.scalelauncher.app

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager

/** Device readings. CPU and GPU need Shizuku, and some phones hide the GPU value. */
class Stats(private val context: Context) {
    private var lastTotal = 0L
    private var lastIdle = 0L

    fun temperature(): Float? {
        val battery = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val value = battery?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1) ?: -1
        return if (value > 0) value / 10f else null
    }

    fun freeRamMb(): Long {
        val info = ActivityManager.MemoryInfo()
        context.getSystemService(ActivityManager::class.java).getMemoryInfo(info)
        return info.availMem / (1024 * 1024)
    }

    /** Percent busy since the previous call. */
    fun cpu(shell: IShell): Int? {
        val line = shell.run(arrayOf("sh", "-c", "head -n 1 /proc/stat"))
            .lines().firstOrNull { it.startsWith("cpu ") } ?: return null
        val values = line.split(' ').mapNotNull { it.toLongOrNull() }
        if (values.size < 5) return null
        val total = values.take(8).sum()
        val idle = values[3] + values[4]
        val spent = total - lastTotal
        val rest = idle - lastIdle
        val first = lastTotal == 0L
        lastTotal = total
        lastIdle = idle
        return if (first || spent <= 0) null else (100 * (spent - rest) / spent).toInt().coerceIn(0, 100)
    }

    /** Adreno only. */
    fun gpu(shell: IShell): Int? {
        val result = shell.run(arrayOf("cat", "/sys/class/kgsl/kgsl-3d0/gpu_busy_percentage"))
        if (!result.startsWith("0\n")) return null
        return result.substringAfter('\n').trim().substringBefore(' ').removeSuffix("%").toIntOrNull()
    }
}
