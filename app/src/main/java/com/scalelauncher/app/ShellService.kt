package com.scalelauncher.app

import kotlin.system.exitProcess

/** Runs inside the Shizuku process with ADB shell permission. */
class ShellService : IShell.Stub() {
    override fun destroy() { exitProcess(0) }

    override fun run(command: Array<String>): String {
        val process = ProcessBuilder(*command).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        val code = process.waitFor()
        return "$code\n$output"
    }
}
