package com.scalelauncher.app

import android.animation.ValueAnimator
import android.content.Context
import android.content.SharedPreferences
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.PixelFormat
import android.graphics.Shader
import android.graphics.SweepGradient
import android.graphics.drawable.Drawable
import android.view.View
import android.view.animation.LinearInterpolator

val ANIMATION_LEVELS = listOf("Full", "Light", "Off")
val LAUNCH_EFFECTS = listOf("Whirlpool", "Warp lines", "Spin", "Fade")

object Motion {
    /** 0 full, 1 light (no looping effects), 2 off. */
    fun level(prefs: SharedPreferences) =
        prefs.getInt("motion", if (prefs.getBoolean("calm", false)) 2 else 0).coerceIn(0, 2)
}

/** A looping clock that only runs while its view is on screen. */
abstract class LoopView(context: Context, private val period: Long, private val moving: Boolean) : View(context) {
    protected var phase = 0f
    private var clock: ValueAnimator? = null

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        run()
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        if (isVisible) run() else stop()
    }

    override fun onDetachedFromWindow() {
        stop()
        super.onDetachedFromWindow()
    }

    private fun run() {
        if (!moving || clock != null) return
        clock = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = period
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                phase = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private fun stop() {
        clock?.cancel()
        clock = null
    }
}

/** The middle button: a lightning bolt in an eight-sided tube with liquid flowing round it. */
class CoreButton(context: Context, private val accentColor: () -> Int, private val innerColor: () -> Int, moving: Boolean) :
    LoopView(context, 2400, moving) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tube = Path()
    private val bolt = Path()
    private val turn = Matrix()

    override fun onDraw(canvas: Canvas) {
        val accent = accentColor()
        val inner = innerColor()
        val c = width / 2f
        val unit = width / 100f
        fun octagon(radius: Float) {
            tube.reset()
            for (i in 0..7) {
                val angle = Math.toRadians(22.5 + i * 45)
                val x = c + radius * Math.cos(angle).toFloat()
                val y = height / 2f + radius * Math.sin(angle).toFloat()
                if (i == 0) tube.moveTo(x, y) else tube.lineTo(x, y)
            }
            tube.close()
        }
        octagon(40 * unit)
        paint.shader = null
        paint.style = Paint.Style.FILL
        paint.color = inner
        canvas.drawPath(tube, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeJoin = Paint.Join.ROUND
        // Soft glow made of wider, fainter strokes.
        for ((thick, alpha) in listOf(18f to 30, 13f to 60)) {
            paint.strokeWidth = thick * unit
            paint.color = accent
            paint.alpha = alpha
            canvas.drawPath(tube, paint)
        }
        paint.alpha = 255
        paint.strokeWidth = 8 * unit
        paint.color = Look.mix(accent, Color.BLACK, 0.65f)
        canvas.drawPath(tube, paint)
        val light = Look.mix(accent, Color.WHITE, 0.55f)
        val dim = Look.mix(accent, Color.BLACK, 0.45f)
        val flow = SweepGradient(c, height / 2f, intArrayOf(dim, accent, light, dim, accent, light, dim), null)
        turn.setRotate(phase * 360, c, height / 2f)
        flow.setLocalMatrix(turn)
        paint.shader = flow
        paint.color = Color.WHITE
        paint.strokeWidth = 5 * unit
        canvas.drawPath(tube, paint)
        paint.shader = null

        bolt.reset()
        val points = listOf(56f to 25f, 35f to 54f, 48f to 54f, 43f to 76f, 66f to 44f, 52f to 44f)
        points.forEachIndexed { i, (x, y) ->
            val px = x * unit
            val py = y * unit + (height - width) / 2f
            if (i == 0) bolt.moveTo(px, py) else bolt.lineTo(px, py)
        }
        bolt.close()
        paint.style = Paint.Style.FILL
        paint.color = accent
        canvas.drawPath(bolt, paint)
    }
}

