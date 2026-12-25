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
import us.snakepit.gravitywell.cache.CachedActionJob
import us.snakepit.gravitywell.cache.CachedActionRun
import us.snakepit.gravitywell.cache.CachedActionSummary
import us.snakepit.gravitywell.net.NetworkModule
import us.snakepit.gravitywell.ui.actions.ActionRunDto
import us.snakepit.gravitywell.ui.actions.ActionsApi
import us.snakepit.gravitywell.ui.actions.ActionsSummaryDto

data class ActionRunRowDisplay(
    val runId: String,
    val title: String,
    val summary: String,
    val badgeText: String,
    val tone: WidgetTone,
)

data class ActionsInboxDisplayState(
    val title: String,
    val subtitle: String,
    val headerTone: WidgetTone,
    val summaryPillText: String?,
    val summaryPillTone: WidgetTone,
    val rows: List<ActionRunRowDisplay>,
    val emptyTitle: String,
    val emptySubtitle: String,
    val hasHost: Boolean,
    val isRefreshing: Boolean = false,
)

object ActionsInboxWidgetExtractor {

    const val MAX_ROWS = 3

    private val ERROR_STATUSES = setOf("failed", "timed_out", "approval_timed_out")
    private val ACTIVE_STATUSES = setOf("queued", "running")
    private val ACTIVE_OR_GATE_STATUSES = setOf("queued", "running", "awaiting_approval")
    private val QUIET_STATUSES = setOf("silent", "skipped_by_gate", "skipped_gate", "skipped_quota")

