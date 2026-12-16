package com.worktools.emptylog

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream

/** Draws the report onto real PDF pages (A4) using Android's built-in PdfDocument. */
private class PdfReportCanvas(private val doc: PdfDocument) : ReportCanvas {
    override val width = 595f   // A4 in points
    override val height = 842f
    private var pageNo = 0
    private var page: PdfDocument.Page = start()
    private val canvas: Canvas get() = page.canvas
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    private fun start(): PdfDocument.Page {
        pageNo++
        return doc.startPage(PdfDocument.PageInfo.Builder(595, 842, pageNo).create())
    }

    override fun newPage() {
        doc.finishPage(page)
        page = start()
    }

    fun finish() = doc.finishPage(page)

    private fun setFont(size: Float, bold: Boolean) {
        paint.typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        paint.textSize = size
    }

    override fun text(x: Float, y: Float, s: String, size: Float, bold: Boolean, color: Int, right: Boolean) {
        setFont(size, bold)
        paint.color = color
        paint.style = Paint.Style.FILL
        paint.textAlign = if (right) Paint.Align.RIGHT else Paint.Align.LEFT
        canvas.drawText(s, x, y, paint)
        paint.textAlign = Paint.Align.LEFT
    }

    override fun textWidth(s: String, size: Float, bold: Boolean): Float {
        setFont(size, bold)
        return paint.measureText(s)
    }

    override fun rect(x: Float, y: Float, w: Float, h: Float, color: Int) {
        paint.color = color
        paint.style = Paint.Style.FILL
        canvas.drawRect(x, y, x + w, y + h, paint)
    }

    override fun line(x1: Float, y1: Float, x2: Float, y2: Float, color: Int, width: Float) {
        paint.color = color
        paint.strokeWidth = width
        canvas.drawLine(x1, y1, x2, y2, paint)
    }
}

/**
 * Builds the PDF report + two CSV files (all waits, per day) and opens the share menu
 * (WhatsApp, e-mail, Drive, save to Files, ...).
 */
fun exportReport(ctx: Context, report: Report) {
    try {
        val dir = File(ctx.cacheDir, "reports").apply {
            mkdirs()
            listFiles()?.forEach { it.delete() } // only keep the latest export
        }
        val base = "EmptyLog-${report.range.fileTag}"

        val pdf = File(dir, "$base.pdf")
        val doc = PdfDocument()
        try {
            val canvas = PdfReportCanvas(doc)
            drawReport(report, canvas)
            canvas.finish()
            FileOutputStream(pdf).use { doc.writeTo(it) }
        } finally {
            doc.close()
        }
        val waits = File(dir, "$base-waits.csv").apply { writeText(waitsCsv(report), Charsets.UTF_8) }
        val days = File(dir, "$base-days.csv").apply { writeText(daysCsv(report), Charsets.UTF_8) }

        val authority = ctx.packageName + ".files"
        val uris = arrayListOf<Uri>(
            FileProvider.getUriForFile(ctx, authority, pdf),
            FileProvider.getUriForFile(ctx, authority, waits),
            FileProvider.getUriForFile(ctx, authority, days),
        )
        val send = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "*/*"
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            putExtra(Intent.EXTRA_SUBJECT, "Empty Log · ${report.range.title} · ${report.range.subtitle}")
            putExtra(
                Intent.EXTRA_TEXT,
                "${report.range.title} (${report.range.subtitle}): ${report.logs.size} empty locations, " +
                    "${formatDuration(report.lostMs)} lost waiting for PR. " +
                    "Norm ${report.pct?.let { formatPct(it) } ?: "—"}, excl. PR waits ${report.adjustedPct?.let { formatPct(it) } ?: "—"}.",
            )
            clipData = ClipData.newRawUri("report", uris[0]).apply {
                addItem(ClipData.Item(uris[1]))
                addItem(ClipData.Item(uris[2]))
            }
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        ctx.startActivity(Intent.createChooser(send, "Share ${report.range.title.lowercase()}"))
    } catch (e: Exception) {
        Toast.makeText(ctx, "Export failed: ${e.message}", Toast.LENGTH_LONG).show()
    }
}
