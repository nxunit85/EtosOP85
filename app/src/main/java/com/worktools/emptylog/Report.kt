package com.worktools.emptylog

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

// ================================================================ Periods

enum class ReportPeriod(private val labelEn: String) {
    DAY("Today"), WEEK("This week"), MONTH("This month"), ALL("All time");

    val label: String get() = t(labelEn)
}

/** Inclusive range of day keys (yyyy-MM-dd); null = open ended. */
data class ReportRange(val fromKey: String?, val toKey: String?, val title: String, val subtitle: String, val fileTag: String)

private fun keyOf(c: Calendar) = dayKey(c.timeInMillis)
private fun Double.roundToIntSafe(): Int = Math.round(this).toInt()
private fun fmt(pattern: String, ms: Long) = SimpleDateFormat(pattern, I18n.lang.locale).format(Date(ms))

fun reportRange(period: ReportPeriod, now: Long, day: String? = null): ReportRange {
    val c = Calendar.getInstance()
    c.timeInMillis = now
    return when (period) {
        ReportPeriod.DAY -> {
            val key = day ?: dayKey(now)
            ReportRange(key, key, t("Daily report"), dayLabel(key), "day-$key")
        }
        ReportPeriod.WEEK -> {
            c.firstDayOfWeek = Calendar.MONDAY
            c.minimalDaysInFirstWeek = 4 // ISO weeks
            val week = c.get(Calendar.WEEK_OF_YEAR)
            val diff = (c.get(Calendar.DAY_OF_WEEK) - Calendar.MONDAY + 7) % 7
            c.add(Calendar.DAY_OF_YEAR, -diff)
            val from = keyOf(c)
            val fromMs = c.timeInMillis
            c.add(Calendar.DAY_OF_YEAR, 6)
            val to = keyOf(c)
            ReportRange(
                from, to, t("Weekly report"),
                "Week $week · ${fmt("dd.MM.yyyy", fromMs)} – ${fmt("dd.MM.yyyy", c.timeInMillis)}",
                "week-${fmt("yyyy", fromMs)}-${"%02d".format(week)}",
            )
        }
        ReportPeriod.MONTH -> {
            c.set(Calendar.DAY_OF_MONTH, 1)
            val from = keyOf(c)
            val label = fmt("MMMM yyyy", c.timeInMillis)
            c.set(Calendar.DAY_OF_MONTH, c.getActualMaximum(Calendar.DAY_OF_MONTH))
            ReportRange(from, keyOf(c), t("Monthly report"), label, "month-${from.substring(0, 7)}")
        }
        ReportPeriod.ALL -> ReportRange(null, null, t("Full report"), t("All logged data"), "all")
    }
}

private fun ReportRange.contains(key: String) = (fromKey == null || key >= fromKey) && (toKey == null || key <= toKey)

// ================================================================ Data

data class ReportDay(
    val key: String,
    val stats: DayStats?,
    val logs: List<LogEntry>,
    val workMin: Int,
    val pct: Double?,
    val adjustedPct: Double?,
    val lostMs: Long,
    val inProgress: Boolean = false,   // shift still running: listed, but not counted in the ratings yet
    val eval: DayEval? = null,         // per-position times, items and ratings
)

data class Report(
    val range: ReportRange,
    val generatedAt: Long,
    val norm: Norm,
    val days: List<ReportDay>,          // oldest first
    val logs: List<LogEntry>,           // finished waits, oldest first
    val daysWithItems: Int,
    val items: Int,                     // case items
    val unitItems: Int = 0,
    val workMin: Int,
    val caseMin: Int = 0,
    val unitMin: Int = 0,
    val oddMin: Int = 0,
    val casePct: Double? = null,
    val unitPct: Double? = null,
    val pct: Double?,
    val adjustedPct: Double?,
    val lostMs: Long,
    val avgWaitMs: Long?,
    val longest: LogEntry?,
    val lostItems: Double,
    val topLocations: List<LocationStat>,
    val topAisles: List<LocationStat>,
)