    fun buildDisplayState(
        hostLabel: String?,
        runs: List<ActionRunDto>,
        enabledJobsCount: Int,
        totalJobsCount: Int,
        nowEpochMillis: Long = System.currentTimeMillis(),
        isRefreshing: Boolean = false,
        offlineNotice: Boolean = false,
        summary: ActionsSummaryDto? = null,
    ): ActionsInboxDisplayState {
        if (hostLabel.isNullOrBlank()) {
            return ActionsInboxDisplayState(
                title = "Actions Inbox",
                subtitle = "Tap to connect host",
                headerTone = WidgetTone.MUTED,
                summaryPillText = null,
                summaryPillTone = WidgetTone.MUTED,
                rows = emptyList(),
                emptyTitle = "No host connected",
                emptySubtitle = "Open Gravity Well to pair your host",
                hasHost = false,
                isRefreshing = false,
            )
        }

        val inboxRuns = runs.filter { isInboxVisibleRun(it, nowEpochMillis) }
        val unreadCount: Int
        val errorCount: Int
        val attentionCount: Int
        val activeCount: Int
        val effectiveEnabledJobs: Int
        val effectiveTotalJobs: Int
        if (summary != null) {
            if (summary.actionsEnabled) {
                unreadCount = summary.unreadInbox.coerceAtLeast(0)
                errorCount = summary.unreadErrorsCount.coerceAtLeast(0)
                attentionCount = (summary.attentionCount - summary.unreadErrorsCount).coerceAtLeast(0)
                activeCount = summary.activeRuns.coerceAtLeast(0)
            } else {
                unreadCount = 0
                errorCount = 0
                attentionCount = 0
                activeCount = 0
            }
            effectiveEnabledJobs = if (enabledJobsCount > 0 || totalJobsCount > 0) enabledJobsCount else summary.enabledJobs
            effectiveTotalJobs = if (totalJobsCount > 0) totalJobsCount else summary.totalJobs
        } else {
            val unreadRuns = inboxRuns.filter { !it.isRead }
            unreadCount = unreadRuns.size
            errorCount = inboxRuns.count { !it.isRead && isErrorRun(it) }
            attentionCount = inboxRuns.count { !it.isRead && !isErrorRun(it) && isAttentionRun(it) }
            activeCount = inboxRuns.count { it.status in ACTIVE_STATUSES }
            effectiveEnabledJobs = enabledJobsCount
            effectiveTotalJobs = totalJobsCount
        }

        val headerTone = when {
            errorCount > 0 -> WidgetTone.CRITICAL
            attentionCount > 0 -> WidgetTone.WARNING
            activeCount > 0 -> WidgetTone.CYAN
            unreadCount > 0 -> WidgetTone.CYAN
            else -> WidgetTone.HEALTHY
        }

        val (summaryPillText, summaryPillTone) = when {
            errorCount > 0 -> "$errorCount ERR" to WidgetTone.CRITICAL
            attentionCount > 0 -> "$attentionCount ATTN" to WidgetTone.WARNING
            activeCount > 0 -> "$activeCount RUN" to WidgetTone.CYAN
            unreadCount > 0 -> "$unreadCount NEW" to WidgetTone.CYAN
            else -> null to WidgetTone.MUTED
        }

        val subtitle = when {
            isRefreshing -> "$hostLabel · Refreshing..."
            offlineNotice -> "$hostLabel · Offline cache"
            errorCount > 0 -> "$hostLabel · $errorCount error · $unreadCount unread"
            attentionCount > 0 -> "$hostLabel · $attentionCount attention · $unreadCount unread"
            unreadCount > 0 -> "$hostLabel · $unreadCount unread"
            effectiveEnabledJobs > 0 -> "$hostLabel · All caught up · $effectiveEnabledJobs active jobs"
            effectiveTotalJobs > 0 -> "$hostLabel · All caught up · $effectiveTotalJobs jobs"
            else -> "$hostLabel · All caught up"
        }

        val sortedRuns = inboxRuns.sortedWith(
            compareBy<ActionRunDto> { runPriority(it) }
                .thenByDescending { WidgetFormatting.parseIsoMillisOrNull(it.startedAt) ?: 0L },
        )

        val rows = sortedRuns.take(MAX_ROWS).map { run ->
            val tone = toneForRun(run)
            val badge = badgeForRun(run, nowEpochMillis)
            val summaryText = run.errorMessage?.trim()?.takeIf { it.isNotEmpty() }
                ?: run.attentionReason?.trim()?.takeIf { it.isNotEmpty() }
                ?: run.summary.trim().takeIf { it.isNotEmpty() }
                ?: fallbackStatusSummary(run.status)
            ActionRunRowDisplay(
                runId = run.runId,
                title = run.jobName.ifBlank { "Scheduled Action" },
                summary = summaryText,
                badgeText = badge,
                tone = tone,
            )
        }

        val emptySubtitle = when {
            effectiveEnabledJobs > 0 -> "$effectiveEnabledJobs scheduled job${if (effectiveEnabledJobs == 1) "" else "s"} active"
            effectiveTotalJobs > 0 -> "$effectiveTotalJobs job${if (effectiveTotalJobs == 1) "" else "s"} paused"
            else -> "Tap to configure Proactive Actions"
        }

        return ActionsInboxDisplayState(
            title = "Actions Inbox",
            subtitle = subtitle,
            headerTone = headerTone,
            summaryPillText = summaryPillText,
            summaryPillTone = summaryPillTone,
            rows = rows,
            emptyTitle = "Inbox clear",
            emptySubtitle = emptySubtitle,
            hasHost = true,
            isRefreshing = isRefreshing,
        )
    }

    private fun isInboxVisibleRun(run: ActionRunDto, nowEpochMillis: Long): Boolean {
        if (run.isArchived) return false
        if (run.status in QUIET_STATUSES) return false
        if (run.attentionLevel == "quiet" && run.status !in ACTIVE_OR_GATE_STATUSES) return false
        val snoozedMs = WidgetFormatting.parseIsoMillisOrNull(run.snoozedUntil)
        if (snoozedMs != null && snoozedMs > nowEpochMillis) return false
        return true
    }

    private fun isErrorRun(run: ActionRunDto): Boolean =
        run.attentionLevel == "error" || run.status in ERROR_STATUSES

    private fun isAttentionRun(run: ActionRunDto): Boolean =
        run.attentionLevel == "attention" || run.status == "awaiting_approval"

    private fun runPriority(run: ActionRunDto): Int = when {
        !run.isRead && isErrorRun(run) -> 0
        !run.isRead && isAttentionRun(run) -> 1
        run.status in ACTIVE_STATUSES -> 2
        !run.isRead -> 3
        else -> 4
    }

