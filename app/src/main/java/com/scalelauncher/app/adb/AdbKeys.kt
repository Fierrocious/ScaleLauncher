// Adapted from GameZ (https://github.com/HM-dev3/GameZ, commit 63d05d2 era), MIT License,
// Copyright (c) 2026 Hasib (HM-dev3). See THIRD_PARTY_NOTICES.md.
package com.scalelauncher.app.adb

import android.content.Context
import android.util.Base64
import java.io.File
import java.math.BigInteger
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.Principal
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.RSAPublicKeySpec
import java.security.interfaces.RSAPrivateCrtKey
import java.security.interfaces.RSAPublicKey
import java.util.Date
import org.conscrypt.Conscrypt
import javax.net.ssl.KeyManager
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.TrustManager
import javax.net.ssl.X509ExtendedKeyManager
import javax.net.ssl.X509KeyManager
import javax.net.ssl.X509TrustManager
import javax.security.auth.x500.X500Principal

class AdbKeys(context: Context) {

    private val appContext = context.applicationContext
    private val preferences = appContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
    private val privateKeyFile = File(appContext.noBackupFilesDir, PRIVATE_KEY_FILE)
    private val certificateFile = File(appContext.noBackupFilesDir, CERTIFICATE_FILE)
    private val lock = Any()

    @Volatile
    private var cachedMaterial: KeyMaterial? = null

    val isPaired: Boolean
        get() = preferences.getBoolean(KEY_PAIRED, false)

    val publicKeyPayload: ByteArray
        get() = encodeRsaPublicKey(material().publicKey)

    val publicKeyString: String
        get() = Base64.encodeToString(publicKeyPayload, Base64.NO_WRAP) + " " + KEY_NAME

    fun markPaired() {
        preferences.edit().putBoolean(KEY_PAIRED, true).commit()
    }

    fun clearPaired() {
        preferences.edit().putBoolean(KEY_PAIRED, false).commit()
    }

    fun signToken(token: ByteArray): ByteArray {
        val signature = Signature.getInstance("SHA1withRSA")
        signature.initSign(material().keyPair.private)
        signature.update(token)
        return signature.sign()
    }

