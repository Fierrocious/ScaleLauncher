package com.scalelauncher.app

import android.view.animation.AccelerateInterpolator
import android.view.animation.PathInterpolator
import android.graphics.drawable.InsetDrawable
import java.util.concurrent.Executors
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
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
import android.content.SharedPreferences
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.view.ContextThemeWrapper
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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import androidx.compose.ui.graphics.Color as ComposeColor
import kotlin.concurrent.thread

/** In-game overlays: FPS panel, crosshair and the floating assistant. */
class FpsService : Service() {
    private var panel: TextView? = null
    private var cross: CrosshairView? = null
    private var bubble: View? = null
    private var menu: View? = null
    private var brandToast: TextView? = null
    private var dimmerView: View? = null
    private var tintView: View? = null
    private var visualLayer: FrameLayout? = null
    private val state = PanelState()
    private var owner: OverlayOwner? = null
    private var closing: View? = null
    private var closingOwner: OverlayOwner? = null
    private var vibrantApplied = false
    /** Bumped so the open panel redraws after a setting changes. */
    private var revision by mutableIntStateOf(0)
    private var cpuNow: Int? = null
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

    private companion object {
        /** One thread, so switching color modes on and off always happens in order. */
        val colorWork = Executors.newSingleThreadExecutor()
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
        // A fresh launch always rebuilds, so settings changed since last time take effect
        // even when the service is still running for the same game.
        val launched = intent?.getStringExtra("pkg") != null
        if (launched || pkg != target || generation == 0) {
            vibrantApplied = prefs.contains("colorModeBefore")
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
            when (prefs.getInt("assistantStyle", 0)) {
                1 -> showSidebar(beacon = false)
                2 -> showSidebar(beacon = true)
                else -> showBubble()
            }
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
        val tint = Look.ACCENT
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
            syncControls()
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

    /** A slim tab or a thin beacon line on the left edge: tap or swipe right to open, drag to move. */
    private fun showSidebar(beacon: Boolean) {
        val accent = Floating.assistantColor(prefs)
        val view = View(this).apply {
            visibility = View.GONE
            background = if (beacon) {
                // Only the thin line is drawn; the rest of the window is there to make it easy to touch.
                InsetDrawable(GradientDrawable().apply {
                    setColor(accent)
                    cornerRadius = dp(2).toFloat()
                    setStroke(dp(1), Look.mix(accent, Color.WHITE, 0.55f))
                }, 0, 0, dp(13), 0)
            } else GradientDrawable().apply {
                setColor(accent)
                cornerRadii = floatArrayOf(0f, 0f, 1f, 1f, 1f, 1f, 0f, 0f).map { it * dp(10) }.toFloatArray()
            }
            alpha = prefs.getInt("bubbleOpacity", 90).coerceIn(10, 100) / 100f
            // Keeps the system back gesture from taking over the tab.
            addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
                v.systemGestureExclusionRects = listOf(Rect(0, 0, v.width, v.height))
            }
        }
        val place = params(
            dp(18), dp(prefs.getInt("bubbleSize", 48) + if (beacon) 16 else 40),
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
        // A panel still sliding away is removed at once, so it never ends up in a screenshot.
        closing?.let { old ->
            (old as? FrameLayout)?.getChildAt(0)?.animate()?.cancel()
            runCatching { windows.removeViewImmediate(old) }
            closing = null
            closingOwner?.destroy()
            closingOwner = null
        }
        val view = menu ?: return
        val viewOwner = owner
        menu = null
        owner = null
        state.armed = false
        // The window itself cannot be moved by a view animation, so its content slides instead.
        val content = (view as? FrameLayout)?.getChildAt(0)
        if (animated && !calm && content != null && view.isAttachedToWindow) {
            closing = view
            closingOwner = viewOwner
            content.animate().translationX(-content.width.toFloat()).setDuration(220)
                .setInterpolator(AccelerateInterpolator())
                .withLayer()
                .withEndAction {
                    if (closing === view) {
                        runCatching { windows.removeViewImmediate(view) }
                        closing = null
                        closingOwner?.destroy()
                        closingOwner = null
                    }
                }.start()
        } else {
            runCatching { windows.removeViewImmediate(view) }
            viewOwner?.destroy()
        }
    }

    private fun toggleMenu() {
        if (menu != null) closeMenu(true) else openMenu()
    }

    /** Keeps the sliders in step with hardware keys and Android's own brightness changes. */
    private fun syncControls() {
        val audio = getSystemService(AudioManager::class.java)
        state.clock = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
        state.volume = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
        state.canWrite = Settings.System.canWrite(this)
        state.brightness = runCatching {
            Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128)
        }.getOrDefault(128).coerceIn(1, 255)
        state.autoBrightness = runCatching {
            Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE) ==
                Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC
        }.getOrDefault(false)
    }

