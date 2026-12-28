package com.scalelauncher.app

import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue

/** SharedPreferences that Compose can watch: any read is redrawn after any edit. */
class Prefs(val raw: SharedPreferences) {
    private var version by mutableIntStateOf(0)

    /** Read this to redraw when anything changes. */
    val revision: Int get() = version

    private fun <T> watch(read: () -> T): T {
        @Suppress("UNUSED_VARIABLE") val seen = version
        return read()
    }

    fun int(key: String, fallback: Int) = watch { raw.getInt(key, fallback) }
    fun bool(key: String, fallback: Boolean = false) = watch { raw.getBoolean(key, fallback) }
    fun long(key: String) = watch { raw.getLong(key, 0L) }
    fun string(key: String): String? = watch { raw.getString(key, null) }
    fun set(key: String): Set<String> = watch { raw.getStringSet(key, emptySet())!!.toSet() }

    fun edit(block: SharedPreferences.Editor.() -> Unit) {
        raw.edit().apply(block).apply()
        touch()
    }

    /** Call after something outside [edit] changed what the screen shows. */
    fun touch() { version++ }
}
