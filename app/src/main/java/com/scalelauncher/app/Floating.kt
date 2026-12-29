package com.scalelauncher.app

import android.content.Context
import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.View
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

/** A ring that shows one reading. It only redraws when the value changes. */
class Gauge(context: Context, private val title: String, private val accent: Int) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val area = RectF()
    private val path = Path()
    private var fraction = 0f
    private var text = "n/a"

    fun set(value: String, part: Float) {
        if (value == text && part == fraction) return
        text = value
        fraction = part.coerceIn(0f, 1f)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val density = resources.displayMetrics.density
        val cx = width / 2f
        val cy = height / 2f
        val radius = minOf(width, height) / 2f - 5 * density
        area.set(cx - radius, cy - radius, cx + radius, cy + radius)
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeWidth = 4 * density
        paint.color = Look.mix(accent, Color.BLACK, 0.75f)
        path.reset()
        path.addArc(area, 135f, 270f)
        canvas.drawPath(path, paint)
        paint.color = accent
        canvas.drawArc(area, 135f, 270f * fraction, false, paint)
        paint.style = Paint.Style.FILL
        paint.textAlign = Paint.Align.CENTER
        paint.typeface = Typeface.DEFAULT_BOLD
        paint.color = Color.WHITE
        paint.textSize = 12 * density
        canvas.drawText(text, cx, cy + 3 * density, paint)
        paint.color = Color.parseColor("#B8B8C0")
        paint.textSize = 9 * density
        canvas.drawText(title, cx, cy + radius, paint)
    }
}
