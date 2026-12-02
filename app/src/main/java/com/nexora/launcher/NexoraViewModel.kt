package com.nexora.launcher

import android.app.Application
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.nexora.launcher.core.AppEntry
import com.nexora.launcher.core.AppStore
import com.nexora.launcher.core.GuestProcess
import com.nexora.launcher.core.LinuxEnvironment
import com.nexora.launcher.core.RfbClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean

class NexoraViewModel(app: Application) : AndroidViewModel(app) {

    val env = LinuxEnvironment(app)
    private val store = AppStore(app)

    // ───────────── observable state ─────────────

    val apps = mutableStateListOf<AppEntry>().apply { addAll(store.load()) }

    val prootAvailable: Boolean get() = env.isProotAvailable

    var installed by mutableStateOf(env.isInstalled)
        private set

    var desktopReady by mutableStateOf(env.desktopReady)
        private set

    var installState by mutableStateOf<InstallState>(InstallState.Idle)
        private set

    var setupRunning by mutableStateOf(false)
        private set

    var setupLog by mutableStateOf("")
        private set

    var setupError by mutableStateOf<String?>(null)
        private set

    var desktopState by mutableStateOf<DesktopState>(DesktopState.Stopped)
        private set

    /** True while the full-screen desktop view is on screen. */
    var desktopOpen by mutableStateOf(false)
        private set

    /** Changes whenever the display has new pixels; the desktop view redraws on it. */
    var frameTick by mutableIntStateOf(0)
        private set

    // ───────────── internals ─────────────

    private var client: RfbClient? = null
    val display: RfbClient? get() = client

    private var desktopProcess: GuestProcess? = null
    private var setupProcess: GuestProcess? = null
    private val appProcesses = mutableListOf<GuestProcess>()
    private val pendingLaunches = mutableListOf<AppEntry>()
    private var desktopLog = ""

    private val mainHandler = Handler(Looper.getMainLooper())
    private val frameScheduled = AtomicBoolean(false)

    private val rfbListener = object : RfbClient.Listener {
        override fun onFrame() {
            if (frameScheduled.compareAndSet(false, true)) {
                mainHandler.post {
                    frameScheduled.set(false)
                    frameTick++
                }
            }
        }

        override fun onClosed(client: RfbClient, reason: String?) {
            mainHandler.post { onDisplayClosed(client, reason) }
        }
    }

    // ───────────── install Linux ─────────────

    fun installLinux() {
        if (installState is InstallState.Running) return
        viewModelScope.launch {
            installState = InstallState.Running("Starting…", null)
            try {
                env.install { message, progress ->
                    viewModelScope.launch(Dispatchers.Main) {
                        installState = InstallState.Running(message, progress)
                    }
                }
                installed = env.isInstalled
                desktopReady = env.desktopReady
                installState = InstallState.Idle
            } catch (e: Exception) {
                installState = InstallState.Failed(e.message ?: e.toString())
            }
        }
    }

    fun deleteLinux() {
        stopDesktop()
        setupProcess?.stop()
        viewModelScope.launch {
            try {
                env.delete()
            } catch (e: Exception) {
                installState = InstallState.Failed(e.message ?: e.toString())
            }
            installed = env.isInstalled
            desktopReady = env.desktopReady
            setupLog = ""
            setupError = null
        }
    }

    // ───────────── desktop packages and extra software ─────────────

    fun prepareDesktop() {
        if (setupRunning || !installed || !prootAvailable) return
        runGuestJob({ env.prepareSetupCommand() }) { code ->
            desktopReady = env.desktopReady
            if (code != 0 || !desktopReady) {
                setupError = "Setup failed (exit code $code). Check your connection and try again."
            }
        }
    }

    /** Prints technical details about proot into the log card. */
    fun runDiagnostics() {
        if (setupRunning || !prootAvailable) return
        runGuestJob({ env.diagnosticCommand() }) { }
    }

    /** Installs Ubuntu packages (e.g. games). Returns an error text, or null if the job started. */
    fun installPackages(input: String): String? {
        val names = input.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (names.isEmpty() || names.size > 10) return "Enter 1 to 10 package names."
        if (names.any { !PACKAGE_NAME.matches(it) }) return "Package names use lowercase letters, digits, - + . only."
        if (!desktopReady || !prootAvailable) return "Prepare the desktop first."
        if (setupRunning) return "Another job is running."
        runGuestJob({
            env.buildCommand(
                mapOf("DEBIAN_FRONTEND" to "noninteractive"),
                "/usr/bin/apt-get", "install", "-y", "--no-install-recommends", *names.toTypedArray(),
            )
        }) { code ->
            if (code != 0) setupError = "Installation failed (apt-get exit code $code). Check the package name."
        }
        return null
    }

    private fun runGuestJob(command: () -> List<String>, onDone: (Int) -> Unit) {
        setupRunning = true
        setupLog = ""
        setupError = null
        viewModelScope.launch {
            val code = withContext(Dispatchers.IO) {
                try {
                    val p = GuestProcess(env, command())
                    setupProcess = p
                    p.start { chunk -> viewModelScope.launch(Dispatchers.Main) { appendSetup(chunk) } }
                    p.waitFor()
                } catch (e: Exception) {
                    viewModelScope.launch(Dispatchers.Main) { appendSetup("\n${e.message}\n") }
                    -1
                }
            }
            setupProcess = null
            setupRunning = false
            onDone(code)
        }
    }

