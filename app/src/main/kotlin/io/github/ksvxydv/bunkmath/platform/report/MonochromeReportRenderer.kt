package io.github.ksvxydv.bunkmath.platform.report

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import androidx.core.content.FileProvider
import io.github.ksvxydv.bunkmath.domain.AttendanceReportData
import java.io.File
import java.io.FileOutputStream

/**
 * Zero-dependency on-device monochrome attendance report renderer (`PdfDocument` / `Canvas`).
 *
 * Writes strictly into `cacheDir/reports/` and supports cleanup on app startup.
 */
object MonochromeReportRenderer {

    private const val REPORTS_DIR_NAME = "reports"
    private const val PAGE_WIDTH = 595   // A4 portrait at 72 dpi
    private const val PAGE_HEIGHT = 842
    private const val PNG_WIDTH = 1080
    private const val INK_PRIMARY = 0xFF111215.toInt()
    private const val INK_MUTED = 0xFF5B5F66.toInt()
    private const val RULE_COLOR = 0xFFD6D7DA.toInt()
    private const val SURFACE_MUTED = 0xFFF4F4F5.toInt()

    fun reportsDir(context: Context): File =
        File(context.cacheDir, REPORTS_DIR_NAME).apply {
            if (!exists()) mkdirs()
        }

    /** Deletes all cached report files created in prior sessions. */
    fun cleanupCachedReports(context: Context) {
        val dir = File(context.cacheDir, REPORTS_DIR_NAME)
        if (!dir.exists()) return
        dir.listFiles()?.forEach { file ->
            runCatching { file.delete() }
        }
    }

