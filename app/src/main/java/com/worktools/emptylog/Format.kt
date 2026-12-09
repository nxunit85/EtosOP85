package com.worktools.emptylog

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// SimpleDateFormat instead of java.time keeps this working on every Android version without desugaring.

/** Location slots: P = standalone location, PA..PD = shelf levels. */
val SLOTS = listOf("P", "PA", "PB", "PC", "PD")

private val LOCATION_REGEX = Regex("^\\d{1,2}-\\d{1,4}-P[A-D]?$")

data class LocationParts(val aisle: String = "", val position: String = "", val slot: String = "") {
    fun asString(): String =
        if (aisle.isEmpty() && position.isEmpty() && slot.isEmpty()) "" else "$aisle-$position-$slot"
}

fun parseLocation(s: String): LocationParts {
    if (s.isBlank()) return LocationParts()
    val p = s.split("-", limit = 3)
    return LocationParts(p.getOrElse(0) { "" }, p.getOrElse(1) { "" }, p.getOrElse(2) { "" })
}

/** e.g. 5-226-P or 7-334-PB */
fun isValidLocation(s: String): Boolean = LOCATION_REGEX.matches(s)

fun formatDuration(ms: Long): String {
    val total = if (ms < 0) 0 else ms / 1000
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
    else String.format(Locale.US, "%02d:%02d", m, s)
}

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
