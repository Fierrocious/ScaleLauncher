package com.scalelauncher.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup.LayoutParams
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

class Palette(val dark: Boolean) {
    val text = if (dark) 0xFFEAF6FF.toInt() else 0xFF15101F.toInt()
    val dim = if (dark) 0xFF8C9BB5.toInt() else 0xFF5C5870.toInt()
    val cyan = if (dark) 0xFF00F0FF.toInt() else 0xFF00707F.toInt()
    val pink = if (dark) 0xFFFF2A9D.toInt() else 0xFFC0006A.toInt()
    val panel = if (dark) 0xE6141226.toInt() else 0xFFFFFFFF.toInt()
    val background = if (dark) intArrayOf(0xFF07070F.toInt(), 0xFF170A26.toInt(), 0xFF041A22.toInt())
    else intArrayOf(0xFFF4F1FF.toInt(), 0xFFFFF0F8.toInt(), 0xFFE9FBFF.toInt())
}

/** Panel with two cut corners and a neon outline. */
class CutPanel(private val fill: Int, private val line: Int, private val cut: Float) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()

    override fun draw(canvas: Canvas) {
        val b = bounds
        val l = b.left + 2f
        val t = b.top + 2f
        val r = b.right - 2f
        val bottom = b.bottom - 2f
        path.reset()
        path.moveTo(l + cut, t)
        path.lineTo(r, t)
        path.lineTo(r, bottom - cut)
        path.lineTo(r - cut, bottom)
        path.lineTo(l, bottom)
        path.lineTo(l, t + cut)
        path.close()
        paint.style = Paint.Style.FILL
        paint.color = fill
        canvas.drawPath(path, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 3f
        paint.color = line
        canvas.drawPath(path, paint)
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: ColorFilter?) {}
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}

class Ui(private val context: Context, val colors: Palette) {
    fun dp(value: Int) = (value * context.resources.displayMetrics.density).toInt()

    fun panel(line: Int = colors.cyan, fill: Int = colors.panel) = CutPanel(fill, line, dp(14).toFloat())

    fun label(value: String, size: Float, color: Int = colors.text) = TextView(context).apply {
        text = value
        textSize = size
        setTextColor(color)
    }

    fun title(value: String, size: Float, color: Int = colors.cyan) = label(value, size, color).apply {
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        letterSpacing = 0.08f
    }

    fun column() = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

    fun row() = LinearLayout(context)

    fun full(top: Int = 10) = LinearLayout.LayoutParams(
        LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT
    ).apply { topMargin = dp(top) }

    fun weighted() = LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
        setMargins(dp(3), dp(3), dp(3), dp(3))
    }

    fun button(value: String, line: Int = colors.cyan, action: () -> Unit) = Button(context).apply {
        text = value
        isAllCaps = false
        textSize = 14f
        setTextColor(colors.text)
        stateListAnimator = null
        background = panel(line)
        press(this)
        setOnClickListener { action() }
    }

    /** Shrinks a view slightly while it is held. */
    fun press(view: View) {
        view.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> v.animate().scaleX(0.95f).scaleY(0.95f).setDuration(80).start()
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                    v.animate().scaleX(1f).scaleY(1f).setDuration(140).start()
            }
            false
        }
    }

    fun appear(view: View, order: Int) {
        view.alpha = 0f
        view.translationY = dp(24).toFloat()
        view.animate().alpha(1f).translationY(0f).setStartDelay(order * 40L).setDuration(260).start()
    }
}
