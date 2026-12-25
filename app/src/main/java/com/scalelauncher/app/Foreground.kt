package com.scalelauncher.app

import kotlin.concurrent.thread

object Foreground {
    /** True or false when the system can tell which app is in front, otherwise null. */
    fun isInFront(shell: IShell, pkg: String): Boolean? {
        val result = shell.run(arrayOf("sh", "-c", "dumpsys activity activities | grep -E 'topResumedActivity|mResumedActivity'"))
        val resumedLines = result.lines().filter { "topResumedActivity" in it || "mResumedActivity" in it || "ResumedActivity" in it }
        if (resumedLines.isEmpty()) return null
        return resumedLines.any { line -> line.contains("$pkg/") || line.contains("$pkg ") }
    }

    @Volatile private var watch = 0

    /** Turns battery saver off about 15 seconds after the game is no longer in front. */
    fun restoreSaverAfter(pkg: String, restored: () -> Unit) {
        val mine = ++watch
        thread {
            runCatching {
                var seen = false
                var away = 0
                while (watch == mine) {
                    Thread.sleep(5000)
                    val shell = Shell.service ?: break
                    when (isInFront(shell, pkg)) {
                        true -> { seen = true; away = 0 }
                        false -> if (seen) away++
                        null -> {}
                    }
                    if (away >= 3) {
                        shell.run(GameCommands.batterySaverOff.toTypedArray())
                        restored()
                        break
                    }
                }
            }
        }
    }

    fun stopWatching() { watch++ }
}