fun buildReport(
    range: ReportRange,
    norm: Norm,
    allLogs: List<LogEntry>,
    allStats: Map<String, DayStats>,
    now: Long,
    swaps: Map<String, List<Swap>> = emptyMap(),
): Report {
    val logs = allLogs.filter { it.stoppedAt != null && range.contains(dayKey(it.startedAt)) }.sortedBy { it.startedAt }
    val logsByDay = logs.groupBy { dayKey(it.startedAt) }
    val keys = (logsByDay.keys + allStats.values
        .filter { range.contains(it.day) && (it.items + it.unitItems > 0 || it.shiftStart != null) }
        .map { it.day }).toSortedSet()

    var caseItems = 0
    var unitItems = 0
    var earned = 0.0
    var normWork = 0.0
    var lostNorm = 0.0
    var work = 0.0
    var caseW = 0.0
    var unitW = 0.0
    var oddW = 0.0
    val days = keys.map { k ->
        val st = allStats[k]
        val dayLogs = logsByDay[k].orEmpty()
        val lost = dayLogs.sumOf { it.durationMs }
        val running = st?.inProgress(now) == true
        val e = evalDay(norm, st, swaps[k].orEmpty(), dayLogs, now)
        val counted = st != null && !running && e.pct != null
        if (counted) {
            caseItems += st!!.items
            unitItems += st.unitItems
            earned += e.earnedMin
            normWork += e.normWorkMin
            lostNorm += e.lostMin
            work += e.totalWorkMin
            caseW += e.caseWorkMin
            unitW += e.unitWorkMin
            oddW += e.oddWorkMin
        }
        ReportDay(
            key = k,
            stats = st,
            logs = dayLogs,
            workMin = e.totalWorkMin.roundToIntSafe(),
            pct = if (counted) e.pct else null,
            adjustedPct = if (counted) (if (e.lostMin > 0) e.adjustedPct else e.pct) else null,
            lostMs = lost,
            inProgress = running,
            eval = e,
        )
    }

    val lost = logs.sumOf { it.durationMs }
    val located = logs.filter { isValidLocation(it.location) }
    fun top(groups: Map<String, List<LogEntry>>, n: Int) = groups
        .map { (k, v) -> LocationStat(k, v.size, v.sumOf { it.durationMs }) }
        .sortedWith(compareByDescending<LocationStat> { it.count }.thenByDescending { it.totalMs })
        .take(n)

    return Report(
        range = range,
        generatedAt = now,
        norm = norm,
        days = days,
        logs = logs,
        daysWithItems = days.count { it.pct != null },
        items = caseItems,
        unitItems = unitItems,
        workMin = work.roundToIntSafe(),
        caseMin = caseW.roundToIntSafe(),
        unitMin = unitW.roundToIntSafe(),
        oddMin = oddW.roundToIntSafe(),
        casePct = if (caseW >= 1.0 && caseItems > 0) caseItems * 60.0 / norm.perHour / caseW * 100.0 else null,
        unitPct = if (unitW >= 1.0 && unitItems > 0) unitItems * 60.0 / norm.unitPerHour / unitW * 100.0 else null,
        pct = if (normWork >= 1.0) earned / normWork * 100.0 else null,
        adjustedPct = if (normWork - lostNorm >= 1.0) earned / (normWork - lostNorm) * 100.0 else null,
        lostMs = lost,
        avgWaitMs = if (logs.isNotEmpty()) lost / logs.size else null,
        longest = logs.maxByOrNull { it.durationMs },
        lostItems = norm.perHour * (lost / 60000.0) / 60.0,
        topLocations = top(located.groupBy { it.location }, 5),
        topAisles = top(located.groupBy { t("Aisle ") + it.location.substringBefore("-") }, 3),
    )
}

// ================================================================ CSV (opens in Excel / Google Sheets)

