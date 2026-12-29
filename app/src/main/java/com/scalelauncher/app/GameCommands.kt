package com.scalelauncher.app

import android.os.Build

/** ADB shell commands for supported resolution scaling and performance presets. */
object GameCommands {
    val minPercent: Int get() = if (Build.VERSION.SDK_INT >= 34) 10 else 30
    /** Game Mode does not exist before Android 12. */
    val scalingSupported: Boolean get() = Build.VERSION.SDK_INT >= 31

    fun apply(pkg: String, percent: Int): List<List<String>> {
        if (!scalingSupported) return emptyList()
        val scaled = percent < 100
        if (!scaled) return reset(pkg)
        val ratio = (percent / 100.0).toString()
        return when {
            Build.VERSION.SDK_INT >= 34 -> {
                val set = mutableListOf("cmd", "game", "set")
                if (scaled) set += listOf("--downscale", ratio)
                set += pkg
                reset(pkg) + listOf(set, listOf("cmd", "game", "mode", "custom", pkg))
            }
            Build.VERSION.SDK_INT == 33 -> {
                val config = "mode=2,downscaleFactor=$ratio"
                listOf(
                    listOf("device_config", "put", "game_overlay", pkg, config),
                    listOf("cmd", "game", "mode", "performance", pkg)
                )
            }
            else -> listOf(listOf("cmd", "game", "downscale", ratio, pkg))
        }
    }

    fun reset(pkg: String): List<List<String>> = when {
        !scalingSupported -> emptyList()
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

    val batterySaverOn = listOf("cmd", "power", "set-mode", "1")
    val batterySaverOff = listOf("cmd", "power", "set-mode", "0")

    fun compile(pkg: String) = listOf("cmd", "package", "compile", "-m", "speed", "-f", pkg)

    fun forPc(commands: List<List<String>>, pkg: String): String =
        (commands + listOf(listOf("am", "force-stop", pkg))).joinToString("\n") { cmd ->
            ".\\adb shell " + cmd.joinToString(" ") { if (it.contains(',')) "\"$it\"" else it }
        }
}
