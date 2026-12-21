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
        val norm = Norm() // case 175/h, 8:30 shift, 1:00 breaks
        val key = "2026-12-16"
        val start = timeOnDay(key, 6, 0)
        val at = timeOnDay(key, 10, 15) // 4:15 on the clock = 3:45 working (breaks spread evenly)
        val st = DayStats(key, 700, 0, start, null, itemsAt = at)
        val p = livePace(norm, st, listOf(Swap(1, key, Position.CASE, start)), at)!!
        assertEquals(700 / 656.25 * 100, p.pctSoFar, 0.01)   // 175 × 3.75 = 656.25
        assertEquals(Position.CASE, p.current)
        assertEquals(613, p.itemsLeft)                        // 1312.5 - 700, rounded up
        assertEquals(612.5 / 3.75, p.neededPerHour!!, 0.01)   // 3:45 working left
        assertEquals(timeOnDay(key, 14, 30), p.plannedEnd)
    }

    @Test
    fun mixedPositionsDay() {
        val norm = Norm() // case 175/h, unit 420/h
        assertEquals(420.0, norm.unitPerHour, 0.0)
        val key = "2026-12-21"
        val start = timeOnDay(key, 6, 0)
        val end = timeOnDay(key, 14, 30)                    // 8:30 clock, 7:30 working (×15/17)
        val swaps = listOf(
            Swap(1, key, Position.CASE, start),
            Swap(2, key, Position.ODD, timeOnDay(key, 8, 0)),   // 2:00 case
            Swap(3, key, Position.UNIT, timeOnDay(key, 9, 0)),  // 1:00 odd, then 5:30 unit
        )
        val f = 450.0 / 510.0
        val st = DayStats(key, 300, 0, start, end, unitItems = 1500)
        val e = evalDay(norm, st, swaps, emptyList(), timeOnDay(key, 20, 0))
        assertEquals(120 * f, e.caseWorkMin, 0.01)
        assertEquals(60 * f, e.oddWorkMin, 0.01)
        assertEquals(330 * f, e.unitWorkMin, 0.01)
        assertEquals(450.0, e.totalWorkMin, 0.01)
        val earned = 300 * 60.0 / 175 + 1500 * 60.0 / 420
        assertEquals(earned / ((120 + 330) * f) * 100, e.pct!!, 0.01)   // odd job left out
        assertEquals(300 * 60.0 / 175 / (120 * f) * 100, e.casePct!!, 0.01)
        assertEquals(1500 * 60.0 / 420 / (330 * f) * 100, e.unitPct!!, 0.01)
    }

    @Test
    fun oldDaysWithoutSwapsAreCasePicking() {
        val norm = Norm()
        val key = "2026-12-01"
        val st = DayStats(key, 1312, 0, timeOnDay(key, 6, 0), timeOnDay(key, 14, 30))
        val e = evalDay(norm, st, emptyList(), emptyList(), timeOnDay(key, 20, 0))
        assertEquals(450.0, e.caseWorkMin, 0.01)
        assertEquals(0.0, e.unitWorkMin, 0.0)
        assertEquals(1312 / 1312.5 * 100, e.pct!!, 0.01)
    }

    @Test
    fun waitsDuringOddJobDontCount() {
        val norm = Norm()
        val key = "2026-12-21"
        val start = timeOnDay(key, 6, 0)
        val swaps = listOf(Swap(1, key, Position.CASE, start), Swap(2, key, Position.ODD, timeOnDay(key, 10, 0)))
        val waits = listOf(
            LogEntry(1, timeOnDay(key, 7, 0), timeOnDay(key, 7, 10), "5-547-P4", ""),   // case: counts
            LogEntry(2, timeOnDay(key, 11, 0), timeOnDay(key, 11, 20), "5-226-P", ""),  // odd job: doesn't
        )
        val e = evalDay(norm, DayStats(key, 600, 0, start, timeOnDay(key, 14, 30)), swaps, waits, timeOnDay(key, 20, 0))
        assertEquals(10.0, e.lostMin, 0.01)
    }

    @Test
    fun scannerFindsLocationInText() {
        assertEquals("5-547-P4", LOCATION_IN_TEXT.find("LOC:5-547-P4;")?.value)
        assertEquals("7-334-PB", LOCATION_IN_TEXT.find("7-334-PB")?.value)
        assertEquals(null, LOCATION_IN_TEXT.find("SEALZONE")?.value)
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
