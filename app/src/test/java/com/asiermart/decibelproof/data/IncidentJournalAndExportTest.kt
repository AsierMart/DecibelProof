package com.asiermart.decibelproof.data

import com.asiermart.decibelproof.dsp.WeightingMode
import com.asiermart.decibelproof.export.CsvExporter
import com.asiermart.decibelproof.export.EvidenceZipPackager
import com.asiermart.decibelproof.recording.AdtsHeaderWriter
import com.asiermart.decibelproof.recording.CrashSafeIncidentEncoder
import com.asiermart.decibelproof.recording.Sha256Integrity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FileOutputStream
import java.util.Calendar
import java.util.TimeZone
import java.util.zip.ZipFile

class IncidentJournalAndExportTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun crashRecovery_sanitizesTruncatedAdtsChunkAndComputesSha256() {
        val rootDir = tempFolder.newFolder("incidents")
        val cacheDir = tempFolder.newFolder("exports")
        val repo = IncidentJournalRepository(rootDir, cacheDir)

        // Simulate a Night Watch incident interrupted abruptly mid-write (status=RECORDING)
        val handle = repo.createIncidentHandle(
            startedAtMs = 1_735_084_800_000L, // 2024-12-25 00:00:00 UTC
            thresholdDb = 45.0,
            weightingMode = WeightingMode.DBA,
            category = NoiseCategory.MUSIC_PARTY,
            isAutoCaptured = true,
            locationLabel = "Apt 4B"
        )

        val chunkFile = File(handle.dir, CrashSafeIncidentEncoder.chunkFileName(1))
        FileOutputStream(chunkFile).use { fos ->
            val header = ByteArray(AdtsHeaderWriter.HEADER_SIZE)
            val payload = ByteArray(25) { 0x42 }
            // Write 3 valid ADTS frames
            repeat(3) {
                AdtsHeaderWriter.writeHeader(header, payload.size)
                fos.write(header)
                fos.write(payload)
            }
            // Append simulated power-cut truncated 4th frame
            AdtsHeaderWriter.writeHeader(header, 40)
            fos.write(header)
            fos.write(ByteArray(10) { 0x11 })
        }

        val recoveredList = repo.recoverAndLoadIncidents()
        assertEquals(1, recoveredList.size)
        val rec = recoveredList.first()
        assertEquals(IncidentStatus.RECOVERED, rec.status)
        assertNotNull(rec.audioSha256)
        assertEquals(64, rec.audioSha256!!.length)

