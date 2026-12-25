package com.asiermart.decibelproof.export

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import com.asiermart.decibelproof.data.DayHourHeatmap
import com.asiermart.decibelproof.data.HeatmapBuilder
import com.asiermart.decibelproof.data.IncidentRecord
import com.asiermart.decibelproof.data.NoiseCategory
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class PdfReportStrings(
    val documentTitle: String,
    val documentSubtitle: String,
    val periodLabel: String,
    val locationLabel: String,
    val calibrationLabel: String,
    val generatedLabel: String,
    val summaryTitle: String,
    val kpiIncidents: String,
    val kpiMaxPeak: String,
    val kpiOverallLeq: String,
    val kpiExceedances: String,
    val kpiNightEvents: String,
    val heatmapTitle: String,
    val heatmapSubtitle: String,
    val dayLabels: List<String>, // 7 short labels Mon..Sun
    val tableTitle: String,
    val colDateTime: String,
    val colDuration: String,
    val colCategory: String,
    val colPeak: String,
    val colLeq: String,
    val colLimit: String,
    val colNotes: String,
    val integrityTitle: String,
    val integritySubtitle: String,
    val disclaimerText: String,
    val watermarkText: String,
    val autoLabel: String,
    val manualLabel: String,
    val pageLabel: String,
    val categoryLabelProvider: (NoiseCategory) -> String
)

/**
 * Native Android A4 (`595 × 842 pt`) structured PDF Noise Evidence Report generator.
 *
 * - Page 1: Forensic header (localized e.g. "Lärmprotokoll" in German), metadata & calibration
 *   profile, Executive KPI summary cards, 7×24 Day × Hour Recurrence Heatmap, and disclaimer.
 * - Page 2+: Paginated Incident Log Table (Date/Time, Duration, Category, Lmax, Leq, WHO Limit,
 *   Notes) + Cryptographic SHA-256 Audio Integrity Appendix.
 * - Supports a diagonal watermark for Free-tier previews and clean export for DecibelProof Pro.
 */
class NoiseReportPdfGenerator {

