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

private val PRESETS = listOf("Standard", "Performance", "Max", "Battery saver")

class MainActivity : Activity() {
    private val prefs by lazy { getSharedPreferences("games", MODE_PRIVATE) }
    private var apps: Map<String, App> = emptyMap()
    private var tab = 0
    private lateinit var root: FrameLayout
    private lateinit var page: LinearLayout
    private var status: TextView? = null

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
    private val bg get() = Color.parseColor(if (dark) "#07070F" else "#EEF1FA")
    private val card get() = Color.parseColor(if (dark) "#141426" else "#FFFFFF")
    private val ink get() = Color.parseColor(if (dark) "#F2F4FF" else "#14142B")
    private val muted get() = Color.parseColor(if (dark) "#9AA0C3" else "#565B7A")
    private val cyan get() = Color.parseColor(if (dark) "#00F5FF" else "#007C89")
    private val pink get() = Color.parseColor(if (dark) "#FF2BD6" else "#B8008F")

    private fun Int.dp() = (this * resources.displayMetrics.density).toInt()

    private fun box(fill: Int = card, line: Int = cyan) = GradientDrawable().apply {
        setColor(fill)
        cornerRadii = floatArrayOf(18f, 18f, 2f, 2f, 18f, 18f, 2f, 2f).map { it * resources.displayMetrics.density }.toFloatArray()
        setStroke(1.dp(), line)
    }

    private fun label(value: String, size: Float, color: Int = ink) = TextView(this).apply {
        text = value
        textSize = size
        setTextColor(color)
    }

    private fun heading(value: String) = label(value, 13f, pink).apply {
        typeface = Typeface.MONOSPACE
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
            if (scale != null) v.animate().scaleX(scale).scaleY(scale).setDuration(90).start()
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
        view.alpha = 0f
        view.translationY = 24.dp().toFloat()
        view.animate().alpha(1f).translationY(0f).setStartDelay(order * 35L)
            .setDuration(260).setInterpolator(DecelerateInterpolator()).start()
    }

