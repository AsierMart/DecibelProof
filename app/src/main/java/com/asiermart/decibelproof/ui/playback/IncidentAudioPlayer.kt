package com.asiermart.decibelproof.ui.playback

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import com.asiermart.decibelproof.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class PlaybackState(
    val incidentId: String? = null,
    val isPreparing: Boolean = false,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val errorMessage: String? = null
)

class IncidentAudioPlayer(
    private val context: Context,
    private val scope: CoroutineScope
) {
    private val _state = MutableStateFlow(PlaybackState())
    val state: StateFlow<PlaybackState> = _state.asStateFlow()

    private var mediaPlayer: MediaPlayer? = null
    private var progressJob: Job? = null

    fun playOrToggle(incidentId: String, prepareFile: suspend () -> File?) {
        val current = _state.value
        if (current.incidentId == incidentId && mediaPlayer != null) {
            if (current.isPlaying) pause() else resume()
            return
        }

        stop()
        _state.value = PlaybackState(incidentId = incidentId, isPreparing = true)

        scope.launch {
            val file = withContext(Dispatchers.IO) { runCatching { prepareFile() }.getOrNull() }
            if (file == null || !file.exists()) {
                _state.value = PlaybackState(
                    incidentId = null,
                    errorMessage = context.getString(R.string.error_no_audio_clip)
                )
                return@launch
            }
            withContext(Dispatchers.Main) {
                startPreparedFile(incidentId, file)
            }
        }
    }

    private fun startPreparedFile(incidentId: String, file: File) {
        try {
            val player = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                setDataSource(file.absolutePath)
                setOnCompletionListener {
                    progressJob?.cancel()
                    _state.value = _state.value.copy(
                        isPlaying = false,
                        positionMs = _state.value.durationMs
                    )
                }
                prepare()
                start()
            }
            mediaPlayer = player
            _state.value = PlaybackState(
                incidentId = incidentId,
                isPreparing = false,
                isPlaying = true,
                positionMs = 0L,
                durationMs = player.duration.toLong().coerceAtLeast(0L)
            )
            startProgressTicker()
        } catch (t: Throwable) {
            releasePlayer()
            _state.value = PlaybackState(
                incidentId = null,
                errorMessage = context.getString(R.string.error_playback_failed)
            )
        }
    }

    fun pause() {
        runCatching { if (mediaPlayer?.isPlaying == true) mediaPlayer?.pause() }
        progressJob?.cancel()
        _state.value = _state.value.copy(isPlaying = false)
    }

    fun resume() {
        val p = mediaPlayer ?: return
        runCatching {
            p.start()
            _state.value = _state.value.copy(isPlaying = true)
            startProgressTicker()
        }
    }

    fun seekTo(positionMs: Long) {
        val p = mediaPlayer ?: return
        val clamped = positionMs.coerceIn(0L, _state.value.durationMs.coerceAtLeast(0L))
        runCatching {
            p.seekTo(clamped.toInt())
            _state.value = _state.value.copy(positionMs = clamped)
        }
    }

    fun stop() {
        progressJob?.cancel()
        releasePlayer()
        _state.value = PlaybackState()
    }

    private fun startProgressTicker() {
        progressJob?.cancel()
        progressJob = scope.launch(Dispatchers.Main) {
            while (isActive) {
                val p = mediaPlayer ?: break
                val playing = runCatching { p.isPlaying }.getOrDefault(false)
                val pos = runCatching { p.currentPosition.toLong() }.getOrDefault(0L)
                _state.value = _state.value.copy(isPlaying = playing, positionMs = pos)
                if (!playing) break
                delay(200L)
            }
        }
    }

    private fun releasePlayer() {
        runCatching { mediaPlayer?.stop() }
        runCatching { mediaPlayer?.release() }
        mediaPlayer = null
    }
}
