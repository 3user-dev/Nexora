package com.nexora.launcher.core

import java.io.InputStreamReader

/** A program running inside the Linux container (through proot). Output is streamed as text. */
class GuestProcess(
    private val env: LinuxEnvironment,
    private val command: List<String>,
) {
    @Volatile
    private var process: Process? = null
    private var reader: Thread? = null

    val isAlive: Boolean get() = process?.isAlive ?: false

    fun start(onOutput: (String) -> Unit) {
        val builder = ProcessBuilder(command).redirectErrorStream(true)
        builder.environment().putAll(env.prootEnvironment())
        val p = builder.start()
        process = p
        p.outputStream.close() // nothing is ever typed into guest programs

        reader = Thread {
            try {
                InputStreamReader(p.inputStream, Charsets.UTF_8).use { input ->
                    val buf = CharArray(4096)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        val text = clean(String(buf, 0, n))
                        if (text.isNotEmpty()) onOutput(text)
                    }
                }
            } catch (_: Exception) {
                // stream closed
            }
        }.also {
            it.isDaemon = true
            it.start()
        }
    }

    /** Blocks until the program exits and returns its exit code. */
    fun waitFor(): Int {
        val code = process?.waitFor() ?: -1
        reader?.join(500)
        return code
    }

    fun stop() {
        process?.destroyForcibly()
    }

    private fun clean(s: String): String =
        s.replace(ANSI_CSI, "").replace(ANSI_OSC, "").replace('\r', '\n')

    private companion object {
        val ANSI_CSI = Regex("\u001B\\[[0-9;?]*[ -/]*[@-~]")
        val ANSI_OSC = Regex("\u001B\\][^\u0007]*\u0007")
    }
}