    private fun toneForRun(run: ActionRunDto): WidgetTone = when {
        isErrorRun(run) -> WidgetTone.CRITICAL
        isAttentionRun(run) -> WidgetTone.WARNING
        run.status in ACTIVE_STATUSES -> WidgetTone.CYAN
        !run.isRead -> WidgetTone.CYAN
        else -> WidgetTone.HEALTHY
    }

    private fun badgeForRun(run: ActionRunDto, nowEpochMillis: Long): String = when {
        isErrorRun(run) -> "ERR"
        run.status == "awaiting_approval" -> "GATE"
        isAttentionRun(run) -> "ATTN"
        run.status in ACTIVE_STATUSES -> "RUN"
        !run.isRead -> "NEW"
        else -> WidgetFormatting.formatCompactAge(run.startedAt, nowEpochMillis)
    }

    private fun fallbackStatusSummary(status: String): String = when (status) {
        "queued" -> "Queued to run"
        "running" -> "Running now..."
        "awaiting_approval" -> "Awaiting approval"
        "failed" -> "Run failed"
        "timed_out" -> "Run timed out"
        "approval_timed_out" -> "Approval timed out"
        "skipped_gate" -> "Skipped by pre-flight gate"
        "skipped_quota" -> "Deferred by quota guardrail"
        else -> "Completed"
    }
}

object ActionsInboxWidgetUpdater {

    const val ACTION_REFRESH_ACTIONS = "us.snakepit.gravitywell.widget.ACTION_REFRESH_ACTIONS"

    private const val REQ_OPEN_ACTIONS = 4501
    private const val REQ_REFRESH = 4502
    private const val REQ_ROW_BASE = 4510
    private const val NETWORK_TIMEOUT_MS = 12_000L

    fun renderFromCache(
        context: Context,
        isRefreshing: Boolean = false,
        offlineNotice: Boolean = false,
    ) {
        val appCtx = context.applicationContext
        val manager = AppWidgetManager.getInstance(appCtx) ?: return
        val ids = manager.getAppWidgetIds(ComponentName(appCtx, ActionsInboxWidgetProvider::class.java))
        if (ids.isEmpty()) return

        val runtime = runCatching { GravityWellRuntime.get(appCtx) }.getOrNull()
        val host = runtime?.let { runCatching { it.cacheStore.getActiveHost() }.getOrNull() }
        val json = NetworkModule.defaultJson

        val runs = if (runtime != null && host != null) {
            runCatching {
                runtime.cacheStore.listActionRuns(host.hostId, limit = 50).mapNotNull { row ->
                    runCatching { json.decodeFromString<ActionRunDto>(row.payloadJson) }.getOrNull()
                }
            }.getOrDefault(emptyList())
        } else {
            emptyList()
        }

        val jobs = if (runtime != null && host != null) {
            runCatching { runtime.cacheStore.listActionJobs(host.hostId) }.getOrDefault(emptyList())
        } else {
            emptyList()
        }

        val summary = if (runtime != null && host != null) {
            runCatching {
                runtime.cacheStore.getActionSummary(host.hostId)?.let { row ->
                    json.decodeFromString<ActionsSummaryDto>(row.payloadJson)
                }
            }.getOrNull()
        } else {
            null
        }

        val state = ActionsInboxWidgetExtractor.buildDisplayState(
            hostLabel = host?.label,
            runs = runs,
            enabledJobsCount = jobs.count { it.enabled },
            totalJobsCount = jobs.size,
            nowEpochMillis = System.currentTimeMillis(),
            isRefreshing = isRefreshing,
            offlineNotice = offlineNotice,
            summary = summary,
        )
        manager.updateAppWidget(ids, buildRemoteViews(appCtx, state))
    }

