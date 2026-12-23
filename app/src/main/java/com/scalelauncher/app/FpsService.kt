package com.scalelauncher.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import kotlin.concurrent.thread

/** Draws the FPS panel in its own window, so game resolution scaling does not change its size. */
class FpsService : Service() {
    private var panel: TextView? = null
    private var cross: CrosshairView? = null
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var generation = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val pkg = intent?.getStringExtra("pkg")
        if (pkg == null || intent?.action == "stop") {
            stopSelf()
            return START_NOT_STICKY
        }
        startInForeground()
        removeViews()
        val wantMeter = intent.getBooleanExtra("meter", false)
        val wantCross = intent.getBooleanExtra("cross", false)
        if (wantMeter) showPanel()
        if (wantCross) showCrosshair()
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
            .setContentTitle("Game overlay is on")
            .setContentText("Tap to stop")
            .setContentIntent(stop)
            .build()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(1, notification)
        }
    }

    private fun showCrosshair() {
        val prefs = getSharedPreferences("games", MODE_PRIVATE)
        val view = CrosshairView(this)
        val side = OverlayLook.crosshair(view, prefs, this)
        val params = WindowManager.LayoutParams(
            side, side,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.CENTER
            x = prefs.getInt("crossX", 0)
            y = prefs.getInt("crossY", 0)
            // Android blocks touches through overlays more opaque than this.
            alpha = minOf(prefs.getInt("crossOpacity", 80), 80) / 100f
            if (Build.VERSION.SDK_INT >= 30) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            }
        }
        getSystemService(WindowManager::class.java).addView(view, params)
        cross = view
    }

    private fun removeViews() {
        val windows = getSystemService(WindowManager::class.java)
        panel?.let { windows.removeView(it) }
        cross?.let { windows.removeView(it) }
        panel = null
        cross = null
    }

    private fun showPanel() {
        val windows = getSystemService(WindowManager::class.java)
        val view = TextView(this)
        OverlayLook.meter(view, getSharedPreferences("games", MODE_PRIVATE), null)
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
            var layers = emptyList<String>()
            var inFront: Boolean? = null
            var average: Int? = null
            var tick = 0
            runCatching {
                while (generation == mine) {
                    // Four updates a second; the slower lookups run less often.
                    Thread.sleep(250)
                    val shell = Shell.service
                    var value: Int? = null
                    if (shell != null) {
                        if (tick % 6 == 0) inFront = Foreground.isInFront(shell, pkg)
                        if (inFront != false && panel != null) {
                            if (tick % 12 == 0 || layers.isEmpty() && tick % 4 == 0) layers = findLayers(shell, pkg)
                            value = frameTimes(shell, layers)
                            if (value == null) {
                                if (tick % 4 == 0) average = parse(shell.run(arrayOf("sh", "-c", script)), pkg)
                                value = average
                            }
                        }
                    }
                    tick++
                    main.post {
                        if (generation != mine) return@post
                        val visibility = if (inFront == false) View.INVISIBLE else View.VISIBLE
                        cross?.visibility = visibility
                        panel?.let {
                            it.visibility = visibility
                            OverlayLook.meter(it, getSharedPreferences("games", MODE_PRIVATE), value)
                        }
                    }
                }
            }
        }
    }

    private fun findLayers(shell: IShell, pkg: String): List<String> =
        shell.run(arrayOf("dumpsys", "SurfaceFlinger", "--list")).lines()
            .filter { pkg in it }
            .map { it.trim().removePrefix("RequestedLayerState{").substringBefore(" parentId=").removeSuffix("}") }
            .sortedByDescending { "SurfaceView" in it }
            .take(3)

    /** Counts frames shown in the last second on the game's drawing layers. */
    private fun frameTimes(shell: IShell, layers: List<String>): Int? {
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
        removeViews()
        val shell = Shell.service
        if (shell != null) thread {
            runCatching { shell.run(arrayOf("dumpsys", "SurfaceFlinger", "--timestats", "-disable")) }
        }
        super.onDestroy()
    }
}
