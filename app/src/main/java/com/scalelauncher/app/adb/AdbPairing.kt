// Pairing packet flow adapted from GameZ (https://github.com/HM-dev3/GameZ), MIT License,
// Copyright (c) 2026 Hasib (HM-dev3). See THIRD_PARTY_NOTICES.md.
package com.scalelauncher.app.adb

import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.InetSocketAddress
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import javax.net.ssl.SSLSocket
import org.conscrypt.Conscrypt

/** Pairs with Android's Wireless Debugging using the six digit code. Blocking; call off the main thread. */
object AdbPairing {
    private const val PEER_INFO = 8192

    /** Returns null on success, otherwise a message for the user. */
    fun pair(port: Int, code: String, keys: AdbKeys): String? {
        if (code.length != 6 || code.any { it !in '0'..'9' }) return "The pairing code is six digits"
        return try {
            (keys.sslContext().socketFactory.createSocket() as SSLSocket).use { socket ->
                socket.connect(InetSocketAddress("127.0.0.1", port), 10000)
                socket.soTimeout = 12000
                socket.startHandshake()
                val exported = Conscrypt.exportKeyingMaterial(socket, "adb-label\u0000", null, 64)
                val spake = Spake2(code.toByteArray() + exported)
                val input = DataInputStream(socket.inputStream)
                val output = DataOutputStream(socket.outputStream)
                write(output, 0, spake.message)
                val secret = spake.process(read(input, 0)) ?: return "Pairing failed: bad reply from Android"
                val key = SecretKeySpec(hkdf(secret), "AES")
                val info = ByteArray(PEER_INFO)
                // Type 0 is an RSA public key; the rest stays zero.
                keys.publicKeyString.toByteArray().copyInto(info, 1)
                write(output, 1, gcm(Cipher.ENCRYPT_MODE, key, info))
                gcm(Cipher.DECRYPT_MODE, key, read(input, 1))
                keys.markPaired()
                null
            }
        } catch (e: javax.crypto.AEADBadTagException) {
            "Wrong pairing code"
        } catch (e: java.io.EOFException) {
            "Wrong pairing code, or the code expired"
        } catch (e: java.net.ConnectException) {
            "Keep the pairing code window open, then try again"
        } catch (e: Exception) {
            "Pairing failed: ${e.message ?: e.javaClass.simpleName}"
        }
    }

    fun hkdf(secret: ByteArray): ByteArray {
        fun hmac(key: ByteArray, data: ByteArray) = Mac.getInstance("HmacSHA256").run {
            init(SecretKeySpec(key, "HmacSHA256")); doFinal(data)
        }
        val prk = hmac(ByteArray(32), secret)
        return hmac(prk, "adb pairing_auth aes-128-gcm key".toByteArray() + 1.toByte()).copyOf(16)
    }

    /** Each direction counts from zero and only one message goes each way, so the nonce is all zero. */
    private fun gcm(mode: Int, key: SecretKeySpec, data: ByteArray): ByteArray =
        Cipher.getInstance("AES/GCM/NoPadding").run {
            init(mode, key, GCMParameterSpec(128, ByteArray(12)))
            doFinal(data)
        }

    private fun write(out: DataOutputStream, type: Int, payload: ByteArray) {
        out.writeByte(1)
        out.writeByte(type)
        out.writeInt(payload.size)
        out.write(payload)
        out.flush()
    }

    private fun read(input: DataInputStream, type: Int): ByteArray {
        val version = input.readUnsignedByte()
        val got = input.readUnsignedByte()
        val size = input.readInt()
        check(version == 1 && got == type && size in 1..16384) { "Unexpected pairing packet" }
        return ByteArray(size).also { input.readFully(it) }
    }
}
