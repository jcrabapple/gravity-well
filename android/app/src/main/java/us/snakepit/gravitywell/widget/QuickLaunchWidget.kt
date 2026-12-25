package us.snakepit.gravitywell.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.encodeToString
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import us.snakepit.gravitywell.GravityWellRuntime
import us.snakepit.gravitywell.MainActivity
import us.snakepit.gravitywell.R
import us.snakepit.gravitywell.cache.CachedActionRun
import us.snakepit.gravitywell.cache.CachedActionSummary
import us.snakepit.gravitywell.cache.CachedQuickNote
import us.snakepit.gravitywell.cache.CachedSession
import us.snakepit.gravitywell.net.NetworkModule
import us.snakepit.gravitywell.ui.actions.ActionsApi
import us.snakepit.gravitywell.ui.actions.ActionsSummaryDto

data class QuickLaunchDisplayState(
    val title: String,
    val subtitle: String,
    val statusTone: WidgetTone,
    val pendingNotesCount: Int,
    val actionsBadgeCount: Int,
    val actionsBadgeTone: WidgetTone,
    val hasHost: Boolean,
)

object QuickLaunchWidgetExtractor {

    fun buildDisplayState(
        hostLabel: String?,
        sessions: List<CachedSession>,
        actionRuns: List<CachedActionRun>,
        quickNotes: List<CachedQuickNote>,
        actionSummary: ActionsSummaryDto? = null,
    ): QuickLaunchDisplayState {
        val pendingNotes = quickNotes.count { !it.fired }
        if (hostLabel.isNullOrBlank()) {
            return QuickLaunchDisplayState(
                title = "Gravity Well",
                subtitle = "Tap to connect host",
                statusTone = WidgetTone.MUTED,
                pendingNotesCount = pendingNotes,
                actionsBadgeCount = 0,
                actionsBadgeTone = WidgetTone.CYAN,
                hasHost = false,
            )
        }

        val liveSessions = sessions.filter { it.isLive && !it.isArchived }
        val gateCount = liveSessions.count { it.status == "awaiting_approval" || it.status == "awaiting_question" }
        val runningCount = liveSessions.count { it.status == "running" || it.status == "starting" }
        val errorSessions = liveSessions.count { it.status == "error" }

        val (actionsBadgeCount, actionsBadgeTone) = if (actionSummary != null) {
            if (!actionSummary.actionsEnabled) {
                0 to WidgetTone.CYAN
            } else {
                val count = actionSummary.unreadInbox.coerceAtLeast(0)
                val tone = when {
                    actionSummary.unreadErrorsCount > 0 -> WidgetTone.CRITICAL
                    actionSummary.attentionCount > 0 || actionSummary.awaitingApproval > 0 -> WidgetTone.WARNING
                    else -> WidgetTone.CYAN
                }
                count to tone
            }
        } else {
            val inboxRuns = actionRuns.filter { isInboxVisibleRun(it) }
            val unreadRuns = inboxRuns.filter { !it.isRead }
            val errorRunsCount = unreadRuns.count {
                it.attentionLevel == "error" || it.status in ERROR_ACTION_STATUSES
            }
            val attentionRunsCount = unreadRuns.count {
                it.attentionLevel == "attention" || it.status == "awaiting_approval"
            }
            val tone = when {
                errorRunsCount > 0 -> WidgetTone.CRITICAL
                attentionRunsCount > 0 -> WidgetTone.WARNING
                else -> WidgetTone.CYAN
            }
            unreadRuns.size to tone
        }

        val statusTone = when {
            gateCount > 0 -> WidgetTone.WARNING
            errorSessions > 0 -> WidgetTone.CRITICAL
            runningCount > 0 -> WidgetTone.CYAN
            liveSessions.isNotEmpty() -> WidgetTone.HEALTHY
            else -> WidgetTone.CYAN
        }

        val subtitle = when {
            gateCount > 0 -> "$hostLabel · $gateCount awaiting approval"
            runningCount > 0 -> "$hostLabel · $runningCount running"
            liveSessions.isNotEmpty() -> "$hostLabel · ${liveSessions.size} active"
            else -> "$hostLabel · Ready"
        }

        return QuickLaunchDisplayState(
            title = "New chat",
            subtitle = subtitle,
            statusTone = statusTone,
            pendingNotesCount = pendingNotes,
            actionsBadgeCount = actionsBadgeCount,
            actionsBadgeTone = actionsBadgeTone,
            hasHost = true,
        )
    }

