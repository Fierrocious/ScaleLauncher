package com.scalelauncher.app.adb

import java.math.BigInteger
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * The client ("alice") side of BoringSSL's SPAKE2 over edwards25519, which Android's
 * pairing server uses. Written from BoringSSL's crypto/curve25519/spake25519.cc and
 * checked against it. Plain BigInteger maths: it runs once per pairing, on a one-time code.
 */
class Spake2(password: ByteArray, random: ByteArray = ByteArray(64).also { SecureRandom().nextBytes(it) }) {
    private class Point(val x: BigInteger, val y: BigInteger, val z: BigInteger, val t: BigInteger)

    private val passwordHash = sha512(password)
    private val privateKey = le(random).mod(L).shiftLeft(3)
    /** Adds multiples of the group order until the low three bits are clear, as BoringSSL does. */
    private val passwordScalar = run {
        var w = le(passwordHash).mod(L)
        var order = L
        for (bit in 0..2) {
            if (w.testBit(bit)) w += order
            order = order.shiftLeft(1)
        }
        w
    }

    val message: ByteArray = encode(add(multiply(BASE, privateKey), multiply(M, passwordScalar)))

    /** Returns the 64 byte shared key, or null when the server's message is not a curve point. */
    fun process(theirs: ByteArray): ByteArray? {
        if (theirs.size != 32) return null
        val their = decode(theirs) ?: return null
        val unmasked = add(their, negate(multiply(N, passwordScalar)))
        val shared = encode(multiply(unmasked, privateKey))
        val hash = MessageDigest.getInstance("SHA-512")
        for (part in listOf(CLIENT, SERVER, message, theirs, shared, passwordHash)) {
            var length = part.size.toLong()
            val prefix = ByteArray(8)
            for (i in 0..7) { prefix[i] = length.toByte(); length = length ushr 8 }
            hash.update(prefix)
            hash.update(part)
        }
        return hash.digest()
    }

    private companion object {
        val CLIENT = "adb pair client\u0000".toByteArray()
        val SERVER = "adb pair server\u0000".toByteArray()
        val P: BigInteger = BigInteger.ONE.shiftLeft(255) - BigInteger.valueOf(19)
        val L: BigInteger = BigInteger.ONE.shiftLeft(252) + BigInteger("27742317777372353535851937790883648493")
        val D: BigInteger = (BigInteger.valueOf(-121665) * BigInteger.valueOf(121666).modInverse(P)).mod(P)
        val SQRT_M1: BigInteger = BigInteger.valueOf(2).modPow((P - BigInteger.ONE).shiftRight(2), P)
        val ZERO = Point(BigInteger.ZERO, BigInteger.ONE, BigInteger.ONE, BigInteger.ZERO)
        val BASE = decode(hex("5866666666666666666666666666666666666666666666666666666666666666"))!!
        val M = decode(hex("5ada7e4bf6ddd9adb6626d32131c6b5c51a1e347a3478f53cfcf441b88eed12e"))!!
        val N = decode(hex("10e3df0ae37d8e7a99b5fe74b44672103dbddcbd06af680d71329a11693bc778"))!!

        fun hex(s: String) = ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
        fun sha512(data: ByteArray): ByteArray = MessageDigest.getInstance("SHA-512").digest(data)
        fun le(bytes: ByteArray) = BigInteger(1, bytes.reversedArray())

        fun add(a: Point, b: Point): Point {
            val aa = (a.y - a.x) * (b.y - b.x)
            val bb = (a.y + a.x) * (b.y + b.x)
            val c = a.t * b.t * D * BigInteger.valueOf(2)
            val d = a.z * b.z * BigInteger.valueOf(2)
            val e = bb - aa
            val f = d - c
            val g = d + c
            val h = bb + aa
            return Point((e * f).mod(P), (g * h).mod(P), (f * g).mod(P), (e * h).mod(P))
        }

        fun negate(a: Point) = Point((P - a.x).mod(P), a.y, a.z, (P - a.t).mod(P))

        fun multiply(point: Point, scalar: BigInteger): Point {
            var result = ZERO
            for (i in scalar.bitLength() - 1 downTo 0) {
                result = add(result, result)
                if (scalar.testBit(i)) result = add(result, point)
            }
            return result
        }

        fun encode(p: Point): ByteArray {
            val inverse = p.z.modInverse(P)
            val x = (p.x * inverse).mod(P)
            var y = (p.y * inverse).mod(P)
            if (x.testBit(0)) y = y.setBit(255)
            val big = y.toByteArray()
            val out = ByteArray(32)
            for (i in 0 until minOf(32, big.size)) out[i] = big[big.size - 1 - i]
            return out
        }

        fun decode(bytes: ByteArray): Point? {
            val raw = le(bytes)
            val sign = raw.testBit(255)
            val y = raw.clearBit(255).mod(P)
            val y2 = y * y
            val u = (y2 - BigInteger.ONE).mod(P)
            val v = (D * y2 + BigInteger.ONE).mod(P)
            val x2 = (u * v.modInverse(P)).mod(P)
            var x = x2.modPow((P + BigInteger.valueOf(3)).shiftRight(3), P)
            if ((x * x - x2).mod(P).signum() != 0) x = (x * SQRT_M1).mod(P)
            if ((x * x - x2).mod(P).signum() != 0) return null
            if (x.testBit(0) != sign) x = (P - x).mod(P)
            return Point(x, y, BigInteger.ONE, (x * y).mod(P))
        }
    }
}
