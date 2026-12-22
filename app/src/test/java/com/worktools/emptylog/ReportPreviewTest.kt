package com.worktools.emptylog

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Draws the report like the phone does (same layout code), but into SVG pages for checking.
 * Text width is estimated (wrapping only); right-aligned text uses SVG's own alignment.
 */
private class SvgCanvas(private val dir: File, private val name: String) : ReportCanvas {
    override val width = 595f
    override val height = 842f
    private var n = 0
    private val sb = StringBuilder()

    init { begin() }

    private fun begin() {
        n++
        sb.setLength(0)
        sb.append("<svg xmlns='http://www.w3.org/2000/svg' width='1190' height='1684' viewBox='0 0 595 842'>")
        sb.append("<rect width='595' height='842' fill='#ffffff'/>")
    }

    fun finish(): Int {
        sb.append("</svg>")
        File(dir, "${name}_page$n.svg").writeText(sb.toString())
        return n
    }

    override fun newPage() { finish(); begin() }

    private fun hex(c: Int) = String.format("#%06X", c and 0xFFFFFF)
    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    override fun text(x: Float, y: Float, s: String, size: Float, bold: Boolean, color: Int, right: Boolean) {
        sb.append("<text x='$x' y='$y' font-family='DejaVu Sans, Roboto, sans-serif' font-size='$size'")
        if (bold) sb.append(" font-weight='bold'")
        if (right) sb.append(" text-anchor='end'")
        sb.append(" fill='${hex(color)}'>${esc(s)}</text>")
    }

    override fun textWidth(s: String, size: Float, bold: Boolean): Float = s.length * size * (if (bold) 0.6f else 0.55f)

    override fun rect(x: Float, y: Float, w: Float, h: Float, color: Int) {
        sb.append("<rect x='$x' y='$y' width='$w' height='$h' fill='${hex(color)}'/>")
    }

    override fun line(x1: Float, y1: Float, x2: Float, y2: Float, color: Int, width: Float) {
        sb.append("<line x1='$x1' y1='$y1' x2='$x2' y2='$y2' stroke='${hex(color)}' stroke-width='$width'/>")
    }
}

class ReportPreviewTest {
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
        val c = SvgCanvas(out, "report_week")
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
        val c = SvgCanvas(out, "report_all")
        drawReport(r, c)
        assertTrue("long report should use several pages", c.finish() >= 3)
    }

    @Test
    fun weeklyReportPolishAndDutch() {
        val (logs, stats) = sample(days = 5, perDay = 4)
        for (l in listOf(Lang.PL, Lang.NL)) {
            I18n.use(l)
            try {
                val r = buildReport(reportRange(ReportPeriod.WEEK, now), norm, logs, stats, now)
                val c = SvgCanvas(out, "report_week_${l.code}")
                drawReport(r, c)
                c.finish()
            } finally {
                I18n.use(Lang.EN)
            }
        }
    }

    @Test
    fun emptyDayReport() {
        val r = buildReport(reportRange(ReportPeriod.DAY, now), norm, emptyList(), emptyMap(), now)
        val c = SvgCanvas(out, "report_empty")
        drawReport(r, c)
        c.finish()
    }
}