    private fun isInboxVisibleRun(run: CachedActionRun): Boolean {
        if (run.isArchived) return false
        if (run.status in QUIET_ACTION_STATUSES) return false
        if (run.attentionLevel == "quiet" && run.status !in ACTIVE_OR_GATE_ACTION_STATUSES) return false
        return true
    }

    private val ERROR_ACTION_STATUSES = setOf("failed", "timed_out", "approval_timed_out")
    private val ACTIVE_OR_GATE_ACTION_STATUSES = setOf("queued", "running", "awaiting_approval")
    private val QUIET_ACTION_STATUSES = setOf("silent", "skipped_by_gate", "skipped_gate", "skipped_quota")
}

object QuickLaunchWidgetUpdater {

    private const val REQ_NEW_CHAT = 4301
    private const val REQ_QUICK_NOTE = 4302
    private const val REQ_ACTIONS = 4303
    private const val REQ_STATUS = 4304
    private const val NETWORK_TIMEOUT_MS = 10_000L

    fun renderFromCache(context: Context) {
        val appCtx = context.applicationContext
        val manager = AppWidgetManager.getInstance(appCtx) ?: return
        val ids = manager.getAppWidgetIds(ComponentName(appCtx, QuickLaunchWidgetProvider::class.java))
        if (ids.isEmpty()) return

        val runtime = runCatching { GravityWellRuntime.get(appCtx) }.getOrNull()
        val host = runtime?.let { runCatching { it.cacheStore.getActiveHost() }.getOrNull() }
        val json = NetworkModule.defaultJson
        val sessions = if (runtime != null && host != null) {
            runCatching { runtime.cacheStore.listSessions(host.hostId) }.getOrDefault(emptyList())
        } else {
            emptyList()
        }
        val runs = if (runtime != null && host != null) {
            runCatching { runtime.cacheStore.listActionRuns(host.hostId, limit = 50) }.getOrDefault(emptyList())
        } else {
            emptyList()
        }
        val actionSummary = if (runtime != null && host != null) {
            runCatching {
                runtime.cacheStore.getActionSummary(host.hostId)?.let { row ->
                    json.decodeFromString<ActionsSummaryDto>(row.payloadJson)
                }
            }.getOrNull()
        } else {
            null
        }
        val notes = runtime?.let {
            runCatching { it.cacheStore.listQuickNotes(includeFired = false) }.getOrDefault(emptyList())
        }.orEmpty()

        val state = QuickLaunchWidgetExtractor.buildDisplayState(
            hostLabel = host?.label,
            sessions = sessions,
            actionRuns = runs,
            quickNotes = notes,
            actionSummary = actionSummary,
        )
        manager.updateAppWidget(ids, buildRemoteViews(appCtx, state))
    }

    suspend fun refreshFromNetworkAndRender(context: Context) {
        val appCtx = context.applicationContext
        val runtime = runCatching { GravityWellRuntime.get(appCtx) }.getOrNull() ?: return
        val host = runCatching { runtime.cacheStore.getActiveHost() }.getOrNull() ?: return
        val baseUrl = host.baseUrl.toHttpUrlOrNull() ?: return
        val token = runCatching { runtime.tokenVault.getToken(host.hostId) }.getOrNull()
        if (token.isNullOrBlank()) return

        val json = NetworkModule.defaultJson
        val summary = withTimeoutOrNull(NETWORK_TIMEOUT_MS) {
            runCatching {
                val okHttp = NetworkModule.createOkHttpClient(tokenProvider = { token }, json = json)
                ActionsApi.create(baseUrl, okHttp, json).getSummary()
            }.getOrNull()
        } ?: return

        runCatching {
            runtime.cacheStore.saveActionSummary(
                CachedActionSummary(
                    hostId = host.hostId,
                    payloadJson = json.encodeToString(summary),
                    fetchedAt = Instant.now().toString(),
                ),
            )
        }
        GravityWellWidgets.refreshActionWidgets(appCtx)
    }