/** A glowing frame with a light that travels down the panel. */
class GlowFrame(private val accent: Int, private val density: Float, private val shape: Int = 0) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    var phase = 0f
        set(value) {
            field = value
            invalidateSelf()
        }

    override fun draw(canvas: Canvas) {
        val w = bounds.width().toFloat()
        val h = bounds.height().toFloat()
        val outline = Path().apply {
            when (shape) {
                1, 3 -> addRoundRect(android.graphics.RectF(0f, 0f, w, h),
                    (if (shape == 1) 12f else 24f) * density, (if (shape == 1) 12f else 24f) * density, Path.Direction.CW)
                2 -> addRect(0f, 0f, w, h, Path.Direction.CW)
                else -> { val cut = 18f * density; moveTo(cut, 0f); lineTo(w-cut, 0f); lineTo(w, cut); lineTo(w, h-cut); lineTo(w-cut, h); lineTo(cut, h); lineTo(0f, h-cut); lineTo(0f, cut); close() }
            }
        }
        canvas.save()
        canvas.clipPath(outline)
        paint.style = Paint.Style.FILL
        paint.shader = LinearGradient(0f, 0f, w, h, Color.parseColor("#FF050507"),
            Look.mix(accent, Color.BLACK, 0.85f), Shader.TileMode.CLAMP)
        canvas.drawRect(bounds, paint)
        // Faint grid, like a game console screen.
        paint.shader = null
        paint.color = accent
        paint.alpha = 16
        paint.strokeWidth = density
        var line = 0f
        while (line < h) {
            canvas.drawLine(0f, line, w, line, paint)
            line += 22 * density
        }
        paint.alpha = 255
        paint.style = Paint.Style.STROKE
        for ((thick, alpha) in listOf(10f to 30, 6f to 70)) {
            paint.strokeWidth = thick * density
            paint.alpha = alpha
            canvas.drawRect(bounds, paint)
        }
        paint.alpha = 255
        paint.strokeWidth = 2 * density
        val y = (phase * 2 - 0.5f) * h
        paint.shader = LinearGradient(0f, y - h / 4, 0f, y + h / 4,
            intArrayOf(accent, Color.WHITE, accent), null, Shader.TileMode.CLAMP)
        canvas.drawPath(outline, paint)
        paint.shader = null
        canvas.restore()
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) {}
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}

/** A live FPS number with a short history graph. */
class FpsMonitor(context: Context, private val accent: Int) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val history = ArrayDeque<Int>()
    private var latest: Int? = null

    fun add(value: Int?) {
        latest = value
        history.addLast(value ?: 0)
        while (history.size > 60) history.removeFirst()
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val d = resources.displayMetrics.density
        paint.style = Paint.Style.FILL
        paint.color = accent
        paint.alpha = 30
        canvas.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), 10 * d, 10 * d, paint)
        paint.alpha = 255
        paint.color = Color.WHITE
        paint.isFakeBoldText = true
        paint.textSize = 26 * d
        canvas.drawText(latest?.toString() ?: "--", 10 * d, height / 2f + 6 * d, paint)
        paint.textSize = 10 * d
        paint.color = accent
        canvas.drawText("LIVE FPS", 10 * d, height - 8 * d, paint)
        val left = 80 * d
        val top = 8 * d
        val bottom = height - 8 * d
        val ceiling = maxOf(60, history.maxOrNull() ?: 0).toFloat()
        path.reset()
        history.forEachIndexed { i, value ->
            val x = left + (width - left - 10 * d) * i / 59f
            val y = bottom - (bottom - top) * value / ceiling
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2 * d
        canvas.drawPath(path, paint)
    }
}

/** A one-time burst used on launch and when a setting is switched. */
class Burst(context: Context, private val accent: Int, private val kind: Int) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var t = 0f

    fun play(millis: Long, end: () -> Unit = {}) {
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = millis
            addUpdateListener {
                t = it.animatedValue as Float
                invalidate()
                if (t >= 1f) post(end)
            }
            start()
        }
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val reach = maxOf(width, height) / 2f
        val d = resources.displayMetrics.density
        paint.color = accent
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 3 * d
        if (kind == 2) {
            val bounds = RectF(cx - reach * t, cy - reach * t, cx + reach * t, cy + reach * t)
            for (i in 0 until 5) {
                canvas.save()
                canvas.rotate(t * 720f + i * 72f, cx, cy)
                paint.alpha = ((1f - t) * 220).toInt()
                paint.strokeWidth = (2f + i * 0.5f) * d
                canvas.drawArc(bounds, 20f, 235f, false, paint)
                canvas.restore()
            }
        } else if (kind == 1) {
            for (i in 0 until 36) {
                val angle = Math.toRadians(i * 10.0 + (i % 3) * 3)
                val from = reach * ((t * 1.6f + (i % 5) * 0.12f) % 1f)
                val to = from + reach * 0.18f
                paint.alpha = 220
                canvas.drawLine(cx + from * Math.cos(angle).toFloat(), cy + from * Math.sin(angle).toFloat(),
                    cx + to * Math.cos(angle).toFloat(), cy + to * Math.sin(angle).toFloat(), paint)
            }
        } else {
            for (i in 0..2) {
                val part = (t * 1.5f - i * 0.22f).coerceIn(0f, 1f)
                paint.alpha = ((1 - part) * 230).toInt()
                if (part > 0f) canvas.drawCircle(cx, cy, reach * part, paint)
            }
        }
    }
}
