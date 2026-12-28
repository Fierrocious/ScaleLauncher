package com.scalelauncher.app

import android.content.SharedPreferences
import android.graphics.Color

val SHAPES = listOf("Design", "Rounded", "Sharp", "Slanted", "Cut corners", "Pill")

/** Colors and shapes shared by the app and the in-game panel, so they always match. */
object Look {
    fun style(prefs: SharedPreferences) = Style.all[prefs.getInt("style", 0).coerceIn(0, Style.all.lastIndex)]

    fun accent(prefs: SharedPreferences, dark: Boolean): Int {
        val pick = prefs.getInt("accent", 0)
        if (pick == 0) return Color.parseColor(style(prefs).colors(dark)[4])
        val color = Color.parseColor(OVERLAY_COLORS[(pick - 1).coerceIn(0, OVERLAY_COLORS.lastIndex)].second)
        // Darken bright accents on light backgrounds so text stays readable.
        return if (dark) color else mix(color, Color.BLACK, 0.45f)
    }

    /** The outline color. It follows the chosen accent. */
    fun second(prefs: SharedPreferences, dark: Boolean): Int {
        if (prefs.getInt("accent", 0) == 0) return Color.parseColor(style(prefs).colors(dark)[5])
        return mix(accent(prefs, dark), if (dark) Color.BLACK else Color.WHITE, 0.4f)
    }

    fun mix(a: Int, b: Int, amount: Float) = Color.rgb(
        (Color.red(a) * (1 - amount) + Color.red(b) * amount).toInt(),
        (Color.green(a) * (1 - amount) + Color.green(b) * amount).toInt(),
        (Color.blue(a) * (1 - amount) + Color.blue(b) * amount).toInt()
    )
}
