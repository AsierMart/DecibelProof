package com.asiermart.decibelproof.dsp

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class AcousticDspEngineTest {

    @Test
    fun weightingFilter_matchesIec61672ReferenceCurves() {
        val aFilter = WeightingFilter(WeightingMode.DBA, 44100)
        val cFilter = WeightingFilter(WeightingMode.DBC, 44100)

        // Both A and C weighting must be normalized to exactly 0.0 dB at 1 kHz
        assertEquals(0.0, aFilter.theoreticalGainDbAt(1000.0), 0.01)
        assertEquals(0.0, cFilter.theoreticalGainDbAt(1000.0), 0.01)

        // IEC 61672-1 reference values:
        // 100 Hz: A = -19.1 dB, C = -0.3 dB
        assertEquals(-19.1, aFilter.theoreticalGainDbAt(100.0), 0.6)
        assertEquals(-0.3, cFilter.theoreticalGainDbAt(100.0), 0.5)

        // 50 Hz: A = -30.2 dB, C = -1.3 dB
        assertEquals(-30.2, aFilter.theoreticalGainDbAt(50.0), 0.8)
        assertEquals(-1.3, cFilter.theoreticalGainDbAt(50.0), 0.6)
    }

    @Test
    fun dspEngine_computesCalibratedSplLeqLmaxAndAppliesOffset() {
        val engine = AcousticDspEngine(sampleRate = 44100, referenceFullScaleDb = 94.0)
        engine.configure(WeightingMode.DBA, TimeWeighting.FAST, calibrationOffsetDb = 0.0)

        // 1 kHz sine at amplitude 0.1 (-20 dBFS peak -> RMS = 0.1/sqrt(2) = -23.01 dBFS -> ~71.0 dB SPL)
        val block = generateSinePcm16(freqHz = 1000.0, amplitude = 0.1, sampleCount = 1024)
        var snap = engine.currentSnapshot()
        repeat(40) {
            snap = engine.processPcm16(block)
        }

        assertEquals(71.0, snap.currentDb, 1.0)
        assertTrue("Lmax >= Leq >= Lmin", snap.lMax >= snap.lEq - 0.5 && snap.lEq >= snap.lMin - 0.5)
        assertEquals(AcousticSnapshot.SPECTRUM_BAND_COUNT, snap.spectrumBands.size)

        // Apply +5.0 dB calibration offset and confirm reading shifts up by ~5 dB
        engine.configure(WeightingMode.DBA, TimeWeighting.FAST, calibrationOffsetDb = 5.0)
        repeat(40) {
            snap = engine.processPcm16(block)
        }
        assertEquals(76.0, snap.currentDb, 1.0)
    }

    @Test
    fun circularPreRollBuffer_preservesExactChronologicalOrderAcrossWraparound() {
        // Tiny capacity: 10 bytes (sampleRate=5, bytesPerSample=2, duration=1)
        val buffer = CircularPcmPreRollBuffer(sampleRate = 5, bytesPerSample = 2, durationSeconds = 1)
        assertEquals(10, buffer.capacityBytes)

        buffer.write(byteArrayOf(1, 2, 3, 4, 5, 6))
        assertArrayEquals(byteArrayOf(1, 2, 3, 4, 5, 6), buffer.snapshot())
        assertEquals(0.6f, buffer.fillFraction(), 0.01f)

        // Write 6 more bytes -> wraps around, oldest 2 bytes (1, 2) evicted
        buffer.write(byteArrayOf(7, 8, 9, 10, 11, 12))
        assertArrayEquals(byteArrayOf(3, 4, 5, 6, 7, 8, 9, 10, 11, 12), buffer.snapshot())
        assertEquals(1.0f, buffer.fillFraction(), 0.001f)

        // Oversized write keeps only the most recent capacityBytes
        buffer.write(ByteArray(15) { (it + 20).toByte() })
        assertArrayEquals(ByteArray(10) { (it + 25).toByte() }, buffer.snapshot())
    }

    @Test
    fun noiseThresholdDetector_handlesSustainedNoiseImpulseAndHangoverCleanly() {
        val detector = NoiseThresholdDetector(
            thresholdDb = 50.0,
            minTriggerDurationMs = 400L,
            hangoverQuietMs = 3000L
        )

        // Brief spike just above threshold (< 400 ms) must not trigger
        assertEquals(ThresholdAction.None, detector.onMeasurement(52.0, 1000L))
        assertEquals(ThresholdAction.None, detector.onMeasurement(40.0, 1200L))
        assertFalse(detector.isEventActive)

        // Sustained >= 50 dB for >= 400 ms triggers StartIncident
        assertEquals(ThresholdAction.None, detector.onMeasurement(53.0, 2000L))
        val start = detector.onMeasurement(54.0, 2450L)
        assertTrue(start is ThresholdAction.StartIncident)
        assertTrue(detector.isEventActive)

        // Loud peak during event
        assertEquals(ThresholdAction.None, detector.onMeasurement(68.0, 3000L))
        // Quiet period < 3000 ms keeps event open
        assertEquals(ThresholdAction.None, detector.onMeasurement(38.0, 5000L))
        // Quiet period >= 3000 ms finishes event with accurate peakDb
        val finish = detector.onMeasurement(38.0, 6200L)
        assertTrue(finish is ThresholdAction.FinishIncident)
        val finished = finish as ThresholdAction.FinishIncident
        assertEquals(68.0, finished.peakDb, 0.01)
        assertFalse(detector.isEventActive)

        // Impulse spike >= threshold + 8 dB triggers immediately without waiting 400 ms
        val impulse = detector.onMeasurement(62.0, 9000L)
        assertTrue(impulse is ThresholdAction.StartIncident)
    }

    @Test
    fun autoDayNightSchedule_switchesThresholdBetweenNightAndDayHours() {
        val settings = com.asiermart.decibelproof.data.UserSettings(
            whoPreset = WhoPreset.NIGHT_INDOOR_35,
            autoDayNightSchedule = true
        )
        // Nighttime (23:00 and 03:00) -> 35 dB indoor night limit
        assertEquals(35.0, settings.effectiveThresholdDb(hourOfDay = 23), 0.01)
        assertEquals(35.0, settings.effectiveThresholdDb(hourOfDay = 3), 0.01)
        // Daytime (14:00) -> 55 dB WHO day residential limit
        assertEquals(55.0, settings.effectiveThresholdDb(hourOfDay = 14), 0.01)
    }

    private fun generateSinePcm16(freqHz: Double, amplitude: Double, sampleCount: Int): ShortArray {
        val out = ShortArray(sampleCount)
        for (i in 0 until sampleCount) {
            val v = amplitude * sin(2.0 * PI * freqHz * i / 44100.0)
            out[i] = (v * 32767.0).toInt().toShort()
        }
        return out
    }
}
