package com.worktools.emptylog

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Calendar
import kotlin.math.roundToInt

// ---------------------------------------------------------------- Calculations

/**
 * Rating over a period, weighted by working time: all norm time earned ÷ all time spent on norm work
 * (case + unit; odd jobs don't count).
 */
data class PeriodStats(
    val label: String,
    val days: Int,
    val items: Int,             // case items
    val unitItems: Int,
    val rawPct: Double?,        // as the system counts it
    val adjustedPct: Double?,   // with PR waiting time taken out of the working time
    val avgItemsPerDay: Double?,
)

data class DayRating(val day: String, val pct: Double, val adjustedPct: Double?)

data class LocationStat(val location: String, val count: Int, val totalMs: Long)

data class AllStats(
    val running: DayStats?,          // today's shift if still running (not counted yet)
    val runningPace: LivePace?,
    val periods: List<PeriodStats>,
    val totalItems: Int,             // case
    val totalUnitItems: Int,
    val daysWithItems: Int,
    val totalWorkMin: Int,
    val caseWorkMin: Int,
    val unitWorkMin: Int,
    val oddWorkMin: Int,
    val casePct: Double?,
    val unitPct: Double?,
    val totalOvertimeMin: Int,
    val overtimeDays: Int,
    val emptyCount: Int,
    val lostMs: Long,
    val avgWaitMs: Long?,
    val longest: LogEntry?,
    val daysWithWaits: Int,
    val lostItems: Double,
    val best: DayRating?,
    val worst: DayRating?,
    val bestAdjusted: DayRating?,
    val topLocations: List<LocationStat>,
    val topAisles: List<LocationStat>,
)

private fun dayKeyDaysAgo(now: Long, daysAgo: Int): String {
    val c = Calendar.getInstance()
    c.timeInMillis = now
    c.add(Calendar.DAY_OF_YEAR, -daysAgo)
    return dayKey(c.timeInMillis)
}

fun computeStats(
    norm: Norm,
    logs: List<LogEntry>,
    stats: Map<String, DayStats>,
    now: Long,
    swaps: Map<String, List<Swap>> = emptyMap(),
): AllStats {
    val logsByDay = logs.groupBy { dayKey(it.startedAt) }
    val lostByDay = logsByDay.mapValues { e -> e.value.sumOf { it.durationMs } }
    // A day only counts once its shift has ended, so mid-shift numbers don't drag the averages down.
    val running = stats.values.filter { it.inProgress(now) }.maxByOrNull { it.shiftStart!! }
    val workedDays = stats.values
        .filter { it.items + it.unitItems > 0 && !it.inProgress(now) }
        .sortedBy { it.day }
    val evals = workedDays.associate { d ->
        d.day to evalDay(norm, d, swaps[d.day].orEmpty(), logsByDay[d.day].orEmpty(), now)
    }

    fun period(label: String, fromKey: String?): PeriodStats {
        val days = workedDays.filter { fromKey == null || it.day >= fromKey }
        var earned = 0.0
        var normWork = 0.0
        var lost = 0.0
        for (d in days) {
            val e = evals.getValue(d.day)
            if (e.pct == null) continue
            earned += e.earnedMin
            normWork += e.normWorkMin
            lost += e.lostMin
        }
        val items = days.sumOf { it.items }
        val unit = days.sumOf { it.unitItems }
        return PeriodStats(
            label = label,
            days = days.size,
            items = items,
            unitItems = unit,
            rawPct = if (normWork >= 1.0) earned / normWork * 100.0 else null,
            adjustedPct = if (normWork - lost >= 1.0) earned / (normWork - lost) * 100.0 else null,
            avgItemsPerDay = if (days.isNotEmpty()) (items + unit).toDouble() / days.size else null,
        )
    }

    val ratings = workedDays.mapNotNull { d ->
        val e = evals.getValue(d.day)
        e.pct?.let { DayRating(d.day, it, if (e.lostMin > 0) e.adjustedPct else it) }
    }

    val lostMs = logs.sumOf { it.durationMs }
    val located = logs.filter { isValidLocation(it.location) }
    val topLocations = located.groupBy { it.location }
        .map { (loc, list) -> LocationStat(loc, list.size, list.sumOf { it.durationMs }) }
        .sortedWith(compareByDescending<LocationStat> { it.count }.thenByDescending { it.totalMs })
        .take(5)
    val topAisles = located.groupBy { it.location.substringBefore("-") }
        .map { (aisle, list) -> LocationStat(t("Aisle {0}", aisle), list.size, list.sumOf { it.durationMs }) }
        .sortedWith(compareByDescending<LocationStat> { it.count }.thenByDescending { it.totalMs })
        .take(3)

    val caseW = evals.values.sumOf { it.caseWorkMin }
    val unitW = evals.values.sumOf { it.unitWorkMin }
    val oddW = evals.values.sumOf { it.oddWorkMin }
    val caseItems = workedDays.sumOf { it.items }
    val unitItems = workedDays.sumOf { it.unitItems }

    return AllStats(
        running = running,
        runningPace = running?.let { livePace(norm, it, swaps[it.day].orEmpty(), now) },
        periods = listOf(
            period(t("Today"), dayKeyDaysAgo(now, 0)),
            period(t("Last 7 days"), dayKeyDaysAgo(now, 6)),
            period(t("Last 30 days"), dayKeyDaysAgo(now, 29)),
            period(t("All time"), null),
        ),
        totalItems = caseItems,
        totalUnitItems = unitItems,
        daysWithItems = workedDays.size,
        totalWorkMin = evals.values.sumOf { it.totalWorkMin }.roundToInt(),
        caseWorkMin = caseW.roundToInt(),
        unitWorkMin = unitW.roundToInt(),
        oddWorkMin = oddW.roundToInt(),
        casePct = if (caseW >= 1.0 && caseItems > 0) caseItems * 60.0 / norm.perHour / caseW * 100.0 else null,
        unitPct = if (unitW >= 1.0 && unitItems > 0) unitItems * 60.0 / norm.unitPerHour / unitW * 100.0 else null,
        // Overtime = working time beyond the standard 7:30.
        totalOvertimeMin = evals.values.sumOf { (it.totalWorkMin - norm.netMin).coerceAtLeast(0.0) }.roundToInt(),
        overtimeDays = evals.values.count { it.totalWorkMin > norm.netMin + 0.5 },
        emptyCount = logs.size,
        lostMs = lostMs,
        avgWaitMs = if (logs.isNotEmpty()) lostMs / logs.size else null,
        longest = logs.maxByOrNull { it.durationMs },
        daysWithWaits = lostByDay.size,
        lostItems = norm.perHour * (lostMs / 60000.0) / 60.0,
        best = ratings.maxByOrNull { it.pct },
        worst = ratings.minByOrNull { it.pct },
        bestAdjusted = ratings.maxByOrNull { it.adjustedPct ?: it.pct },
        topLocations = topLocations,
        topAisles = topAisles,
    )
}

