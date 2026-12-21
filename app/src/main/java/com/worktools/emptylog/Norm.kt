package com.worktools.emptylog

import android.content.Context
import java.util.Locale

/**
 * The 100% norm: [items] picked in a shift of [shiftMin] minutes that includes [breakMin] minutes of breaks.
 * Case picker: 175 items per working hour; 8:30 shift with 1:00 breaks = 7:30 working time (1312.5 items).
 */
data class Norm(
    val perHour: Double = 175.0,      // case picking: items per working hour
    val shiftMin: Int = 510,
    val breakMin: Int = 60,
    val unitPerHour: Double = 420.0,  // unit picking: items per working hour
) {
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
    val itemsAt: Long? = null,   // when the item counts were last saved (live pace)
    val unitItems: Int = 0,      // unit picking items ([items] is case picking)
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
    val items: Int,              // case items
    val unitItems: Int,
    val oddMin: Double,
    val shiftText: String?,
    val pct: Double,
    val adjustedPct: Double?,
    val live: Boolean = false,   // shift still running: pct is the pace so far, not the final rating
)

/** Summary for a day card. Null if no items were entered for that day. */
fun normLine(norm: Norm, stats: DayStats?, swaps: List<Swap>, waits: List<LogEntry>, now: Long = System.currentTimeMillis()): NormLine? {
    if (stats == null || stats.items + stats.unitItems <= 0) return null
    if (stats.inProgress(now)) {
        val p = livePace(norm, stats, swaps, now) ?: return null
        val e = evalDay(norm, stats, swaps, waits, now)
        return NormLine(stats.items, stats.unitItems, e.oddWorkMin, shiftText(stats), p.pctSoFar, null, live = true)
    }
    val e = evalDay(norm, stats, swaps, waits, now)
    val pct = e.pct ?: return null
    return NormLine(stats.items, stats.unitItems, e.oddWorkMin, shiftText(stats), pct, if (e.lostMin > 0) e.adjustedPct else null)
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
            unitPerHour = prefs.getFloat("unit_per_hour", d.unitPerHour.toFloat()).toDouble(),
            shiftMin = prefs.getInt("shift_min", d.shiftMin),
            breakMin = prefs.getInt("break_min", d.breakMin),
        )
    }

    fun save(n: Norm) {
        prefs.edit()
            .putFloat("per_hour", n.perHour.toFloat())
            .putFloat("unit_per_hour", n.unitPerHour.toFloat())
            .putInt("shift_min", n.shiftMin)
            .putInt("break_min", n.breakMin)
            .apply()
    }
}
