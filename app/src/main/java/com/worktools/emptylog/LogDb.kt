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
class LogDb(context: Context) : SQLiteOpenHelper(context, "emptylog.db", null, 3) {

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
        // Version 2 added the norm calculator's per-day numbers, version 3 adds overtime.
        // Existing logs are always kept.
        if (oldVersion < 2) createDayStats(db)
        else if (oldVersion < 3) db.execSQL("ALTER TABLE day_stats ADD COLUMN overtime_min INTEGER NOT NULL DEFAULT 0")
    }

    private fun createDayStats(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS day_stats (" +
                "day TEXT PRIMARY KEY, " +
                "items INTEGER NOT NULL DEFAULT 0, " +
                "shift_min INTEGER NOT NULL DEFAULT 0, " +   // unused since v3 (working time is fixed)
                "break_min INTEGER NOT NULL DEFAULT 0, " +   // unused since v3
                "overtime_min INTEGER NOT NULL DEFAULT 0)"
        )
    }

    fun allDayStats(): Map<String, DayStats> {
        val result = HashMap<String, DayStats>()
        readableDatabase.query(
            "day_stats", arrayOf("day", "items", "overtime_min"),
            null, null, null, null, null
        ).use { c ->
            while (c.moveToNext()) {
                val s = DayStats(c.getString(0), c.getInt(1), c.getInt(2))
                result[s.day] = s
            }
        }
        return result
    }

    fun saveDayStats(s: DayStats) {
        val values = ContentValues().apply {
            put("day", s.day)
            put("items", s.items)
            put("overtime_min", s.overtimeMin)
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
