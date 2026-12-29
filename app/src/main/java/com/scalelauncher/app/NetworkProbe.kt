package com.scalelauncher.app

import java.net.HttpURLConnection
import java.net.URL

/** Small, bounded network probes. Work is always called off the UI thread. */
object NetworkProbe {
    data class Result(val pingMs: Long?, val downloadMbps: Double?, val uploadMbps: Double?, val jitterMs: Double?)

    fun ping(): Long? = runCatching {
        val connection = (URL("https://www.cloudflare.com/cdn-cgi/trace").openConnection() as HttpURLConnection).apply {
            requestMethod = "HEAD"
            connectTimeout = 2500
            readTimeout = 2500
            useCaches = false
        }
        val start = System.nanoTime()
        try {
            connection.connect()
            connection.responseCode
            ((System.nanoTime() - start) / 1_000_000L).coerceAtLeast(1L)
        } finally { connection.disconnect() }
    }.getOrNull()

    fun test(): Result {
        val samples = mutableListOf<Long>()
        repeat(5) { ping()?.let { samples += it } }
        val jitter = if (samples.size >= 2) {
            val deltas = samples.zipWithNext { a, b -> kotlin.math.abs(b - a).toDouble() }
            deltas.average()
        } else null
        val downBytes = 2 * 1024 * 1024
        val downStart = System.nanoTime()
        val down = runCatching {
            val c = (URL("https://speed.cloudflare.com/__down?bytes=$downBytes").openConnection() as HttpURLConnection).apply {
                connectTimeout = 8000; readTimeout = 12000; useCaches = false
            }
            try { c.inputStream.use { input -> val buffer = ByteArray(32 * 1024); var total = 0L; while (true) { val n = input.read(buffer); if (n < 0) break; total += n }; total } }
            finally { c.disconnect() }
        }.getOrNull()
        val downSeconds = (System.nanoTime() - downStart) / 1_000_000_000.0
        val downMbps = down?.takeIf { it > 0 && downSeconds > 0 }?.let { it * 8.0 / downSeconds / 1_000_000.0 }

        val uploadBytes = ByteArray(512 * 1024)
        val upStart = System.nanoTime()
        val up = runCatching {
            val c = (URL("https://speed.cloudflare.com/__up").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"; doOutput = true; connectTimeout = 8000; readTimeout = 12000
                setRequestProperty("Content-Type", "application/octet-stream")
                setFixedLengthStreamingMode(uploadBytes.size)
            }
            try { c.outputStream.use { it.write(uploadBytes) }; c.responseCode in 200..299 }
            finally { c.disconnect() }
        }.getOrDefault(false)
        val upSeconds = (System.nanoTime() - upStart) / 1_000_000_000.0
        val upMbps = if (up && upSeconds > 0) uploadBytes.size * 8.0 / upSeconds / 1_000_000.0 else null
        return Result(samples.minOrNull(), downMbps, upMbps, jitter)
    }
}
