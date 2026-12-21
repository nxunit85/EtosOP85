package com.worktools.emptylog

import android.content.Context
import java.util.Locale

/**
 * The 100% norm: [items] picked in a shift of [shiftMin] minutes that includes [breakMin] minutes of breaks.
 * Case picker: 175 items per working hour; 8:30 shift with 1:00 breaks = 7:30 working time (1312.5 items).
 */
data class Norm(val perHour: Double = 175.0, val shiftMin: Int = 510, val breakMin: Int = 60) {
    val netMin: Int get() = shiftMin - breakMin
    /** Items for 100% over a full standard shift (175/h × 7:30 = 1312.5). */
    val shiftItems: Double get() = perHour * netMin / 60.0
}

/**
 * What you entered for one day. [shiftStart]/[shiftEnd] are the recorded shift times (epoch ms).
 * [legacyOvertimeMin] is overtime saved with the old overtime button (before shift times existed).
 */
data class DayStats(
    val day: String,
    val items: Int,
    val legacyOvertimeMin: Int = 0,
    val shiftStart: Long? = null,
    val shiftEnd: Long? = null,
    val itemsAt: Long? = null,   // when the item count was last saved (live pace)
) {
    val shiftRecorded: Boolean get() = shiftStart != null && shiftEnd != null && shiftEnd > shiftStart
}

/**
 * True while this day's shift is running (started, not ended, started less than 20 h ago).
 * Such a day isn't counted in ratings/averages yet, so they don't drop mid-shift.
 */
fun DayStats.inProgress(now: Long = System.currentTimeMillis()): Boolean =
    shiftStart != null && shiftEnd == null && now - shiftStart < 20L * 3600_000L

/**
 * Working time used for the rating:
 * - shift start and end recorded: (end - start) - breaks from the norm settings
 * - otherwise: the standard norm working time (7:30), plus old-style overtime if a day still has it.
 */
fun workMinutes(norm: Norm, stats: DayStats?): Int {
    if (stats != null && stats.shiftRecorded) {
        val shift = ((stats.shiftEnd!! - stats.shiftStart!!) / 60000L).toInt()
        return (shift - norm.breakMin).coerceAtLeast(0)
    }
    return norm.netMin + (stats?.legacyOvertimeMin ?: 0)
}

data class NormResult(
    val netMin: Int,          // your working time (shift minus breaks)
    val target: Double,       // items needed for 100% in that time
    val pct: Double,          // your rating
    val pacePerHour: Double,  // your items per working hour
    val lostMin: Double,      // minutes lost waiting at empty locations
    val lostItems: Double,    // items you could have picked in that time at norm pace
    val adjustedPct: Double?, // rating if the waiting time is left out
)

fun computeNorm(norm: Norm, items: Int, workMin: Int, lostMs: Long): NormResult? {
    val net = workMin
    if (net <= 0 || norm.perHour <= 0.0) return null
    val target = norm.perHour * net / 60.0
    val lostMin = lostMs / 60000.0
    val adjustedNet = net - lostMin
    val adjustedTarget = norm.perHour * adjustedNet / 60.0
    return NormResult(
        netMin = net,
        target = target,
        pct = items / target * 100.0,
        pacePerHour = items / (net / 60.0),
        lostMin = lostMin,
        lostItems = norm.perHour * lostMin / 60.0,
        adjustedPct = if (adjustedTarget > 0) items / adjustedTarget * 100.0 else null,
    )
}

/** Rating summary for a day card: raw rating, and rating with PR waiting time left out (null if no waits). */
data class NormLine(
    val items: Int,
    val workMin: Int,
    val shiftText: String?,
    val pct: Double,
    val adjustedPct: Double?,
    val live: Boolean = false,   // shift still running: pct is the pace so far, not the full-shift rating
)

/** Null if no items were entered for that day. */
fun normLine(norm: Norm, stats: DayStats?, lostMs: Long, now: Long = System.currentTimeMillis()): NormLine? {
    if (stats == null || stats.items <= 0) return null
    val start = stats.shiftStart
    if (start != null && stats.shiftEnd == null && now - start < 20L * 3600_000L) {
        livePace(norm, stats.items, stats.itemsAt, start, now)?.let { p ->
            return NormLine(stats.items, workMinutes(norm, stats), shiftText(stats), p.pctSoFar, null, live = true)
        }
    }
    val work = workMinutes(norm, stats)
    val r = computeNorm(norm, stats.items, work, lostMs) ?: return null
    return NormLine(stats.items, work, shiftText(stats), r.pct, if (lostMs > 0) r.adjustedPct else null)
}

