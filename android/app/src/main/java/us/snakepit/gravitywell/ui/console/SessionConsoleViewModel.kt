package us.snakepit.gravitywell.ui.console

import android.content.Context
import androidx.compose.runtime.Immutable
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import us.snakepit.gravitywell.cache.CachedComposerDraft
import us.snakepit.gravitywell.cache.CachedHost
import us.snakepit.gravitywell.cache.CachedPendingApproval
import us.snakepit.gravitywell.cache.CachedQueuedFollowup
import us.snakepit.gravitywell.cache.CachedSessionEvent
import us.snakepit.gravitywell.cache.OfflineCacheStore
import us.snakepit.gravitywell.net.EditQueueItemRequest
import us.snakepit.gravitywell.net.ErrorBannerState
import us.snakepit.gravitywell.net.ErrorRecoveryAction
import us.snakepit.gravitywell.net.GatewayApi
import us.snakepit.gravitywell.net.GatewayErrorMapper
import us.snakepit.gravitywell.net.GatewayHttpException
import us.snakepit.gravitywell.net.NetworkModule
import us.snakepit.gravitywell.net.RenameSessionRequest
import us.snakepit.gravitywell.net.ResolvePermissionRequest
import us.snakepit.gravitywell.net.ResolveQuestionRequest
import us.snakepit.gravitywell.net.SendNowRequest
import us.snakepit.gravitywell.net.SubmitPromptRequest
import us.snakepit.gravitywell.net.UpdateConfigRequest
import us.snakepit.gravitywell.net.WsConnectionState
import us.snakepit.gravitywell.net.WsServerFrame
import us.snakepit.gravitywell.ui.sessions.ArtifactItemDto
import us.snakepit.gravitywell.ui.sessions.CodeSearchHitDto
import us.snakepit.gravitywell.ui.sessions.GitChangesResponseDto
import us.snakepit.gravitywell.ui.sessions.GitCommitRequestDto
import us.snakepit.gravitywell.ui.sessions.GitFileChangeDto
import us.snakepit.gravitywell.ui.sessions.GitPathActionRequestDto
import us.snakepit.gravitywell.ui.sessions.PermissionRuleDto
import us.snakepit.gravitywell.ui.sessions.SessionSupplementaryApi
import us.snakepit.gravitywell.ui.sessions.SideQuestionRequestDto
import us.snakepit.gravitywell.ui.sessions.SubagentConversationDto
import us.snakepit.gravitywell.ui.sessions.SubagentTranscriptResponseDto
import us.snakepit.gravitywell.ui.sessions.WorkspaceFileItemDto
import us.snakepit.gravitywell.ui.sessions.downloadBrainArtifact
import us.snakepit.gravitywell.ui.sessions.toCachedSession

@Immutable
data class LoadedBrainArtifact(
    val item: ArtifactItemDto,
    val mediaType: String,
    val textContent: String? = null,
    val imageBytes: ByteArray? = null,
    val isSecretRedactedText: Boolean = false,
)

@Immutable
data class SessionConsoleUiState(
    val hostId: String = "",
    val session: ReducedSessionState = ReducedSessionState(),
    val streamIndicator: ConsoleStreamIndicator = ConsoleStreamIndicator.OFFLINE,
    val draftText: String = "",
    val draftCursorIndex: Int = 0,
    val draftAttachments: List<DraftAttachmentRecord> = emptyList(),
    val attachmentThumbnails: Map<String, ByteArray> = emptyMap(),
    val activeAtMention: AtFileMentionQuery? = null,
    val atFileCandidates: List<WorkspaceFileItemDto> = emptyList(),
    val atMentionCandidates: List<AtMentionCandidate> = emptyList(),
    val isSearchingAtFiles: Boolean = false,
    val forceShowSlashChips: Boolean = false,
    val expandedThoughtIds: Set<String> = emptySet(),
    val expandedToolIds: Set<String> = emptySet(),
    val toolDiffModes: Map<String, DiffDisplayMode> = emptyMap(),
    val questionAnswersDraft: Map<String, Map<String, String>> = emptyMap(),
    val editingQueueItemId: String? = null,
    val editingQueueText: String = "",
    val showRenameDialog: Boolean = false,
    val renameDraft: String = "",
    val showConfigSheet: Boolean = false,
    val hostAvailableModels: List<String> = emptyList(),
    val showArtifactsSheet: Boolean = false,
    val artifacts: List<ArtifactItemDto> = emptyList(),
    val isLoadingArtifacts: Boolean = false,
    val selectedArtifact: LoadedBrainArtifact? = null,
    val showWorkspaceRulesSheet: Boolean = false,
    val workspaceRules: List<PermissionRuleDto> = emptyList(),
    // Group 2: Git VCS Changes, Code Search, and /btw Side Questions
    val showChangesSheet: Boolean = false,
    val changesScope: String = "uncommitted",
    val gitChanges: GitChangesResponseDto? = null,
    val isLoadingChanges: Boolean = false,
    val isRunningGitAction: Boolean = false,
    val gitActionNotice: String? = null,
    val commitMessageDraft: String = "",
    val commitAmend: Boolean = false,
    val showCodeSearchSheet: Boolean = false,
    val codeSearchQuery: String = "",
    val codeSearchResults: List<CodeSearchHitDto> = emptyList(),
    val codeSearchTruncated: Boolean = false,
    val isSearchingCode: Boolean = false,
    val sideQuestionHistory: List<SideQuestionRecord> = emptyList(),
    val activeSideQuestionIndex: Int = -1,
    val showSideQuestionCard: Boolean = false,
    val isAskingSideQuestion: Boolean = false,
    // Group 3: Swarm Board & Subagents
    val showSwarmSheet: Boolean = false,
    val subagents: List<SubagentConversationDto> = emptyList(),
    val isLoadingSubagents: Boolean = false,
    val selectedSubagentTranscript: SubagentTranscriptResponseDto? = null,
    val isLoadingSubagentTranscript: Boolean = false,
    val isSubmittingPrompt: Boolean = false,
    val errorBanner: ErrorBannerState? = null,
    val voiceRecoveryBanner: VoiceRecoveryBannerState? = null,
    val scrollToBottomToken: Long = 0L,
)