    private fun openMenu() {
        closeMenu(false)
        syncControls()
        val newOwner = OverlayOwner()
        val themed = ContextThemeWrapper(this, R.style.AppTheme)
        val holder = FrameLayout(themed)
        newOwner.attach(holder)
        val accent = ComposeColor(Floating.assistantColor(prefs))
        val content = ComposeView(themed).apply {
            setContent {
                ScaleTheme(accent) {
                    // Very large system fonts would break the narrow panel.
                    val density = LocalDensity.current
                    CompositionLocalProvider(
                        LocalDensity provides Density(density.density, density.fontScale.coerceAtMost(1.15f))
                    ) { PanelContent() }
                }
            }
        }
        holder.addView(content)
        holder.setOnTouchListener { _, event ->
            if (event.action == MotionEvent.ACTION_OUTSIDE) closeMenu(true)
            false
        }
        val screen = resources.displayMetrics.widthPixels
        val place = params(
            minOf(dp(320), (screen * 0.88f).toInt()), WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
        ).apply {
            gravity = Gravity.START
            windowAnimations = 0
        }
        if (!calm) content.translationX = -place.width.toFloat()
        runCatching { windows.addView(holder, place) }.onSuccess {
            owner = newOwner
            menu = holder
            if (!calm) content.post {
                content.animate().translationX(0f).setDuration(300)
                    .setInterpolator(PathInterpolator(0.05f, 0.7f, 0.1f, 1f)).withLayer().start()
            }
        }.onFailure { newOwner.destroy() }
    }

    private fun flag(key: String) = prefs.getBoolean("$key:$pkg", false)

    private fun change(block: SharedPreferences.Editor.() -> Unit) {
        prefs.edit().apply(block).apply()
        revision++
    }

    @Composable
    private fun PanelContent() {
        LaunchedEffect(Unit) {
            while (true) {
                delay(500)
                syncControls()
            }
        }
        PanelBody()
    }

