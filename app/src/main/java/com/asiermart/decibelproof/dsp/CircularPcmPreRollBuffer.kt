package com.asiermart.decibelproof.dsp

import kotlin.math.min

/**
 * Thread-safe circular RAM buffer holding the last [durationSeconds] of 16-bit mono PCM audio
 * (default 5 seconds at 44.1 kHz = 441,000 bytes ≈ 431 KB).
 *
 * When Night Watch detects noise above the configured threshold, calling [snapshot] returns the
 * exact chronological pre-event audio immediately preceding the trigger so sudden bangs, footsteps,
 * or slams are never missed.
 */
class CircularPcmPreRollBuffer(
    sampleRate: Int = WeightingFilter.DEFAULT_SAMPLE_RATE,
    bytesPerSample: Int = 2,
    val durationSeconds: Int = DEFAULT_PRE_ROLL_SECONDS
) {
    val capacityBytes: Int = sampleRate * bytesPerSample * durationSeconds.coerceAtLeast(1)

    private val ring = ByteArray(capacityBytes)
    private var writeCursor: Int = 0
    private var filledBytes: Int = 0

    @Synchronized
    fun write(data: ByteArray, offset: Int = 0, length: Int = data.size - offset) {
        if (length <= 0) return

        // If incoming block is larger than total capacity, keep only the most recent tail
        var srcOffset = offset
        var remaining = length
        if (remaining >= capacityBytes) {
            srcOffset += (remaining - capacityBytes)
            remaining = capacityBytes
            writeCursor = 0
            filledBytes = 0
        }

        while (remaining > 0) {
            val chunk = min(remaining, capacityBytes - writeCursor)
            System.arraycopy(data, srcOffset, ring, writeCursor, chunk)
            writeCursor = (writeCursor + chunk) % capacityBytes
            filledBytes = min(capacityBytes, filledBytes + chunk)
            srcOffset += chunk
            remaining -= chunk
        }
    }

    /**
     * Extracts all currently buffered PCM bytes in exact chronological order (oldest -> newest).
     */
    @Synchronized
    fun snapshot(): ByteArray {
        if (filledBytes == 0) return ByteArray(0)
        val out = ByteArray(filledBytes)
        if (filledBytes < capacityBytes) {
            System.arraycopy(ring, 0, out, 0, filledBytes)
        } else {
            val tailLen = capacityBytes - writeCursor
            System.arraycopy(ring, writeCursor, out, 0, tailLen)
            if (writeCursor > 0) {
                System.arraycopy(ring, 0, out, tailLen, writeCursor)
            }
        }
        return out
    }

    @Synchronized
    fun clear() {
        writeCursor = 0
        filledBytes = 0
    }

    @Synchronized
    fun currentBufferedBytes(): Int = filledBytes

    @Synchronized
    fun fillFraction(): Float = (filledBytes.toFloat() / capacityBytes.toFloat()).coerceIn(0f, 1f)

    companion object {
        const val DEFAULT_PRE_ROLL_SECONDS = 5
    }
}
