/*
 * ScaleLauncher, Copyright (c) 2026 Jed Bryan Fierro. All rights reserved.
 * Free to share unmodified. Not for sale. Ask the author before modifying. See LICENSE.txt.
 */
package com.scalelauncher.app

import android.app.Activity
import android.app.Dialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.app.AlertDialog
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams
import android.view.WindowInsetsController
import android.view.animation.DecelerateInterpolator
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import rikka.shizuku.Shizuku
import kotlin.concurrent.thread

private class App(val pkg: String, val name: String, val isGame: Boolean, val icon: Drawable)

private const val PC_STEPS = "Turn on USB debugging and connect the cable. In Shizuku, view the command " +
    "under \"Start by connecting to a computer\". Run it in PowerShell (not CMD) from the platform-tools " +
    "folder, typing .\\adb instead of adb."
private const val PHONE_STEPS = "With Wi-Fi connected, turn on Wireless debugging. In Shizuku tap Pairing, then Start."
private var appCache: Map<String, App> = emptyMap()
// Replace with the author's exact profile link, for example https://www.facebook.com/your.username
private const val FACEBOOK_LINK = "https://www.facebook.com/qtfierro"
private val PRESETS = listOf("Standard", "Performance", "Max", "Battery saver")

class MainActivity : Activity() {
    private val prefs by lazy { getSharedPreferences("games", MODE_PRIVATE) }
    private var apps: Map<String, App> = emptyMap()
    private var tab = 0
    private var settingsPage = ""
    private lateinit var root: FrameLayout
    private lateinit var page: LinearLayout
    private var status: TextView? = null

    private val binderDead = Shizuku.OnBinderDeadListener { runOnUiThread { showPage() } }
    private val binderReceived = Shizuku.OnBinderReceivedListener { Shell.connect(false) }
    private val permissionResult = Shizuku.OnRequestPermissionResultListener { _, result ->
        if (result == PackageManager.PERMISSION_GRANTED) Shell.connect(false)
    }

    // Theme
    private val dark: Boolean
        get() = when (prefs.getInt("theme", 0)) {
            1 -> true
            2 -> false
            else -> resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
                Configuration.UI_MODE_NIGHT_YES
        }
    private val style get() = Style.all[prefs.getInt("style", 0).coerceIn(0, Style.all.lastIndex)]
    private fun tone(i: Int) = Color.parseColor(style.colors(dark)[i])
    private val bg get() = tone(0)
    private val card get() = tone(1)
    private val ink get() = tone(2)
    private val muted get() = tone(3)
    private val cyan get() = Look.accent(prefs, dark)
    private val pink get() = Look.second(prefs, dark)
    private val calm get() = Motion.level(prefs) == 2
    private val face get() = if (style.mono) Typeface.MONOSPACE else Typeface.SANS_SERIF

    private fun Int.dp() = (this * resources.displayMetrics.density).toInt()

    private fun box(fill: Int = card, line: Int = cyan) =
        Look.box(prefs, resources.displayMetrics.density, fill, line)

    private fun label(value: String, size: Float, color: Int = ink) = TextView(this).apply {
        text = value
        textSize = size
        setTextColor(color)
    }

    private fun heading(value: String) = label(value, 13f, pink).apply {
        typeface = face
        letterSpacing = 0.15f
    }

    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

    private fun full(top: Int = 10) = LinearLayout.LayoutParams(
        LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT
    ).apply { topMargin = top.dp() }

