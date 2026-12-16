package com.worktools.emptylog

import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.BasicStroke
import java.awt.Font
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.geom.Line2D
import java.awt.geom.Rectangle2D
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

/** Draws the report like the phone does (same layout code), but into PNG images for checking. */
private class AwtCanvas(private val dir: File, private val name: String, private val scale: Float = 2f) : ReportCanvas {
    override val width = 595f
    override val height = 842f
    private var n = 0
    private lateinit var img: BufferedImage
    private lateinit var g: Graphics2D

    init { begin() }

    private fun begin() {
        n++
        img = BufferedImage((width * scale).toInt(), (height * scale).toInt(), BufferedImage.TYPE_INT_RGB)
        g = img.createGraphics()
        g.color = java.awt.Color.WHITE
        g.fillRect(0, 0, img.width, img.height)
        g.scale(scale.toDouble(), scale.toDouble())
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON)
    }

    fun finish(): Int { ImageIO.write(img, "png", File(dir, "${name}_page$n.png")); return n }

    override fun newPage() { finish(); begin() }

    private fun font(size: Float, bold: Boolean) = Font(Font.SANS_SERIF, if (bold) Font.BOLD else Font.PLAIN, 1).deriveFont(size)

    override fun text(x: Float, y: Float, s: String, size: Float, bold: Boolean, color: Int, right: Boolean) {
        g.font = font(size, bold)
        g.color = java.awt.Color(color, true)
        val w = if (right) textWidth(s, size, bold) else 0f
        g.drawString(s, x - w, y)
    }

    override fun textWidth(s: String, size: Float, bold: Boolean): Float =
        font(size, bold).getStringBounds(s, g.fontRenderContext).width.toFloat()

    override fun rect(x: Float, y: Float, w: Float, h: Float, color: Int) {
        g.color = java.awt.Color(color, true)
        g.fill(Rectangle2D.Float(x, y, w, h))
    }

    override fun line(x1: Float, y1: Float, x2: Float, y2: Float, color: Int, width: Float) {
        g.color = java.awt.Color(color, true)
        g.stroke = BasicStroke(width)
        g.draw(Line2D.Float(x1, y1, x2, y2))
    }
}

class ReportPreviewTest {
    init { System.setProperty("java.awt.headless", "true") }

    private val out = File("build/report-preview").apply { mkdirs() }
    private val norm = Norm()
    private val now = timeOnDay("2026-12-16", 15, 10)
    private val locs = listOf("7-334-PB", "5-547-P4", "5-226-P", "12-118-PD", "7-334-PB", "3-090-PA2", "7-340-PC")
    private val comments = listOf(
        "", "Reach truck busy in aisle 5, nobody answered the radio for a long time so I kept waiting",
        "", "Asked team lead twice", "", "Stock missing, PR came from the other hall", "",
    )

    private fun sample(days: Int, perDay: Int): Pair<List<LogEntry>, Map<String, DayStats>> {
        val logs = ArrayList<LogEntry>()
        val stats = HashMap<String, DayStats>()
        var id = 1L
        for (d in 0 until days) {
            val key = dayKey(now - d * 24L * 3600_000L)
            val start = timeOnDay(key, 6, 30)
            for (i in 0 until perDay) {
                val s = start + (40 + i * 55) * 60_000L
                val dur = (4 + (i * 7 + d * 3) % 19) * 60_000L + 17_000L
                logs.add(LogEntry(id, s, s + dur, locs[(i + d) % locs.size], comments[(i + d) % comments.size]))
                id++
            }
            stats[key] = DayStats(key, 1250 + (d * 97) % 300, 0, start, if (d == 0) null else start + (510 + (d % 3) * 30) * 60_000L)
        }
        return logs to stats
    }

    @Test
    fun weeklyReport() {
        val (logs, stats) = sample(days = 5, perDay = 4)
        val r = buildReport(reportRange(ReportPeriod.WEEK, now), norm, logs, stats, now)
        val c = AwtCanvas(out, "report_week")
        drawReport(r, c)
        val pages = c.finish()
        assertTrue(pages >= 1)
        File(out, "report_week-waits.csv").writeText(waitsCsv(r))
        File(out, "report_week-days.csv").writeText(daysCsv(r))
    }

    @Test
    fun longReportPaginates() {
        val (logs, stats) = sample(days = 14, perDay = 6)
        val r = buildReport(reportRange(ReportPeriod.ALL, now), norm, logs, stats, now)
        val c = AwtCanvas(out, "report_all")
        drawReport(r, c)
        assertTrue("long report should use several pages", c.finish() >= 3)
    }

    @Test
    fun emptyDayReport() {
        val r = buildReport(reportRange(ReportPeriod.DAY, now), norm, emptyList(), emptyMap(), now)
        val c = AwtCanvas(out, "report_empty")
        drawReport(r, c)
        c.finish()
    }
}
