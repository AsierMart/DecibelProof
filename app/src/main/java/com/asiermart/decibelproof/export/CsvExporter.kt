package com.asiermart.decibelproof.export

import com.asiermart.decibelproof.data.IncidentRecord
import com.asiermart.decibelproof.data.NoiseCategory
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Generates RFC-4180 compliant UTF-8 CSV (with BOM so Microsoft Excel opens localized characters
 * cleanly) containing all logged noise incidents, acoustic metrics, and SHA-256 audio hashes.
 */
object CsvExporter {

    fun buildCsvContent(
        incidents: List<IncidentRecord>,
        categoryLabelProvider: (NoiseCategory) -> String = { it.name },
        timeZone: TimeZone = TimeZone.getDefault()
    ): String {
        val dateFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { this.timeZone = timeZone }
        val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.US).apply { this.timeZone = timeZone }

        return buildString {
            appendLine(
                "IncidentID,Date,StartTime,DurationSec,Category,Weighting,PeakLmax_dB,Leq_dB,Lmin_dB,Threshold_dB,ExceededThreshold,CaptureMode,Status,Location,AudioClipFile,AudioSHA256,Notes"
            )
            for (inc in incidents.sortedBy { it.startedAtMs }) {
                val startDate = Date(inc.startedAtMs)
                val durSec = String.format(Locale.US, "%.1f", inc.durationMs / 1000.0)
                val clipName = if (inc.hasAudioClip) "${inc.id}.aac" else ""
                val mode = if (inc.isAutoCaptured) "NightWatch-Auto" else "Manual"

                append(escape(inc.id)).append(',')
                append(dateFmt.format(startDate)).append(',')
                append(timeFmt.format(startDate)).append(',')
                append(durSec).append(',')
                append(escape(categoryLabelProvider(inc.category))).append(',')
                append(inc.weightingMode.label).append(',')
                append(String.format(Locale.US, "%.1f", inc.peakDb)).append(',')
                append(String.format(Locale.US, "%.1f", inc.leqDb)).append(',')
                append(String.format(Locale.US, "%.1f", inc.minDb)).append(',')
                append(String.format(Locale.US, "%.1f", inc.thresholdDb)).append(',')
                append(if (inc.exceededThreshold) "YES" else "NO").append(',')
                append(mode).append(',')
                append(inc.status.name).append(',')
                append(escape(inc.locationLabel)).append(',')
                append(escape(clipName)).append(',')
                append(escape(inc.audioSha256 ?: "")).append(',')
                appendLine(escape(inc.notes))
            }
        }
    }

    fun writeCsvFile(
        outputFile: File,
        incidents: List<IncidentRecord>,
        categoryLabelProvider: (NoiseCategory) -> String = { it.name }
    ): File {
        outputFile.parentFile?.mkdirs()
        val csv = buildCsvContent(incidents, categoryLabelProvider)
        FileOutputStream(outputFile).use { fos ->
            // UTF-8 BOM for clean Excel import
            fos.write(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()))
            fos.write(csv.toByteArray(Charsets.UTF_8))
            fos.flush()
        }
        return outputFile
    }

    internal fun escape(value: String): String {
        val needsQuoting = value.any { it == ',' || it == '"' || it == '\n' || it == '\r' }
        if (!needsQuoting) return value
        return "\"" + value.replace("\"", "\"\"") + "\""
    }
}
