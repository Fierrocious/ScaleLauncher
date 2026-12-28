package com.scalelauncher.app

import android.app.Notification
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.graphics.Typeface
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.net.Uri
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.Toast
import kotlin.concurrent.thread

/** In-game overlays: FPS panel, crosshair and the floating assistant. */
class FpsService : Service() {
    private var panel: TextView? = null
    private var cross: CrosshairView? = null
    private var bubble: View? = null
    private var menu: View? = null
    private var menuOwner: OverlayOwner? = null
    private var panelState: PanelState? = null
    // A panel that is still animating out.
    private var closing: Pair<View, OverlayOwner>? = null
    private lateinit var store: PrefStore
    private var brandToast: TextView? = null
    private var dimmerView: View? = null
    private var tintView: View? = null
    private var visualLayer: FrameLayout? = null
    private var cpuNow: Int? = null
    private var gpuNow: Int? = null
    private var tempNow: Float? = null
    private var ramNow = 0L
    @Volatile private var pingNow: Long? = null
    @Volatile private var pingRunning = false
    private val main = Handler(Looper.getMainLooper())
    private val prefs: SharedPreferences by lazy { getSharedPreferences("games", MODE_PRIVATE) }
    private val windows by lazy { getSystemService(WindowManager::class.java) }
    private var pkg = ""
    @Volatile private var generation = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        store = PrefStore(prefs)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "stop") {
            prefs.edit().remove("activeOverlayPackage").apply()
            stopSelf()
            return START_NOT_STICKY
        }
        val target = intent?.getStringExtra("pkg")
            ?: prefs.getString("activeOverlayPackage", null)
        if (target.isNullOrBlank() || !Official.allowed(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (pkg != target || generation == 0) {
            pkg = target
            prefs.edit().putString("activeOverlayPackage", target).apply()
            startInForeground()
            rebuild()
            poll(++generation)
        }
        return START_STICKY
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
        // Create non-touchable full-screen visual layers first. Creating/reordering them
        // while a SeekBar is being dragged detaches the menu and cancels the gesture.
        applyDimmer(prefs.getInt("screenDimmer", 0))
        applyTint(prefs.getBoolean("eyeTint:$pkg", false))
        visualLayer?.visibility = View.GONE
        if (prefs.getBoolean("meter:$pkg", false)) showPanel()
        if (prefs.getBoolean("cross:$pkg", false)) showCrosshair()
        if (Floating.enabled(prefs, pkg)) {
            if (prefs.getInt("assistantStyle", 0) == 1) showSidebar() else showBubble()
        }
        showPoweredToast()
    }

    /** Lets a view be dragged, remembers its place, and reports a plain tap or a long press. */
    private fun draggable(view: View, key: String, startX: Int, startY: Int, tap: () -> Unit, hold: () -> Unit) {
        val side = if (key == "bubble") Floating.bubblePixels(this, prefs) else WindowManager.LayoutParams.WRAP_CONTENT
        val place = params(
            side, side,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
        ).apply {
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

    private fun showPoweredToast() {
        if (brandToast != null || !Settings.canDrawOverlays(this)) return
        val tint = Look.accent(prefs, true)
        val view = TextView(this).apply {
            text = "✦  POWERED BY SCALE LAUNCHER  ✦"
            textSize = 12f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(dp(18), dp(12), dp(18), dp(12))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#E6101018"))
                cornerRadius = dp(14).toFloat()
                setStroke(dp(2), tint)
            }
            elevation = dp(12).toFloat()
            alpha = 0f
        }
        val layer = ensureVisualLayer() ?: return
        val layout = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        ).apply { bottomMargin = dp(72) }
        layer.addView(view, layout)
        brandToast = view
        view.animate().alpha(1f).translationY(-dp(8).toFloat()).setDuration(220).start()
        main.postDelayed({
            if (brandToast === view) {
                view.animate().alpha(0f).translationY(dp(8).toFloat()).setDuration(260)
                    .withEndAction {
                        runCatching { visualLayer?.removeView(view) }
                        if (brandToast === view) brandToast = null
                    }.start()
            }
        }, 2500)
    }

    /**
     * All full-screen visual effects share ONE non-touchable window. Android 12+ blocks
     * pass-through touches when several overlapping untrusted overlay windows exceed
     * the obscuring-opacity limit. A single window capped below 0.8 avoids that failure.
     */
    private fun ensureVisualLayer(): FrameLayout? {
        visualLayer?.let { return it }
        if (!Settings.canDrawOverlays(this)) return null
        val layer = FrameLayout(this).apply { setBackgroundColor(Color.TRANSPARENT) }
        val layout = params(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        ).apply {
            alpha = 0.79f
            gravity = Gravity.TOP or Gravity.START
            x = 0; y = 0
            if (Build.VERSION.SDK_INT >= 28) layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        }
        return runCatching {
            windows.addView(layer, layout)
            visualLayer = layer
            layer
        }.getOrNull()
    }


    private fun applyDimmer(progress: Int) {
        val layer = ensureVisualLayer() ?: return
        val view = dimmerView ?: View(this).also {
            it.setBackgroundColor(Color.BLACK)
            it.alpha = 0f
            layer.addView(it, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
            ))
            dimmerView = it
        }
        view.alpha = (progress / 100f).coerceIn(0f, 0.60f)
    }

    private fun applyTint(enabled: Boolean) {
        val layer = ensureVisualLayer() ?: return
        val view = tintView ?: View(this).also {
            it.alpha = 0f
            layer.addView(it, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
            ))
            tintView = it
        }
        if (!enabled) {
            view.alpha = 0f
            return
        }
        val preset = prefs.getInt("filterPreset", 1).coerceIn(1, 5)
        val colors = listOf(
            Color.rgb(255, 190, 120), // warm
            Color.rgb(130, 190, 255), // cool
            Color.rgb(190, 135, 90),  // sepia-style tint
            Color.rgb(150, 255, 170), // green tint
            Color.rgb(210, 170, 255)  // violet tint
        )
        val defaultAlpha = listOf(14, 12, 13, 10, 10)[preset - 1]
        val intensity = prefs.getInt("tintOpacity", defaultAlpha).coerceIn(0, 40)
        view.setBackgroundColor(colors[preset - 1])
        view.alpha = intensity / 100f
    }

    private fun toggleAutoBrightness() {
        if (!Settings.System.canWrite(this)) {
            toast("Allow Scale Launcher to modify system settings")
            runCatching { startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$packageName")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            return
        }
        runCatching {
            val current = Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC)
            if (current == Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC) {
                prefs.edit().putInt("previousBrightnessMode", current).apply()
                Settings.System.putInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
                prefs.edit().putBoolean("brightnessLockedByUs", true).apply()
                toast("Auto-brightness locked")
            } else {
                val previous = prefs.getInt("previousBrightnessMode", Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC)
                Settings.System.putInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, previous)
                prefs.edit().putBoolean("brightnessLockedByUs", false).apply()
                toast("Brightness mode restored")
            }
            panelState?.let { it.refresh++ }
        }.onFailure { toast("Unable to change brightness mode on this device") }
    }

    private fun showPanel() {
        val view = TextView(this)
        OverlayLook.meter(view, prefs, null)
        view.visibility = View.GONE
        draggable(view, "panel", 40, 80, {}) {
            prefs.edit().putBoolean("meter:$pkg", false).apply()
            main.post { rebuild() }
        }
        panel = view
    }

    private fun showCrosshair() {
        val layer = ensureVisualLayer() ?: return
        cross?.let { layer.removeView(it) }
        val view = CrosshairView(this)
        val side = OverlayLook.crosshair(view, prefs, this)
        view.alpha = prefs.getInt("crossOpacity", 80).coerceIn(10, 100) / 100f
        val layout = FrameLayout.LayoutParams(side, side, Gravity.CENTER).apply {
            leftMargin = prefs.getInt("crossX", 0)
            topMargin = prefs.getInt("crossY", 0)
        }
        layer.addView(view, layout)
        cross = view
    }

    /** A slim tab on the left edge: tap or swipe right to open, drag up or down to move. */
    private fun showSidebar() {
        val accent = Floating.assistantColor(prefs)
        val view = View(this).apply {
            visibility = View.GONE
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Look.mix(accent, Color.BLACK, 0.45f), accent, Look.mix(accent, Color.BLACK, 0.45f))
            ).apply {
                setStroke(dp(1), Look.mix(accent, Color.WHITE, 0.5f))
                cornerRadii = floatArrayOf(0f, 0f, 1f, 1f, 1f, 1f, 0f, 0f).map { it * dp(10) }.toFloatArray()
            }
            alpha = prefs.getInt("bubbleOpacity", 90).coerceIn(10, 100) / 100f
            // Keeps the system back gesture from taking over the tab.
            addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
                v.systemGestureExclusionRects = listOf(Rect(0, 0, v.width, v.height))
            }
        }
        val place = params(
            dp(18), dp(prefs.getInt("bubbleSize", 48) + 40),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        ).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            x = 0
            if (Build.VERSION.SDK_INT >= 28) layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            y = prefs.getInt("sideY", dp(160))
        }
        var originY = 0
        var touchX = 0f
        var touchY = 0f
        view.setOnTouchListener { _, event ->
            val right = event.rawX - touchX
            val down = event.rawY - touchY
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    originY = place.y
                    touchX = event.rawX
                    touchY = event.rawY
                }
                MotionEvent.ACTION_MOVE -> if (Math.abs(down) > dp(12) && Math.abs(down) > Math.abs(right)) {
                    place.y = originY + down.toInt()
                    windows.updateViewLayout(view, place)
                }
                MotionEvent.ACTION_UP -> {
                    prefs.edit().putInt("sideY", place.y).apply()
                    val tapped = Math.abs(right) < dp(12) && Math.abs(down) < dp(12)
                    if (tapped || right > dp(24)) toggleMenu()
                }
            }
            true
        }
        windows.addView(view, place)
        bubble = view
    }

    private fun showBubble() {
        val view = Floating.bubble(this, prefs)
        view.visibility = View.GONE
        draggable(view, "bubble", 0, dp(200), { toggleMenu() }, {})
        bubble = view
    }

    private val calm get() = Motion.level(prefs) == 2

    private fun closeMenu(animated: Boolean = false) {
        if (!animated) finishClosing()
        val view = menu ?: return
        val owner = menuOwner ?: return
        menu = null
        menuOwner = null
        val state = panelState
        panelState = null
        if (animated && !calm && state != null) {
            finishClosing()
            state.open = false
            // Stop taking touches right away, so the game is usable during the animation.
            (view.layoutParams as? WindowManager.LayoutParams)?.let {
                it.flags = it.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                runCatching { windows.updateViewLayout(view, it) }
            }
            closing = view to owner
            main.postDelayed({ if (closing?.first === view) finishClosing() }, 260)
        } else {
            runCatching { windows.removeViewImmediate(view) }
            owner.destroy()
        }
    }

    private fun finishClosing() {
        val (view, owner) = closing ?: return
        closing = null
        runCatching { windows.removeViewImmediate(view) }
        owner.destroy()
    }

    private fun toggleMenu() {
        if (menu != null) closeMenu(true) else openMenu()
    }

    private val accent get() = Floating.assistantColor(prefs)

    private fun openMenu() {
        closeMenu(false)
        if (!Settings.canDrawOverlays(this)) return
        val state = PanelState()
        state.connected = Shell.service != null
        state.cpu = cpuNow
        state.gpu = gpuNow
        state.temp = tempNow
        state.ram = ramNow
        val owner = OverlayOwner()
        val target = pkg
        val resolution = GameCommands.scalingSupported && Floating.isGame(this, target)
        val view = owner.view(this) {
            OverlayTheme(store) { GamePanel(store, state, target, resolution, actions) }
        }
        view.setOnTouchListener { _, event ->
            if (event.action == MotionEvent.ACTION_OUTSIDE) closeMenu(true)
            false
        }
        val screen = resources.displayMetrics.widthPixels
        val place = params(
            minOf(dp(320), (screen * 0.9f).toInt()), WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED
        ).apply { gravity = Gravity.START }
        val blur = store.blur
        if (Build.VERSION.SDK_INT >= 31 && blur > 0 && windows.isCrossWindowBlurEnabled) {
            place.flags = place.flags or WindowManager.LayoutParams.FLAG_BLUR_BEHIND
            place.blurBehindRadius = blurRadius(blur)
        }
        runCatching { windows.addView(view, place) }.onSuccess {
            menu = view
            menuOwner = owner
            panelState = state
        }.onFailure {
            owner.destroy()
            toast("Could not open the panel")
        }
    }

    private val actions = object : PanelActions {
        private fun flag(key: String) = prefs.getBoolean("$key:$pkg", false)
        private fun flip(key: String) = prefs.edit().putBoolean("$key:$pkg", !flag(key)).apply()

        override fun toggleMeter() {
            flip("meter")
            if (flag("meter")) showPanel() else {
                panel?.let { runCatching { windows.removeView(it) } }
                panel = null
            }
        }

        override fun toggleDetails() {
            val on = !Floating.detailed(prefs)
            prefs.edit().putBoolean("showCpu", on).putBoolean("showGpu", on).putBoolean("showTemp", on).apply()
        }

        override fun toggleAutoBrightness() = this@FpsService.toggleAutoBrightness()

        override fun toggleCrosshair() {
            flip("cross")
            if (flag("cross")) showCrosshair() else {
                cross?.let { visualLayer?.removeView(it) }
                cross = null
            }
        }

        override fun toggleFilter() {
            val on = !flag("eyeTint")
            flip("eyeTint")
            applyTint(on)
        }

        override fun moveFilter(step: Int) {
            val current = prefs.getInt("filterPreset", 1).coerceIn(1, 5)
            val next = (current - 1 + step + 5) % 5 + 1
            prefs.edit().putInt("filterPreset", next).putBoolean("eyeTint:$pkg", true).apply()
            applyTint(true)
        }

        override fun setDimmer(value: Int) {
            prefs.edit().putInt("screenDimmer", value).apply()
            applyDimmer(value)
        }

        override fun setTint(value: Int) {
            prefs.edit().putInt("tintOpacity", value).apply()
            applyTint(flag("eyeTint"))
        }

        override fun changeResolution(change: Int) {
            val next = (prefs.getInt(pkg, 100) + change).coerceIn(GameCommands.minPercent, 100)
            prefs.edit().putInt(pkg, next).apply()
        }

        override fun applyResolution() = restartGame()

        override fun screenshot() = takeScreenshot()

        override fun forceStop() {
            val state = panelState ?: return
            if (Shell.service == null) {
                toast("Connect and authorize Shizuku to use this function")
                return
            }
            if (!state.armed) state.armed = true else {
                val target = pkg
                shellWork("Game stopped") {
                    it.run(arrayOf("am", "force-stop", target))
                    main.post { stopSelf() }
                }
            }
        }

        override fun turnOff() {
            prefs.edit().putBoolean("float:$pkg", false).apply()
            main.post { rebuild() }
        }

        override fun openWriteSettings() {
            runCatching {
                startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$packageName")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }

        override fun close() = closeMenu(true)
    }

    private fun takeScreenshot() {
        val shell = Shell.service ?: run { toast("Shizuku is not connected"); return }
        closeMenu(false)
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val path = "/sdcard/Download/GameScreenshots/ScaleLauncher_$stamp.png"

        // GONE only hides a View's contents; it does not guarantee that SurfaceFlinger
        // has removed the separate TYPE_APPLICATION_OVERLAY surface before screencap.
        // Detach our overlay windows synchronously, capture the game, then reattach them.
        val detached = mutableListOf<Triple<View, WindowManager.LayoutParams, Int>>()
        listOf(visualLayer, panel, bubble).asReversed().forEach { view ->
            if (view != null && view.isAttachedToWindow) {
                val layout = view.layoutParams as? WindowManager.LayoutParams
                if (layout != null) {
                    val visibility = view.visibility
                    runCatching { windows.removeViewImmediate(view) }.onSuccess {
                        detached += Triple(view, layout, visibility)
                    }
                }
            }
        }

        main.postDelayed({
            thread {
                val result = runCatching {
                    shell.run(arrayOf("sh", "-c", "mkdir -p /sdcard/Download/GameScreenshots && screencap -p '$path' && test -s '$path' && echo SCREENSHOT_OK"))
                }
                main.post {
                    // Restore in original back-to-front order even if capture failed.
                    detached.asReversed().forEach { (view, layout, visibility) ->
                        runCatching {
                            if (!view.isAttachedToWindow) windows.addView(view, layout)
                            view.visibility = visibility
                        }
                    }
                    if (result.getOrNull()?.contains("SCREENSHOT_OK") == true) {
                        toast("✓ Clean screenshot saved · Downloads/GameScreenshots")
                    } else toast("Screenshot failed. Check Shizuku permission and storage access.")
                }
            }
        }, 350L)
    }

    private fun showReadings() {
        val state = panelState ?: return
        state.connected = Shell.service != null
        state.cpu = cpuNow
        state.gpu = gpuNow
        state.temp = tempNow
        state.ram = ramNow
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
        val target = pkg
        closeMenu()
        shellWork("Settings applied") { shell ->
            val commands = listOf(listOf("am", "force-stop", target)) + GameCommands.apply(target, percent)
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
            var unknownAfterSeen = 0
            var tick = 0
            var lastPingAt = 0L
            while (generation == mine) {
                // One failed reading must not stop the overlay.
                runCatching {
                    val shell = Shell.service
                    if (tick % 4 == 0) {
                        val detected = if (shell != null) Foreground.isInFront(shell, target) else null
                        if (detected == true) {
                            inFront = true
                            seen = true
                            away = 0
                            unknownAfterSeen = 0
                        } else if (detected == false && seen) {
                            inFront = false
                            away++
                            unknownAfterSeen = 0
                        } else if (detected == null && seen) {
                            unknownAfterSeen++
                            if (unknownAfterSeen >= 2) {
                                inFront = false
                                away++
                            }
                        } else {
                            inFront = detected
                        }
                    }
                    var value: Int? = null
                    if (shell != null && inFront != false && (panel != null || menu != null)) {
                        if (tick % 12 == 0 || layers.isEmpty() && tick % 4 == 0) layers = findLayers(shell, target)
                        value = frameTimes(shell, layers)
                        if (value == null) {
                            if (tick % 4 == 0) average = parse(shell.run(arrayOf("sh", "-c", script)), target)
                            value = average
                        }
                    }
                    if (inFront == true && prefs.getBoolean("pingMonitor", false) && !pingRunning && System.currentTimeMillis() - lastPingAt >= 3000L) {
                        lastPingAt = System.currentTimeMillis()
                        pingRunning = true
                        thread {
                            val measured = NetworkProbe.ping()
                            pingNow = measured
                            pingRunning = false
                        }
                    } else if (!prefs.getBoolean("pingMonitor", false)) {
                        pingNow = null
                    }
                    val wanted = menu != null || (panel != null && Floating.detailed(prefs))
                    if (tick % 4 == 0 && inFront != false && wanted) {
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
                    val step = tick
                    val text = if (prefs.getBoolean("pingMonitor", false)) (extra + "  PING " + (pingNow?.let { "${it}ms" } ?: "n/a")).trim() else extra
                    main.post {
                        if (generation != mine) return@post
                        // Hide as soon as the game is left, and close if it stays away.
                        val visibility = if (front == true) View.VISIBLE else View.GONE
                        cross?.visibility = visibility
                        bubble?.visibility = visibility
                        visualLayer?.visibility = visibility
                        if (front != true) closeMenu()
                        showReadings()
                        if (step % 2 == 0) panelState?.add(value)
                        panel?.let {
                            it.visibility = visibility
                            OverlayLook.meter(it, prefs, value, text)
                        }
                        // Keep the foreground service alive during a temporary game exit.
                        // A three-minute idle timeout avoids leaving overlays visible on the launcher
                        // while still allowing players to return to the same game without restarting it.
                        if (away >= 180) {
                            prefs.edit().remove("activeOverlayPackage").apply()
                            stopSelf()
                        }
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
        listOf(panel, bubble, visualLayer).forEach { view ->
            view?.let { runCatching { windows.removeView(it) } }
        }
        panel = null
        cross = null
        bubble = null
        brandToast = null
        dimmerView = null
        tintView = null
        visualLayer = null
    }

    override fun onDestroy() {
        generation++
        prefs.edit().remove("activeOverlayPackage").apply()
        if (prefs.getBoolean("brightnessLockedByUs", false) && Settings.System.canWrite(this)) {
            runCatching {
                Settings.System.putInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE,
                    prefs.getInt("previousBrightnessMode", Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC))
            }
            prefs.edit().putBoolean("brightnessLockedByUs", false).apply()
        }
        removeViews()
        store.dispose()
        val shell = Shell.service
        if (shell != null) thread {
            runCatching { shell.run(arrayOf("dumpsys", "SurfaceFlinger", "--timestats", "-disable")) }
        }
        super.onDestroy()
    }
}
