package com.scalelauncher.app

import android.os.Build

/** ADB shell commands for each Android version. Only the Android 14+ path has been tried on a phone. */
object GameCommands {
    /** Android 12 and 13 only accept 30% and up. */
    val minPercent: Int get() = if (Build.VERSION.SDK_INT >= 34) 10 else 30

    /** Closes cached background apps. Apps in use and foreground services are left alone. */
    val boost = listOf("am", "kill-all")

    fun apply(pkg: String, percent: Int): List<List<String>> {
        if (percent >= 100) return reset(pkg)
        val ratio = (percent / 100.0).toString()
        return when {
            Build.VERSION.SDK_INT >= 34 -> listOf(
                listOf("cmd", "game", "set", "--downscale", ratio, pkg),
                listOf("cmd", "game", "mode", "custom", pkg)
            )
            Build.VERSION.SDK_INT == 33 -> listOf(
                listOf("device_config", "put", "game_overlay", pkg, "mode=2,downscaleFactor=$ratio"),
                listOf("cmd", "game", "mode", "performance", pkg)
            )
            else -> listOf(listOf("cmd", "game", "downscale", ratio, pkg))
        }
    }

    fun reset(pkg: String): List<List<String>> = when {
        Build.VERSION.SDK_INT >= 34 -> listOf(
            listOf("cmd", "game", "reset", pkg),
            listOf("cmd", "game", "mode", "standard", pkg)
        )
        Build.VERSION.SDK_INT == 33 -> listOf(
            listOf("device_config", "delete", "game_overlay", pkg),
            listOf("cmd", "game", "mode", "standard", pkg)
        )
        else -> listOf(listOf("cmd", "game", "downscale", "disable", pkg))
    }

    /** The same commands as text for someone typing them in PowerShell. */
    fun forPc(commands: List<List<String>>, pkg: String): String =
        (commands + listOf(listOf("am", "force-stop", pkg))).joinToString("\n") { cmd ->
            ".\\adb shell " + cmd.joinToString(" ") { if (it.contains(',')) "\"$it\"" else it }
        }
}