    /** Renders [data] as a crisp monochrome PDF document inside `cacheDir/reports/`. */
    fun renderPdf(context: Context, data: AttendanceReportData): File {
        val safeDate = data.generatedDateLabel.replace(Regex("[^A-Za-z0-9]+"), "-").lowercase()
        val outFile = File(reportsDir(context), "bunkmath-report-$safeDate.pdf")
        val document = PdfDocument()
        try {
            val rowsPerFirstPage = 18
            val rowsPerNextPage = 24
            val chunks = mutableListOf<List<io.github.ksvxydv.bunkmath.domain.AttendanceReportRow>>()
            if (data.rows.isEmpty()) {
                chunks.add(emptyList())
            } else {
                chunks.add(data.rows.take(rowsPerFirstPage))
                var offset = rowsPerFirstPage
                while (offset < data.rows.size) {
                    chunks.add(data.rows.drop(offset).take(rowsPerNextPage))
                    offset += rowsPerNextPage
                }
            }

            chunks.forEachIndexed { pageIndex, pageRows ->
                val pageInfo = PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageIndex + 1).create()
                val page = document.startPage(pageInfo)
                drawReportPage(
                    canvas = page.canvas,
                    width = PAGE_WIDTH.toFloat(),
                    height = PAGE_HEIGHT.toFloat(),
                    scale = 1f,
                    data = data,
                    rows = pageRows,
                    includeHeader = pageIndex == 0,
                    pageLabel = "Page ${pageIndex + 1} of ${chunks.size}",
                )
                document.finishPage(page)
            }

            FileOutputStream(outFile).use { stream ->
                document.writeTo(stream)
            }
        } finally {
            document.close()
        }
        return outFile
    }

    /** Renders [data] as a high-contrast monochrome PNG inside `cacheDir/reports/`. */
    fun renderPng(context: Context, data: AttendanceReportData): File {
        val safeDate = data.generatedDateLabel.replace(Regex("[^A-Za-z0-9]+"), "-").lowercase()
        val outFile = File(reportsDir(context), "bunkmath-report-$safeDate.png")
        val scale = PNG_WIDTH.toFloat() / PAGE_WIDTH.toFloat()
        val rowCount = data.rows.size.coerceAtLeast(1)
        val logicalHeight = (300f + rowCount * 30f + 72f).coerceAtLeast(620f)
        val bitmapHeight = (logicalHeight * scale).toInt()
        val bitmap = Bitmap.createBitmap(PNG_WIDTH, bitmapHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawReportPage(
            canvas = canvas,
            width = PAGE_WIDTH.toFloat(),
            height = logicalHeight,
            scale = scale,
            data = data,
            rows = data.rows,
            includeHeader = true,
            pageLabel = "BunkMath Attendance Summary",
        )
        FileOutputStream(outFile).use { stream ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
        }
        bitmap.recycle()
        return outFile
    }

    /** Launches the standard Android share sheet via [FileProvider] (`ACTION_SEND`). */
    fun shareReportFile(context: Context, file: File, mimeType: String, chooserTitle: String) {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file,
        )
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(shareIntent, chooserTitle).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }

    private fun drawReportPage(
        canvas: Canvas,
        width: Float,
        height: Float,
        scale: Float,
        data: AttendanceReportData,
        rows: List<io.github.ksvxydv.bunkmath.domain.AttendanceReportRow>,
        includeHeader: Boolean,
        pageLabel: String,
    ) {
        canvas.save()
        canvas.scale(scale, scale)
        canvas.drawColor(Color.WHITE)

        val margin = 40f
        val contentWidth = width - margin * 2f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        var y = margin

        if (includeHeader) {
            paint.color = INK_MUTED
            paint.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            paint.textSize = 9f
            canvas.drawText("BUNKMATH · ATTENDANCE SUMMARY", margin, y + 10f, paint)

            paint.color = INK_PRIMARY
            paint.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            paint.textSize = 22f
            canvas.drawText(data.semesterName, margin, y + 36f, paint)

            paint.color = INK_MUTED
            paint.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
            paint.textSize = 10.5f
            canvas.drawText("Generated ${data.generatedDateLabel}", margin, y + 54f, paint)
            y += 74f

            // Monochrome hero summary card
            paint.color = SURFACE_MUTED
            canvas.drawRect(margin, y, width - margin, y + 72f, paint)
            paint.color = RULE_COLOR
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 1f
            canvas.drawRect(margin, y, width - margin, y + 72f, paint)
            paint.style = Paint.Style.FILL

            paint.color = INK_PRIMARY
            paint.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            paint.textSize = 28f
            canvas.drawText(data.overallPercentageLabel, margin + 18f, y + 46f, paint)

            val statX1 = margin + contentWidth * 0.40f
            val statX2 = margin + contentWidth * 0.72f
            paint.color = INK_MUTED
            paint.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
            paint.textSize = 9f
            canvas.drawText("ATTENDED / HELD", statX1, y + 28f, paint)
            canvas.drawText("TARGET", statX2, y + 28f, paint)

            paint.color = INK_PRIMARY
            paint.typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            paint.textSize = 14f
            canvas.drawText(data.overallAttendedOverTotal, statX1, y + 49f, paint)
            canvas.drawText(data.targetPercentLabel, statX2, y + 49f, paint)
            y += 98f
        } else {
            paint.color = INK_MUTED
            paint.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            paint.textSize = 10f
            canvas.drawText("${data.semesterName} (continued)", margin, y + 10f, paint)
            y += 28f
        }

        // Table column X positions
        val colCode = margin
        val colName = margin + 68f
        val colRatio = width - margin - 160f
        val colPct = width - margin - 88f
        val colStatus = width - margin - 34f

        // Table header
        paint.color = INK_MUTED
        paint.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        paint.textSize = 8.5f
        canvas.drawText("CODE", colCode, y + 10f, paint)
        canvas.drawText("SUBJECT", colName, y + 10f, paint)
        canvas.drawText("ATT/TOT", colRatio, y + 10f, paint)
        canvas.drawText("%", colPct, y + 10f, paint)
        canvas.drawText("STATUS", colStatus, y + 10f, paint)
        y += 18f

        paint.color = INK_PRIMARY
        paint.strokeWidth = 1f
        canvas.drawLine(margin, y, width - margin, y, paint)
        y += 6f

        if (rows.isEmpty()) {
            paint.color = INK_MUTED
            paint.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
            paint.textSize = 10.5f
            canvas.drawText("No active subjects in this semester.", margin, y + 22f, paint)
        } else {
            val rowHeight = 28f
            rows.forEach { row ->
                val baseline = y + 18f
                paint.color = INK_MUTED
                paint.typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
                paint.textSize = 9.5f
                canvas.drawText(row.code.take(9), colCode, baseline, paint)

                paint.color = INK_PRIMARY
                paint.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
                paint.textSize = 10f
                canvas.drawText(row.name.take(34), colName, baseline, paint)

                paint.color = INK_MUTED
                paint.typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
                paint.textSize = 9.5f
                canvas.drawText(row.attendedOverTotal, colRatio, baseline, paint)

                paint.color = INK_PRIMARY
                paint.typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                canvas.drawText(row.percentageLabel, colPct, baseline, paint)

                paint.typeface = Typeface.create(
                    Typeface.SANS_SERIF,
                    if (row.isOnTrack) Typeface.NORMAL else Typeface.BOLD,
                )
                paint.color = if (row.isOnTrack) INK_MUTED else INK_PRIMARY
                canvas.drawText(row.statusLabel, colStatus, baseline, paint)

                y += rowHeight
                paint.color = RULE_COLOR
                paint.strokeWidth = 0.6f
                canvas.drawLine(margin, y, width - margin, y, paint)
            }
        }

        // Footer
        paint.color = INK_MUTED
        paint.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        paint.textSize = 8.5f
        canvas.drawText(pageLabel, margin, height - 22f, paint)
        canvas.restore()
    }
}
