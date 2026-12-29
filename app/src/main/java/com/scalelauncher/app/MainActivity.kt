/*
 * ScaleLauncher, Copyright (c) 2026 Jed Bryan Fierro. All rights reserved.
 * Free to share unmodified. Not for sale. Ask the developer before modifying. See LICENSE.txt.
 */
package com.scalelauncher.app

import android.app.Activity
import com.scalelauncher.app.boost.Boost
import com.scalelauncher.app.boost.BoostService
import com.scalelauncher.app.boost.Change
import com.scalelauncher.app.boost.boostPage
import com.scalelauncher.app.boost.profileSheet
import android.app.ActivityManager
import android.app.usage.UsageStatsManager
import android.app.AppOpsManager
import android.app.usage.StorageStatsManager
import android.os.storage.StorageManager
import android.widget.HorizontalScrollView
import android.os.Process
import android.app.Dialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.content.res.ColorStateList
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
import android.view.WindowInsets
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

internal class App(val pkg: String, val name: String, val isGame: Boolean, val icon: Drawable)

private const val PC_STEPS = "Turn on USB debugging and connect the cable. In Shizuku, view the command " +
    "under \"Start by connecting to a computer\". Run it in PowerShell (not CMD) from the platform-tools " +
    "folder, typing .\\adb instead of adb."
private const val PHONE_STEPS = "With Wi-Fi connected, turn on Wireless debugging. In Shizuku tap Pairing, then Start."
private var appCache: Map<String, App> = emptyMap()
// Replace with the developer's exact profile link, for example https://www.facebook.com/your.username
private const val FACEBOOK_LINK = "https://www.facebook.com/qtfierro"
private val PRESETS = listOf("Standard", "Performance", "Max", "Battery saver")

class MainActivity : Activity() {
    internal val prefs by lazy { getSharedPreferences("games", MODE_PRIVATE) }
    internal var apps: Map<String, App> = emptyMap()
    private var tab = 0
    private var settingsPage = ""
    private lateinit var root: FrameLayout
    internal lateinit var page: LinearLayout
    private var status: TextView? = null
    private var librarySelectedPkg: String = ""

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
    internal val card get() = tone(1)
    internal val ink get() = tone(2)
    internal val muted get() = tone(3)
    internal val cyan get() = Look.accent(prefs, dark)
    internal val pink get() = Look.second(prefs, dark)
    private val calm get() = Motion.level(prefs) == 2
    private val face get() = if (style.mono) Typeface.MONOSPACE else Typeface.SANS_SERIF

    internal fun Int.dp() = (this * resources.displayMetrics.density).toInt()

    internal fun box(fill: Int = card, line: Int = cyan) =
        Look.box(prefs, resources.displayMetrics.density, fill, line)

    internal fun label(value: String, size: Float, color: Int = ink) = TextView(this).apply {
        text = value
        // Keep small metadata readable and lift muted text toward the active text color.
        textSize = maxOf(size, 11f)
        setTextColor(if (color == muted) Look.mix(color, ink, 0.24f) else color)
        includeFontPadding = true
    }

    internal fun heading(value: String) = label(value, 13f, pink).apply {
        typeface = face
        letterSpacing = 0.15f
    }

    internal fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