private fun csvField(s: String): String =
    if (s.any { it == ';' || it == '"' || it == '\n' || it == '\r' }) "\"" + s.replace("\"", "\"\"") + "\"" else s

private fun csv(rows: List<List<String>>): String =
    "﻿" + rows.joinToString("\r\n") { r -> r.joinToString(";") { csvField(it) } } + "\r\n"

private fun minutes(ms: Long) = String.format(Locale.getDefault(), "%.1f", ms / 60000.0)

fun waitsCsv(report: Report): String = csv(
    listOf(listOf(t("Date"), t("Start"), t("End"), t("Location"), t("Wait (min)"), t("Wait"), t("Comment"))) +
        report.logs.map { e ->
            listOf(
                fmt("dd.MM.yyyy", e.startedAt),
                formatTime(e.startedAt),
                e.stoppedAt?.let { formatTime(it) } ?: "",
                e.location,
                minutes(e.durationMs),
                formatDuration(e.durationMs),
                e.note,
            )
        },
)

fun daysCsv(report: Report): String = csv(
    listOf(
        listOf(
            t("Date"), t("Shift start"), t("Shift end"), t("Working time"),
            t("Case time"), t("Case items"), t("Case %"), t("Unit time"), t("Unit items"), t("Unit %"), t("Odd job time"),
            t("Norm %"), t("Norm excl. PR waits %"), t("Empty locations"), t("Time lost (min)"),
        ),
    ) + report.days.map { d ->
        listOf(
            dayLabel(d.key),
            d.stats?.shiftStart?.let { formatClock(it) } ?: "",
            if (d.inProgress) "running" else d.stats?.shiftEnd?.let { formatClock(it) } ?: "",
            formatHm(d.workMin),
            d.eval?.let { formatHm(Math.round(it.caseWorkMin).toInt()) } ?: "",
            (d.stats?.items ?: 0).toString(),
            d.eval?.casePct?.let { String.format(Locale.getDefault(), "%.1f", it) } ?: "",
            d.eval?.let { formatHm(Math.round(it.unitWorkMin).toInt()) } ?: "",
            (d.stats?.unitItems ?: 0).toString(),
            d.eval?.unitPct?.let { String.format(Locale.getDefault(), "%.1f", it) } ?: "",
            d.eval?.let { formatHm(Math.round(it.oddWorkMin).toInt()) } ?: "",
            d.pct?.let { String.format(Locale.getDefault(), "%.1f", it) } ?: "",
            d.adjustedPct?.let { String.format(Locale.getDefault(), "%.1f", it) } ?: "",
            d.logs.size.toString(),
            minutes(d.lostMs),
        )
    },
)

// ================================================================ Page layout (drawn onto a PDF on the phone)

/** Minimal drawing surface, so the same layout can be drawn to a PDF (phone) or to images (preview tests). */
interface ReportCanvas {
    val width: Float
    val height: Float
    fun newPage()
    fun text(x: Float, y: Float, s: String, size: Float, bold: Boolean = false, color: Int = INK, right: Boolean = false)
    fun textWidth(s: String, size: Float, bold: Boolean = false): Float
    fun rect(x: Float, y: Float, w: Float, h: Float, color: Int)
    fun line(x1: Float, y1: Float, x2: Float, y2: Float, color: Int = RULE, width: Float = 0.6f)

    companion object {
        const val INK = 0xFF111111.toInt()
        const val MUTED = 0xFF5F6368.toInt()
        const val RULE = 0xFFCCCCCC.toInt()
        const val BAND = 0xFF141414.toInt()
        const val YELLOW = 0xFFFFC400.toInt()
        const val WHITE = 0xFFFFFFFF.toInt()
        const val ZEBRA = 0xFFF4F5F7.toInt()
        const val GREEN = 0xFF2E7D32.toInt()
        const val ORANGE = 0xFFE8641E.toInt()
        const val RED = 0xFFD84315.toInt()
        const val BLUE = 0xFF1E4FA3.toInt()
    }
}

