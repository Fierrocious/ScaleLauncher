package com.scalelauncher.app

import android.content.ContentValues
import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import org.json.JSONArray
import org.json.JSONObject

/** Saves and restores app and per-game settings as a small text file. */
object Backup {
    // These describe this phone right now, so they are not carried to another one.
    private fun skip(key: String) = key == "saverByUs" || key == "everConnected" ||
        key.startsWith("compiled:") || key.startsWith("applied:")

    private val ranges = mapOf(
        "theme" to 0..2, "style" to 0..Style.all.lastIndex, "accent" to 0..OVERLAY_COLORS.size,
        "sort" to 0..2, "path" to 0..1, "panel" to 10..28, "meterOpacity" to 20..100,
        "meterColor" to (0 until OVERLAY_COLORS.size), "meterFont" to 0..3, "meterStyle" to 0..3,
        "panelShape" to 0..3, "filterPreset" to 1..5, "crossColor" to (0 until OVERLAY_COLORS.size),
        "crossShape" to (0 until CROSSHAIR_SHAPES.size), "crossSize" to 12..64, "crossThick" to 1..8,
        "crossOpacity" to 20..80, "crossX" to -100..100, "crossY" to -100..100,
        "bubbleSize" to 36..80, "shape" to (0..SHAPES.lastIndex), "assistantStyle" to (0..1), "motion" to (0..2), "launchFx" to (0..3), "bubbleOpacity" to 10..100, "dockOpacity" to 50..100, "tintOpacity" to 0..40
    )

    /** Returns the file name saved in Downloads. */
    fun export(context: Context, prefs: SharedPreferences): String {
        val data = JSONObject()
        for ((key, value) in prefs.all) {
            if (skip(key) || value == null) continue
            val entry = JSONObject()
            when (value) {
                is Boolean -> entry.put("t", "b").put("v", value)
                is Int -> entry.put("t", "i").put("v", value)
                is Long -> entry.put("t", "l").put("v", value)
                is String -> entry.put("t", "s").put("v", value)
                is Set<*> -> entry.put("t", "set").put("v", JSONArray(value.map { it.toString() }))
                else -> continue
            }
            data.put(key, entry)
        }
        val text = JSONObject().put("app", "ScaleLauncher").put("data", data).toString(2)
        val name = "ScaleLauncher-backup-${System.currentTimeMillis() / 1000}.json"
        val details = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, "application/json")
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, details)
            ?: error("Could not create the file")
        (resolver.openOutputStream(uri) ?: error("Could not write the file")).use { it.write(text.toByteArray()) }
        return name
    }

    /** Checks every value before using it, so a damaged file cannot break the app. */
    fun import(context: Context, prefs: SharedPreferences, uri: Uri) {
        val bytes = (context.contentResolver.openInputStream(uri) ?: error("Could not open the file")).use {
            val buffer = ByteArray(512 * 1024)
            var used = 0
            while (used < buffer.size) {
                val read = it.read(buffer, used, buffer.size - used)
                if (read < 0) break
                used += read
            }
            buffer.copyOf(used)
        }
        val root = JSONObject(String(bytes))
        check(root.getString("app") == "ScaleLauncher") { "This is not a ScaleLauncher backup" }
        val data = root.getJSONObject("data")
        val packageName = Regex("[A-Za-z0-9_.]+")
        val editor = prefs.edit().clear()
        for (key in data.keys()) {
            if (skip(key)) continue
            val entry = data.getJSONObject(key)
            when (entry.getString("t")) {
                "b" -> editor.putBoolean(key, entry.getBoolean("v"))
                "i" -> {
                    val value = entry.getInt("v")
                    val range = ranges[key] ?: when {
                        key.startsWith("preset:") -> 0..3
                        key.startsWith("plays:") -> 0..Int.MAX_VALUE
                        key.endsWith("X") || key.endsWith("Y") -> -10000..10000
                        key.matches(packageName) && '.' in key -> 10..100
                        else -> null
                    }
                    if (range != null) editor.putInt(key, value.coerceIn(range.first, range.last))
                }
                "l" -> editor.putLong(key, entry.getLong("v"))
                "set" -> {
                    val list = entry.getJSONArray("v")
                    editor.putStringSet(key, (0 until list.length()).map { list.getString(it) }
                        .filter { it.matches(packageName) }.toSet())
                }
            }
        }
        editor.putBoolean("welcomed", true).apply()
    }
}
