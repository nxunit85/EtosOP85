package com.worktools.emptylog

import kotlin.math.ceil

/**
 * The three jobs you swap between during a shift.
 * Case and unit picking have a norm (items per working hour); odd jobs have none.
 */
enum class Position(val code: String, private val labelEn: String, private val shortEn: String) {
    CASE("CASE", "Case picking", "Case"),
    UNIT("UNIT", "Unit picking", "Unit"),
    ODD("ODD", "Odd job", "Odd job");

    val label: String get() = t(labelEn)
    val short: String get() = t(shortEn)
    val hasNorm: Boolean get() = this != ODD

    companion object {
        fun fromCode(code: String?): Position = values().firstOrNull { it.code == code } ?: CASE
    }
}

/** "From [at] on I was doing [position]." The first swap of a day is made when the shift starts. */
data class Swap(val id: Long, val day: String, val position: Position, val at: Long)

fun Norm.rate(p: Position): Double = when (p) {
    Position.CASE -> perHour
    Position.UNIT -> unitPerHour
    Position.ODD -> 0.0
}

/** Which position you were on at time [t] (before the first swap: the first swap's position). */
fun positionAt(swaps: List<Swap>, t: Long): Position {
    val sorted = swaps.sortedBy { it.at }
    return sorted.lastOrNull { it.at <= t }?.position ?: sorted.firstOrNull()?.position ?: Position.CASE
}

/** One stretch of time on one position, for the timeline. */
data class Segment(val position: Position, val start: Long, val end: Long, val swapId: Long?)

/** Splits [start]..[end] into position segments. No swaps = all case picking (old days). */
fun segments(swaps: List<Swap>, start: Long, end: Long): List<Segment> {
    if (end <= start) return emptyList()
    val sorted = swaps.sortedBy { it.at }
    if (sorted.isEmpty()) return listOf(Segment(Position.CASE, start, end, null))
    val out = ArrayList<Segment>()
    var cur = sorted.first()
    var t = start
    for (s in sorted.drop(1)) {
        val at = s.at.coerceIn(start, end)
        if (at > t) {
            out.add(Segment(cur.position, t, at, cur.id))
            t = at
        }
        cur = s
    }
    if (end > t) out.add(Segment(cur.position, t, end, cur.id))
    // merge neighbours on the same position
    val merged = ArrayList<Segment>()
    for (sg in out) {
        val last = merged.lastOrNull()
        if (last != null && last.position == sg.position && last.end == sg.start) {
            merged[merged.lastIndex] = last.copy(end = sg.end)
        } else merged.add(sg)
    }
    return merged
}

/**
 * A day's result over all positions.
 * Rating = norm time earned ÷ time spent on norm work (case + unit). Odd job time doesn't count.
 * Breaks are spread evenly over the shift, so each position carries its share.
 */
data class DayEval(
    val caseWorkMin: Double,
    val unitWorkMin: Double,
    val oddWorkMin: Double,
    val caseItems: Int,
    val unitItems: Int,
    val earnedMin: Double,     // norm minutes your items are worth
    val normWorkMin: Double,   // working minutes on case + unit
    val lostMin: Double,       // PR waits during case/unit work
    val pct: Double?,
    val adjustedPct: Double?,  // with PR waiting time taken out of the norm work time
    val casePct: Double?,
    val unitPct: Double?,
) {
    val totalWorkMin: Double get() = caseWorkMin + unitWorkMin + oddWorkMin
    val hasItems: Boolean get() = caseItems + unitItems > 0
    /** Positive = ahead of 100% by that many norm minutes, negative = behind. */
    val aheadMin: Double get() = earnedMin - normWorkMin
}

/** Working minutes from the shift start up to [at], for a shift that's still running (breaks spread evenly). */
fun liveWorkedMin(norm: Norm, shiftStart: Long, at: Long): Double {
    val elapsed = (at - shiftStart) / 60000.0
    if (elapsed <= 0 || norm.shiftMin <= 0) return 0.0
    val ratio = norm.netMin.toDouble() / norm.shiftMin
    return if (elapsed <= norm.shiftMin) elapsed * ratio else norm.netMin + (elapsed - norm.shiftMin)
}

/**
 * Evaluates a day. [upTo] evaluates a running shift up to that moment (live pace).
 * Without an [upTo], a running shift is evaluated up to [now]; a shift whose end was never
 * recorded (older than 20 h) counts as the planned shift length.
 */
