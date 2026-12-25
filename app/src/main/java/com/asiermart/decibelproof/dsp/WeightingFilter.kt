package com.asiermart.decibelproof.dsp

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.tan

enum class WeightingMode(val label: String) {
    DBA("dBA"),
    DBC("dBC")
}

enum class TimeWeighting(val label: String, val tauSeconds: Double) {
    FAST("Fast", 0.125),
    SLOW("Slow", 1.0)
}

/**
 * First-order IIR section obtained via pre-warped bilinear transform:
 * y[n] = b0 * x[n] + b1 * x[n-1] - a1 * y[n-1]
 */
internal class FirstOrderSection(
    private val b0: Double,
    private val b1: Double,
    private val a1: Double
) {
    private var x1: Double = 0.0
    private var y1: Double = 0.0

    fun process(x: Double): Double {
        val y = b0 * x + b1 * x1 - a1 * y1
        x1 = x
        y1 = y
        return y
    }

    fun reset() {
        x1 = 0.0
        y1 = 0.0
    }

    /** Exact frequency response magnitude |H(e^{j*w})| at frequency [freqHz]. */
    fun magnitudeAt(freqHz: Double, sampleRate: Int): Double {
        val w = 2.0 * PI * freqHz / sampleRate
        val cosW = cos(w)
        val sinW = sin(w)
        val numRe = b0 + b1 * cosW
        val numIm = -b1 * sinW
        val denRe = 1.0 + a1 * cosW
        val denIm = -a1 * sinW
        return hypot(numRe, numIm) / hypot(denRe, denIm)
    }

    companion object {
        fun highPass(cutoffHz: Double, sampleRate: Int): FirstOrderSection {
            val omega = tan(PI * cutoffHz / sampleRate)
            val norm = 1.0 / (1.0 + omega)
            val b0 = norm
            val b1 = -norm
            val a1 = -(1.0 - omega) * norm
            return FirstOrderSection(b0, b1, a1)
        }

        fun lowPass(cutoffHz: Double, sampleRate: Int): FirstOrderSection {
            val omega = tan(PI * cutoffHz / sampleRate)
            val norm = 1.0 / (1.0 + omega)
            val b0 = omega * norm
            val b1 = omega * norm
            val a1 = -(1.0 - omega) * norm
            return FirstOrderSection(b0, b1, a1)
        }
    }
}

/**
 * IEC 61672-1 digital frequency-weighting filter cascade for A-weighting (dBA) and C-weighting (dBC).
 *
 * Uses unconditionally stable pre-warped bilinear first-order sections corresponding to the standard
 * analog poles (f1 = 20.598997 Hz, f2 = 107.65265 Hz, f3 = 737.86223 Hz, f4 = 12194.217 Hz) and
 * normalizes gain analytically to exactly 0.0 dB at 1,000 Hz.
 */
class WeightingFilter(
    val mode: WeightingMode,
    val sampleRate: Int = DEFAULT_SAMPLE_RATE
) {
    private val sections: List<FirstOrderSection>
    private val gain1kHzInv: Double

    init {
        val stageList = mutableListOf(
            FirstOrderSection.highPass(F1_HZ, sampleRate),
            FirstOrderSection.highPass(F1_HZ, sampleRate),
            FirstOrderSection.lowPass(F4_HZ, sampleRate),
            FirstOrderSection.lowPass(F4_HZ, sampleRate)
        )
        if (mode == WeightingMode.DBA) {
            stageList.add(FirstOrderSection.highPass(F2_HZ, sampleRate))
            stageList.add(FirstOrderSection.highPass(F3_HZ, sampleRate))
        }
        sections = stageList

        var magAt1k = 1.0
        for (section in sections) {
            magAt1k *= section.magnitudeAt(1000.0, sampleRate)
        }
        gain1kHzInv = if (magAt1k > 1e-12) 1.0 / magAt1k else 1.0
    }

    fun processSample(sample: Double): Double {
        var v = sample
        for (i in sections.indices) {
            v = sections[i].process(v)
        }
        return v * gain1kHzInv
    }

    fun reset() {
        for (section in sections) {
            section.reset()
        }
    }

    /** Theoretical magnitude response in dB at [freqHz] (0.0 dB at 1 kHz). */
    fun theoreticalGainDbAt(freqHz: Double): Double {
        var mag = gain1kHzInv
        for (section in sections) {
            mag *= section.magnitudeAt(freqHz, sampleRate)
        }
        return 20.0 * kotlin.math.log10(mag.coerceAtLeast(1e-12))
    }

    companion object {
        const val DEFAULT_SAMPLE_RATE = 44100
        private const val F1_HZ = 20.598997
        private const val F2_HZ = 107.65265
        private const val F3_HZ = 737.86223
        private const val F4_HZ = 12194.217
    }
}
