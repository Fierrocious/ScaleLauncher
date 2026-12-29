package com.scalelauncher.app

import android.animation.ValueAnimator
import android.app.Notification
import android.media.AudioManager
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.res.ColorStateList
import android.content.SharedPreferences
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.graphics.Typeface
import android.widget.ImageView
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.net.Uri
import android.widget.SeekBar
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.FrameLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.scalelauncher.app.boost.Boost
import android.view.animation.DecelerateInterpolator
import kotlin.concurrent.thread

/** In-game overlays: FPS panel, crosshair and the floating assistant. */
class FpsService : Service() {
    private var panel: TextView? = null
    private var cross: CrosshairView? = null
    private var bubble: View? = null
    private var menu: View? = null
    private var warning: TextView? = null
    private var brandToast: TextView? = null
    private var dimmerView: View? = null
    private var tintView: View? = null
    private var visualLayer: FrameLayout? = null
    private var monitor: FpsMonitor? = null
    private var sweep: ValueAnimator? = null
    private var gauges: List<Gauge> = emptyList()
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
        Shell.init(this)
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

    private fun releaseBrightness() = Boost.worker.execute {
        Boost.engine(this).release("system:screen_brightness", "system:screen_brightness_mode")
    }

    private fun toggleAutoBrightness() {
        if (!Settings.System.canWrite(this)) {
            toast("Allow Scale Launcher to modify system settings")
            runCatching { startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$packageName")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            return
        }
        releaseBrightness()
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
            closeMenu()
            openMenu()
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
    private val onRight get() = prefs.getBoolean("dockRight", false)
    private val edge get() = if (onRight) Gravity.RIGHT else Gravity.LEFT
    private val away get() = if (onRight) 1 else -1

    private fun showSidebar() {
        val accent = Floating.assistantColor(prefs)
        val view = View(this).apply {
            visibility = View.GONE
            background = GradientDrawable().apply {
                setColor(accent)
                val corners = if (onRight) floatArrayOf(1f, 1f, 0f, 0f, 0f, 0f, 1f, 1f) else floatArrayOf(0f, 0f, 1f, 1f, 1f, 1f, 0f, 0f)
                cornerRadii = corners.map { it * dp(10) }.toFloatArray()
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
            gravity = Gravity.TOP or edge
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
                    if (tapped || -away * right > dp(24)) toggleMenu()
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
        val view = menu ?: return
        menu = null
        monitor = null
        sweep?.cancel()
        sweep = null
        gauges = emptyList()
        warning = null
        view.animate().cancel()
        view.isClickable = false
        if (animated && !calm) {
            // Move the outgoing panel into the already non-touchable visual layer before
            // animating it away. This keeps the close animation visible without leaving
            // a touchable full-height WindowManager window over the game.
            val layer = ensureVisualLayer()
            runCatching { windows.removeView(view) }
            if (layer != null) {
                layer.addView(view, FrameLayout.LayoutParams(
                    dp(300), FrameLayout.LayoutParams.MATCH_PARENT, edge
                ))
                view.animate()
                    .translationX(away * dp(320).toFloat())
                    .alpha(0f)
                    .scaleX(0.985f)
                    .setDuration(240)
                    .setInterpolator(DecelerateInterpolator())
                    .withEndAction { runCatching { layer.removeView(view) } }
                    .start()
            }
        } else runCatching { windows.removeView(view) }
    }

    private fun toggleMenu() {
        if (menu != null) closeMenu(true) else openMenu()
    }

    private val accent get() = Floating.assistantColor(prefs)

    private fun card(lit: Boolean) = Look.box(
        prefs, resources.displayMetrics.density,
        if (lit) Look.mix(accent, Color.BLACK, 0.6f) else Color.parseColor("#FF17171C"),
        if (lit) accent else Look.mix(accent, Color.BLACK, 0.55f)
    )

    private fun words(value: String, size: Float, color: String = "#FFFFFF") = TextView(this).apply {
        text = value
        textSize = maxOf(size, 11f)
        setTextColor(Color.parseColor(color))
        includeFontPadding = true
        gravity = Gravity.CENTER
    }

    /** A square button with an icon. [state] returns the small text and whether it is lit. */
    private fun tile(icon: Int, name: String, state: () -> Pair<String, Boolean>, requiresShizuku: Boolean = false, action: () -> Unit): View {
        val image = ImageView(this).apply { setImageResource(icon) }
        val title = words(name, 12f)
        val value = words("", 11f, "#E0E4EC")
        val view = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(4), dp(6), dp(4), dp(5))
            addView(image, dp(24), dp(24))
            addView(title)
            addView(value)
        }
        fun paint() {
            val (label, lit) = state()
            value.text = if (requiresShizuku && Shell.service == null) "Shizuku needed" else label
            view.alpha = if (requiresShizuku && Shell.service == null) 0.38f else 1f
            view.background = card(lit && (!requiresShizuku || Shell.service != null))
        }
        paint()
        view.setOnClickListener {
            if (requiresShizuku && Shell.service == null) { toast("Connect and authorize Shizuku to use this function"); return@setOnClickListener }
            if (!calm) {
                view.scaleX = 0.92f
                view.scaleY = 0.92f
                view.animate().scaleX(1f).scaleY(1f).setDuration(140).start()
            }
            action()
            paint()
            // A short flash of light on the tile that was pressed.
            if (!calm && prefs.getBoolean("burst", true)) {
                val flash = Burst(this, Look.mix(accent, Color.WHITE, 0.5f), 0)
                flash.layout(0, 0, view.width, view.height)
                view.overlay.add(flash)
                flash.play(350) { view.overlay.remove(flash) }
            }
        }
        return view
    }

    private fun openMenu() {
        if (menu != null) closeMenu(false)
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        column.addView(words("FLOATING ASSISTANT", 13f).apply {
            setTextColor(accent)
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            letterSpacing = 0.15f
        })
        val graph = FpsMonitor(this, accent)
        column.addView(graph, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(64)).apply { topMargin = dp(8) })
        val rings = listOf("CPU", "GPU", "BATTERY", "FREE RAM").map { Gauge(this, it, accent) }
        val ringRow = LinearLayout(this)
        rings.forEach { ringRow.addView(it, LinearLayout.LayoutParams(0, dp(70), 1f)) }
        column.addView(ringRow)
        val hot = words("Phone is hot. Lower the resolution or take a break.", 12f, "#FFD08A")
        hot.visibility = View.GONE
        column.addView(hot)
        val bottomControls = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun controlCard(title: String, helper: String, bar: SeekBar): View {
            bar.progressTintList = ColorStateList.valueOf(accent)
            bar.thumbTintList = ColorStateList.valueOf(accent)
            val cardView = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#FF222832"))
                    cornerRadius = dp(12).toFloat()
                    setStroke(dp(1), Look.mix(accent, Color.WHITE, 0.15f))
                }
                setPadding(dp(10), dp(6), dp(10), dp(6))
                addView(words(title, 12f, "#FFFFFF").apply { gravity = Gravity.START; typeface = Typeface.DEFAULT_BOLD })
                addView(words(helper, 11f, "#E1E6EF").apply { gravity = Gravity.START })
                addView(words("", 10f, "#AFCBDE").apply { gravity = Gravity.START; tag = "control-value" })
                addView(bar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(36)))
            }
            bottomControls.addView(cardView, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(7); leftMargin = dp(14); rightMargin = dp(14)
            })
            return cardView
        }
        fun updateControlValue(bar: SeekBar, value: String) {
            val cardView = bar.parent as? LinearLayout ?: return
            cardView.findViewWithTag<TextView>("control-value")?.text = value
        }
        val dimmer = SeekBar(this).apply {
            max = 60
            progress = prefs.getInt("screenDimmer", 0).coerceIn(0, 60)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    prefs.edit().putInt("screenDimmer", progress).apply()
                    seekBar?.let { updateControlValue(it, "$progress%") }
                    applyDimmer(progress)
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })
        }
        controlCard("SCREEN DIMMER  ·  EXTRA DIM", "Lower the display beyond its normal minimum", dimmer)
        updateControlValue(dimmer, "${dimmer.progress}%")

        val tintStrength = SeekBar(this).apply {
            max = 40
            progress = prefs.getInt("tintOpacity", 14).coerceIn(0, 40)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (fromUser) prefs.edit().putInt("tintOpacity", progress).apply()
                    seekBar?.let { updateControlValue(it, "$progress%") }
                    applyTint(prefs.getBoolean("eyeTint:$pkg", false))
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })
        }
        controlCard("COLOR FILTER INTENSITY", "Adjust transparency from 0% to 40%", tintStrength)
        updateControlValue(tintStrength, "${tintStrength.progress}%")

        val audio = getSystemService(AudioManager::class.java)
        val volume = SeekBar(this).apply {
            max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
            progress = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    seekBar?.let { updateControlValue(it, "${progress * 100 / it.max.coerceAtLeast(1)}%") }
                    if (fromUser) runCatching { audio.setStreamVolume(AudioManager.STREAM_MUSIC, progress, 0) }
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })
        }
        controlCard("MEDIA VOLUME", "Adjust game and media audio", volume)
        updateControlValue(volume, "${volume.progress * 100 / volume.max.coerceAtLeast(1)}%")

        val brightness = SeekBar(this).apply {
            max = 255
            progress = runCatching { Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128) }.getOrDefault(128).coerceIn(1, 255)
            isEnabled = Settings.System.canWrite(this@FpsService)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    seekBar?.let { updateControlValue(it, "${progress * 100 / 255}%") }
                    if (!fromUser || !Settings.System.canWrite(this@FpsService)) return
                    runCatching {
                        Settings.System.putInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
                        Settings.System.putInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS, progress.coerceAtLeast(1))
                    }
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) { releaseBrightness() }
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })
        }
        val brightnessCard = controlCard(
            if (Settings.System.canWrite(this)) "SCREEN BRIGHTNESS" else "SCREEN BRIGHTNESS · PERMISSION NEEDED",
            if (Settings.System.canWrite(this)) "Adjust display brightness" else "Tap this card after enabling Modify system settings",
            brightness
        )
        updateControlValue(brightness, "${brightness.progress * 100 / 255}%")
        brightnessCard.setOnClickListener {
            if (!Settings.System.canWrite(this)) runCatching {
                startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$packageName")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
        // Keep both controls synchronized with hardware keys and Android's system brightness changes.
        val syncControls = object : Runnable {
            override fun run() {
                if (menu == null) return
                val actualVolume = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
                if (!volume.isPressed && volume.progress != actualVolume) volume.progress = actualVolume
                updateControlValue(volume, "${actualVolume * 100 / volume.max.coerceAtLeast(1)}%")
                if (Settings.System.canWrite(this@FpsService)) {
                    val actualBrightness = runCatching { Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128) }.getOrDefault(128).coerceIn(1, 255)
                    if (!brightness.isPressed && brightness.progress != actualBrightness) brightness.progress = actualBrightness
                    updateControlValue(brightness, "${actualBrightness * 100 / 255}%")
                }
                main.postDelayed(this, 500)
            }
        }
        main.postDelayed(syncControls, 500)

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
        tiles += tile(R.drawable.tile_gauge, "Auto-brightness", {
            val automatic = runCatching { Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC) == Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC }.getOrDefault(false)
            (if (automatic) "Auto" else "Locked") to !automatic
        }) { toggleAutoBrightness() }
        val filterNames = listOf("Warm", "Cool", "Sepia", "Green", "Violet")
        val filterTile = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(4), dp(6), dp(4), dp(5))
            val icon = ImageView(this@FpsService).apply { setImageResource(R.drawable.tile_theme) }
            addView(icon, dp(22), dp(22))
            addView(words("Color filter", 12f, "#FFFFFF"))
            val controls = LinearLayout(this@FpsService).apply { gravity = Gravity.CENTER_VERTICAL }
            val value = words("", 11f, "#E8EDF5")
            val filterTileView = this
            fun refresh() {
                val on = prefs.getBoolean("eyeTint:$pkg", false)
                val preset = prefs.getInt("filterPreset", 1).coerceIn(1, 5)
                value.text = if (on) filterNames[preset - 1] else "Off"
                filterTileView.background = card(on)
            }
            fun move(step: Int) {
                val current = prefs.getInt("filterPreset", 1).coerceIn(1, 5)
                val nextPreset = (current - 1 + step + filterNames.size) % filterNames.size + 1
                prefs.edit().putInt("filterPreset", nextPreset).putBoolean("eyeTint:$pkg", true).apply()
                applyTint(true)
                refresh()
            }
            controls.addView(words("‹", 18f, "#FFFFFF").apply { setPadding(dp(6), 0, dp(6), 0); setOnClickListener { move(-1) } })
            controls.addView(value, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            controls.addView(words("›", 18f, "#FFFFFF").apply { setPadding(dp(6), 0, dp(6), 0); setOnClickListener { move(1) } })
            addView(controls, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(26)))
            setOnClickListener {
                val on = !prefs.getBoolean("eyeTint:$pkg", false)
                prefs.edit().putBoolean("eyeTint:$pkg", on).apply()
                applyTint(on)
                refresh()
            }
            refresh()
        }
        tiles += filterTile
        tiles += tile(R.drawable.tile_cross, "Crosshair", { onOff(flag("cross")) }) {
            flip("cross")
            if (flag("cross")) showCrosshair() else {
                cross?.let { visualLayer?.removeView(it) }
                cross = null
            }
        }
        if (GameCommands.scalingSupported && Floating.isGame(this, pkg)) {
            val shown = words("", 16f)
            fun showPercent() {
                shown.text = "Resolution ${prefs.getInt(pkg, 100)}%"
            }
            fun arrow(symbol: String, change: Int) = words(symbol, 18f).apply {
                background = card(false)
                isEnabled = Shell.service != null
                alpha = if (Shell.service != null) 1f else 0.38f
                setOnClickListener {
                    val next = (prefs.getInt(pkg, 100) + change).coerceIn(GameCommands.minPercent, 100)
                    prefs.edit().putInt(pkg, next).apply()
                    showPercent()
                }
            }
            showPercent()
            val stepper = LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(arrow("◀", -5), dp(56), dp(44))
                addView(shown, LinearLayout.LayoutParams(0, dp(44), 1f))
                addView(arrow("▶", 5), dp(56), dp(44))
            }
            column.addView(stepper)
            column.addView(words("Press Apply to use it. The game will restart.", 10f, "#C9C9D2"))
            column.addView(tile(R.drawable.tile_restart, "Apply resolution", { "Restart game to apply" to false }, requiresShizuku = true) { restartGame() },
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(54)).apply { topMargin = dp(6) })

        }
        tiles += tile(R.drawable.tile_screenshot, "Screenshot", { "Capture clean game screen" to false }, requiresShizuku = true) {
            val shell = Shell.service ?: run { toast("Shizuku is not connected"); return@tile }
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
        var armed = false
        tiles += tile(R.drawable.tile_stop, "Force stop", { (if (armed) "Tap again" else "Close game") to armed }, requiresShizuku = true) {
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
                val tileHeight = dp((68f * resources.configuration.fontScale.coerceIn(1f, 1.6f)).toInt())
                row.addView(view, LinearLayout.LayoutParams(0, tileHeight, 1f).apply { setMargins(dp(3), dp(3), dp(3), dp(3)) })
            }
            repeat(3 - chunk.size) { row.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f)) }
            column.addView(row)
            if (!calm) {
                row.alpha = 0f
                row.translationX = -dp(40).toFloat()
                row.animate().alpha(1f).translationX(0f).setStartDelay(90L + index * 50L).setDuration(200).start()
            }
        }

        DockSections(this, pkg, accent) { message -> toast(message) }.addTo(column)

        // Compact utility controls live at the bottom of the panel, below the feature tiles.
        if (bottomControls.childCount > 0) {
            column.addView(words("QUICK DISPLAY & AUDIO", 11f, "#FFFFFF").apply {
                typeface = Typeface.DEFAULT_BOLD
                setPadding(dp(4), dp(12), dp(4), dp(3))
            })
            column.addView(bottomControls, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        }

        // Always fully solid, whatever the opacity of the round button.
        val frame: android.graphics.drawable.Drawable = if (prefs.getBoolean("glowUi", true))
            GlowFrame(accent, resources.displayMetrics.density, prefs.getInt("panelShape", 0)) else card(false)
        val scroll = ScrollView(this).apply {
            background = frame
            addView(column)
            setOnTouchListener { _, event ->
                if (event.action == MotionEvent.ACTION_OUTSIDE) closeMenu(true)
                false
            }
        }
        val place = params(
            dp(300), WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
        ).apply { gravity = edge }
        scroll.alpha = 1f
        frame.alpha = prefs.getInt("dockOpacity", 100).coerceIn(50, 100) * 255 / 100
        windows.addView(scroll, place)
        menu = scroll
        monitor = graph
        if (Motion.level(prefs) == 0 && prefs.getBoolean("glowUi", true) && frame is GlowFrame) {
            sweep = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 3200
                repeatCount = ValueAnimator.INFINITE
                addUpdateListener { frame.phase = it.animatedValue as Float }
                start()
            }
        }
        gauges = rings
        warning = hot
        showReadings()
        if (!calm) {
            scroll.translationX = away * dp(300).toFloat()
            scroll.alpha = 0.92f
            scroll.scaleX = 0.985f
            scroll.animate().translationX(0f).alpha(1f).scaleX(1f)
                .setDuration(260).setInterpolator(DecelerateInterpolator()).start()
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
                    if (shell != null && inFront != false && (panel != null || monitor != null)) {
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
                        if (step % 2 == 0) monitor?.add(value)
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
        listOf(panel, bubble, menu, visualLayer).forEach { view ->
            view?.let { runCatching { windows.removeView(it) } }
        }
        sweep?.cancel()
        panel = null
        cross = null
        bubble = null
        brandToast = null
        dimmerView = null
        tintView = null
        visualLayer = null
        menu = null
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
        val shell = Shell.service
        if (shell != null) thread {
            runCatching { shell.run(arrayOf("dumpsys", "SurfaceFlinger", "--timestats", "-disable")) }
        }
        super.onDestroy()
    }
}