    suspend fun refreshFromNetworkAndRender(context: Context) {
        val appCtx = context.applicationContext
        val runtime = runCatching { GravityWellRuntime.get(appCtx) }.getOrNull() ?: return
        val activeHost = runCatching { runtime.cacheStore.getActiveHost() }.getOrNull()
        if (activeHost == null) {
            renderFromCache(appCtx, isRefreshing = false, offlineNotice = false)
            return
        }

        val parsedBaseUrl = activeHost.baseUrl.toHttpUrlOrNull()
        val token = runCatching { runtime.tokenVault.getToken(activeHost.hostId) }.getOrNull()
        if (parsedBaseUrl == null || token.isNullOrBlank()) {
            renderFromCache(appCtx, isRefreshing = false, offlineNotice = true)
            return
        }

        val json = NetworkModule.defaultJson
        val fetched = withTimeoutOrNull(NETWORK_TIMEOUT_MS) {
            runCatching {
                val okHttp = NetworkModule.createOkHttpClient(
                    tokenProvider = { token },
                    json = json,
                )
                val api = ActionsApi.create(parsedBaseUrl, okHttp, json)
                val summaryResp = api.getSummary()
                val jobsResp = api.listJobs()
                val runsResp = if (jobsResp.actionsEnabled) {
                    api.listRuns(view = "inbox", limit = 20)
                } else {
                    null
                }
                Triple(summaryResp, jobsResp, runsResp)
            }.getOrNull()
        }

        if (fetched != null) {
            val (summaryResp, jobsResp, runsResp) = fetched
            runCatching {
                runtime.cacheStore.saveActionSummary(
                    CachedActionSummary(
                        hostId = activeHost.hostId,
                        payloadJson = json.encodeToString(summaryResp),
                        fetchedAt = Instant.now().toString(),
                    ),
                )
                runtime.cacheStore.replaceActionJobs(
                    activeHost.hostId,
                    jobsResp.items.map { job ->
                        CachedActionJob(
                            hostId = activeHost.hostId,
                            jobId = job.jobId,
                            name = job.name,
                            enabled = job.enabled,
                            triggerType = job.triggerType,
                            payloadJson = json.encodeToString(job),
                            updatedAt = job.updatedAt,
                        )
                    },
                )
                if (runsResp != null) {
                    val cachedRuns = runsResp.items.map { run ->
                        val existing = runtime.cacheStore.getActionRun(activeHost.hostId, run.runId)
                        val existingDto = existing?.let {
                            runCatching { json.decodeFromString<ActionRunDto>(it.payloadJson) }.getOrNull()
                        }
                        val merged = if (run.reportMarkdown.isBlank() && existingDto != null && existingDto.reportMarkdown.isNotBlank()) {
                            run.copy(
                                reportMarkdown = existingDto.reportMarkdown,
                                diffVsPrevious = run.diffVsPrevious ?: existingDto.diffVsPrevious,
                            )
                        } else {
                            run
                        }
                        CachedActionRun(
                            hostId = activeHost.hostId,
                            runId = merged.runId,
                            jobId = merged.jobId,
                            jobName = merged.jobName,
                            status = merged.status,
                            attentionLevel = merged.attentionLevel,
                            isRead = merged.isRead,
                            isStarred = merged.isStarred,
                            isArchived = merged.isArchived,
                            payloadJson = json.encodeToString(merged),
                            startedAt = merged.startedAt,
                        )
                    }
                    runtime.cacheStore.replaceActionRuns(activeHost.hostId, cachedRuns)
                }
            }
            renderFromCache(appCtx, isRefreshing = false, offlineNotice = false)
            QuickLaunchWidgetUpdater.renderFromCache(appCtx)
        } else {
            renderFromCache(appCtx, isRefreshing = false, offlineNotice = true)
        }
    }

