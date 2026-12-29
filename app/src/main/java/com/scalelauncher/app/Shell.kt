package com.scalelauncher.app

import android.content.ComponentName
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import rikka.shizuku.Shizuku

/** One Shizuku shell connection shared by the whole app. */
object Shell {
    var service: IShell? = null
        private set
    var onChange: (() -> Unit)? = null

    private val args by lazy {
        Shizuku.UserServiceArgs(ComponentName("com.scalelauncher.app", ShellService::class.java.name))
            .daemon(false).processNameSuffix("shell").version(3)
    }
    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            service = IShell.Stub.asInterface(binder)
            onChange?.invoke()
        }
        override fun onServiceDisconnected(name: ComponentName) {
            service = null
            onChange?.invoke()
        }
    }

    /** Returns a message when the user needs to do something first. */
    fun connect(askPermission: Boolean): String? {
        if (service != null) return null
        if (!Shizuku.pingBinder()) return "Start Shizuku first (see Guide)"
        if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
            if (askPermission) Shizuku.requestPermission(1)
            return "Allow access in Shizuku"
        }
        Shizuku.bindUserService(args, connection)
        return null
    }
}
