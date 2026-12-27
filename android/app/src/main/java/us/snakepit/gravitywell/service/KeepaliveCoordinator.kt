package us.snakepit.gravitywell.service

import android.content.Context
import java.time.Instant
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import us.snakepit.gravitywell.cache.CachedHost
import us.snakepit.gravitywell.cache.CachedPendingApproval
import us.snakepit.gravitywell.cache.CachedSession
import us.snakepit.gravitywell.cache.OfflineCacheStore
import us.snakepit.gravitywell.net.NetworkModule
import us.snakepit.gravitywell.net.SessionSnapshotDto
import us.snakepit.gravitywell.net.WsServerFrame
import us.snakepit.gravitywell.ui.console.parseAutoReview
import us.snakepit.gravitywell.ui.sessions.toCachedSession

enum class LiveTurnPhase {
    IDLE,
    THINKING,
    TOOL_RUNNING,
    AWAITING_GATE,
    RESPONDING,
}

data class KeepaliveWatchSnapshot(
    val hostId: String,
    val hostLabel: String,
    val attachedSessionId: String?,
    val liveSessionCount: Int,
    val awaitingGateCount: Int,
    val activePhase: LiveTurnPhase = LiveTurnPhase.IDLE,
    val activeStepLabel: String = "",
    val completedSteps: Int = 0,
    val totalSteps: Int = 0,
) {
    val hasWatchedWork: Boolean
        get() = liveSessionCount > 0 || awaitingGateCount > 0
}

/**
 * Coordinates foreground keepalive service lifecycle and background priority gate alerts
 * from live WebSocket events and SQLite cache state (SPEC.md D16).
 */
