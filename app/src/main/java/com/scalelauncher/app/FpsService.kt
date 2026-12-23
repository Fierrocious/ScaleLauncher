package com.scalelauncher.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import kotlin.concurrent.thread

/** Draws the FPS panel in its own window, so game resolution scaling does not change its size. */
class FpsService : Service() {
    private var panel: TextView? = null
    @Volatile private var generation = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val pkg = intent?.getStringExtra("pkg")
        if (pkg == null || intent?.action == "stop") {
            stopSelf()
            return START_NOT_STICKY
        }
        startInForeground()
        showPanel(getSharedPreferences("games", MODE_PRIVATE).getInt("panel", 14))
        poll(pkg, ++generation)
        return START_NOT_STICKY
    }

    private fun startInForeground() {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel("fps", "FPS meter", NotificationManager.IMPORTANCE_LOW)
        )
        val stop = PendingIntent.getService(
            this, 0, Intent(this, FpsService::class.java).setAction("stop"),
            PendingIntent.FLAG_IMMUTABLE
        )
        val notification = Notification.Builder(this, "fps")
            .setSmallIcon(R.drawable.icon_fg)
            .setContentTitle("FPS meter is on")
            .setContentText("Tap to stop")
            .setContentIntent(stop)
            .build()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(1, notification)
        }
    }

    private fun showPanel(size: Int) {
        val windows = getSystemService(WindowManager::class.java)
        panel?.let { windows.removeView(it) }
        val density = resources.displayMetrics.density
        val view = TextView(this).apply {
            text = "-- FPS"
            textSize = size.toFloat()
            typeface = Typeface.MONOSPACE
            setTextColor(Color.parseColor("#00F5FF"))
            val pad = (6 * density).toInt()
            setPadding(pad * 2, pad, pad * 2, pad)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#CC0A0A14"))
                cornerRadius = 6 * density
                setStroke((1 * density).toInt(), Color.parseColor("#FF2BD6"))
            }
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 40
            y = 80
        }
        var startX = 0
        var startY = 0
        var touchX = 0f
        var touchY = 0f
        var downAt = 0L
        view.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    startX = params.x
                    startY = params.y
                    touchX = event.rawX
                    touchY = event.rawY
                    downAt = event.eventTime
                }
                MotionEvent.ACTION_MOVE -> {
                    params.x = startX + (event.rawX - touchX).toInt()
                    params.y = startY + (event.rawY - touchY).toInt()
                    windows.updateViewLayout(view, params)
                }
                MotionEvent.ACTION_UP -> {
                    val still = Math.abs(event.rawX - touchX) < 20 && Math.abs(event.rawY - touchY) < 20
                    if (still && event.eventTime - downAt > 700) stopSelf()
                }
            }
            true
        }
        windows.addView(view, params)
        panel = view
    }

    private fun poll(pkg: String, mine: Int) {
        thread {
            val script = "dumpsys SurfaceFlinger --timestats -dump -maxlayers 12 | " +
                "grep -E 'layerName|totalFrames|averageFPS'; " +
                "dumpsys SurfaceFlinger --timestats -clear -enable"
            runCatching {
                while (generation == mine) {
                    Thread.sleep(1000)
                    val shell = Shell.service
                    var value: Int? = null
                    var inFront: Boolean? = null
                    if (shell != null) {
                        inFront = Foreground.isInFront(shell, pkg)
                        if (inFront != false) {
                            val average = parse(shell.run(arrayOf("sh", "-c", script)), pkg)
                            value = frameTimes(shell, pkg) ?: average
                        }
                    }
                    panel?.post {
                        panel?.visibility = if (inFront == false) View.INVISIBLE else View.VISIBLE
                        panel?.text = if (value == null) "-- FPS" else "$value FPS"
                    }
                }
            }
        }
    }

    /** Counts frames shown in the last second on the game's drawing layers. */
    private fun frameTimes(shell: IShell, pkg: String): Int? {
        val layers = shell.run(arrayOf("dumpsys", "SurfaceFlinger", "--list")).lines()
            .filter { pkg in it }
            .map { it.trim().removePrefix("RequestedLayerState{").substringBefore(" parentId=").removeSuffix("}") }
            .sortedByDescending { "SurfaceView" in it }
            .take(6)
        var best = 0
        for (layer in layers) {
            val output = shell.run(arrayOf("dumpsys", "SurfaceFlinger", "--latency", layer))
            val now = System.nanoTime()
            val count = output.lines().count { line ->
                val shown = line.split('\t').getOrNull(1)?.toLongOrNull()
                shown != null && shown <= now && shown > now - 1_000_000_000L
            }
            best = maxOf(best, count)
        }
        return if (best > 0) best else null
    }

    /** Picks the busiest layer that belongs to the game. */
    private fun parse(output: String, pkg: String): Int? {
        var best: Int? = null
        var bestFrames = 0
        for (block in output.split("layerName = ").drop(1)) {
            if (pkg !in block.substringBefore('\n')) continue
            val frames = Regex("totalFrames = (\\d+)").find(block)?.groupValues?.get(1)?.toIntOrNull() ?: continue
            val fps = Regex("averageFPS = ([0-9.]+)").find(block)?.groupValues?.get(1)?.toFloatOrNull() ?: continue
            if (frames > bestFrames) {
                bestFrames = frames
                best = Math.round(fps)
            }
        }
        return best
    }

    override fun onDestroy() {
        generation++
        panel?.let { getSystemService(WindowManager::class.java).removeView(it) }
        panel = null
        val shell = Shell.service
        if (shell != null) thread {
            runCatching { shell.run(arrayOf("dumpsys", "SurfaceFlinger", "--timestats", "-disable")) }
        }
        super.onDestroy()
    }
}
