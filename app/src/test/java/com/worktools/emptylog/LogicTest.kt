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
        val norm = Norm() // 1400 items, 8:30 shift, 1:00 breaks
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
        // norm: 1400 items in 7:30 = 100%
        assertEquals(100.0, computeNorm(norm, 1400, 450, 0)!!.pct, 0.001)
    }

    @Test
    fun nightShiftEndsNextDay() {
        val key = "2026-12-16"
        val start = timeOnDay(key, 22, 0)
        val end = endAfter(start, timeOnDay(key, 6, 30))
        assertEquals(8 * 60 + 30, ((end - start) / 60000L).toInt())
        assertEquals(450, workMinutes(Norm(), DayStats(key, 0, 0, start, end)))
    }
}
