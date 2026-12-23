package com.scalelauncher.app

import android.content.SharedPreferences
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable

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

    fun box(prefs: SharedPreferences, density: Float, fill: Int, line: Int): Drawable =
        ShapeBox(
            prefs.getInt("shape", 0).coerceIn(0, SHAPES.lastIndex),
            style(prefs).corners.map { it * density }, density, fill,
            if (style(prefs).outline) line else Color.TRANSPARENT
        )
}

/** A filled, outlined box in the shape the user picked. */
class ShapeBox(
    private val shape: Int,
    private val corners: List<Float>,
    private val density: Float,
    private val fill: Int,
    private val line: Int
) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()

    override fun draw(canvas: Canvas) {
        val area = RectF(bounds)
        area.inset(density, density)
        val w = area.width()
        val h = area.height()
        path.reset()
        when (shape) {
            3 -> {
                val lean = minOf(12 * density, h / 4)
                path.moveTo(area.left + lean, area.top)
                path.lineTo(area.right, area.top)
                path.lineTo(area.right - lean, area.bottom)
                path.lineTo(area.left, area.bottom)
                path.close()
            }
            4 -> {
                // Two opposite corners are cut off into straight sides.
                val cut = minOf(16 * density, minOf(w, h) / 3)
                val round = minOf(8 * density, minOf(w, h) / 6)
                path.moveTo(area.left + cut, area.top)
                path.lineTo(area.right - round, area.top)
                path.quadTo(area.right, area.top, area.right, area.top + round)
                path.lineTo(area.right, area.bottom - cut)
                path.lineTo(area.right - cut, area.bottom)
                path.lineTo(area.left + round, area.bottom)
                path.quadTo(area.left, area.bottom, area.left, area.bottom - round)
                path.lineTo(area.left, area.top + cut)
                path.close()
            }
            else -> {
                val radii = when (shape) {
                    1 -> List(4) { 16 * density }
                    2 -> List(4) { 0f }
                    5 -> List(4) { minOf(h / 2, 30 * density) }
                    else -> corners
                }
                path.addRoundRect(area, radii.flatMap { listOf(it, it) }.toFloatArray(), Path.Direction.CW)
            }
        }
        paint.style = Paint.Style.FILL
        paint.color = fill
        canvas.drawPath(path, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.5f * density
        paint.color = line
        canvas.drawPath(path, paint)
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: ColorFilter?) {}
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}
