package com.worktools.emptylog

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/** One "empty location" event: timer started -> location entered -> timer stopped. */
data class LogEntry(
    val id: Long,
    val startedAt: Long,
    val stoppedAt: Long?,
    val location: String,
    val note: String,
) {
    val durationMs: Long
        get() = (stoppedAt ?: System.currentTimeMillis()) - startedAt
}

/**
 * Plain SQLite storage (no extra libraries). The running timer is stored the moment
 * START is pressed, so it survives the screen turning off, the app being closed,
 * or the phone restarting.
 */
class LogDb(context: Context) : SQLiteOpenHelper(context, "emptylog.db", null, 5) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE logs (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                "started_at INTEGER NOT NULL, " +
                "stopped_at INTEGER, " +
                "location TEXT NOT NULL DEFAULT '', " +
                "note TEXT NOT NULL DEFAULT '')"
        )
        db.execSQL("CREATE INDEX idx_logs_started ON logs(started_at)")
        createDayStats(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // v2 added the norm calculator's per-day numbers, v3 overtime, v4 shift start/end,
        // v5 the time the item count was last saved (for live pace).
        // Existing logs and days are always kept.
        if (oldVersion < 2) {
            createDayStats(db)
            return
        }
        if (oldVersion < 3) db.execSQL("ALTER TABLE day_stats ADD COLUMN overtime_min INTEGER NOT NULL DEFAULT 0")
        if (oldVersion < 4) {
            db.execSQL("ALTER TABLE day_stats ADD COLUMN shift_start INTEGER")
            db.execSQL("ALTER TABLE day_stats ADD COLUMN shift_end INTEGER")
        }
        if (oldVersion < 5) db.execSQL("ALTER TABLE day_stats ADD COLUMN items_at INTEGER")
    }

    private fun createDayStats(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS day_stats (" +
                "day TEXT PRIMARY KEY, " +
                "items INTEGER NOT NULL DEFAULT 0, " +
                "shift_min INTEGER NOT NULL DEFAULT 0, " +   // unused since v3 (working time is fixed)
                "break_min INTEGER NOT NULL DEFAULT 0, " +   // unused since v3
                "overtime_min INTEGER NOT NULL DEFAULT 0, " + // only set by the old overtime button
                "shift_start INTEGER, " +
                "shift_end INTEGER, " +
                "items_at INTEGER)"
        )
    }

    fun allDayStats(): Map<String, DayStats> {
        val result = HashMap<String, DayStats>()
        readableDatabase.query(
            "day_stats", arrayOf("day", "items", "overtime_min", "shift_start", "shift_end", "items_at"),
            null, null, null, null, null
        ).use { c ->
            while (c.moveToNext()) {
                val s = DayStats(
                    day = c.getString(0),
                    items = c.getInt(1),
                    legacyOvertimeMin = c.getInt(2),
                    shiftStart = if (c.isNull(3)) null else c.getLong(3),
                    shiftEnd = if (c.isNull(4)) null else c.getLong(4),
                    itemsAt = if (c.isNull(5)) null else c.getLong(5),
                )
                result[s.day] = s
            }
        }
        return result
    }

    fun saveDayStats(s: DayStats) {
        val values = ContentValues().apply {
            put("day", s.day)
            put("items", s.items)
            put("overtime_min", s.legacyOvertimeMin)
            if (s.shiftStart != null) put("shift_start", s.shiftStart) else putNull("shift_start")
            if (s.shiftEnd != null) put("shift_end", s.shiftEnd) else putNull("shift_end")
            if (s.itemsAt != null) put("items_at", s.itemsAt) else putNull("items_at")
        }
        writableDatabase.insertWithOnConflict("day_stats", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    /** The currently running log, if any. Only one can be open at a time. */
    fun openEntry(): LogEntry? =
        query("stopped_at IS NULL", "started_at DESC", "1").firstOrNull()

    /** All finished logs, newest first. */
    fun finished(): List<LogEntry> =
        query("stopped_at IS NOT NULL", "started_at DESC", null)

    /** Starts a new log, unless one is already running (then that one is returned). */
    fun start(now: Long): LogEntry {
        openEntry()?.let { return it }
        val values = ContentValues().apply { put("started_at", now) }
        val id = writableDatabase.insert("logs", null, values)
        return LogEntry(id, now, null, "", "")
    }

    fun setLocation(id: Long, location: String) {
        val values = ContentValues().apply { put("location", location) }
        writableDatabase.update("logs", values, "id = ?", arrayOf(id.toString()))
    }

    /** Location + comment, from the edit dialog. */
    fun updateEntry(id: Long, location: String, note: String) {
        val values = ContentValues().apply {
            put("location", location)
            put("note", note)
        }
        writableDatabase.update("logs", values, "id = ?", arrayOf(id.toString()))
    }

    fun stop(id: Long, now: Long) {
        val values = ContentValues().apply { put("stopped_at", now) }
        writableDatabase.update("logs", values, "id = ? AND stopped_at IS NULL", arrayOf(id.toString()))
    }

    fun delete(id: Long) {
        writableDatabase.delete("logs", "id = ?", arrayOf(id.toString()))
    }

    private fun query(selection: String, orderBy: String, limit: String?): List<LogEntry> {
        val result = ArrayList<LogEntry>()
        readableDatabase.query(
            "logs",
            arrayOf("id", "started_at", "stopped_at", "location", "note"),
            selection, null, null, null, orderBy, limit
        ).use { c ->
            while (c.moveToNext()) {
                result.add(
                    LogEntry(
                        id = c.getLong(0),
                        startedAt = c.getLong(1),
                        stoppedAt = if (c.isNull(2)) null else c.getLong(2),
                        location = c.getString(3) ?: "",
                        note = c.getString(4) ?: "",
                    )
                )
            }
        }
        return result
    }
}
