package com.scalelauncher.app.adb

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Handler
import android.os.Looper
import com.scalelauncher.app.IShell
import com.scalelauncher.app.Shell
import java.net.NetworkInterface
import java.net.Socket
import javax.net.ssl.SSLSocket
import kotlin.concurrent.thread

/** Finds this phone's own Wireless Debugging service on the local network. */
class AdbDiscovery(context: Context, private val type: String, private val found: (Int) -> Unit) {
    private val nsd = context.applicationContext.getSystemService(NsdManager::class.java)
    private var listener: NsdManager.DiscoveryListener? = null

    fun start() {
        val l = object : NsdManager.DiscoveryListener {
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {}
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
            override fun onDiscoveryStarted(serviceType: String) {}
            override fun onDiscoveryStopped(serviceType: String) {}
            override fun onServiceLost(serviceInfo: NsdServiceInfo) {}
            override fun onServiceFound(serviceInfo: NsdServiceInfo) = resolve(serviceInfo)
        }
        listener = l
        runCatching { nsd.discoverServices(type, NsdManager.PROTOCOL_DNS_SD, l) }
    }

    @Suppress("DEPRECATION")
    private fun resolve(info: NsdServiceInfo) {
        runCatching {
            nsd.resolveService(info, object : NsdManager.ResolveListener {
                override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}
                override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                    // Ignore other phones on the same Wi-Fi.
                    val address = serviceInfo.host ?: return
                    val mine = runCatching {
                        address.isLoopbackAddress || NetworkInterface.getByInetAddress(address) != null
                    }.getOrDefault(false)
                    if (mine) found(serviceInfo.port)
                }
            })
        }
    }

    fun stop() {
        listener?.let { runCatching { nsd.stopServiceDiscovery(it) } }
        listener = null
    }

    companion object {
        const val PAIRING = "_adb-tls-pairing._tcp"
        const val CONNECT = "_adb-tls-connect._tcp"
    }
}

/** The app's own ADB connection. Its [shell] has the same shape as the Shizuku service. */
object AdbManager {
    enum class State { NOT_PAIRED, DISCONNECTED, CONNECTING, CONNECTED }

    @Volatile var state = State.NOT_PAIRED
        private set
    @Volatile var problem = ""
        private set
    @Volatile private var connection: AdbConnection? = null
    private val main = Handler(Looper.getMainLooper())

    val shell: IShell? get() = if (connection?.closed == false) proxy else null

    private val proxy = object : IShell.Stub() {
        override fun destroy() = disconnect()
        override fun run(command: Array<String>): String {
            val live = connection ?: throw IllegalStateException("ADB is not connected")
            return try {
                val (code, text) = live.shell(AdbConnection.quote(command))
                "$code\n$text"
            } catch (e: Exception) {
                changed(State.DISCONNECTED, e.message ?: "ADB connection lost")
                throw e
            }
        }
    }

    private fun changed(to: State, why: String = "") {
        state = to
        problem = why
        main.post { Shell.onChange?.invoke() }
    }

    fun disconnect() {
        val old = connection
        connection = null
        // Closing a TLS socket writes to it, which Android forbids on the main thread.
        if (old != null) thread { old.close() }
        changed(State.DISCONNECTED)
    }

    /** Looks for the Wireless Debugging port and connects. Safe to call often. */
    fun connect(context: Context, done: (Boolean) -> Unit = {}) {
        val app = context.applicationContext
        val keys = AdbKeys(app)
        if (!keys.isPaired) { changed(State.NOT_PAIRED); done(false); return }
        if (connection?.closed == false) { changed(State.CONNECTED); done(true); return }
        if (state == State.CONNECTING) { done(false); return }
        changed(State.CONNECTING)
        var finished = false
        var trying = false
        lateinit var discovery: AdbDiscovery
        val timeout = Runnable {
            if (!finished && !trying) {
                finished = true
                discovery.stop()
                changed(State.DISCONNECTED, "Turn on Wireless debugging (needs Wi-Fi), then tap Connect")
                done(false)
            }
        }
        discovery = AdbDiscovery(app, AdbDiscovery.CONNECT) { port ->
            main.post {
                if (finished || trying) return@post
                trying = true
                thread {
                    val result = runCatching { open(keys, port) }
                    main.post {
                        trying = false
                        if (finished) { result.getOrNull()?.close(); return@post }
                        finished = true
                        main.removeCallbacks(timeout)
                        discovery.stop()
                        result.onSuccess { connection = it; changed(State.CONNECTED); done(true) }
                            .onFailure { changed(State.DISCONNECTED, it.message ?: "Could not connect"); done(false) }
                    }
                }
            }
        }
        discovery.start()
        main.postDelayed(timeout, 8000)
    }

    private fun open(keys: AdbKeys, port: Int) = AdbConnection(port, { plain: Socket ->
        (keys.sslContext().socketFactory.createSocket(plain, "127.0.0.1", port, true) as SSLSocket)
            .apply { useClientMode = true; startHandshake() }
    })

    fun forget(context: Context) {
        disconnect()
        AdbKeys(context).clearPaired()
        changed(State.NOT_PAIRED)
    }
}
