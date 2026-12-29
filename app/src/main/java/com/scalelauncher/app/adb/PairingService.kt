package com.scalelauncher.app.adb

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.RemoteInput
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import com.scalelauncher.app.R
import com.scalelauncher.app.Shell
import com.scalelauncher.app.boost.Boost
import kotlin.concurrent.thread

/**
 * Android closes the pairing code when you leave Settings, so the code is typed into
 * a notification while that window stays open.
 */
class PairingService : Service() {
    private var discovery: AdbDiscovery? = null
    @Volatile private var port = 0
    private var busy = false
    private val main = Handler(Looper.getMainLooper())
    private val giveUp = Runnable { stopSelf() }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel("pair", "ADB pairing", NotificationManager.IMPORTANCE_HIGH))
        val note = notification("Open \"Pair device with pairing code\" in Wireless debugging", false)
        if (Build.VERSION.SDK_INT >= 34) startForeground(3, note, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(3, note)
        discovery = AdbDiscovery(this, AdbDiscovery.PAIRING) { found ->
            main.post {
                port = found
                if (!busy) update("Code window found. Type the 6-digit code here.", true)
            }
        }.also { it.start() }
        main.postDelayed(giveUp, 5 * 60_000L)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val code = intent?.let { RemoteInput.getResultsFromIntent(it) }?.getCharSequence("code")?.toString()?.trim()
        if (code != null && port > 0 && !busy) {
            busy = true
            update("Pairing…", false)
            val target = port
            thread {
                val error = AdbPairing.pair(target, code, AdbKeys(this))
                main.post {
                    busy = false
                    if (error != null) update("$error. Open a new code and try again.", true)
                    else {
                        update("Paired. Connecting…", false)
                        Shell.init(this)
                        AdbManager.connect(this) { ok ->
                            if (ok) Boost.worker.execute { Boost.grantSecureSettings(this) }
                            finish(if (ok) "ADB connected. Go back to Scale Launcher." else "Paired. Tap Connect in Scale Launcher.")
                        }
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun finish(text: String) {
        update(text, false)
        stopForeground(STOP_FOREGROUND_DETACH)
        stopSelf()
    }

    private fun update(text: String, ask: Boolean) =
        getSystemService(NotificationManager::class.java).notify(3, notification(text, ask))

    private fun notification(text: String, ask: Boolean): Notification {
        val builder = Notification.Builder(this, "pair")
            .setSmallIcon(R.drawable.icon_fg)
            .setContentTitle("ADB pairing")
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
        if (ask) {
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            val send = PendingIntent.getForegroundService(this, 2, Intent(this, PairingService::class.java), flags)
            builder.addAction(Notification.Action.Builder(null, "Enter code", send)
                .addRemoteInput(RemoteInput.Builder("code").setLabel("6-digit code").build()).build())
        }
        return builder.build()
    }

    override fun onDestroy() {
        main.removeCallbacks(giveUp)
        discovery?.stop()
        super.onDestroy()
    }
}