    internal fun buildRemoteViews(
        context: Context,
        state: QuickLaunchDisplayState,
    ): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_quick_launch)

        views.setImageViewResource(R.id.ql_status_dot, WidgetFormatting.dotDrawableFor(state.statusTone))
        views.setTextViewText(R.id.ql_primary_title, state.title)
        views.setTextViewText(R.id.ql_primary_subtitle, state.subtitle)

        if (state.pendingNotesCount > 0) {
            views.setViewVisibility(R.id.ql_notes_badge, View.VISIBLE)
            val label = if (state.pendingNotesCount > 9) "9+" else state.pendingNotesCount.toString()
            WidgetFormatting.applyPillStyle(context, views, R.id.ql_notes_badge, label, WidgetTone.WARNING)
        } else {
            views.setViewVisibility(R.id.ql_notes_badge, View.GONE)
        }

        if (state.actionsBadgeCount > 0) {
            views.setViewVisibility(R.id.ql_actions_badge, View.VISIBLE)
            val label = if (state.actionsBadgeCount > 9) "9+" else state.actionsBadgeCount.toString()
            WidgetFormatting.applyPillStyle(context, views, R.id.ql_actions_badge, label, state.actionsBadgeTone)
        } else {
            views.setViewVisibility(R.id.ql_actions_badge, View.GONE)
        }

        // Main bar -> New Chat (or open app if no host yet)
        val newChatIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(MainActivity.EXTRA_DESTINATION, MainActivity.DESTINATION_CHATS)
            if (state.hasHost) {
                putExtra(MainActivity.EXTRA_LAUNCH_ACTION, MainActivity.LAUNCH_ACTION_NEW_CHAT)
            }
        }
        views.setOnClickPendingIntent(
            R.id.ql_new_chat_btn,
            PendingIntent.getActivity(
                context,
                REQ_NEW_CHAT,
                newChatIntent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            ),
        )

        // Quick Note button -> open Quick Note capture dialog
        val quickNoteIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(MainActivity.EXTRA_DESTINATION, MainActivity.DESTINATION_CHATS)
            putExtra(MainActivity.EXTRA_LAUNCH_ACTION, MainActivity.LAUNCH_ACTION_QUICK_NOTE)
        }
        views.setOnClickPendingIntent(
            R.id.ql_quick_note_btn,
            PendingIntent.getActivity(
                context,
                REQ_QUICK_NOTE,
                quickNoteIntent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            ),
        )

        // Actions button -> open Actions Inbox
        val actionsIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(MainActivity.EXTRA_DESTINATION, MainActivity.DESTINATION_ACTIONS)
        }
        views.setOnClickPendingIntent(
            R.id.ql_actions_btn,
            PendingIntent.getActivity(
                context,
                REQ_ACTIONS,
                actionsIntent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            ),
        )

        // Status button -> open Status (Observatory)
        val statusIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(MainActivity.EXTRA_DESTINATION, MainActivity.DESTINATION_STATUS)
        }
        views.setOnClickPendingIntent(
            R.id.ql_status_btn,
            PendingIntent.getActivity(
                context,
                REQ_STATUS,
                statusIntent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            ),
        )

        return views
    }
}

class QuickLaunchWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        val appCtx = context.applicationContext
        QuickLaunchWidgetUpdater.renderFromCache(appCtx)
        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                QuickLaunchWidgetUpdater.refreshFromNetworkAndRender(appCtx)
            } finally {
                pendingResult.finish()
            }
        }
    }
}