    @Composable
    private fun PanelBody() {
        val audio = getSystemService(AudioManager::class.java)
        val maxVolume = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val shizuku = Shell.service != null
        fun needShizuku() = toast("Connect and authorize Shizuku to use this function")
        PanelFrame(prefs.getInt("panelShape", 0)) {
            // Reading this redraws the panel after change().
            revision.let {}
            PanelTitle(state.clock)
            Monitor(state)

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val meterOn = flag("meter")
                Tile(R.drawable.tile_meter, "FPS meter", if (meterOn) "On" else "Off", meterOn, Modifier.weight(1f)) {
                    change { putBoolean("meter:$pkg", !meterOn) }
                    if (!meterOn) showPanel() else {
                        panel?.let { windows.removeView(it) }
                        panel = null
                    }
                }
                val detailed = Floating.detailed(prefs)
                Tile(R.drawable.tile_gauge, "Meter info", if (detailed) "Detailed" else "FPS only", detailed, Modifier.weight(1f)) {
                    change { putBoolean("showCpu", !detailed); putBoolean("showTemp", !detailed) }
                }
                val crossOn = flag("cross")
                Tile(R.drawable.tile_cross, "Crosshair", if (crossOn) "On" else "Off", crossOn, Modifier.weight(1f)) {
                    change { putBoolean("cross:$pkg", !crossOn) }
                    if (!crossOn) showCrosshair() else {
                        cross?.let { visualLayer?.removeView(it) }
                        cross = null
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Tile(R.drawable.tile_brightness, "Brightness", if (state.autoBrightness) "Auto" else "Locked",
                    !state.autoBrightness, Modifier.weight(1f)) { toggleAutoBrightness() }
                Tile(R.drawable.tile_screenshot, "Screenshot", "Clean capture", false, Modifier.weight(1f), shizuku) {
                    if (shizuku) takeScreenshot() else needShizuku()
                }
                Tile(R.drawable.tile_stop, "Force stop", if (state.armed) "Tap again" else "Close game",
                    state.armed, Modifier.weight(1f), shizuku) {
                    if (!shizuku) needShizuku()
                    else if (!state.armed) state.armed = true
                    else shellWork("Game stopped") {
                        it.run(arrayOf("am", "force-stop", pkg))
                        main.post { stopSelf() }
                    }
                }
            }

            val vibrant = flag("vibrant")
            Row {
                Tile(R.drawable.tile_vibrant, "Vibrant color", if (vibrant) "On" else "Off", vibrant,
                    Modifier.weight(1f), shizuku) {
                    if (!shizuku) needShizuku()
                    else {
                        change { putBoolean("vibrant:$pkg", !vibrant) }
                        setVibrant(!vibrant)
                    }
                }
            }
            val filterNames = listOf("Warm", "Cool", "Sepia", "Green", "Violet")
            val filterOn = flag("eyeTint")
            val preset = prefs.getInt("filterPreset", 1).coerceIn(1, 5)
            fun move(step: Int) {
                val next = (preset - 1 + step + 5) % 5 + 1
                change { putInt("filterPreset", next); putBoolean("eyeTint:$pkg", true) }
                applyTint(true)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton({ move(-1) }) { Text("‹", fontSize = 22.sp) }
                Tile(R.drawable.tile_theme, "Color filter", if (filterOn) filterNames[preset - 1] else "Off",
                    filterOn, Modifier.weight(1f)) {
                    change { putBoolean("eyeTint:$pkg", !filterOn) }
                    applyTint(!filterOn)
                }
                TextButton({ move(1) }) { Text("›", fontSize = 22.sp) }
            }

            SectionTitle("Display & audio")
            Panel {
                var tint by remember { mutableIntStateOf(prefs.getInt("tintOpacity", 14).coerceIn(0, 40)) }
                IntSlider("Color filter intensity", tint, 0..40, valueText = "$tint%") {
                    tint = it
                    prefs.edit().putInt("tintOpacity", it).apply()
                    applyTint(prefs.getBoolean("eyeTint:$pkg", false))
                }
                IntSlider("Media volume", state.volume, 0..maxVolume,
                    valueText = "${state.volume * 100 / maxVolume}%") {
                    state.volume = it
                    runCatching { audio.setStreamVolume(AudioManager.STREAM_MUSIC, it, 0) }
                }
                IntSlider("Screen brightness", state.brightness, 1..255, enabled = state.canWrite,
                    valueText = "${state.brightness * 100 / 255}%") {
                    state.brightness = it
                    if (Settings.System.canWrite(this@FpsService)) runCatching {
                        Settings.System.putInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE,
                            Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
                        Settings.System.putInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS, it)
                    }
                }
                if (!state.canWrite) ActionButton("Allow brightness control") {
                    runCatching {
                        startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$packageName"))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }
                }
                var dim by remember { mutableIntStateOf(prefs.getInt("screenDimmer", 0).coerceIn(0, 60)) }
                IntSlider("Extra dim", dim, 0..60, valueText = "$dim%") {
                    dim = it
                    prefs.edit().putInt("screenDimmer", it).apply()
                    applyDimmer(it)
                }
            }

            if (GameCommands.scalingSupported && Floating.isGame(this@FpsService, pkg)) Panel {
                var percent by remember { mutableIntStateOf(prefs.getInt(pkg, 100)) }
                IntSlider("Resolution", percent, GameCommands.minPercent..100, step = 5,
                    enabled = shizuku, valueText = "$percent%") {
                    percent = it
                    prefs.edit().putInt(pkg, it).apply()
                }
                Note("Press Apply to use it. The game will restart.")
                ActionButton("Apply resolution", primary = true, enabled = shizuku) { restartGame() }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Tile(R.drawable.tile_off, "Turn off", "Assistant", false, Modifier.weight(1f)) {
                    change { putBoolean("float:$pkg", false) }
                    main.post { rebuild() }
                }
                Tile(R.drawable.tile_bolt, "Close", "Panel", false, Modifier.weight(1f)) { closeMenu(true) }
            }
        }
    }

    /**
     * Uses Android's "saturated" color mode and puts the old mode back afterwards.
     * Phones whose maker replaced Android's color modes may show no difference.
     */
    private fun setVibrant(on: Boolean) {
        if (on == vibrantApplied) return
        val shell = Shell.service ?: return
        vibrantApplied = on
        colorWork.execute {
            runCatching {
                val key = "colorModeBefore"
                if (on) {
                    if (!prefs.contains(key)) {
                        val result = shell.run(arrayOf("settings", "get", "system", "display_color_mode"))
                        check(result.startsWith("0\n"))
                        prefs.edit().putString(key, result.substringAfter('\n').trim()).commit()
                    }
                    shell.run(arrayOf("settings", "put", "system", "display_color_mode", "2"))
                } else {
                    val before = prefs.getString(key, null) ?: return@runCatching
                    val result = shell.run(
                        if (before.toIntOrNull() == null) arrayOf("settings", "delete", "system", "display_color_mode")
                        else arrayOf("settings", "put", "system", "display_color_mode", before)
                    )
                    if (result.startsWith("0\n")) prefs.edit().remove(key).commit()
                }
                Unit
            }
        }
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
                        val parts = mutableListOf<String>()
                        if (prefs.getBoolean("showCpu", false)) parts += "CPU ${cpu?.let { "$it%" } ?: "n/a"}"
                        if (prefs.getBoolean("showTemp", false)) parts += "BAT ${temp?.let { "$it°C" } ?: "n/a"}"
                        extra = parts.joinToString("  ")
                        cpuNow = cpu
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
                        setVibrant(front == true && flag("vibrant"))
                        state.cpu = cpuNow
                        state.temp = tempNow
                        state.ram = ramNow
                        if (step % 2 == 0) state.add(value)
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
        setVibrant(false)
        removeViews()
        val shell = Shell.service
        if (shell != null) thread {
            runCatching { shell.run(arrayOf("dumpsys", "SurfaceFlinger", "--timestats", "-disable")) }
        }
        super.onDestroy()
    }
}
