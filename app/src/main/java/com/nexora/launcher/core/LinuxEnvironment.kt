package com.nexora.launcher.core

import android.content.Context
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.SimpleFileVisitor
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.BasicFileAttributes

/**
 * Manages the Linux root filesystem (Ubuntu) and the proot runtime that runs it.
 *
 * proot is shipped inside the APK as a native library (libproot.so) because Android
 * does not allow executing binaries that were downloaded into the app's data folder.
 */
class LinuxEnvironment(private val context: Context) {

    val rootfsDir = File(context.filesDir, "rootfs/ubuntu")
    private val tmpDir = File(context.cacheDir, "proot-tmp")
    private val passwordFile = File(context.filesDir, "display.pass")
    private val nativeDir: String get() = context.applicationInfo.nativeLibraryDir

    val prootBinary: File get() = File(nativeDir, "libproot.so")
    val prootLoader: File get() = File(nativeDir, "libproot-loader.so")

    val isProotAvailable: Boolean get() = prootBinary.exists()

    // Use a real file (not a symlink) so the check does not depend on absolute links.
    val isInstalled: Boolean get() = File(rootfsDir, "usr/bin/bash").exists()

    val desktopReady: Boolean get() = File(rootfsDir, "root/.nexora-desktop-ready").exists()

    val isSupportedDevice: Boolean get() = Build.SUPPORTED_ABIS.contains("arm64-v8a")

    // ───────────── install ─────────────

    /** Downloads and unpacks the Ubuntu base root filesystem. */
    suspend fun install(onProgress: (message: String, progress: Float?) -> Unit) =
        withContext(Dispatchers.IO) {
            if (!isSupportedDevice) {
                throw IOException("Nexora currently supports arm64 devices only.")
            }
            val archive = File(context.cacheDir, "ubuntu-base.tar.gz")
            try {
                onProgress("Downloading Ubuntu…", 0f)
                download(ROOTFS_URL, archive) { onProgress("Downloading Ubuntu…", it) }

                onProgress("Unpacking root filesystem…", null)
                if (rootfsDir.exists()) deleteTree(rootfsDir)
                rootfsDir.mkdirs()
                extract(archive, rootfsDir)

                onProgress("Configuring…", null)
                configure()
            } finally {
                archive.delete()
            }
        }

    suspend fun delete() = withContext(Dispatchers.IO) { deleteTree(rootfsDir) }

    // ───────────── guest commands ─────────────

    /** Full proot command line that starts [inner] inside the Linux root filesystem. */
    fun buildCommand(extraEnv: Map<String, String>, vararg inner: String): List<String> {
        val cmd = mutableListOf(
            prootBinary.absolutePath,
            "--kill-on-exit",
            "--link2symlink",
            "-0",
            "-r", rootfsDir.absolutePath,
            "-b", "/dev",
            "-b", "/proc",
            "-b", "/sys",
            "-w", "/root",
            "/usr/bin/env", "-i",
            "HOME=/root",
            "USER=root",
            "LOGNAME=root",
            "TERM=xterm-256color",
            "LANG=C.UTF-8",
            "PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin:/usr/games",
        )
        for ((k, v) in extraEnv) cmd.add("$k=$v")
        cmd.addAll(inner)
        return cmd
    }

    /** Environment variables for the proot process itself (not for the Linux guest). */
    fun prootEnvironment(): Map<String, String> {
        tmpDir.mkdirs()
        // PROOT_NO_SECCOMP: Android's own seccomp filter conflicts with proot's accelerator
        // on many devices and makes execve fail with "Function not implemented".
        val env = mutableMapOf(
            "PROOT_TMP_DIR" to tmpDir.absolutePath,
            "PROOT_NO_SECCOMP" to "1",
        )
        if (prootLoader.exists()) env["PROOT_LOADER"] = prootLoader.absolutePath
        return env
    }

    /** Shell script that prints what is needed to find out why proot does not start. */
    fun diagnosticCommand(): List<String> {
        val proot = prootBinary.absolutePath
        val script = buildString {
            append("echo '== device =='; getprop ro.product.model; getprop ro.build.version.release; uname -a; ")
            append("echo; echo '== native libs =='; ls -la '$nativeDir'; ")
            append("echo; echo '== loader env =='; echo \"PROOT_LOADER=\$PROOT_LOADER\"; ")
            append("echo; echo '== proot --version =='; '$proot' --version 2>&1 | head -4; ")
            append("echo; echo '== run /usr/bin/env (verbose) =='; ")
            append("'$proot' -v 4 -0 -r '${rootfsDir.absolutePath}' /usr/bin/env echo hello 2>&1 | tail -30")
        }
        return listOf("/system/bin/sh", "-c", script)
    }

    /** Copies the desktop-setup script into the container and returns the command that runs it. */
    fun prepareSetupCommand(): List<String> {
        val root = File(rootfsDir, "root").apply { mkdirs() }
        File(root, "nexora-setup.sh").writeText(readAsset("guest/setup.sh"))
        return buildCommand(emptyMap(), "/bin/bash", "/root/nexora-setup.sh")
    }

    /** Writes the display password file and the start script into the container. */
    fun writeDesktopFiles(password: String, width: Int, height: Int) {
        val root = File(rootfsDir, "root").apply { mkdirs() }
        val vncDir = File(root, ".vnc").apply { mkdirs() }

        val passwd = File(vncDir, "passwd")
        passwd.writeBytes(VncCrypto.passwordFileBytes(password))
        passwd.setReadable(false, false)
        passwd.setReadable(true, true)
        passwd.setWritable(true, true)

        val script = readAsset("guest/desktop.sh")
            .replace("@WIDTH@", width.toString())
            .replace("@HEIGHT@", height.toString())
        File(root, "nexora-desktop.sh").writeText(script)
    }

