package com.scalelauncher.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import kotlin.concurrent.thread

/** In-game overlays: FPS panel, crosshair and the JBF floating window. */
class FpsService : Service() {
    private var panel: TextView? = null
    private var cross: CrosshairView? = null
    private var bubble: TextView? = null
    private var menu: View? = null
    private var readout: TextView? = null
    private val main = Handler(Looper.getMainLooper())
    private val prefs: SharedPreferences by lazy { getSharedPreferences("games", MODE_PRIVATE) }
    private val windows by lazy { getSystemService(WindowManager::class.java) }
    private var pkg = ""
    private var statsText = "Reading..."
    @Volatile private var generation = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val target = intent?.getStringExtra("pkg")
        if (target == null || intent?.action == "stop") {
            stopSelf()
            return START_NOT_STICKY
        }
        pkg = target
        startInForeground()
        rebuild()
        poll(++generation)
        return START_NOT_STICKY
    }

    private fun startInForeground() {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel("fps", "Game overlay", NotificationManager.IMPORTANCE_LOW)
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

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private fun params(width: Int, height: Int, flags: Int = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE) =
        WindowManager.LayoutParams(
            width, height, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, flags, PixelFormat.TRANSLUCENT
        )

    private fun rebuild() {
        removeViews()
        if (prefs.getBoolean("meter:$pkg", false)) showPanel()
        if (prefs.getBoolean("cross:$pkg", false)) showCrosshair()
        if (Floating.enabled(prefs, pkg)) showBubble()
    }

    /** Lets a view be dragged, remembers its place, and reports a plain tap or a long press. */
    private fun draggable(view: View, key: String, startX: Int, startY: Int, tap: () -> Unit, hold: () -> Unit) {
        val place = params(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT).apply {
            gravity = Gravity.TOP or Gravity.START
            x = prefs.getInt("${key}X", startX)
            y = prefs.getInt("${key}Y", startY)
        }
        var originX = 0
        var originY = 0
        var touchX = 0f
        var touchY = 0f
        var downAt = 0L
        view.setOnTouchListener { _, event ->
            val still = Math.abs(event.rawX - touchX) < dp(8) && Math.abs(event.rawY - touchY) < dp(8)
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    originX = place.x
                    originY = place.y
                    touchX = event.rawX
                    touchY = event.rawY
                    downAt = event.eventTime
                }
                MotionEvent.ACTION_MOVE -> if (!still) {
                    place.x = originX + (event.rawX - touchX).toInt()
                    place.y = originY + (event.rawY - touchY).toInt()
                    windows.updateViewLayout(view, place)
                }
                MotionEvent.ACTION_UP -> {
                    prefs.edit().putInt("${key}X", place.x).putInt("${key}Y", place.y).apply()
                    if (still) {
                        if (event.eventTime - downAt > 700) hold() else tap()
                    }
                }
            }
            true
        }
        windows.addView(view, place)
    }

    private fun showPanel() {
        val view = TextView(this)
        OverlayLook.meter(view, prefs, null)
        draggable(view, "panel", 40, 80, {}) {
            prefs.edit().putBoolean("meter:$pkg", false).apply()
            main.post { rebuild() }
        }
        panel = view
    }

    private fun showCrosshair() {
        val view = CrosshairView(this)
        val side = OverlayLook.crosshair(view, prefs, this)
        val place = params(
            side, side,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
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
        windows.addView(view, place)
        cross = view
    }

    private fun showBubble() {
        val view = Floating.bubble(this, prefs)
        draggable(view, "bubble", 0, dp(200), { toggleMenu() }, {})
        bubble = view
    }

    private fun closeMenu() {
        menu?.let { windows.removeView(it) }
        menu = null
        readout = null
    }

    private fun toggleMenu() {
        if (menu != null) closeMenu() else openMenu()
    }

    private fun openMenu() {
        closeMenu()
        val everyGame = prefs.getBoolean("applyAll", false)
        fun targets() = if (prefs.getBoolean("applyAll", false))
            prefs.getStringSet("added", emptySet())!! + pkg else setOf(pkg)
        fun redraw() = main.post {
            rebuild()
            openMenu()
        }

        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        fun row(value: String, action: (TextView) -> Unit) {
            val item = TextView(this).apply {
                text = value
                textSize = 14f
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                setPadding(dp(8), dp(10), dp(8), dp(10))
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#26263F"))
                    cornerRadius = dp(10).toFloat()
                }
                setOnClickListener { action(this) }
            }
            column.addView(item, LinearLayout.LayoutParams(dp(236), WindowManager.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(6) })
        }
        fun flip(name: String, key: String) {
            val on = prefs.getBoolean("$key:$pkg", false)
            row("$name: ${if (on) "ON" else "OFF"}") {
                val edit = prefs.edit()
                targets().forEach { edit.putBoolean("$key:$it", !on) }
                edit.apply()
                redraw()
            }
        }

        val info = TextView(this).apply {
            text = statsText
            textSize = 13f
            setTextColor(Color.parseColor("#00E5FF"))
        }
        column.addView(info)
        readout = info

        row("Changes apply to: ${if (everyGame) "ALL GAMES" else "THIS GAME"}") {
            prefs.edit().putBoolean("applyAll", !everyGame).apply()
            redraw()
        }
        flip("FPS meter", "meter")
        row("Meter details: ${if (Floating.detailed(prefs)) "DETAILED" else "FPS ONLY"}") {
            val on = !Floating.detailed(prefs)
            prefs.edit().putBoolean("showCpu", on).putBoolean("showGpu", on).putBoolean("showTemp", on).apply()
            redraw()
        }
        flip("Crosshair", "cross")

        if (GameCommands.scalingSupported && Floating.isGame(this, pkg)) {
            val percent = prefs.getInt(pkg, 100)
            row("Resolution: $percent%  (tap to change)") {
                val steps = listOf(100, 85, 70, 60, 50, 40).filter { it >= GameCommands.minPercent }
                val next = steps.firstOrNull { it < percent } ?: 100
                val edit = prefs.edit()
                targets().forEach { edit.putInt(it, next) }
                edit.apply()
                redraw()
            }
            if (GameCommands.fpsSupported) {
                val fps = prefs.getInt("fps:$pkg", 0)
                row("FPS limit: ${if (fps == 0) "OFF" else "$fps"}") {
                    val limits = listOf(0, 30, 60, 90, 120)
                    val next = limits[(limits.indexOf(fps) + 1) % limits.size]
                    val edit = prefs.edit()
                    targets().forEach { edit.putInt("fps:$it", next) }
                    edit.apply()
                    redraw()
                }
            }
            row("Apply and restart game") { restartGame() }
        }
        row("Free up memory") {
            shellWork("Cached apps closed") { it.run(GameCommands.freeMemory.toTypedArray()) }
        }
        var armed = false
        row("Force stop game") { button ->
            if (!armed) {
                armed = true
                button.text = "Tap again to force stop"
            } else {
                shellWork("Game stopped") {
                    it.run(arrayOf("am", "force-stop", pkg))
                    main.post { stopSelf() }
                }
            }
        }
        row("Turn floating window off") {
            prefs.edit().putInt("floatMode", 0).apply()
            main.post { rebuild() }
        }
        row("Close menu") { closeMenu() }

        val scroll = ScrollView(this).apply {
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#F20D0D18"))
                cornerRadius = dp(16).toFloat()
                setStroke(dp(1), Color.parseColor("#FF2BD6"))
            }
            alpha = prefs.getInt("bubbleOpacity", 90).coerceIn(30, 100) / 100f
            addView(column)
        }
        val height = (resources.displayMetrics.heightPixels * 0.8).toInt()
        windows.addView(scroll, params(dp(260), height).apply { gravity = Gravity.CENTER })
        menu = scroll
    }

    /** Runs a Shizuku command off the main thread and says how it went. */
    private fun shellWork(done: String, work: (IShell) -> Unit) {
        val shell = Shell.service
        if (shell == null) {
            toast("Shizuku is not connected")
            return
        }
        thread {
            val ok = runCatching { work(shell) }.isSuccess
            main.post { toast(if (ok) done else "That did not work") }
        }
    }

    private fun restartGame() {
        val percent = prefs.getInt(pkg, 100)
        val fps = prefs.getInt("fps:$pkg", 0)
        val target = pkg
        closeMenu()
        shellWork("Settings applied") { shell ->
            val commands = listOf(listOf("am", "force-stop", target)) + GameCommands.apply(target, percent, fps)
            for (command in commands) {
                val result = shell.run(command.toTypedArray())
                if (command[0] != "am") check(result.startsWith("0\n") && "Exception" !in result)
            }
            main.post {
                packageManager.getLaunchIntentForPackage(target)?.let {
                    startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            }
        }
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()

    private fun poll(mine: Int) {
        val target = pkg
        thread {
            val script = "dumpsys SurfaceFlinger --timestats -dump -maxlayers 12 | " +
                "grep -E 'layerName|totalFrames|averageFPS'; " +
                "dumpsys SurfaceFlinger --timestats -clear -enable"
            val stats = Stats(this)
            var layers = emptyList<String>()
            var inFront: Boolean? = null
            var average: Int? = null
            var extra = ""
            var hot = false
            var seen = false
            var away = 0
            var tick = 0
            while (generation == mine) {
                // One failed reading must not stop the overlay.
                runCatching {
                    val shell = Shell.service
                    if (shell != null && tick % 4 == 0) {
                        inFront = Foreground.isInFront(shell, target)
                        if (inFront == true) {
                            seen = true
                            away = 0
                        } else if (inFront == false && seen) away++
                    }
                    var value: Int? = null
                    if (shell != null && inFront != false && panel != null) {
                        if (tick % 12 == 0 || layers.isEmpty() && tick % 4 == 0) layers = findLayers(shell, target)
                        value = frameTimes(shell, layers)
                        if (value == null) {
                            if (tick % 4 == 0) average = parse(shell.run(arrayOf("sh", "-c", script)), target)
                            value = average
                        }
                    }
                    if (tick % 4 == 0 && inFront != false) {
                        val temp = stats.temperature()
                        val cpu = if (shell == null) null else stats.cpu(shell)
                        val gpu = if (shell == null) null else stats.gpu(shell)
                        val parts = mutableListOf<String>()
                        if (prefs.getBoolean("showCpu", false)) parts += "CPU ${cpu?.let { "$it%" } ?: "n/a"}"
                        if (prefs.getBoolean("showGpu", false)) parts += "GPU ${gpu?.let { "$it%" } ?: "n/a"}"
                        if (prefs.getBoolean("showTemp", false)) parts += "BAT ${temp?.let { "$it°C" } ?: "n/a"}"
                        extra = parts.joinToString("  ")
                        hot = temp != null && temp >= 43f
                        statsText = "CPU ${cpu?.let { "$it%" } ?: "n/a"}   GPU ${gpu?.let { "$it%" } ?: "n/a"}\n" +
                            "Battery ${temp?.let { "$it°C" } ?: "n/a"}   Free RAM ${stats.freeRamMb()} MB" +
                            if (hot) "\nPhone is hot: lower resolution or take a break." else ""
                    }
                    val front = inFront
                    val text = extra
                    main.post {
                        if (generation != mine) return@post
                        // Hide as soon as the game is left, and close if it stays away.
                        val visibility = if (front == false) View.GONE else View.VISIBLE
                        cross?.visibility = visibility
                        bubble?.visibility = visibility
                        if (front == false) closeMenu()
                        readout?.text = statsText
                        panel?.let {
                            it.visibility = visibility
                            OverlayLook.meter(it, prefs, value, text)
                        }
                        if (away >= 20) stopSelf()
                    }
                }
                tick++
                Thread.sleep(250)
            }
        }
    }

    private fun findLayers(shell: IShell, target: String): List<String> =
        shell.run(arrayOf("dumpsys", "SurfaceFlinger", "--list")).lines()
            .filter { target in it }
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
    private fun parse(output: String, target: String): Int? {
        var best: Int? = null
        var bestFrames = 0
        for (block in output.split("layerName = ").drop(1)) {
            if (target !in block.substringBefore('\n')) continue
            val frames = Regex("totalFrames = (\\d+)").find(block)?.groupValues?.get(1)?.toIntOrNull() ?: continue
            val fps = Regex("averageFPS = ([0-9.]+)").find(block)?.groupValues?.get(1)?.toFloatOrNull() ?: continue
            if (frames > bestFrames) {
                bestFrames = frames
                best = Math.round(fps)
            }
        }
        return best
    }

    private fun removeViews() {
        closeMenu()
        listOf(panel, cross, bubble).forEach { view -> view?.let { windows.removeView(it) } }
        panel = null
        cross = null
        bubble = null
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
