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
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import us.snakepit.gravitywell.GravityWellRuntime
import us.snakepit.gravitywell.MainActivity
import us.snakepit.gravitywell.R
import us.snakepit.gravitywell.cache.CachedSession
import us.snakepit.gravitywell.net.NetworkModule

data class SessionRowDisplay(
    val hostId: String,
    val sessionId: String,
    val title: String,
    val meta: String,
    val badgeText: String,
    val tone: WidgetTone,
)

data class LiveSessionsDisplayState(
    val title: String,
    val subtitle: String,
    val headerTone: WidgetTone,
    val rows: List<SessionRowDisplay>,
    val emptyTitle: String,
    val emptySubtitle: String,
    val hasHost: Boolean,
    val isRefreshing: Boolean = false,
)

object LiveSessionsWidgetExtractor {

    const val MAX_ROWS = 3

    fun buildDisplayState(
        hostId: String?,
        hostLabel: String?,
        sessions: List<CachedSession>,
        nowEpochMillis: Long = System.currentTimeMillis(),
        isRefreshing: Boolean = false,
        offlineNotice: Boolean = false,
    ): LiveSessionsDisplayState {
        if (hostId.isNullOrBlank() || hostLabel.isNullOrBlank()) {
            return LiveSessionsDisplayState(
                title = "Live Sessions",
                subtitle = "Tap to connect host",
                headerTone = WidgetTone.MUTED,
                rows = emptyList(),
                emptyTitle = "No host connected",
                emptySubtitle = "Open Gravity Well to pair your host",
                hasHost = false,
                isRefreshing = false,
            )
        }

        val visible = sessions.filter { !it.isArchived }
        val sorted = visible.sortedWith(
            compareBy<CachedSession> { priorityBucket(it) }
                .thenByDescending { it.isPinned }
                .thenByDescending { WidgetFormatting.parseIsoMillisOrNull(it.updatedAt) ?: 0L },
        )

        val liveList = visible.filter { it.isLive }
        val gateCount = liveList.count { it.status == "awaiting_approval" || it.status == "awaiting_question" }
        val runningCount = liveList.count { it.status == "running" || it.status == "starting" }
        val errorCount = liveList.count { it.status == "error" }

        val headerTone = when {
            gateCount > 0 -> WidgetTone.WARNING
            errorCount > 0 -> WidgetTone.CRITICAL
            runningCount > 0 -> WidgetTone.CYAN
            liveList.isNotEmpty() -> WidgetTone.HEALTHY
            else -> WidgetTone.MUTED
        }

        val subtitle = when {
            isRefreshing -> "$hostLabel · Refreshing..."
            offlineNotice -> "$hostLabel · Offline cache"
            gateCount > 0 -> "$hostLabel · ${liveList.size} active · $gateCount gate"
            runningCount > 0 -> "$hostLabel · $runningCount running · ${liveList.size} active"
            liveList.isNotEmpty() -> "$hostLabel · ${liveList.size} active"
            visible.isNotEmpty() -> "$hostLabel · ${visible.size} recent"
            else -> "$hostLabel · No sessions yet"
        }

        val rows = sorted.take(MAX_ROWS).map { sess ->
            val tone = toneForSession(sess)
            val badge = badgeForSession(sess, nowEpochMillis)
            val cwdBase = WidgetFormatting.formatCwdBasename(sess.cwd)
            val rel = WidgetFormatting.formatRelativeAge(sess.updatedAt, nowEpochMillis)
            val meta = buildString {
                if (sess.isPinned) append("Pinned · ")
                append(cwdBase)
                if (rel != null) {
                    append(" · ")
                    append(rel)
                }
            }
            SessionRowDisplay(
                hostId = sess.hostId.ifBlank { hostId },
                sessionId = sess.sessionId,
                title = sess.title.ifBlank { "Untitled session" },
                meta = meta,
                badgeText = badge,
                tone = tone,
            )
        }

        return LiveSessionsDisplayState(
            title = "Live Sessions",
            subtitle = subtitle,
            headerTone = headerTone,
            rows = rows,
            emptyTitle = "No active sessions",
            emptySubtitle = "Tap + to start a new chat",
            hasHost = true,
            isRefreshing = isRefreshing,
        )
    }

    private fun priorityBucket(sess: CachedSession): Int = when {
        sess.isLive && (sess.status == "awaiting_approval" || sess.status == "awaiting_question") -> 0
        sess.isLive && (sess.status == "running" || sess.status == "starting") -> 1
        sess.isLive && sess.status == "error" -> 2
        sess.isLive -> 3
        sess.isPinned -> 4
        else -> 5
    }

