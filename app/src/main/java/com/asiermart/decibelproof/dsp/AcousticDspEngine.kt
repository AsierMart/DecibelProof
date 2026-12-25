package com.asiermart.decibelproof.dsp

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min

data class AcousticSnapshot(
    val currentDb: Double = 0.0,
    val instantDb: Double = 0.0,
    val lMax: Double = 0.0,
    val lMin: Double = 0.0,
    val lEq: Double = 0.0,
    val weightingMode: WeightingMode = WeightingMode.DBA,
    val timeWeighting: TimeWeighting = TimeWeighting.FAST,
    val calibrationOffsetDb: Double = 0.0,
    val spectrumBands: List<Float> = List(SPECTRUM_BAND_COUNT) { 0f },
    val recentHistoryDb: List<Float> = emptyList(),
    val sampleCount: Long = 0L
) {
    companion object {
        const val SPECTRUM_BAND_COUNT = 20
    }
}

/**
 * Real-time acoustic DSP engine processing 16-bit mono PCM chunks at 44.1 kHz.
 *
 * Computes:
 * - IEC 61672 A-weighted (dBA) or C-weighted (dBC) sound pressure level
 * - Exponential time-weighted SPL (Fast = 125 ms, Slow = 1000 ms)
 * - Session Lmax, Lmin, and true energy-integrated Leq
 * - 20 logarithmic frequency-band energies (Goertzel algorithm, 63 Hz – 12.5 kHz)
 * - Rolling timeline history for the live Compose chart
 */
