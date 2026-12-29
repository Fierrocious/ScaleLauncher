package com.scalelauncher.app

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import com.scalelauncher.app.adb.AdbKeys
import com.scalelauncher.app.adb.AdbManager
import rikka.shizuku.Shizuku

/** The shell used by the whole app: our own ADB connection, or Shizuku as the fallback. */
object Shell {
    private var shizuku: IShell? = null
    private var app: Context? = null
    val service: IShell? get() = AdbManager.shell ?: shizuku
    /** Name of what is connected, or null. */
    val source: String? get() = if (AdbManager.shell != null) "ADB" else if (shizuku != null) "Shizuku" else null
    var onChange: (() -> Unit)? = null

    fun init(context: Context) { app = context.applicationContext }

    private val args by lazy {
        Shizuku.UserServiceArgs(ComponentName("com.scalelauncher.app", ShellService::class.java.name))
            .daemon(false).processNameSuffix("shell").version(3)
    }
    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            shizuku = IShell.Stub.asInterface(binder)
            onChange?.invoke()
        }
        override fun onServiceDisconnected(name: ComponentName) {
            shizuku = null
            onChange?.invoke()
        }
    }

    /** Returns a message when the user needs to do something first. */
    fun connect(askPermission: Boolean): String? {
        if (service != null) return null
        val context = app
        val paired = context != null && AdbKeys(context).isPaired
        if (paired) AdbManager.connect(context!!)
        if (!Shizuku.pingBinder()) {
            return if (paired) "Connecting ADB… Wireless debugging must be on."
            else "Pair ADB (Settings › Game boost) or start Shizuku"
        }
        if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
            if (askPermission) Shizuku.requestPermission(1)
            return "Allow access in Shizuku"
        }
        Shizuku.bindUserService(args, connection)
        return null
    }
}
