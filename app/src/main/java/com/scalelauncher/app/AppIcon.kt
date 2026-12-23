package com.scalelauncher.app

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Color

/** Android only allows switching between icons built into the app, so one exists per color. */
object AppIcon {
    private val colors = listOf(
        "Red" to "#FF1F2D", "Cyan" to "#00F5FF", "Green" to "#39FF6A", "Yellow" to "#FFD633",
        "Pink" to "#FF2BD6", "Blue" to "#4D8DFF", "White" to "#FFFFFF"
    )

    fun match(context: Context, accent: Int) {
        val best = colors.minBy { (_, hex) ->
            val c = Color.parseColor(hex)
            val r = Color.red(c) - Color.red(accent)
            val g = Color.green(c) - Color.green(accent)
            val b = Color.blue(c) - Color.blue(accent)
            r * r + g * g + b * b
        }.first
        // Enable the new one first so the app never has no icon.
        for ((name, _) in colors.sortedByDescending { it.first == best }) {
            val state = if (name == best) PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            else PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            context.packageManager.setComponentEnabledSetting(
                ComponentName(context.packageName, "com.scalelauncher.app.Icon$name"),
                state, PackageManager.DONT_KILL_APP
            )
        }
    }
}
