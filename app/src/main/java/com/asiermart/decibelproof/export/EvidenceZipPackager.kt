package com.asiermart.decibelproof.export

import com.asiermart.decibelproof.data.IncidentJournalRepository
import com.asiermart.decibelproof.data.IncidentRecord
import com.asiermart.decibelproof.recording.Sha256Integrity
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Packages the clean A4 PDF report, CSV log, all stitched `.aac` audio clips, and a
 * standard `checksums.sha256` manifest into a single shareable `.zip` evidence bundle.
 */
object EvidenceZipPackager {

    fun createBundle(
        outputZip: File,
        pdfFile: File?,
        csvFile: File?,
        incidents: List<IncidentRecord>,
        repository: IncidentJournalRepository
    ): File {
        outputZip.parentFile?.mkdirs()
        val checksums = StringBuilder()

        ZipOutputStream(BufferedOutputStream(FileOutputStream(outputZip))).use { zos ->
            if (pdfFile != null && pdfFile.exists()) {
                addFileEntry(zos, pdfFile, pdfFile.name)
                Sha256Integrity.computeHex(pdfFile)?.let {
                    checksums.appendLine("$it  ${pdfFile.name}")
                }
            }
            if (csvFile != null && csvFile.exists()) {
                addFileEntry(zos, csvFile, csvFile.name)
                Sha256Integrity.computeHex(csvFile)?.let {
                    checksums.appendLine("$it  ${csvFile.name}")
                }
            }

            for (inc in incidents.sortedBy { it.startedAtMs }) {
                val clip = repository.getPlayableAudioFile(inc) ?: continue
                if (!clip.exists() || clip.length() == 0L) continue
                val entryName = "audio/${inc.id}.aac"
                addFileEntry(zos, clip, entryName)
                val sha = inc.audioSha256 ?: Sha256Integrity.computeHex(clip)
                if (!sha.isNullOrBlank()) {
                    checksums.appendLine("$sha  $entryName")
                }
            }

            // Write SHA-256 verification manifest
            zos.putNextEntry(ZipEntry("checksums.sha256"))
            zos.write(checksums.toString().toByteArray(Charsets.UTF_8))
            zos.closeEntry()
            zos.flush()
        }
        return outputZip
    }

    private fun addFileEntry(zos: ZipOutputStream, file: File, entryName: String) {
        zos.putNextEntry(ZipEntry(entryName))
        val buf = ByteArray(8192)
        FileInputStream(file).use { fis ->
            while (true) {
                val read = fis.read(buf)
                if (read <= 0) break
                zos.write(buf, 0, read)
            }
        }
        zos.closeEntry()
    }
}