class SessionConsoleController(
    private val host: CachedHost,
    private val sessionId: String,
    private val baseUrl: HttpUrl,
    private val okHttpClient: OkHttpClient,
    private val gatewayApi: GatewayApi,
    private val supplementaryApi: SessionSupplementaryApi,
    private val cacheStore: OfflineCacheStore,
    private val scope: CoroutineScope,
    private val json: Json = NetworkModule.defaultJson,
    private val fileSearchDebounceMs: Long = 180L,
    private val draftPersistDebounceMs: Long = if (fileSearchDebounceMs == 0L) 0L else 250L,
    private val nowIso: () -> String = { Instant.now().toString() },
    private val onStaleApprovalsCleared: (sessionId: String, staleRequestIds: List<String>) -> Unit = { _, _ -> },
    applicationContext: Context? = null,
) {
    private val _state = MutableStateFlow(
        SessionConsoleUiState(
            hostId = host.hostId,
            session = ReducedSessionState(sessionId = sessionId),
        ),
    )
    val state: StateFlow<SessionConsoleUiState> = _state.asStateFlow()

    private val _voiceState = MutableStateFlow(VoiceModeUiState())
    val voiceState: StateFlow<VoiceModeUiState> = _voiceState.asStateFlow()

    private var appContext: Context? = applicationContext?.applicationContext
    private var voiceEngine: AndroidVoiceEngine? = null
    private var voiceStateJob: Job? = null
    private var voiceAutoSpeakJob: Job? = null
    private var dictationBaseDraft: String = ""
    private var lastSpokenProseId: String? = null
    private var lastFailedAction: (() -> Unit)? = null
    private var lastSpokenPermId: String? = null
    private var voiceNoticeEmittedForCall: Boolean = false

    private var atFileSearchJob: Job? = null
    private var codeSearchJob: Job? = null
    private var draftPersistJob: Job? = null
    private var sawResyncLatch: Boolean = false

    init {
        hydrateFromCache()
    }

    fun hydrateFromCache() {
        val cachedSession = cacheStore.getSession(host.hostId, sessionId)
        val initialReduced = if (cachedSession != null) {
            ConsoleStreamReducer.fromCachedSession(cachedSession, json)
        } else {
            ReducedSessionState(sessionId = sessionId, cwd = host.defaultCwd.orEmpty())
        }
        val cachedEvents = cacheStore.listSessionEvents(host.hostId, sessionId, afterCursor = 0L)
        val reducedWithEvents = ConsoleStreamReducer.applyCachedEvents(initialReduced, cachedEvents, json)
        val cachedDraft = cacheStore.getComposerDraft(host.hostId, sessionId)
        val restoredAttachments = cachedDraft?.attachmentsJson?.let { raw ->
            runCatching { json.decodeFromString<List<DraftAttachmentRecord>>(raw) }.getOrNull()
        }.orEmpty()

        _state.update { cur ->
            cur.copy(
                session = reducedWithEvents,
                draftText = cachedDraft?.draftText ?: cur.draftText,
                draftCursorIndex = (cachedDraft?.draftText ?: cur.draftText).length,
                draftAttachments = if (cur.draftAttachments.isEmpty()) restoredAttachments else cur.draftAttachments,
            )
        }
    }

    fun requestScrollToBottom() {
        _state.update { it.copy(scrollToBottomToken = it.scrollToBottomToken + 1L) }
    }

    fun syncWithGateway() {
        scope.launch {
            try {
                val snap = gatewayApi.getSession(sessionId)
                val existingCached = cacheStore.getSession(host.hostId, sessionId)

                val afterCursor = _state.value.session.lastCursor
                val currentLastSeq = _state.value.session.lastSeq
                val eventsResp = runCatching {
                    gatewayApi.getSessionEvents(sessionId = sessionId, after = afterCursor, limit = 2000)
                }.getOrNull()

                val cursorEpochReset = eventsResp != null && (
                    (afterCursor > 0L && eventsResp.latestCursor < afterCursor) ||
                        (eventsResp.events.isNotEmpty() && currentLastSeq > 0L && eventsResp.events.first().seq <= currentLastSeq) ||
                        (snap.isLive && currentLastSeq > 0L && snap.seq < currentLastSeq && eventsResp.latestCursor <= snap.cursor)
                    )

                if (cursorEpochReset || (eventsResp != null && eventsResp.truncated)) {
                    sawResyncLatch = true
                    val fullEvents = runCatching {
                        gatewayApi.getSessionEvents(sessionId = sessionId, after = 0L, limit = 2000)
                    }.getOrNull()
                    val queueResp = runCatching {
                        if (snap.isLive) gatewayApi.getQueue(sessionId) else null
                    }.getOrNull()
                    if (fullEvents != null) {
                        val maxEventCursor = fullEvents.events.maxOfOrNull { it.cursor } ?: 0L
                        val maxEventSeq = fullEvents.events.maxOfOrNull { it.seq } ?: 0L
                        val cachedSession = snap.toCachedSession(host.hostId, json, existingCached).let { c ->
                            if (cursorEpochReset) {
                                c.copy(
                                    lastCursor = maxOf(snap.cursor, fullEvents.latestCursor, maxEventCursor),
                                    lastSeq = maxOf(snap.seq, maxEventSeq),
                                )
                            } else {
                                c
                            }
                        }
                        cacheStore.upsertSession(cachedSession)
                        persistQueueAndApprovalsToCache(snap)
                        if (cursorEpochReset) {
                            replaceHttpEvents(fullEvents.events)
                        } else {
                            persistHttpEvents(fullEvents.events)
                        }
                        _state.update { cur ->
                            val resetBase = ConsoleStreamReducer.mergeSnapshot(
                                ReducedSessionState(sessionId = sessionId),
                                snap,
                            )
                            var rebuilt = ConsoleStreamReducer.applyHttpEvents(resetBase, fullEvents.events, json)
                            if (queueResp != null) {
                                rebuilt = rebuilt.copy(
                                    queuedFollowups = queueResp.items,
                                    queuePaused = queueResp.paused,
                                )
                            }
                            cur.copy(
                                session = rebuilt,
                                streamIndicator = ConsoleStreamIndicator.RESYNCED,
                                errorBanner = null,
                                scrollToBottomToken = cur.scrollToBottomToken + 1L,
                            )
                        }
                    } else {
                        cacheStore.upsertSession(snap.toCachedSession(host.hostId, json, existingCached))
                        persistQueueAndApprovalsToCache(snap)
                    }
                } else {
                    cacheStore.upsertSession(snap.toCachedSession(host.hostId, json, existingCached))
                    persistQueueAndApprovalsToCache(snap)
                    if (eventsResp != null && eventsResp.events.isNotEmpty()) {
                        persistHttpEvents(eventsResp.events)
                    }
                    val queueResp = runCatching {
                        if (snap.isLive) gatewayApi.getQueue(sessionId) else null
                    }.getOrNull()

                    _state.update { cur ->
                        var nextSession = ConsoleStreamReducer.mergeSnapshot(cur.session, snap)
                        if (eventsResp != null && eventsResp.events.isNotEmpty()) {
                            nextSession = ConsoleStreamReducer.applyHttpEvents(nextSession, eventsResp.events, json)
                        }
                        if (queueResp != null) {
                            nextSession = nextSession.copy(
                                queuedFollowups = queueResp.items,
                                queuePaused = queueResp.paused,
                            )
                        }
                        cur.copy(
                            session = nextSession,
                            errorBanner = null,
                        )
                    }
                }
            } catch (t: Throwable) {
                val banner = mapBannerError(
                    t,
                    fallback = "Couldn't refresh this chat. Showing saved history.",
                ) { syncWithGateway() }
                _state.update { it.copy(errorBanner = banner) }
            }
        }
    }

    fun onWsConnectionStateChanged(wsState: WsConnectionState) {
        val indicator = when (wsState) {
            is WsConnectionState.Live -> {
                if (sawResyncLatch) ConsoleStreamIndicator.RESYNCED else ConsoleStreamIndicator.LIVE
            }
            is WsConnectionState.Replaying -> ConsoleStreamIndicator.REPLAYING
            is WsConnectionState.Connecting,
            is WsConnectionState.Reconnecting,
            -> ConsoleStreamIndicator.RECONNECTING
            is WsConnectionState.Disconnected -> ConsoleStreamIndicator.OFFLINE
            is WsConnectionState.AuthFailed -> ConsoleStreamIndicator.AUTH_REQUIRED
        }
        _state.update { it.copy(streamIndicator = indicator) }
    }

    fun onWebSocketFrame(frame: WsServerFrame) {
        when (frame) {
            is WsServerFrame.Event -> {
                if (frame.sessionId != sessionId) return
                sawResyncLatch = false
                val curSession = _state.value.session
                val epochResetOnEvent = isEpochResetWsEvent(curSession, frame)
                val baseSession = if (epochResetOnEvent) {
                    cacheStore.clearSessionEvents(host.hostId, sessionId)
                    curSession.copy(
                        ledger = emptyList(),
                        swarmWorkers = emptyList(),
                        pendingPermissions = emptyList(),
                        pendingQuestions = emptyList(),
                        lastSeq = 0L,
                        lastCursor = 0L,
                    )
                } else {
                    curSession
                }
                val nextSession = ConsoleStreamReducer.applyWsEvent(baseSession, frame, json)
                val existing = cacheStore.getSession(host.hostId, sessionId)
                val modelVal = nextSession.configOptions.firstOrNull { it.id == "model" }?.currentValue ?: existing?.modelId
                val thoughtVal = nextSession.configOptions.firstOrNull { it.id == "thought_level" }?.currentValue ?: existing?.thoughtLevel
                val modeVal = nextSession.configOptions.firstOrNull { it.id == "mode" }?.currentValue ?: existing?.modeId
                val resolvedTitle = nextSession.title
                    .trim()
                    .takeIf { it.isNotEmpty() && !it.equals("Session", ignoreCase = true) && !it.equals("Live Session", ignoreCase = true) }
                    ?: existing?.title?.trim()?.takeIf { it.isNotEmpty() }
                    ?: nextSession.title.ifBlank { "Live Session" }
                cacheStore.upsertSession(
                    us.snakepit.gravitywell.cache.CachedSession(
                        hostId = host.hostId,
                        sessionId = sessionId,
                        title = resolvedTitle,
                        titleSource = nextSession.titleSource,
                        preview = existing?.preview.orEmpty(),
                        cwd = nextSession.cwd.ifBlank { existing?.cwd ?: host.defaultCwd.orEmpty() },
                        addDirsJson = if (nextSession.addDirs.isNotEmpty()) {
                            json.encodeToString(nextSession.addDirs)
                        } else {
                            existing?.addDirsJson ?: "[]"
                        },
                        status = nextSession.status,
                        isLive = nextSession.isLive,
                        isPinned = nextSession.isPinned,
                        pinnedAt = existing?.pinnedAt,
                        isArchived = nextSession.isArchived,
                        modelId = modelVal,
                        thoughtLevel = thoughtVal,
                        modeId = modeVal,
                        configJson = if (nextSession.configOptions.isNotEmpty()) {
                            json.encodeToString(nextSession.configOptions)
                        } else {
                            existing?.configJson ?: "[]"
                        },
                        commandsJson = if (nextSession.availableCommands.isNotEmpty()) {
                            json.encodeToString(nextSession.availableCommands)
                        } else {
                            existing?.commandsJson ?: "[]"
                        },
                        usedTokens = if (nextSession.usage.used > 0L) nextSession.usage.used else (existing?.usedTokens ?: 0L),
                        contextSize = if (nextSession.usage.size > 0L) nextSession.usage.size else (existing?.contextSize ?: 0L),
                        lastCursor = if (epochResetOnEvent) {
                            maxOf(nextSession.lastCursor, frame.cursor)
                        } else {
                            maxOf(existing?.lastCursor ?: 0L, nextSession.lastCursor, frame.cursor)
                        },
                        lastSeq = if (epochResetOnEvent) {
                            maxOf(nextSession.lastSeq, frame.seq)
                        } else {
                            maxOf(existing?.lastSeq ?: 0L, nextSession.lastSeq, frame.seq)
                        },
                        updatedAt = frame.ts.ifBlank { existing?.updatedAt ?: nowIso() },
                    ),
                )
                if (frame.seq > 0L) {
                    cacheStore.insertSessionEvent(
                        CachedSessionEvent(
                            hostId = host.hostId,
                            sessionId = sessionId,
                            seq = frame.seq,
                            cursor = frame.cursor,
                            eventType = frame.type,
                            payloadJson = frame.payload.toString(),
                            ts = frame.ts,
                        ),
                    )
                }
                if (
                    frame.type == "permission_requested" ||
                    frame.type == "permission_resolved" ||
                    frame.type == "question_requested" ||
                    frame.type == "question_resolved" ||
                    frame.type == "session_closed" ||
                    epochResetOnEvent
                ) {
                    persistPendingApprovalsList(
                        permissions = nextSession.pendingPermissions,
                        questions = nextSession.pendingQuestions,
                    )
                }
                if (epochResetOnEvent) {
                    cacheStore.setHostLastCursor(host.hostId, frame.cursor)
                } else {
                    cacheStore.updateHostLastCursor(host.hostId, frame.cursor)
                }
                _state.update { cur ->
                    cur.copy(
                        session = nextSession,
                        streamIndicator = if (cur.streamIndicator == ConsoleStreamIndicator.RESYNCED) {
                            ConsoleStreamIndicator.LIVE
                        } else {
                            cur.streamIndicator
                        },
                        scrollToBottomToken = if (epochResetOnEvent) {
                            cur.scrollToBottomToken + 1L
                        } else {
                            cur.scrollToBottomToken
                        },
                    )
                }
            }
            is WsServerFrame.ResyncRequired -> {
                sawResyncLatch = true
                _state.update { it.copy(streamIndicator = ConsoleStreamIndicator.RESYNCED) }
                syncWithGateway()
            }
            is WsServerFrame.ReplayComplete -> {
                _state.update {
                    it.copy(
                        streamIndicator = if (sawResyncLatch) ConsoleStreamIndicator.RESYNCED else ConsoleStreamIndicator.LIVE,
                    )
                }
            }
            else -> Unit
        }
    }

    // ── Composer Draft, @file Autocomplete & Slash Chips ────────────────────

    fun updateDraft(newText: String, cursorIndex: Int = newText.length) {
        val safeCursor = cursorIndex.coerceIn(0, newText.length)
        val mention = ComposerAutocompleteHelper.detectAtMention(newText, safeCursor)
        val localMentions = if (mention != null) buildInMemoryAtMentionCandidates(mention.query) else emptyList()
        _state.update { cur ->
            cur.copy(
                draftText = newText,
                draftCursorIndex = safeCursor,
                activeAtMention = mention,
                atFileCandidates = if (mention == null) emptyList() else cur.atFileCandidates,
                atMentionCandidates = if (mention == null) {
                    emptyList()
                } else {
                    localMentions + cur.atFileCandidates.map { file ->
                        AtMentionCandidate(
                            kind = AtMentionKind.FILE,
                            insertValue = file.path,
                            title = file.path,
                            subtitle = formatByteSize(file.sizeBytes),
                        )
                    }
                },
                forceShowSlashChips = if (newText.isEmpty()) false else cur.forceShowSlashChips,
            )
        }
        persistComposerDraftToCache()

        atFileSearchJob?.cancel()
        if (mention != null) {
            atFileSearchJob = scope.launch {
                if (fileSearchDebounceMs > 0L) {
                    delay(fileSearchDebounceMs)
                }
                _state.update { it.copy(isSearchingAtFiles = true) }
                val res = runCatching {
                    supplementaryApi.searchWorkspaceFiles(
                        sessionId = sessionId,
                        query = mention.query,
                        limit = 30,
                    )
                }.getOrNull()
                _state.update { cur ->
                    if (cur.activeAtMention?.query == mention.query) {
                        val files = res?.items.orEmpty()
                        val merged = buildInMemoryAtMentionCandidates(mention.query) +
                            files.map { file ->
                                AtMentionCandidate(
                                    kind = AtMentionKind.FILE,
                                    insertValue = file.path,
                                    title = file.path,
                                    subtitle = formatByteSize(file.sizeBytes),
                                )
                            }
                        cur.copy(
                            atFileCandidates = files,
                            atMentionCandidates = merged,
                            isSearchingAtFiles = false,
                        )
                    } else {
                        cur.copy(isSearchingAtFiles = false)
                    }
                }
            }
        }
    }

    private fun buildInMemoryAtMentionCandidates(query: String): List<AtMentionCandidate> {
        val q = query.trim().lowercase()
        val out = mutableListOf<AtMentionCandidate>()
        val seenAgents = mutableSetOf<String>()
        val curState = _state.value
        for (worker in curState.session.swarmWorkers) {
            val label = worker.label.trim()
            if (label.isNotEmpty() && seenAgents.add(label.lowercase())) {
                if (q.isEmpty() || label.lowercase().contains(q)) {
                    out += AtMentionCandidate(
                        kind = AtMentionKind.AGENT,
                        insertValue = label,
                        title = "@$label",
                        subtitle = if (worker.isActive) "Active agent" else "Agent (${worker.status})",
                    )
                }
            }
        }
        for (sub in curState.subagents) {
            val label = sub.agentName.ifBlank { sub.title }.trim()
            if (label.isNotEmpty() && seenAgents.add(label.lowercase())) {
                if (q.isEmpty() || label.lowercase().contains(q)) {
                    out += AtMentionCandidate(
                        kind = AtMentionKind.AGENT,
                        insertValue = label,
                        title = "@$label",
                        subtitle = "Subagent · ${sub.status}",
                    )
                }
            }
        }
        return out
    }

    fun selectAtFileCandidate(item: WorkspaceFileItemDto) {
        selectAtMentionCandidate(
            AtMentionCandidate(
                kind = AtMentionKind.FILE,
                insertValue = item.path,
                title = item.path,
            ),
        )
    }

    fun selectAtMentionCandidate(candidate: AtMentionCandidate) {
        val snap = _state.value
        val mention = snap.activeAtMention ?: return
        val (updatedText, newCursor) = ComposerAutocompleteHelper.applyAtMentionReplacement(
            text = snap.draftText,
            mention = mention,
            selectedPath = candidate.insertValue,
        )
        _state.update {
            it.copy(
                draftText = updatedText,
                draftCursorIndex = newCursor,
                activeAtMention = null,
                atFileCandidates = emptyList(),
                atMentionCandidates = emptyList(),
            )
        }
        persistComposerDraftToCache()
    }

    fun toggleSlashCommandChips() {
        _state.update { it.copy(forceShowSlashChips = !it.forceShowSlashChips) }
    }

    fun selectSlashCommandChip(commandName: String) {
        val prefix = "/$commandName "
        val current = _state.value.draftText
        val trimmed = current.trimStart()
        val updated = if (trimmed.startsWith("/") && !trimmed.contains(' ')) {
            prefix
        } else if (current.isBlank()) {
            prefix
        } else {
            "$prefix$current"
        }
        updateDraft(updated, updated.length)
        _state.update { it.copy(forceShowSlashChips = false) }
    }

    fun quoteTextIntoComposer(rawText: String, sourceLabel: String? = null) {
        val clean = rawText.trim()
        if (clean.isEmpty()) return
        val excerpt = if (clean.length > 600) clean.take(600).trimEnd() + "…" else clean
        val quotedLines = excerpt.lines().take(8).joinToString("\n") { "> $it" }
        val header = if (!sourceLabel.isNullOrBlank()) "**$sourceLabel**\n" else ""
        val block = "$header$quotedLines\n\n"
        val current = _state.value.draftText
        val updated = if (current.isBlank()) block else "${current.trimEnd()}\n\n$block"
        updateDraft(updated, updated.length)
    }

    fun approveArtifact(artifactPath: String) {
        val filename = artifactPath.substringAfterLast('/').ifBlank { artifactPath }
        closeArtifactsSheet()
        submitSpokenPrompt("Approved `$filename` — please proceed.")
    }

    fun commentOnArtifact(artifactPath: String, excerpt: String) {
        closeArtifactsSheet()
        val filename = artifactPath.substringAfterLast('/').ifBlank { artifactPath }
        val snippet = excerpt.trim().ifBlank { "Regarding `$filename`" }
        quoteTextIntoComposer(rawText = snippet, sourceLabel = "Feedback on $filename")
    }

    // ── Magic-Byte Attachments (<= 10 MiB + Magic Verification) ─────────────

    fun rejectOversizedAttachment(filename: String, totalBytes: Long) {
        val rejected = AttachmentSniffer.validateSizeOnly(totalBytes) ?: SniffedAttachmentResult.Rejected(
            status = 413,
            code = "payload_too_large",
            message = "Attachment exceeds 10 MiB limit.",
        )
        val localId = "att_local_${UUID.randomUUID().toString().take(8)}"
        val record = DraftAttachmentRecord(
            localId = localId,
            filename = filename,
            mimeType = "application/octet-stream",
            sizeBytes = totalBytes,
            state = AttachmentUploadState.FAILED,
            errorStatus = rejected.status,
            errorCode = rejected.code,
            errorMessage = rejected.message,
        )
        _state.update { it.copy(draftAttachments = it.draftAttachments + record) }
        persistComposerDraftToCache()
    }

    fun attachFileBytes(
        filename: String,
        declaredContentType: String?,
        bytes: ByteArray,
    ) {
        val localId = "att_local_${UUID.randomUUID().toString().take(8)}"
        when (val sniffed = AttachmentSniffer.sniffAndValidate(bytes, filename, declaredContentType)) {
            is SniffedAttachmentResult.Rejected -> {
                val failed = DraftAttachmentRecord(
                    localId = localId,
                    filename = filename,
                    mimeType = declaredContentType ?: "application/octet-stream",
                    sizeBytes = bytes.size.toLong(),
                    state = AttachmentUploadState.FAILED,
                    errorStatus = sniffed.status,
                    errorCode = sniffed.code,
                    errorMessage = sniffed.message,
                )
                _state.update { it.copy(draftAttachments = it.draftAttachments + failed) }
                persistComposerDraftToCache()
            }

            is SniffedAttachmentResult.Valid -> {
                val pending = DraftAttachmentRecord(
                    localId = localId,
                    filename = filename,
                    mimeType = sniffed.mimeType,
                    sizeBytes = sniffed.sizeBytes,
                    state = AttachmentUploadState.UPLOADING,
                )
                val isImage = sniffed.mimeType.startsWith("image/")
                _state.update { cur ->
                    cur.copy(
                        draftAttachments = cur.draftAttachments + pending,
                        attachmentThumbnails = if (isImage) {
                            cur.attachmentThumbnails + (localId to bytes)
                        } else {
                            cur.attachmentThumbnails
                        },
                    )
                }
                persistComposerDraftToCache()

                scope.launch {
                    try {
                        val body = bytes.toRequestBody(sniffed.mimeType.toMediaType())
                        val part = MultipartBody.Part.createFormData("file", filename, body)
                        val uploaded = supplementaryApi.uploadAttachment(sessionId = sessionId, file = part)
                        _state.update { cur ->
                            cur.copy(
                                draftAttachments = cur.draftAttachments.map { rec ->
                                    if (rec.localId == localId) {
                                        rec.copy(
                                            attachmentId = uploaded.attachmentId,
                                            filename = uploaded.filename.ifBlank { rec.filename },
                                            mimeType = uploaded.mimeType.ifBlank { rec.mimeType },
                                            sizeBytes = uploaded.sizeBytes,
                                            state = AttachmentUploadState.READY,
                                            errorStatus = null,
                                            errorCode = null,
                                            errorMessage = null,
                                        )
                                    } else {
                                        rec
                                    }
                                },
                            )
                        }
                        persistComposerDraftToCache()
                    } catch (http: GatewayHttpException) {
                        _state.update { cur ->
                            cur.copy(
                                draftAttachments = cur.draftAttachments.map { rec ->
                                    if (rec.localId == localId) {
                                        rec.copy(
                                            state = AttachmentUploadState.FAILED,
                                            errorStatus = http.status,
                                            errorCode = http.code,
                                            errorMessage = http.message,
                                        )
                                    } else {
                                        rec
                                    }
                                },
                            )
                        }
                        persistComposerDraftToCache()
                    } catch (t: Throwable) {
                        _state.update { cur ->
                            cur.copy(
                                draftAttachments = cur.draftAttachments.map { rec ->
                                    if (rec.localId == localId) {
                                        rec.copy(
                                            state = AttachmentUploadState.FAILED,
                                            errorStatus = null,
                                            errorCode = "upload_error",
                                            errorMessage = t.message ?: "Attachment upload failed",
                                        )
                                    } else {
                                        rec
                                    }
                                },
                            )
                        }
                        persistComposerDraftToCache()
                    }
                }
            }
        }
    }

    fun removeAttachment(localId: String) {
        _state.update { cur ->
            cur.copy(
                draftAttachments = cur.draftAttachments.filterNot { it.localId == localId },
                attachmentThumbnails = cur.attachmentThumbnails - localId,
            )
        }
        persistComposerDraftToCache()
    }

    // ── Prompt Submit & Cancel Turn ─────────────────────────────────────────

    fun submitComposerPrompt() {
        val snap = _state.value
        val trimmedText = snap.draftText.trim()
        val readyAttachmentIds = snap.draftAttachments
            .filter { it.state == AttachmentUploadState.READY && !it.attachmentId.isNullOrBlank() }
            .mapNotNull { it.attachmentId }
        val hasUploading = snap.draftAttachments.any { it.state == AttachmentUploadState.UPLOADING }
        if (hasUploading || snap.isSubmittingPrompt) return
        if (trimmedText.isEmpty() && readyAttachmentIds.isEmpty()) return

        // Local client-accelerated slash commands (work even while a turn is streaming!)
        if (readyAttachmentIds.isEmpty()) {
            val lower = trimmedText.lowercase()
            if (lower == "/btw" || lower.startsWith("/btw ")) {
                val question = trimmedText.drop(4).trim()
                if (question.isEmpty()) {
                    clearDraftTextOnly()
                    if (snap.sideQuestionHistory.isNotEmpty()) {
                        _state.update { it.copy(showSideQuestionCard = true) }
                    } else {
                        lastFailedAction = null
                        _state.update {
                            it.copy(errorBanner = GatewayErrorMapper.validation("Usage: /btw <question>"))
                        }
                    }
                } else if (snap.isAskingSideQuestion) {
                    lastFailedAction = null
                    _state.update {
                        it.copy(
                            showSideQuestionCard = true,
                            errorBanner = GatewayErrorMapper.validation(
                                "A /btw side question is already running — wait for it to finish.",
                            ),
                        )
                    }
                } else {
                    clearDraftTextOnly()
                    askSideQuestion(question)
                }
                return
            }
            if (lower == "/diff") {
                clearDraftTextOnly()
                openChangesSheet()
                return
            }
            if (lower == "/codesearch" || lower.startsWith("/codesearch ") ||
                lower == "/cs" || lower.startsWith("/cs ") ||
                lower == "/search" || lower.startsWith("/search ")
            ) {
                val query = trimmedText.substringAfter(' ', "").trim()
                clearDraftTextOnly()
                openCodeSearchSheet(query)
                return
            }
            if (lower == "/swarm board") {
                clearDraftTextOnly()
                openSwarmSheet()
                return
            }
        }

        val promptText = trimmedText.ifEmpty { "Inspect attached file(s)." }
        _state.update { it.copy(isSubmittingPrompt = true, errorBanner = null) }

        scope.launch {
            try {
                val res = gatewayApi.submitPrompt(
                    sessionId = sessionId,
                    body = SubmitPromptRequest(
                        text = promptText,
                        attachmentIds = readyAttachmentIds,
                        enqueueIfBusy = true,
                        autoResume = !snap.session.isLive,
                        cwd = snap.session.cwd.ifBlank { host.defaultCwd },
                    ),
                )
                draftPersistJob?.cancel()
                withContext(Dispatchers.IO) {
                    cacheStore.clearComposerDraft(host.hostId, sessionId)
                }
                _state.update { cur ->
                    val nextQueued = if (res.status == "queued" && res.queueItem != null) {
                        (cur.session.queuedFollowups.filterNot { it.itemId == res.queueItem.itemId } + res.queueItem)
                            .sortedBy { it.position }
                    } else {
                        cur.session.queuedFollowups
                    }
                    cur.copy(
                        isSubmittingPrompt = false,
                        draftText = "",
                        draftCursorIndex = 0,
                        draftAttachments = emptyList(),
                        attachmentThumbnails = emptyMap(),
                        activeAtMention = null,
                        atFileCandidates = emptyList(),
                        session = cur.session.copy(queuedFollowups = nextQueued),
                        scrollToBottomToken = cur.scrollToBottomToken + 1L,
                    )
                }
            } catch (t: Throwable) {
                val banner = mapBannerError(
                    t,
                    fallback = "Couldn't send your message. Please try again.",
                ) { submitComposerPrompt() }
                _state.update {
                    it.copy(
                        isSubmittingPrompt = false,
                        errorBanner = banner,
                    )
                }
            }
        }
    }

    fun submitSpokenPrompt(
        spokenText: String,
        onError: (String) -> Unit = {},
    ) {
        val clean = spokenText.trim()
        if (clean.isEmpty()) {
            onError("Empty spoken prompt")
            return
        }
        val snap = _state.value
        scope.launch {
            try {
                gatewayApi.submitPrompt(
                    sessionId = sessionId,
                    body = SubmitPromptRequest(
                        text = clean,
                        enqueueIfBusy = true,
                        autoResume = !snap.session.isLive,
                        cwd = snap.session.cwd.ifBlank { host.defaultCwd },
                    ),
                )
                requestScrollToBottom()
            } catch (t: Throwable) {
                val banner = mapBannerError(
                    t,
                    fallback = "Couldn't send your spoken prompt. Please try again.",
                ) { submitSpokenPrompt(clean, onError) }
                _state.update {
                    it.copy(errorBanner = banner)
                }
                onError(banner.message)
            }
        }
    }

    fun appendVoiceNotice(label: String, message: String) {
        _state.update { cur ->
            val notice = LedgerItem.SystemNotice(
                id = "voice_${UUID.randomUUID().toString().take(8)}",
                seq = cur.session.lastSeq,
                ts = nowIso(),
                label = label,
                message = message,
                isError = false,
            )
            cur.copy(session = cur.session.copy(ledger = cur.session.ledger + notice))
        }
    }

    // ── Hoisted Voice Engine & Recovery Banner ───────────────────────────────

    fun bindApplicationContext(context: Context) {
        appContext = context.applicationContext
    }

    fun dismissVoiceRecoveryBanner() {
        _state.update { it.copy(voiceRecoveryBanner = null) }
    }

    fun onMicPermissionDenied(
        mode: VoiceRecoveryMode,
        shouldShowRationale: Boolean,
    ) {
        val banner = if (shouldShowRationale) {
            VoiceRecoveryBannerState(
                message = VoiceErrorMapper.PERMISSION_REQUIRED_MESSAGE,
                action = VoiceRecoveryAction.RETRY,
                mode = mode,
                actionLabel = "Try again",
            )
        } else {
            VoiceRecoveryBannerState(
                message = VoiceErrorMapper.PERMISSION_REQUIRED_MESSAGE,
                action = VoiceRecoveryAction.OPEN_SETTINGS,
                mode = mode,
                actionLabel = "Open Settings",
            )
        }
        _state.update { it.copy(voiceRecoveryBanner = banner) }
    }

    private fun ensureVoiceEngine(): AndroidVoiceEngine? {
        voiceEngine?.let { return it }
        val ctx = appContext ?: return null
        var engineRef: AndroidVoiceEngine? = null
        val created = AndroidVoiceEngine(
            context = ctx,
            onDictationPartial = { partial ->
                val merged = if (dictationBaseDraft.isBlank()) partial else "${dictationBaseDraft.trimEnd()} $partial"
                updateDraft(merged, merged.length)
            },
            onDictationFinal = { spoken ->
                val merged = if (dictationBaseDraft.isBlank()) spoken else "${dictationBaseDraft.trimEnd()} $spoken"
                updateDraft(merged, merged.length)
                dictationBaseDraft = ""
            },
            onVoiceModeUtterance = { spoken ->
                val curSession = _state.value.session
                val pendingPerm = curSession.pendingPermissions.firstOrNull()
                val intent = VoiceCommandParser.parseUtterance(
                    utterance = spoken,
                    hasPendingPermission = pendingPerm != null,
                    isTurnActive = curSession.isTurnActive,
                )
                when (intent) {
                    VoiceIntent.EndCall -> {
                        val secs = engineRef?.stopVoiceMode() ?: 0L
                        voiceNoticeEmittedForCall = false
                        appendVoiceNotice("VOICE MODE", "Stopped voice chat · ${formatVoiceElapsed(secs)}")
                    }
                    VoiceIntent.StopTurn -> {
                        cancelActiveTurn()
                        engineRef?.speak("Stopped.")
                    }
                    is VoiceIntent.PermissionDecision -> {
                        if (pendingPerm != null) {
                            val summary = pendingPerm.toolCall.toString()
                            if (intent.decision != "deny" && VoiceCommandParser.isDestructiveCommand(summary)) {
                                engineRef?.speak("That command looks destructive, so please tap Allow on screen or say deny.")
                            } else {
                                resolvePermission(pendingPerm.requestId, intent.decision, null)
                                engineRef?.speak(if (intent.decision == "deny") "Denied." else "Allowed.")
                            }
                        }
                    }
                    is VoiceIntent.PromptText -> {
                        engineRef?.setWorkingHint("Working on your request...")
                        submitSpokenPrompt(intent.text) { errMsg ->
                            engineRef?.onPromptSubmissionFailed(errMsg)
                        }
                    }
                }
            },
            onVoiceError = { _ -> },
            onVoiceModeStarted = {
                dismissVoiceRecoveryBanner()
                if (!voiceNoticeEmittedForCall) {
                    voiceNoticeEmittedForCall = true
                    appendVoiceNotice("VOICE MODE", "Started voice chat")
                }
            },
            onDictationStarted = {
                dismissVoiceRecoveryBanner()
            },
            onVoiceRecoveryError = { banner ->
                _state.update { it.copy(voiceRecoveryBanner = banner) }
            },
        )
        engineRef = created
        voiceEngine = created
        voiceStateJob?.cancel()
        voiceStateJob = scope.launch {
            created.state.collect { st ->
                _voiceState.value = st
            }
        }
        voiceAutoSpeakJob?.cancel()
        voiceAutoSpeakJob = scope.launch {
            combine(_state, _voiceState) { ui, voice -> ui to voice }.collect { (ui, voice) ->
                val latestSettledProse = ui.session.ledger
                    .lastOrNull { it is LedgerItem.AgentProse && !it.isStreaming && it.text.isNotBlank() }
                    as? LedgerItem.AgentProse
                if (!voice.isActive) {
                    lastSpokenProseId = latestSettledProse?.id
                    lastSpokenPermId = null
                    return@collect
                }
                if (!ui.session.isTurnActive && latestSettledProse != null && latestSettledProse.id != lastSpokenProseId) {
                    lastSpokenProseId = latestSettledProse.id
                    created.speak(latestSettledProse.text)
                }
                val firstPendingPerm = ui.session.pendingPermissions.firstOrNull()
                if (firstPendingPerm != null && firstPendingPerm.requestId != lastSpokenPermId) {
                    lastSpokenPermId = firstPendingPerm.requestId
                    val title = firstPendingPerm.toolCall["title"]?.toString()?.trim('"') ?: "a tool action"
                    created.speak("Permission needed for $title. Say allow once, always allow, or deny.")
                }
            }
        }
        return created
    }

    fun startVoiceMode() {
        val engine = ensureVoiceEngine()
        if (engine == null) {
            _state.update {
                it.copy(
                    voiceRecoveryBanner = VoiceRecoveryBannerState(
                        message = VoiceErrorMapper.UNAVAILABLE_MESSAGE,
                        action = VoiceRecoveryAction.RETRY,
                        mode = VoiceRecoveryMode.VOICE,
                    ),
                )
            }
            return
        }
        engine.startVoiceMode()
    }

    fun stopVoiceMode() {
        val engine = voiceEngine ?: return
        if (!_voiceState.value.isActive) return
        voiceNoticeEmittedForCall = false
        val secs = engine.stopVoiceMode()
        appendVoiceNotice("VOICE MODE", "Stopped voice chat · ${formatVoiceElapsed(secs)}")
    }

    fun toggleVoiceMode() {
        if (_voiceState.value.isActive) {
            stopVoiceMode()
        } else {
            startVoiceMode()
        }
    }

    fun startDictation() {
        val engine = ensureVoiceEngine()
        if (engine == null) {
            _state.update {
                it.copy(
                    voiceRecoveryBanner = VoiceRecoveryBannerState(
                        message = VoiceErrorMapper.UNAVAILABLE_MESSAGE,
                        action = VoiceRecoveryAction.RETRY,
                        mode = VoiceRecoveryMode.DICTATE,
                    ),
                )
            }
            return
        }
        dictationBaseDraft = _state.value.draftText
        engine.startDictation()
    }

    fun stopDictation() {
        voiceEngine?.stopDictation()
    }

    fun toggleDictation() {
        if (_voiceState.value.isDictating) {
            stopDictation()
        } else {
            startDictation()
        }
    }

    fun toggleVoiceMicMuted() {
        voiceEngine?.toggleMicMuted()
    }

    fun toggleVoiceAgentMuted() {
        voiceEngine?.toggleAgentMuted()
    }

    fun cycleVoiceSpeed() {
        voiceEngine?.cycleSpeed()
    }

    fun setVoiceMinimized(minimized: Boolean) {
        voiceEngine?.setMinimized(minimized)
    }

    fun setShowVoicePicker(show: Boolean) {
        voiceEngine?.setShowVoicePicker(show)
    }

    fun selectVoice(voiceId: String, preview: Boolean = true) {
        voiceEngine?.selectVoice(voiceId, preview = preview)
    }

    fun interruptVoiceSpeakingAndListen() {
        voiceEngine?.interruptSpeakingAndListen()
    }

    internal fun voiceEngineForTest(): AndroidVoiceEngine? = voiceEngine

    fun release() {
        voiceStateJob?.cancel()
        voiceStateJob = null
        voiceAutoSpeakJob?.cancel()
        voiceAutoSpeakJob = null
        voiceEngine?.release()
        voiceEngine = null
        voiceNoticeEmittedForCall = false
        _voiceState.value = VoiceModeUiState()
    }

    fun togglePinSession(onChanged: () -> Unit = {}) {
        val nextPinned = !_state.value.session.isPinned
        scope.launch {
            try {
                val snap = gatewayApi.renameSession(sessionId, RenameSessionRequest(pinned = nextPinned))
                val existing = cacheStore.getSession(host.hostId, sessionId)
                cacheStore.upsertSession(snap.toCachedSession(host.hostId, json, existing))
                _state.update { cur ->
                    cur.copy(session = cur.session.copy(isPinned = snap.pinned))
                }
                onChanged()
            } catch (t: Throwable) {
                val banner = mapBannerError(
                    t,
                    fallback = "Couldn't update pin state. Please try again.",
                ) { togglePinSession(onChanged) }
                _state.update { it.copy(errorBanner = banner) }
            }
        }
    }

    fun toggleArchiveSession(onArchived: () -> Unit = {}) {
        val nextArchived = !_state.value.session.isArchived
        scope.launch {
            try {
                val snap = gatewayApi.renameSession(sessionId, RenameSessionRequest(archived = nextArchived))
                val existing = cacheStore.getSession(host.hostId, sessionId)
                cacheStore.upsertSession(snap.toCachedSession(host.hostId, json, existing))
                _state.update { cur ->
                    cur.copy(
                        session = cur.session.copy(
                            isArchived = snap.archived,
                            isLive = snap.isLive,
                            status = snap.status,
                        ),
                    )
                }
                if (nextArchived) onArchived()
            } catch (t: Throwable) {
                val banner = mapBannerError(
                    t,
                    fallback = "Couldn't update archive state. Please try again.",
                ) { toggleArchiveSession(onArchived) }
                _state.update { it.copy(errorBanner = banner) }
            }
        }
    }

    fun deleteSessionPermanently(onDeleted: () -> Unit = {}) {
        scope.launch {
            try {
                gatewayApi.deleteSessionPermanently(sessionId)
                cacheStore.deleteSession(host.hostId, sessionId)
                onDeleted()
            } catch (t: Throwable) {
                val banner = mapBannerError(
                    t,
                    fallback = "Couldn't delete this chat. Please try again.",
                ) { deleteSessionPermanently(onDeleted) }
                _state.update { it.copy(errorBanner = banner) }
            }
        }
    }

    fun cancelActiveTurn() {
        scope.launch {
            try {
                gatewayApi.cancelTurn(sessionId)
            } catch (t: Throwable) {
                val banner = mapBannerError(
                    t,
                    fallback = "Couldn't stop the active turn. Please try again.",
                ) { cancelActiveTurn() }
                _state.update { it.copy(errorBanner = banner) }
            }
        }
    }

    // ── Queued Follow-Up Tray (STRICT Draft Preservation per SPEC D6) ───────

    fun sendQueueItemNow(itemId: String, interrupt: Boolean = true) {
        scope.launch {
            try {
                gatewayApi.sendQueueItemNow(
                    sessionId = sessionId,
                    itemId = itemId,
                    body = SendNowRequest(interrupt = interrupt),
                )
                // Refresh queue snapshot; MUST NEVER touch draftText or composer_drafts!
                val queueResp = runCatching { gatewayApi.getQueue(sessionId) }.getOrNull()
                if (queueResp != null) {
                    _state.update { cur ->
                        cur.copy(
                            session = cur.session.copy(
                                queuedFollowups = queueResp.items,
                                queuePaused = queueResp.paused,
                            ),
                        )
                    }
                }
            } catch (t: Throwable) {
                val banner = mapBannerError(
                    t,
                    fallback = "Couldn't send that queued follow-up. Please try again.",
                ) { sendQueueItemNow(itemId, interrupt) }
                _state.update { it.copy(errorBanner = banner) }
            }
        }
    }

    fun resumePausedQueue() {
        val head = _state.value.session.queuedFollowups.minByOrNull { it.position } ?: return
        sendQueueItemNow(itemId = head.itemId, interrupt = false)
    }

    fun startEditingQueueItem(itemId: String, currentText: String) {
        _state.update { it.copy(editingQueueItemId = itemId, editingQueueText = currentText) }
    }

    fun updateEditingQueueText(text: String) {
        _state.update { it.copy(editingQueueText = text) }
    }

    fun cancelEditingQueueItem() {
        _state.update { it.copy(editingQueueItemId = null, editingQueueText = "") }
    }

    fun saveEditedQueueItem() {
        val itemId = _state.value.editingQueueItemId ?: return
        val newText = _state.value.editingQueueText.trim()
        if (newText.isEmpty()) return
        scope.launch {
            try {
                val updated = gatewayApi.editQueueItem(
                    sessionId = sessionId,
                    itemId = itemId,
                    body = EditQueueItemRequest(text = newText),
                )
                _state.update { cur ->
                    cur.copy(
                        editingQueueItemId = null,
                        editingQueueText = "",
                        session = cur.session.copy(
                            queuedFollowups = cur.session.queuedFollowups.map {
                                if (it.itemId == itemId) updated else it
                            },
                        ),
                    )
                }
            } catch (t: Throwable) {
                val banner = mapBannerError(
                    t,
                    fallback = "Couldn't save your queue edit. Please try again.",
                ) { saveEditedQueueItem() }
                _state.update { it.copy(errorBanner = banner) }
            }
        }
    }

    fun deleteQueueItem(itemId: String) {
        scope.launch {
            try {
                gatewayApi.deleteQueueItem(sessionId = sessionId, itemId = itemId)
                _state.update { cur ->
                    cur.copy(
                        session = cur.session.copy(
                            queuedFollowups = cur.session.queuedFollowups.filterNot { it.itemId == itemId },
                        ),
                    )
                }
            } catch (t: Throwable) {
                val banner = mapBannerError(
                    t,
                    fallback = "Couldn't remove that queued item. Please try again.",
                ) { deleteQueueItem(itemId) }
                _state.update { it.copy(errorBanner = banner) }
            }
        }
    }

    // ── Permission & Question Brokers (SPEC D7, R6) ─────────────────────────

    fun resolvePermission(
        requestId: String,
        decision: String,
        optionId: String? = null,
    ) {
        scope.launch {
            try {
                gatewayApi.resolvePermission(
                    sessionId = sessionId,
                    requestId = requestId,
                    body = ResolvePermissionRequest(decision = decision, optionId = optionId),
                )
                cacheStore.deletePendingApproval(host.hostId, sessionId, requestId)
                _state.update { cur ->
                    cur.copy(
                        session = cur.session.copy(
                            pendingPermissions = cur.session.pendingPermissions.filterNot { it.requestId == requestId },
                        ),
                    )
                }
            } catch (t: Throwable) {
                val banner = mapBannerError(
                    t,
                    fallback = "Couldn't submit your permission decision. Please try again.",
                ) { resolvePermission(requestId, decision, optionId) }
                _state.update { it.copy(errorBanner = banner) }
            }
        }
    }

    fun updateQuestionDraftAnswer(requestId: String, propKey: String, value: String) {
        _state.update { cur ->
            val currentMap = cur.questionAnswersDraft[requestId].orEmpty()
            val nextForReq = currentMap + (propKey to value)
            cur.copy(questionAnswersDraft = cur.questionAnswersDraft + (requestId to nextForReq))
        }
    }

    fun resolveQuestion(
        requestId: String,
        action: String,
    ) {
        val pending = _state.value.session.pendingQuestions.firstOrNull { it.requestId == requestId } ?: return
        val fields = QuestionSchemaParser.parseFields(pending.requestedSchema)
        val draftMap = _state.value.questionAnswersDraft[requestId].orEmpty()
        if (action == "accept" && !QuestionSchemaParser.areRequiredAnswersSatisfied(fields, draftMap)) {
            lastFailedAction = null
            _state.update {
                it.copy(errorBanner = GatewayErrorMapper.validation("Complete all required fields before submitting."))
            }
            return
        }
        val answersJson = if (action == "accept") {
            QuestionSchemaParser.buildAnswersPayload(fields, draftMap)
        } else {
            kotlinx.serialization.json.JsonObject(emptyMap())
        }

        scope.launch {
            try {
                gatewayApi.resolveQuestion(
                    sessionId = sessionId,
                    requestId = requestId,
                    body = ResolveQuestionRequest(action = action, answers = answersJson),
                )
                cacheStore.deletePendingApproval(host.hostId, sessionId, requestId)
                _state.update { cur ->
                    cur.copy(
                        questionAnswersDraft = cur.questionAnswersDraft - requestId,
                        session = cur.session.copy(
                            pendingQuestions = cur.session.pendingQuestions.filterNot { it.requestId == requestId },
                        ),
                    )
                }
            } catch (t: Throwable) {
                val banner = mapBannerError(
                    t,
                    fallback = "Couldn't submit your answer. Please try again.",
                ) { resolveQuestion(requestId, action) }
                _state.update { it.copy(errorBanner = banner) }
            }
        }
    }

    // ── Collapsible Thought & Tool Gutter UI Toggles ────────────────────────

    fun toggleThoughtExpanded(block: LedgerItem.ThoughtBlock) {
        _state.update { cur ->
            val expanded = if (block.id in cur.expandedThoughtIds) {
                cur.expandedThoughtIds - block.id
            } else {
                cur.expandedThoughtIds + block.id
            }
            cur.copy(expandedThoughtIds = expanded)
        }
    }

    fun toggleToolExpanded(itemId: String) {
        _state.update { cur ->
            val next = if (itemId in cur.expandedToolIds) cur.expandedToolIds - itemId else cur.expandedToolIds + itemId
            cur.copy(expandedToolIds = next)
        }
    }

    fun expandToolAndFocus(itemId: String) {
        _state.update { cur -> cur.copy(expandedToolIds = cur.expandedToolIds + itemId) }
    }

    fun setToolDiffMode(itemId: String, mode: DiffDisplayMode) {
        _state.update { cur -> cur.copy(toolDiffModes = cur.toolDiffModes + (itemId to mode)) }
    }

    // ── Rename, Close, Config Sheet, Brain Artifacts & Workspace Rules ──────

    fun openRenameDialog() {
        _state.update { it.copy(showRenameDialog = true, renameDraft = it.session.title) }
    }

    fun updateRenameDraft(value: String) {
        _state.update { it.copy(renameDraft = value) }
    }

    fun dismissRenameDialog() {
        _state.update { it.copy(showRenameDialog = false) }
    }

    fun submitRenameSession() {
        val clean = _state.value.renameDraft.trim()
        if (clean.isEmpty()) return
        scope.launch {
            try {
                val snap = gatewayApi.renameSession(sessionId, RenameSessionRequest(title = clean))
                val existing = cacheStore.getSession(host.hostId, sessionId)
                cacheStore.upsertSession(snap.toCachedSession(host.hostId, json, existing))
                _state.update { cur ->
                    cur.copy(
                        showRenameDialog = false,
                        session = cur.session.copy(title = snap.title, titleSource = snap.titleSource),
                    )
                }
            } catch (t: Throwable) {
                val banner = mapBannerError(
                    t,
                    fallback = "Couldn't rename this chat. Please try again.",
                ) { submitRenameSession() }
                _state.update { it.copy(errorBanner = banner) }
            }
        }
    }

    fun closeSession(onClosed: () -> Unit = {}) {
        release()
        scope.launch {
            try {
                gatewayApi.closeSession(sessionId)
                cacheStore.getSession(host.hostId, sessionId)?.let { existing ->
                    cacheStore.upsertSession(existing.copy(isLive = false, status = "closed"))
                }
                _state.update { cur ->
                    cur.copy(session = cur.session.copy(isLive = false, status = "closed"))
                }
                onClosed()
            } catch (t: Throwable) {
                val banner = mapBannerError(
                    t,
                    fallback = "Couldn't close this chat. Please try again.",
                ) { closeSession(onClosed) }
                _state.update { it.copy(errorBanner = banner) }
            }
        }
    }

    fun setShowConfigSheet(show: Boolean) {
        _state.update { it.copy(showConfigSheet = show) }
        if (show && _state.value.hostAvailableModels.isEmpty()) {
            scope.launch {
                runCatching {
                    val res = supplementaryApi.listAvailableModels()
                    val models = buildList {
                        res.items.map { it.family.ifBlank { it.modelId }.trim() }
                            .filter { it.isNotEmpty() }
                            .forEach { add(it) }
                        res.gatewayDefaultModel?.trim()?.takeIf { it.isNotEmpty() }?.let { add(it) }
                        res.defaultModelId?.trim()?.takeIf { it.isNotEmpty() }?.let { add(it) }
                    }.distinct()
                    if (models.isNotEmpty()) {
                        _state.update { it.copy(hostAvailableModels = models) }
                    }
                }
            }
        }
    }

    fun updateLiveConfig(
        model: String? = null,
        thoughtLevel: String? = null,
        mode: String? = null,
    ) {
        scope.launch {
            try {
                val snap = gatewayApi.updateSessionConfig(
                    sessionId = sessionId,
                    body = UpdateConfigRequest(model = model, thoughtLevel = thoughtLevel, mode = mode),
                )
                val existing = cacheStore.getSession(host.hostId, sessionId)
                cacheStore.upsertSession(snap.toCachedSession(host.hostId, json, existing))
                _state.update { cur ->
                    cur.copy(session = ConsoleStreamReducer.mergeSnapshot(cur.session, snap))
                }
            } catch (t: Throwable) {
                val banner = mapBannerError(
                    t,
                    fallback = "Couldn't update chat settings. Please try again.",
                ) { updateLiveConfig(model, thoughtLevel, mode) }
                _state.update { it.copy(errorBanner = banner) }
            }
        }
    }

    fun openArtifactsSheet() {
        _state.update { it.copy(showArtifactsSheet = true, isLoadingArtifacts = true, selectedArtifact = null) }
        scope.launch {
            try {
                val res = supplementaryApi.listSessionArtifacts(sessionId)
                _state.update { it.copy(artifacts = res.items, isLoadingArtifacts = false) }
            } catch (t: Throwable) {
                val banner = mapBannerError(
                    t,
                    fallback = "Couldn't load workspace artifacts. Please try again.",
                ) { openArtifactsSheet() }
                _state.update {
                    it.copy(
                        isLoadingArtifacts = false,
                        errorBanner = banner,
                    )
                }
            }
        }
    }

    fun closeArtifactsSheet() {
        _state.update { it.copy(showArtifactsSheet = false, selectedArtifact = null) }
    }

    fun clearSelectedArtifact() {
        _state.update { it.copy(selectedArtifact = null) }
    }

    fun openArtifactItem(item: ArtifactItemDto) {
        scope.launch {
            try {
                val isImage = item.mimeType.startsWith("image/")
                val downloaded = downloadBrainArtifact(
                    baseUrl = baseUrl,
                    okHttpClient = okHttpClient,
                    sessionId = sessionId,
                    artifactPath = item.path,
                    raw = isImage,
                )
                val loaded = if (isImage || downloaded.mediaType.startsWith("image/")) {
                    LoadedBrainArtifact(
                        item = item,
                        mediaType = downloaded.mediaType,
                        imageBytes = downloaded.bytes,
                        isSecretRedactedText = false,
                    )
                } else {
                    LoadedBrainArtifact(
                        item = item,
                        mediaType = downloaded.mediaType,
                        textContent = String(downloaded.bytes, StandardCharsets.UTF_8),
                        isSecretRedactedText = true,
                    )
                }
                _state.update { it.copy(selectedArtifact = loaded) }
            } catch (t: Throwable) {
                val banner = mapBannerError(
                    t,
                    fallback = "Couldn't load that artifact. Please try again.",
                ) { openArtifactItem(item) }
                _state.update { it.copy(errorBanner = banner) }
            }
        }
    }

    fun openWorkspaceRulesSheet() {
        _state.update { it.copy(showWorkspaceRulesSheet = true) }
        val cwd = _state.value.session.cwd.ifBlank { null }
        scope.launch {
            runCatching {
                supplementaryApi.listPermissionRules(workspace = cwd)
            }.onSuccess { res ->
                _state.update { it.copy(workspaceRules = res.items) }
            }
        }
    }

    fun closeWorkspaceRulesSheet() {
        _state.update { it.copy(showWorkspaceRulesSheet = false) }
    }

    fun revokeWorkspaceRule(ruleId: String) {
        scope.launch {
            try {
                supplementaryApi.revokePermissionRule(ruleId)
                _state.update { cur ->
                    cur.copy(workspaceRules = cur.workspaceRules.filterNot { it.ruleId == ruleId })
                }
            } catch (t: Throwable) {
                val banner = mapBannerError(
                    t,
                    fallback = "Couldn't revoke that permission rule. Please try again.",
                ) { revokeWorkspaceRule(ruleId) }
                _state.update { it.copy(errorBanner = banner) }
            }
        }
    }

    fun dismissErrorBanner() {
        lastFailedAction = null
        _state.update { it.copy(errorBanner = null) }
    }

    fun retryLastAction() {
        val action = lastFailedAction ?: { syncWithGateway() }
        lastFailedAction = null
        _state.update { it.copy(errorBanner = null) }
        action()
    }

    private fun mapBannerError(
        t: Throwable,
        @Suppress("UNUSED_PARAMETER") fallback: String,
        retryAction: (() -> Unit)? = null,
    ): ErrorBannerState {
        val mapped = GatewayErrorMapper.map(t)
        lastFailedAction = if (mapped.action == ErrorRecoveryAction.RETRY) retryAction else null
        return mapped
    }

    private fun clearDraftTextOnly() {
        draftPersistJob?.cancel()
        scope.launch(Dispatchers.IO) {
            cacheStore.clearComposerDraft(host.hostId, sessionId)
        }
        _state.update {
            it.copy(
                draftText = "",
                draftCursorIndex = 0,
                activeAtMention = null,
                atFileCandidates = emptyList(),
                atMentionCandidates = emptyList(),
                forceShowSlashChips = false,
            )
        }
    }

    // ── Group 2: Git VCS Changes, Code Search, and /btw Side Questions ──────

    fun openChangesSheet(scopeName: String = _state.value.changesScope) {
        _state.update {
            it.copy(
                showChangesSheet = true,
                changesScope = scopeName,
                gitActionNotice = null,
            )
        }
        refreshGitChanges(scopeName)
    }

    fun closeChangesSheet() {
        _state.update { it.copy(showChangesSheet = false, gitActionNotice = null) }
    }

    fun dismissGitActionNotice() {
        _state.update { it.copy(gitActionNotice = null) }
    }

    fun setChangesScope(scopeName: String) {
        _state.update { it.copy(changesScope = scopeName, gitActionNotice = null) }
        refreshGitChanges(scopeName)
    }

    fun refreshGitChanges(scopeName: String = _state.value.changesScope) {
        _state.update { it.copy(isLoadingChanges = true) }
        scope.launch {
            try {
                val res = supplementaryApi.getSessionChanges(sessionId = sessionId, scope = scopeName)
                _state.update { it.copy(gitChanges = res, isLoadingChanges = false) }
            } catch (t: Throwable) {
                _state.update {
                    it.copy(
                        isLoadingChanges = false,
                        gitActionNotice = t.message ?: "Failed to load git changes",
                    )
                }
            }
        }
    }

    fun stageGitFile(path: String) = runGitPathAction("stage", path) {
        supplementaryApi.stageSessionChange(sessionId, GitPathActionRequestDto(path))
    }

    fun unstageGitFile(path: String) = runGitPathAction("unstage", path) {
        supplementaryApi.unstageSessionChange(sessionId, GitPathActionRequestDto(path))
    }

    fun discardGitFile(path: String) = runGitPathAction("discard", path) {
        supplementaryApi.discardSessionChange(sessionId, GitPathActionRequestDto(path))
    }

    private fun runGitPathAction(
        label: String,
        path: String,
        block: suspend () -> us.snakepit.gravitywell.ui.sessions.GitActionResponseDto,
    ) {
        _state.update { it.copy(isRunningGitAction = true, gitActionNotice = null) }
        scope.launch {
            try {
                block()
                val res = supplementaryApi.getSessionChanges(sessionId, _state.value.changesScope)
                _state.update {
                    it.copy(
                        gitChanges = res,
                        isRunningGitAction = false,
                        gitActionNotice = "${label.replaceFirstChar { c -> c.uppercase() }}d $path",
                    )
                }
            } catch (t: Throwable) {
                _state.update {
                    it.copy(
                        isRunningGitAction = false,
                        gitActionNotice = t.message ?: "Git $label failed",
                    )
                }
            }
        }
    }

    fun updateCommitMessage(msg: String) {
        _state.update { it.copy(commitMessageDraft = msg) }
    }

    fun toggleCommitAmend() {
        _state.update { it.copy(commitAmend = !it.commitAmend) }
    }

    fun commitGitChanges() {
        val msg = _state.value.commitMessageDraft.trim()
        val amend = _state.value.commitAmend
        if (msg.isEmpty()) {
            _state.update { it.copy(gitActionNotice = "Enter a commit message first.") }
            return
        }
        _state.update { it.copy(isRunningGitAction = true, gitActionNotice = null) }
        scope.launch {
            try {
                val committed = supplementaryApi.commitSessionChanges(
                    sessionId = sessionId,
                    body = GitCommitRequestDto(message = msg, amend = amend),
                )
                val res = supplementaryApi.getSessionChanges(sessionId, _state.value.changesScope)
                _state.update {
                    it.copy(
                        gitChanges = res,
                        commitMessageDraft = "",
                        commitAmend = false,
                        isRunningGitAction = false,
                        gitActionNotice = "Committed ${committed.commitSha.ifBlank { "changes" }}",
                    )
                }
            } catch (t: Throwable) {
                _state.update {
                    it.copy(
                        isRunningGitAction = false,
                        gitActionNotice = t.message ?: "Git commit failed",
                    )
                }
            }
        }
    }

    fun pushGitChanges() {
        _state.update { it.copy(isRunningGitAction = true, gitActionNotice = null) }
        scope.launch {
            try {
                val pushed = supplementaryApi.pushSessionChanges(sessionId)
                val res = supplementaryApi.getSessionChanges(sessionId, _state.value.changesScope)
                _state.update {
                    it.copy(
                        gitChanges = res,
                        isRunningGitAction = false,
                        gitActionNotice = pushed.output.ifBlank { "Pushed successfully." },
                    )
                }
            } catch (t: Throwable) {
                _state.update {
                    it.copy(
                        isRunningGitAction = false,
                        gitActionNotice = t.message ?: "Git push failed",
                    )
                }
            }
        }
    }

    fun commentOnGitDiff(file: GitFileChangeDto) {
        closeChangesSheet()
        val diffExcerpt = file.diff.lines()
            .filter { it.startsWith("+") || it.startsWith("-") || it.startsWith("@@") }
            .take(10)
            .joinToString("\n")
            .ifBlank { file.path }
        quoteTextIntoComposer(
            rawText = diffExcerpt,
            sourceLabel = "Review comment on @${file.path}",
        )
    }

    fun openCodeSearchSheet(initialQuery: String = "") {
        _state.update {
            it.copy(
                showCodeSearchSheet = true,
                codeSearchQuery = initialQuery,
                codeSearchResults = if (initialQuery.isBlank()) emptyList() else it.codeSearchResults,
            )
        }
        if (initialQuery.isNotBlank()) {
            runCodeSearch(initialQuery, debounceMs = 0L)
        }
    }

    fun closeCodeSearchSheet() {
        codeSearchJob?.cancel()
        _state.update { it.copy(showCodeSearchSheet = false, isSearchingCode = false) }
    }

    fun updateCodeSearchQuery(query: String) {
        _state.update { it.copy(codeSearchQuery = query) }
        runCodeSearch(query, debounceMs = fileSearchDebounceMs)
    }

    private fun runCodeSearch(query: String, debounceMs: Long) {
        codeSearchJob?.cancel()
        val trimmed = query.trim()
        if (trimmed.length < 2) {
            _state.update {
                it.copy(
                    codeSearchResults = emptyList(),
                    codeSearchTruncated = false,
                    isSearchingCode = false,
                )
            }
            return
        }
        codeSearchJob = scope.launch {
            if (debounceMs > 0L) delay(debounceMs)
            _state.update { it.copy(isSearchingCode = true) }
            try {
                val res = supplementaryApi.searchWorkspaceCode(
                    sessionId = sessionId,
                    query = trimmed,
                    limit = 50,
                )
                _state.update { cur ->
                    if (cur.codeSearchQuery.trim() == trimmed) {
                        cur.copy(
                            codeSearchResults = res.items,
                            codeSearchTruncated = res.truncated,
                            isSearchingCode = false,
                        )
                    } else {
                        cur.copy(isSearchingCode = false)
                    }
                }
            } catch (t: Throwable) {
                val banner = mapBannerError(
                    t,
                    fallback = "Couldn't search workspace code. Please try again.",
                ) { runCodeSearch(query, debounceMs = 0L) }
                _state.update {
                    it.copy(
                        isSearchingCode = false,
                        errorBanner = banner,
                    )
                }
            }
        }
    }

    fun insertCodeSearchHitIntoComposer(hit: CodeSearchHitDto) {
        closeCodeSearchSheet()
        quoteTextIntoComposer(
            rawText = hit.text,
            sourceLabel = "@${hit.path}:${hit.line}",
        )
    }

    fun askSideQuestion(rawQuestion: String) {
        val clean = rawQuestion.trim()
        if (clean.isEmpty()) return
        if (_state.value.isAskingSideQuestion) {
            lastFailedAction = null
            _state.update {
                it.copy(
                    showSideQuestionCard = true,
                    errorBanner = GatewayErrorMapper.validation(
                        "A /btw side question is already running — wait for it to finish.",
                    ),
                )
            }
            return
        }
        val recordId = "btw_${UUID.randomUUID().toString().take(8)}"
        val pending = SideQuestionRecord(
            id = recordId,
            question = clean,
            answer = "Checking workspace and conversation context...",
            ts = nowIso(),
            isPending = true,
        )
        _state.update { cur ->
            val nextHistory = cur.sideQuestionHistory + pending
            cur.copy(
                sideQuestionHistory = nextHistory,
                activeSideQuestionIndex = nextHistory.lastIndex,
                showSideQuestionCard = true,
                isAskingSideQuestion = true,
            )
        }
        val activeModel = _state.value.session.modelId.ifBlank { null }
        scope.launch {
            try {
                val res = supplementaryApi.askSideQuestion(
                    sessionId = sessionId,
                    body = SideQuestionRequestDto(question = clean, model = activeModel),
                )
                _state.update { cur ->
                    cur.copy(
                        isAskingSideQuestion = false,
                        sideQuestionHistory = cur.sideQuestionHistory.map { rec ->
                            if (rec.id == recordId) {
                                rec.copy(
                                    answer = res.answer,
                                    ts = res.ts.ifBlank { nowIso() },
                                    isPending = false,
                                    isError = false,
                                )
                            } else {
                                rec
                            }
                        },
                    )
                }
            } catch (t: Throwable) {
                _state.update { cur ->
                    cur.copy(
                        isAskingSideQuestion = false,
                        sideQuestionHistory = cur.sideQuestionHistory.map { rec ->
                            if (rec.id == recordId) {
                                rec.copy(
                                    answer = t.message ?: "Side question failed",
                                    isPending = false,
                                    isError = true,
                                )
                            } else {
                                rec
                            }
                        },
                    )
                }
            }
        }
    }

    fun dismissSideQuestionCard() {
        _state.update { it.copy(showSideQuestionCard = false) }
    }

    fun selectSideQuestionIndex(index: Int) {
        _state.update { cur ->
            if (cur.sideQuestionHistory.isEmpty()) cur
            else cur.copy(activeSideQuestionIndex = index.coerceIn(0, cur.sideQuestionHistory.lastIndex))
        }
    }

    fun promoteSideQuestionToComposer(record: SideQuestionRecord) {
        _state.update { it.copy(showSideQuestionCard = false) }
        quoteTextIntoComposer(
            rawText = "Q: ${record.question}\nA: ${record.answer}",
            sourceLabel = "From /btw side question",
        )
    }

    fun runCompactNow() {
        setShowConfigSheet(false)
        submitSpokenPrompt("/compact")
    }

    // ── Group 3: Swarm Board & Subagent Drill-Down ──────────────────────────

    fun openSwarmSheet() {
        _state.update {
            it.copy(
                showSwarmSheet = true,
                selectedSubagentTranscript = null,
            )
        }
        refreshSubagents()
    }

    fun closeSwarmSheet() {
        _state.update {
            it.copy(
                showSwarmSheet = false,
                selectedSubagentTranscript = null,
            )
        }
    }

    fun refreshSubagents() {
        _state.update { it.copy(isLoadingSubagents = true) }
        scope.launch {
            try {
                val res = supplementaryApi.listSessionSubagents(sessionId)
                _state.update { it.copy(subagents = res.items, isLoadingSubagents = false) }
            } catch (_: Throwable) {
                _state.update { it.copy(isLoadingSubagents = false) }
            }
        }
    }

    fun openSubagentTranscript(childId: String) {
        _state.update { it.copy(isLoadingSubagentTranscript = true) }
        scope.launch {
            try {
                val res = supplementaryApi.getSubagentTranscript(sessionId = sessionId, childId = childId)
                _state.update {
                    it.copy(
                        selectedSubagentTranscript = res,
                        isLoadingSubagentTranscript = false,
                    )
                }
            } catch (t: Throwable) {
                val banner = mapBannerError(
                    t,
                    fallback = "Couldn't load the subagent transcript. Please try again.",
                ) { openSubagentTranscript(childId) }
                _state.update {
                    it.copy(
                        isLoadingSubagentTranscript = false,
                        errorBanner = banner,
                    )
                }
            }
        }
    }

    fun clearSubagentTranscript() {
        _state.update { it.copy(selectedSubagentTranscript = null) }
    }

    fun mentionWorkerInComposer(workerName: String) {
        closeSwarmSheet()
        val clean = workerName.trim().removePrefix("@")
        if (clean.isEmpty()) return
        val cur = _state.value.draftText
        val prefix = "@$clean "
        val updated = if (cur.isBlank()) prefix else "$prefix${cur.trimStart()}"
        updateDraft(updated, updated.length)
    }

    // ── Persistence Helpers ─────────────────────────────────────────────────

    private fun persistComposerDraftToCache() {
        val snap = _state.value
        val draftText = snap.draftText
        val persistedAttachments = snap.draftAttachments.filter { it.state != AttachmentUploadState.UPLOADING }
        val attachmentsJson = json.encodeToString(persistedAttachments)
        val updatedAt = nowIso()
        draftPersistJob?.cancel()
        draftPersistJob = scope.launch(Dispatchers.IO) {
            if (draftPersistDebounceMs > 0L) {
                delay(draftPersistDebounceMs)
            }
            if (cacheStore.getHost(host.hostId) == null) return@launch
            cacheStore.saveComposerDraft(
                CachedComposerDraft(
                    hostId = host.hostId,
                    sessionId = sessionId,
                    draftText = draftText,
                    attachmentsJson = attachmentsJson,
                    updatedAt = updatedAt,
                ),
            )
        }
    }

    private fun isEpochResetWsEvent(
        curSession: ReducedSessionState,
        frame: WsServerFrame.Event,
    ): Boolean {
        if (frame.seq <= 0L || curSession.lastSeq <= 0L || frame.seq > curSession.lastSeq) {
            return false
        }
        if (curSession.lastCursor > 0L && frame.cursor > curSession.lastCursor) {
            return true
        }
        val cached = cacheStore.getSessionEvent(host.hostId, sessionId, frame.seq)
        if (cached != null) {
            val isSameCachedEvent = cached.eventType == frame.type &&
                cached.cursor == frame.cursor &&
                cached.ts == frame.ts
            return !isSameCachedEvent
        }
        return frame.type == "session_started"
    }

    private fun replaceHttpEvents(events: List<us.snakepit.gravitywell.net.SessionEventDto>) {
        val rows = events.filter { it.seq > 0L }.map { ev ->
            CachedSessionEvent(
                hostId = host.hostId,
                sessionId = sessionId,
                seq = ev.seq,
                cursor = ev.cursor,
                eventType = ev.type,
                payloadJson = ev.payload.toString(),
                ts = ev.ts,
            )
        }
        cacheStore.replaceSessionEvents(host.hostId, sessionId, rows)
    }

    private fun persistHttpEvents(events: List<us.snakepit.gravitywell.net.SessionEventDto>) {
        val rows = events.filter { it.seq > 0L }.map { ev ->
            CachedSessionEvent(
                hostId = host.hostId,
                sessionId = sessionId,
                seq = ev.seq,
                cursor = ev.cursor,
                eventType = ev.type,
                payloadJson = ev.payload.toString(),
                ts = ev.ts,
            )
        }
        cacheStore.insertSessionEvents(rows)
    }

    private fun persistQueueAndApprovalsToCache(snap: us.snakepit.gravitywell.net.SessionSnapshotDto) {
        cacheStore.replaceQueuedFollowups(
            hostId = host.hostId,
            sessionId = sessionId,
            items = snap.queuedFollowups.map { q ->
                CachedQueuedFollowup(
                    hostId = host.hostId,
                    sessionId = sessionId,
                    itemId = q.itemId,
                    position = q.position,
                    text = q.text,
                    attachmentsJson = json.encodeToString(q.attachmentIds),
                    status = q.status,
                    createdAt = q.createdAt.ifBlank { nowIso() },
                )
            },
        )
        persistPendingApprovalsList(
            permissions = snap.pendingPermissions,
            questions = snap.pendingQuestions,
        )
    }

    private fun persistPendingApprovalsList(
        permissions: List<us.snakepit.gravitywell.net.PendingPermissionDto>,
        questions: List<us.snakepit.gravitywell.net.PendingQuestionDto>,
    ) {
        val previouslyCached = cacheStore.listPendingApprovals(host.hostId, sessionId)
        val approvals = buildList {
            for (perm in permissions) {
                add(
                    CachedPendingApproval(
                        hostId = host.hostId,
                        sessionId = sessionId,
                        requestId = perm.requestId,
                        kind = "permission",
                        title = perm.toolCall["title"]?.toString()?.trim('"') ?: "Permission Gate",
                        payloadJson = json.encodeToString(perm),
                        createdAt = perm.createdAt.ifBlank { nowIso() },
                    ),
                )
            }
            for (qst in questions) {
                add(
                    CachedPendingApproval(
                        hostId = host.hostId,
                        sessionId = sessionId,
                        requestId = qst.requestId,
                        kind = "question",
                        title = qst.message.ifBlank { "Agent Question" },
                        payloadJson = json.encodeToString(qst),
                        createdAt = qst.createdAt.ifBlank { nowIso() },
                    ),
                )
            }
        }
        cacheStore.replacePendingApprovals(
            hostId = host.hostId,
            sessionId = sessionId,
            items = approvals,
        )
        val liveIds = approvals.mapTo(HashSet()) { it.requestId }
        val staleIds = previouslyCached.map { it.requestId }.filter { it !in liveIds }
        if (staleIds.isNotEmpty()) {
            onStaleApprovalsCleared(sessionId, staleIds)
        }
    }
}
