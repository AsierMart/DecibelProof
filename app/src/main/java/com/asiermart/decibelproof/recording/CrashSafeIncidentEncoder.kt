package com.asiermart.decibelproof.recording

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.util.Log
import java.io.File
import java.io.FileOutputStream
import java.util.Locale

/**
 * Crash-safe streaming AAC-LC (ADTS) encoder for individual noise incident clips.
 *
 * - Accepts an initial 5-second PCM pre-roll block followed by live PCM chunks.
 * - Wraps every encoded AAC frame with a 7-byte ADTS header.
 * - Forces periodic `flush()` + `FileDescriptor.sync()` (`fsync`) every [fsyncIntervalMs].
 * - Rotates into numbered chunk files (`chunk_0001.aac`, `chunk_0002.aac`, ...) every
 *   [chunkDurationMs] so even an abrupt overnight battery drain preserves all flushed audio.
 */
class CrashSafeIncidentEncoder(
    private val incidentDir: File,
    private val sampleRate: Int = AdtsHeaderWriter.SAMPLE_RATE_44100,
    private val fsyncIntervalMs: Long = 1500L,
    private val chunkDurationMs: Long = 10_000L
) {
    private var codec: MediaCodec? = null
    private var currentChunkIndex = 1
    private var currentChunkStream: FileOutputStream? = null
    private var chunkOpenedAtMs = 0L
    private var lastFsyncAtMs = 0L

    private val adtsHeader = ByteArray(AdtsHeaderWriter.HEADER_SIZE)
    private val bufferInfo = MediaCodec.BufferInfo()
    private var totalSamplesFed = 0L
    var totalFramesWritten: Int = 0
        private set
    var totalBytesWritten: Long = 0L
        private set

    fun start(preRollPcm: ByteArray? = null): Boolean {
        return try {
            if (!incidentDir.exists()) incidentDir.mkdirs()

            val format = MediaFormat.createAudioFormat(
                MediaFormat.MIMETYPE_AUDIO_AAC,
                sampleRate,
                AdtsHeaderWriter.CHANNEL_CONFIG_MONO
            ).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, BIT_RATE_BPS)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, PCM_CHUNK_SIZE * 4)
            }

            val encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
            encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            encoder.start()
            codec = encoder

            openChunk(currentChunkIndex)
            lastFsyncAtMs = System.currentTimeMillis()

            if (preRollPcm != null && preRollPcm.isNotEmpty()) {
                feedPcmBlock(preRollPcm, 0, preRollPcm.size)
                flushAndSync()
            }
            true
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to start CrashSafeIncidentEncoder", t)
            abort()
            false
        }
    }

    fun feedPcmBlock(pcmBytes: ByteArray, offset: Int = 0, length: Int = pcmBytes.size - offset) {
        val encoder = codec ?: return
        var pos = offset
        val end = offset + length

        while (pos < end) {
            val chunkLen = minOf(PCM_CHUNK_SIZE, end - pos)
            val inputIdx = encoder.dequeueInputBuffer(10_000L)
            if (inputIdx >= 0) {
                val inputBuf = encoder.getInputBuffer(inputIdx)
                inputBuf?.clear()
                inputBuf?.put(pcmBytes, pos, chunkLen)
                val ptsUs = (totalSamplesFed * 1_000_000L) / sampleRate
                totalSamplesFed += (chunkLen / 2)
                encoder.queueInputBuffer(inputIdx, 0, chunkLen, ptsUs, 0)
                pos += chunkLen
            }
            drainOutput(encoder, endOfStream = false)
        }

        val nowMs = System.currentTimeMillis()
        if (nowMs - chunkOpenedAtMs >= chunkDurationMs) {
            closeCurrentChunk()
            currentChunkIndex++
            openChunk(currentChunkIndex)
        } else if (nowMs - lastFsyncAtMs >= fsyncIntervalMs) {
            flushAndSync()
        }
    }

    fun finish(): Long {
        val encoder = codec
        try {
            if (encoder != null) {
                val eosIdx = encoder.dequeueInputBuffer(10_000L)
                if (eosIdx >= 0) {
                    val ptsUs = (totalSamplesFed * 1_000_000L) / sampleRate
                    encoder.queueInputBuffer(eosIdx, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                    drainOutput(encoder, endOfStream = true)
                }
            }
            closeCurrentChunk()
        } catch (t: Throwable) {
            Log.e(TAG, "Error finishing encoder", t)
            runCatching { closeCurrentChunk() }
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            codec = null
        }
        return AdtsHeaderWriter.framesToDurationMs(totalFramesWritten, sampleRate)
    }

    fun abort() {
        runCatching { closeCurrentChunk() }
        runCatching { codec?.stop() }
        runCatching { codec?.release() }
        codec = null
    }

    private fun drainOutput(encoder: MediaCodec, endOfStream: Boolean) {
        var emptyRetries = 0
        while (true) {
            val outIdx = encoder.dequeueOutputBuffer(bufferInfo, if (endOfStream) 10_000L else 0L)
            when {
                outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    if (!endOfStream || ++emptyRetries >= 50) break
                }
                outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> Unit
                outIdx >= 0 -> {
                    val outBuf = encoder.getOutputBuffer(outIdx)
                    val isConfig = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                    if (!isConfig && outBuf != null && bufferInfo.size > 0) {
                        outBuf.position(bufferInfo.offset)
                        outBuf.limit(bufferInfo.offset + bufferInfo.size)
                        val frame = ByteArray(bufferInfo.size)
                        outBuf.get(frame)

                        AdtsHeaderWriter.writeHeader(adtsHeader, frame.size)
                        currentChunkStream?.let { fos ->
                            fos.write(adtsHeader)
                            fos.write(frame)
                        }
                        totalBytesWritten += AdtsHeaderWriter.HEADER_SIZE + frame.size
                        totalFramesWritten++
                    }
                    val eos = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                    encoder.releaseOutputBuffer(outIdx, false)
                    if (eos) break
                }
                else -> break
            }
        }
    }

    private fun openChunk(index: Int) {
        val file = File(incidentDir, chunkFileName(index))
        currentChunkStream = FileOutputStream(file)
        chunkOpenedAtMs = System.currentTimeMillis()
    }

    private fun flushAndSync() {
        currentChunkStream?.let { fos ->
            runCatching {
                fos.flush()
                fos.fd.sync()
            }
        }
        lastFsyncAtMs = System.currentTimeMillis()
    }

    private fun closeCurrentChunk() {
        flushAndSync()
        runCatching { currentChunkStream?.close() }
        currentChunkStream = null
    }

    companion object {
        private const val TAG = "CrashSafeIncidentEnc"
        private const val BIT_RATE_BPS = 64_000
        private const val PCM_CHUNK_SIZE = 2048
        const val CHUNK_PREFIX = "chunk_"
        const val CHUNK_EXT = ".aac"

        fun chunkFileName(index: Int): String {
            return String.format(Locale.US, "%s%04d%s", CHUNK_PREFIX, index, CHUNK_EXT)
        }
    }
}
