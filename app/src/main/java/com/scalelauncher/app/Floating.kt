package com.scalelauncher.app

import android.content.Context
import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.widget.ImageView

/** Pieces of the floating assistant. It is set per game. */
object Floating {
    fun enabled(prefs: SharedPreferences, pkg: String) = prefs.getBoolean("float:$pkg", false)

    fun detailed(prefs: SharedPreferences) = prefs.getBoolean("showCpu", false) ||
        prefs.getBoolean("showGpu", false) || prefs.getBoolean("showTemp", false)

    fun isGame(context: Context, pkg: String) = runCatching {
        context.packageManager.getApplicationInfo(pkg, 0).category == ApplicationInfo.CATEGORY_GAME
    }.getOrDefault(false)

    fun assistantColor(prefs: SharedPreferences): Int {
        val selected = prefs.getInt("assistantColor", -1)
        return if (selected < 0) Look.accent(prefs, true) else android.graphics.Color.parseColor(OVERLAY_COLORS[selected.coerceIn(0, OVERLAY_COLORS.lastIndex)].second)
    }

    fun bubblePixels(context: Context, prefs: SharedPreferences) =
        (prefs.getInt("bubbleSize", 48) * context.resources.displayMetrics.density).toInt()

    /** Same picture as the app logo. Opacity never goes low enough to make it invisible. */
    fun bubble(context: Context, prefs: SharedPreferences) = ImageView(context).apply {
        val density = resources.displayMetrics.density
        setImageResource(R.drawable.icon_fg)
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Look.mix(assistantColor(prefs), Color.BLACK, 0.9f))
            setStroke((2 * density).toInt(), assistantColor(prefs))
        }
        scaleType = ImageView.ScaleType.FIT_CENTER
        setColorFilter(assistantColor(prefs))
        alpha = prefs.getInt("bubbleOpacity", 90).coerceIn(10, 100) / 100f
    }
}
