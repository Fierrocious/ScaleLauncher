package com.scalelauncher.app.boost

import java.util.Base64

/** What the engine needs from the phone. */
interface Sys {
    val hasShell: Boolean
    /** Success flag and output, or null when there is no ADB or Shizuku shell. */
    fun shell(command: List<String>): Pair<Boolean, String>?
    fun get(namespace: String, key: String): String?
    /** A null value deletes the setting. */
    fun put(namespace: String, key: String, value: String?): Boolean
}

/** One reversible modification. Either a setting (namespace/key) or a pair of commands. */
data class Change(
    val id: String,
    val namespace: String = "",
    val key: String = "",
    val original: String? = null,
    val target: String? = null,
    val apply: List<String> = emptyList(),
    val undo: List<String> = emptyList(),
    /** [MANUAL] survives the end of a game; anything else is undone when the session ends. */
    val owner: String = "",
    val tweak: String = ""
) {
    val isSetting get() = key.isNotEmpty()

    fun encode(): String = listOf(
        id, namespace, key, original, target, apply.joinToString("\u001f"), undo.joinToString("\u001f"), owner, tweak
    ).joinToString("\t") { if (it == null) "-" else "=" + Base64.getEncoder().encodeToString(it.toByteArray()) }

    companion object {
        const val MANUAL = "manual"

        fun decode(line: String): Change? = runCatching {
            val f = line.split("\t").map { if (it == "-") null else String(Base64.getDecoder().decode(it.drop(1))) }
            fun list(s: String?) = if (s.isNullOrEmpty()) emptyList() else s.split("\u001f")
            Change(f[0]!!, f[1]!!, f[2]!!, f[3], f[4], list(f[5]), list(f[6]), f[7]!!, f[8]!!)
        }.getOrNull()
    }
}

/** Where the journal is kept. [write] must be durable before it returns. */
interface JournalStore {
    fun read(): String
    fun write(text: String)
}

class Engine(private val sys: Sys, private val store: JournalStore) {
    fun pending(): List<Change> = synchronized(LOCK) { store.read().lines().mapNotNull(Change::decode) }

    private fun save(list: List<Change>) = store.write(list.joinToString("\n") { it.encode() })

    /**
     * Records the original, then modifies. Returns false if the modification did not take,
     * in which case it is rolled back (or kept in the journal if the rollback failed too).
     */
    fun apply(change: Change): Boolean = synchronized(LOCK) {
        val before = pending()
        val existing = before.firstOrNull { it.id == change.id }
        // The first snapshot is the real original; never overwrite it with our own value.
        val entry = if (existing == null) change else change.copy(original = existing.original, undo = existing.undo)
        save(before.filter { it.id != change.id } + entry)
        if (run(entry)) return true
        if (undo(entry)) save(pending().filter { it.id != entry.id })
        false
    }

    private fun run(change: Change): Boolean = runCatching {
        if (change.isSetting) {
            sys.put(change.namespace, change.key, change.target) && sys.get(change.namespace, change.key) == change.target
        } else sys.shell(change.apply)?.first == true
    }.getOrDefault(false)

    private fun undo(change: Change): Boolean = runCatching {
        if (change.isSetting) {
            sys.put(change.namespace, change.key, change.original) &&
                sys.get(change.namespace, change.key) == change.original
        } else sys.shell(change.undo)?.first == true
    }.getOrDefault(false)

    /** Restores matching entries, newest first. Returns those that could not be restored yet. */
    fun restore(match: (Change) -> Boolean = { true }): List<Change> = synchronized(LOCK) {
        val failed = mutableListOf<Change>()
        for (change in pending().filter(match).asReversed()) {
            if (undo(change)) save(pending().filter { it.id != change.id })
            else failed += change
        }
        failed
    }

    fun forget(id: String) = synchronized(LOCK) { save(pending().filter { it.id != id }) }

    /** The player changed these by hand: stop re-applying them, but still restore the original later. */
    fun release(vararg ids: String) = synchronized(LOCK) {
        save(pending().map { if (it.id in ids) it.copy(target = null) else it })
    }

    /** Re-applies settings that the manufacturer changed back, typically while a game launches. */
    fun reapply(): Int = synchronized(LOCK) {
        pending().count { it.isSetting && it.target != null && sys.get(it.namespace, it.key) != it.target && run(it) }
    }

    private companion object { val LOCK = Any() }
}