class AcousticDspEngine(
    private val sampleRate: Int = WeightingFilter.DEFAULT_SAMPLE_RATE,
    private val referenceFullScaleDb: Double = DEFAULT_FULL_SCALE_SPL_DB
) {
    private val lock = Any()

    private var weightingMode: WeightingMode = WeightingMode.DBA
    private var timeWeighting: TimeWeighting = TimeWeighting.FAST
    private var calibrationOffsetDb: Double = 0.0

    private var aFilter = WeightingFilter(WeightingMode.DBA, sampleRate)
    private var cFilter = WeightingFilter(WeightingMode.DBC, sampleRate)

    private var smoothedPower: Double = 0.0
    private var hasInitializedPower: Boolean = false

    private var lMax: Double = Double.NEGATIVE_INFINITY
    private var lMin: Double = Double.POSITIVE_INFINITY
    private var totalEnergySum: Double = 0.0
    private var totalFramesProcessed: Long = 0L

    private val historyRing = ArrayDeque<Float>(HISTORY_CAPACITY)
    private var spectrumCounter: Int = 0
    private var lastSpectrumBands: List<Float> = List(AcousticSnapshot.SPECTRUM_BAND_COUNT) { 0f }

    // Precomputed Goertzel coefficients for 20 logarithmic bands (63 Hz to 12.5 kHz)
    private val goertzelCoeffs = DoubleArray(BAND_FREQS_HZ.size) { i ->
        2.0 * cos(2.0 * PI * BAND_FREQS_HZ[i] / sampleRate)
    }

    fun configure(
        weighting: WeightingMode = this.weightingMode,
        timeWeighting: TimeWeighting = this.timeWeighting,
        calibrationOffsetDb: Double = this.calibrationOffsetDb
    ) = synchronized(lock) {
        if (weighting != this.weightingMode) {
            this.weightingMode = weighting
            aFilter.reset()
            cFilter.reset()
            hasInitializedPower = false
        }
        this.timeWeighting = timeWeighting
        this.calibrationOffsetDb = calibrationOffsetDb.coerceIn(MIN_CALIBRATION_DB, MAX_CALIBRATION_DB)
    }

    fun resetMetrics() = synchronized(lock) {
        lMax = Double.NEGATIVE_INFINITY
        lMin = Double.POSITIVE_INFINITY
        totalEnergySum = 0.0
        totalFramesProcessed = 0L
        hasInitializedPower = false
        smoothedPower = 0.0
        historyRing.clear()
        aFilter.reset()
        cFilter.reset()
    }

    /**
     * Processes little-endian 16-bit mono PCM bytes and returns the updated [AcousticSnapshot].
     */
    fun processPcm16Le(pcmBytes: ByteArray, lengthBytes: Int = pcmBytes.size): AcousticSnapshot {
        val sampleCount = lengthBytes / 2
        if (sampleCount <= 0) return currentSnapshot()
        val samples = ShortArray(sampleCount)
        var i = 0
        var s = 0
        while (s < sampleCount) {
            val lo = pcmBytes[i].toInt() and 0xFF
            val hi = pcmBytes[i + 1].toInt()
            samples[s] = ((hi shl 8) or lo).toShort()
            i += 2
            s++
        }
        return processPcm16(samples, sampleCount)
    }

    /**
     * Processes normalized 16-bit mono PCM samples and returns the updated [AcousticSnapshot].
     */
    fun processPcm16(samples: ShortArray, length: Int = samples.size): AcousticSnapshot = synchronized(lock) {
        if (length <= 0) return currentSnapshot()

        val activeFilter = if (weightingMode == WeightingMode.DBA) aFilter else cFilter
        var sumSq = 0.0

        for (i in 0 until length) {
            val normalized = samples[i] / 32768.0
            val filtered = activeFilter.processSample(normalized)
            sumSq += filtered * filtered
        }

        val frameMeanSquare = (sumSq / length).coerceAtLeast(MIN_MEAN_SQUARE)
        val dtSeconds = length.toDouble() / sampleRate.toDouble()
        val alpha = 1.0 - exp(-dtSeconds / timeWeighting.tauSeconds)

        smoothedPower = if (!hasInitializedPower) {
            hasInitializedPower = true
            frameMeanSquare
        } else {
            smoothedPower + alpha * (frameMeanSquare - smoothedPower)
        }

        val offset = calibrationOffsetDb
        val instantDb = (referenceFullScaleDb + 10.0 * log10(frameMeanSquare) + offset)
            .coerceIn(FLOOR_DB, CEILING_DB)
        val currentDb = (referenceFullScaleDb + 10.0 * log10(smoothedPower.coerceAtLeast(MIN_MEAN_SQUARE)) + offset)
            .coerceIn(FLOOR_DB, CEILING_DB)

        totalFramesProcessed++
        // Integrate true acoustic energy in linear ratio (10^(dB/10)) so Leq reflects calibration & weighting
        totalEnergySum += Math.pow(10.0, instantDb / 10.0)
        val lEq = (10.0 * log10(totalEnergySum / totalFramesProcessed)).coerceIn(FLOOR_DB, CEILING_DB)

        lMax = if (lMax == Double.NEGATIVE_INFINITY) currentDb else max(lMax, currentDb)
        lMin = if (lMin == Double.POSITIVE_INFINITY) currentDb else min(lMin, currentDb)

        if (historyRing.size >= HISTORY_CAPACITY) {
            historyRing.removeFirst()
        }
        historyRing.addLast(currentDb.toFloat())

        // Update 20-band spectrum every 2 frames (~46 ms) to stay lightweight on battery
        spectrumCounter++
        if (spectrumCounter % 2 == 1) {
            lastSpectrumBands = computeSpectrumBands(samples, min(length, 1024))
        }

        return AcousticSnapshot(
            currentDb = currentDb,
            instantDb = instantDb,
            lMax = lMax,
            lMin = lMin,
            lEq = lEq,
            weightingMode = weightingMode,
            timeWeighting = timeWeighting,
            calibrationOffsetDb = calibrationOffsetDb,
            spectrumBands = lastSpectrumBands,
            recentHistoryDb = historyRing.toList(),
            sampleCount = totalFramesProcessed
        )
    }

    fun currentSnapshot(): AcousticSnapshot = synchronized(lock) {
        val current = if (hasInitializedPower) {
            (referenceFullScaleDb + 10.0 * log10(smoothedPower.coerceAtLeast(MIN_MEAN_SQUARE)) + calibrationOffsetDb)
                .coerceIn(FLOOR_DB, CEILING_DB)
        } else {
            0.0
        }
        val leq = if (totalFramesProcessed > 0) {
            (10.0 * log10(totalEnergySum / totalFramesProcessed)).coerceIn(FLOOR_DB, CEILING_DB)
        } else {
            0.0
        }
        AcousticSnapshot(
            currentDb = current,
            instantDb = current,
            lMax = if (lMax == Double.NEGATIVE_INFINITY) 0.0 else lMax,
            lMin = if (lMin == Double.POSITIVE_INFINITY) 0.0 else lMin,
            lEq = leq,
            weightingMode = weightingMode,
            timeWeighting = timeWeighting,
            calibrationOffsetDb = calibrationOffsetDb,
            spectrumBands = lastSpectrumBands,
            recentHistoryDb = historyRing.toList(),
            sampleCount = totalFramesProcessed
        )
    }

    private fun computeSpectrumBands(samples: ShortArray, n: Int): List<Float> {
        if (n <= 0) return lastSpectrumBands
        val out = ArrayList<Float>(goertzelCoeffs.size)
        val invN2 = 1.0 / (n.toDouble() * n.toDouble())
        for (b in goertzelCoeffs.indices) {
            val coeff = goertzelCoeffs[b]
            var s0: Double
            var s1 = 0.0
            var s2 = 0.0
            for (i in 0 until n) {
                val x = samples[i] / 32768.0
                s0 = x + coeff * s1 - s2
                s2 = s1
                s1 = s0
            }
            val power = (s1 * s1 + s2 * s2 - coeff * s1 * s2).coerceAtLeast(0.0) * invN2
            val db = referenceFullScaleDb + 10.0 * log10(power.coerceAtLeast(MIN_MEAN_SQUARE)) + calibrationOffsetDb
            // Map 20..100 dB into [0f, 1f]
            val normalized = ((db - 20.0) / 80.0).toFloat().coerceIn(0.04f, 1f)
            out.add(normalized)
        }
        return out
    }

    companion object {
        /** Typical MEMS smartphone mic sensitivity maps full-scale 0 dBFS ≈ 94 dB SPL before calibration. */
        const val DEFAULT_FULL_SCALE_SPL_DB = 94.0
        const val MIN_CALIBRATION_DB = -25.0
        const val MAX_CALIBRATION_DB = 25.0
        const val FLOOR_DB = 15.0
        const val CEILING_DB = 130.0
        const val HISTORY_CAPACITY = 120
        private const val MIN_MEAN_SQUARE = 1e-12

        private val BAND_FREQS_HZ = doubleArrayOf(
            63.0, 80.0, 100.0, 125.0, 160.0,
            200.0, 250.0, 315.0, 400.0, 500.0,
            630.0, 800.0, 1000.0, 1250.0, 1600.0,
            2000.0, 3150.0, 5000.0, 8000.0, 12500.0
        )
    }
}
