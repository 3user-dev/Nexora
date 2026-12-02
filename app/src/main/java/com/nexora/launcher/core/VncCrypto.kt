package com.nexora.launcher.core

import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

/** The little bit of DES that the VNC password scheme needs. */
object VncCrypto {

    // Fixed key used by VNC servers to obfuscate the stored password file.
    private val OBFUSCATION_KEY = byteArrayOf(23, 82, 107, 6, 35, 78, 88, 7)

    private const val ALPHABET = "abcdefghijkmnopqrstuvwxyzABCDEFGHJKLMNPQRSTUVWXYZ23456789"

    // VNC reverses the bit order of every key byte before using it as a DES key.
    private fun desEncrypt(key: ByteArray, data: ByteArray): ByteArray {
        val k = ByteArray(8) { i -> (Integer.reverse(key[i].toInt() and 0xFF) ushr 24).toByte() }
        val cipher = Cipher.getInstance("DES/ECB/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(k, "DES"))
        return cipher.doFinal(data)
    }

    private fun passwordBytes(password: String): ByteArray {
        val raw = password.toByteArray(Charsets.ISO_8859_1)
        return ByteArray(8) { i -> if (i < raw.size) raw[i] else 0 }
    }

    /** Answer to the 16-byte challenge sent by the server. */
    fun authResponse(password: String, challenge: ByteArray): ByteArray =
        desEncrypt(passwordBytes(password), challenge)

    /** Contents of the server-side password file (what vncpasswd would write). */
    fun passwordFileBytes(password: String): ByteArray =
        desEncrypt(OBFUSCATION_KEY, passwordBytes(password))

    fun randomPassword(): String {
        val rnd = SecureRandom()
        return String(CharArray(8) { ALPHABET[rnd.nextInt(ALPHABET.length)] })
    }
}