/** "06:00–14:30", "06:00–…" while the shift runs, or null if no shift start was recorded. */
fun shiftText(stats: DayStats?): String? {
    val start = stats?.shiftStart ?: return null
    val end = stats.shiftEnd
    return formatClock(start) + "–" + (if (end != null) formatClock(end) else "…")
}

fun formatPct(p: Double): String = String.format(Locale.getDefault(), "%.1f%%", p)

fun formatOne(v: Double): String = String.format(Locale.getDefault(), "%.1f", v)

fun formatHm(min: Int): String = String.format(Locale.US, "%d:%02d", min / 60, min % 60)

/** Norm settings are kept on the phone, so you set them once. */
class NormSettings(context: Context) {
    private val prefs = context.getSharedPreferences("norm", Context.MODE_PRIVATE)

    // The norm is a rate (items per working hour). The old "items per shift" setting is ignored.
    fun load(): Norm {
        val d = Norm()
        return Norm(
            perHour = prefs.getFloat("per_hour", d.perHour.toFloat()).toDouble(),
            shiftMin = prefs.getInt("shift_min", d.shiftMin),
            breakMin = prefs.getInt("break_min", d.breakMin),
        )
    }

    fun save(n: Norm) {
        prefs.edit()
            .putFloat("per_hour", n.perHour.toFloat())
            .putInt("shift_min", n.shiftMin)
            .putInt("break_min", n.breakMin)
            .apply()
    }
}

/**
 * Live pace during a running shift, based on the item count you last saved.
 * Breaks are spread evenly over the planned shift (8:30 shift, 1:00 breaks -> 7:30 working).
 */
data class LivePace(
    val workedMin: Double,        // working minutes up to when the items were saved
    val targetThen: Double,       // items a 100% picker would have had by then
    val pctSoFar: Double,         // your rating so far
    val itemsLeft: Int,           // items still needed for 100% of the full shift
    val remainingWorkMin: Double, // working minutes left until the planned shift end
    val neededPerHour: Double?,   // items/hour needed from now on to reach 100%
    val projectedItems: Double,   // items at the end of the shift if you keep this pace
    val projectedPct: Double,
    val plannedEnd: Long,
)

fun livePace(norm: Norm, items: Int, itemsAt: Long?, shiftStart: Long, now: Long): LivePace? {
    if (norm.shiftMin <= 0 || norm.netMin <= 0 || norm.perHour <= 0.0) return null
    val ratio = norm.netMin.toDouble() / norm.shiftMin
    fun worked(at: Long): Double {
        val elapsed = (at - shiftStart) / 60000.0
        if (elapsed <= 0) return 0.0
        return if (elapsed <= norm.shiftMin) elapsed * ratio else norm.netMin + (elapsed - norm.shiftMin)
    }
    val at = (itemsAt ?: now).coerceIn(shiftStart, now)
    val workedThen = worked(at)
    if (workedThen < 1.0) return null
    val targetThen = norm.perHour * workedThen / 60.0
    val plannedEnd = shiftStart + norm.shiftMin * 60_000L
    val remaining = ((plannedEnd - now) / 60000.0).coerceAtLeast(0.0) * ratio
    val left = kotlin.math.ceil(norm.shiftItems - items).toInt().coerceAtLeast(0)
    val pacePerMin = items / workedThen
    val projected = items + pacePerMin * remaining
    return LivePace(
        workedMin = workedThen,
        targetThen = targetThen,
        pctSoFar = items / targetThen * 100.0,
        itemsLeft = left,
        remainingWorkMin = remaining,
        neededPerHour = if (remaining >= 1.0) (norm.shiftItems - items).coerceAtLeast(0.0) / (remaining / 60.0) else null,
        projectedItems = projected,
        projectedPct = projected / norm.shiftItems * 100.0,
        plannedEnd = plannedEnd,
    )
}