    private fun toneForSession(sess: CachedSession): WidgetTone = when {
        sess.isLive && (sess.status == "awaiting_approval" || sess.status == "awaiting_question") -> WidgetTone.WARNING
        sess.isLive && (sess.status == "running" || sess.status == "starting") -> WidgetTone.CYAN
        sess.isLive && sess.status == "error" -> WidgetTone.CRITICAL
        sess.isLive -> WidgetTone.HEALTHY
        else -> WidgetTone.MUTED
    }

    private fun badgeForSession(sess: CachedSession, nowEpochMillis: Long): String = when {
        sess.isLive && (sess.status == "awaiting_approval" || sess.status == "awaiting_question") -> "GATE"
        sess.isLive && (sess.status == "running" || sess.status == "starting") -> "RUN"
        sess.isLive && sess.status == "error" -> "ERR"
        sess.isLive -> "IDLE"
        else -> WidgetFormatting.formatCompactAge(sess.updatedAt, nowEpochMillis)
    }
}

object LiveSessionsWidgetUpdater {

    const val ACTION_REFRESH_SESSIONS = "us.snakepit.gravitywell.widget.ACTION_REFRESH_SESSIONS"

    private const val REQ_OPEN_CHATS = 4401
    private const val REQ_NEW_CHAT = 4402
    private const val REQ_REFRESH = 4403
    private const val REQ_ROW_BASE = 4410
    private const val NETWORK_TIMEOUT_MS = 12_000L

