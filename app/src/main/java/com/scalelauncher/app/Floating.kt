package com.scalelauncher.app

import android.content.Context
import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.TextView

/** Settings shared by the floating window and its Settings page. */
object Floating {
    /** floatMode: 0 off for all, 1 chosen games, 2 all games. */
    fun enabled(prefs: SharedPreferences, pkg: String) = when (prefs.getInt("floatMode", 0)) {
        1 -> prefs.getBoolean("float:$pkg", false)
        2 -> true
        else -> false
    }

    fun detailed(prefs: SharedPreferences) = prefs.getBoolean("showCpu", false) ||
        prefs.getBoolean("showGpu", false) || prefs.getBoolean("showTemp", false)

    fun isGame(context: Context, pkg: String) = runCatching {
        context.packageManager.getApplicationInfo(pkg, 0).category == ApplicationInfo.CATEGORY_GAME
    }.getOrDefault(false)

    /** The round JBF button. Opacity never goes low enough to make it invisible. */
    fun bubble(context: Context, prefs: SharedPreferences) = TextView(context).apply {
        val side = (prefs.getInt("bubbleSize", 48) * resources.displayMetrics.density).toInt()
        text = "JBF"
        setTextColor(Color.WHITE)
        textSize = prefs.getInt("bubbleSize", 48) / 4f
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        gravity = Gravity.CENTER
        width = side
        height = side
        background = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(Color.parseColor("#6A2CF5"), Color.parseColor("#00A9C7"))
        ).apply {
            shape = GradientDrawable.OVAL
            setStroke((2 * resources.displayMetrics.density).toInt(), Color.WHITE)
        }
        alpha = prefs.getInt("bubbleOpacity", 90).coerceIn(30, 100) / 100f
    }
}
