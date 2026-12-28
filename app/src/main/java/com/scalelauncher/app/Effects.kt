package com.scalelauncher.app

import android.content.SharedPreferences

val ANIMATION_LEVELS = listOf("Full", "Light", "Off")
val LAUNCH_EFFECTS = listOf("Whirlpool", "Warp lines", "Spin", "Fade")

object Motion {
    /** 0 full, 1 light (no looping effects), 2 off. */
    fun level(prefs: SharedPreferences) =
        prefs.getInt("motion", if (prefs.getBoolean("calm", false)) 2 else 0).coerceIn(0, 2)
}

val BLUR_LEVELS = listOf("Off", "Light", "Full")