    fun desktopCommand(): List<String> = buildCommand(emptyMap(), "/bin/bash", "/root/nexora-desktop.sh")

    /** Random password for the local display connection, created once per install of the app. */
    fun displayPassword(): String {
        if (passwordFile.exists()) {
            val saved = passwordFile.readText().trim()
            if (saved.length == 8) return saved
        }
        val fresh = VncCrypto.randomPassword()
        passwordFile.writeText(fresh)
        return fresh
    }

    private fun readAsset(path: String): String =
        context.assets.open(path).bufferedReader().use { it.readText() }

    // ───────────── download / unpack ─────────────

    private fun download(url: String, target: File, onProgress: (Float?) -> Unit) {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 15_000
        conn.readTimeout = 30_000
        conn.instanceFollowRedirects = true
        try {
            if (conn.responseCode !in 200..299) {
                throw IOException("Download failed: HTTP ${conn.responseCode}")
            }
            val total = conn.contentLengthLong
            var done = 0L
            conn.inputStream.use { input ->
                FileOutputStream(target).use { output ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        output.write(buf, 0, n)
                        done += n
                        onProgress(if (total > 0) done.toFloat() / total else null)
                    }
                }
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun extract(archive: File, dest: File) {
        val destPath = dest.toPath().normalize()
        TarArchiveInputStream(
            GzipCompressorInputStream(BufferedInputStream(FileInputStream(archive)))
        ).use { tar ->
            while (true) {
                val entry = tar.nextEntry ?: break
                val name = entry.name.removePrefix("./")
                if (name.isEmpty() || name == ".") continue
                if (entry.isCharacterDevice || entry.isBlockDevice || entry.isFIFO) continue

                val outPath = destPath.resolve(name).normalize()
                if (!outPath.startsWith(destPath)) {
                    throw IOException("Blocked unsafe path in archive: $name")
                }
                val out = outPath.toFile()

                when {
                    entry.isDirectory -> out.mkdirs()

                    entry.isSymbolicLink -> {
                        out.parentFile?.mkdirs()
                        Files.deleteIfExists(outPath)
                        Files.createSymbolicLink(outPath, Paths.get(entry.linkName))
                    }

                    entry.isLink -> {
                        // Hard link: copy the already extracted file.
                        val src = destPath.resolve(entry.linkName.removePrefix("./")).normalize()
                        if (!src.startsWith(destPath)) {
                            throw IOException("Blocked unsafe link in archive: $name")
                        }
                        out.parentFile?.mkdirs()
                        Files.copy(src, outPath, StandardCopyOption.REPLACE_EXISTING)
                        if ((entry.mode and 0x49) != 0) out.setExecutable(true, false)
                    }

                    else -> {
                        out.parentFile?.mkdirs()
                        FileOutputStream(out).use { tar.copyTo(it) }
                        if ((entry.mode and 0x49) != 0) out.setExecutable(true, false)
                    }
                }
            }
        }
    }

    private fun configure() {
        // Remove first: these may be symlinks in the archive, and we must not write through them.
        for (name in listOf("etc/resolv.conf", "etc/hosts")) {
            Files.deleteIfExists(File(rootfsDir, name).toPath())
        }
        File(rootfsDir, "etc").mkdirs()
        File(rootfsDir, "etc/resolv.conf").writeText("nameserver 1.1.1.1\nnameserver 8.8.8.8\n")
        File(rootfsDir, "etc/hosts").writeText("127.0.0.1 localhost\n::1 localhost\n")

        // apt normally drops privileges to a sandbox user, which does not work under proot.
        File(rootfsDir, "etc/apt/apt.conf.d").mkdirs()
        File(rootfsDir, "etc/apt/apt.conf.d/99nexora")
            .writeText("APT::Sandbox::User \"root\";\nAcquire::Retries \"3\";\n")
        File(rootfsDir, "etc/dpkg/dpkg.cfg.d").mkdirs()
        File(rootfsDir, "etc/dpkg/dpkg.cfg.d/99nexora").writeText("force-unsafe-io\n")

        for (dir in listOf("dev", "proc", "sys", "tmp", "root")) {
            File(rootfsDir, dir).mkdirs()
        }
        File(rootfsDir, "tmp").apply {
            setReadable(true, false)
            setWritable(true, false)
            setExecutable(true, false)
        }
    }

    /** Deletes a folder without following symlinks (the rootfs contains absolute symlinks). */
    private fun deleteTree(root: File) {
        val path = root.toPath()
        if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) return
        Files.walkFileTree(path, object : SimpleFileVisitor<Path>() {
            override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                Files.delete(file)
                return FileVisitResult.CONTINUE
            }

            override fun postVisitDirectory(dir: Path, exc: IOException?): FileVisitResult {
                Files.delete(dir)
                return FileVisitResult.CONTINUE
            }
        })
    }

    companion object {
        const val DISTRO_NAME = "Ubuntu 22.04 LTS"
        const val ROOTFS_URL =
            "https://cdimage.ubuntu.com/ubuntu-base/releases/22.04/release/ubuntu-base-22.04.5-base-arm64.tar.gz"
    }
}