private fun ratingInk(p: Double?): Int = when {
    p == null -> ReportCanvas.MUTED
    p >= 90.0 -> ReportCanvas.GREEN
    p >= 75.0 -> ReportCanvas.ORANGE
    else -> ReportCanvas.RED
}

private fun pctText(p: Double?) = p?.let { formatPct(it) } ?: "—"

/** Draws the whole report, adding pages as needed. */
fun drawReport(r: Report, c: ReportCanvas) {
    val m = 36f
    val bottom = c.height - 40f
    var page = 1
    var y: Float

    fun footer() {
        c.line(m, c.height - 30f, c.width - m, c.height - 30f)
        c.text(m, c.height - 18f, t("Empty Log · {0} · {1} · {2}", r.range.title, r.range.subtitle, SIGNATURE), 7.5f, color = ReportCanvas.MUTED)
        c.text(c.width - m, c.height - 18f, t("Page {0}", page), 7.5f, color = ReportCanvas.MUTED, right = true)
    }

    fun nextPage(): Float {
        footer()
        c.newPage()
        page++
        return m
    }

    // ---- header band
    c.rect(0f, 0f, c.width, 86f, ReportCanvas.BAND)
    for (i in 0 until 40) { // hazard stripe
        val x = i * 16f
        c.rect(x, 86f, 8f, 5f, ReportCanvas.YELLOW)
    }
    c.text(m, 36f, t("EMPTY LOCATION REPORT"), 20f, bold = true, color = ReportCanvas.YELLOW)
    c.text(m, 58f, "${r.range.title} · ${r.range.subtitle}", 11f, color = ReportCanvas.WHITE)
    c.text(m, 75f, "Generated ${fmt("dd.MM.yyyy HH:mm", r.generatedAt)}", 8f, color = 0xFFBBBBBB.toInt())
    c.text(c.width - m, 75f, SIGNATURE, 9f, bold = true, color = ReportCanvas.YELLOW, right = true)
    y = 112f

    // ---- summary
    fun section(title: String) {
        if (y + 40f > bottom) y = nextPage()
        c.text(m, y, title.uppercase(), 10f, bold = true, color = ReportCanvas.BLUE)
        c.line(m, y + 4f, c.width - m, y + 4f, ReportCanvas.BLUE, 1f)
        y += 18f
    }

    section(t("Summary"))
    val col2 = m + (c.width - 2 * m) / 2f
    val summaryLeft = listOf(
        t("Norm rating") to pctText(r.pct),
        t("Rating excl. PR waits") to pctText(r.adjustedPct),
        t("Days with items") to r.daysWithItems.toString(),
        t("Case items · rating") to (r.items.toString() + (r.casePct?.let { " · " + formatPct(it) } ?: "")),
        t("Unit items · rating") to (r.unitItems.toString() + (r.unitPct?.let { " · " + formatPct(it) } ?: "")),
        t("Working time") to formatHm(r.workMin),
    )
    val summaryRight = listOf(
        t("Empty locations") to r.logs.size.toString(),
        t("Time lost waiting for PR") to formatDuration(r.lostMs),
        t("≈ items lost at norm pace") to Math.round(r.lostItems).toString(),
        t("Average wait") to (r.avgWaitMs?.let { formatDuration(it) } ?: "—"),
        t("Longest wait") to (r.longest?.let { formatDuration(it.durationMs) + " · " + it.location.ifBlank { "?" } } ?: "—"),
        t("Case / unit / odd job") to "${formatHm(r.caseMin)} / ${formatHm(r.unitMin)} / ${formatHm(r.oddMin)}",
    )
    for (i in summaryLeft.indices) {
        val (l1, v1) = summaryLeft[i]
        val (l2, v2) = summaryRight[i]
        val color1 = if (i == 0) ratingInk(r.pct) else if (i == 1) ratingInk(r.adjustedPct) else ReportCanvas.INK
        c.text(m, y, l1, 9f, color = ReportCanvas.MUTED)
        c.text(col2 - 16f, y, v1, 10f, bold = true, color = color1, right = true)
        c.text(col2 + 8f, y, l2, 9f, color = ReportCanvas.MUTED)
        c.text(c.width - m, y, v2, 10f, bold = true, right = true)
        y += 16f
    }
    c.text(
        m, y + 2f,
        t("Norm: case {0}/h, unit {1}/h, odd job no norm (not in the rating). \"Excl. PR waits\" takes the logged waiting time out of the working time.", formatOne(r.norm.perHour), formatOne(r.norm.unitPerHour)),
        7.5f, color = ReportCanvas.MUTED,
    )
    y += 22f
    r.days.firstOrNull { it.inProgress }?.let { d ->
        c.text(m, y - 8f, t("{0}: shift still running, not counted in the ratings yet.", dayLabel(d.key)), 7.5f, color = ReportCanvas.ORANGE)
        y += 8f
    }

    // ---- generic table
    data class Col(val title: String, val x: Float, val w: Float, val right: Boolean = false)

    fun table(cols: List<Col>, rows: List<List<Pair<String, Int>>>, rowH: Float = 15f, wrapLast: Boolean = false) {
        fun header() {
            c.rect(m, y - 10f, c.width - 2 * m, 15f, ReportCanvas.BAND)
            cols.forEach { col ->
                c.text(if (col.right) col.x + col.w else col.x, y, col.title, 7.5f, bold = true, color = ReportCanvas.YELLOW, right = col.right)
            }
            y += 15f
        }
        header()
        rows.forEachIndexed { idx, row ->
            // wrap the last column (comments) into several lines if needed
            val last = cols.last()
            val lines = if (wrapLast) wrap(row.last().first, last.w, 8f, c) else listOf(row.last().first)
            val h = rowH + (lines.size - 1) * 10f
            if (y + h > bottom) {
                y = nextPage()
                header()
            }
            if (idx % 2 == 1) c.rect(m, y - 10.5f, c.width - 2 * m, h, ReportCanvas.ZEBRA)
            cols.forEachIndexed { i, col ->
                val (txt, color) = row[i]
                if (i == cols.lastIndex && wrapLast) {
                    lines.forEachIndexed { li, l -> c.text(col.x, y + li * 10f, l, 8f, color = color) }
                } else {
                    c.text(if (col.right) col.x + col.w else col.x, y, txt, 8.5f, color = color, right = col.right, bold = i == 0)
                }
            }
            y += h
        }
        y += 10f
    }

    // ---- per day
    if (r.days.isNotEmpty()) {
        section(t("Per day"))
        val w = c.width - 2 * m
        val cols = listOf(
            Col(t("Date"), m + 4f, 0.15f * w),
            Col(t("Shift"), m + 0.15f * w, 0.14f * w),
            Col(t("Case"), m + 0.29f * w, 0.12f * w, true),
            Col(t("Unit"), m + 0.41f * w, 0.11f * w, true),
            Col(t("Odd"), m + 0.52f * w, 0.07f * w, true),
            Col(t("Norm"), m + 0.59f * w, 0.09f * w, true),
            Col(t("Excl. waits"), m + 0.68f * w, 0.11f * w, true),
            Col(t("Empty"), m + 0.79f * w, 0.07f * w, true),
            Col(t("Lost"), m + 0.86f * w, 0.13f * w, true),
        )
        fun posCell(items: Int, min: Double?): String =
            if (min == null || (items == 0 && min < 0.5)) "—" else "$items · ${formatHm(Math.round(min).toInt())}"
        table(cols, r.days.map { d ->
            listOf(
                dayLabel(d.key).substringAfter(" ").let { if (it.length > 5) it.substring(0, 5) else it }.let { "${dayLabel(d.key).take(3)} $it" } to ReportCanvas.INK,
                (if (d.inProgress) "running" else shiftText(d.stats) ?: "—") to ReportCanvas.MUTED,
                posCell(d.stats?.items ?: 0, d.eval?.caseWorkMin) to ReportCanvas.INK,
                posCell(d.stats?.unitItems ?: 0, d.eval?.unitWorkMin) to ReportCanvas.INK,
                (d.eval?.oddWorkMin?.takeIf { it >= 0.5 }?.let { formatHm(Math.round(it).toInt()) } ?: "—") to ReportCanvas.MUTED,
                pctText(d.pct) to ratingInk(d.pct),
                pctText(d.adjustedPct) to ratingInk(d.adjustedPct),
                d.logs.size.toString() to ReportCanvas.INK,
                formatDuration(d.lostMs) to (if (d.lostMs > 0) ReportCanvas.ORANGE else ReportCanvas.MUTED),
            )
        })
    }

    // ---- every wait
    section(t("Empty locations (PR waits)"))
    if (r.logs.isEmpty()) {
        c.text(m, y, t("No empty locations logged in this period."), 9f, color = ReportCanvas.MUTED)
        y += 20f
    } else {
        val w = c.width - 2 * m
        val cols = listOf(
            Col(t("Date"), m + 4f, 0.13f * w),
            Col(t("Start"), m + 0.13f * w, 0.1f * w),
            Col(t("End"), m + 0.23f * w, 0.1f * w),
            Col(t("Location"), m + 0.33f * w, 0.15f * w),
            Col(t("Wait"), m + 0.48f * w, 0.1f * w, true),
            Col(t("Comment"), m + 0.61f * w, 0.39f * w - 4f),
        )
        table(cols, r.logs.map { e ->
            listOf(
                fmt("dd.MM.yy", e.startedAt) to ReportCanvas.INK,
                formatTime(e.startedAt) to ReportCanvas.MUTED,
                (e.stoppedAt?.let { formatTime(it) } ?: "") to ReportCanvas.MUTED,
                e.location.ifBlank { "—" } to (if (isValidLocation(e.location)) ReportCanvas.BLUE else ReportCanvas.RED),
                formatDuration(e.durationMs) to ReportCanvas.INK,
                e.note to ReportCanvas.INK,
            )
        }, wrapLast = true)
    }

    // ---- hotspots
    if (r.topLocations.isNotEmpty()) {
        section(t("Most often empty"))
        val w = c.width - 2 * m
        val maxCount = (r.topLocations + r.topAisles).maxOf { it.count }.coerceAtLeast(1)
        val aisleNames = r.topAisles.map { it.location }.toSet()
        (r.topLocations + r.topAisles).forEach { ls ->
            if (y + 16f > bottom) y = nextPage()
            c.text(m + 4f, y, ls.location, 9f, bold = true)
            val barX = m + 0.22f * w
            val barW = 0.5f * w * ls.count / maxCount
            c.rect(barX, y - 8f, barW.coerceAtLeast(2f), 9f, if (ls.location in aisleNames) ReportCanvas.ORANGE else ReportCanvas.BLUE)
            c.text(c.width - m, y, "${ls.count}× · ${formatDuration(ls.totalMs)}", 9f, right = true)
            y += 15f
        }
    }
    footer()
}

/** Splits [s] into lines that fit [maxW]. */
private fun wrap(s: String, maxW: Float, size: Float, c: ReportCanvas): List<String> {
    if (s.isBlank()) return listOf("")
    val out = ArrayList<String>()
    s.split("\n").forEach { para ->
        var line = ""
        para.split(" ").forEach { word ->
            val t = if (line.isEmpty()) word else "$line $word"
            if (c.textWidth(t, size) <= maxW) line = t
            else {
                if (line.isNotEmpty()) out.add(line)
                line = word
                while (c.textWidth(line, size) > maxW && line.length > 1) { // very long word
                    var cut = line.length - 1
                    while (cut > 1 && c.textWidth(line.substring(0, cut), size) > maxW) cut--
                    out.add(line.substring(0, cut))
                    line = line.substring(cut)
                }
            }
        }
        out.add(line)
    }
    return out
}
