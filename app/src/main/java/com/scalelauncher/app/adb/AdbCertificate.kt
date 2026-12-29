// Adapted from GameZ (https://github.com/HM-dev3/GameZ, commit 63d05d2 era), MIT License,
// Copyright (c) 2026 Hasib (HM-dev3). See THIRD_PARTY_NOTICES.md.
package com.scalelauncher.app.adb

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.security.KeyPair
import java.security.SecureRandom
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.interfaces.RSAPublicKey
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import javax.security.auth.x500.X500Principal

internal object AdbX509CertificateBuilder {

    private val VERSION_V3 = byteArrayOf(
        0xA0.toByte(), 0x03, 0x02, 0x01, 0x02
    )

    private val SHA256_WITH_RSA_ALGORITHM_ID = byteArrayOf(
        0x30, 0x0D,
        0x06, 0x09, 0x2A, 0x86.toByte(), 0x48, 0x86.toByte(), 0xF7.toByte(), 0x0D, 0x01, 0x01, 0x0B,
        0x05, 0x00
    )

    private val BASIC_CONSTRAINTS_CA_TRUE = tlv(
        0x30,
        concat(
            byteArrayOf(0x06, 0x03, 0x55, 0x1D, 0x13),
            byteArrayOf(0x01, 0x01, 0xFF.toByte()),
            byteArrayOf(0x04, 0x05, 0x30, 0x03, 0x01, 0x01, 0xFF.toByte())
        )
    )

    private val KEY_USAGE_SIGN_AND_CERT = tlv(
        0x30,
        concat(
            byteArrayOf(0x06, 0x03, 0x55, 0x1D, 0x0F),
            byteArrayOf(0x01, 0x01, 0xFF.toByte()),
            byteArrayOf(0x04, 0x04, 0x03, 0x02, 0x01, 0x86.toByte())
        )
    )

    fun createSelfSigned(
        keyPair: KeyPair,
        subject: X500Principal,
        notBefore: Date,
        notAfter: Date
    ): X509Certificate {
        val serial = BigInteger(63, SecureRandom()).add(BigInteger.ONE).toByteArray()
        val subjectEncoded = subject.encoded
        val validity = tlv(0x30, concat(encodeTime(notBefore), encodeTime(notAfter)))
        val extensionsBody = tlv(0x30, concat(BASIC_CONSTRAINTS_CA_TRUE, KEY_USAGE_SIGN_AND_CERT))
        val extensions = tlv(0xA3, extensionsBody)
        val tbsCertificate = tlv(
            0x30,
            concat(
                VERSION_V3,
                tlv(0x02, serial),
                SHA256_WITH_RSA_ALGORITHM_ID,
                subjectEncoded,
                validity,
                subjectEncoded,
                keyPair.public.encoded,
                extensions
            )
        )
        val signer = Signature.getInstance("SHA256withRSA")
        signer.initSign(keyPair.private)
        signer.update(tbsCertificate)
        val signatureBytes = signer.sign()
        val signatureBitString = tlv(0x03, concat(byteArrayOf(0x00), signatureBytes))
        val certDer = tlv(
            0x30,
            concat(tbsCertificate, SHA256_WITH_RSA_ALGORITHM_ID, signatureBitString)
        )
        val certificate = CertificateFactory.getInstance("X.509")
            .generateCertificate(ByteArrayInputStream(certDer)) as X509Certificate
        certificate.verify(keyPair.public)
        require(certificate.publicKey is RSAPublicKey)
        return certificate
    }

    private fun encodeTime(date: Date): ByteArray {
        val utc = TimeZone.getTimeZone("UTC")
        val calendar = Calendar.getInstance(utc, Locale.US)
        calendar.time = date
        val year = calendar.get(Calendar.YEAR)
        return if (year in 1950..2049) {
            val format = SimpleDateFormat("yyMMddHHmmss'Z'", Locale.US).apply { timeZone = utc }
            tlv(0x17, format.format(date).toByteArray(Charsets.US_ASCII))
        } else {
            val format = SimpleDateFormat("yyyyMMddHHmmss'Z'", Locale.US).apply { timeZone = utc }
            tlv(0x18, format.format(date).toByteArray(Charsets.US_ASCII))
        }
    }

    private fun tlv(tag: Int, content: ByteArray): ByteArray {
        val lengthBytes = encodeLength(content.size)
        val out = ByteArrayOutputStream(1 + lengthBytes.size + content.size)
        out.write(tag)
        out.write(lengthBytes)
        out.write(content)
        return out.toByteArray()
    }

    private fun encodeLength(length: Int): ByteArray = when {
        length < 0x80 -> byteArrayOf(length.toByte())
        length <= 0xFF -> byteArrayOf(0x81.toByte(), length.toByte())
        length <= 0xFFFF -> byteArrayOf(
            0x82.toByte(),
            (length ushr 8).toByte(),
            length.toByte()
        )
        else -> byteArrayOf(
            0x83.toByte(),
            (length ushr 16).toByte(),
            (length ushr 8).toByte(),
            length.toByte()
        )
    }

    private fun concat(vararg chunks: ByteArray): ByteArray {
        var total = 0
        for (chunk in chunks) {
            total += chunk.size
        }
        val out = ByteArray(total)
        var offset = 0
        for (chunk in chunks) {
            System.arraycopy(chunk, 0, out, offset, chunk.size)
            offset += chunk.size
        }
        return out
    }
}