    private fun appendSetup(text: String) {
        setupLog = (setupLog + text).takeLast(MAX_LOG_CHARS)
    }

    // ───────────── desktop ─────────────

    /** Shows the desktop; starts it first if needed. */
    fun startDesktop() {
        if (!installed || !desktopReady || !prootAvailable) return
        desktopOpen = true
        if (desktopState is DesktopState.Starting || desktopState is DesktopState.Running) return

        desktopLog = ""
        desktopState = DesktopState.Starting("Starting display server…")
        viewModelScope.launch {
            try {
                val pass = env.displayPassword()
                val process = GuestProcess(env, env.desktopCommand())
                withContext(Dispatchers.IO) {
                    env.writeDesktopFiles(pass, DESKTOP_WIDTH, DESKTOP_HEIGHT)
                    process.start { chunk -> viewModelScope.launch(Dispatchers.Main) { appendDesktopLog(chunk) } }
                }
                desktopProcess = process
                viewModelScope.launch(Dispatchers.IO) {
                    val code = process.waitFor()
                    withContext(Dispatchers.Main) { onDesktopExited(process, code) }
                }

                desktopState = DesktopState.Starting("Connecting to the display…")
                val rfb = connectWithRetry(pass, process)
                if (desktopProcess !== process) {
                    rfb.close()
                    return@launch
                }
                client = rfb
                desktopState = DesktopState.Running

                val toRun = pendingLaunches.toList()
                pendingLaunches.clear()
                toRun.forEach { runApp(it) }
            } catch (e: Exception) {
                if (desktopState !is DesktopState.Failed && desktopState !is DesktopState.Stopped) {
                    val tail = desktopLog.takeLast(500).trim()
                    teardown()
                    desktopState = DesktopState.Failed(
                        (e.message ?: e.toString()) + if (tail.isNotEmpty()) "\n\n$tail" else ""
                    )
                }
            }
        }
    }

    private suspend fun connectWithRetry(pass: String, process: GuestProcess): RfbClient =
        withContext(Dispatchers.IO) {
            var lastError: String? = null
            repeat(CONNECT_ATTEMPTS) {
                if (!process.isAlive) throw IOException("The desktop process stopped before the display was ready.")
                val rfb = RfbClient("127.0.0.1", VNC_PORT, pass, rfbListener)
                try {
                    rfb.connect()
                    return@withContext rfb
                } catch (e: IOException) {
                    lastError = e.message
                    rfb.close()
                }
                delay(1000)
            }
            throw IOException("Could not connect to the display (${lastError ?: "timeout"}).")
        }

    /** Hides the desktop view but keeps everything running. */
    fun closeDesktopView() {
        desktopOpen = false
    }

    fun stopDesktop() {
        teardown()
        desktopState = DesktopState.Stopped
        desktopOpen = false
    }

    private fun teardown() {
        client?.close()
        client = null
        synchronized(appProcesses) {
            appProcesses.forEach { it.stop() }
            appProcesses.clear()
        }
        pendingLaunches.clear()
        desktopProcess?.stop()
        desktopProcess = null
    }

    private fun onDesktopExited(process: GuestProcess, code: Int) {
        if (desktopProcess !== process) return
        val tail = desktopLog.takeLast(500).trim()
        teardown()
        desktopState = DesktopState.Failed(
            "The desktop stopped (exit code $code)." + if (tail.isNotEmpty()) "\n\n$tail" else ""
        )
    }

    private fun onDisplayClosed(closedClient: RfbClient, reason: String?) {
        if (client !== closedClient) return
        teardown()
        desktopState = DesktopState.Failed("Display connection lost" + (reason?.let { ": $it" } ?: "."))
    }

    private fun appendDesktopLog(text: String) {
        desktopLog = (desktopLog + text).takeLast(MAX_LOG_CHARS)
    }

    // ───────────── apps and games ─────────────

    fun launchApp(app: AppEntry) {
        if (!installed || !desktopReady || !prootAvailable) return
        if (desktopState is DesktopState.Running) {
            desktopOpen = true
            runApp(app)
        } else {
            pendingLaunches.add(app)
            startDesktop()
        }
    }

    private fun runApp(app: AppEntry) {
        val p = GuestProcess(
            env,
            env.buildCommand(
                mapOf("DISPLAY" to ":1", "XDG_RUNTIME_DIR" to "/tmp/runtime-root"),
                "/bin/bash", "-c", "exec " + app.command,
            ),
        )
        synchronized(appProcesses) { appProcesses.add(p) }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                p.start { }
                p.waitFor()
            } catch (_: Exception) {
            }
            synchronized(appProcesses) { appProcesses.remove(p) }
        }
    }

    fun addApp(name: String, command: String) {
        apps.add(AppEntry(name.trim(), command.trim()))
        store.save(apps.toList())
    }

    fun removeApp(app: AppEntry) {
        apps.remove(app)
        store.save(apps.toList())
    }

    override fun onCleared() {
        teardown()
        setupProcess?.stop()
        super.onCleared()
    }

    companion object {
        const val DESKTOP_WIDTH = 1280
        const val DESKTOP_HEIGHT = 720
        private const val VNC_PORT = 5901
        private const val CONNECT_ATTEMPTS = 120
        private const val MAX_LOG_CHARS = 20_000
        private val PACKAGE_NAME = Regex("^[a-z0-9][a-z0-9+.\\-]{1,63}$")
    }
}
