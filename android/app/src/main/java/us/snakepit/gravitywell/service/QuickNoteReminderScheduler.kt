package us.snakepit.gravitywell.service

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import us.snakepit.gravitywell.cache.CachedQuickNote
import us.snakepit.gravitywell.cache.OfflineCacheStore

/**
 * Schedules, cancels, and restores Quick Note reminders via [AlarmManager].
 *
 * Uses `setExactAndAllowWhileIdle` when exact alarms are permitted on the device,
 * and gracefully falls back to `setAndAllowWhileIdle` (which works across Doze on
 * API 26–36 without requiring special exact-alarm permission).
 */
object QuickNoteReminderScheduler {

    fun requestCodeForNote(noteId: String): Int {
        val rawHash = "qn_alarm|$noteId".hashCode()
        return 50_000 + ((rawHash and 0x7fffffff) % 1_000_000)
    }

    fun buildAlarmPendingIntent(
        context: Context,
        noteId: String,
        flags: Int = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    ): PendingIntent {
        val intent = Intent(context, QuickNoteReminderReceiver::class.java).apply {
            action = QuickNoteReminderReceiver.ACTION_FIRE_REMINDER
            putExtra(QuickNoteReminderReceiver.EXTRA_NOTE_ID, noteId)
        }
        return PendingIntent.getBroadcast(
            context,
            requestCodeForNote(noteId),
            intent,
            flags,
        )
    }

    fun scheduleReminder(context: Context, note: CachedQuickNote): Boolean {
        val alarmManager = context.getSystemService(AlarmManager::class.java) ?: return false
        val pi = buildAlarmPendingIntent(context, note.noteId)
        val triggerAt = note.remindAtMs.coerceAtLeast(System.currentTimeMillis() + 1_000L)
        return try {
            val canExact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmManager.canScheduleExactAlarms()
            if (canExact) {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            } else {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            }
            true
        } catch (_: SecurityException) {
            runCatching {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
                true
            }.getOrDefault(false)
        }
    }

    fun cancelReminder(context: Context, noteId: String) {
        val alarmManager = context.getSystemService(AlarmManager::class.java) ?: return
        val existing = PendingIntent.getBroadcast(
            context,
            requestCodeForNote(noteId),
            Intent(context, QuickNoteReminderReceiver::class.java).apply {
                action = QuickNoteReminderReceiver.ACTION_FIRE_REMINDER
                putExtra(QuickNoteReminderReceiver.EXTRA_NOTE_ID, noteId)
            },
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        )
        if (existing != null) {
            alarmManager.cancel(existing)
            existing.cancel()
        }
    }

    /**
     * Re-schedules all unfired reminders after a device reboot or app update.
     * Any reminder whose scheduled time already passed is fired immediately.
     */
    fun rescheduleAllPending(
        context: Context,
        cacheStore: OfflineCacheStore,
        nowMs: Long = System.currentTimeMillis(),
    ): Int {
        val pending = cacheStore.listQuickNotes(includeFired = false)
        var scheduled = 0
        for (note in pending) {
            if (note.remindAtMs <= nowMs) {
                cacheStore.markQuickNoteFired(note.noteId)
                GravityWellNotifications.postQuickNoteNotification(
                    context = context,
                    noteId = note.noteId,
                    content = note.content,
                    delayHours = note.delayHours,
                )
            } else {
                if (scheduleReminder(context, note)) {
                    scheduled += 1
                }
            }
        }
        return scheduled
    }
}
