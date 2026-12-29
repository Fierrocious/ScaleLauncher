package com.scalelauncher.app.adb

import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.DataInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * One authenticated adbd connection that runs shell commands one at a time.
 * [upgrade] turns the plain socket into TLS when adbd asks for it.
 */
class AdbConnection(
    port: Int,
    private val upgrade: (Socket) -> Socket,
    timeoutMillis: Int = 300000
) : Closeable {
    private class Packet(val command: Int, val arg0: Int, val arg1: Int, val payload: ByteArray)

    private var socket = Socket()
    private var input: DataInputStream
    private var output: OutputStream
    private var nextId = 1
    @Volatile var closed = false
        private set

    init {
        try {
            socket.connect(InetSocketAddress("127.0.0.1", port), 5000)
            socket.soTimeout = timeoutMillis
            input = DataInputStream(socket.getInputStream())
            output = socket.getOutputStream()
            write(CNXN, VERSION, MAX_DATA, "host::features=shell_v2\u0000".toByteArray())
            var packet = read()
            if (packet.command == STLS) {
                write(STLS, STLS_VERSION, 0, ByteArray(0))
                socket = upgrade(socket)
                socket.soTimeout = timeoutMillis
                input = DataInputStream(socket.getInputStream())
                output = socket.getOutputStream()
                packet = read()
            }
            if (packet.command != CNXN) throw IOException("Not authorized. Pair this app again.")
        } catch (e: Exception) {
            runCatching { socket.close() }
            throw e
        }
    }

    /** Runs a command line and returns the exit code with combined output. */
    @Synchronized
    fun shell(line: String): Pair<Int, String> {
        if (closed) throw IOException("ADB connection is closed")
        try {
            val local = nextId++
            write(OPEN, local, 0, "shell,v2,raw:$line\u0000".toByteArray())
            val stream = ByteArrayOutputStream()
            var remote = 0
            while (true) {
                val packet = read()
                if (packet.arg1 != local) continue // late packet from an earlier stream
                when (packet.command) {
                    OKAY -> remote = packet.arg0
                    WRTE -> {
                        stream.write(packet.payload)
                        if (stream.size() > 4_000_000) throw IOException("Command output too large")
                        write(OKAY, local, packet.arg0, ByteArray(0))
                    }
                    CLSE -> {
                        if (remote != 0) write(CLSE, local, remote, ByteArray(0))
                        else throw IOException("Android refused the shell command")
                        return parseShellV2(stream.toByteArray())
                    }
                }
            }
        } catch (e: Exception) {
            close()
            throw e
        }
    }

    override fun close() {
        closed = true
        runCatching { socket.close() }
    }

    private fun write(command: Int, arg0: Int, arg1: Int, payload: ByteArray) {
        val buffer = ByteBuffer.allocate(24 + payload.size).order(ByteOrder.LITTLE_ENDIAN)
        buffer.putInt(command).putInt(arg0).putInt(arg1).putInt(payload.size)
        buffer.putInt(payload.sumOf { it.toInt() and 0xFF }).putInt(command.inv()).put(payload)
        output.write(buffer.array())
        output.flush()
    }

    private fun read(): Packet {
        val header = ByteArray(24)
        input.readFully(header)
        val b = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
        val command = b.int
        val arg0 = b.int
        val arg1 = b.int
        val length = b.int
        b.int
        if (b.int != command.inv() || length < 0 || length > MAX_DATA) throw IOException("Bad ADB packet")
        return Packet(command, arg0, arg1, ByteArray(length).also { input.readFully(it) })
    }

    companion object {
        const val CNXN = 0x4e584e43
        const val OPEN = 0x4e45504f
        const val OKAY = 0x59414b4f
        const val CLSE = 0x45534c43
        const val WRTE = 0x45545257
        const val STLS = 0x534c5453
        private const val VERSION = 0x01000001
        private const val STLS_VERSION = 0x01000000
        private const val MAX_DATA = 1 shl 20

        /** shell_v2 frames: id (1 out, 2 err, 3 exit), 4 byte length, data. */
        fun parseShellV2(data: ByteArray): Pair<Int, String> {
            val b = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
            val text = ByteArrayOutputStream()
            var code = -1
            while (b.remaining() >= 5) {
                val id = b.get().toInt()
                val size = b.int
                if (size < 0 || size > b.remaining()) break
                val chunk = ByteArray(size).also { b.get(it) }
                if (id == 1 || id == 2) text.write(chunk)
                if (id == 3 && size > 0) code = chunk[0].toInt() and 0xFF
            }
            return code to text.toString("UTF-8")
        }

        /** Makes an argument list safe to send through the device shell. */
        fun quote(args: Array<out String>) = args.joinToString(" ") { arg ->
            if (arg.isNotEmpty() && arg.all { it.isLetterOrDigit() || it in "._-/=:,+@%" }) arg
            else "'" + arg.replace("'", "'\\''") + "'"
        }
    }
}
