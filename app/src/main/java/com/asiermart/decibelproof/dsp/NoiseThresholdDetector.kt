package com.asiermart.decibelproof.dsp

import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min

enum class WhoPreset(val defaultThresholdDb: Double) {
    NIGHT_INDOOR_35(35.0),
    NIGHT_OUTDOOR_45(45.0),
    DAY_RESIDENTIAL_55(55.0),
    CUSTOM(50.0)
}

sealed interface ThresholdAction {
    data object None : ThresholdAction
    data class StartIncident(val triggerDb: Double, val timestampMs: Long) : ThresholdAction
    data class FinishIncident(
        val startedAtMs: Long,
        val endedAtMs: Long,
        val peakDb: Double,
        val leqDb: Double,
        val minDb: Double
    ) : ThresholdAction
}

/**
 * Hysteresis noise event detector for Night Watch automatic recording.
 *
 * - Triggers immediately on loud impulse spikes (>= threshold + 8 dB) or sustained noise
 *   (>= threshold for [minTriggerDurationMs], default 400 ms).
 * - Uses hysteresis (threshold - 3 dB) plus a quiet hangover tail ([hangoverQuietMs], default 6 s)
 *   so intermittent footsteps, barking, or bass thumps stay grouped inside a single coherent clip.
 * - Enforces a maximum single-clip cap ([maxClipDurationMs], default 10 min) so overnight storms
 *   or continuous parties rotate cleanly into separate documented incidents.
 */
class NoiseThresholdDetector(
    thresholdDb: Double = WhoPreset.NIGHT_OUTDOOR_45.defaultThresholdDb,
    private val minTriggerDurationMs: Long = 400L,
    private val hangoverQuietMs: Long = 6_000L,
    private val maxClipDurationMs: Long = 10 * 60 * 1000L,
    private val hysteresisDb: Double = 3.0,
    private val impulseBoostDb: Double = 8.0
) {
    @Volatile
    var thresholdDb: Double = thresholdDb
        private set

    var isEventActive: Boolean = false
        private set

    private var aboveSinceMs: Long? = null
    private var eventStartedAtMs: Long = 0L
    private var lastAboveHysteresisMs: Long = 0L

    private var eventPeakDb: Double = 0.0
    private var eventMinDb: Double = 0.0
    private var eventEnergySum: Double = 0.0
    private var eventSampleCount: Long = 0L

    fun updateThreshold(newThresholdDb: Double) {
        thresholdDb = newThresholdDb.coerceIn(25.0, 110.0)
    }

    fun reset() {
        isEventActive = false
        aboveSinceMs = null
        eventStartedAtMs = 0L
        lastAboveHysteresisMs = 0L
        eventPeakDb = 0.0
        eventMinDb = 0.0
        eventEnergySum = 0.0
        eventSampleCount = 0L
    }

    fun onMeasurement(db: Double, nowMs: Long): ThresholdAction {
        val currentThreshold = thresholdDb

        if (!isEventActive) {
            if (db >= currentThreshold) {
                val firstAbove = aboveSinceMs ?: nowMs.also { aboveSinceMs = it }
                val isImpulse = db >= (currentThreshold + impulseBoostDb)
                if (isImpulse || (nowMs - firstAbove) >= minTriggerDurationMs) {
                    isEventActive = true
                    aboveSinceMs = null
                    eventStartedAtMs = nowMs
                    lastAboveHysteresisMs = nowMs
                    eventPeakDb = db
                    eventMinDb = db
                    eventEnergySum = Math.pow(10.0, db / 10.0)
                    eventSampleCount = 1L
                    return ThresholdAction.StartIncident(triggerDb = db, timestampMs = nowMs)
                }
            } else {
                aboveSinceMs = null
            }
            return ThresholdAction.None
        }

        // Event is currently active: accumulate acoustic stats
        eventPeakDb = max(eventPeakDb, db)
        eventMinDb = min(eventMinDb, db)
        eventEnergySum += Math.pow(10.0, db / 10.0)
        eventSampleCount++

        if (db >= (currentThreshold - hysteresisDb)) {
            lastAboveHysteresisMs = nowMs
        }

        val quietElapsed = nowMs - lastAboveHysteresisMs
        val totalElapsed = nowMs - eventStartedAtMs

        if (quietElapsed >= hangoverQuietMs || totalElapsed >= maxClipDurationMs) {
            return finishActiveEvent(nowMs)
        }

        return ThresholdAction.None
    }

    fun forceFinishIfActive(nowMs: Long): ThresholdAction.FinishIncident? {
        if (!isEventActive) return null
        return finishActiveEvent(nowMs)
    }

    private fun finishActiveEvent(nowMs: Long): ThresholdAction.FinishIncident {
        val leq = if (eventSampleCount > 0) {
            10.0 * log10(eventEnergySum / eventSampleCount)
        } else {
            eventPeakDb
        }
        val result = ThresholdAction.FinishIncident(
            startedAtMs = eventStartedAtMs,
            endedAtMs = max(nowMs, eventStartedAtMs + 1000L),
            peakDb = eventPeakDb,
            leqDb = leq,
            minDb = eventMinDb
        )
        reset()
        return result
    }
}