        val playable = repo.getPlayableAudioFile(rec)
        assertNotNull(playable)
        // Only the 3 complete valid frames should survive in the stitched clip
        assertEquals(3, AdtsHeaderWriter.countValidFrames(playable!!))
        assertEquals(rec.audioSha256, Sha256Integrity.computeHex(playable))
    }

    @Test
    fun heatmapBuilder_aggregatesDaysHoursNightCountAndLeqCorrectly() {
        val tz = TimeZone.getTimeZone("UTC")
        val cal = Calendar.getInstance(tz).apply {
            set(2026, Calendar.DECEMBER, 21, 23, 15, 0) // Monday 23:15 UTC (night)
            set(Calendar.MILLISECOND, 0)
        }
        val mon23 = cal.timeInMillis
        val mon23b = mon23 + 120_000L
        cal.set(2026, Calendar.DECEMBER, 22, 14, 0, 0) // Tuesday 14:00 UTC (day)
        val tue14 = cal.timeInMillis

        val incidents = listOf(
            sampleIncident("inc_1", mon23, peakDb = 68.0, leqDb = 60.0, thresholdDb = 45.0),
            sampleIncident("inc_2", mon23b, peakDb = 72.0, leqDb = 60.0, thresholdDb = 45.0),
            sampleIncident("inc_3", tue14, peakDb = 50.0, leqDb = 48.0, thresholdDb = 55.0)
        )

        val heatmap = HeatmapBuilder.build(incidents, tz)
        assertEquals(3, heatmap.totalIncidents)
        assertEquals(2, heatmap.nightIncidentCount)
        assertEquals(2, heatmap.thresholdExceedanceCount)
        assertEquals(72.0, heatmap.overallPeakDb, 0.01)
        assertEquals(2, heatmap.cells[0][23].count) // Monday, 23:00
        assertEquals(1, heatmap.cells[1][14].count) // Tuesday, 14:00
        assertEquals(23, heatmap.peakHour)
        assertEquals(0, heatmap.peakDayIndex)
    }

    @Test
    fun csvAndZipExport_produceValidRfc4180CsvAndCompleteIntegrityBundle() {
        val rootDir = tempFolder.newFolder("inc_zip")
        val cacheDir = tempFolder.newFolder("exp_zip")
        val repo = IncidentJournalRepository(rootDir, cacheDir)

        val handle = repo.createIncidentHandle(
            startedAtMs = 1_735_084_800_000L,
            thresholdDb = 45.0,
            weightingMode = WeightingMode.DBA,
            category = NoiseCategory.FOOTSTEPS_IMPACTS,
            isAutoCaptured = false,
            locationLabel = "Apt 4B, Main St"
        )
        val chunkFile = File(handle.dir, CrashSafeIncidentEncoder.chunkFileName(1))
        FileOutputStream(chunkFile).use { fos ->
            val header = ByteArray(AdtsHeaderWriter.HEADER_SIZE)
            val payload = ByteArray(20) { 0x55 }
            AdtsHeaderWriter.writeHeader(header, payload.size)
            fos.write(header)
            fos.write(payload)
        }
        val finalized = repo.finalizeIncident(
            handle = handle,
            endedAtMs = 1_735_084_810_000L,
            durationMs = 10_000L,
            peakDb = 64.5,
            leqDb = 58.2,
            minDb = 41.0,
            thresholdDb = 45.0,
            weightingMode = WeightingMode.DBA,
            category = NoiseCategory.FOOTSTEPS_IMPACTS,
            isAutoCaptured = false,
            status = IncidentStatus.COMPLETED,
            locationLabel = "Apt 4B, Main St",
            notes = "Heavy \"stomping\", upstairs"
        )

        val csvFile = CsvExporter.writeCsvFile(File(cacheDir, "report.csv"), listOf(finalized))
        val csvText = csvFile.readText(Charsets.UTF_8)
        assertTrue(csvText.contains("\"Apt 4B, Main St\""))
        assertTrue(csvText.contains("\"Heavy \"\"stomping\"\", upstairs\""))
        assertTrue(csvText.contains(finalized.audioSha256!!))

        val dummyPdf = File(cacheDir, "report.pdf").apply { writeText("%PDF-1.4 mock") }
        val zipFile = EvidenceZipPackager.createBundle(
            outputZip = File(cacheDir, "evidence.zip"),
            pdfFile = dummyPdf,
            csvFile = csvFile,
            incidents = listOf(finalized),
            repository = repo
        )

        ZipFile(zipFile).use { zf ->
            val names = zf.entries().toList().map { it.name }.toSet()
            assertTrue("report.pdf" in names)
            assertTrue("report.csv" in names)
            assertTrue("audio/${finalized.id}.aac" in names)
            assertTrue("checksums.sha256" in names)

            val manifest = zf.getInputStream(zf.getEntry("checksums.sha256")).bufferedReader().readText()
            assertTrue(manifest.contains(finalized.audioSha256!!))
        }
    }

    private fun sampleIncident(
        id: String,
        startedAtMs: Long,
        peakDb: Double,
        leqDb: Double,
        thresholdDb: Double
    ) = IncidentRecord(
        id = id,
        folderPath = "/tmp/$id",
        startedAtMs = startedAtMs,
        endedAtMs = startedAtMs + 10_000L,
        durationMs = 10_000L,
        peakDb = peakDb,
        leqDb = leqDb,
        minDb = 35.0,
        thresholdDb = thresholdDb,
        weightingMode = WeightingMode.DBA,
        category = NoiseCategory.MUSIC_PARTY
    )
}
