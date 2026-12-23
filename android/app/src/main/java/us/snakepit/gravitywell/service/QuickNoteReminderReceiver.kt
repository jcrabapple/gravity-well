package us.snakepit.gravitywell.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import us.snakepit.gravitywell.GravityWellRuntime
import us.snakepit.gravitywell.cache.OfflineCacheStore
import us.snakepit.gravitywell.widget.GravityWellWidgets

/**
 * Non-exported BroadcastReceiver (`android:exported="false"`) handling Quick Note
 * reminder alarm triggers and notification shade actions (`Snooze 1h`, `Done`).
 */
class QuickNoteReminderReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent == null) return
        val appCtx = context.applicationContext
        val pendingResult = goAsync()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope.launch {
            try {
                val runtime = GravityWellRuntime.get(appCtx)
                handleIntent(
                    context = appCtx,
                    intent = intent,
                    cacheStore = runtime.cacheStore,
                )
            } finally {
                pendingResult?.finish()
            }
        }
    }

    companion object {
        const val ACTION_FIRE_REMINDER = "us.snakepit.gravitywell.action.QUICK_NOTE_FIRE"
        const val ACTION_SNOOZE_1H = "us.snakepit.gravitywell.action.QUICK_NOTE_SNOOZE_1H"
        const val ACTION_DISMISS_NOTE = "us.snakepit.gravitywell.action.QUICK_NOTE_DISMISS"
        const val EXTRA_NOTE_ID = "us.snakepit.gravitywell.extra.QUICK_NOTE_ID"

        private const val ONE_HOUR_MS = 60L * 60L * 1000L

        fun handleIntent(
            context: Context,
            intent: Intent,
            cacheStore: OfflineCacheStore,
            nowMs: Long = System.currentTimeMillis(),
        ): Boolean {
            val noteId = intent.getStringExtra(EXTRA_NOTE_ID)?.trim().orEmpty()
            if (noteId.isEmpty()) return false

            return when (intent.action) {
                ACTION_FIRE_REMINDER -> {
                    val note = cacheStore.getQuickNote(noteId) ?: return false
                    cacheStore.markQuickNoteFired(noteId)
                    GravityWellNotifications.postQuickNoteNotification(
                        context = context,
                        noteId = note.noteId,
                        content = note.content,
                        delayHours = note.delayHours,
                    )
                    runCatching { GravityWellWidgets.refreshQuickNoteWidgets(context) }
                    true
                }
                ACTION_SNOOZE_1H -> {
                    val note = cacheStore.getQuickNote(noteId) ?: return false
                    val snoozed = note.copy(
                        delayHours = 1,
                        remindAtMs = nowMs + ONE_HOUR_MS,
                        fired = false,
                    )
                    cacheStore.upsertQuickNote(snoozed)
                    GravityWellNotifications.cancelQuickNoteNotification(context, noteId)
                    QuickNoteReminderScheduler.scheduleReminder(context, snoozed)
                    runCatching { GravityWellWidgets.refreshQuickNoteWidgets(context) }
                    true
                }
                ACTION_DISMISS_NOTE -> {
                    QuickNoteReminderScheduler.cancelReminder(context, noteId)
                    GravityWellNotifications.cancelQuickNoteNotification(context, noteId)
                    cacheStore.deleteQuickNote(noteId)
                    runCatching { GravityWellWidgets.refreshQuickNoteWidgets(context) }
                    true
                }
                else -> false
            }
        }
    }
}

/**
 * Restores pending Quick Note alarms after a device reboot or app package update.
 * Never trusts intent extras; reads exclusively from local SQLite storage.
 */
class QuickNoteBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) {
            return
        }
        val appCtx = context.applicationContext
        val pendingResult = goAsync()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope.launch {
            try {
                val runtime = GravityWellRuntime.get(appCtx)
                QuickNoteReminderScheduler.rescheduleAllPending(appCtx, runtime.cacheStore)
                if (KeepalivePreferences.get(appCtx).isKeepaliveEnabled && runtime.cacheStore.getActiveHost() != null) {
                    ActionsSyncJobService.schedulePeriodicSync(appCtx)
                }
            } finally {
                pendingResult?.finish()
            }
        }
    }
}
