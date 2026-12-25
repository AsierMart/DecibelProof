package com.asiermart.decibelproof.service

import com.asiermart.decibelproof.dsp.AcousticSnapshot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class NightWatchRuntimeState(
    val isAudioActive: Boolean = false,
    val isNightWatchArmed: Boolean = false,
    val isRecordingIncident: Boolean = false,
    val isManualRecording: Boolean = false,
    val activeIncidentId: String? = null,
    val activeIncidentElapsedMs: Long = 0L,
    val preRollFillFraction: Float = 0f,
    val nightWatchCapturedCount: Int = 0,
    val nightWatchStartedAtMs: Long? = null,
    val lastFsyncTimestampMs: Long = 0L,
    val snapshot: AcousticSnapshot = AcousticSnapshot(),
    val lastError: String? = null
)

object NightWatchStateHolder {
    private val _state = MutableStateFlow(NightWatchRuntimeState())
    val state: StateFlow<NightWatchRuntimeState> = _state.asStateFlow()

    private val _incidentsRevision = MutableStateFlow(0L)
    val incidentsRevision: StateFlow<Long> = _incidentsRevision.asStateFlow()

    fun updateState(transform: (NightWatchRuntimeState) -> NightWatchRuntimeState) {
        _state.update(transform)
    }

    fun notifyIncidentsChanged() {
        _incidentsRevision.update { it + 1L }
    }
}
