package com.asiermart.decibelproof.data

import com.asiermart.decibelproof.dsp.WeightingMode
import java.io.File
import java.util.Calendar
import java.util.TimeZone
import kotlin.math.log10
import kotlin.math.max

enum class NoiseCategory {
    FOOTSTEPS_IMPACTS,
    MUSIC_PARTY,
    CONSTRUCTION,
    DOG_BARKING,
    TRAFFIC_BAR,
    HVAC_APPLIANCE,
    VOICES_SHOUTING,
    OTHER
}

enum class IncidentStatus {
    RECORDING,
    COMPLETED,
    RECOVERED
}

data class CalibrationProfile(
    val id: String,
    val name: String,
    val offsetDb: Double
)

data class IncidentRecord(
    val id: String,
    val folderPath: String,
    val startedAtMs: Long,
    val endedAtMs: Long,
    val durationMs: Long,
    val peakDb: Double,
    val leqDb: Double,
    val minDb: Double,
    val thresholdDb: Double,
    val weightingMode: WeightingMode,
    val category: NoiseCategory,
    val notes: String = "",
    val isAutoCaptured: Boolean = false,
    val status: IncidentStatus = IncidentStatus.COMPLETED,
    val audioSha256: String? = null,
    val audioBytes: Long = 0L,
    val locationLabel: String = ""
) {
    val folder: File get() = File(folderPath)
    val exceededThreshold: Boolean get() = peakDb >= thresholdDb
    val exceedanceDb: Double get() = (peakDb - thresholdDb).coerceAtLeast(0.0)
    val hasAudioClip: Boolean get() = audioBytes > 0L
}

data class IncidentHandle(
    val id: String,
    val dir: File,
    val startedAtMs: Long
)

data class DayHourCell(
    val dayOfWeekIndex: Int, // 0 = Monday .. 6 = Sunday
    val hourOfDay: Int,      // 0..23
    val count: Int,
    val maxDb: Double
)

data class DayHourHeatmap(
    val cells: List<List<DayHourCell>>, // [7][24]
    val maxCellCount: Int,
    val totalIncidents: Int,
    val peakHour: Int?,
    val peakDayIndex: Int?,
    val nightIncidentCount: Int,        // 22:00 - 06:59
    val overallPeakDb: Double,
    val overallLeqDb: Double,
    val thresholdExceedanceCount: Int
)

object HeatmapBuilder {

    /**
     * Builds a 7 (Mon..Sun) x 24 (00..23) recurrence heatmap from [incidents].
     * Pure JVM implementation so unit tests verify aggregation deterministically.
     */
    fun build(
        incidents: List<IncidentRecord>,
        timeZone: TimeZone = TimeZone.getDefault()
    ): DayHourHeatmap {
        val counts = Array(7) { IntArray(24) }
        val maxDbs = Array(7) { DoubleArray(24) { 0.0 } }
        val dayTotals = IntArray(7)
        val hourTotals = IntArray(24)

        val cal = Calendar.getInstance(timeZone)
        var nightCount = 0
        var overallPeak = 0.0
        var energySum = 0.0
        var exceedances = 0

        for (inc in incidents) {
            cal.timeInMillis = inc.startedAtMs
            val dayIndex = calendarDayToMondayZero(cal.get(Calendar.DAY_OF_WEEK))
            val hour = cal.get(Calendar.HOUR_OF_DAY).coerceIn(0, 23)

            counts[dayIndex][hour]++
            maxDbs[dayIndex][hour] = max(maxDbs[dayIndex][hour], inc.peakDb)
            dayTotals[dayIndex]++
            hourTotals[hour]++

            if (hour >= 22 || hour < 7) {
                nightCount++
            }
            overallPeak = max(overallPeak, inc.peakDb)
            energySum += Math.pow(10.0, inc.leqDb / 10.0)
            if (inc.exceededThreshold) {
                exceedances++
            }
        }

        var maxCell = 0
        val matrix = List(7) { d ->
            List(24) { h ->
                val c = counts[d][h]
                if (c > maxCell) maxCell = c
                DayHourCell(
                    dayOfWeekIndex = d,
                    hourOfDay = h,
                    count = c,
                    maxDb = maxDbs[d][h]
                )
            }
        }

        val overallLeq = if (incidents.isNotEmpty()) {
            10.0 * log10(energySum / incidents.size)
        } else 0.0

        val peakHour = if (incidents.isNotEmpty()) {
            hourTotals.indices.maxByOrNull { hourTotals[it] }
        } else null

        val peakDay = if (incidents.isNotEmpty()) {
            dayTotals.indices.maxByOrNull { dayTotals[it] }
        } else null

        return DayHourHeatmap(
            cells = matrix,
            maxCellCount = maxCell,
            totalIncidents = incidents.size,
            peakHour = peakHour,
            peakDayIndex = peakDay,
            nightIncidentCount = nightCount,
            overallPeakDb = overallPeak,
            overallLeqDb = overallLeq,
            thresholdExceedanceCount = exceedances
        )
    }

    private fun calendarDayToMondayZero(calendarDay: Int): Int = when (calendarDay) {
        Calendar.MONDAY -> 0
        Calendar.TUESDAY -> 1
        Calendar.WEDNESDAY -> 2
        Calendar.THURSDAY -> 3
        Calendar.FRIDAY -> 4
        Calendar.SATURDAY -> 5
        Calendar.SUNDAY -> 6
        else -> 0
    }
}
