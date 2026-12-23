package com.scalelauncher.app

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.os.Bundle
import android.os.IBinder
import android.view.Gravity
import android.view.ViewGroup.LayoutParams
import android.widget.Button
import android.widget.Switch
import android.widget.SeekBar
import android.widget.ListView
import android.widget.GridLayout
import android.widget.EditText
import android.widget.BaseAdapter
import android.view.ViewGroup
import android.view.View
import android.text.TextWatcher
import android.text.Editable
import android.graphics.drawable.GradientDrawable
import android.graphics.Color
import android.app.Dialog
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import rikka.shizuku.Shizuku
import kotlin.concurrent.thread

class MainActivity : Activity() {
    private val prefs by lazy { getSharedPreferences("games", MODE_PRIVATE) }
    private lateinit var list: LinearLayout
    private var shell: IShell? = null
    private lateinit var status: TextView

    private val serviceArgs by lazy {
        Shizuku.UserServiceArgs(ComponentName(packageName, ShellService::class.java.name))
            .daemon(false).processNameSuffix("shell").version(1)
    }
    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            shell = IShell.Stub.asInterface(binder)
            toast("Shizuku connected"); showStatus()
        }
        override fun onServiceDisconnected(name: ComponentName) { shell = null; showStatus() }
    }
    private val binderReceived = Shizuku.OnBinderReceivedListener { connectShizuku(false) }
    private val permissionResult = Shizuku.OnRequestPermissionResultListener { _, result ->
        if (result == PackageManager.PERMISSION_GRANTED) connectShizuku(false)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildScreen()
        Shizuku.addRequestPermissionResultListener(permissionResult)
        Shizuku.addBinderReceivedListenerSticky(binderReceived)
        refresh()
    }

    override fun onDestroy() {
        Shizuku.removeBinderReceivedListener(binderReceived)
        Shizuku.removeRequestPermissionResultListener(permissionResult)
        if (shell != null) runCatching { Shizuku.unbindUserService(serviceArgs, connection, true) }
        super.onDestroy()
    }

    private fun connectShizuku(userAsked: Boolean) {
        if (shell != null) { if (userAsked) toast("Already connected"); return }
        if (!Shizuku.pingBinder()) { if (userAsked) toast("Start the Shizuku app first"); return }
        if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
            if (userAsked) Shizuku.requestPermission(1)
            return
        }
        Shizuku.bindUserService(serviceArgs, connection)
    }

    private fun Int.dp() = (this * resources.displayMetrics.density).toInt()

    private fun glass(fill: Int = 0x1FFFFFFF, radius: Int = 22) = GradientDrawable().apply {
        setColor(fill)
        cornerRadius = radius.dp().toFloat()
        setStroke(1.dp(), 0x40FFFFFF)
    }

    private fun label(value: String, size: Float, color: Int = Color.WHITE) = TextView(this).apply {
        text = value
        textSize = size
        setTextColor(color)
    }

    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

    private fun full(top: Int = 10) = LinearLayout.LayoutParams(
        LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT
    ).apply { topMargin = top.dp() }

    private val backdrop get() = GradientDrawable(
        GradientDrawable.Orientation.TL_BR,
        intArrayOf(0xFF1B1140.toInt(), 0xFF0B1B33.toInt(), 0xFF06303A.toInt())
    )

    private fun buildScreen() {
        val content = column().apply { setPadding(18.dp(), 18.dp(), 18.dp(), 18.dp()) }
        content.addView(label("ScaleLauncher", 28f))
        status = label("", 14f)
        status.setPadding(14.dp(), 12.dp(), 14.dp(), 12.dp())
        status.background = glass()
        status.setOnClickListener { connectShizuku(true) }
        content.addView(status, full(12))
        content.addView(button("＋  Add game") { pickGame() }, full())
        content.addView(button("?  Setup guide") { showGuide() }, full())
        list = column()
        content.addView(list, full(16))
        val scroll = ScrollView(this).apply { addView(content) }
        setContentView(LinearLayout(this).apply {
            fitsSystemWindows = true
            background = backdrop
            addView(scroll, LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        })
        showStatus()
    }

    private fun showStatus() {
        status.text = if (shell != null) "🟢  Shizuku connected" else "🔴  Not connected. Tap to connect Shizuku."
    }

    private fun launcherApps(): List<ResolveInfo> {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return packageManager.queryIntentActivities(intent, 0)
            .filter { it.activityInfo.packageName != packageName }
            .distinctBy { it.activityInfo.packageName }
    }

    private fun added(): Set<String> = prefs.getStringSet("added", emptySet())!!.toSet()

    private class App(val pkg: String, val name: String, val isGame: Boolean, val info: ResolveInfo)

    private fun pickGame() {
        val all = launcherApps()
            .filter { it.activityInfo.packageName !in added() }
            .map {
                App(
                    it.activityInfo.packageName,
                    it.loadLabel(packageManager).toString(),
                    it.activityInfo.applicationInfo.category == ApplicationInfo.CATEGORY_GAME,
                    it
                )
            }
            .sortedWith(compareBy<App> { !it.isGame }.thenBy { it.name.lowercase() })
        var shown = all
        val adapter = object : BaseAdapter() {
            override fun getCount() = shown.size
            override fun getItem(position: Int) = shown[position]
            override fun getItemId(position: Int) = position.toLong()
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val app = shown[position]
                return LinearLayout(this@MainActivity).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(8.dp(), 10.dp(), 8.dp(), 10.dp())
                    addView(ImageView(context).apply {
                        setImageDrawable(app.info.loadIcon(packageManager))
                    }, 48.dp(), 48.dp())
                    addView(column().apply {
                        setPadding(14.dp(), 0, 0, 0)
                        addView(label(app.name, 16f))
                        addView(label(if (app.isGame) "Game" else "App (may not support scaling)", 12f, Color.LTGRAY))
                    })
                }
            }
        }
        val dialog = Dialog(this, android.R.style.Theme_DeviceDefault_NoActionBar)
        val search = EditText(this).apply {
            hint = "Search games"
            setSingleLine()
        }
        val results = ListView(this).apply { this.adapter = adapter }
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                shown = all.filter { it.name.contains(s?.toString().orEmpty().trim(), ignoreCase = true) }
                adapter.notifyDataSetChanged()
            }
            override fun afterTextChanged(s: Editable?) {}
        })
        results.setOnItemClickListener { _, _, position, _ ->
            prefs.edit().putStringSet("added", added() + shown[position].pkg).apply()
            dialog.dismiss()
            refresh()
        }
        dialog.setContentView(column().apply {
            fitsSystemWindows = true
            background = backdrop
            addView(search, full())
            addView(results, LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        })
        dialog.show()
    }

    private fun refresh() {
        list.removeAllViews()
        val installed = launcherApps().associateBy { it.activityInfo.packageName }
        val games = added().filter { it in installed }.sorted()
        if (games.isEmpty()) {
            list.addView(label("No games yet. Tap Add game.", 15f, Color.LTGRAY))
            return
        }
        val grid = GridLayout(this).apply { columnCount = 2 }
        for (pkg in games) {
            val info = installed.getValue(pkg)
            val percent = prefs.getInt(pkg, 100)
            val name = info.loadLabel(packageManager).toString()
            val tile = column().apply {
                gravity = Gravity.CENTER_HORIZONTAL
                background = glass()
                setPadding(12.dp(), 18.dp(), 12.dp(), 16.dp())
                addView(ImageView(context).apply {
                    setImageDrawable(info.loadIcon(packageManager))
                }, 72.dp(), 72.dp())
                addView(label(name, 15f).apply {
                    gravity = Gravity.CENTER
                    setLines(2)
                }, full(8))
                val boosted = if (prefs.getBoolean("boost:$pkg", false)) "  ⚡" else ""
                addView(label("$percent%$boosted", 13f, 0xFF80DEEA.toInt()).apply {
                    gravity = Gravity.CENTER
                }, full(4))
                setOnClickListener { showGame(pkg, name) }
            }
            grid.addView(tile, GridLayout.LayoutParams(
                GridLayout.spec(GridLayout.UNDEFINED),
                GridLayout.spec(GridLayout.UNDEFINED, 1f)
            ).apply {
                width = 0
                setMargins(6.dp(), 6.dp(), 6.dp(), 6.dp())
            })
        }
        list.addView(grid, full(0))
    }

    private fun showGame(pkg: String, name: String) {
        val min = GameCommands.minPercent
        var percent = prefs.getInt(pkg, 100).coerceIn(min, 100)
        val value = label("", 22f)
        fun update() { value.text = if (percent == 100) "Full resolution" else "$percent% resolution" }
        update()
        val slider = SeekBar(this).apply {
            this.max = (100 - min) / 5
            progress = (percent - min) / 5
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar, step: Int, fromUser: Boolean) {
                    percent = min + step * 5
                    update()
                }
                override fun onStartTrackingTouch(bar: SeekBar) {}
                override fun onStopTrackingTouch(bar: SeekBar) {}
            })
        }
        val booster = Switch(this).apply {
            text = "⚡ Booster: close cached background apps"
            isChecked = prefs.getBoolean("boost:$pkg", false)
        }
        val box = column().apply {
            setPadding(24.dp(), 12.dp(), 24.dp(), 0)
            addView(value)
            addView(slider, full())
            addView(label("Below 30% is experimental and can be unreadable or ignored.", 12f, Color.LTGRAY), full(4))
            addView(booster, full(16))
        }
        fun save() = prefs.edit().putInt(pkg, percent).putBoolean("boost:$pkg", booster.isChecked).apply()
        AlertDialog.Builder(this).setTitle(name).setView(box)
            .setPositiveButton("Play") { _, _ -> save(); refresh(); play(pkg) }
            .setNeutralButton("Remove") { _, _ -> remove(pkg) }
            .setNegativeButton("Save") { _, _ -> save(); refresh() }
            .show()
    }

    /** Applies the chosen settings (if connected), then opens the game. */
    private fun play(pkg: String) {
        val boost = prefs.getBoolean("boost:$pkg", false)
        val commands = GameCommands.apply(pkg, prefs.getInt(pkg, 100)) +
            if (boost) listOf(GameCommands.boost) else emptyList()
        if (shell == null) {
            AlertDialog.Builder(this)
                .setTitle("Shizuku not connected")
                .setMessage("Connect Shizuku, or run these from your PC and then open the game.")
                .setPositiveButton("Copy PC commands") { _, _ -> copy(GameCommands.forPc(commands, pkg)) }
                .setNeutralButton("Open game") { _, _ -> open(pkg) }
                .show()
            return
        }
        runShell(commands, pkg) { open(pkg) }
    }

    private fun remove(pkg: String) {
        fun forget() {
            prefs.edit().putStringSet("added", added() - pkg).remove(pkg).remove("boost:$pkg").apply()
            refresh()
        }
        if (shell != null) runShell(GameCommands.reset(pkg), pkg) { forget() }
        else AlertDialog.Builder(this)
            .setMessage("Shizuku is not connected, so reset this game from your PC.")
            .setPositiveButton("Copy commands and remove") { _, _ ->
                copy(GameCommands.forPc(GameCommands.reset(pkg), pkg))
                forget()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun runShell(commands: List<List<String>>, pkg: String, done: () -> Unit) {
        val service = shell ?: return
        thread {
            val error = runCatching {
                for (command in commands + listOf(listOf("am", "force-stop", pkg))) {
                    val result = service.run(command.toTypedArray())
                    val code = result.substringBefore('\n')
                    check(code == "0" && "Exception" !in result && "not supported" !in result) {
                        command.joinToString(" ") + "\n" + result.substringAfter('\n').take(600)
                    }
                }
            }.exceptionOrNull()
            runOnUiThread {
                if (error == null) done()
                else AlertDialog.Builder(this).setTitle("Command failed")
                    .setMessage(error.message).setPositiveButton("OK", null).show()
            }
        }
    }

    private fun open(pkg: String) {
        val intent = packageManager.getLaunchIntentForPackage(pkg)
        if (intent == null) toast("Cannot open this app") else startActivity(intent)
    }

    private fun showGuide() {
        val text = """
            WHAT YOU NEED
            • Android 12 or newer (10% to 25% needs Android 14+)
            • The Shizuku app
            • For the PC method: a computer, a USB data cable and Android SDK Platform-Tools

            STEP 1: DEVELOPER OPTIONS (once)
            Settings > About phone > tap the build number 7 times.

            STEP 2: START SHIZUKU (after every reboot)

            A) With a PC, one command
            1. In Developer options, turn on USB debugging.
            2. Connect the phone and allow the prompt.
            3. In Shizuku, find "Start by connecting to a computer" and view the command.
            4. In PowerShell, inside the platform-tools folder, run that command, typing .\adb in place of adb.
            5. You can unplug the cable. Leave USB debugging on.

            B) Without a PC (Wi-Fi must be connected)
            1. In Shizuku, choose Wireless debugging > Pairing and follow its steps.
            2. Tap Start.

            STEP 3: CONNECT
            Tap the red status bar here and allow access.

            PLAYING
            Add game > tap its tile > choose resolution > Play.
            The game restarts so the setting can apply.
            To undo, set 100% and tap Play, or tap Remove.

            GOOD TO KNOW
            • Some games ignore scaling.
            • Booster frees memory. It does not overclock, so gains may be small.
        """.trimIndent()
        val view = ScrollView(this).apply {
            addView(label(text, 15f).apply { setPadding(24.dp(), 12.dp(), 24.dp(), 12.dp()) })
        }
        AlertDialog.Builder(this).setTitle("Setup guide").setView(view)
            .setPositiveButton("OK", null).show()
    }

    private fun copy(text: String) {
        getSystemService(ClipboardManager::class.java)
            .setPrimaryClip(ClipData.newPlainText("adb commands", text))
        toast("Copied")
    }

    private fun button(label: String, action: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        textSize = 16f
        setTextColor(Color.WHITE)
        background = glass(0x33FFFFFF)
        setOnClickListener { action() }
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
}
