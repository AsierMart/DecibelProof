package com.asiermart.decibelproof.recording

import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest

/**
 * Computes lowercase hex SHA-256 hashes of finalized audio clips so every incident listed in
 * an exported PDF / CSV / ZIP report carries cryptographic tamper-evidence integrity.
 */
object Sha256Integrity {

    fun computeHex(file: File): String? {
        if (!file.exists() || !file.isFile || file.length() == 0L) return null
        return runCatching {
            val digest = MessageDigest.getInstance("SHA-256")
            val buf = ByteArray(8192)
            FileInputStream(file).use { fis ->
                while (true) {
                    val read = fis.read(buf)
                    if (read <= 0) break
                    digest.update(buf, 0, read)
                }
            }
            digest.digest().joinToString(separator = "") { b -> "%02x".format(b) }
        }.getOrNull()
    }

    fun computeHex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString(separator = "") { b -> "%02x".format(b) }
    }

    fun shortPreview(fullHex: String?): String {
        if (fullHex.isNullOrBlank()) return "—"
        return if (fullHex.length > 16) {
            "${fullHex.take(8)}…${fullHex.takeLast(8)}"
        } else {
            fullHex
        }
    }
}