    private fun share() = LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
        setMargins(3.dp(), 0, 3.dp(), 0)
    }

    private fun pressable(view: View, action: () -> Unit) {
        view.isClickable = true
        view.setOnClickListener { action() }
        view.setOnTouchListener { v, e ->
            val scale = when (e.action) {
                MotionEvent.ACTION_DOWN -> 0.95f
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> 1f
                else -> null
            }
            if (scale != null && !calm) v.animate().scaleX(scale).scaleY(scale).setDuration(90).start()
            false
        }
    }

    private fun button(value: String, active: Boolean = false, action: () -> Unit) =
        label(value, 14f, if (active) bg else ink).apply {
            gravity = Gravity.CENTER
            typeface = Typeface.DEFAULT_BOLD
            setPadding(8.dp(), 14.dp(), 8.dp(), 14.dp())
            background = box(if (active) cyan else card, if (active) cyan else pink)
            pressable(this, action)
        }

    private fun appear(view: View, order: Int) {
        if (calm) return
        view.alpha = 0f
        view.translationY = 24.dp().toFloat()
        view.animate().alpha(1f).translationY(0f).setStartDelay(order * 35L)
            .setDuration(260).setInterpolator(DecelerateInterpolator()).start()
    }

    // Lifecycle
    private fun blockUnofficial() {
        AlertDialog.Builder(this)
            .setTitle("Not the official app")
            .setMessage("This app is not signed by the original developer so it will not work.")
            .setCancelable(false)
            .setPositiveButton("Okay") { _, _ -> finishAndRemoveTask() }
            .show()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Official.allowed(this)) {
            blockUnofficial()
            return
        }
        tab = savedInstanceState?.getInt("tab") ?: 0
        settingsPage = savedInstanceState?.getString("settings") ?: ""
        buildScreen()
        Shell.onChange = { runOnUiThread { showStatus() } }
        Shizuku.addRequestPermissionResultListener(permissionResult)
        Shizuku.addBinderReceivedListenerSticky(binderReceived)
        Shizuku.addBinderDeadListener(binderDead)
        loadApps()
        if (!prefs.getBoolean("welcomed", false)) {
            prefs.edit().putBoolean("welcomed", true).apply()
            walkthrough()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt("tab", tab)
        outState.putString("settings", settingsPage)
        super.onSaveInstanceState(outState)
    }

    override fun onResume() {
        super.onResume()
        if (!::root.isInitialized) return
        root.findViewWithTag<View>("launch")?.let { root.removeView(it) }
        Shell.connect(false)
        if (apps.isNotEmpty()) showPage()
        val shell = Shell.service
        if (shell != null && prefs.getBoolean("saverByUs", false)) {
            prefs.edit().remove("saverByUs").apply()
            thread { runCatching { shell.run(GameCommands.batterySaverOff.toTypedArray()) } }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (tab == 2 && settingsPage.isNotEmpty()) {
            settingsPage = ""
            showPage()
        } else @Suppress("DEPRECATION") super.onBackPressed()
    }

    override fun onDestroy() {
        Shell.onChange = null
        Shizuku.removeBinderDeadListener(binderDead)
        Shizuku.removeBinderReceivedListener(binderReceived)
        Shizuku.removeRequestPermissionResultListener(permissionResult)
        super.onDestroy()
    }

    /** Shows added games first, then scans the other apps in the background. */
    private fun loadApps() {
        apps = appCache
        showPage()
        val wanted = added()
        thread {
            if (apps.isEmpty()) {
                val first = wanted.mapNotNull { pkg ->
                    runCatching {
                        val info = packageManager.getApplicationInfo(pkg, 0)
                        App(pkg, info.loadLabel(packageManager).toString(),
                            info.category == ApplicationInfo.CATEGORY_GAME, info.loadIcon(packageManager))
                    }.getOrNull()
                }.associateBy { it.pkg }
                runOnUiThread {
                    if (apps.isEmpty()) {
                        apps = first
                        showPage()
                    }
                }
            }
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val old = appCache
            val found = packageManager.queryIntentActivities(intent, 0)
                .filter { it.activityInfo.packageName != packageName }
                .distinctBy { it.activityInfo.packageName }
                .map {
                    val pkg = it.activityInfo.packageName
                    old[pkg] ?: App(
                        pkg,
                        it.loadLabel(packageManager).toString(),
                        it.activityInfo.applicationInfo.category == ApplicationInfo.CATEGORY_GAME,
                        it.loadIcon(packageManager)
                    )
                }
                .associateBy { it.pkg }
            runOnUiThread {
                val changed = found.keys != apps.keys
                appCache = found
                apps = found
                if (changed && tab == 0) showPage()
            }
        }
    }

    // Screens
    private fun buildScreen() {
        window.statusBarColor = bg
        window.navigationBarColor = bg
        page = column().apply { setPadding(16.dp(), 16.dp(), 16.dp(), 16.dp()) }
        val tabs = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(12.dp(), 2.dp(), 12.dp(), 8.dp())
        }
        fun drawTabs() {
            tabs.removeAllViews()
            fun open(i: Int) {
                tab = i
                settingsPage = ""
                drawTabs()
                showPage()
            }
            tabs.addView(button("Games", tab == 0) { open(0) }, share())
            val core = CoreButton(this, cyan, card, Motion.level(prefs) == 0)
            core.contentDescription = "Guide"
            pressable(core) { open(1) }
            tabs.addView(core, 84.dp(), 84.dp())
            tabs.addView(button("Settings", tab == 2) { open(2) }, share())
        }
        drawTabs()
        val body = column().apply {
            addView(ScrollView(context).apply { addView(page) },
                LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
            addView(tabs)
        }
        root = FrameLayout(this).apply {
            fitsSystemWindows = true
            setBackgroundColor(bg)
            addView(body)
        }
        setContentView(root)
        // Must come after setContentView: before it the window has no view and this crashes.
        if (Build.VERSION.SDK_INT < 30) {
            @Suppress("DEPRECATION")
            if (!dark) window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
            return
        }
        val lightBars = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
            WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        window.insetsController?.setSystemBarsAppearance(if (dark) 0 else lightBars, lightBars)
    }

    private fun showPage() {
        page.removeAllViews()
        status = null
        page.addView(label(if (style.mono) "SCALE//LAUNCHER" else "ScaleLauncher", 26f, cyan).apply {
            typeface = Typeface.create(face, Typeface.BOLD)
        })
        when (tab) {
            0 -> showGames()
            1 -> showGuide()
            else -> showSettings()
        }
        for (i in 1 until page.childCount) appear(page.getChildAt(i), i)
    }

    private fun showStatus() {
        val connected = Shell.service != null
        if (connected && !prefs.getBoolean("everConnected", false))
            prefs.edit().putBoolean("everConnected", true).apply()
        status?.text = if (connected) "● ONLINE  Shizuku connected" else "○ OFFLINE  Tap to connect"
        status?.setTextColor(if (connected) cyan else pink)
    }

    private fun showGames() {
        status = label("", 14f).apply {
            setPadding(14.dp(), 12.dp(), 14.dp(), 12.dp())
            background = box()
            pressable(this) { Shell.connect(true)?.let { toast(it) } }
        }
        page.addView(status, full(12))
        showStatus()
        if (prefs.getBoolean("everConnected", false) && !Shizuku.pingBinder()) {
            section("SHIZUKU STOPPED", "This normally happens after a reboot. With a PC, run the Shizuku command again in PowerShell. Without one, open Shizuku and tap Start (Wi-Fi needed).")
            page.addView(button("Open Shizuku") { openShizuku() }, full(8))
        }
        page.addView(button("＋ ADD GAME") { pickGame() }, full(12))
        val sort = prefs.getInt("sort", 0)
        val order = compareByDescending<App> { prefs.getBoolean("fav:${it.pkg}", false) }
            .thenByDescending {
                when (sort) {
                    1 -> prefs.getLong("last:${it.pkg}", 0L)
                    2 -> prefs.getInt("plays:${it.pkg}", 0).toLong()
                    else -> 0L
                }
            }
            .thenBy { it.name.lowercase() }
        val games = added().mapNotNull { apps[it] }.sortedWith(order)
        if (games.isEmpty()) {
            val message = if (apps.isEmpty()) "Loading apps..." else "No games yet. Tap ADD GAME."
            page.addView(label(message, 15f, muted), full(16))
            return
        }
        page.addView(choices(listOf("A-Z", "Recent", "Most played"), sort, 3) {
            prefs.edit().putInt("sort", it).apply()
            root.post { showPage() }
        }, full(8))
        val grid = GridLayout(this).apply { columnCount = 2 }
        for (app in games) {
            val tile = column().apply {
                gravity = Gravity.CENTER_HORIZONTAL
                background = box()
                setPadding(10.dp(), 16.dp(), 10.dp(), 14.dp())
                addView(ImageView(context).apply { setImageDrawable(app.icon) }, 72.dp(), 72.dp())
                val star = if (prefs.getBoolean("fav:${app.pkg}", false)) "★ " else ""
                addView(label(star + app.name, 15f).apply {
                    gravity = Gravity.CENTER
                    setLines(2)
                }, full(8))
                val percent = prefs.getInt(app.pkg, 100)
                val preset = PRESETS[prefs.getInt("preset:${app.pkg}", 0)]
                val info = if (tunable(app)) "$percent% · $preset" else preset
                addView(label(info, 12f, cyan).apply { gravity = Gravity.CENTER }, full(4))
                pressable(this) { showGame(app) }
            }
            grid.addView(tile, GridLayout.LayoutParams(
                GridLayout.spec(GridLayout.UNDEFINED),
                GridLayout.spec(GridLayout.UNDEFINED, 1f)
            ).apply {
                width = 0
                setMargins(5.dp(), 5.dp(), 5.dp(), 5.dp())
            })
        }
        page.addView(grid, full(10))
    }

    private fun tunable(app: App?) = app?.isGame == true && GameCommands.scalingSupported

    private fun section(title: String, text: String) {
        page.addView(column().apply {
            background = box()
            setPadding(16.dp(), 14.dp(), 16.dp(), 14.dp())
            addView(heading(title))
            addView(label(text, 15f), full(6))
        }, full(12))
    }

    private fun showGuide() {
        section("IF SHIZUKU KEEPS STOPPING", "1. Set Shizuku battery use to Unrestricted and allow it to autostart.\n2. Keep USB debugging on.\n3. Do not swipe Shizuku away from recent apps.\nStart it again after every reboot.")
        page.addView(button("Open Shizuku app settings") {
            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:moe.shizuku.privileged.api"))
            runCatching { startActivity(intent) }.onFailure { toast("Shizuku is not installed") }
        }, full(8))
        section("YOU NEED", "• Shizuku app\n• For PC: USB cable and SDK Platform-Tools")
        section("WITH PC (use PowerShell, not CMD)",
            "1. Phone: turn on Developer options and USB debugging.\n" +
            "2. Connect the cable and allow the prompt.\n" +
            "3. In Shizuku, open \"Start by connecting to a computer\" and view the command.\n" +
            "4. PC: open the platform-tools folder in PowerShell.\n" +
            "5. Run that command, typing .\\adb instead of adb.\n" +
            "6. Unplug. Leave USB debugging on.")
        section("WITHOUT PC (needs Wi-Fi connected)",
            "In Shizuku, use Wireless debugging: Pairing, then Start.")
        section("THEN", "Games tab > tap the status bar > Allow.\nAdd a game, tap it, press PLAY.")
        section("REMEMBER", "Start Shizuku again after every reboot.\nDeveloper options: tap Build number 7 times.")
    }

    private fun showSettings() {
        val pages = listOf<Triple<String, Int, () -> Unit>>(
            Triple("Theme", R.drawable.tile_theme, ::themePage),
            Triple("Design", R.drawable.tile_design, ::designPage),
            Triple("Animations", R.drawable.tile_motion, ::animationPage),
            Triple("FPS meter", R.drawable.tile_meter, ::meterPage),
            Triple("Crosshair", R.drawable.tile_cross, ::crosshairPage),
            Triple("Floating assistant", R.drawable.tile_bolt, ::floatingPage),
            Triple("Backup", R.drawable.tile_backup, ::backupPage),
            Triple("Maintenance", R.drawable.tile_tools, ::maintenancePage),
            Triple("About the author", R.drawable.tile_author, ::aboutPage),
            Triple("Terms", R.drawable.tile_terms, ::termsPage)
        )
        val open = pages.firstOrNull { it.first == settingsPage }
        if (open == null) {
            pages.chunked(2).forEach { pair ->
                val row = LinearLayout(this)
                pair.forEach { (name, icon, _) ->
                    val tile = column().apply {
                        gravity = Gravity.CENTER
                        background = box()
                        setPadding(8.dp(), 18.dp(), 8.dp(), 14.dp())
                        addView(ImageView(context).apply {
                            setImageResource(icon)
                            setColorFilter(cyan)
                        }, 36.dp(), 36.dp())
                        addView(label(name, 14f).apply {
                            gravity = Gravity.CENTER
                            setLines(2)
                        }, full(8))
                        pressable(this) {
                            settingsPage = name
                            showPage()
                        }
                    }
                    row.addView(tile, share())
                }
                page.addView(row, full(8))
            }
        } else {
            page.addView(button("‹  Settings") {
                settingsPage = ""
                showPage()
            }, full(10))
            page.addView(heading(open.first.uppercase()), full(12))
            open.third()
        }
    }

    private fun backupPage() {
        section("SAVE OR MOVE YOUR SETTINGS", "Export saves your app settings and per-game settings to the Downloads folder. Copy that file to another phone and import it there.")
        page.addView(button("Export to Downloads", true) {
            runCatching { Backup.export(this, prefs) }
                .onSuccess { message("SAVED", "Downloads/$it") }
                .onFailure { message("EXPORT FAILED", it.message ?: "Unknown error") }
        }, full(10))
        page.addView(button("Import a backup file") {
            val pick = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
            startActivityForResult(pick, 7)
        }, full(8))
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data
        if (requestCode != 7 || resultCode != RESULT_OK || uri == null) return
        message("IMPORT", "This replaces your current settings. Tip: use Reset all games first.", "Import") {
            runCatching { Backup.import(this, prefs, uri) }
                .onSuccess {
                    toast("Settings imported")
                    recreate()
                }
                .onFailure { message("IMPORT FAILED", it.message ?: "That file could not be read") }
        }
    }

    private fun themePage() {
        page.addView(heading("THEME"), full(16))
        val row = LinearLayout(this)
        listOf("Device", "Dark", "Light").forEachIndexed { i, name ->
            row.addView(button(name, prefs.getInt("theme", 0) == i) {
                prefs.edit().putInt("theme", i).apply()
                recreate()
            }, share())
        }
        page.addView(row, full(8))
    }

    private fun designPage() {
        page.addView(heading("DESIGN"), full(20))
        page.addView(choices(Style.all.map { it.name }, prefs.getInt("style", 0), 3) {
            prefs.edit().putInt("style", it).apply()
            root.post { recreate() }
        }, full(4))
        page.addView(button("Match the app icon to these colors") {
            message("APP ICON", "Changes the icon to the closest color. Your launcher may take a moment, and a home screen shortcut may need to be added again.", "Change icon") {
                AppIcon.match(this, Look.accent(prefs, true))
                toast("App icon updated")
            }
        }, full(16))
        page.addView(heading("TILE AND BUTTON SHAPE"), full(20))
        page.addView(choices(SHAPES, prefs.getInt("shape", 0), 3) {
            prefs.edit().putInt("shape", it).apply()
            root.post { recreate() }
        }, full(4))
        page.addView(heading("ACCENT COLOR"), full(20))
        page.addView(choices(listOf("Design") + OVERLAY_COLORS.map { it.first }, prefs.getInt("accent", 0), 3) {
            prefs.edit().putInt("accent", it).apply()
            root.post { recreate() }
        }, full(4))
    }

    private fun animationPage() {
        page.addView(heading("ANIMATION LEVEL"), full(12))
        page.addView(choices(ANIMATION_LEVELS, Motion.level(prefs), 3) {
            prefs.edit().putInt("motion", it).remove("calm").apply()
            root.post { recreate() }
        }, full(4))
        page.addView(label("Light stops the looping effects to save battery.", 12f, muted), full(4))
        page.addView(heading("LAUNCH EFFECT"), full(20))
        page.addView(choices(LAUNCH_EFFECTS, prefs.getInt("launchFx", 0), 2) {
            prefs.edit().putInt("launchFx", it).apply()
        }, full(4))
        page.addView(toggle("Glow burst when switching or applying", prefs.getBoolean("burst", true)) {
            prefs.edit().putBoolean("burst", it).apply()
        }, full(16))
    }

    private fun burst() {
        if (Motion.level(prefs) == 2 || !prefs.getBoolean("burst", true)) return
        val view = Burst(this, cyan, 0)
        root.addView(view)
        view.play(450) { root.removeView(view) }
    }

    private fun meterPage() {
        page.addView(heading("FPS METER"), full(20))
        val sample = label("", 14f)
        fun preview() = OverlayLook.meter(sample, prefs, 60)
        preview()
        page.addView(sample, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        setting("Size", "panel", 10, 28, 14) { preview() }
        setting("Opacity %", "meterOpacity", 20, 100, 90) { preview() }
        colorChoice("meterColor", 0) { preview() }

        page.addView(heading("DETAILS"), full(20))
        listOf("showCpu" to "CPU usage", "showGpu" to "GPU usage", "showTemp" to "Battery temperature").forEach { (key, name) ->
            page.addView(toggle(name, prefs.getBoolean(key, false)) {
                prefs.edit().putBoolean(key, it).apply()
            }, full(8))
        }
        page.addView(label("All off shows FPS only. CPU and GPU need Shizuku; some phones show n/a.", 12f, muted), full(8))
    }

    private fun crosshairPage() {
        page.addView(heading("CROSSHAIR"), full(20))
        page.addView(label("Turn it on per game. Some games forbid overlays, so check their rules.", 12f, muted), full(4))
        val cross = CrosshairView(this)
        val stage = FrameLayout(this).apply { background = box(Color.parseColor("#333844")) }
        stage.addView(cross)
        fun redraw() {
            val side = OverlayLook.crosshair(cross, prefs, this)
            cross.layoutParams = FrameLayout.LayoutParams(side, side, Gravity.CENTER)
            cross.alpha = prefs.getInt("crossOpacity", 80) / 100f
        }
        redraw()
        page.addView(stage, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 100.dp()))
        page.addView(choices(CROSSHAIR_SHAPES, prefs.getInt("crossShape", 1), 2) {
            prefs.edit().putInt("crossShape", it).apply()
            redraw()
        }, full(4))
        setting("Size", "crossSize", 12, 64, 28) { redraw() }
        setting("Thickness", "crossThick", 1, 8, 3) { redraw() }
        setting("Opacity % (80 max so taps pass through)", "crossOpacity", 20, 80, 80) { redraw() }
        setting("Move left / right", "crossX", -100, 100, 0) {}
        setting("Move up / down", "crossY", -100, 100, 0) {}
        colorChoice("crossColor", 1) { redraw() }
    }

    private fun floatingPage() {
        val stage = FrameLayout(this).apply { background = box(Color.parseColor("#333844")) }
        page.addView(stage, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 110.dp()).apply { topMargin = 12.dp() })
        fun redraw() {
            val side = Floating.bubblePixels(this, prefs)
            stage.removeAllViews()
            stage.addView(Floating.bubble(this, prefs), FrameLayout.LayoutParams(side, side, Gravity.CENTER))
        }
        redraw()
        page.addView(heading("OPEN IT WITH"), full(16))
        page.addView(choices(listOf("Floating button", "Sidebar"), prefs.getInt("assistantStyle", 0), 2) {
            prefs.edit().putInt("assistantStyle", it).apply()
        }, full(4))
        section("SIDEBAR", "A slim tab on the left edge. Tap it or swipe it to the right to open the panel. Drag it up or down to move it.")
        setting("Size", "bubbleSize", 36, 80, 48) { redraw() }
        setting("Opacity % (30 is the lowest)", "bubbleOpacity", 30, 100, 90) { redraw() }
        section("HOW TO USE", "Turn on the floating assistant inside a game's settings. While playing, tap the floating assistant to open its panel, or drag it to move it. Resolution and FPS limit changes need Apply, which restarts the game.")
    }

    private fun maintenancePage() {
        page.addView(heading("MAINTENANCE"), full(20))
        page.addView(button("Reset all games") {
            message("RESET ALL", "Restores resolution, FPS limit and preset for every game, and turns battery saver off. Your game list stays.", "Reset all") { resetAll() }
        }, full(6))
        page.addView(button("Setup walkthrough") { walkthrough() }, full(8))
        page.addView(button("Reset app to default") {
            message("RESET APP", "Erases your game list and app settings. Use Reset all games first, so no game keeps changed settings.", "Erase") {
                stopService(Intent(this, FpsService::class.java))
                Foreground.stopWatching()
                prefs.edit().clear().apply()
                recreate()
            }
        }, full(8))
    }

    private fun aboutPage() {
        section("ABOUT", "ScaleLauncher 1.0 Hotfix\nAuthor: Jed Bryan Fierro\nWorks offline. No root.")
        section("SIGNATURE", if (Official.signedByDeveloper(this)) "Official release." else "Test build: not signed with the release key.")
        page.addView(button("Message on Facebook") { openFacebook() }, full(12))
        section("CONTACT", "Facebook: Jed Bryan Fierro\nEmail: fierrojed24@gmail.com")
        section("SUPPORT THE AUTHOR", "If you like my work, consider sending me a message. I developed this app for free and it is not for sale, but donations are accepted and greatly appreciated.")
        page.addView(button("Send an email", true) {
            val mail = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:fierrojed24@gmail.com"))
            runCatching { startActivity(mail) }.onFailure { toast("No email app found") }
        }, full(12))
        page.addView(button("Copy email address") {
            getSystemService(ClipboardManager::class.java)
                .setPrimaryClip(ClipData.newPlainText("email", "fierrojed24@gmail.com"))
            toast("Email copied")
        }, full(8))
    }

    private fun termsPage() {
        section("TERMS", "THIS APP IS NOT FOR SALE.\nYou may share unmodified copies at no charge. You need permission from Jed Bryan Fierro, the author, before modifying it.")
        section("SUPPORT", "If you like this app, feel free to message us and give a donation to support the developers and to improve our service.")
        page.addView(button("Send a message on Facebook", true) { openFacebook() }, full(12))
        page.addView(button("Back") {
            settingsPage = ""
            showPage()
        }, full(8))
    }

    private fun openFacebook() {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(FACEBOOK_LINK))
        runCatching { startActivity(intent) }.onFailure { toast("No app can open Facebook") }
    }

    private fun setting(title: String, key: String, min: Int, max: Int, start: Int, changed: () -> Unit) {
        val now = prefs.getInt(key, start)
        val text = label("$title: $now", 13f, muted)
        page.addView(text, full(10))
        page.addView(slider(max - min, now - min) {
            prefs.edit().putInt(key, min + it).apply()
            text.text = "$title: ${min + it}"
            changed()
        }, full(2))
    }

    private fun colorChoice(key: String, start: Int, changed: () -> Unit) {
        page.addView(choices(OVERLAY_COLORS.map { it.first }, prefs.getInt(key, start), 3) {
            prefs.edit().putInt(key, it).apply()
            changed()
        }, full(6))
    }

    private fun toggle(title: String, on: Boolean, changed: (Boolean) -> Unit) = Switch(this).apply {
        text = title
        setTextColor(ink)
        isChecked = on
        setOnCheckedChangeListener { _, value ->
            changed(value)
            if (value) burst()
        }
    }

    private fun openShizuku() {
        val intent = packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api")
        if (intent == null) toast("Shizuku is not installed") else startActivity(intent)
    }

    /** One step at a time; reopen or tap Check again to move on. */
    private fun walkthrough() {
        if (!prefs.contains("path")) {
            choosePath()
            return
        }
        val installed = packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api") != null
        val running = Shizuku.pingBinder()
        val allowed = running && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        val overlay = Settings.canDrawOverlays(this)
        val done = listOf(installed, running, allowed, overlay)
        val names = listOf("Shizuku installed", "Shizuku running", "Access allowed", "Display over other apps (optional)")
        val step = done.indexOf(false)
        val list = names.indices.joinToString("\n") { (if (done[it]) "✅ " else "⬜ ") + names[it] }
        val help = listOf(
            "Install the Shizuku app, then check again.",
            if (prefs.getInt("path", 0) == 1) PC_STEPS else PHONE_STEPS,
            "Tap the button and choose Allow.",
            "Needed for the FPS meter and crosshair.",
            "You're ready. Add a game and press PLAY."
        )[if (step < 0) 4 else step]
        val content = column().apply { setPadding(18.dp(), 18.dp(), 18.dp(), 18.dp()) }
        content.addView(heading("SETUP"))
        content.addView(label(list, 15f), full(10))
        content.addView(label(help, 14f, muted), full(10))
        val dialog = sheet(content)
        if (step == 1) content.addView(button("Open Shizuku", true) { openShizuku() }, full(12))
        if (step == 2) content.addView(button("Allow access", true) { Shell.connect(true) }, full(12))
        if (step == 3) content.addView(button("Open permission", true) {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }, full(12))
        if (step >= 0) content.addView(button("Check again") { dialog.dismiss(); walkthrough() }, full(8))
        content.addView(button("Change path") { dialog.dismiss(); choosePath() }, full(8))
        content.addView(button("Close") { dialog.dismiss() }, full(8))
    }

    private fun choosePath() {
        val content = column().apply { setPadding(18.dp(), 18.dp(), 18.dp(), 18.dp()) }
        content.addView(heading("CHOOSE YOUR PATH"))
        content.addView(label("How will you start Shizuku?", 15f), full(10))
        val dialog = sheet(content)
        listOf("On this phone (Wi-Fi, Android 11+)", "With a PC (ADB)").forEachIndexed { i, name ->
            content.addView(button(name) {
                prefs.edit().putInt("path", i).apply()
                dialog.dismiss()
                walkthrough()
            }, full(12))
        }
        content.addView(button("Skip") { dialog.dismiss() }, full(8))
    }

    private fun resetAll() {
        stopService(Intent(this, FpsService::class.java))
        Foreground.stopWatching()
        val games = added()
        val commands = games.filter { tunable(apps[it]) }.flatMap { GameCommands.reset(it) } +
            listOf(GameCommands.batterySaverOff)
        fun clear() {
            val edit = prefs.edit().remove("saverByUs")
            games.forEach { pkg ->
                listOf("", "fps:", "preset:", "meter:", "cross:", "float:", "compiled:").forEach { edit.remove(it + pkg) }
            }
            edit.apply()
            showPage()
            toast("All games reset")
        }
        val service = Shell.service
        if (service == null) {
            message("NOT CONNECTED", "Copy the reset commands and run them in PowerShell.", "Copy commands") {
                copy(commands.joinToString("\n") { ".\\adb shell " + it.joinToString(" ") })
                clear()
            }
            return
        }
        thread {
            // Keep going if one game fails, for example because it was uninstalled.
            val failures = commands.count {
                runCatching { !service.run(it.toTypedArray()).startsWith("0") }.getOrDefault(true)
            }
            runOnUiThread {
                clear()
                if (failures > 0) message("RESET", "$failures command(s) failed. Uninstalled games or charging can cause this.")
            }
        }
    }

    private fun slider(steps: Int, start: Int, changed: (Int) -> Unit) = SeekBar(this).apply {
        this.max = steps
        progress = start
        setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar, value: Int, fromUser: Boolean) = changed(value)
            override fun onStartTrackingTouch(bar: SeekBar) {}
            override fun onStopTrackingTouch(bar: SeekBar) {}
        })
    }

    // Dialogs
    private fun sheet(content: View): Dialog {
        val dialog = Dialog(this)
        dialog.requestWindowFeature(1)
        dialog.setContentView(ScrollView(this).apply {
            background = box(bg, pink)
            addView(content)
        })
        dialog.show()
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout((resources.displayMetrics.widthPixels * 0.94).toInt(), LayoutParams.WRAP_CONTENT)
        }
        return dialog
    }

    private fun message(title: String, text: String, action: String? = null, run: () -> Unit = {}) {
        val content = column().apply { setPadding(18.dp(), 18.dp(), 18.dp(), 18.dp()) }
        content.addView(heading(title))
        content.addView(label(text, 15f), full(10))
        val dialog = sheet(content)
        if (action != null) content.addView(button(action, true) { dialog.dismiss(); run() }, full(14))
        content.addView(button("Close") { dialog.dismiss() }, full(8))
    }

    private fun added(): Set<String> = prefs.getStringSet("added", emptySet())!!.toSet()

    private fun pickGame() {
        val all = apps.values.filter { it.pkg !in added() }
            .sortedWith(compareBy<App> { !it.isGame }.thenBy { it.name.lowercase() })
        var shown = all
        val adapter = object : BaseAdapter() {
            override fun getCount() = shown.size
            override fun getItem(position: Int): Any = shown[position]
            override fun getItemId(position: Int) = position.toLong()
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val row = convertView as? LinearLayout ?: LinearLayout(this@MainActivity).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(8.dp(), 10.dp(), 8.dp(), 10.dp())
                    addView(ImageView(context), 48.dp(), 48.dp())
                    addView(label("", 16f).apply { setPadding(14.dp(), 0, 0, 0) })
                }
                val app = shown[position]
                (row.getChildAt(0) as ImageView).setImageDrawable(app.icon)
                (row.getChildAt(1) as TextView).text =
                    app.name + if (app.isGame) "" else "\n(not marked as game)"
                return row
            }
        }
        val search = EditText(this).apply {
            hint = "Search"
            setSingleLine()
            setTextColor(ink)
            setHintTextColor(muted)
        }
        val results = ListView(this)
        results.adapter = adapter
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                shown = all.filter { it.name.contains(s?.toString().orEmpty().trim(), ignoreCase = true) }
                adapter.notifyDataSetChanged()
            }
            override fun afterTextChanged(s: Editable?) {}
        })
        val content = column().apply {
            setPadding(12.dp(), 12.dp(), 12.dp(), 12.dp())
            addView(heading("ADD GAME"))
            addView(search, full(6))
            addView(results, LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, (resources.displayMetrics.heightPixels * 0.55).toInt()))
        }
        val dialog = sheet(content)
        results.setOnItemClickListener { _, _, position, _ ->
            prefs.edit().putStringSet("added", added() + shown[position].pkg).apply()
            dialog.dismiss()
            showPage()
        }
    }

    private fun choices(names: List<String>, start: Int, perRow: Int, picked: (Int) -> Unit): LinearLayout {
        val group = column()
        var selected = start
        fun draw() {
            group.removeAllViews()
            names.indices.chunked(perRow).forEach { chunk ->
                val row = LinearLayout(this)
                chunk.forEach { i ->
                    row.addView(button(names[i], i == selected) {
                        selected = i
                        picked(i)
                        draw()
                    }, share())
                }
                group.addView(row, full(6))
            }
        }
        draw()
        return group
    }

    private fun showGame(app: App) {
        val pkg = app.pkg
        val min = GameCommands.minPercent
        var percent = prefs.getInt(pkg, 100).coerceIn(min, 100)
        var fps = prefs.getInt("fps:$pkg", 0)
        var preset = prefs.getInt("preset:$pkg", 0)

        val content = column().apply { setPadding(16.dp(), 16.dp(), 16.dp(), 16.dp()) }
        content.addView(label(app.name, 20f, cyan))
        val value = label("", 15f)
        fun update() { value.text = if (percent == 100) "Full resolution" else "$percent% resolution" }
        update()
        if (tunable(app)) {
            content.addView(heading("RESOLUTION"), full(14))
            content.addView(value)
            content.addView(slider((100 - min) / 5, (percent - min) / 5) {
                percent = min + it * 5
                update()
            }, full(6))
        } else content.addView(label(
            if (app.isGame) "Resolution and FPS limit need Android 12 or newer."
            else "This is not listed as a game, so resolution and FPS limit are unavailable.", 13f, muted), full(10))

        if (tunable(app) && GameCommands.fpsSupported) {
            val limits = listOf(0, 30, 60, 90, 120)
            content.addView(heading("FPS LIMIT"), full(14))
            content.addView(choices(listOf("Off", "30", "60", "90", "120"),
                limits.indexOf(fps).coerceAtLeast(0), 5) { fps = limits[it] })
        }

        content.addView(heading("PRESET"), full(14))
        val about = listOf(
            "No extra changes.",
            "Battery saver off, cached apps closed.",
            "Performance, plus optimizes the game once (can take a few minutes).",
            "Phone battery saver while the game is in front. It may not turn on while charging."
        )
        val note = label(about[preset], 12f, muted)
        content.addView(choices(PRESETS, preset, 2) {
            preset = it
            note.text = about[it]
        })
        content.addView(note, full(6))

        val meter = Switch(this).apply {
            text = "Live FPS meter"
            setTextColor(ink)
            isChecked = prefs.getBoolean("meter:$pkg", false)
        }
        content.addView(meter, full(14))
        val cross = toggle("Crosshair", prefs.getBoolean("cross:$pkg", false)) {}
        content.addView(cross, full(8))
        val favorite = toggle("★ Favorite", prefs.getBoolean("fav:$pkg", false)) {}
        content.addView(favorite, full(8))
        val floating = toggle("Floating assistant", prefs.getBoolean("float:$pkg", false)) {}
        content.addView(floating, full(8))

        fun save() {
            prefs.edit().putInt(pkg, percent).putInt("fps:$pkg", fps)
                .putInt("preset:$pkg", preset).putBoolean("meter:$pkg", meter.isChecked)
                .putBoolean("cross:$pkg", cross.isChecked).putBoolean("fav:$pkg", favorite.isChecked)
                .putBoolean("float:$pkg", floating.isChecked).apply()
            showPage()
        }
        val dialog = sheet(content)
        content.addView(button("▶ PLAY", true) { save(); dialog.dismiss(); play(app) }, full(16))
        content.addView(button("Save") { save(); dialog.dismiss() }, full(8))
        content.addView(button("Remove") { dialog.dismiss(); remove(pkg) }, full(8))
    }

    // Actions
    private fun play(app: App) {
        val pkg = app.pkg
        val preset = prefs.getInt("preset:$pkg", 0)
        val commands = mutableListOf<List<String>>()
        if (tunable(app)) commands += GameCommands.apply(pkg, prefs.getInt(pkg, 100), prefs.getInt("fps:$pkg", 0))
        if (preset == 1 || preset == 2) {
            commands += GameCommands.batterySaverOff
            commands += GameCommands.freeMemory
        }
        if (preset == 2 && !prefs.getBoolean("compiled:$pkg", false)) commands += GameCommands.compile(pkg)
        if (preset == 3) commands += GameCommands.batterySaverOn
        else if (preset == 0 && prefs.getBoolean("saverByUs", false)) commands += GameCommands.batterySaverOff

        // Nothing to change (for example a normal app): just open it, with any overlays.
        if (Shell.service == null && commands.isEmpty()) {
            val wanted = prefs.getBoolean("meter:$pkg", false) || prefs.getBoolean("cross:$pkg", false) ||
                Floating.enabled(prefs, pkg)
            if (!wanted || startOverlay(pkg)) open(pkg)
            return
        }
        if (Shell.service == null) {
            Shell.connect(false)
            message("NOT CONNECTED",
                "Tap the status bar to connect Shizuku. Or copy the commands, run them in PowerShell, then open the game.",
                "Copy PC commands") { copy(GameCommands.forPc(commands, pkg)) }
            return
        }
        val meter = prefs.getBoolean("meter:$pkg", false)
        val crosshair = prefs.getBoolean("cross:$pkg", false)
        val floating = Floating.enabled(prefs, pkg)
        val overlays = meter || crosshair || floating
        if (overlays) commands += listOf("appops", "set", packageName, "SYSTEM_ALERT_WINDOW", "allow")

        showLaunch(app)
        val started = System.currentTimeMillis()
        runShell(commands, pkg, { root.findViewWithTag<View>("launch")?.let { root.removeView(it) } }) {
            if (preset == 2) prefs.edit().putBoolean("compiled:$pkg", true).apply()
            if (preset == 3) {
                prefs.edit().putBoolean("saverByUs", true).apply()
                val saved = prefs
                Foreground.restoreSaverAfter(pkg) { saved.edit().remove("saverByUs").apply() }
            } else {
                Foreground.stopWatching()
                prefs.edit().remove("saverByUs").apply()
            }
            val wait = (900 - (System.currentTimeMillis() - started)).coerceAtLeast(0)
            root.postDelayed({
                val ready = if (overlays) startOverlay(pkg) else {
                    stopService(Intent(this, FpsService::class.java))
                    true
                }
                if (ready) {
                    prefs.edit().putLong("last:$pkg", System.currentTimeMillis())
                        .putInt("plays:$pkg", prefs.getInt("plays:$pkg", 0) + 1).apply()
                    open(pkg)
                }
                else root.findViewWithTag<View>("launch")?.let { root.removeView(it) }
            }, wait)
        }
    }

    private fun startOverlay(pkg: String): Boolean {
        if (!Settings.canDrawOverlays(this)) {
            toast("Allow \"display over other apps\", then press Play again")
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            return false
        }
        startForegroundService(Intent(this, FpsService::class.java).putExtra("pkg", pkg))
        return true
    }

    private fun showLaunch(app: App) {
        val icon = ImageView(this).apply { setImageDrawable(app.icon) }
        val cover = column().apply {
            tag = "launch"
            gravity = Gravity.CENTER
            isClickable = true
            setBackgroundColor(bg)
            addView(icon, 112.dp(), 112.dp())
            addView(label("APPLYING SETTINGS", 22f, cyan).apply {
                typeface = Typeface.MONOSPACE
                letterSpacing = 0.12f
                gravity = Gravity.CENTER
            }, full(24))
            addView(label(app.name + "\nvia ScaleLauncher", 14f, pink).apply { gravity = Gravity.CENTER }, full(8))
        }
        root.addView(cover)
        if (Motion.level(prefs) == 2) return
        cover.alpha = 0f
        cover.animate().alpha(1f).setDuration(180).start()
        val effect = prefs.getInt("launchFx", 0)
        if (effect <= 1) {
            val rings = Burst(this, cyan, effect)
            root.addView(rings)
            rings.play(850) { root.removeView(rings) }
        }
        if (effect != 3) {
            icon.scaleX = 0.4f
            icon.scaleY = 0.4f
            icon.animate().scaleX(1f).scaleY(1f).rotationBy(if (effect == 2) 360f else 0f).setDuration(700)
                .setInterpolator(DecelerateInterpolator()).start()
        }
    }

    /** Always removes the entry. A game's settings are restored when possible. */
    private fun remove(pkg: String) {
        val needsReset = tunable(apps[pkg]) && (prefs.getInt(pkg, 100) < 100 || prefs.getInt("fps:$pkg", 0) > 0)
        fun forget() {
            prefs.edit().putStringSet("added", added() - pkg).remove(pkg).remove("fps:$pkg")
                .remove("preset:$pkg").remove("meter:$pkg").remove("compiled:$pkg")
                .remove("cross:$pkg").remove("float:$pkg").remove("fav:$pkg").remove("last:$pkg").remove("plays:$pkg").apply()
            showPage()
        }
        val service = Shell.service
        if (needsReset && service == null) {
            message("NOT CONNECTED", "This game may still have changed settings. Connect Shizuku to restore them, or remove it anyway.",
                "Remove anyway") { forget() }
            return
        }
        if (needsReset && service != null) thread {
            GameCommands.reset(pkg).forEach { runCatching { service.run(it.toTypedArray()) } }
        }
        forget()
    }

    private fun runShell(commands: List<List<String>>, pkg: String, failed: () -> Unit, done: () -> Unit) {
        val service = Shell.service ?: return
        thread {
            val error = runCatching {
                // Close the game first so new settings apply when it starts again.
                for (command in listOf(listOf("am", "force-stop", pkg)) + commands) {
                    val result = service.run(command.toTypedArray())
                    val ok = result.substringBefore('\n') == "0" &&
                        "Exception" !in result && "not supported" !in result
                    // Optional extras must not stop the game from opening.
                    val optional = command[0] == "am" || command[1] == "power" || command[1] == "package"
                    check(ok || optional) {
                        command.joinToString(" ") + "\n" + result.substringAfter('\n').take(600)
                    }
                }
            }.exceptionOrNull()
            runOnUiThread {
                if (error == null) done()
                else {
                    failed()
                    message("COMMAND FAILED", error.message ?: "Unknown error")
                }
            }
        }
    }

    private fun open(pkg: String) {
        val intent = packageManager.getLaunchIntentForPackage(pkg)
        if (intent == null) toast("Cannot open this app") else startActivity(intent)
    }

    private fun copy(text: String) {
        getSystemService(ClipboardManager::class.java)
            .setPrimaryClip(ClipData.newPlainText("adb commands", text))
        toast("Copied")
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
}
