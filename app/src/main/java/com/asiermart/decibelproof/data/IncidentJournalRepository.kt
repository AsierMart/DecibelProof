package com.asiermart.decibelproof.data

import com.asiermart.decibelproof.dsp.WeightingMode
import com.asiermart.decibelproof.recording.AdtsHeaderWriter
import com.asiermart.decibelproof.recording.CrashSafeIncidentEncoder
import com.asiermart.decibelproof.recording.Sha256Integrity
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/**
 * Crash-safe local repository for noise incidents, ADTS audio chunks, recovery after sudden
 * overnight power-off, and cryptographic SHA-256 hashing of stitched evidence clips.
 *
 * Uses a dependency-free key=value atomic metadata codec so all persistence, stitching, and
 * crash recovery flows are 100% testable on the pure JVM.
 */
class IncidentJournalRepository(
    private val incidentsRootDir: File,
    private val exportCacheDir: File
) {
    init {
        if (!incidentsRootDir.exists()) incidentsRootDir.mkdirs()
        if (!exportCacheDir.exists()) exportCacheDir.mkdirs()
    }

    fun createIncidentHandle(
        startedAtMs: Long,
        thresholdDb: Double,
        weightingMode: WeightingMode,
        category: NoiseCategory,
        isAutoCaptured: Boolean,
        locationLabel: String
    ): IncidentHandle {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date(startedAtMs))
        val suffix = UUID.randomUUID().toString().substring(0, 6)
        val id = "inc_${stamp}_$suffix"
        val dir = File(incidentsRootDir, id).apply { mkdirs() }

        val initialRecord = IncidentRecord(
            id = id,
            folderPath = dir.absolutePath,
            startedAtMs = startedAtMs,
            endedAtMs = startedAtMs,
            durationMs = 0L,
            peakDb = thresholdDb,
            leqDb = thresholdDb,
            minDb = thresholdDb,
            thresholdDb = thresholdDb,
            weightingMode = weightingMode,
            category = category,
            notes = "",
            isAutoCaptured = isAutoCaptured,
            status = IncidentStatus.RECORDING,
            audioSha256 = null,
            audioBytes = 0L,
            locationLabel = locationLabel
        )
        writeMetadataAtomically(dir, initialRecord)
        return IncidentHandle(id = id, dir = dir, startedAtMs = startedAtMs)
    }

    fun finalizeIncident(
        handle: IncidentHandle,
        endedAtMs: Long,
        durationMs: Long,
        peakDb: Double,
        leqDb: Double,
        minDb: Double,
        thresholdDb: Double,
        weightingMode: WeightingMode,
        category: NoiseCategory,
        isAutoCaptured: Boolean,
        status: IncidentStatus,
        locationLabel: String,
        notes: String = ""
    ): IncidentRecord {
        val stitched = stitchChunksIntoEvidenceFile(handle.dir, handle.id)
        val sha256 = stitched?.let { Sha256Integrity.computeHex(it) }
        val audioBytes = stitched?.length() ?: listChunkFiles(handle.dir).sumOf { it.length() }

        val record = IncidentRecord(
            id = handle.id,
            folderPath = handle.dir.absolutePath,
            startedAtMs = handle.startedAtMs,
            endedAtMs = endedAtMs,
            durationMs = durationMs,
            peakDb = peakDb,
            leqDb = leqDb,
            minDb = minDb,
            thresholdDb = thresholdDb,
            weightingMode = weightingMode,
            category = category,
            notes = notes,
            isAutoCaptured = isAutoCaptured,
            status = status,
            audioSha256 = sha256,
            audioBytes = audioBytes,
            locationLabel = locationLabel
        )
        writeMetadataAtomically(handle.dir, record)
        return record
    }

    /**
     * Logs a quick acoustic incident without audio (or when microphone capture is instant) —
     * useful for quick manual logging or unit tests.
     */
    fun logSnapshotIncident(
        startedAtMs: Long,
        peakDb: Double,
        leqDb: Double,
        minDb: Double,
        thresholdDb: Double,
        weightingMode: WeightingMode,
        category: NoiseCategory,
        notes: String = "",
        locationLabel: String = ""
    ): IncidentRecord {
        val handle = createIncidentHandle(
            startedAtMs = startedAtMs,
            thresholdDb = thresholdDb,
            weightingMode = weightingMode,
            category = category,
            isAutoCaptured = false,
            locationLabel = locationLabel
        )
        return finalizeIncident(
            handle = handle,
            endedAtMs = startedAtMs + 5_000L,
            durationMs = 5_000L,
            peakDb = peakDb,
            leqDb = leqDb,
            minDb = minDb,
            thresholdDb = thresholdDb,
            weightingMode = weightingMode,
            category = category,
            isAutoCaptured = false,
            status = IncidentStatus.COMPLETED,
            locationLabel = locationLabel,
            notes = notes
        )
    }

    fun updateIncidentDetails(
        incidentId: String,
        category: NoiseCategory,
        notes: String
    ): IncidentRecord? {
        val dir = File(incidentsRootDir, incidentId)
        val existing = readMetadata(dir) ?: return null
        val updated = existing.copy(category = category, notes = notes.trim())
        writeMetadataAtomically(dir, updated)
        return updated
    }

    fun deleteIncident(incidentId: String): Boolean {
        val dir = File(incidentsRootDir, incidentId)
        val exported = File(exportCacheDir, "$incidentId.aac")
        if (exported.exists()) exported.delete()
        return dir.deleteRecursively()
    }

    fun countIncidents(): Int {
        return incidentsRootDir.listFiles { f -> f.isDirectory && f.name.startsWith("inc_") }?.size ?: 0
    }

    /**
     * Scans local storage and automatically recovers any incident interrupted by an abrupt
     * overnight shutdown / battery depletion (where status remained RECORDING while valid
     * ADTS chunks exist on disk).
     */
    fun recoverAndLoadIncidents(
        activeIncidentId: String? = null,
        nowMillis: Long = System.currentTimeMillis()
    ): List<IncidentRecord> {
        if (!incidentsRootDir.exists()) return emptyList()
        val dirs = incidentsRootDir.listFiles { f -> f.isDirectory && f.name.startsWith("inc_") }
            ?: return emptyList()

        val result = mutableListOf<IncidentRecord>()

        for (dir in dirs) {
            val isActive = activeIncidentId != null && dir.name == activeIncidentId
            val meta = readMetadata(dir)
            val chunks = listChunkFiles(dir).filter { it.length() > 0L }
            val stitchedFile = File(dir, EVIDENCE_AUDIO_NAME)

            if (isActive) {
                if (meta != null) result.add(meta)
                continue
            }

            val needsRecovery = meta == null || meta.status == IncidentStatus.RECORDING
            if (needsRecovery) {
                if (chunks.isEmpty() && !stitchedFile.exists()) {
                    if (nowMillis - dir.lastModified() >= ORPHAN_GRACE_MS) {
                        dir.deleteRecursively()
                    }
                    continue
                }

                val recoveredFile = if (chunks.isNotEmpty()) {
                    stitchChunksIntoEvidenceFile(dir, dir.name)
                } else {
                    stitchedFile.takeIf { it.exists() && it.length() > 0L }
                }

                val validFrames = recoveredFile?.let { AdtsHeaderWriter.countValidFrames(it) } ?: 0
                val recoveredDurationMs = AdtsHeaderWriter.framesToDurationMs(validFrames).coerceAtLeast(1000L)
                val sha = recoveredFile?.let { Sha256Integrity.computeHex(it) }
                val startedAt = meta?.startedAtMs ?: chunks.firstOrNull()?.lastModified() ?: dir.lastModified()
                val endedAt = (startedAt + recoveredDurationMs)

                val recovered = IncidentRecord(
                    id = dir.name,
                    folderPath = dir.absolutePath,
                    startedAtMs = startedAt,
                    endedAtMs = endedAt,
                    durationMs = recoveredDurationMs,
                    peakDb = meta?.peakDb ?: 55.0,
                    leqDb = meta?.leqDb ?: 50.0,
                    minDb = meta?.minDb ?: 40.0,
                    thresholdDb = meta?.thresholdDb ?: 45.0,
                    weightingMode = meta?.weightingMode ?: WeightingMode.DBA,
                    category = meta?.category ?: NoiseCategory.OTHER,
                    notes = meta?.notes ?: "",
                    isAutoCaptured = meta?.isAutoCaptured ?: true,
                    status = IncidentStatus.RECOVERED,
                    audioSha256 = sha,
                    audioBytes = recoveredFile?.length() ?: 0L,
                    locationLabel = meta?.locationLabel ?: ""
                )
                writeMetadataAtomically(dir, recovered)
                result.add(recovered)
            } else {
                result.add(meta)
            }
        }

        return result.sortedByDescending { it.startedAtMs }
    }

    fun getPlayableAudioFile(incident: IncidentRecord): File? {
        val dir = incident.folder
        val evidence = File(dir, EVIDENCE_AUDIO_NAME)
        if (evidence.exists() && evidence.length() > 0L) return evidence
        return stitchChunksIntoEvidenceFile(dir, incident.id)
    }

    fun listChunkFiles(dir: File): List<File> {
        return dir.listFiles { file ->
            file.isFile &&
                file.name.startsWith(CrashSafeIncidentEncoder.CHUNK_PREFIX) &&
                file.name.endsWith(CrashSafeIncidentEncoder.CHUNK_EXT)
        }?.sortedBy { it.name } ?: emptyList()
    }

    private fun stitchChunksIntoEvidenceFile(dir: File, incidentId: String): File? {
        val chunks = listChunkFiles(dir)
        if (chunks.isEmpty()) return null

        val target = File(dir, EVIDENCE_AUDIO_NAME)
        val tmp = File(dir, "$EVIDENCE_AUDIO_NAME.tmp")

        var validFrames = 0
        BufferedOutputStream(FileOutputStream(tmp)).use { bos ->
            for (chunk in chunks) {
                validFrames += AdtsHeaderWriter.copyValidFrames(chunk, bos)
            }
            bos.flush()
        }

        if (validFrames == 0) {
            tmp.delete()
            return null
        }

        if (target.exists()) target.delete()
        if (!tmp.renameTo(target)) {
            tmp.copyTo(target, overwrite = true)
            tmp.delete()
        }
        return target
    }

    private fun writeMetadataAtomically(dir: File, record: IncidentRecord) {
        if (!dir.exists()) dir.mkdirs()
        val target = File(dir, META_FILE_NAME)
        val tmp = File(dir, "$META_FILE_NAME.tmp")

        val sanitizedNotes = record.notes.replace("\r", " ").replace("\n", "\\n")
        val sanitizedLoc = record.locationLabel.replace("\r", " ").replace("\n", " ")

        val content = buildString {
            appendLine("id=${record.id}")
            appendLine("startedAtMs=${record.startedAtMs}")
            appendLine("endedAtMs=${record.endedAtMs}")
            appendLine("durationMs=${record.durationMs}")
            appendLine("peakDb=${String.format(Locale.US, "%.2f", record.peakDb)}")
            appendLine("leqDb=${String.format(Locale.US, "%.2f", record.leqDb)}")
            appendLine("minDb=${String.format(Locale.US, "%.2f", record.minDb)}")
            appendLine("thresholdDb=${String.format(Locale.US, "%.2f", record.thresholdDb)}")
            appendLine("weightingMode=${record.weightingMode.name}")
            appendLine("category=${record.category.name}")
            appendLine("notes=$sanitizedNotes")
            appendLine("isAutoCaptured=${record.isAutoCaptured}")
            appendLine("status=${record.status.name}")
            appendLine("audioSha256=${record.audioSha256 ?: ""}")
            appendLine("audioBytes=${record.audioBytes}")
            appendLine("locationLabel=$sanitizedLoc")
        }

        FileOutputStream(tmp).use { fos ->
            fos.write(content.toByteArray(Charsets.UTF_8))
            fos.flush()
            runCatching { fos.fd.sync() }
        }

        if (!tmp.renameTo(target)) {
            target.delete()
            tmp.renameTo(target)
        }
    }

    private fun readMetadata(dir: File): IncidentRecord? {
        val file = File(dir, META_FILE_NAME)
        if (!file.exists()) return null

        val map = mutableMapOf<String, String>()
        runCatching {
            file.readLines(Charsets.UTF_8).forEach { line ->
                val idx = line.indexOf('=')
                if (idx > 0) {
                    map[line.substring(0, idx).trim()] = line.substring(idx + 1)
                }
            }
        }.onFailure { return null }

        val id = map["id"] ?: dir.name
        val started = map["startedAtMs"]?.toLongOrNull() ?: dir.lastModified()
        val ended = map["endedAtMs"]?.toLongOrNull() ?: started
        val duration = map["durationMs"]?.toLongOrNull() ?: (ended - started).coerceAtLeast(0L)
        val peak = map["peakDb"]?.toDoubleOrNull() ?: 0.0
        val leq = map["leqDb"]?.toDoubleOrNull() ?: 0.0
        val min = map["minDb"]?.toDoubleOrNull() ?: 0.0
        val threshold = map["thresholdDb"]?.toDoubleOrNull() ?: 45.0
        val weighting = map["weightingMode"]?.let {
            runCatching { WeightingMode.valueOf(it) }.getOrNull()
        } ?: WeightingMode.DBA
        val category = map["category"]?.let {
            runCatching { NoiseCategory.valueOf(it) }.getOrNull()
        } ?: NoiseCategory.OTHER
        val notes = (map["notes"] ?: "").replace("\\n", "\n")
        val isAuto = map["isAutoCaptured"]?.toBooleanStrictOrNull() ?: false
        val status = map["status"]?.let {
            runCatching { IncidentStatus.valueOf(it) }.getOrNull()
        } ?: IncidentStatus.COMPLETED
        val sha = map["audioSha256"]?.takeIf { it.isNotBlank() }
        val bytes = map["audioBytes"]?.toLongOrNull() ?: 0L
        val loc = map["locationLabel"] ?: ""

        return IncidentRecord(
            id = id,
            folderPath = dir.absolutePath,
            startedAtMs = started,
            endedAtMs = ended,
            durationMs = duration,
            peakDb = peak,
            leqDb = leq,
            minDb = min,
            thresholdDb = threshold,
            weightingMode = weighting,
            category = category,
            notes = notes,
            isAutoCaptured = isAuto,
            status = status,
            audioSha256 = sha,
            audioBytes = bytes,
            locationLabel = loc
        )
    }

    companion object {
        const val META_FILE_NAME = "incident.meta"
        const val EVIDENCE_AUDIO_NAME = "evidence.aac"
        const val ORPHAN_GRACE_MS = 60_000L
    }
}