    fun generateReport(
        outputFile: File,
        incidents: List<IncidentRecord>,
        calibrationProfileName: String,
        calibrationOffsetDb: Double,
        locationLabel: String,
        strings: PdfReportStrings,
        includeWatermark: Boolean
    ): File {
        outputFile.parentFile?.mkdirs()
        val sortedIncidents = incidents.sortedBy { it.startedAtMs }
        val heatmap = HeatmapBuilder.build(sortedIncidents)

        val document = PdfDocument()
        var pageNumber = 1

        // --- PAGE 1: Cover, KPIs, Day x Hour Heatmap ---
        val page1Info = PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create()
        val page1 = document.startPage(page1Info)
        drawOverviewPage(
            canvas = page1.canvas,
            incidents = sortedIncidents,
            heatmap = heatmap,
            calibrationProfileName = calibrationProfileName,
            calibrationOffsetDb = calibrationOffsetDb,
            locationLabel = locationLabel,
            strings = strings,
            pageNumber = pageNumber,
            includeWatermark = includeWatermark
        )
        document.finishPage(page1)

        // --- PAGE 2+: Detailed Incident Log Table ---
        val dateTimeFmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
        var idx = 0
        while (idx < sortedIncidents.size || (pageNumber == 1 && sortedIncidents.isEmpty())) {
            pageNumber++
            val pInfo = PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create()
            val page = document.startPage(pInfo)
            val canvas = page.canvas

            drawRunningHeader(canvas, strings.tableTitle, strings.documentTitle)
            var y = 84f
            drawTableHeader(canvas, y, strings)
            y += 22f

            val rowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#1E293B")
                textSize = 8.5f
            }
            val alertRowPaint = Paint(rowPaint).apply {
                color = Color.parseColor("#B91C1C")
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            val stripePaint = Paint().apply { color = Color.parseColor("#F8FAFC") }
            val dividerPaint = Paint().apply {
                color = Color.parseColor("#E2E8F0")
                strokeWidth = 0.7f
            }

            if (sortedIncidents.isEmpty()) {
                canvas.drawText("—", MARGIN_X + 4f, y + 14f, rowPaint)
                drawFooter(canvas, strings, pageNumber)
                if (includeWatermark) drawWatermark(canvas, strings.watermarkText)
                document.finishPage(page)
                break
            }

            var rowCounter = 0
            while (idx < sortedIncidents.size && y < PAGE_HEIGHT - 86f) {
                val inc = sortedIncidents[idx]
                if (rowCounter % 2 == 1) {
                    canvas.drawRect(MARGIN_X, y, PAGE_WIDTH - MARGIN_X, y + 22f, stripePaint)
                }

                val dtStr = dateTimeFmt.format(Date(inc.startedAtMs))
                val durStr = formatDurationShort(inc.durationMs)
                val catStr = truncate(strings.categoryLabelProvider(inc.category), 17)
                val peakStr = String.format(Locale.US, "%.1f %s", inc.peakDb, inc.weightingMode.label)
                val leqStr = String.format(Locale.US, "%.1f", inc.leqDb)
                val limStr = String.format(Locale.US, "%.0f", inc.thresholdDb)
                val modeTag = if (inc.isAutoCaptured) strings.autoLabel else strings.manualLabel
                val notePreview = truncate(
                    if (inc.notes.isNotBlank()) inc.notes else modeTag,
                    24
                )

                val textY = y + 14f
                canvas.drawText(dtStr, COL_TIME_X, textY, rowPaint)
                canvas.drawText(durStr, COL_DUR_X, textY, rowPaint)
                canvas.drawText(catStr, COL_CAT_X, textY, rowPaint)
                canvas.drawText(
                    peakStr,
                    COL_PEAK_X,
                    textY,
                    if (inc.exceededThreshold) alertRowPaint else rowPaint
                )
                canvas.drawText(leqStr, COL_LEQ_X, textY, rowPaint)
                canvas.drawText(limStr, COL_LIMIT_X, textY, rowPaint)
                canvas.drawText(notePreview, COL_NOTES_X, textY, rowPaint)

                canvas.drawLine(MARGIN_X, y + 22f, PAGE_WIDTH - MARGIN_X, y + 22f, dividerPaint)
                y += 22f
                rowCounter++
                idx++
            }

            drawFooter(canvas, strings, pageNumber)
            if (includeWatermark) drawWatermark(canvas, strings.watermarkText)
            document.finishPage(page)
        }

        // --- FINAL PAGE(S): Cryptographic SHA-256 Audio Integrity Appendix ---
        val hashedIncidents = sortedIncidents.filter { !it.audioSha256.isNullOrBlank() }
        if (hashedIncidents.isNotEmpty()) {
            var hIdx = 0
            while (hIdx < hashedIncidents.size) {
                pageNumber++
                val pInfo = PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create()
                val page = document.startPage(pInfo)
                val canvas = page.canvas

                drawRunningHeader(canvas, strings.integrityTitle, strings.documentTitle)
                val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.parseColor("#475569")
                    textSize = 9f
                }
                canvas.drawText(strings.integritySubtitle, MARGIN_X, 82f, subPaint)

                val monoPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.parseColor("#0F172A")
                    textSize = 7.8f
                    typeface = Typeface.MONOSPACE
                }
                val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.parseColor("#0F172A")
                    textSize = 8.5f
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                }
                val boxPaint = Paint().apply {
                    color = Color.parseColor("#F1F5F9")
                }

                var y = 98f
                while (hIdx < hashedIncidents.size && y < PAGE_HEIGHT - 96f) {
                    val inc = hashedIncidents[hIdx]
                    canvas.drawRoundRect(
                        RectF(MARGIN_X, y, PAGE_WIDTH - MARGIN_X, y + 34f),
                        4f,
                        4f,
                        boxPaint
                    )
                    val headerLine = "${inc.id}.aac  •  ${dateTimeFmt.format(Date(inc.startedAtMs))}  •  Lmax ${String.format(Locale.US, "%.1f", inc.peakDb)} ${inc.weightingMode.label}"
                    canvas.drawText(headerLine, MARGIN_X + 8f, y + 13f, labelPaint)
                    canvas.drawText("SHA-256: ${inc.audioSha256}", MARGIN_X + 8f, y + 26f, monoPaint)
                    y += 40f
                    hIdx++
                }

