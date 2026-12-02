package com.nexora.launcher.core

import android.graphics.Bitmap
import android.graphics.Color
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.ByteBuffer
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException

/** Wrong display password. Not retried. */
class RfbAuthException(message: String) : Exception(message)

/**
 * Minimal VNC (RFB 3.8) client that draws the Linux desktop into a [Bitmap].
 * Supports password authentication, Raw and CopyRect encodings, mouse and keyboard.
 */
class RfbClient(
    private val host: String,
    private val port: Int,
    private val password: String,
    private val listener: Listener,
) {
    interface Listener {
        fun onFrame()
        fun onClosed(client: RfbClient, reason: String?)
    }

    @Volatile
    var bitmap: Bitmap? = null
        private set

    @Volatile
    var width: Int = 0
        private set

    @Volatile
    var height: Int = 0
        private set

    private var socket: Socket? = null
    private var input: DataInputStream? = null
    private var output: BufferedOutputStream? = null
    private val writeLock = Any()
    private val sender = Executors.newSingleThreadExecutor()

    @Volatile
    private var closed = false

    // ───────────── connection ─────────────

    /** Blocking handshake. Call from a background thread. */
    fun connect() {
        val s = Socket()
        socket = s
        s.tcpNoDelay = true
        s.connect(InetSocketAddress(host, port), 5_000)
        s.soTimeout = 10_000

        val inp = DataInputStream(BufferedInputStream(s.getInputStream(), 1 shl 16))
        val out = BufferedOutputStream(s.getOutputStream())
        input = inp
        output = out

        // Protocol version
        val serverVersion = ByteArray(12)
        inp.readFully(serverVersion)
        if (!String(serverVersion, Charsets.US_ASCII).startsWith("RFB ")) {
            throw IOException("Not a VNC server")
        }
        out.write("RFB 003.008\n".toByteArray(Charsets.US_ASCII))
        out.flush()

        // Security
        val typeCount = inp.readUnsignedByte()
        if (typeCount == 0) throw IOException("Server refused: ${readReason(inp)}")
        val types = ByteArray(typeCount)
        inp.readFully(types)
        if (!types.contains(2.toByte())) throw IOException("Password login not offered by the server")
        out.write(2)
        out.flush()

        val challenge = ByteArray(16)
        inp.readFully(challenge)
        out.write(VncCrypto.authResponse(password, challenge))
        out.flush()
        if (inp.readInt() != 0) {
            throw RfbAuthException("Display login failed: ${readReason(inp)}")
        }

        // ClientInit (shared session) and ServerInit
        out.write(1)
        out.flush()
        val w = inp.readUnsignedShort()
        val h = inp.readUnsignedShort()
        inp.readFully(ByteArray(16)) // server pixel format, we override it below
        val nameLength = inp.readInt()
        inp.readFully(ByteArray(nameLength.coerceIn(0, 4096)))

        width = w
        height = h
        bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { it.eraseColor(Color.BLACK) }

        sendRaw(pixelFormatMessage())
        sendRaw(encodingsMessage())
        requestUpdate(incremental = false)

        s.soTimeout = 0
        Thread({ readLoop(inp) }, "nexora-display").also {
            it.isDaemon = true
            it.start()
        }
    }

    fun close() {
        closed = true
        try {
            socket?.close()
        } catch (_: IOException) {
        }
        sender.shutdownNow()
    }

    // ───────────── input events (sent from a background thread) ─────────────

    fun sendKey(keysym: Int, down: Boolean) = submit {
        val b = ByteBuffer.allocate(8)
        b.put(4.toByte())
        b.put((if (down) 1 else 0).toByte())
        b.putShort(0)
        b.putInt(keysym)
        sendRaw(b.array())
    }

    /** [mask] bits: 1 = left, 2 = middle, 4 = right, 8 = wheel up, 16 = wheel down. */
    fun sendPointer(x: Int, y: Int, mask: Int) = submit {
        val b = ByteBuffer.allocate(6)
        b.put(5.toByte())
        b.put(mask.toByte())
        b.putShort(x.coerceIn(0, (width - 1).coerceAtLeast(0)).toShort())
        b.putShort(y.coerceIn(0, (height - 1).coerceAtLeast(0)).toShort())
        sendRaw(b.array())
    }

    private fun submit(block: () -> Unit) {
        if (closed) return
        try {
            sender.execute {
                try {
                    block()
                } catch (_: IOException) {
                    // connection is going away; reader thread reports it
                }
            }
        } catch (_: RejectedExecutionException) {
        }
    }

    // ───────────── protocol messages ─────────────

    private fun sendRaw(bytes: ByteArray) {
        synchronized(writeLock) {
            output?.write(bytes)
            output?.flush()
        }
    }

    private fun pixelFormatMessage(): ByteArray {
        val b = ByteBuffer.allocate(20)
        b.put(0.toByte())            // SetPixelFormat
        b.put(ByteArray(3))          // padding
        b.put(32.toByte())           // bits per pixel
        b.put(24.toByte())           // depth
        b.put(0.toByte())            // big-endian: no
        b.put(1.toByte())            // true colour: yes
        b.putShort(255)              // red max
        b.putShort(255)              // green max
        b.putShort(255)              // blue max
        b.put(16.toByte())           // red shift
        b.put(8.toByte())            // green shift
        b.put(0.toByte())            // blue shift
        b.put(ByteArray(3))          // padding
        return b.array()
    }

    private fun encodingsMessage(): ByteArray {
        val encodings = intArrayOf(1, 0) // CopyRect, Raw
        val b = ByteBuffer.allocate(4 + encodings.size * 4)
        b.put(2.toByte())            // SetEncodings
        b.put(0.toByte())
        b.putShort(encodings.size.toShort())
        encodings.forEach { b.putInt(it) }
        return b.array()
    }

    private fun requestUpdate(incremental: Boolean) {
        val b = ByteBuffer.allocate(10)
        b.put(3.toByte())
        b.put((if (incremental) 1 else 0).toByte())
        b.putShort(0)
        b.putShort(0)
        b.putShort(width.toShort())
        b.putShort(height.toShort())
        sendRaw(b.array())
    }

    private fun readReason(inp: DataInputStream): String {
        val len = inp.readInt().coerceIn(0, 4096)
        val bytes = ByteArray(len)
        inp.readFully(bytes)
        return String(bytes, Charsets.UTF_8)
    }

    // ───────────── receiving ─────────────

    private fun readLoop(inp: DataInputStream) {
        var reason: String? = null
        try {
            while (!closed) {
                when (val type = inp.readUnsignedByte()) {
                    0 -> readFramebufferUpdate(inp)
                    1 -> { // SetColourMapEntries (not used with true colour)
                        inp.readUnsignedByte()
                        inp.readUnsignedShort()
                        val n = inp.readUnsignedShort()
                        skip(inp, n * 6)
                    }
                    2 -> Unit // Bell
                    3 -> { // ServerCutText
                        skip(inp, 3)
                        skip(inp, inp.readInt())
                    }
                    else -> throw IOException("Unknown message from display: $type")
                }
            }
        } catch (e: Exception) {
            reason = e.message
        } finally {
            if (!closed) {
                close()
                listener.onClosed(this, reason)
            }
        }
    }

    private fun readFramebufferUpdate(inp: DataInputStream) {
        inp.readUnsignedByte() // padding
        val rects = inp.readUnsignedShort()
        val bmp = bitmap ?: throw IOException("No framebuffer")
        repeat(rects) {
            val x = inp.readUnsignedShort()
            val y = inp.readUnsignedShort()
            val w = inp.readUnsignedShort()
            val h = inp.readUnsignedShort()
            val encoding = inp.readInt()
            if (x + w > bmp.width || y + h > bmp.height) throw IOException("Rectangle outside screen")
            when (encoding) {
                0 -> readRaw(inp, bmp, x, y, w, h)
                1 -> {
                    val sx = inp.readUnsignedShort()
                    val sy = inp.readUnsignedShort()
                    if (sx + w > bmp.width || sy + h > bmp.height) throw IOException("Bad copy source")
                    val tmp = IntArray(w * h)
                    bmp.getPixels(tmp, 0, w, sx, sy, w, h)
                    bmp.setPixels(tmp, 0, w, x, y, w, h)
                }
                else -> throw IOException("Unsupported encoding $encoding")
            }
        }
        listener.onFrame()
        requestUpdate(incremental = true)
    }

    private fun readRaw(inp: DataInputStream, bmp: Bitmap, x: Int, y: Int, w: Int, h: Int) {
        val count = w * h
        if (count == 0) return
        val bytes = ByteArray(count * 4)
        inp.readFully(bytes)
        val pixels = IntArray(count)
        var p = 0
        for (i in 0 until count) {
            val b = bytes[p].toInt() and 0xFF
            val g = bytes[p + 1].toInt() and 0xFF
            val r = bytes[p + 2].toInt() and 0xFF
            pixels[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            p += 4
        }
        bmp.setPixels(pixels, 0, w, x, y, w, h)
    }

    private fun skip(inp: DataInputStream, count: Int) {
        var left = count
        val buf = ByteArray(4096)
        while (left > 0) {
            val n = minOf(left, buf.size)
            inp.readFully(buf, 0, n)
            left -= n
        }
    }
}
