package com.scalelauncher.app

import android.content.Context
import android.content.SharedPreferences
import java.util.Locale
import android.graphics.Color
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.SpannableString
import android.text.style.RelativeSizeSpan
import android.text.style.ForegroundColorSpan
import android.widget.TextView

/** Shared by the real overlay and the preview in Settings. */
object OverlayLook {
    private fun color(prefs: SharedPreferences, key: String, fallback: Int) =
        Color.parseColor(OVERLAY_COLORS[prefs.getInt(key, fallback)].second)

    fun meter(view: TextView, prefs: SharedPreferences, value: Int?, extra: String = "") {
        val density = view.resources.displayMetrics.density
        val tint = color(prefs, "meterColor", 0)
        val number = value?.toString() ?: "--"
        val details = mutableListOf<String>()
        if (prefs.getBoolean("showMs", false)) details += value?.takeIf { it > 0 }?.let { String.format(Locale.US, "%.1f ms/frame", 1000f / it) } ?: "-- ms/frame"
        if (extra.isNotEmpty()) details += extra
        val detailText = details.joinToString("  ·  ")
        val text = SpannableString("$number FPS" + if (detailText.isEmpty()) "" else "\n$detailText")
        text.setSpan(RelativeSizeSpan(0.6f), number.length, text.length, 0)
        val pingMatch = Regex("PING\\s+(\\d+)ms", RegexOption.IGNORE_CASE).find(text.toString())
        if (pingMatch != null) {
            val ping = pingMatch.groupValues[1].toLongOrNull()
            val pingColor = when {
                ping == null -> Color.LTGRAY
                ping <= 90L -> Color.rgb(65, 230, 135)
                ping <= 198L -> Color.rgb(255, 205, 65)
                else -> Color.rgb(255, 75, 85)
            }
            text.setSpan(ForegroundColorSpan(pingColor), pingMatch.range.first, pingMatch.range.last + 1, 0)
        }
        view.text = text
        view.textSize = prefs.getInt("panel", 14).toFloat()
        view.typeface = when (prefs.getInt("meterFont", 0)) {
            1 -> Typeface.create("sans-serif-condensed", Typeface.BOLD)
            2 -> Typeface.create("serif", Typeface.BOLD)
            3 -> Typeface.create("sans-serif", Typeface.BOLD)
            else -> Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        }
        view.setTextColor(tint)
        val side = (12 * density).toInt()
        val edge = (5 * density).toInt()
        view.setPadding(side, edge, side, edge)
        val style = prefs.getInt("meterStyle", 0).coerceIn(0, 3)
        view.background = GradientDrawable().apply {
            when (style) {
                1 -> { setColor(Color.TRANSPARENT); cornerRadius = 0f }
                2 -> { setColor(Color.parseColor("#E6101018")); cornerRadius = 10 * density; setStroke((1f * density).toInt(), Look.mix(tint, Color.WHITE, 0.15f)) }
                3 -> { setColor(Color.parseColor("#55000000")); cornerRadius = 8 * density; setStroke((2f * density).toInt(), tint) }
                else -> { setColor(Color.parseColor("#D90A0A14")); cornerRadius = 40 * density; setStroke((1.5f * density).toInt(), tint) }
            }
        }
        view.alpha = prefs.getInt("meterOpacity", 90) / 100f
    }

    private fun loadCrosshair(context: Context, value: String?): Bitmap? {
        if (value.isNullOrBlank()) return null
        return runCatching {
            val uri = Uri.parse(value)
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sample = 1
            while (bounds.outWidth / sample > 512 || bounds.outHeight / sample > 512) sample *= 2
            val options = BitmapFactory.Options().apply { inSampleSize = sample }
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
        }.getOrNull()
    }

    /** Returns the side length in pixels. */
    fun crosshair(view: CrosshairView, prefs: SharedPreferences, context: Context): Int {
        view.shape = prefs.getInt("crossShape", 1)
        view.color = color(prefs, "crossColor", 1)
        view.thickness = prefs.getInt("crossThick", 3).toFloat()
        view.customBitmap = loadCrosshair(context, prefs.getString("crossImageUri", null))
        view.invalidate()
        return (prefs.getInt("crossSize", 28) * context.resources.displayMetrics.density).toInt()
    }
}