class KeepaliveCoordinator(
    private val cacheStore: OfflineCacheStore,
    private val preferences: KeepalivePreferences,
    private val isForegroundProvider: () -> Boolean = { AppForegroundTracker.isAppInForeground },
    private val serviceController: ServiceDriver = AndroidServiceDriver,
) {
    interface ServiceDriver {
        fun startOrUpdateKeepalive(context: Context, snapshot: KeepaliveWatchSnapshot)
        fun stopKeepalive(context: Context)
        fun postGateAlert(
            context: Context,
            hostId: String,
            sessionId: String,
            sessionTitle: String,
            requestId: String,
            kind: String,
            summary: String,
        )
        fun cancelGateAlert(context: Context, hostId: String, sessionId: String, requestId: String)
        fun postActionAlert(
            context: Context,
            runId: String,
            title: String,
            body: String,
            isErrorOrAttention: Boolean,
        ) {}
        fun postStallAlert(
            context: Context,
            hostId: String,
            sessionId: String,
            sessionTitle: String,
            message: String,
        ) {}
        fun cancelStallAlert(context: Context, hostId: String, sessionId: String) {}
        fun cancelAllNotifications(context: Context)
    }

    object AndroidServiceDriver : ServiceDriver {
        override fun startOrUpdateKeepalive(context: Context, snapshot: KeepaliveWatchSnapshot) {
            GravityWellKeepaliveService.startOrUpdate(context, snapshot)
        }

        override fun stopKeepalive(context: Context) {
            GravityWellKeepaliveService.stop(context)
        }

        override fun postGateAlert(
            context: Context,
            hostId: String,
            sessionId: String,
            sessionTitle: String,
            requestId: String,
            kind: String,
            summary: String,
        ) {
            GravityWellNotifications.postPriorityGateNotification(
                context = context,
                hostId = hostId,
                sessionId = sessionId,
                sessionTitle = sessionTitle,
                requestId = requestId,
                kind = kind,
                summary = summary,
            )
        }

        override fun cancelGateAlert(
            context: Context,
            hostId: String,
            sessionId: String,
            requestId: String,
        ) {
            GravityWellNotifications.cancelGateNotification(
                context = context,
                hostId = hostId,
                sessionId = sessionId,
                requestId = requestId,
            )
        }

        override fun postActionAlert(
            context: Context,
            runId: String,
            title: String,
            body: String,
            isErrorOrAttention: Boolean,
        ) {
            GravityWellNotifications.postActionNotification(
                context = context,
                runId = runId,
                title = title,
                body = body,
                isErrorOrAttention = isErrorOrAttention,
            )
            ActionsSyncJobService.markRunNotified(context, runId)
        }

        override fun postStallAlert(
            context: Context,
            hostId: String,
            sessionId: String,
            sessionTitle: String,
            message: String,
        ) {
            GravityWellNotifications.postTurnStallNotification(
                context = context,
                hostId = hostId,
                sessionId = sessionId,
                sessionTitle = sessionTitle,
                message = message,
            )
        }

        override fun cancelStallAlert(context: Context, hostId: String, sessionId: String) {
            GravityWellNotifications.cancelTurnStallNotification(context, hostId, sessionId)
        }

        override fun cancelAllNotifications(context: Context) {
            GravityWellNotifications.cancelAll(context)
        }
    }

    private data class LiveTurnProgress(
        val phase: LiveTurnPhase = LiveTurnPhase.IDLE,
        val stepLabel: String = "",
        val completedSteps: Int = 0,
        val totalSteps: Int = 0,
    )

    private val progressLock = Any()
    private val sessionProgress = LinkedHashMap<String, LiveTurnProgress>()

    private data class WatchSyncKey(
        val hostId: String,
        val attachedSessionId: String?,
        val liveSessionCount: Int,
        val awaitingGateCount: Int,
        val keepaliveEnabled: Boolean,
        val activePhase: LiveTurnPhase = LiveTurnPhase.IDLE,
        val activeStepLabel: String = "",
        val completedSteps: Int = 0,
        val totalSteps: Int = 0,
    )

    @Volatile
    private var lastSyncedKey: WatchSyncKey? = null

    fun computeWatchSnapshot(
        host: CachedHost,
        attachedSessionId: String? = null,
    ): KeepaliveWatchSnapshot {
        val liveSessions = cacheStore.listSessions(host.hostId, isLiveFilter = true)
            .filter { it.status !in NON_LIVE_SESSION_STATUSES }
        val pendingApprovalSessionIds = LinkedHashSet<String>()
        for (sess in liveSessions) {
            if (sess.status == "awaiting_approval" || sess.status == "awaiting_question") {
                pendingApprovalSessionIds += sess.sessionId
            }
            val approvals = cacheStore.listPendingApprovals(host.hostId, sess.sessionId)
            if (approvals.isNotEmpty()) {
                pendingApprovalSessionIds += sess.sessionId
            }
        }
        val focusSessionId = attachedSessionId?.takeIf { sid -> liveSessions.any { it.sessionId == sid } }
            ?: liveSessions.firstOrNull { it.status == "running" || it.status == "awaiting_approval" || it.status == "awaiting_question" }?.sessionId
            ?: liveSessions.firstOrNull()?.sessionId
        val progress = synchronized(progressLock) {
            focusSessionId?.let { sessionProgress[it] }
        } ?: LiveTurnProgress()
        val effectivePhase = when {
            pendingApprovalSessionIds.isNotEmpty() -> LiveTurnPhase.AWAITING_GATE
            else -> progress.phase
        }
        return KeepaliveWatchSnapshot(
            hostId = host.hostId,
            hostLabel = host.label,
            attachedSessionId = attachedSessionId,
            liveSessionCount = liveSessions.size,
            awaitingGateCount = pendingApprovalSessionIds.size,
            activePhase = effectivePhase,
            activeStepLabel = progress.stepLabel,
            completedSteps = progress.completedSteps,
            totalSteps = progress.totalSteps,
        )
    }

    fun syncServiceState(
        context: Context?,
        host: CachedHost?,
        attachedSessionId: String? = null,
    ) {
        val ctx = context ?: return
        if (!preferences.isKeepaliveEnabled || host == null) {
            lastSyncedKey = null
            serviceController.stopKeepalive(ctx)
            if (!preferences.isKeepaliveEnabled) {
                serviceController.cancelAllNotifications(ctx)
            }
            return
        }
        val snapshot = computeWatchSnapshot(host, attachedSessionId)
        lastSyncedKey = WatchSyncKey(
            hostId = snapshot.hostId,
            attachedSessionId = snapshot.attachedSessionId,
            liveSessionCount = snapshot.liveSessionCount,
            awaitingGateCount = snapshot.awaitingGateCount,
            keepaliveEnabled = preferences.isKeepaliveEnabled,
            activePhase = snapshot.activePhase,
            activeStepLabel = snapshot.activeStepLabel,
            completedSteps = snapshot.completedSteps,
            totalSteps = snapshot.totalSteps,
        )
        if (snapshot.hasWatchedWork) {
            serviceController.startOrUpdateKeepalive(ctx, snapshot)
        } else {
            serviceController.stopKeepalive(ctx)
        }
    }

    fun setKeepaliveEnabled(
        context: Context?,
        enabled: Boolean,
        activeHost: CachedHost?,
        attachedSessionId: String? = null,
    ) {
        preferences.setKeepaliveEnabled(enabled)
        if (!enabled && context != null) {
            serviceController.stopKeepalive(context)
            serviceController.cancelAllNotifications(context)
            return
        }
        syncServiceState(context, activeHost, attachedSessionId)
    }

    fun onWebSocketEvent(
        context: Context?,
        host: CachedHost,
        attachedSessionId: String?,
        frame: WsServerFrame.Event,
    ) {
        val sid = frame.sessionId
        when (frame.type) {
            "permission_requested" -> {
                if (!sid.isNullOrBlank()) {
                    val reqId = frame.payload["request_id"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val summary = extractPermissionSummary(frame.payload)
                    if (reqId.isNotBlank()) {
                        if (sid != attachedSessionId) {
                            cacheStore.upsertPendingApproval(
                                CachedPendingApproval(
                                    hostId = host.hostId,
                                    sessionId = sid,
                                    requestId = reqId,
                                    kind = "permission",
                                    title = summary,
                                    payloadJson = frame.payload.toString(),
                                    createdAt = frame.ts.ifBlank { Instant.now().toString() },
                                ),
                            )
                        }
                        if (context != null && preferences.isKeepaliveEnabled && !isForegroundProvider()) {
                            val sessTitle = cacheStore.getSession(host.hostId, sid)?.title ?: "Live Session"
                            serviceController.postGateAlert(
                                context = context,
                                hostId = host.hostId,
                                sessionId = sid,
                                sessionTitle = sessTitle,
                                requestId = reqId,
                                kind = "permission",
                                summary = summary,
                            )
                        }
                    }
                }
            }

            "question_requested" -> {
                if (!sid.isNullOrBlank()) {
                    val reqId = frame.payload["request_id"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val summary = extractQuestionSummary(frame.payload)
                    if (reqId.isNotBlank()) {
                        if (sid != attachedSessionId) {
                            cacheStore.upsertPendingApproval(
                                CachedPendingApproval(
                                    hostId = host.hostId,
                                    sessionId = sid,
                                    requestId = reqId,
                                    kind = "question",
                                    title = summary,
                                    payloadJson = frame.payload.toString(),
                                    createdAt = frame.ts.ifBlank { Instant.now().toString() },
                                ),
                            )
                        }
                        if (context != null && preferences.isKeepaliveEnabled && !isForegroundProvider()) {
                            val sessTitle = cacheStore.getSession(host.hostId, sid)?.title ?: "Live Session"
                            serviceController.postGateAlert(
                                context = context,
                                hostId = host.hostId,
                                sessionId = sid,
                                sessionTitle = sessTitle,
                                requestId = reqId,
                                kind = "question",
                                summary = summary,
                            )
                        }
                    }
                }
            }

            "permission_resolved", "question_resolved" -> {
                if (!sid.isNullOrBlank()) {
                    val reqId = frame.payload["request_id"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    if (reqId.isNotBlank()) {
                        cacheStore.deletePendingApproval(host.hostId, sid, reqId)
                        if (context != null) {
                            serviceController.cancelGateAlert(context, host.hostId, sid, reqId)
                        }
                    }
                }
            }

            "action_run_updated" -> {
                val shouldNotify = frame.payload["notify"]?.jsonPrimitive?.booleanOrNull == true
                if (shouldNotify && context != null && preferences.isKeepaliveEnabled && !isForegroundProvider()) {
                    val runId = frame.payload["run_id"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val jobName = frame.payload["job_name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        .ifBlank { "Assistant Action" }
                    val status = frame.payload["status"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val attention = frame.payload["attention_level"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val summary = frame.payload["error_message"]?.jsonPrimitive?.contentOrNull
                        ?.takeIf { it.isNotBlank() }
                        ?: frame.payload["summary"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val isErrorOrAttn = attention == "attention" || attention == "error" ||
                        status in setOf("failed", "timed_out", "approval_timed_out", "awaiting_approval")
                    if (runId.isNotBlank()) {
                        serviceController.postActionAlert(
                            context = context,
                            runId = runId,
                            title = if (status in setOf("failed", "timed_out", "approval_timed_out")) {
                                "Action Failed · $jobName"
                            } else {
                                jobName
                            },
                            body = summary,
                            isErrorOrAttention = isErrorOrAttn,
                        )
                    }
                }
            }

            "session_closed", "session_deleted" -> {
                if (!sid.isNullOrBlank()) {
                    val existingApprovals = cacheStore.listPendingApprovals(host.hostId, sid)
                    cacheStore.replacePendingApprovals(host.hostId, sid, emptyList())
                    if (context != null) {
                        existingApprovals.forEach { ap ->
                            serviceController.cancelGateAlert(context, host.hostId, sid, ap.requestId)
                        }
                        serviceController.cancelStallAlert(context, host.hostId, sid)
                    }
                }
            }

            "turn_stalled" -> {
                if (!sid.isNullOrBlank() && context != null && preferences.isKeepaliveEnabled && !isForegroundProvider()) {
                    val sessTitle = cacheStore.getSession(host.hostId, sid)?.title ?: "Live Session"
                    val msg = frame.payload["message"]?.jsonPrimitive?.contentOrNull?.trim()
                        ?.takeIf { it.isNotEmpty() }
                        ?: "Turn has been quiet — still running."
                    serviceController.postStallAlert(
                        context = context,
                        hostId = host.hostId,
                        sessionId = sid,
                        sessionTitle = sessTitle,
                        message = msg,
                    )
                }
            }

            "agent_thought_chunk" -> {
                if (!sid.isNullOrBlank()) {
                    if (context != null) serviceController.cancelStallAlert(context, host.hostId, sid)
                    synchronized(progressLock) {
                        val cur = sessionProgress[sid] ?: LiveTurnProgress()
                        if (cur.phase != LiveTurnPhase.THINKING) {
                            sessionProgress[sid] = cur.copy(
                                phase = LiveTurnPhase.THINKING,
                                stepLabel = cur.stepLabel.ifBlank { "Thinking" },
                            )
                        }
                    }
                }
            }

            "tool_call", "tool_call_update" -> {
                if (!sid.isNullOrBlank()) {
                    if (context != null) serviceController.cancelStallAlert(context, host.hostId, sid)
                    val title = frame.payload["title"]?.jsonPrimitive?.contentOrNull?.trim()
                        ?.takeIf { it.isNotEmpty() }
                        ?: frame.payload["kind"]?.jsonPrimitive?.contentOrNull?.trim()
                        ?: "Running tool"
                    val toolStatus = frame.payload["status"]?.jsonPrimitive?.contentOrNull?.lowercase().orEmpty()
                    synchronized(progressLock) {
                        val cur = sessionProgress[sid] ?: LiveTurnProgress()
                        val isNewCall = frame.type == "tool_call"
                        val isDone = toolStatus in setOf("completed", "done", "failed", "error")
                        val nextTotal = if (isNewCall) (cur.totalSteps + 1).coerceAtMost(20) else cur.totalSteps
                        val nextDone = if (isDone && cur.completedSteps < nextTotal) {
                            cur.completedSteps + 1
                        } else {
                            cur.completedSteps
                        }
                        sessionProgress[sid] = cur.copy(
                            phase = LiveTurnPhase.TOOL_RUNNING,
                            stepLabel = GravityWellNotifications.sanitizeSummaryText(title),
                            completedSteps = nextDone,
                            totalSteps = nextTotal,
                        )
                    }
                }
            }

            "agent_message_chunk" -> {
                if (!sid.isNullOrBlank()) {
                    if (context != null) serviceController.cancelStallAlert(context, host.hostId, sid)
                    synchronized(progressLock) {
                        val cur = sessionProgress[sid] ?: LiveTurnProgress()
                        if (cur.phase != LiveTurnPhase.RESPONDING) {
                            sessionProgress[sid] = cur.copy(
                                phase = LiveTurnPhase.RESPONDING,
                                stepLabel = "Writing reply",
                            )
                        }
                    }
                }
            }

            "turn_completed" -> {
                if (!sid.isNullOrBlank()) {
                    if (context != null) serviceController.cancelStallAlert(context, host.hostId, sid)
                    synchronized(progressLock) {
                        sessionProgress.remove(sid)
                    }
                }
            }
        }
        if (frame.type == "session_closed" || frame.type == "session_deleted") {
            if (!sid.isNullOrBlank()) {
                synchronized(progressLock) {
                    sessionProgress.remove(sid)
                }
            }
        }
        if (frame.type in LIFECYCLE_OR_GATE_EVENTS || frame.type in PROGRESS_UPDATE_EVENTS) {
            val snapshot = computeWatchSnapshot(host, attachedSessionId)
            val key = WatchSyncKey(
                hostId = snapshot.hostId,
                attachedSessionId = snapshot.attachedSessionId,
                liveSessionCount = snapshot.liveSessionCount,
                awaitingGateCount = snapshot.awaitingGateCount,
                keepaliveEnabled = preferences.isKeepaliveEnabled,
                activePhase = snapshot.activePhase,
                activeStepLabel = snapshot.activeStepLabel,
                completedSteps = snapshot.completedSteps,
                totalSteps = snapshot.totalSteps,
            )
            if (key != lastSyncedKey) {
                syncServiceState(context, host, attachedSessionId)
            }
        }
    }

    /**
     * Dismisses Android gate notifications for any previously cached approval/question requests
     * in [sessionId] that are no longer present in [liveRequestIds] (e.g. resolved on desktop/Web
     * while the phone was disconnected).
     */
    fun reconcileSessionApprovals(
        context: Context?,
        hostId: String,
        sessionId: String,
        staleRequestIds: Collection<String>,
    ) {
        if (context == null || staleRequestIds.isEmpty()) return
        for (reqId in staleRequestIds) {
            if (reqId.isNotBlank()) {
                serviceController.cancelGateAlert(context, hostId, sessionId, reqId)
            }
        }
    }

    /**
     * Reconciles cached pending approvals across all sessions on [hostId] against current session
     * statuses in SQLite (after a session list refresh / WS reconnect). If a session is no longer
     * live or no longer awaiting approval/question, clears its stale cached gates and silently
     * cancels their Android shade notifications.
     */
    fun reconcileStaleHostApprovals(
        context: Context?,
        hostId: String,
    ) {
        val sessions = cacheStore.listSessions(hostId)
        for (sess in sessions) {
            val canHoldGate = sess.isLive &&
                (sess.status == "awaiting_approval" || sess.status == "awaiting_question" || sess.status == "running")
            if (!canHoldGate) {
                val stale = cacheStore.listPendingApprovals(hostId, sess.sessionId)
                if (stale.isNotEmpty()) {
                    cacheStore.replacePendingApprovals(hostId, sess.sessionId, emptyList())
                    if (context != null) {
                        stale.forEach { ap ->
                            serviceController.cancelGateAlert(context, hostId, sess.sessionId, ap.requestId)
                        }
                    }
                }
            }
        }
    }

    internal data class BackgroundSessionTransition(
        val status: String,
        val isLive: Boolean,
        val isArchived: Boolean,
    )

    companion object {
        internal val NON_LIVE_SESSION_STATUSES = setOf("closed", "archived", "error")

        private val LIVE_STREAMING_EVENTS = setOf(
            "agent_message_chunk",
            "agent_thought_chunk",
            "user_message_chunk",
            "tool_call",
            "tool_call_update",
            "turn_completed",
            "turn_stalled",
            "usage_update",
            "available_commands_update",
            "config_option_update",
            "permission_resolved",
            "question_resolved",
            "system_notice",
        )

        private val PROGRESS_UPDATE_EVENTS = setOf(
            "tool_call",
            "tool_call_update",
            "turn_completed",
        )

        private val LIFECYCLE_OR_GATE_EVENTS = setOf(
            "session_started",
            "session_status",
            "session_info_update",
            "session_closed",
            "session_deleted",
            "permission_requested",
            "permission_resolved",
            "question_requested",
            "question_resolved",
        )

        internal fun resolveBackgroundEventSessionState(
            existing: us.snakepit.gravitywell.cache.CachedSession?,
            frame: WsServerFrame.Event,
        ): BackgroundSessionTransition {
            return when (frame.type) {
                "session_started" -> BackgroundSessionTransition(
                    status = "idle",
                    isLive = true,
                    isArchived = false,
                )
                "session_status" -> {
                    val status = frame.payload["status"]?.jsonPrimitive?.contentOrNull
                        ?: existing?.status
                        ?: "running"
                    val archived = existing?.isArchived ?: false
                    BackgroundSessionTransition(
                        status = status,
                        isLive = !archived && status !in NON_LIVE_SESSION_STATUSES,
                        isArchived = archived,
                    )
                }
                "session_closed" -> BackgroundSessionTransition(
                    status = "closed",
                    isLive = false,
                    isArchived = existing?.isArchived ?: false,
                )
                "permission_requested" -> {
                    val archived = existing?.isArchived ?: false
                    BackgroundSessionTransition(
                        status = "awaiting_approval",
                        isLive = !archived,
                        isArchived = archived,
                    )
                }
                "question_requested" -> {
                    val archived = existing?.isArchived ?: false
                    BackgroundSessionTransition(
                        status = "awaiting_question",
                        isLive = !archived,
                        isArchived = archived,
                    )
                }
                "session_info_update" -> {
                    val archived = frame.payload["archived"]?.jsonPrimitive?.booleanOrNull
                        ?: existing?.isArchived
                        ?: false
                    val status = when {
                        archived -> "archived"
                        existing != null -> existing.status
                        else -> "archived"
                    }
                    val live = !archived &&
                        existing != null &&
                        existing.isLive &&
                        existing.status !in NON_LIVE_SESSION_STATUSES
                    BackgroundSessionTransition(
                        status = status,
                        isLive = live,
                        isArchived = archived,
                    )
                }
                in LIVE_STREAMING_EVENTS -> {
                    if (existing != null) {
                        val archived = existing.isArchived
                        BackgroundSessionTransition(
                            status = existing.status,
                            isLive = !archived && existing.isLive && existing.status !in NON_LIVE_SESSION_STATUSES,
                            isArchived = archived,
                        )
                    } else {
                        BackgroundSessionTransition(
                            status = "running",
                            isLive = true,
                            isArchived = false,
                        )
                    }
                }
                else -> {
                    val archived = existing?.isArchived ?: false
                    val status = existing?.status ?: "archived"
                    val live = !archived &&
                        existing != null &&
                        existing.isLive &&
                        existing.status !in NON_LIVE_SESSION_STATUSES
                    BackgroundSessionTransition(
                        status = status,
                        isLive = live,
                        isArchived = archived,
                    )
                }
            }
        }
        internal fun isPlaceholderSessionTitle(title: String?): Boolean {
            val trimmed = title?.trim().orEmpty()
            return trimmed.isEmpty() ||
                trimmed.equals("Live Session", ignoreCase = true) ||
                trimmed.equals("Session", ignoreCase = true)
        }

        internal fun buildUpdatedBackgroundSession(
            host: CachedHost,
            existing: CachedSession?,
            frame: WsServerFrame.Event,
            json: Json = NetworkModule.defaultJson,
            epochReset: Boolean = false,
        ): CachedSession? {
            val sid = frame.sessionId ?: return null
            val nextCursor = if (epochReset) frame.cursor else maxOf(existing?.lastCursor ?: 0L, frame.cursor)
            val nextSeq = if (epochReset) frame.seq else maxOf(existing?.lastSeq ?: 0L, frame.seq)
            val nextUpdatedAt = frame.ts.ifBlank { existing?.updatedAt ?: Instant.now().toString() }

            if (frame.type == "session_started") {
                val snapEl = frame.payload["snapshot"]
                if (snapEl != null) {
                    val snap = runCatching { json.decodeFromJsonElement<SessionSnapshotDto>(snapEl) }.getOrNull()
                    if (snap != null) {
                        val base = snap.toCachedSession(host.hostId, json, existing)
                        val resolvedTitle = snap.title.trim().takeUnless { isPlaceholderSessionTitle(it) }
                            ?: existing?.title?.trim()?.takeUnless { isPlaceholderSessionTitle(it) }
                            ?: base.title
                        return base.copy(
                            title = resolvedTitle,
                            lastCursor = maxOf(base.lastCursor, nextCursor),
                            lastSeq = maxOf(base.lastSeq, nextSeq),
                            updatedAt = snap.updatedAt.ifBlank { nextUpdatedAt },
                        )
                    }
                }
            }

            if (existing == null && frame.type == "session_closed") {
                return null
            }

            val transition = resolveBackgroundEventSessionState(existing, frame)
            val infoTitle = if (frame.type == "session_info_update") {
                frame.payload["title"]?.jsonPrimitive?.contentOrNull?.trim()?.ifBlank { null }
            } else {
                null
            }
            if (existing == null && frame.type == "session_info_update" && infoTitle == null) {
                return null
            }
            val existingRealTitle = existing?.title?.trim()?.takeUnless { isPlaceholderSessionTitle(it) }
            val updatedTitle = infoTitle ?: existingRealTitle ?: existing?.title?.ifBlank { null } ?: "Live Session"
            val updatedSource = if (frame.type == "session_info_update") {
                frame.payload["title_source"]?.jsonPrimitive?.contentOrNull?.ifBlank { null }
                    ?: existing?.titleSource
                    ?: "acp"
            } else {
                existing?.titleSource ?: "acp"
            }
            val updatedPinned = if (frame.type == "session_info_update") {
                frame.payload["pinned"]?.jsonPrimitive?.booleanOrNull ?: existing?.isPinned ?: false
            } else {
                existing?.isPinned ?: false
            }
            val updatedPinnedAt = if (frame.type == "session_info_update") {
                frame.payload["pinned_at"]?.jsonPrimitive?.contentOrNull
                    ?: if (updatedPinned) existing?.pinnedAt else null
            } else {
                existing?.pinnedAt
            }
            val updatedArchived = transition.isArchived

            return (existing ?: CachedSession(
                hostId = host.hostId,
                sessionId = sid,
                title = updatedTitle,
                titleSource = updatedSource,
                cwd = host.defaultCwd.orEmpty(),
                status = transition.status,
                isLive = transition.isLive,
                isPinned = updatedPinned,
                pinnedAt = updatedPinnedAt,
                isArchived = updatedArchived,
                updatedAt = nextUpdatedAt,
            )).copy(
                title = updatedTitle,
                titleSource = updatedSource,
                status = transition.status,
                isLive = transition.isLive,
                isPinned = updatedPinned,
                pinnedAt = updatedPinnedAt,
                isArchived = updatedArchived,
                lastCursor = nextCursor,
                lastSeq = nextSeq,
                updatedAt = nextUpdatedAt,
            )
        }

        fun extractPermissionSummary(payload: JsonObject): String {
            val toolObj = runCatching { payload["tool_call"]?.jsonObject }.getOrNull()
            val title = toolObj?.get("title")?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val kind = toolObj?.get("kind")?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val rawInput = toolObj?.get("rawInput") ?: toolObj?.get("raw_input")
            val cmdLine = runCatching {
                val inputObj = rawInput?.jsonObject
                inputObj?.get("CommandLine")?.jsonPrimitive?.contentOrNull
                    ?: inputObj?.get("command")?.jsonPrimitive?.contentOrNull
                    ?: inputObj?.get("cmd")?.jsonPrimitive?.contentOrNull
                    ?: rawInput?.jsonPrimitive?.contentOrNull
            }.getOrNull()?.trim().orEmpty()

            val detail = when {
                cmdLine.isNotEmpty() -> cmdLine
                title.isNotEmpty() -> title
                else -> "Tool permission requested"
            }
            val prefix = kind.uppercase().ifBlank { "TOOL" }
            val arDetail = parseAutoReview(payload["auto_review"] as? JsonObject)?.detail
            val raw = if (!arDetail.isNullOrBlank()) {
                "$prefix · $detail ($arDetail)"
            } else {
                "$prefix · $detail"
            }
            return GravityWellNotifications.sanitizeSummaryText(raw)
        }

        fun extractQuestionSummary(payload: JsonObject): String {
            val message = payload["message"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            return GravityWellNotifications.sanitizeSummaryText(
                message.ifBlank { "Session requires user input" },
            )
        }
    }
}
