package com.worktools.emptylog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LogicTest {

    @Test
    fun locationFormats() {
        listOf("5-226-P", "7-334-PA", "7-334-PD", "5-547-P4", "5-547-PB12", "12-1180-PC3").forEach {
            assertTrue(it, isValidLocation(it))
        }
        listOf("5-547-P4X", "5-547-PE", "5547-P4", "5-547-", "5-547-4", "").forEach {
            assertFalse(it, isValidLocation(it))
        }
    }

    @Test
    fun locationParsingRoundTrip() {
        val p = parseLocation("5-547-p4")
        assertEquals(LocationParts("5", "547", "P", "4"), p)
        assertEquals("5-547-P4", p.asString())
        assertEquals("7-334-PB", parseLocation("7-334-PB").asString())
        assertEquals(LocationParts("7", "334", "PB", ""), parseLocation("7-334-PB"))
        assertEquals("", LocationParts().asString())
    }

    @Test
    fun workingTimeFromShift() {
        val norm = Norm() // 175/h, 8:30 shift, 1:00 breaks
        val key = "2026-12-16"
        val start = timeOnDay(key, 6, 0)
        val end = timeOnDay(key, 14, 30)
        assertEquals(450, workMinutes(norm, DayStats(key, 1400, 0, start, end)))           // 8:30 - 1:00
        assertEquals("06:00–14:30", shiftText(DayStats(key, 1400, 0, start, end)))
        assertEquals("06:00–…", shiftText(DayStats(key, 1400, 0, start, null)))
    }

    @Test
    fun overtimeAndFallbacks() {
        val norm = Norm()
        val key = "2026-12-16"
        val start = timeOnDay(key, 6, 0)
        // 9:30 shift -> 8:30 working time (1:00 more than standard)
        assertEquals(510, workMinutes(norm, DayStats(key, 0, 0, start, start + 570 * 60_000L)))
        // no shift times -> standard 7:30
        assertEquals(450, workMinutes(norm, DayStats(key, 0)))
        assertEquals(450, workMinutes(norm, null))
        // shift started but not ended -> standard 7:30
        assertEquals(450, workMinutes(norm, DayStats(key, 0, 0, start, null)))
        // old overtime button value still counts on days without shift times
        assertEquals(510, workMinutes(norm, DayStats(key, 0, 60)))
        // norm: 175/h for 7:30 = 1312.5 items = 100%
        assertEquals(175.0, norm.perHour, 0.0)
        assertEquals(1312.5, norm.shiftItems, 0.001)
        assertEquals(100.0, computeNorm(norm, 1312, 450, 0)!!.pct, 0.05)
        assertEquals(100.0, computeNorm(norm, 175, 60, 0)!!.pct, 0.001)   // one hour, 175 items
    }

    @Test
    fun nightShiftEndsNextDay() {
        val key = "2026-12-16"
        val start = timeOnDay(key, 22, 0)
        val end = endAfter(start, timeOnDay(key, 6, 30))
        assertEquals(8 * 60 + 30, ((end - start) / 60000L).toInt())
        assertEquals(450, workMinutes(Norm(), DayStats(key, 0, 0, start, end)))
    }

    @Test
    fun livePaceMath() {
        val norm = Norm() // 175/h, 8:30 shift, 1:00 breaks
        val key = "2026-12-16"
        val start = timeOnDay(key, 6, 0)
        val at = timeOnDay(key, 10, 15) // 4:15 on the clock = 3:45 working (breaks spread evenly)
        val p = livePace(norm, 700, at, start, at)!!
        assertEquals(225.0, p.workedMin, 0.01)
        assertEquals(656.25, p.targetThen, 0.01)          // 175 × 3.75
        assertEquals(700 / 656.25 * 100, p.pctSoFar, 0.01)
        assertEquals(613, p.itemsLeft)                     // 1312.5 - 700, rounded up
        assertEquals(612.5 / 3.75, p.neededPerHour!!, 0.01) // 3:45 working left
        assertEquals(timeOnDay(key, 14, 30), p.plannedEnd)
    }

    @Test
    fun reportRanges() {
        val now = timeOnDay("2026-12-16", 15, 0) // a Wednesday
        val w = reportRange(ReportPeriod.WEEK, now)
        assertEquals("2026-12-14", w.fromKey)
        assertEquals("2026-12-20", w.toKey)
        val m = reportRange(ReportPeriod.MONTH, now)
        assertEquals("2026-12-01", m.fromKey)
        assertEquals("2026-12-31", m.toKey)
        val d = reportRange(ReportPeriod.DAY, now)
        assertEquals("2026-12-16", d.fromKey)
        assertEquals(null, reportRange(ReportPeriod.ALL, now).fromKey)
    }

    @Test
    fun runningShiftNotCountedInStats() {
        val norm = Norm()
        val now = timeOnDay("2026-12-18", 9, 30)
        val y = "2026-12-17"
        val t = "2026-12-18"
        val stats = mapOf(
            // yesterday: finished shift, 1400 items in 7:30 at 175/h
            y to DayStats(y, 1400, 0, timeOnDay(y, 6, 0), timeOnDay(y, 14, 30)),
            // today: shift running since 06:00, only 300 items so far
            t to DayStats(t, 300, 0, timeOnDay(t, 6, 0), null, itemsAt = now),
        )
        val s = computeStats(norm, emptyList(), stats, now)
        val all = s.periods.first { it.label == "All time" }
        assertEquals(1, all.days)
        assertEquals(1400 / 1312.5 * 100, all.rawPct!!, 0.01)
        assertEquals(1400, s.totalItems)
        assertEquals(t, s.running!!.day)
        assertEquals(null, s.periods.first { it.label == "Today" }.rawPct)

        // the report lists today but doesn't count it
        val r = buildReport(reportRange(ReportPeriod.ALL, now), norm, emptyList(), stats, now)
        assertEquals(1400 / 1312.5 * 100, r.pct!!, 0.01)
        assertTrue(r.days.first { it.key == t }.inProgress)

        // once the shift has ended, today counts
        val ended = stats + (t to stats.getValue(t).copy(shiftEnd = timeOnDay(t, 14, 30), items = 1400))
        val s2 = computeStats(norm, emptyList(), ended, timeOnDay(t, 15, 0))
        assertEquals(2, s2.periods.first { it.label == "All time" }.days)
    }
}