    fun sslContext(): SSLContext {
        val keyMaterial = material()
        val keyManager = DirectKeyManager(keyMaterial.keyPair.private, keyMaterial.certificate)
        val trustManager = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }
        // adbd proves itself through the pairing secret, and we only ever dial this device (loopback).
        val context = SSLContext.getInstance("TLSv1.3", Conscrypt.newProvider())
        context.init(arrayOf<KeyManager>(keyManager), arrayOf<TrustManager>(trustManager), SecureRandom())
        return context
    }

    fun diagnosticSummary(): String {
        val keyExists = privateKeyFile.exists()
        val certExists = certificateFile.exists()
        val certValid = if (cachedMaterial != null) {
            true
        } else if (keyExists && certExists) {
            isStoredCertificateValid()
        } else {
            false
        }
        return "key=$keyExists cert=$certExists paired=$isPaired certValid=$certValid"
    }

    private fun isStoredCertificateValid(): Boolean = runCatching {
        val privateKey = KeyFactory.getInstance("RSA")
            .generatePrivate(PKCS8EncodedKeySpec(privateKeyFile.readBytes()))
        val publicKey = rsaPublicFromPrivate(privateKey) ?: return@runCatching false
        val certificate = CertificateFactory.getInstance("X.509")
            .generateCertificate(certificateFile.inputStream()) as X509Certificate
        val certPublic = certificate.publicKey as? RSAPublicKey ?: return@runCatching false
        if (certPublic.modulus != publicKey.modulus || certPublic.publicExponent != publicKey.publicExponent) {
            return@runCatching false
        }
        if (certificate.subjectX500Principal.getName(X500Principal.CANONICAL) != expectedSubject(publicKey)) {
            return@runCatching false
        }
        certificate.verify(publicKey)
        true
    }.getOrDefault(false)

    private fun material(): KeyMaterial {
        cachedMaterial?.let { return it }
        synchronized(lock) {
            cachedMaterial?.let { return it }
            val loaded = loadKeyMaterial() ?: generateKeyMaterial()
            cachedMaterial = loaded
            return loaded
        }
    }

    private fun loadKeyMaterial(): KeyMaterial? {
        if (!privateKeyFile.exists() || !certificateFile.exists()) {
            return null
        }
        return runCatching {
            val privateKey = KeyFactory.getInstance("RSA")
                .generatePrivate(PKCS8EncodedKeySpec(privateKeyFile.readBytes()))
            val certificate = CertificateFactory.getInstance("X.509")
                .generateCertificate(certificateFile.inputStream()) as X509Certificate
            val certPublic = runCatching { certificate.publicKey as? RSAPublicKey }.getOrNull()
            val publicKey = rsaPublicFromPrivate(privateKey) ?: certPublic ?: return null
            val keyPair = KeyPair(publicKey, privateKey)
            val publicMatches = certPublic != null &&
                certPublic.modulus == publicKey.modulus &&
                certPublic.publicExponent == publicKey.publicExponent
            val subjectMatches = certificate.subjectX500Principal.getName(X500Principal.CANONICAL) ==
                expectedSubject(publicKey)
            val signatureValid = runCatching {
                certificate.verify(publicKey)
                true
            }.getOrDefault(false)
            if (!publicMatches || !subjectMatches || !signatureValid) {
                val renewed = issueCertificate(keyPair)
                storeKeyMaterial(renewed)
                return@runCatching renewed
            }
            KeyMaterial(keyPair = keyPair, certificate = certificate, publicKey = publicKey)
        }.getOrNull()
    }

    private fun rsaPublicFromPrivate(privateKey: PrivateKey): RSAPublicKey? {
        val crt = privateKey as? RSAPrivateCrtKey ?: return null
        return runCatching {
            KeyFactory.getInstance("RSA")
                .generatePublic(RSAPublicKeySpec(crt.modulus, crt.publicExponent)) as RSAPublicKey
        }.getOrNull()
    }

    private fun generateKeyMaterial(): KeyMaterial {
        val generator = KeyPairGenerator.getInstance("RSA")
        generator.initialize(2048, SecureRandom())
        val keyPair = generator.generateKeyPair()
        val material = issueCertificate(keyPair)
        storeKeyMaterial(material)
        clearPaired()
        return material
    }

    private fun issueCertificate(keyPair: KeyPair): KeyMaterial {
        val now = System.currentTimeMillis()
        val publicKey = keyPair.public as RSAPublicKey
        val subject = expectedSubject(publicKey)
        val certificate = AdbX509CertificateBuilder.createSelfSigned(
            keyPair = keyPair,
            subject = X500Principal(subject),
            notBefore = Date(now - DAY_MILLIS),
            notAfter = Date(now + TEN_YEARS_MILLIS)
        )
        return KeyMaterial(keyPair, certificate, publicKey)
    }

    private fun storeKeyMaterial(material: KeyMaterial) {
        privateKeyFile.writeBytes(material.keyPair.private.encoded)
        certificateFile.writeBytes(material.certificate.encoded)
    }

    private fun expectedSubject(publicKey: RSAPublicKey): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(publicKey.encoded)
        val hex = digest.joinToString("") { String.format("%02X", it) }
        return X500Principal("O=$ADB_KEY_IDENTIFIER, CN=$hex")
            .getName(X500Principal.CANONICAL)
    }

    internal fun encodeRsaPublicKey(publicKey: RSAPublicKey): ByteArray {
        val modulus = publicKey.modulus
        val exponent = publicKey.publicExponent
        val modulusBytes = toFixedLength(modulus, MODULUS_BYTES)
        val reversedModulus = modulusBytes.reversedArray()
        val r = BigInteger.ONE.shiftLeft(MODULUS_BITS)
        val rSquared = r.multiply(r).mod(modulus)
        val rrBytes = toFixedLength(rSquared, MODULUS_BYTES).reversedArray()
        val r32 = BigInteger.ONE.shiftLeft(32)
        val n0Inv = modulus.modInverse(r32).negate().mod(r32).toInt()
        val buffer = ByteBuffer.allocate(ENCODED_KEY_SIZE).order(ByteOrder.LITTLE_ENDIAN)
        buffer.putInt(MODULUS_BITS / 32)
        buffer.putInt(n0Inv)
        buffer.put(reversedModulus)
        buffer.put(rrBytes)
        buffer.putInt(exponent.toInt())
        return buffer.array()
    }

    private fun toFixedLength(value: BigInteger, length: Int): ByteArray {
        val raw = value.toByteArray()
        val sourceOffset = if (raw.isNotEmpty() && raw[0] == 0.toByte()) 1 else 0
        val sourceLength = raw.size - sourceOffset
        require(sourceLength <= length)
        val result = ByteArray(length)
        System.arraycopy(raw, sourceOffset, result, length - sourceLength, sourceLength)
        return result
    }

    private data class KeyMaterial(
        val keyPair: KeyPair,
        val certificate: X509Certificate,
        val publicKey: RSAPublicKey
    )

    private class DirectKeyManager(
        private val privateKey: PrivateKey,
        private val certificate: X509Certificate
    ) : X509ExtendedKeyManager() {

        override fun getClientAliases(keyType: String?, issuers: Array<out Principal>?): Array<String> =
            arrayOf(ALIAS)

        override fun chooseClientAlias(
            keyType: Array<out String>?,
            issuers: Array<out Principal>?,
            socket: java.net.Socket?
        ): String = ALIAS

        override fun chooseEngineClientAlias(
            keyType: Array<out String>?,
            issuers: Array<out Principal>?,
            engine: SSLEngine?
        ): String = ALIAS

        override fun getServerAliases(keyType: String?, issuers: Array<out Principal>?): Array<String>? =
            null

        override fun chooseServerAlias(
            keyType: String?,
            issuers: Array<out Principal>?,
            socket: java.net.Socket?
        ): String? = null

        override fun chooseEngineServerAlias(
            keyType: String?,
            issuers: Array<out Principal>?,
            engine: SSLEngine?
        ): String? = null

        override fun getCertificateChain(alias: String?): Array<X509Certificate> =
            arrayOf(certificate)

        override fun getPrivateKey(alias: String?): PrivateKey = privateKey
    }

    companion object {
        private const val PREFERENCES_NAME = "adb_identity"
        private const val KEY_PAIRED = "paired"
        private const val PRIVATE_KEY_FILE = "scalelauncher_adb.key"
        private const val CERTIFICATE_FILE = "scalelauncher_adb.crt"
        private const val ALIAS = "scalelauncher-adb"
        private const val KEY_NAME = "scalelauncher@android"
        private const val ADB_KEY_IDENTIFIER = "AdbKey-0"
        private const val MODULUS_BITS = 2048
        private const val MODULUS_BYTES = 256
        private const val ENCODED_KEY_SIZE = 524
        private const val DAY_MILLIS = 86_400_000L
        private const val TEN_YEARS_MILLIS = 315_360_000_000L
    }
}