                drawFooter(canvas, strings, pageNumber)
                if (includeWatermark) drawWatermark(canvas, strings.watermarkText)
                document.finishPage(page)
            }
        }

        FileOutputStream(outputFile).use { fos ->
            document.writeTo(fos)
            fos.flush()
        }
        document.close()
        return outputFile
    }

    private fun drawOverviewPage(
        canvas: Canvas,
        incidents: List<IncidentRecord>,
        heatmap: DayHourHeatmap,
        calibrationProfileName: String,
        calibrationOffsetDb: Double,
        locationLabel: String,
        strings: PdfReportStrings,
        pageNumber: Int,
        includeWatermark: Boolean
    ) {
        // Dark forensic header banner
        val bannerPaint = Paint().apply { color = Color.parseColor("#0B101B") }
        canvas.drawRect(0f, 0f, PAGE_WIDTH.toFloat(), 112f, bannerPaint)

        val accentPaint = Paint().apply { color = Color.parseColor("#00C4A7") }
        canvas.drawRect(0f, 108f, PAGE_WIDTH.toFloat(), 112f, accentPaint)

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 20f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val subtitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#94A3B8")
            textSize = 10f
        }
        val brandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#00E5C3")
            textSize = 9.5f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }

        canvas.drawText("DECIBELPROOF", MARGIN_X, 34f, brandPaint)
        canvas.drawText(strings.documentTitle, MARGIN_X, 62f, titlePaint)
        canvas.drawText(strings.documentSubtitle, MARGIN_X, 82f, subtitlePaint)

        // Metadata box
        val dateFmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
        val periodText = if (incidents.isNotEmpty()) {
            "${dateFmt.format(Date(incidents.first().startedAtMs))} — ${dateFmt.format(Date(incidents.last().startedAtMs))}"
        } else {
            "—"
        }
        val offsetFormatted = String.format(Locale.US, "%+.1f dB", calibrationOffsetDb)

        val metaBg = Paint().apply { color = Color.parseColor("#F8FAFC") }
        val metaBorder = Paint().apply {
            color = Color.parseColor("#CBD5E1")
            style = Paint.Style.STROKE
            strokeWidth = 1f
        }
        val metaRect = RectF(MARGIN_X, 128f, PAGE_WIDTH - MARGIN_X, 198f)
        canvas.drawRoundRect(metaRect, 6f, 6f, metaBg)
        canvas.drawRoundRect(metaRect, 6f, 6f, metaBorder)

        val metaKeyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#475569")
            textSize = 8.5f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val metaValPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            textSize = 9f
        }

        canvas.drawText("${strings.periodLabel}:", MARGIN_X + 12f, 148f, metaKeyPaint)
        canvas.drawText(periodText, MARGIN_X + 115f, 148f, metaValPaint)

        canvas.drawText("${strings.locationLabel}:", MARGIN_X + 12f, 166f, metaKeyPaint)
        canvas.drawText(
            locationLabel.ifBlank { "—" },
            MARGIN_X + 115f,
            166f,
            metaValPaint
        )

        canvas.drawText("${strings.calibrationLabel}:", MARGIN_X + 12f, 184f, metaKeyPaint)
        canvas.drawText(
            "$calibrationProfileName ($offsetFormatted)   •   ${strings.generatedLabel}: ${dateFmt.format(Date())}",
            MARGIN_X + 115f,
            184f,
            metaValPaint
        )

        // Executive Summary KPI Cards
        val sectionTitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            textSize = 12.5f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        canvas.drawText(strings.summaryTitle, MARGIN_X, 224f, sectionTitlePaint)

        val kpis = listOf(
            strings.kpiIncidents to heatmap.totalIncidents.toString(),
            strings.kpiMaxPeak to String.format(Locale.US, "%.1f dB", heatmap.overallPeakDb),
            strings.kpiOverallLeq to String.format(Locale.US, "%.1f dB", heatmap.overallLeqDb),
            strings.kpiExceedances to heatmap.thresholdExceedanceCount.toString(),
            strings.kpiNightEvents to heatmap.nightIncidentCount.toString()
        )
        val totalW = PAGE_WIDTH - 2 * MARGIN_X
        val gap = 8f
        val cardW = (totalW - gap * (kpis.size - 1)) / kpis.size
        val cardTop = 236f
        val cardBottom = 296f

        val cardBg = Paint().apply { color = Color.parseColor("#F1F5F9") }
        val kpiValPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0B101B")
            textSize = 15f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val kpiLblPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#64748B")
            textSize = 7.5f
        }

        kpis.forEachIndexed { i, (label, value) ->
            val left = MARGIN_X + i * (cardW + gap)
            val rect = RectF(left, cardTop, left + cardW, cardBottom)
            canvas.drawRoundRect(rect, 6f, 6f, cardBg)
            canvas.drawText(value, left + 10f, cardTop + 28f, kpiValPaint)
            canvas.drawText(truncate(label, 16), left + 10f, cardTop + 46f, kpiLblPaint)
        }

        // Day x Hour Heatmap Section
        canvas.drawText(strings.heatmapTitle, MARGIN_X, 330f, sectionTitlePaint)
        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#475569")
            textSize = 8.5f
        }
        canvas.drawText(strings.heatmapSubtitle, MARGIN_X, 345f, subPaint)

        drawHeatmapGrid(
            canvas = canvas,
            heatmap = heatmap,
            dayLabels = strings.dayLabels,
            startX = MARGIN_X,
            startY = 362f,
            totalWidth = totalW
        )

        // Orientation / Calibration Disclaimer box at bottom of Page 1
        val discBg = Paint().apply { color = Color.parseColor("#FEF3C7") }
        val discBorder = Paint().apply {
            color = Color.parseColor("#F59E0B")
            style = Paint.Style.STROKE
            strokeWidth = 0.8f
        }
        val discRect = RectF(MARGIN_X, 640f, PAGE_WIDTH - MARGIN_X, 748f)
        canvas.drawRoundRect(discRect, 6f, 6f, discBg)
        canvas.drawRoundRect(discRect, 6f, 6f, discBorder)

        val discPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#78350F")
            textSize = 8.5f
        }
        drawWrappedText(
            canvas = canvas,
            text = strings.disclaimerText,
            x = MARGIN_X + 12f,
            startY = 660f,
            maxWidth = totalW - 24f,
            lineHeight = 13f,
            paint = discPaint
        )

        drawFooter(canvas, strings, pageNumber)
        if (includeWatermark) {
            drawWatermark(canvas, strings.watermarkText)
        }
    }

    private fun drawHeatmapGrid(
        canvas: Canvas,
        heatmap: DayHourHeatmap,
        dayLabels: List<String>,
        startX: Float,
        startY: Float,
        totalWidth: Float
    ) {
        val labelColW = 34f
        val cellGap = 2f
        val cellW = (totalWidth - labelColW - cellGap * 23) / 24f
        val cellH = 24f

        val axisPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#64748B")
            textSize = 7.5f
        }
        val cellTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 7.5f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val cellPaint = Paint(Paint.ANTI_ALIAS_FLAG)

        // Hour headers (00, 03, 06, 09, 12, 15, 18, 21)
        for (h in 0 until 24) {
            if (h % 3 == 0) {
                val x = startX + labelColW + h * (cellW + cellGap)
                canvas.drawText(String.format(Locale.US, "%02d", h), x + 2f, startY + 9f, axisPaint)
            }
        }

        val gridTop = startY + 16f
        val maxCount = heatmap.maxCellCount.coerceAtLeast(1)

        for (d in 0 until 7) {
            val rowTop = gridTop + d * (cellH + cellGap)
            val dayLbl = dayLabels.getOrElse(d) { "D${d + 1}" }
            canvas.drawText(dayLbl, startX, rowTop + 15f, axisPaint)

            for (h in 0 until 24) {
                val cell = heatmap.cells[d][h]
                val left = startX + labelColW + h * (cellW + cellGap)
                val rect = RectF(left, rowTop, left + cellW, rowTop + cellH)
                cellPaint.color = heatColor(cell.count, maxCount, cell.maxDb)
                canvas.drawRoundRect(rect, 3f, 3f, cellPaint)

                if (cell.count > 0) {
                    canvas.drawText(
                        cell.count.toString(),
                        rect.centerX(),
                        rect.centerY() + 3f,
                        cellTextPaint
                    )
                }
            }
        }

        // Color Legend
        val legendY = gridTop + 7 * (cellH + cellGap) + 18f
        val swatches = listOf(
            Color.parseColor("#E2E8F0") to "0",
            Color.parseColor("#38BDF8") to "Low",
            Color.parseColor("#F59E0B") to "Medium",
            Color.parseColor("#EF4444") to "High / Peak"
        )
        var lx = startX + labelColW
        for ((color, label) in swatches) {
            cellPaint.color = color
            canvas.drawRoundRect(RectF(lx, legendY - 8f, lx + 12f, legendY + 4f), 2f, 2f, cellPaint)
            canvas.drawText(label, lx + 16f, legendY + 1f, axisPaint)
            lx += 78f
        }
    }

    private fun heatColor(count: Int, maxCount: Int, maxDb: Double): Int {
        if (count <= 0) return Color.parseColor("#E2E8F0")
        val ratio = count.toFloat() / maxCount.toFloat()
        return when {
            ratio >= 0.7f || maxDb >= 70.0 -> Color.parseColor("#EF4444")
            ratio >= 0.35f || maxDb >= 55.0 -> Color.parseColor("#F59E0B")
            else -> Color.parseColor("#0EA5E9")
        }
    }

    private fun drawRunningHeader(canvas: Canvas, sectionTitle: String, docTitle: String) {
        val headerBg = Paint().apply { color = Color.parseColor("#0B101B") }
        canvas.drawRect(0f, 0f, PAGE_WIDTH.toFloat(), 54f, headerBg)

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 13f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val rightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#00E5C3")
            textSize = 9f
            textAlign = Paint.Align.RIGHT
        }
        canvas.drawText(sectionTitle, MARGIN_X, 34f, titlePaint)
        canvas.drawText(docTitle, PAGE_WIDTH - MARGIN_X, 33f, rightPaint)
    }

    private fun drawTableHeader(canvas: Canvas, y: Float, strings: PdfReportStrings) {
        val bg = Paint().apply { color = Color.parseColor("#E2E8F0") }
        canvas.drawRect(MARGIN_X, y, PAGE_WIDTH - MARGIN_X, y + 20f, bg)

        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            textSize = 8f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val ty = y + 13.5f
        canvas.drawText(strings.colDateTime, COL_TIME_X, ty, p)
        canvas.drawText(strings.colDuration, COL_DUR_X, ty, p)
        canvas.drawText(strings.colCategory, COL_CAT_X, ty, p)
        canvas.drawText(strings.colPeak, COL_PEAK_X, ty, p)
        canvas.drawText(strings.colLeq, COL_LEQ_X, ty, p)
        canvas.drawText(strings.colLimit, COL_LIMIT_X, ty, p)
        canvas.drawText(strings.colNotes, COL_NOTES_X, ty, p)
    }

    private fun drawFooter(canvas: Canvas, strings: PdfReportStrings, pageNumber: Int) {
        val linePaint = Paint().apply {
            color = Color.parseColor("#CBD5E1")
            strokeWidth = 0.7f
        }
        canvas.drawLine(MARGIN_X, PAGE_HEIGHT - 42f, PAGE_WIDTH - MARGIN_X, PAGE_HEIGHT - 42f, linePaint)

        val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#64748B")
            textSize = 8f
        }
        canvas.drawText("DecibelProof — Offline Acoustic Evidence Logger", MARGIN_X, PAGE_HEIGHT - 26f, footerPaint)
        footerPaint.textAlign = Paint.Align.RIGHT
        canvas.drawText("${strings.pageLabel} $pageNumber", PAGE_WIDTH - MARGIN_X, PAGE_HEIGHT - 26f, footerPaint)
    }

    private fun drawWatermark(canvas: Canvas, text: String) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(38, 185, 28, 28)
            textSize = 36f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        canvas.save()
        canvas.translate(PAGE_WIDTH / 2f, PAGE_HEIGHT / 2f)
        canvas.rotate(-35f)
        canvas.drawText(text, 0f, 0f, paint)
        canvas.restore()
    }

    private fun drawWrappedText(
        canvas: Canvas,
        text: String,
        x: Float,
        startY: Float,
        maxWidth: Float,
        lineHeight: Float,
        paint: Paint
    ) {
        val words = text.split(" ")
        var line = StringBuilder()
        var y = startY
        for (word in words) {
            val candidate = if (line.isEmpty()) word else "$line $word"
            if (paint.measureText(candidate) > maxWidth && line.isNotEmpty()) {
                canvas.drawText(line.toString(), x, y, paint)
                y += lineHeight
                line = StringBuilder(word)
            } else {
                line = StringBuilder(candidate)
            }
        }
        if (line.isNotEmpty()) {
            canvas.drawText(line.toString(), x, y, paint)
        }
    }

    private fun formatDurationShort(durationMs: Long): String {
        val sec = (durationMs / 1000L).coerceAtLeast(0L)
        val m = sec / 60
        val s = sec % 60
        return if (m > 0) "${m}m ${s}s" else "${s}s"
    }

    private fun truncate(text: String, maxChars: Int): String {
        return if (text.length <= maxChars) text else text.take(maxChars - 1) + "…"
    }

    companion object {
        const val PAGE_WIDTH = 595
        const val PAGE_HEIGHT = 842
        private const val MARGIN_X = 36f

        private const val COL_TIME_X = 40f
        private const val COL_DUR_X = 128f
        private const val COL_CAT_X = 168f
        private const val COL_PEAK_X = 262f
        private const val COL_LEQ_X = 326f
        private const val COL_LIMIT_X = 364f
        private const val COL_NOTES_X = 402f
    }
}
