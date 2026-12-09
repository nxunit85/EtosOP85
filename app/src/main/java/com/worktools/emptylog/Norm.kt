package com.worktools.emptylog

import android.content.Context
import java.util.Locale

/**
 * The 100% norm: [items] picked in a shift of [shiftMin] minutes that includes [breakMin] minutes of breaks.
 * Default for a case picker: 1400 items in 8:30 with 1:00 breaks = 7:30 working time ≈ 186.7 items/hour.
 */
data class Norm(val items: Int = 1400, val shiftMin: Int = 510, val breakMin: Int = 60) {
    val netMin: Int get() = shiftMin - breakMin
    val perHour: Double get() = if (netMin > 0) items * 60.0 / netMin else 0.0
}

/** What you entered for one day. Working time is always the norm time (7:30) plus any overtime. */
data class DayStats(val day: String, val items: Int, val overtimeMin: Int)

data class NormResult(
    val netMin: Int,          // your working time (norm time + overtime)
    val target: Double,       // items needed for 100% in that time
    val pct: Double,          // your rating
    val pacePerHour: Double,  // your items per working hour
    val lostMin: Double,      // minutes lost waiting at empty locations
    val lostItems: Double,    // items you could have picked in that time at norm pace
    val adjustedPct: Double?, // rating if the waiting time is left out
)

fun computeNorm(norm: Norm, items: Int, overtimeMin: Int, lostMs: Long): NormResult? {
    val net = norm.netMin + overtimeMin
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

data class NormLine(val text: String, val pct: Double)

/** Short line for day cards, e.g. "Norm 103.2% · 1450 items · +1:00 OT". Null if no items entered. */
fun normLine(norm: Norm, stats: DayStats?): NormLine? {
    if (stats == null || stats.items <= 0) return null
    val r = computeNorm(norm, stats.items, stats.overtimeMin, 0) ?: return null
    val ot = if (stats.overtimeMin > 0) " · +${formatHm(stats.overtimeMin)} OT" else ""
    return NormLine("Norm ${formatPct(r.pct)} · ${stats.items} items$ot", r.pct)
}

fun formatPct(p: Double): String = String.format(Locale.getDefault(), "%.1f%%", p)

fun formatOne(v: Double): String = String.format(Locale.getDefault(), "%.1f", v)

fun formatHm(min: Int): String = String.format(Locale.US, "%d:%02d", min / 60, min % 60)

/** Norm settings are kept on the phone, so you set them once. */
class NormSettings(context: Context) {
    private val prefs = context.getSharedPreferences("norm", Context.MODE_PRIVATE)

    fun load(): Norm {
        val d = Norm()
        return Norm(
            items = prefs.getInt("items", d.items),
            shiftMin = prefs.getInt("shift_min", d.shiftMin),
            breakMin = prefs.getInt("break_min", d.breakMin),
        )
    }

    fun save(n: Norm) {
        prefs.edit()
            .putInt("items", n.items)
            .putInt("shift_min", n.shiftMin)
            .putInt("break_min", n.breakMin)
            .apply()
    }
}
