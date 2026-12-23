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
import android.graphics.Typeface
import android.widget.ImageView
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

/** In-game overlays: FPS panel, crosshair and the floating assistant. */
class FpsService : Service() {
    private var panel: TextView? = null
    private var cross: CrosshairView? = null
    private var bubble: View? = null
    private var menu: View? = null
    private var warning: TextView? = null
    private var gauges: List<Gauge> = emptyList()
    private var cpuNow: Int? = null
    private var gpuNow: Int? = null
    private var tempNow: Float? = null
    private var ramNow = 0L
    private val main = Handler(Looper.getMainLooper())
    private val prefs: SharedPreferences by lazy { getSharedPreferences("games", MODE_PRIVATE) }
    private val windows by lazy { getSystemService(WindowManager::class.java) }
    private var pkg = ""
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
        val side = if (key == "bubble") Floating.bubblePixels(this, prefs) else WindowManager.LayoutParams.WRAP_CONTENT
        val place = params(side, side).apply {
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

    private val calm get() = prefs.getBoolean("calm", false)

    private fun closeMenu(animated: Boolean = false) {
        val view = menu ?: return
        menu = null
        gauges = emptyList()
        warning = null
        if (animated && !calm) {
            view.animate().translationX(-dp(320).toFloat()).alpha(0f).setDuration(180)
                .withEndAction { windows.removeView(view) }.start()
        } else windows.removeView(view)
    }

    private fun toggleMenu() {
        if (menu != null) closeMenu(true) else openMenu()
    }

    private fun card(fill: String, line: String, radius: Int = 14) = GradientDrawable().apply {
        setColor(Color.parseColor(fill))
        cornerRadii = floatArrayOf(1f, 1f, .2f, .2f, 1f, 1f, .2f, .2f).map { it * dp(radius) }.toFloatArray()
        setStroke(dp(1), Color.parseColor(line))
    }

    private fun words(value: String, size: Float, color: String = "#FFFFFF") = TextView(this).apply {
        text = value
        textSize = size
        setTextColor(Color.parseColor(color))
        gravity = Gravity.CENTER
    }

    /** A square button with an icon. [state] returns the small text and whether it is lit. */
    private fun tile(icon: Int, name: String, state: () -> Pair<String, Boolean>, action: () -> Unit): View {
        val image = ImageView(this).apply { setImageResource(icon) }
        val title = words(name, 11f)
        val value = words("", 10f, "#D9A6AA")
        val view = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(4), dp(10), dp(4), dp(8))
            addView(image, dp(24), dp(24))
            addView(title)
            addView(value)
        }
        fun paint() {
            val (label, lit) = state()
            value.text = label
            view.background = if (lit) card("#FF7A0F18", "#FF2A36") else card("#FF191215", "#FF46242A")
        }
        paint()
        view.setOnClickListener {
            if (!calm) {
                view.scaleX = 0.92f
                view.scaleY = 0.92f
                view.animate().scaleX(1f).scaleY(1f).setDuration(140).start()
            }
            action()
            paint()
        }
        return view
    }

    private fun openMenu() {
        closeMenu()
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        column.addView(words("FLOATING ASSISTANT", 13f, "#FF2A36").apply {
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            letterSpacing = 0.15f
        })
        val rings = listOf(Gauge(this, "CPU"), Gauge(this, "GPU"), Gauge(this, "BATTERY"), Gauge(this, "FREE RAM"))
        val ringRow = LinearLayout(this)
        rings.forEach { ringRow.addView(it, LinearLayout.LayoutParams(0, dp(70), 1f)) }
        column.addView(ringRow)
        val hot = words("Phone is hot. Lower the resolution or take a break.", 11f, "#FFB347")
        hot.visibility = View.GONE
        column.addView(hot)

        val tiles = mutableListOf<View>()
        fun flag(key: String) = prefs.getBoolean("$key:$pkg", false)
        fun onOff(on: Boolean) = (if (on) "On" else "Off") to on
        fun flip(key: String) = prefs.edit().putBoolean("$key:$pkg", !flag(key)).apply()

        tiles += tile(R.drawable.tile_meter, "FPS meter", { onOff(flag("meter")) }) {
            flip("meter")
            if (flag("meter")) showPanel() else {
                panel?.let { windows.removeView(it) }
                panel = null
            }
        }
        tiles += tile(R.drawable.tile_gauge, "Meter info", {
            (if (Floating.detailed(prefs)) "Detailed" else "FPS only") to Floating.detailed(prefs)
        }) {
            val on = !Floating.detailed(prefs)
            prefs.edit().putBoolean("showCpu", on).putBoolean("showGpu", on).putBoolean("showTemp", on).apply()
        }
        tiles += tile(R.drawable.tile_cross, "Crosshair", { onOff(flag("cross")) }) {
            flip("cross")
            if (flag("cross")) showCrosshair() else {
                cross?.let { windows.removeView(it) }
                cross = null
            }
        }
        if (GameCommands.scalingSupported && Floating.isGame(this, pkg)) {
            tiles += tile(R.drawable.tile_screen, "Resolution", { "${prefs.getInt(pkg, 100)}%" to (prefs.getInt(pkg, 100) < 100) }) {
                val steps = listOf(100, 85, 70, 60, 50, 40).filter { it >= GameCommands.minPercent }
                val percent = prefs.getInt(pkg, 100)
                prefs.edit().putInt(pkg, steps.firstOrNull { it < percent } ?: 100).apply()
            }
            if (GameCommands.fpsSupported) {
                tiles += tile(R.drawable.tile_limit, "FPS limit", {
                    val fps = prefs.getInt("fps:$pkg", 0)
                    (if (fps == 0) "Off" else "$fps") to (fps > 0)
                }) {
                    val limits = listOf(0, 30, 60, 90, 120)
                    val next = limits[(limits.indexOf(prefs.getInt("fps:$pkg", 0)) + 1) % limits.size]
                    prefs.edit().putInt("fps:$pkg", next).apply()
                }
            }
            tiles += tile(R.drawable.tile_restart, "Apply", { "Restarts game" to false }) { restartGame() }
        }
        var armed = false
        tiles += tile(R.drawable.tile_stop, "Force stop", { (if (armed) "Tap again" else "Close game") to armed }) {
            if (!armed) armed = true else shellWork("Game stopped") {
                it.run(arrayOf("am", "force-stop", pkg))
                main.post { stopSelf() }
            }
        }
        tiles += tile(R.drawable.tile_off, "Turn off", { "Assistant" to false }) {
            prefs.edit().putBoolean("float:$pkg", false).apply()
            main.post { rebuild() }
        }
        tiles += tile(R.drawable.tile_bolt, "Close", { "Panel" to false }) { closeMenu(true) }

        tiles.chunked(3).forEachIndexed { index, chunk ->
            val row = LinearLayout(this)
            chunk.forEach { view ->
                row.addView(view, LinearLayout.LayoutParams(0, dp(78), 1f).apply { setMargins(dp(3), dp(3), dp(3), dp(3)) })
            }
            repeat(3 - chunk.size) { row.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f)) }
            column.addView(row)
            if (!calm) {
                row.alpha = 0f
                row.translationX = -dp(40).toFloat()
                row.animate().alpha(1f).translationX(0f).setStartDelay(90L + index * 50L).setDuration(200).start()
            }
        }

        // Always fully solid, whatever the opacity of the round button.
        val scroll = ScrollView(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(Color.parseColor("#FF050304"), Color.parseColor("#FF1A0709"))
            ).apply {
                cornerRadii = floatArrayOf(0f, 0f, 1f, 1f, 1f, 1f, 0f, 0f).map { it * dp(22) }.toFloatArray()
                setStroke(dp(2), Color.parseColor("#FF2A36"))
            }
            addView(column)
            setOnTouchListener { _, event ->
                if (event.action == MotionEvent.ACTION_OUTSIDE) closeMenu(true)
                false
            }
        }
        val place = params(
            dp(300), WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
        ).apply { gravity = Gravity.START }
        windows.addView(scroll, place)
        menu = scroll
        gauges = rings
        warning = hot
        showReadings()
        if (!calm) {
            scroll.translationX = -dp(300).toFloat()
            scroll.animate().translationX(0f).setDuration(220).start()
        }
    }

    private fun showReadings() {
        if (gauges.size < 4) return
        gauges[0].set(cpuNow?.let { "$it%" } ?: "n/a", (cpuNow ?: 0) / 100f)
        gauges[1].set(gpuNow?.let { "$it%" } ?: "n/a", (gpuNow ?: 0) / 100f)
        gauges[2].set(tempNow?.let { "$it°C" } ?: "n/a", (tempNow ?: 0f) / 50f)
        gauges[3].set("${ramNow}MB", ramNow / 4096f)
        warning?.visibility = if ((tempNow ?: 0f) >= 43f) View.VISIBLE else View.GONE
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
                        cpuNow = cpu
                        gpuNow = gpu
                        tempNow = temp
                        ramNow = stats.freeRamMb()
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
                        showReadings()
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
