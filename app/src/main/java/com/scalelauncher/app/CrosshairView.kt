package com.scalelauncher.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Bitmap
import android.graphics.RectF
import android.graphics.Color
import android.graphics.Paint
import android.view.View

/** A static drawing. It never reads the game or sends input to it. */
class CrosshairView(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    var shape = 1
    var color = Color.GREEN
    var thickness = 3f
    var customBitmap: Bitmap? = null

    override fun onDraw(canvas: Canvas) {
        val c = width / 2f
        customBitmap?.let { bitmap ->
            val scale = minOf(width.toFloat() / bitmap.width, height.toFloat() / bitmap.height)
            val w = bitmap.width * scale
            val h = bitmap.height * scale
            val dst = RectF((width - w) / 2f, (height - h) / 2f, (width + w) / 2f, (height + h) / 2f)
            paint.alpha = 255
            canvas.drawBitmap(bitmap, null, dst, paint)
            return
        }
        val stroke = thickness * resources.displayMetrics.density / 2f
        val radius = c - stroke
        paint.color = color
        paint.strokeWidth = stroke
        if (shape == 0) {
            paint.style = Paint.Style.FILL
            canvas.drawCircle(c, c, radius / 3f + stroke, paint)
            return
        }
        paint.style = Paint.Style.STROKE
        if (shape == 2) canvas.drawCircle(c, c, radius, paint)
        if (shape == 1 || shape == 3) {
            val gap = radius / 3f
            canvas.drawLine(c, c - radius, c, c - gap, paint)
            canvas.drawLine(c, c + gap, c, c + radius, paint)
            canvas.drawLine(c - radius, c, c - gap, c, paint)
            canvas.drawLine(c + gap, c, c + radius, c, paint)
        }
        if (shape >= 2) {
            paint.style = Paint.Style.FILL
            canvas.drawCircle(c, c, stroke, paint)
        }
    }
}