    internal fun buildRemoteViews(
        context: Context,
        state: ActionsInboxDisplayState,
    ): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_actions_inbox)

        views.setImageViewResource(R.id.ai_header_dot, WidgetFormatting.dotDrawableFor(state.headerTone))
        views.setTextViewText(R.id.ai_title, state.title)
        views.setTextViewText(R.id.ai_subtitle, state.subtitle)

        if (state.summaryPillText != null) {
            views.setViewVisibility(R.id.ai_summary_pill, View.VISIBLE)
            WidgetFormatting.applyPillStyle(
                context,
                views,
                R.id.ai_summary_pill,
                state.summaryPillText,
                state.summaryPillTone,
            )
        } else {
            views.setViewVisibility(R.id.ai_summary_pill, View.GONE)
        }

        // Header tap -> Actions tab
        val openActionsIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(MainActivity.EXTRA_DESTINATION, MainActivity.DESTINATION_ACTIONS)
        }
        val openActionsPending = PendingIntent.getActivity(
            context,
            REQ_OPEN_ACTIONS,
            openActionsIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        views.setOnClickPendingIntent(R.id.ai_header_open, openActionsPending)
        views.setOnClickPendingIntent(R.id.ai_summary_pill, openActionsPending)

        // Refresh button -> broadcast refresh
        val refreshIntent = Intent(context, ActionsInboxWidgetProvider::class.java).apply {
            action = ACTION_REFRESH_ACTIONS
        }
        views.setOnClickPendingIntent(
            R.id.ai_refresh_btn,
            PendingIntent.getBroadcast(
                context,
                REQ_REFRESH,
                refreshIntent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            ),
        )

        if (state.rows.isEmpty()) {
            views.setViewVisibility(R.id.ai_empty_container, View.VISIBLE)
            views.setViewVisibility(R.id.ai_rows_container, View.GONE)
            views.setTextViewText(R.id.ai_empty_title, state.emptyTitle)
            views.setTextViewText(R.id.ai_empty_subtitle, state.emptySubtitle)
            views.setOnClickPendingIntent(R.id.ai_empty_container, openActionsPending)
        } else {
            views.setViewVisibility(R.id.ai_empty_container, View.GONE)
            views.setViewVisibility(R.id.ai_rows_container, View.VISIBLE)

            val rowSlots = listOf(
                RowSlot(R.id.ai_row_1, R.id.ai_row_1_dot, R.id.ai_row_1_title, R.id.ai_row_1_summary, R.id.ai_row_1_badge),
                RowSlot(R.id.ai_row_2, R.id.ai_row_2_dot, R.id.ai_row_2_title, R.id.ai_row_2_summary, R.id.ai_row_2_badge),
                RowSlot(R.id.ai_row_3, R.id.ai_row_3_dot, R.id.ai_row_3_title, R.id.ai_row_3_summary, R.id.ai_row_3_badge),
            )

            rowSlots.forEachIndexed { idx, slot ->
                val row = state.rows.getOrNull(idx)
                if (row == null) {
                    views.setViewVisibility(slot.containerId, View.GONE)
                } else {
                    views.setViewVisibility(slot.containerId, View.VISIBLE)
                    views.setImageViewResource(slot.dotId, WidgetFormatting.dotDrawableFor(row.tone))
                    views.setTextViewText(slot.titleId, row.title)
                    views.setTextViewText(slot.summaryId, row.summary)
                    WidgetFormatting.applyPillStyle(context, views, slot.badgeId, row.badgeText, row.tone)

                    val openRunIntent = Intent(context, MainActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                        putExtra(MainActivity.EXTRA_DESTINATION, MainActivity.DESTINATION_ACTIONS)
                        putExtra(MainActivity.EXTRA_ACTION_RUN_ID, row.runId)
                    }
                    views.setOnClickPendingIntent(
                        slot.containerId,
                        PendingIntent.getActivity(
                            context,
                            REQ_ROW_BASE + idx,
                            openRunIntent,
                            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                        ),
                    )
                }
            }
        }

        return views
    }

    private data class RowSlot(
        val containerId: Int,
        val dotId: Int,
        val titleId: Int,
        val summaryId: Int,
        val badgeId: Int,
    )
}

class ActionsInboxWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        val appCtx = context.applicationContext
        ActionsInboxWidgetUpdater.renderFromCache(appCtx)
        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                ActionsInboxWidgetUpdater.refreshFromNetworkAndRender(appCtx)
            } finally {
                pendingResult.finish()
            }
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == ActionsInboxWidgetUpdater.ACTION_REFRESH_ACTIONS) {
            val appCtx = context.applicationContext
            ActionsInboxWidgetUpdater.renderFromCache(appCtx, isRefreshing = true)
            val pendingResult = goAsync()
            CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                try {
                    ActionsInboxWidgetUpdater.refreshFromNetworkAndRender(appCtx)
                } finally {
                    pendingResult.finish()
                }
            }
            return
        }
        super.onReceive(context, intent)
    }
}