    // Lifecycle
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tab = savedInstanceState?.getInt("tab") ?: 0
        buildScreen()
        Shell.onChange = { runOnUiThread { showStatus() } }
        Shizuku.addRequestPermissionResultListener(permissionResult)
        Shizuku.addBinderReceivedListenerSticky(binderReceived)
        loadApps()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt("tab", tab)
        super.onSaveInstanceState(outState)
    }

    override fun onResume() {
        super.onResume()
        root.findViewWithTag<View>("launch")?.let { root.removeView(it) }
        val shell = Shell.service
        if (shell != null && prefs.getBoolean("saverByUs", false)) {
            prefs.edit().remove("saverByUs").apply()
            thread { runCatching { shell.run(GameCommands.batterySaverOff.toTypedArray()) } }
        }
    }

    override fun onDestroy() {
        Shell.onChange = null
        Shizuku.removeBinderReceivedListener(binderReceived)
        Shizuku.removeRequestPermissionResultListener(permissionResult)
        super.onDestroy()
    }

    /** Loads names and icons once, off the main thread. */
    private fun loadApps() {
        thread {
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val found = packageManager.queryIntentActivities(intent, 0)
                .filter { it.activityInfo.packageName != packageName }
                .distinctBy { it.activityInfo.packageName }
                .map {
                    App(
                        it.activityInfo.packageName,
                        it.loadLabel(packageManager).toString(),
                        it.activityInfo.applicationInfo.category == ApplicationInfo.CATEGORY_GAME,
                        it.loadIcon(packageManager)
                    )
                }
                .associateBy { it.pkg }
            runOnUiThread {
                apps = found
                showPage()
            }
        }
    }

    // Screens
    private fun buildScreen() {
        window.statusBarColor = bg
        window.navigationBarColor = bg
        page = column().apply { setPadding(16.dp(), 16.dp(), 16.dp(), 16.dp()) }
        val tabs = LinearLayout(this).apply { setPadding(12.dp(), 8.dp(), 12.dp(), 10.dp()) }
        fun drawTabs() {
            tabs.removeAllViews()
            listOf("Games", "Guide", "Settings").forEachIndexed { i, name ->
                tabs.addView(button(name, tab == i) {
                    tab = i
                    drawTabs()
                    showPage()
                }, share())
            }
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
        val lightBars = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
            WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        window.insetsController?.setSystemBarsAppearance(if (dark) 0 else lightBars, lightBars)
    }

    private fun showPage() {
        page.removeAllViews()
        status = null
        page.addView(label("SCALE//LAUNCHER", 26f, cyan).apply {
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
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
        page.addView(button("＋ ADD GAME") { pickGame() }, full(12))
        val games = added().mapNotNull { apps[it] }.sortedBy { it.name.lowercase() }
        if (games.isEmpty()) {
            val message = if (apps.isEmpty()) "Loading apps..." else "No games yet. Tap ADD GAME."
            page.addView(label(message, 15f, muted), full(16))
            return
        }
        val grid = GridLayout(this).apply { columnCount = 2 }
        for (app in games) {
            val tile = column().apply {
                gravity = Gravity.CENTER_HORIZONTAL
                background = box()
                setPadding(10.dp(), 16.dp(), 10.dp(), 14.dp())
                addView(ImageView(context).apply { setImageDrawable(app.icon) }, 72.dp(), 72.dp())
                addView(label(app.name, 15f).apply {
                    gravity = Gravity.CENTER
                    setLines(2)
                }, full(8))
                val percent = prefs.getInt(app.pkg, 100)
                val preset = PRESETS[prefs.getInt("preset:${app.pkg}", 0)]
                addView(label("$percent% · $preset", 12f, cyan).apply { gravity = Gravity.CENTER }, full(4))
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

    private fun section(title: String, text: String) {
        page.addView(column().apply {
            background = box()
            setPadding(16.dp(), 14.dp(), 16.dp(), 14.dp())
            addView(heading(title))
            addView(label(text, 15f), full(6))
        }, full(12))
    }

    private fun showGuide() {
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
        page.addView(heading("THEME"), full(16))
        val row = LinearLayout(this)
        listOf("Device", "Dark", "Light").forEachIndexed { i, name ->
            row.addView(button(name, prefs.getInt("theme", 0) == i) {
                prefs.edit().putInt("theme", i).apply()
                recreate()
            }, share())
        }
        page.addView(row, full(8))
        page.addView(heading("FPS PANEL SIZE"), full(20))
        val sample = label("", 14f, cyan)
        fun preview(size: Int) {
            sample.textSize = size.toFloat()
            sample.text = "60 FPS"
        }
        val size = prefs.getInt("panel", 14)
        preview(size)
        page.addView(sample, full(8))
        page.addView(slider((28 - 10) / 2, (size - 10) / 2) {
            prefs.edit().putInt("panel", 10 + it * 2).apply()
            preview(10 + it * 2)
        }, full(8))
        section("ABOUT", "ScaleLauncher 0.3.2\nAuthor: Bryan Fierro\nWorks offline. No root.")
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
        content.addView(heading("RESOLUTION"), full(14))
        content.addView(value)
        content.addView(slider((100 - min) / 5, (percent - min) / 5) {
            percent = min + it * 5
            update()
        }, full(6))

        if (GameCommands.fpsSupported) {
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

        fun save() {
            prefs.edit().putInt(pkg, percent).putInt("fps:$pkg", fps)
                .putInt("preset:$pkg", preset).putBoolean("meter:$pkg", meter.isChecked).apply()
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
        val commands = GameCommands.apply(pkg, prefs.getInt(pkg, 100), prefs.getInt("fps:$pkg", 0)).toMutableList()
        if (preset == 1 || preset == 2) {
            commands += GameCommands.batterySaverOff
            commands += GameCommands.freeMemory
        }
        if (preset == 2 && !prefs.getBoolean("compiled:$pkg", false)) commands += GameCommands.compile(pkg)
        if (preset == 3) commands += GameCommands.batterySaverOn
        else if (preset == 0 && prefs.getBoolean("saverByUs", false)) commands += GameCommands.batterySaverOff

        if (Shell.service == null) {
            Shell.connect(false)
            message("NOT CONNECTED",
                "Tap the status bar to connect Shizuku. Or copy the commands, run them in PowerShell, then open the game.",
                "Copy PC commands") { copy(GameCommands.forPc(commands, pkg)) }
            return
        }
        val meter = prefs.getBoolean("meter:$pkg", false)
        if (meter) commands += listOf("appops", "set", packageName, "SYSTEM_ALERT_WINDOW", "allow")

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
                val ready = if (meter) startMeter(pkg) else {
                    stopService(Intent(this, FpsService::class.java))
                    true
                }
                if (ready) open(pkg)
                else root.findViewWithTag<View>("launch")?.let { root.removeView(it) }
            }, wait)
        }
    }

    private fun startMeter(pkg: String): Boolean {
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
            addView(label("LAUNCHING", 22f, cyan).apply {
                typeface = Typeface.MONOSPACE
                letterSpacing = 0.3f
                gravity = Gravity.CENTER
            }, full(24))
            addView(label(app.name + "\nvia ScaleLauncher", 14f, pink).apply { gravity = Gravity.CENTER }, full(8))
        }
        root.addView(cover)
        cover.alpha = 0f
        cover.animate().alpha(1f).setDuration(200).start()
        icon.scaleX = 0.4f
        icon.scaleY = 0.4f
        icon.animate().scaleX(1f).scaleY(1f).rotationBy(360f).setDuration(700)
            .setInterpolator(DecelerateInterpolator()).start()
    }

    private fun remove(pkg: String) {
        fun forget() {
            prefs.edit().putStringSet("added", added() - pkg).remove(pkg).remove("fps:$pkg")
                .remove("preset:$pkg").remove("meter:$pkg").remove("compiled:$pkg").apply()
            showPage()
        }
        if (Shell.service != null) runShell(GameCommands.reset(pkg), pkg, {}) { forget() }
        else message("NOT CONNECTED", "Reset this game from PowerShell.", "Copy commands and remove") {
            copy(GameCommands.forPc(GameCommands.reset(pkg), pkg))
            forget()
        }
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
