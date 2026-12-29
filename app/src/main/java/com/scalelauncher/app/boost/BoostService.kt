package com.scalelauncher.app.boost

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import com.scalelauncher.app.MainActivity
import com.scalelauncher.app.R
import com.scalelauncher.app.Shell
import com.scalelauncher.app.adb.AdbKeys
import com.scalelauncher.app.adb.AdbManager

/**
 * Watches the game in front, applies its profile and puts everything back afterwards.
 * Runs only while there is a session, unrestored settings, or automatic detection is on.
 */
class BoostService : Service() {
    private lateinit var thread: HandlerThread
    private lateinit var handler: Handler
    private lateinit var front: Front
    private var session: Session? = null
    private var ignored: String? = null
    private var lastConnect = 0L
    private var shownText = ""

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Shell.init(this)
        front = Front(this)
        thread = HandlerThread("boost").apply { start() }
        handler = Handler(thread.looper)
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel("boost", "Game boost", NotificationManager.IMPORTANCE_LOW))
        val note = notification("Starting")
        if (Build.VERSION.SDK_INT >= 34) startForeground(2, note, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(2, note)
        Shell.connect(false)
        // A session that was cut off by a crash or a kill is picked up again here.
        Boost.prefs(this).getString("session", null)?.let { session = Session(it, SystemClock.elapsedRealtime()) }
        handler.post(loop)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val pkg = intent?.getStringExtra("pkg")
        when (intent?.action) {
            WATCH -> if (pkg != null) handler.post { ignored = null; begin(pkg, apply = false) }
            RESTORE -> handler.post { restoreEverything() }
        }
        return START_STICKY
    }

    private val loop = object : Runnable {
        override fun run() {
            val keep = runCatching { tick() }.getOrDefault(true)
            if (!keep) { stopSelf(); return }
            val awake = getSystemService(PowerManager::class.java).isInteractive
            handler.postDelayed(this, if (awake) 2000L else 10000L)
        }
    }

    private fun work(job: () -> Unit) { Boost.worker.submit(job).get() }

    private fun begin(pkg: String, apply: Boolean) {
        if (session?.pkg == pkg) return
        Boost.claim(this, pkg)
        work {
            Boost.restoreOthers(this, pkg)
            if (apply) Boost.applyProfile(this, pkg)
        }
        session = Session(pkg, SystemClock.elapsedRealtime())
    }

    private fun end() {
        work { Boost.restoreSession(this) }
        session = null
        Boost.prefs(this).edit().remove("session").apply()
    }

    private fun restoreEverything() {
        ignored = session?.pkg ?: front.current()
        session = null
        Boost.prefs(this).edit().remove("session").apply()
        work { Boost.restoreAll(this) }
    }

    /** Returns false when there is nothing left to do. */
    private fun tick(): Boolean {
        val now = SystemClock.elapsedRealtime()
        if (Shell.service == null && AdbKeys(this).isPaired && now - lastConnect > 30_000) {
            lastConnect = now
            Handler(mainLooper).post { AdbManager.connect(this) }
        }
        val prefs = Boost.prefs(this)
        val watching = prefs.getBoolean("monitor", false)
        // Play may have started a session that this service has not been told about yet.
        val claimed = prefs.getString("session", null)
        if (claimed != null && claimed != session?.pkg) session = Session(claimed, now)
        val current = session
        val top = if (watching || current != null) front.current() else null
        if (top != ignored) ignored = null
        if (current != null) {
            when (current.tick(top, now) { front.closed(current.pkg) }) {
                Session.Step.END -> end()
                Session.Step.REAPPLY -> work { Boost.engine(this).reapply() }
                Session.Step.KEEP -> {}
            }
        } else if (watching && top != null && top != ignored && prefs.getBoolean("auto:$top", false)) {
            begin(top, apply = true)
        }
        var left = Boost.engine(this).pending().filter { it.owner != Change.MANUAL }
        if (session == null && left.isNotEmpty()) {
            work { Boost.restoreSession(this) }
            left = Boost.engine(this).pending().filter { it.owner != Change.MANUAL }
        }
        val failed = prefs.getString("lastFailed", "").orEmpty()
        show(when {
            session != null && top == null -> "Cannot see the foreground app. Allow usage access, or use Restore all."
            session != null -> "Game session: ${left.size} change(s), restored when you leave" +
                if (failed.isNotEmpty()) ". Failed: $failed" else ""
            left.isNotEmpty() -> "${left.size} setting(s) still to restore. Connect ADB or Shizuku."
            else -> "Watching for your games"
        })
        return watching || session != null || left.isNotEmpty()
    }

    private fun show(text: String) {
        if (text == shownText) return
        shownText = text
        getSystemService(NotificationManager::class.java).notify(2, notification(text))
    }

    private fun notification(text: String): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val restore = PendingIntent.getService(this, 1, Intent(this, BoostService::class.java).setAction(RESTORE), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, "boost")
            .setSmallIcon(R.drawable.icon_fg)
            .setContentTitle("Scale Launcher boost")
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setOnlyAlertOnce(true)
            .addAction(Notification.Action.Builder(null, "Restore all", restore).build())
            .build()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        thread.quitSafely()
        super.onDestroy()
    }

    companion object {
        private const val WATCH = "watch"
        private const val RESTORE = "restore"

        private fun start(context: Context, intent: Intent) {
            runCatching { context.startForegroundService(intent) }
        }

        /** Starts or wakes the monitor. */
        fun check(context: Context) = start(context, Intent(context, BoostService::class.java))

        /** Restores when [pkg] is left. */
        fun watch(context: Context, pkg: String) =
            start(context, Intent(context, BoostService::class.java).setAction(WATCH).putExtra("pkg", pkg))

        fun restoreAll(context: Context) =
            start(context, Intent(context, BoostService::class.java).setAction(RESTORE))
    }
}
