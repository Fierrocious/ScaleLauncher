package com.scalelauncher.app

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.SpannableString
import android.text.style.RelativeSizeSpan
import android.widget.TextView

/** Shared by the real overlay and the preview in Settings. */
object OverlayLook {
    private fun color(prefs: SharedPreferences, key: String, fallback: Int) =
        Color.parseColor(OVERLAY_COLORS[prefs.getInt(key, fallback)].second)

    fun meter(view: TextView, prefs: SharedPreferences, value: Int?, extra: String = "") {
        val density = view.resources.displayMetrics.density
        val tint = color(prefs, "meterColor", 0)
        val number = value?.toString() ?: "--"
        val text = SpannableString("$number FPS" + if (extra.isEmpty()) "" else "\n$extra")
        text.setSpan(RelativeSizeSpan(0.6f), number.length, text.length, 0)
        view.text = text
        view.textSize = prefs.getInt("panel", 14).toFloat()
        view.typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        view.setTextColor(tint)
        val side = (12 * density).toInt()
        val edge = (5 * density).toInt()
        view.setPadding(side, edge, side, edge)
        view.background = GradientDrawable().apply {
            setColor(Color.parseColor("#D90A0A14"))
            cornerRadius = 40 * density
            setStroke((1.5f * density).toInt(), tint)
        }
        view.alpha = prefs.getInt("meterOpacity", 90) / 100f
    }

    /** Returns the side length in pixels. */
    fun crosshair(view: CrosshairView, prefs: SharedPreferences, context: Context): Int {
        view.shape = prefs.getInt("crossShape", 1)
        view.color = color(prefs, "crossColor", 1)
        view.thickness = prefs.getInt("crossThick", 3).toFloat()
        view.invalidate()
        return (prefs.getInt("crossSize", 28) * context.resources.displayMetrics.density).toInt()
    }
}
