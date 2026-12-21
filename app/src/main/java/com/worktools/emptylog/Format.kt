package com.worktools.emptylog

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// SimpleDateFormat instead of java.time keeps this working on every Android version without desugaring.

/** Location slots: P = standalone location, PA..PD = shelf levels. */
val SLOTS = listOf("P", "PA", "PB", "PC", "PD")

/** aisle - position - slot, optionally followed by a number: 5-226-P, 7-334-PB, 5-547-P4 */
private val LOCATION_REGEX = Regex("^\\d{1,2}-\\d{1,4}-P[A-D]?\\d{0,2}$")

data class LocationParts(
    val aisle: String = "",
    val position: String = "",
    val slot: String = "",
    val number: String = "",   // optional number after the slot letter(s), e.g. the 4 in 5-547-P4
) {
    fun asString(): String =
        if (aisle.isEmpty() && position.isEmpty() && slot.isEmpty() && number.isEmpty()) ""
        else "$aisle-$position-$slot$number"
}

fun parseLocation(s: String): LocationParts {
    if (s.isBlank()) return LocationParts()
    val p = s.split("-", limit = 3)
    val tail = p.getOrElse(2) { "" }
    val slot = tail.takeWhile { it.isLetter() }.uppercase()
    val number = tail.drop(slot.length).filter { it.isDigit() }
    return LocationParts(p.getOrElse(0) { "" }, p.getOrElse(1) { "" }, slot, number)
}

/** Finds a location inside scanned text (labels may carry extra text around it). */
val LOCATION_IN_TEXT = Regex("\\d{1,2}-\\d{1,4}-P[A-D]?\\d{0,2}")

/** e.g. 5-226-P, 7-334-PB or 5-547-P4 */
fun isValidLocation(s: String): Boolean = LOCATION_REGEX.matches(s)

fun formatDuration(ms: Long): String {
    val total = if (ms < 0) 0 else ms / 1000
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
    else String.format(Locale.US, "%02d:%02d", m, s)
}

/** Clock time without seconds, e.g. 06:00. */
fun formatClock(ms: Long): String =
    SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(ms))

fun formatTime(ms: Long): String =
    SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(ms))

/** Key used to group logs into days (by the time the timer was started). */
fun dayKey(ms: Long): String =
    SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(ms))

fun dayLabel(key: String): String {
    return try {
        val date = SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(key)
        if (date == null) key else SimpleDateFormat("EEE dd.MM.yyyy", Locale.getDefault()).format(date)
    } catch (e: Exception) {
        key
    }
}

/** Timestamp for hh:mm on the day [key] (yyyy-MM-dd). */
fun timeOnDay(key: String, hour: Int, minute: Int): Long {
    val c = java.util.Calendar.getInstance()
    val d = SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(key)
    if (d != null) c.time = d
    c.set(java.util.Calendar.HOUR_OF_DAY, hour)
    c.set(java.util.Calendar.MINUTE, minute)
    c.set(java.util.Calendar.SECOND, 0)
    c.set(java.util.Calendar.MILLISECOND, 0)
    return c.timeInMillis
}

/** Moves [end] forward by whole days until it's after [start] (night shift ending after midnight). */
fun endAfter(start: Long, end: Long): Long {
    var e = end
    while (e <= start) e += 24L * 3600_000L
    while (e - start > 24L * 3600_000L) e -= 24L * 3600_000L
    return e
}