// ---------------------------------------------------------------- Screen

@Composable
private fun SectionTitle(text: String) {
    Text(
        text.uppercase(),
        fontFamily = Stencil,
        fontSize = 15.sp,
        letterSpacing = 1.sp,
        color = RackOrange,
    )
    Spacer(Modifier.height(6.dp))
}

@Composable
private fun StatRow(label: String, value: String, valueColor: Color = Ink) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), color = Muted, fontSize = 14.sp)
        Text(value, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace, fontSize = 15.sp, color = valueColor)
    }
}

@Composable
private fun PctCell(pct: Double?, modifier: Modifier) {
    Row(modifier, horizontalArrangement = androidx.compose.foundation.layout.Arrangement.End) {
        if (pct == null) Text("—", color = Muted, fontSize = 15.sp)
        else RatingText(formatPct(pct), pct, fontSize = 15.sp, fontFamily = FontFamily.Monospace)
    }
}

@Composable
internal fun StatsScreen(logoSpace: Float, data: AllStats, onBack: () -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
    ) {
        Spacer(Modifier.height(logoSpace.dp))
        ScreenHeader(t("Stats"), onBack)
        Spacer(Modifier.height(8.dp))

        // Running shift: explain why today isn't in the numbers yet, and show the live pace instead.
        data.running?.let { r ->
            PanelCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Text(t("Shift running since {0}", formatClock(r.shiftStart!!)), fontWeight = FontWeight.Bold)
                    Text(
                        t("{0} isn't counted in the ratings and averages below until you press END SHIFT.", dayLabel(r.day)),
                        style = MaterialTheme.typography.bodySmall,
                        color = Muted,
                    )
                    data.runningPace?.let { p ->
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
                            Text(t("Pace so far "), color = Muted, fontSize = 14.sp)
                            RatingText(formatPct(p.pctSoFar), p.pctSoFar, fontSize = 16.sp)
                            p.neededPerHour?.let { Text(t(" · need {0}/h", it.roundToInt()), color = Muted, fontSize = 14.sp) }
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }

        // Ratings per period
        PanelCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                SectionTitle(t("Norm rating"))
                Row(Modifier.fillMaxWidth()) {
                    Text(t("Period"), Modifier.weight(1.3f), fontSize = 12.sp, color = Muted)
                    Text(t("Days"), Modifier.weight(0.5f), fontSize = 12.sp, color = Muted, textAlign = TextAlign.End)
                    Text(t("Norm"), Modifier.weight(1f), fontSize = 12.sp, color = Muted, textAlign = TextAlign.End)
                    Text(t("Excl. waits"), Modifier.weight(1.1f), fontSize = 12.sp, color = Muted, textAlign = TextAlign.End)
                }
                HorizontalDivider(Modifier.padding(vertical = 4.dp), color = Color(0x22000000))
                data.periods.forEach { p ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(p.label, Modifier.weight(1.3f), fontWeight = FontWeight.Medium, fontSize = 14.sp)
                        Text(
                            p.days.toString(),
                            Modifier.weight(0.5f),
                            fontFamily = FontFamily.Monospace,
                            textAlign = TextAlign.End,
                            fontSize = 14.sp,
                        )
                        PctCell(p.rawPct, Modifier.weight(1f))
                        PctCell(p.adjustedPct, Modifier.weight(1.1f))
                    }
                }
                Text(
                    t("Averages are weighted by working time: total items ÷ total norm items. \"Excl. waits\" takes the logged PR waiting time out of your working time."),
                    style = MaterialTheme.typography.bodySmall,
                    color = Muted,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
        Spacer(Modifier.height(8.dp))

        // Production
        PanelCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                SectionTitle(t("Production"))
                StatRow(t("Days with items entered"), data.daysWithItems.toString())
                StatRow(t("Case items"), data.totalItems.toString())
                StatRow(t("Unit items"), data.totalUnitItems.toString())
                data.periods.drop(1).forEach { p ->   // all periods except today
                    if (p.avgItemsPerDay != null) {
                        StatRow(t("Avg items/day (case+unit) · {0}", p.label.lowercase()), p.avgItemsPerDay.roundToInt().toString())
                    }
                }
                StatRow(t("Total working time"), formatHm(data.totalWorkMin))
                StatRow(t("  Case picking"), formatHm(data.caseWorkMin) + (data.casePct?.let { " · " + formatPct(it) } ?: ""))
                StatRow(t("  Unit picking"), formatHm(data.unitWorkMin) + (data.unitPct?.let { " · " + formatPct(it) } ?: ""))
                StatRow(t("  Odd job (no norm)"), formatHm(data.oddWorkMin))
                StatRow(
                    t("Overtime"),
                    if (data.totalOvertimeMin > 0) t("{0} on {1} day(s)", formatHm(data.totalOvertimeMin), data.overtimeDays) else t("none"),
                )
            }
        }
        Spacer(Modifier.height(8.dp))

        // Records
        PanelCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                SectionTitle(t("Records"))
                if (data.best == null) {
                    Text(t("Enter your items in Norm to see records."), color = Muted, fontSize = 14.sp)
                } else {
                    RecordRow(t("Best day"), data.best.day, data.best.pct)
                    data.worst?.let { RecordRow(t("Lowest day"), it.day, it.pct) }
                    data.bestAdjusted?.let { b ->
                        b.adjustedPct?.let { RecordRow(t("Best excl. waits"), b.day, it) }
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))

        // Empty locations
        PanelCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                SectionTitle(t("Empty locations"))
                StatRow(t("Empty locations logged"), data.emptyCount.toString())
                StatRow(t("Total time lost"), formatDuration(data.lostMs), if (data.lostMs > 0) RackOrange else Ink)
                StatRow(t("≈ Items lost at norm pace"), data.lostItems.roundToInt().toString())
                data.avgWaitMs?.let { StatRow(t("Average wait per PR"), formatDuration(it)) }
                if (data.daysWithWaits > 0) {
                    StatRow(t("Average lost per day"), formatDuration(data.lostMs / data.daysWithWaits))
                }
                data.longest?.let {
                    val where = if (isValidLocation(it.location)) it.location else t("no location")
                    StatRow(t("Longest wait"), "${formatDuration(it.durationMs)} · $where")
                }
            }
        }
        Spacer(Modifier.height(8.dp))

        // Hot spots
        if (data.topLocations.isNotEmpty()) {
            PanelCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    SectionTitle(t("Most often empty"))
                    data.topLocations.forEach {
                        StatRow(it.location, "${it.count}× · ${formatDuration(it.totalMs)}", EtosBlue)
                    }
                    if (data.topAisles.isNotEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        data.topAisles.forEach {
                            StatRow(it.location, "${it.count}× · ${formatDuration(it.totalMs)}")
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun RecordRow(label: String, day: String, pct: Double) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, color = Muted, fontSize = 14.sp)
            Text(dayLabel(day), fontSize = 12.sp, color = Muted)
        }
        RatingText(formatPct(pct), pct, fontSize = 18.sp, fontFamily = FontFamily.Monospace)
    }
}