    internal fun full(top: Int = 10) = LinearLayout.LayoutParams(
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

    internal fun button(value: String, active: Boolean = false, action: () -> Unit) =
        label(value, 14f, if (active) bg else ink).apply {
            gravity = Gravity.CENTER
            typeface = Typeface.DEFAULT_BOLD
            setPadding(8.dp(), 14.dp(), 8.dp(), 14.dp())
            background = box(if (active) cyan else card, if (active) cyan else pink)
            elevation = 3.dp().toFloat()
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
        Shell.init(this)
        // Finish any restore that a crash or a kill interrupted.
        if (Boost.prefs(this).getBoolean("monitor", false) || Boost.engine(this).pending().any { it.owner != Change.MANUAL }) {
            BoostService.check(this)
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
        if (Shell.service != null) Boost.worker.execute { Boost.grantSecureSettings(applicationContext) }
        if (apps.isNotEmpty()) { showPage(); loadApps() }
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
                if (changed && tab <= 1) showPage()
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
            tabs.addView(button("Menu", tab == 0) { open(0) }, share())
            val core = CoreButton(this, { cyan }, { card }, Motion.level(prefs) == 0 && prefs.getBoolean("glowUi", true))
            core.tag = "coreLogo"
            core.contentDescription = "Game Library"
            pressable(core) { open(1) }
            tabs.addView(core, 84.dp(), 84.dp())
            tabs.addView(button("Settings", tab == 2) { open(2) }, share())
        }
        drawTabs()
        val body = column().apply {
            val pageScroll = ScrollView(context).apply {
                isVerticalScrollBarEnabled = true
                scrollBarStyle = View.SCROLLBARS_INSIDE_INSET
                addView(page)
            }
            addView(pageScroll, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
            addView(label("⌄  SCROLL TO EXPLORE", 10f, muted).apply { gravity = Gravity.CENTER; alpha = 0.75f }, full(0))
            addView(tabs)
        }
        root = FrameLayout(this).apply {
            fitsSystemWindows = false
            setBackgroundColor(bg)
            addView(body)
        }
        root.setOnApplyWindowInsetsListener { _, insets ->
            val statusBarResource = resources.getIdentifier("status_bar_height", "dimen", "android")
            val statusBarHeight = if (statusBarResource > 0) resources.getDimensionPixelSize(statusBarResource) else 0
            val systemTop = if (Build.VERSION.SDK_INT >= 30) {
                insets.getInsetsIgnoringVisibility(WindowInsets.Type.statusBars() or WindowInsets.Type.displayCutout()).top
            } else {
                @Suppress("DEPRECATION") insets.systemWindowInsetTop
            }
            val cutoutTop = if (Build.VERSION.SDK_INT >= 28) root.rootWindowInsets?.displayCutout?.safeInsetTop ?: 0 else 0
            val topInset = maxOf(systemTop, statusBarHeight, cutoutTop)
            page.setPadding(16.dp(), maxOf(16.dp(), topInset + 8.dp()), 16.dp(), 16.dp())
            insets
        }
        setContentView(root)
        root.requestApplyInsets()
        applyImmersiveMode()
    }

    @Suppress("DEPRECATION")
    private fun applyImmersiveMode() {
        window.decorView.systemUiVisibility = (
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                View.SYSTEM_UI_FLAG_FULLSCREEN or
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            )
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) applyImmersiveMode()
    }

    internal fun showPage() {
        root.findViewWithTag<View>("coreLogo")?.invalidate()
        page.removeAllViews()
        status = null
        val hero = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = box(Look.mix(card, cyan, 0.10f), cyan)
            setPadding(16.dp(), 14.dp(), 16.dp(), 14.dp())
        }
        hero.addView(ImageView(this).apply {
            setImageResource(R.drawable.icon_fg)
            setColorFilter(cyan)
        }, 50.dp(), 50.dp())
        val heroText = column().apply {
            val libraryHeader = tab == 1
            addView(label(if (libraryHeader) "GAME LIBRARY" else "SCALE LAUNCHER", 19f, cyan).apply {
                typeface = Typeface.create(face, Typeface.BOLD)
                letterSpacing = 0.08f
            })
            addView(label(if (libraryHeader) "YOUR GAMES  ·  2.4.0" else "GAMING PERFORMANCE SUITE  ·  2.4.0", 11f, muted).apply { letterSpacing = 0.12f })
        }
        hero.addView(heroText, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = 12.dp() })
        page.addView(hero, full(2))
        when (tab) {
            0 -> showGames()
            1 -> showGameLibrary()
            else -> showSettings()
        }
        for (i in 1 until page.childCount) appear(page.getChildAt(i), i)
    }

    private fun showStatus() {
        val connected = Shell.service != null
        if (connected && !prefs.getBoolean("everConnected", false))
            prefs.edit().putBoolean("everConnected", true).apply()
        status?.text = if (connected) "● ONLINE  ${Shell.source} connected" else "○ OFFLINE  Tap to connect"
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
        val summary = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun summaryCard(title: String, value: String, detail: String): View = column().apply {
            background = box(Look.mix(card, cyan, 0.07f), Look.mix(cyan, card, 0.35f))
            elevation = 3.dp().toFloat()
            setPadding(12.dp(), 12.dp(), 12.dp(), 12.dp())
            addView(label(title.uppercase(), 9f, muted).apply { letterSpacing = 0.08f })
            addView(label(value, 21f, cyan).apply { typeface = Typeface.DEFAULT_BOLD }, full(4))
            addView(label(detail, 10f, muted), full(2))
        }
        summary.addView(summaryCard("Library", apps.values.count { it.isGame && it.pkg !in (prefs.getStringSet("hiddenGames", emptySet()) ?: emptySet()) }.toString(), "Detected games"), share())
        summary.addView(summaryCard("Detected", apps.values.count { it.isGame }.toString(), "Game apps"), share())
        summary.addView(summaryCard("Access", if (Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) "READY" else "SETUP", "Shizuku"), share())
        page.addView(summary, full(10))
        if (prefs.getBoolean("everConnected", false) && !Shizuku.pingBinder()) {
            section("SHIZUKU STOPPED", "This normally happens after a reboot. With a PC, run the Shizuku command again in PowerShell. Without one, open Shizuku and tap Start (Wi-Fi needed).")
            page.addView(button("Open Shizuku") { openShizuku() }, full(8))
        }
        page.addView(button("＋ ADD APP") { pickGame() }, full(12))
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
            val message = if (apps.isEmpty()) "Loading apps..." else "No apps yet. Tap ADD APP."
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
                elevation = 4.dp().toFloat()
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

    /** A three-position carousel whose scale/opacity follows the user's finger continuously. */
    private fun showGameLibrary() {
        page.addView(label("Swipe left or right to browse your games.", 12f, muted), full(4))
        val hiddenGames = prefs.getStringSet("hiddenGames", emptySet())!!.toSet()
        val games = apps.values.filter { it.isGame && it.pkg !in hiddenGames }.sortedBy { it.name.lowercase() }
        if (games.isEmpty()) {
            section("NO GAMES DETECTED", "Installed games with Android game classification will appear here automatically.")
            page.addView(button("OPEN MENU") { tab = 0; showPage() }, full(8))
            return
        }
        if (games.none { it.pkg == librarySelectedPkg }) librarySelectedPkg = games.first().pkg
        var selectedIndex = games.indexOfFirst { it.pkg == librarySelectedPkg }.coerceAtLeast(0)

        val carousel = FrameLayout(this).apply {
            isClickable = true
            isFocusable = true
            clipChildren = false
            clipToPadding = false
            background = box(Look.mix(card, cyan, 0.08f), cyan)
            setPadding(4.dp(), 8.dp(), 4.dp(), 8.dp())
        }
        val artwork = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            alpha = 0.09f
            setImageDrawable(games[selectedIndex].icon)
        }
        carousel.addView(artwork, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        val row = LinearLayout(this).apply { gravity = Gravity.CENTER; orientation = LinearLayout.HORIZONTAL; isClickable = false }
        val previous = ImageView(this).apply {
            isClickable = false
            scaleType = ImageView.ScaleType.FIT_CENTER
            alpha = 0.30f
            setPadding(4.dp(), 4.dp(), 4.dp(), 4.dp())
        }
        val centerIcon = ImageView(this).apply {
            isClickable = false
            scaleType = ImageView.ScaleType.FIT_CENTER
            setImageDrawable(games[selectedIndex].icon)
        }
        val centerName = label(games[selectedIndex].name, 15f, ink).apply {
            isClickable = false
            gravity = Gravity.CENTER
            typeface = Typeface.DEFAULT_BOLD
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        val selectedTile = column().apply {
            isClickable = false
            gravity = Gravity.CENTER
            background = box(Look.mix(cyan, bg, 0.80f), cyan)
            setPadding(12.dp(), 10.dp(), 12.dp(), 10.dp())
            addView(centerIcon, 94.dp(), 94.dp())
            addView(centerName, full(6))
        }
        val next = ImageView(this).apply {
            isClickable = false
            scaleType = ImageView.ScaleType.FIT_CENTER
            alpha = 0.30f
            setPadding(4.dp(), 4.dp(), 4.dp(), 4.dp())
        }
        val fontScale = resources.configuration.fontScale.coerceIn(1f, 1.6f)
        val selectedCardHeight = maxOf(158.dp(), (170f * fontScale).toInt().dp())
        row.addView(previous, LinearLayout.LayoutParams(52.dp(), 84.dp()))
        row.addView(selectedTile, LinearLayout.LayoutParams(0, selectedCardHeight, 1f))
        row.addView(next, LinearLayout.LayoutParams(52.dp(), 84.dp()))
        carousel.addView(row, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        val counter = label("", 11f, cyan).apply { gravity = Gravity.CENTER }
        val details = column()
        fun updateNeighborImages() {
            previous.setImageDrawable(if (selectedIndex > 0) games[selectedIndex - 1].icon else null)
            next.setImageDrawable(if (selectedIndex < games.lastIndex) games[selectedIndex + 1].icon else null)
            previous.alpha = if (selectedIndex > 0) 0.30f else 0.08f
            next.alpha = if (selectedIndex < games.lastIndex) 0.30f else 0.08f
            centerIcon.setImageDrawable(games[selectedIndex].icon)
            centerName.text = games[selectedIndex].name
            artwork.setImageDrawable(games[selectedIndex].icon)
            counter.text = "${selectedIndex + 1} / ${games.size} GAMES"
        }
        fun renderDetails() {
            details.removeAllViews()
            val selected = games[selectedIndex]
            val packageInfo = runCatching { packageManager.getPackageInfo(selected.pkg, 0) }.getOrNull()
            val playtime = gameUsageTime(selected.pkg)
            val size = gameStorageSize(selected.pkg)
            details.addView(button("▶ PLAY NOW", true) { play(selected) }, full(8))
            details.addView(column().apply {
                background = box()
                setPadding(14.dp(), 12.dp(), 14.dp(), 12.dp())
                addView(label(selected.name.uppercase(), 15f, cyan).apply { typeface = Typeface.DEFAULT_BOLD })
                addView(label("${if (selected.isGame) "GAME" else "APP"} CATEGORY", 12f, muted), full(3))
            }, full(6))
            fun detailLine(name: String, value: String) {
                val block = column().apply {
                    background = box()
                    setPadding(12.dp(), 8.dp(), 12.dp(), 8.dp())
                    addView(label(name, 11f, cyan))
                    addView(label(value, 14f, ink), full(2))
                }
                details.addView(block, full(6))
            }
            detailLine("PACKAGE", selected.pkg)
            detailLine("VERSION", packageInfo?.versionName ?: "Unavailable")
            detailLine("PLAYTIME · LAST 30 DAYS", playtime)
            detailLine("APP STORAGE", size)
            details.addView(button("OPEN GAME SETTINGS") { showGame(selected) }, full(8))
            details.addView(button("INTERNET SPEED TEST") { showInternetSpeedTest() }, full(8))
            if (!hasUsageAccess()) {
                details.addView(label("Playtime and storage details require Android Usage Access. Android may report app storage differently from downloaded game data or OBB files.", 12f, muted), full(8))
                details.addView(button("GRANT USAGE ACCESS") {
                    runCatching { startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }
                        .onFailure { toast("Usage Access settings are unavailable on this device") }
                }, full(8))
            } else {
                details.addView(label("Usage Access is enabled. Playtime and app storage details are available.", 12f, muted), full(8))
            }
        }
        updateNeighborImages()
        page.addView(carousel, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, maxOf(190.dp(), (190f * fontScale).toInt().dp())).apply { topMargin = 10.dp() })
        page.addView(counter, full(5))

        var downX = 0f
        var dragging = false
        fun resetTransforms() {
            row.animate().cancel()
            row.translationX = 0f
            selectedTile.animate().cancel()
            previous.animate().cancel()
            next.animate().cancel()
            selectedTile.scaleX = 1f; selectedTile.scaleY = 1f; selectedTile.alpha = 1f
            previous.scaleX = 0.72f; previous.scaleY = 0.72f
            next.scaleX = 0.72f; next.scaleY = 0.72f
        }
        fun settleTo(index: Int, direction: Int) {
            if (index !in games.indices || index == selectedIndex) {
                resetTransforms()
                return
            }
            val shift = direction * (carousel.width * 0.34f)
            row.animate().translationX(shift).setDuration(270).setInterpolator(DecelerateInterpolator(1.5f)).withEndAction {
                selectedIndex = index
                librarySelectedPkg = games[index].pkg
                updateNeighborImages()
                renderDetails()
                row.translationX = 0f
                selectedTile.scaleX = 0.82f; selectedTile.scaleY = 0.82f; selectedTile.alpha = 0.55f
                previous.scaleX = 0.72f; previous.scaleY = 0.72f
                next.scaleX = 0.72f; next.scaleY = 0.72f
                selectedTile.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(260).setInterpolator(DecelerateInterpolator(1.5f)).start()
                previous.animate().scaleX(0.72f).scaleY(0.72f).alpha(if (selectedIndex > 0) 0.30f else 0.08f).setDuration(260).setInterpolator(DecelerateInterpolator(1.5f)).start()
                next.animate().scaleX(0.72f).scaleY(0.72f).alpha(if (selectedIndex < games.lastIndex) 0.30f else 0.08f).setDuration(260).setInterpolator(DecelerateInterpolator(1.5f)).start()
            }.start()
        }
        carousel.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    carousel.parent?.requestDisallowInterceptTouchEvent(true)
                    row.animate().cancel(); selectedTile.animate().cancel(); previous.animate().cancel(); next.animate().cancel()
                    downX = event.x
                    dragging = true
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (dragging) {
                        carousel.parent?.requestDisallowInterceptTouchEvent(true)
                        val delta = (event.x - downX).coerceIn(-carousel.width * 0.88f, carousel.width * 0.88f)
                        val progress = (kotlin.math.abs(delta) / (carousel.width * 0.62f)).coerceIn(0f, 1f)
                        val towardNext = delta < 0
                        row.translationX = delta * 0.58f
                        val centerScale = 1f - 0.28f * progress
                        selectedTile.scaleX = centerScale; selectedTile.scaleY = centerScale
                        selectedTile.alpha = 1f - 0.28f * progress
                        val neighbor = if (towardNext) next else previous
                        neighbor.scaleX = 0.68f + 0.40f * progress
                        neighbor.scaleY = 0.68f + 0.40f * progress
                        neighbor.alpha = 0.30f + 0.70f * progress
                        val other = if (towardNext) previous else next
                        other.scaleX = 0.72f; other.scaleY = 0.72f
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    carousel.parent?.requestDisallowInterceptTouchEvent(false)
                    if (dragging) {
                        val delta = event.x - downX
                        dragging = false
                        if (kotlin.math.abs(delta) > 42.dp()) {
                            val direction = if (delta < 0) -1 else 1
                            settleTo(if (direction < 0) selectedIndex + 1 else selectedIndex - 1, direction)
                        } else {
                            resetTransforms()
                        }
                    }
                    true
                }
                MotionEvent.ACTION_CANCEL -> { carousel.parent?.requestDisallowInterceptTouchEvent(false); dragging = false; resetTransforms(); true }
                else -> true
            }
        }
        renderDetails()
        page.addView(details, full(2))

    }

    private fun hasUsageAccess(): Boolean = runCatching {
        val ops = getSystemService(AppOpsManager::class.java)
        val mode = if (Build.VERSION.SDK_INT >= 29) {
            ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), packageName)
        } else {
            @Suppress("DEPRECATION") ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), packageName)
        }
        mode == AppOpsManager.MODE_ALLOWED
    }.getOrDefault(false)

    private fun gameUsageTime(pkg: String): String {
        return runCatching {
            val usage = getSystemService(UsageStatsManager::class.java)
            val end = System.currentTimeMillis()
            val stats = usage.queryAndAggregateUsageStats(end - 30L * 24 * 60 * 60 * 1000, end)
            val millis = stats[pkg]?.totalTimeInForeground ?: return "No usage data / permission needed"
            val minutes = millis / 60000
            "${minutes / 60} h ${minutes % 60} min"
        }.getOrDefault(if (hasUsageAccess()) "No usage data available" else "Grant Usage Access")
    }

    private fun gameStorageSize(pkg: String): String {
        return runCatching {
            val storage = getSystemService(StorageStatsManager::class.java)
            val stats = storage.queryStatsForPackage(StorageManager.UUID_DEFAULT, pkg, Process.myUserHandle())
            val bytes = stats.appBytes + stats.dataBytes + stats.cacheBytes
            String.format(java.util.Locale.getDefault(), "%.1f MB", bytes / (1024.0 * 1024.0))
        }.getOrDefault(if (hasUsageAccess()) "Unavailable on this device" else "Grant Usage Access")
    }

    private fun deviceInfoPage() {
        page.addView(heading("DEVICE & GAMING DIAGNOSTICS"), full(18))
        page.addView(label("Read-only hardware and graphics information. Values are reported by Android and may be unavailable on some devices.", 12f, muted), full(6))
        val chipset = DeviceDiagnostics.collect(this).firstOrNull { it.label == "Chipset / SoC" }?.value ?: "Unavailable"
        val family = when {
            chipset.contains("qualcomm", true) || chipset.contains("snapdragon", true) -> "SNAPDRAGON"
            chipset.contains("mediatek", true) || chipset.contains("mt", true) || chipset.contains("dimensity", true) -> "MEDIATEK"
            chipset.contains("exynos", true) -> "EXYNOS"
            chipset.contains("tensor", true) -> "GOOGLE TENSOR"
            chipset.contains("unisoc", true) -> "UNISOC"
            else -> "SYSTEM ON CHIP"
        }
        val mark = when (family) {
            "SNAPDRAGON" -> "Q"
            "MEDIATEK" -> "MTK"
            "EXYNOS" -> "E"
            "GOOGLE TENSOR" -> "G"
            "UNISOC" -> "U"
            else -> "SoC"
        }
        val chipsetCard = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = box(Look.mix(card, cyan, 0.08f), cyan)
            setPadding(12.dp(), 10.dp(), 12.dp(), 10.dp())
        }
        chipsetCard.addView(label(mark, 19f, bg).apply {
            gravity = Gravity.CENTER
            typeface = Typeface.DEFAULT_BOLD
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(cyan)
            }
        }, 48.dp(), 48.dp())
        val chipsetText = column().apply {
            addView(label(family, 12f, cyan).apply { typeface = Typeface.DEFAULT_BOLD; letterSpacing = 0.12f })
            addView(label(chipset, 16f, ink).apply { typeface = Typeface.DEFAULT_BOLD }, full(3))
        }
        chipsetCard.addView(chipsetText, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = 12.dp() })
        page.addView(chipsetCard, full(10))
        DeviceDiagnostics.collect(this).forEach { item ->
            val row = column().apply {
                background = box()
                setPadding(12.dp(), 10.dp(), 12.dp(), 10.dp())
                addView(label(item.label.uppercase(), 10f, cyan))
                addView(label(item.value, 14f), full(3))
            }
            page.addView(row, full(7))
        }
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
        section("THEN", "Menu tab > tap the status bar > Allow.\nAdd an app, open its settings, then press PLAY.")
        section("REMEMBER", "Start Shizuku again after every reboot.\nDeveloper options: tap Build number 7 times.")
    }

    private fun showSettings() {
        val pages = listOf<Triple<String, Int, () -> Unit>>(
            Triple("Game boost", R.drawable.tile_bolt, ::boostPage),
            Triple("Theme", R.drawable.tile_theme, ::themePage),
            Triple("Design", R.drawable.tile_design, ::designPage),
            Triple("Animations", R.drawable.tile_motion, ::animationPage),
            Triple("FPS meter", R.drawable.tile_meter, ::meterPage),
            Triple("Crosshair", R.drawable.tile_cross, ::crosshairPage),
            Triple("Floating assistant", R.drawable.tile_bolt, ::floatingPage),
            Triple("Backup", R.drawable.tile_backup, ::backupPage),
            Triple("Device Information", R.drawable.tile_tools, ::deviceInfoPage),
            Triple("Guide and Setup", R.drawable.tile_terms, ::showGuide),
            Triple("Maintenance", R.drawable.tile_tools, ::maintenancePage),
            Triple("About the developer", R.drawable.tile_author, ::aboutPage),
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
                        elevation = 4.dp().toFloat()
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
            open.third()
            page.addView(button("‹  BACK TO SETTINGS") {
                settingsPage = ""
                showPage()
            }, full(22))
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
        if (requestCode == 4102 && resultCode == RESULT_OK && uri != null) {
            runCatching {
                contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                prefs.edit().putString("crossImageUri", uri.toString()).apply()
                toast("Custom crosshair imported")
                showPage()
            }.onFailure { toast("Could not import this image") }
            return
        }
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
        page.addView(toggle("Liquid glow effects in the UI", prefs.getBoolean("glowUi", true)) {
            prefs.edit().putBoolean("glowUi", it).apply(); root.post { recreate() }
        }, full(8))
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
        page.addView(heading("FONT STYLE"), full(18))
        page.addView(choices(listOf("Mono", "Condensed", "Serif", "Sans"), prefs.getInt("meterFont", 0).coerceIn(0, 3), 2) {
            prefs.edit().putInt("meterFont", it).apply(); preview()
        }, full(4))
        page.addView(heading("METER DESIGN"), full(18))
        page.addView(choices(listOf("Neon", "Minimal", "Solid", "HUD Outline"), prefs.getInt("meterStyle", 0).coerceIn(0, 3), 2) {
            prefs.edit().putInt("meterStyle", it).apply(); preview()
        }, full(4))

        page.addView(heading("DETAILS"), full(20))
        listOf(
            "showCpu" to "CPU usage", "showGpu" to "GPU usage", "showTemp" to "Battery temperature",
            "showMs" to "Frame time (ms/frame)"
        ).forEach { (key, name) ->
            page.addView(toggle(name, prefs.getBoolean(key, false)) {
                prefs.edit().putBoolean(key, it).apply(); preview()
            }, full(8))
        }
        page.addView(toggle("Ping monitor", prefs.getBoolean("pingMonitor", false)) { prefs.edit().putBoolean("pingMonitor", it).apply() }, full(8))
        page.addView(label("Ping checks internet latency every few seconds while the overlay is active. It displays n/a when offline. CPU/GPU readings depend on device access and Shizuku support.", 12f, muted), full(8))
    }

    private fun showInternetSpeedTest() {
        val content = column().apply { setPadding(18.dp(), 18.dp(), 18.dp(), 18.dp()) }
        content.addView(heading("INTERNET SPEED TEST"))
        content.addView(label("Measures your connection using Cloudflare's public speed-test service. Results depend on network conditions and server distance.", 12f, muted), full(8))
        val progress = android.widget.ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            isIndeterminate = false
            max = 100
            progress = 0
            progressTintList = android.content.res.ColorStateList.valueOf(cyan)
            progressBackgroundTintList = android.content.res.ColorStateList.valueOf(Look.mix(card, cyan, 0.18f))
        }
        val progressCaption = label("READY", 11f, muted).apply { gravity = Gravity.CENTER }
        content.addView(progressCaption, full(10))
        content.addView(progress, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 8.dp()).apply { topMargin = 5.dp(); bottomMargin = 10.dp() })
        val ping = label("PING     -- ms", 15f, cyan)
        val down = label("DOWNLOAD     -- Mbps", 15f, cyan)
        val up = label("UPLOAD     -- Mbps", 15f, cyan)
        val jitter = label("JITTER     -- ms", 15f, cyan)
        listOf(ping, down, up, jitter).forEach { it.setPadding(12.dp(), 12.dp(), 12.dp(), 12.dp()); it.background = box(); content.addView(it, full(6)) }
        val state = label("Ready to test", 12f, muted)
        content.addView(state, full(8))
        val dialog = sheet(content)
        var running = false
        content.addView(button("START TEST", true) {
            if (running) return@button
            running = true
            state.text = "Testing connection… keep this window open."
            progress.isIndeterminate = true
            progressCaption.text = "TEST IN PROGRESS"
            listOf(ping, down, up, jitter).forEach { it.setTextColor(muted); it.text = it.text.toString().substringBefore("     ") + "     Testing…" }
            thread {
                val result = NetworkProbe.test()
                runOnUiThread {
                    running = false
                    progress.isIndeterminate = false
                    progress.progress = 100
                    progressCaption.text = "TEST FINISHED"
                    fun quality(value: Double?, good: Double, fair: Double, reverse: Boolean = false): Int {
                        if (value == null) return muted
                        val score = if (reverse) if (value <= good) 3 else if (value <= fair) 2 else if (value <= fair * 2) 1 else 0
                            else if (value >= good) 3 else if (value >= fair) 2 else if (value >= fair / 2) 1 else 0
                        return when (score) { 3 -> Color.rgb(45, 210, 115); 2 -> Color.rgb(230, 205, 55); 1 -> Color.rgb(245, 145, 45); else -> Color.rgb(235, 65, 65) }
                    }
                    ping.text = "PING     ${result.pingMs?.let { "$it ms" } ?: "n/a"}"
                    ping.setTextColor(result.pingMs?.let { when { it <= 90L -> Color.rgb(65, 220, 130); it <= 198L -> Color.rgb(245, 200, 55); else -> Color.rgb(245, 75, 80) } } ?: muted)
                    down.text = "DOWNLOAD     ${result.downloadMbps?.let { String.format(java.util.Locale.US, "%.2f Mbps", it) } ?: "Failed"}"
                    down.setTextColor(cyan)
                    up.text = "UPLOAD     ${result.uploadMbps?.let { String.format(java.util.Locale.US, "%.2f Mbps", it) } ?: "Failed"}"
                    up.setTextColor(cyan)
                    jitter.text = "JITTER     ${result.jitterMs?.let { String.format(java.util.Locale.US, "%.1f ms", it) } ?: "n/a"}"
                    jitter.setTextColor(cyan)
                    state.text = if (result.downloadMbps == null && result.uploadMbps == null) "Test failed. Check your internet connection and try again." else "Test complete. Color indicates approximate connection quality."
                }
            }
        }, full(10))
        content.addView(button("BACK") { dialog.dismiss() }, full(6))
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
        page.addView(button("Import custom crosshair image") {
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("image/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
            runCatching { startActivityForResult(intent, 4102) }.onFailure { toast("Image picker unavailable") }
        }, full(12))
        page.addView(button("Remove imported image") {
            prefs.edit().remove("crossImageUri").apply()
            redraw()
        }, full(8))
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
        page.addView(heading("PANEL SHAPE"), full(16))
        page.addView(choices(listOf("Cut Corners", "Rounded", "Sharp", "Soft Rounded"), prefs.getInt("panelShape", 0).coerceIn(0, 3), 2) {
            prefs.edit().putInt("panelShape", it).apply()
        }, full(4))
        page.addView(heading("OPEN IT WITH"), full(16))
        page.addView(choices(listOf("Floating button", "Sidebar"), prefs.getInt("assistantStyle", 0), 2) {
            prefs.edit().putInt("assistantStyle", it).apply()
        }, full(4))
        section("SIDEBAR", "A slim tab on a screen edge. Tap it or swipe it inwards to open the panel. Drag it up or down to move it.")
        page.addView(toggle("Sidebar on the right edge", prefs.getBoolean("dockRight", false)) {
            prefs.edit().putBoolean("dockRight", it).apply()
        }, full(8))
        setting("Panel opacity %", "dockOpacity", 50, 100, 100) {}
        setting("Size", "bubbleSize", 36, 80, 48) { redraw() }
        setting("Opacity % (10 is the lowest)", "bubbleOpacity", 10, 100, 90) { redraw() }
        page.addView(heading("FLOATING WINDOW / SIDEBAR COLOR"), full(16))
        page.addView(choices(listOf("Theme accent") + OVERLAY_COLORS.map { it.first }, prefs.getInt("assistantColor", -1) + 1, 3) {
            prefs.edit().putInt("assistantColor", it - 1).apply()
            tintPageSliders(if (it == 0) cyan else Color.parseColor(OVERLAY_COLORS[it - 1].second))
            redraw()
        }, full(4))
        section("HOW TO USE", "Turn on the floating assistant inside a game's settings. While playing, tap the floating assistant to open its panel, or drag it to move it. Resolution changes need Apply, which restarts the game.")
    }

    private fun maintenancePage() {
        page.addView(heading("MAINTENANCE"), full(20))
        page.addView(button("Reset all games") {
            message("RESET ALL", "Restores resolution and presets for every game, and turns battery saver off. Your app list stays.", "Reset all") { resetAll() }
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
        section("ABOUT", "Scale Launcher 2.4.0\nDeveloper: Jed Bryan Fierro\nCore launcher features work offline. Internet speed testing requires a connection; Standard mode needs no root.")
        section("SIGNATURE", if (Official.signedByDeveloper(this)) "Official release." else "Test build: not signed with the release key.")
        section("CONTACT", "Email: fierrojed24@gmail.com")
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
        section("TERMS", "THIS APP IS NOT FOR SALE.\nYou may share unmodified copies at no charge. Ask the developer before modifying it.")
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

    private fun tintPageSliders(color: Int) {
        fun apply(view: View) {
            if (view is SeekBar) {
                view.progressTintList = ColorStateList.valueOf(color)
                view.thumbTintList = ColorStateList.valueOf(color)
            } else if (view is ViewGroup) {
                for (i in 0 until view.childCount) apply(view.getChildAt(i))
            }
        }
        apply(page)
    }

    private fun colorChoice(key: String, start: Int, changed: () -> Unit) {
        page.addView(choices(OVERLAY_COLORS.map { it.first }, prefs.getInt(key, start), 3) {
            prefs.edit().putInt(key, it).apply()
            tintPageSliders(Color.parseColor(OVERLAY_COLORS[it].second))
            changed()
        }, full(6))
    }

    internal fun toggle(title: String, on: Boolean, changed: (Boolean) -> Unit) = Switch(this).apply {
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
        BoostService.restoreAll(this)
        val games = added()
        val commands = games.filter { tunable(apps[it]) }.flatMap { GameCommands.reset(it) } +
            listOf(GameCommands.batterySaverOff)
        fun clear() {
            val edit = prefs.edit().remove("saverByUs")
            games.forEach { pkg ->
                listOf("", "preset:", "meter:", "cross:", "float:", "compiled:", "library:").forEach { edit.remove(it + pkg) }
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

    internal fun slider(steps: Int, start: Int, changed: (Int) -> Unit) = SeekBar(this).apply {
        val sliderColor = if (settingsPage == "FPS meter") {
            Color.parseColor(OVERLAY_COLORS[prefs.getInt("meterColor", 0).coerceIn(0, OVERLAY_COLORS.lastIndex)].second)
        } else cyan
        progressTintList = ColorStateList.valueOf(sliderColor)
        thumbTintList = ColorStateList.valueOf(sliderColor)
        this.max = steps
        progress = start
        setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar, value: Int, fromUser: Boolean) = changed(value)
            override fun onStartTrackingTouch(bar: SeekBar) {}
            override fun onStopTrackingTouch(bar: SeekBar) {}
        })
    }

    // Dialogs
    internal fun sheet(content: View): Dialog {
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

    internal fun message(title: String, text: String, action: String? = null, run: () -> Unit = {}) {
        val content = column().apply { setPadding(18.dp(), 18.dp(), 18.dp(), 18.dp()) }
        content.addView(heading(title))
        content.addView(label(text, 15f), full(10))
        val dialog = sheet(content)
        if (action != null) content.addView(button(action, true) { dialog.dismiss(); run() }, full(14))
        content.addView(button("Close") { dialog.dismiss() }, full(8))
    }

    internal fun added(): Set<String> {
        val saved = prefs.getStringSet("added", emptySet())!!.toSet()
        val installed = saved.filterTo(linkedSetOf()) { pkg ->
            runCatching { packageManager.getApplicationInfo(pkg, 0) }.isSuccess
        }
        if (installed != saved) prefs.edit().putStringSet("added", installed).apply()
        return installed
    }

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
            addView(heading("ADD APP"))
            addView(search, full(6))
            addView(results, LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, (resources.displayMetrics.heightPixels * 0.55).toInt()))
        }
        val dialog = sheet(content)
        results.setOnItemClickListener { _, _, position, _ ->
            prefs.edit().putStringSet("added", added() + shown[position].pkg)
                .putStringSet("hiddenGames", prefs.getStringSet("hiddenGames", emptySet())!!.toSet() - shown[position].pkg).apply()
            dialog.dismiss()
            showPage()
        }
    }

    internal fun choices(names: List<String>, start: Int, perRow: Int, picked: (Int) -> Unit): LinearLayout {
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
        val returnTab = tab
        val min = GameCommands.minPercent
        var percent = prefs.getInt(pkg, 100).coerceIn(min, 100)
        var preset = prefs.getInt("preset:$pkg", 0)

        val content = column().apply { setPadding(16.dp(), 16.dp(), 16.dp(), 16.dp()) }
        fun gateShizuku(view: View) {
            val enabled = Shell.service != null
            view.isEnabled = enabled
            view.alpha = if (enabled) 1f else 0.38f
            if (view is ViewGroup) for (i in 0 until view.childCount) gateShizuku(view.getChildAt(i))
        }
        content.addView(label(app.name, 20f, cyan))
        val value = label("", 15f)
        fun update() { value.text = if (percent == 100) "Full resolution" else "$percent% resolution" }
        update()
        if (tunable(app)) {
            if (Shell.service == null) content.addView(label("Advanced resolution controls require ADB or Shizuku. You can still launch this game in Standard mode.", 12f, muted), full(6))
            content.addView(heading("RESOLUTION"), full(14))
            content.addView(value)
            val resolutionSlider = slider((100 - min) / 5, (percent - min) / 5) {
                percent = min + it * 5
                update()
            }
            gateShizuku(resolutionSlider)
            content.addView(resolutionSlider, full(6))
        } else content.addView(label(
            if (app.isGame) "Resolution scaling needs Android 12 or newer."
            else "This app is not listed as a game, so resolution scaling is unavailable.", 13f, muted), full(10))


        content.addView(button("BOOST PROFILE (${Boost.selected(this, pkg).size} on)") { profileSheet(pkg, app.name) }, full(12))

        content.addView(heading("PRESET"), full(14))
        val about = listOf(
            "No extra changes.",
            "Battery saver off (requires ADB or Shizuku).",
            "Performance mode and one-time game optimization (requires ADB or Shizuku).",
            "Phone battery saver while the game is in front. It may not turn on while charging."
        )
        val note = label(about[preset], 12f, muted)
        val presetChoices = choices(PRESETS, preset, 2) {
            preset = it
            note.text = about[it]
        }
        gateShizuku(presetChoices)
        content.addView(presetChoices)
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
            prefs.edit().putInt(pkg, percent)
                .putInt("preset:$pkg", preset).putBoolean("meter:$pkg", meter.isChecked)
                .putBoolean("cross:$pkg", cross.isChecked).putBoolean("fav:$pkg", favorite.isChecked)
                .putBoolean("float:$pkg", floating.isChecked).apply()
            showPage()
        }
        val dialog = sheet(content)
        content.addView(button("▶ PLAY", true) { save(); dialog.dismiss(); play(app) }, full(16))
        content.addView(button("Save") { save(); dialog.dismiss() }, full(8))
        content.addView(button("Remove") { dialog.dismiss(); remove(pkg) }, full(8))
        content.addView(button("Back") { dialog.dismiss(); tab = returnTab; showPage() }, full(8))
    }

    // Actions
    private fun play(app: App) {
        val pkg = app.pkg
        val preset = prefs.getInt("preset:$pkg", 0)
        val commands = mutableListOf<List<String>>()
        if (tunable(app)) commands += GameCommands.apply(pkg, prefs.getInt(pkg, 100))
        // The saver change goes through the restore journal instead of being left behind.
        val extraTweaks = if (preset == 1 || preset == 2) setOf("saver_off") else emptySet()
        if (preset == 2 && !prefs.getBoolean("compiled:$pkg", false)) commands += GameCommands.compile(pkg)
        if (preset == 3) commands += GameCommands.batterySaverOn
        else if (preset == 0 && prefs.getBoolean("saverByUs", false)) commands += GameCommands.batterySaverOff

        // Standard mode always launches the selected app. Shizuku-only tuning is skipped
        // when the user has not connected or authorized Shizuku.
        if (Shell.service == null) {
            val wanted = prefs.getBoolean("meter:$pkg", false) || prefs.getBoolean("cross:$pkg", false) ||
                Floating.enabled(prefs, pkg)
            if (wanted && Settings.canDrawOverlays(this)) startOverlay(pkg)
            // Some boost settings work with Android permissions alone.
            if (Boost.selected(this, pkg).isNotEmpty()) {
                Boost.claim(this, pkg)
                Boost.worker.execute {
                    Boost.restoreOthers(applicationContext, pkg)
                    Boost.applyProfile(applicationContext, pkg)
                }
                BoostService.watch(this, pkg)
            }
            open(pkg)
            prefs.edit().putLong("last:$pkg", System.currentTimeMillis())
                .putInt("plays:$pkg", prefs.getInt("plays:$pkg", 0) + 1).apply()
            if (commands.isNotEmpty()) toast("Launched in Standard mode. Connect Shizuku to use advanced tuning.")
            else if (wanted && !Settings.canDrawOverlays(this)) toast("Game launched. Allow overlay permission to use floating tools.")
            return
        }
        val meter = prefs.getBoolean("meter:$pkg", false)
        val crosshair = prefs.getBoolean("cross:$pkg", false)
        val floating = Floating.enabled(prefs, pkg)
        val overlays = meter || crosshair || floating
        if (overlays) commands += listOf("appops", "set", packageName, "SYSTEM_ALERT_WINDOW", "allow")

        val boosted = Boost.selected(this, pkg).isNotEmpty() || extraTweaks.isNotEmpty()
        showLaunch(app)
        val started = System.currentTimeMillis()
        val boost = {
            Boost.worker.submit {
                // A previous game's changes are undone before this one's are applied.
                Boost.claim(applicationContext, pkg)
                Boost.restoreOthers(applicationContext, pkg)
                extraTweaks.forEach { Boost.apply(applicationContext, it, pkg) }
                Boost.applyProfile(applicationContext, pkg)
            }.get()
            Unit
        }
        runShell(commands, pkg, { root.findViewWithTag<View>("launch")?.let { root.removeView(it) } }, boost) {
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
                    if (boosted) BoostService.watch(this, pkg)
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
            addView(label(app.name + "\nvia Scale Launcher", 14f, pink).apply { gravity = Gravity.CENTER }, full(8))
        }
        root.addView(cover)
        if (Motion.level(prefs) == 2) return
        cover.alpha = 0f
        cover.animate().alpha(1f).setDuration(180).start()
        val effect = prefs.getInt("launchFx", 0)
        if (effect <= 2) {
            val rings = Burst(this, cyan, if (effect == 0) 2 else effect)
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
        val needsReset = tunable(apps[pkg]) && prefs.getInt(pkg, 100) < 100
        fun forget() {
            prefs.edit().putStringSet("added", added() - pkg)
                .putStringSet("hiddenGames", prefs.getStringSet("hiddenGames", emptySet())!!.toSet() + pkg)
                .remove(pkg).remove("library:$pkg")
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

    private fun runShell(commands: List<List<String>>, pkg: String, failed: () -> Unit, extra: () -> Unit, done: () -> Unit) {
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
                extra()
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

    internal fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
}
