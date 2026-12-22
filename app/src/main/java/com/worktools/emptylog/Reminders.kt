package com.worktools.emptylog

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat

/**
 * Reminders that work with the screen locked and the app closed:
 * - while a PR timer runs: a honk + notification every 10 minutes
 * - if a shift is still running 15 minutes after its planned end: a nudge to press END SHIFT
 *
 * They use the system alarm clock (AlarmManager), so nothing has to keep running in the background.
 */
object Reminders {
    const val HONK_EVERY_MS = 10 * 60_000L
    private const val SHIFT_GRACE_MS = 15 * 60_000L

    const val ACTION_PR = "com.worktools.emptylog.PR_HONK"
    const val ACTION_SHIFT = "com.worktools.emptylog.SHIFT_END"
    const val EXTRA_START = "start"

    private const val CH_PR = "pr_honk"
    private const val CH_SHIFT = "shift_reminder"
    private const val NOTIF_PR = 1
    private const val NOTIF_SHIFT = 2
    private const val RC_PR = 100
    private const val RC_SHIFT = 200

    fun createChannels(ctx: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        // The honk is played separately (at alarm volume), so the PR channel itself is silent but vibrates.
        nm.createNotificationChannel(
            NotificationChannel(CH_PR, t("PR timer honk"), NotificationManager.IMPORTANCE_HIGH).apply {
                description = t("Every 10 minutes while a PR timer is running")
                setSound(null, null)
                enableVibration(true)
                vibrationPattern = longArrayOf(0, 400, 150, 600)
            },
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_SHIFT, t("Shift reminders"), NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = t("Reminds you to press END SHIFT")
            },
        )
    }

    // ------------------------------------------------------------ PR timer honk

    /** Schedules the next honk at the next whole 10 minutes after the timer started. */
    fun schedulePrHonk(ctx: Context, startedAt: Long, now: Long = System.currentTimeMillis()) {
        val n = ((now - startedAt) / HONK_EVERY_MS).coerceAtLeast(0) + 1
        setAlarm(ctx, startedAt + n * HONK_EVERY_MS, prPending(ctx, startedAt), exact = true)
    }

    fun cancelPrHonk(ctx: Context) {
        alarmManager(ctx)?.cancel(prPending(ctx, 0))
        NotificationManagerCompat.from(ctx).cancel(NOTIF_PR)
    }

    private fun prPending(ctx: Context, startedAt: Long): PendingIntent = PendingIntent.getBroadcast(
        ctx,
        RC_PR,
        Intent(ctx, ReminderReceiver::class.java).setAction(ACTION_PR).putExtra(EXTRA_START, startedAt),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    fun notifyPr(ctx: Context, entry: LogEntry) {
        val mins = (System.currentTimeMillis() - entry.startedAt) / 60000L
        val where = if (isValidLocation(entry.location)) entry.location else t("location not entered yet")
        val n = NotificationCompat.Builder(ctx, CH_PR)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(t("PR still not here · {0} min", mins))
            .setContentText(t("{0} · tap to open Empty Log", where))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVibrate(longArrayOf(0, 400, 150, 600))
            .setContentIntent(openAppIntent(ctx))
            .setAutoCancel(true)
            .build()
        post(ctx, NOTIF_PR, n)
    }

    /** Plays the honk at alarm volume (so it's heard even when media volume is down). */
    fun playHonk(ctx: Context, done: () -> Unit) {
        val mp = MediaPlayer()
        try {
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build(),
            )
            ctx.resources.openRawResourceFd(R.raw.honk).use { afd ->
                mp.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
            }
            mp.setOnCompletionListener { it.release(); done() }
            mp.setOnErrorListener { p, _, _ -> p.release(); done(); true }
            mp.prepare()
            mp.start()
        } catch (e: Exception) {
            mp.release()
            done()
        }
    }

    // ------------------------------------------------------------ Shift end nudge

    fun scheduleShiftEnd(ctx: Context, shiftStart: Long, norm: Norm, now: Long = System.currentTimeMillis()) {
        val at = shiftStart + norm.shiftMin * 60_000L + SHIFT_GRACE_MS
        if (at < now - 12 * 3600_000L) return // long past, don't nag
        setAlarm(ctx, at.coerceAtLeast(now + 60_000L), shiftPending(ctx, shiftStart), exact = false)
    }

    fun cancelShiftEnd(ctx: Context) {
        alarmManager(ctx)?.cancel(shiftPending(ctx, 0))
        NotificationManagerCompat.from(ctx).cancel(NOTIF_SHIFT)
    }

    private fun shiftPending(ctx: Context, shiftStart: Long): PendingIntent = PendingIntent.getBroadcast(
        ctx,
        RC_SHIFT,
        Intent(ctx, ReminderReceiver::class.java).setAction(ACTION_SHIFT).putExtra(EXTRA_START, shiftStart),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    fun notifyShift(ctx: Context, shiftStart: Long) {
        val n = NotificationCompat.Builder(ctx, CH_SHIFT)
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle(t("Shift still running"))
            .setContentText(t("Started at {0}. Forgot to press END SHIFT?", formatClock(shiftStart)))
            .setContentIntent(openAppIntent(ctx))
            .setAutoCancel(true)
            .build()
        post(ctx, NOTIF_SHIFT, n)
    }

    // ------------------------------------------------------------ Restore (app start, reboot, update)

    /** Re-creates the alarms from what's saved: a running PR timer and/or a running shift. */
    fun restore(ctx: Context) {
        val db = LogDb(ctx.applicationContext)
        try {
            val now = System.currentTimeMillis()
            val open = db.openEntry()
            if (open != null) schedulePrHonk(ctx, open.startedAt, now) else cancelPrHonk(ctx)
            val running = db.allDayStats().values
                .filter { it.shiftStart != null && it.shiftEnd == null && now - it.shiftStart < 20 * 3600_000L }
                .maxByOrNull { it.shiftStart!! }
            if (running != null) scheduleShiftEnd(ctx, running.shiftStart!!, NormSettings(ctx).load(), now)
            else cancelShiftEnd(ctx)
        } finally {
            db.close()
        }
    }

    // ------------------------------------------------------------ helpers

    private fun alarmManager(ctx: Context): AlarmManager? = ctx.getSystemService(AlarmManager::class.java)

    private fun setAlarm(ctx: Context, at: Long, pi: PendingIntent, exact: Boolean) {
        val am = alarmManager(ctx) ?: return
        val canExact = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()
        try {
            if (exact && canExact) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        } catch (e: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        }
    }

    private fun openAppIntent(ctx: Context): PendingIntent = PendingIntent.getActivity(
        ctx,
        0,
        Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun post(ctx: Context, id: Int, n: android.app.Notification) {
        try {
            NotificationManagerCompat.from(ctx).notify(id, n)
        } catch (e: SecurityException) {
            // Notifications not allowed: the honk still plays.
        }
    }
}

/** Fires for the honk and the shift reminder. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val ctx = context.applicationContext
        I18n.init(ctx)
        val start = intent.getLongExtra(Reminders.EXTRA_START, -1L)
        when (intent.action) {
            Reminders.ACTION_PR -> {
                val db = LogDb(ctx)
                val open = try { db.openEntry() } finally { db.close() }
                // Only honk for the timer this alarm belongs to, and only while it's still running.
                if (open == null || open.startedAt != start) return
                Reminders.schedulePrHonk(ctx, open.startedAt)
                Reminders.notifyPr(ctx, open)
                val pending = goAsync()
                Reminders.playHonk(ctx) { pending.finish() }
            }
            Reminders.ACTION_SHIFT -> {
                val db = LogDb(ctx)
                val stillRunning = try {
                    db.allDayStats().values.any { it.shiftStart == start && it.shiftEnd == null }
                } finally {
                    db.close()
                }
                if (stillRunning) Reminders.notifyShift(ctx, start)
            }
        }
    }
}

/** Alarms are wiped when the phone restarts or the app is updated; this puts them back. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED -> {
                I18n.init(context.applicationContext)
                Reminders.restore(context.applicationContext)
            }
        }
    }
}
