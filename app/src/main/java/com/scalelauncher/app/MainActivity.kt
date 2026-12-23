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

    private val serviceArgs by lazy {
        Shizuku.UserServiceArgs(ComponentName(packageName, ShellService::class.java.name))
            .daemon(false).processNameSuffix("shell").version(1)
    }
    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            shell = IShell.Stub.asInterface(binder)
            toast("Shizuku connected")
        }
        override fun onServiceDisconnected(name: ComponentName) { shell = null }
    }
    private val binderReceived = Shizuku.OnBinderReceivedListener { connectShizuku(false) }
    private val permissionResult = Shizuku.OnRequestPermissionResultListener { _, result ->
        if (result == PackageManager.PERMISSION_GRANTED) connectShizuku(false)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            fitsSystemWindows = true
            setPadding(32, 32, 32, 32)
            addView(button("Add game") { pickGame() })
            addView(button("Connect Shizuku") { connectShizuku(true) })
            addView(button("Setup guide") { showGuide() })
            addView(ScrollView(context).apply { addView(list) })
        }
        setContentView(root)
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

    private fun launcherApps(): List<ResolveInfo> {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return packageManager.queryIntentActivities(intent, 0)
            .filter { it.activityInfo.packageName != packageName }
            .distinctBy { it.activityInfo.packageName }
    }

    private fun added(): Set<String> = prefs.getStringSet("added", emptySet())!!.toSet()

    private fun pickGame() {
        val apps = launcherApps()
            .filter { it.activityInfo.packageName !in added() }
            .sortedWith(compareBy<ResolveInfo> {
                it.activityInfo.applicationInfo.category != ApplicationInfo.CATEGORY_GAME
            }.thenBy { it.loadLabel(packageManager).toString().lowercase() })
        val labels = apps.map {
            val game = it.activityInfo.applicationInfo.category == ApplicationInfo.CATEGORY_GAME
            it.loadLabel(packageManager).toString() + if (game) "" else " (not marked as game)"
        }.toTypedArray()
        AlertDialog.Builder(this).setTitle("Add game").setItems(labels) { _, i ->
            prefs.edit().putStringSet("added", added() + apps[i].activityInfo.packageName).apply()
            refresh()
        }.show()
    }

    private fun refresh() {
        list.removeAllViews()
        val installed = launcherApps().associateBy { it.activityInfo.packageName }
        for (pkg in added().sorted()) {
            val info = installed[pkg] ?: continue
            val percent = prefs.getInt(pkg, 100)
            val header = LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, 32, 0, 0)
                addView(ImageView(context).apply { setImageDrawable(info.loadIcon(packageManager)) }, 96, 96)
                addView(TextView(context).apply {
                    text = "  " + info.loadLabel(packageManager)
                    textSize = 18f
                })
            }
            val row = LinearLayout(this).apply {
                val weight = LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
                addView(button(if (percent >= 100) "Full" else "$percent%") { pickScale(pkg) }, weight)
                addView(button("Play") { play(pkg) }, LinearLayout.LayoutParams(weight))
                addView(button("Remove") { remove(pkg) }, LinearLayout.LayoutParams(weight))
            }
            list.addView(header)
            list.addView(row)
        }
    }

    private fun pickScale(pkg: String) {
        val values = intArrayOf(100, 90, 80, 70, 60, 50)
        val labels = values.map { if (it == 100) "Full (reset)" else "$it%" }.toTypedArray()
        AlertDialog.Builder(this).setTitle("Resolution").setItems(labels) { _, i ->
            prefs.edit().putInt(pkg, values[i]).apply()
            refresh()
        }.show()
    }

    /** Applies the chosen scale (if connected), then opens the game. */
    private fun play(pkg: String) {
        val percent = prefs.getInt(pkg, 100)
        val commands = GameCommands.apply(pkg, percent)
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
            prefs.edit().putStringSet("added", added() - pkg).remove(pkg).apply()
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
        AlertDialog.Builder(this).setTitle("Setup guide").setMessage(
            """
            FIRST
            Settings > About phone, tap the build number 7 times. Then open Developer options.

            SHIZUKU (no PC needed)
            1. Install the Shizuku app.
            2. Turn on Wireless debugging in Developer options (needs Wi-Fi; internet is not required).
            3. In Shizuku, tap Pairing, then in Wireless debugging tap "Pair device with pairing code". Enter the code in the Shizuku notification.
            4. Tap Start in Shizuku.
            5. Come back here, tap Connect Shizuku and allow it.
            Start Shizuku again after each reboot.

            PC (ADB)
            1. Get Android SDK Platform-Tools and unzip it.
            2. Turn on USB debugging and connect the phone.
            3. Open PowerShell in that folder and run: .\adb devices
            4. Here, tap Play, then Copy PC commands, send them to your PC and run them.

            Some games ignore resolution scaling.
            """.trimIndent()
        ).setPositiveButton("OK", null).show()
    }

    private fun copy(text: String) {
        getSystemService(ClipboardManager::class.java)
            .setPrimaryClip(ClipData.newPlainText("adb commands", text))
        toast("Copied")
    }

    private fun button(label: String, action: () -> Unit) = Button(this).apply {
        text = label
        setOnClickListener { action() }
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
}