fun evalDay(
    norm: Norm,
    stats: DayStats?,
    swaps: List<Swap>,
    waits: List<LogEntry>,
    now: Long = System.currentTimeMillis(),
    upTo: Long? = null,
): DayEval {
    val caseItems = stats?.items ?: 0
    val unitItems = stats?.unitItems ?: 0
    var caseW: Double
    var unitW = 0.0
    var oddW = 0.0
    var lost: Double
    val start = stats?.shiftStart

    if (start == null) {
        // Old style day without shift times: all case picking, standard working time (+ old overtime).
        caseW = (norm.netMin + (stats?.legacyOvertimeMin ?: 0)).toDouble()
        lost = waits.sumOf { it.durationMs } / 60000.0
    } else {
        val st = stats!!
        val live = upTo != null || st.inProgress(now)
        val end = when {
            upTo != null -> upTo
            st.shiftEnd != null -> st.shiftEnd
            live -> now
            else -> start + norm.shiftMin * 60_000L
        }
        val clockMin = ((end - start) / 60000.0).coerceAtLeast(0.0)
        val worked = if (live && st.shiftEnd == null) liveWorkedMin(norm, start, end)
        else (clockMin - norm.breakMin).coerceAtLeast(0.0)
        val factor = if (clockMin > 0) worked / clockMin else 0.0
        caseW = 0.0
        for (sg in segments(swaps, start, end)) {
            val w = (sg.end - sg.start) / 60000.0 * factor
            when (sg.position) {
                Position.CASE -> caseW += w
                Position.UNIT -> unitW += w
                Position.ODD -> oddW += w
            }
        }
        lost = waits
            .filter { it.startedAt in start..end && positionAt(swaps, it.startedAt).hasNorm }
            .sumOf { (minOf(it.stoppedAt ?: end, end) - it.startedAt).coerceAtLeast(0) } / 60000.0
    }

    val earned = (if (norm.perHour > 0) caseItems * 60.0 / norm.perHour else 0.0) +
        (if (norm.unitPerHour > 0) unitItems * 60.0 / norm.unitPerHour else 0.0)
    val normWork = caseW + unitW
    lost = lost.coerceAtMost(normWork)
    val hasItems = caseItems + unitItems > 0
    return DayEval(
        caseWorkMin = caseW,
        unitWorkMin = unitW,
        oddWorkMin = oddW,
        caseItems = caseItems,
        unitItems = unitItems,
        earnedMin = earned,
        normWorkMin = normWork,
        lostMin = lost,
        pct = if (hasItems && normWork >= 1.0) earned / normWork * 100.0 else null,
        adjustedPct = if (hasItems && normWork - lost >= 1.0) earned / (normWork - lost) * 100.0 else null,
        casePct = if (caseItems > 0 && caseW >= 1.0) caseItems * 60.0 / norm.perHour / caseW * 100.0 else null,
        unitPct = if (unitItems > 0 && unitW >= 1.0) unitItems * 60.0 / norm.unitPerHour / unitW * 100.0 else null,
    )
}

/**
 * Live pace while the shift runs, from the item counts you last saved.
 * "Needed" assumes you stay on your current position until the planned shift end.
 */
data class LivePace(
    val pctSoFar: Double,
    val aheadMin: Double,          // norm minutes ahead (+) or behind (-) at the time items were saved
    val current: Position,
    val remainingWorkMin: Double,  // working minutes left until the planned end
    val neededPerHour: Double?,    // in the current position's items, null on odd job or after the planned end
    val itemsLeft: Int,            // in the current position's items, for 100% at the planned end
    val projectedPct: Double?,
    val plannedEnd: Long,
)

fun livePace(norm: Norm, stats: DayStats, swaps: List<Swap>, now: Long): LivePace? {
    val start = stats.shiftStart ?: return null
    if (stats.items + stats.unitItems <= 0) return null
    val at = (stats.itemsAt ?: now).coerceIn(start, now)
    val then = evalDay(norm, stats, swaps, emptyList(), now, upTo = at)
    val pct = then.pct ?: return null
    val nowEval = evalDay(norm, stats, swaps, emptyList(), now, upTo = now)
    val plannedEnd = start + norm.shiftMin * 60_000L
    val remaining = (liveWorkedMin(norm, start, plannedEnd) - liveWorkedMin(norm, start, now)).coerceAtLeast(0.0)
    val current = positionAt(swaps, now)
    val futureNormWork = if (current.hasNorm) remaining else 0.0
    val totalNormWork = nowEval.normWorkMin + futureNormWork
    val earnedNeeded = (totalNormWork - then.earnedMin).coerceAtLeast(0.0)
    val rate = norm.rate(current)
    val paceFactor = if (then.normWorkMin > 0) then.earnedMin / then.normWorkMin else 0.0
    val projectedEarned = then.earnedMin + paceFactor * (totalNormWork - then.normWorkMin).coerceAtLeast(0.0)
    return LivePace(
        pctSoFar = pct,
        aheadMin = then.aheadMin,
        current = current,
        remainingWorkMin = remaining,
        neededPerHour = if (current.hasNorm && remaining >= 1.0) earnedNeeded / remaining * rate else null,
        itemsLeft = if (current.hasNorm) ceil(earnedNeeded / 60.0 * rate).toInt() else 0,
        projectedPct = if (totalNormWork >= 1.0) projectedEarned / totalNormWork * 100.0 else null,
        plannedEnd = plannedEnd,
    )
}

/** "+12 min" / "−25 min" */
fun formatAhead(min: Double): String {
    val m = Math.round(min).toInt()
    val abs = kotlin.math.abs(m)
    val txt = if (abs >= 60) formatHm(abs) else "$abs min"
    return (if (m >= 0) "+" else "−") + txt
}