    fun renderFromCache(
        context: Context,
        isRefreshing: Boolean = false,
        offlineNotice: Boolean = false,
    ) {
        val appCtx = context.applicationContext
        val manager = AppWidgetManager.getInstance(appCtx) ?: return
        val ids = manager.getAppWidgetIds(ComponentName(appCtx, LiveSessionsWidgetProvider::class.java))
        if (ids.isEmpty()) return

        val runtime = runCatching { GravityWellRuntime.get(appCtx) }.getOrNull()
        val host = runtime?.let { runCatching { it.cacheStore.getActiveHost() }.getOrNull() }
        val sessions = if (runtime != null && host != null) {
            runCatching { runtime.cacheStore.listSessions(host.hostId) }.getOrDefault(emptyList())
        } else {
            emptyList()
        }

        val state = LiveSessionsWidgetExtractor.buildDisplayState(
            hostId = host?.hostId,
            hostLabel = host?.label,
            sessions = sessions,
            nowEpochMillis = System.currentTimeMillis(),
            isRefreshing = isRefreshing,
            offlineNotice = offlineNotice,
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
        val response = withTimeoutOrNull(NETWORK_TIMEOUT_MS) {
            runCatching {
                val okHttp = NetworkModule.createOkHttpClient(
                    tokenProvider = { token },
                    json = json,
                )
                val api = NetworkModule.createGatewayApi(parsedBaseUrl, okHttp, json)
                api.listSessions(status = "all", limit = 20)
            }.getOrNull()
        }

        if (response != null) {
            runCatching {
                val liveIds = response.items.filter { it.isLive }.map { it.sessionId }.toSet()
                runtime.cacheStore.reconcileLiveSessions(activeHost.hostId, liveIds)
                for (item in response.items) {
                    val existing = runtime.cacheStore.getSession(activeHost.hostId, item.sessionId)
                    runtime.cacheStore.upsertSession(
                        CachedSession(
                            hostId = activeHost.hostId,
                            sessionId = item.sessionId,
                            title = item.title,
                            titleSource = existing?.titleSource ?: "acp",
                            preview = item.preview.ifBlank { existing?.preview.orEmpty() },
                            cwd = item.cwd,
                            addDirsJson = existing?.addDirsJson ?: "[]",
                            status = item.status,
                            isLive = item.isLive,
                            isPinned = item.pinned,
                            pinnedAt = item.pinnedAt,
                            isArchived = item.archived,
                            modelId = item.modelId ?: existing?.modelId,
                            thoughtLevel = item.thoughtLevel ?: existing?.thoughtLevel,
                            modeId = item.modeId ?: existing?.modeId,
                            configJson = existing?.configJson ?: "[]",
                            commandsJson = existing?.commandsJson ?: "[]",
                            usedTokens = existing?.usedTokens ?: 0L,
                            contextSize = existing?.contextSize ?: 0L,
                            lastCursor = existing?.lastCursor ?: 0L,
                            lastSeq = existing?.lastSeq ?: 0L,
                            updatedAt = item.updatedAt.ifBlank { Instant.now().toString() },
                        ),
                    )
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
        state: LiveSessionsDisplayState,
    ): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_live_sessions)

        views.setImageViewResource(R.id.ls_header_dot, WidgetFormatting.dotDrawableFor(state.headerTone))
        views.setTextViewText(R.id.ls_title, state.title)
        views.setTextViewText(R.id.ls_subtitle, state.subtitle)

        // Header tap -> Chats list
        val openChatsIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(MainActivity.EXTRA_DESTINATION, MainActivity.DESTINATION_CHATS)
        }
        val openChatsPending = PendingIntent.getActivity(
            context,
            REQ_OPEN_CHATS,
            openChatsIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        views.setOnClickPendingIntent(R.id.ls_header_open, openChatsPending)

        // + button -> New Chat
        val newChatIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(MainActivity.EXTRA_DESTINATION, MainActivity.DESTINATION_CHATS)
            if (state.hasHost) {
                putExtra(MainActivity.EXTRA_LAUNCH_ACTION, MainActivity.LAUNCH_ACTION_NEW_CHAT)
            }
        }
        val newChatPending = PendingIntent.getActivity(
            context,
            REQ_NEW_CHAT,
            newChatIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        views.setOnClickPendingIntent(R.id.ls_new_chat_btn, newChatPending)

        // Refresh button -> broadcast refresh
        val refreshIntent = Intent(context, LiveSessionsWidgetProvider::class.java).apply {
            action = ACTION_REFRESH_SESSIONS
        }
        views.setOnClickPendingIntent(
            R.id.ls_refresh_btn,
            PendingIntent.getBroadcast(
                context,
                REQ_REFRESH,
                refreshIntent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            ),
        )

        if (state.rows.isEmpty()) {
            views.setViewVisibility(R.id.ls_empty_container, View.VISIBLE)
            views.setViewVisibility(R.id.ls_rows_container, View.GONE)
            views.setTextViewText(R.id.ls_empty_title, state.emptyTitle)
            views.setTextViewText(R.id.ls_empty_subtitle, state.emptySubtitle)
            views.setOnClickPendingIntent(R.id.ls_empty_container, newChatPending)
        } else {
            views.setViewVisibility(R.id.ls_empty_container, View.GONE)
            views.setViewVisibility(R.id.ls_rows_container, View.VISIBLE)

            val rowSlots = listOf(
                RowSlot(R.id.ls_row_1, R.id.ls_row_1_dot, R.id.ls_row_1_title, R.id.ls_row_1_meta, R.id.ls_row_1_badge),
                RowSlot(R.id.ls_row_2, R.id.ls_row_2_dot, R.id.ls_row_2_title, R.id.ls_row_2_meta, R.id.ls_row_2_badge),
                RowSlot(R.id.ls_row_3, R.id.ls_row_3_dot, R.id.ls_row_3_title, R.id.ls_row_3_meta, R.id.ls_row_3_badge),
            )

            rowSlots.forEachIndexed { idx, slot ->
                val row = state.rows.getOrNull(idx)
                if (row == null) {
                    views.setViewVisibility(slot.containerId, View.GONE)
                } else {
                    views.setViewVisibility(slot.containerId, View.VISIBLE)
                    views.setImageViewResource(slot.dotId, WidgetFormatting.dotDrawableFor(row.tone))
                    views.setTextViewText(slot.titleId, row.title)
                    views.setTextViewText(slot.metaId, row.meta)
                    WidgetFormatting.applyPillStyle(context, views, slot.badgeId, row.badgeText, row.tone)

                    val openSessionIntent = Intent(context, MainActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                        putExtra(MainActivity.EXTRA_HOST_ID, row.hostId)
                        putExtra(MainActivity.EXTRA_SESSION_ID, row.sessionId)
                    }
                    views.setOnClickPendingIntent(
                        slot.containerId,
                        PendingIntent.getActivity(
                            context,
                            REQ_ROW_BASE + idx,
                            openSessionIntent,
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
        val metaId: Int,
        val badgeId: Int,
    )
}

class LiveSessionsWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        val appCtx = context.applicationContext
        LiveSessionsWidgetUpdater.renderFromCache(appCtx)
        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                LiveSessionsWidgetUpdater.refreshFromNetworkAndRender(appCtx)
            } finally {
                pendingResult.finish()
            }
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == LiveSessionsWidgetUpdater.ACTION_REFRESH_SESSIONS) {
            val appCtx = context.applicationContext
            LiveSessionsWidgetUpdater.renderFromCache(appCtx, isRefreshing = true)
            val pendingResult = goAsync()
            CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                try {
                    LiveSessionsWidgetUpdater.refreshFromNetworkAndRender(appCtx)
                } finally {
                    pendingResult.finish()
                }
            }
            return
        }
        super.onReceive(context, intent)
    }
}
