package us.snakepit.gravitywell.ui.sessions

import androidx.compose.runtime.Immutable
import java.io.File
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.decodeFromJsonElement
import us.snakepit.gravitywell.cache.CachedComposerDraft
import us.snakepit.gravitywell.cache.CachedHost
import us.snakepit.gravitywell.cache.CachedQuickNote
import us.snakepit.gravitywell.cache.CachedSession
import us.snakepit.gravitywell.cache.OfflineCacheStore
import us.snakepit.gravitywell.net.CapabilitiesDto
import us.snakepit.gravitywell.net.CreateSessionRequest
import us.snakepit.gravitywell.net.ErrorBannerState
import us.snakepit.gravitywell.net.ErrorRecoveryAction
import us.snakepit.gravitywell.net.GatewayApi
import us.snakepit.gravitywell.net.GatewayErrorMapper
import us.snakepit.gravitywell.net.GatewayHttpException
import us.snakepit.gravitywell.net.NetworkModule
import us.snakepit.gravitywell.net.RenameSessionRequest
import us.snakepit.gravitywell.net.ResumeSessionRequest
import us.snakepit.gravitywell.net.SessionListItemDto
import us.snakepit.gravitywell.net.SessionSnapshotDto
import us.snakepit.gravitywell.net.SubmitPromptRequest
import us.snakepit.gravitywell.net.WsServerFrame
import us.snakepit.gravitywell.ui.deck.AgentItemDto

enum class SessionScopeFilter(val queryParam: String, val label: String) {
    ALL("all", "All"),
    LIVE("live", "Active"),
    ARCHIVED("archived", "Archived"),
}

@Immutable
data class SessionBrowserItem(
    val sessionId: String,
    val title: String,
    val titleSource: String = "acp",
    val preview: String = "",
    val cwd: String,
    val isLive: Boolean,
    val status: String,
    val isPinned: Boolean = false,
    val pinnedAt: String? = null,
    val isArchived: Boolean = false,
    val stepCount: Int = 0,
    val modelId: String? = null,
    val thoughtLevel: String? = null,
    val modeId: String? = null,
    val updatedAt: String = "",
) {
    val cwdBasename: String
        get() = cwd.trimEnd('/').substringAfterLast('/').ifBlank { cwd }

    val hasPendingGate: Boolean
        get() = status == "awaiting_approval" || status == "awaiting_question"
}

@Immutable
data class NewSessionFormState(
    val cwd: String = "",
    val addDirs: List<String> = emptyList(),
    val addDirDraft: String = "",
    val title: String = "",
    val model: String = "",
    val thoughtLevel: String = "",
    val mode: String = "default",
    val agent: String = "",
    val sandbox: Boolean = false,
    val createWorktree: Boolean = false,
    val worktreeBranch: String = "",
    val sourceQuickNoteId: String? = null,
    val initialPrompt: String = "",
    val sendInitialPromptImmediately: Boolean = false,
    val isSubmitting: Boolean = false,
    val error: String? = null,
)

enum class FolderPickerTarget {
    PRIMARY_CWD,
    EXTRA_DIR,
}

@Immutable
data class FolderPickerState(
    val isOpen: Boolean = false,
    val targetField: FolderPickerTarget = FolderPickerTarget.PRIMARY_CWD,
    val currentPath: String = "",
    val parentPath: String? = null,
    val isCurrentGitRepo: Boolean = false,
    val shortcuts: List<DirectoryShortcutDto> = emptyList(),
    val items: List<DirectoryEntryDto> = emptyList(),
    val filterQuery: String = "",
    val showHidden: Boolean = false,
    val isLoading: Boolean = false,
    val error: String? = null,
)

@Immutable
data class SessionBrowserUiState(
    val hostId: String = "",
    val agyVersion: String = "1.5.15",
    val defaultCwd: String = "",
    val capabilities: CapabilitiesDto = CapabilitiesDto(),
    val scope: SessionScopeFilter = SessionScopeFilter.ALL,
    val searchQuery: String = "",
    val selectedWorkspaceCwd: String? = null,
    val availableWorkspaces: List<String> = emptyList(),
    val availableModels: List<String> = emptyList(),
    val availableAgents: List<AgentItemDto> = emptyList(),
    val gatewayDefaultModel: String? = null,
    val sessions: List<SessionBrowserItem> = emptyList(),
    val totalSessions: Int = 0,
    val isLoadingMore: Boolean = false,
    val externalSessions: List<ExternalSessionPresenceDto> = emptyList(),
    val radarExpanded: Boolean = false,
    val quickNotesBannerExpanded: Boolean = false,
    val isLoading: Boolean = false,
    val errorBanner: ErrorBannerState? = null,
    val infoNotice: String? = null,
    val resumePromptTarget: SessionBrowserItem? = null,
    val isResuming: Boolean = false,
    val renameTarget: SessionBrowserItem? = null,
    val renameDraft: String = "",
    val deleteTarget: SessionBrowserItem? = null,
    val isDeleting: Boolean = false,
    val showNewSessionSheet: Boolean = false,
    val newSessionForm: NewSessionFormState = NewSessionFormState(),
    val folderPicker: FolderPickerState = FolderPickerState(),
    val quickNote: QuickNoteUiState = QuickNoteUiState(),
) {
    val unsupervisedExternalCount: Int
        get() = externalSessions.count { !it.supervised }

    val hasMoreSessions: Boolean
        get() = totalSessions > sessions.size
}

class SessionBrowserController(
    private val host: CachedHost,
    private val gatewayApi: GatewayApi,
    private val supplementaryApi: SessionSupplementaryApi,
    private val cacheStore: OfflineCacheStore,
    private val scope: CoroutineScope,
    private val json: Json = NetworkModule.defaultJson,
    private val searchDebounceMs: Long = 250L,
    private val onSessionsReconciled: () -> Unit = {},
    private val onQuickNotesChanged: () -> Unit = {},
) {
    private val hostCaps: CapabilitiesDto = runCatching {
        json.decodeFromString<CapabilitiesDto>(host.capabilitiesJson)
    }.getOrDefault(CapabilitiesDto())

    private val _state = MutableStateFlow(
        SessionBrowserUiState(
            hostId = host.hostId,
            agyVersion = host.agyVersion ?: "1.5.15",
            defaultCwd = host.defaultCwd.orEmpty(),
            capabilities = hostCaps,
            newSessionForm = NewSessionFormState(cwd = host.defaultCwd.orEmpty()),
        ),
    )
    val state: StateFlow<SessionBrowserUiState> = _state.asStateFlow()

    private var searchJob: Job? = null
    private var refreshJob: Job? = null
    private var silentRefreshJob: Job? = null
    private var lastFailedAction: (() -> Unit)? = null

    init {
        hydrateFromCache()
    }

    fun hydrateFromCache() {
        val snap = _state.value
        val isLiveFilter = when (snap.scope) {
            SessionScopeFilter.ALL -> null
            SessionScopeFilter.LIVE -> true
            SessionScopeFilter.ARCHIVED -> false
        }
        val cached = cacheStore.listSessions(host.hostId, isLiveFilter = isLiveFilter)
        val filtered = cached.filter { row ->
            val isStalePlaceholder = !row.isLive &&
                row.title.equals("Live Session", ignoreCase = true) &&
                row.preview.isBlank()
            if (isStalePlaceholder) return@filter false
            val matchesCwd = snap.selectedWorkspaceCwd == null || row.cwd == snap.selectedWorkspaceCwd
            val q = snap.searchQuery.trim().lowercase()
            val matchesQ = q.isEmpty() ||
                row.title.lowercase().contains(q) ||
                row.preview.lowercase().contains(q) ||
                row.cwd.lowercase().contains(q)
            matchesCwd && matchesQ
        }
        val items = filtered.map { it.toBrowserItem() }
        val workspaces = collectWorkspaces(cacheStore.listSessions(host.hostId).map { it.cwd }, host.defaultCwd)
        val notes = runCatching { cacheStore.listQuickNotes(includeFired = true) }.getOrDefault(emptyList())
        _state.update {
            it.copy(
                sessions = items,
                availableWorkspaces = workspaces,
                quickNote = it.quickNote.copy(savedNotes = notes),
            )
        }
    }

    fun scheduleSilentRefresh(delayMs: Long = 350L) {
        silentRefreshJob?.cancel()
        silentRefreshJob = scope.launch {
            if (delayMs > 0L) delay(delayMs)
            refresh(silent = true)
        }
    }

    fun refresh() = refresh(silent = false)

    fun refresh(silent: Boolean) {
        val snap = _state.value
        refreshJob?.cancel()
        if (!silent || snap.sessions.isEmpty()) {
            _state.update { it.copy(isLoading = true, errorBanner = null) }
        }
        refreshJob = scope.launch {
            try {
                val res = gatewayApi.listSessions(
                    status = snap.scope.queryParam,
                    query = snap.searchQuery.trim().ifEmpty { null },
                    cwd = snap.selectedWorkspaceCwd,
                    limit = 100,
                    offset = 0,
                )
                val existingById = cacheStore.listSessions(host.hostId).associateBy { it.sessionId }
                val mapped = res.items.map { dto ->
                    val existing = existingById[dto.sessionId]
                    val titleSource = existing?.titleSource ?: "acp"
                    cacheStore.upsertSession(dto.toCachedSession(host.hostId, existing))
                    dto.toBrowserItem(titleSource = titleSource)
                }
                val hasUnfilteredHostScope =
                    snap.searchQuery.trim().isEmpty() && snap.selectedWorkspaceCwd == null
                val coversAllLiveSessions = hasUnfilteredHostScope && when (snap.scope) {
                    SessionScopeFilter.LIVE -> res.items.size >= res.total
                    SessionScopeFilter.ALL ->
                        res.items.size >= res.total ||
                            res.items.lastOrNull()?.let { !it.pinned && !it.isLive } == true
                    SessionScopeFilter.ARCHIVED -> false
                }
                var cacheMutated = false
                if (coversAllLiveSessions) {
                    val serverLiveIds = res.items.asSequence()
                        .filter { it.isLive }
                        .map { it.sessionId }
                        .toSet()
                    val reconciled = cacheStore.reconcileLiveSessions(host.hostId, serverLiveIds)
                    if (reconciled > 0) {
                        cacheMutated = true
                    }
                }
                if (hasUnfilteredHostScope && snap.scope == SessionScopeFilter.ALL && res.items.size >= res.total) {
                    val serverIds = res.items.asSequence().map { it.sessionId }.toSet()
                    val pruned = cacheStore.pruneStaleNonArchivedSessions(host.hostId, serverIds)
                    if (pruned > 0) {
                        cacheMutated = true
                    }
                }
                if (cacheMutated) {
                    onSessionsReconciled()
                }
                val allKnownCwds = (cacheStore.listSessions(host.hostId).map { it.cwd } + mapped.map { it.cwd })
                val workspaces = collectWorkspaces(allKnownCwds, host.defaultCwd)
                _state.update { cur ->
                    if (cur.scope != snap.scope || cur.selectedWorkspaceCwd != snap.selectedWorkspaceCwd) {
                        cur.copy(availableWorkspaces = workspaces, isLoading = false)
                    } else {
                        cur.copy(
                            sessions = mapped,
                            totalSessions = maxOf(res.total, mapped.size),
                            availableWorkspaces = workspaces,
                            isLoading = false,
                            isLoadingMore = false,
                            errorBanner = null,
                        )
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                hydrateFromCache()
                _state.update {
                    it.copy(
                        isLoading = false,
                        errorBanner = if (silent && it.sessions.isNotEmpty()) {
                            it.errorBanner
                        } else {
                            mapBannerError(t) { refresh(silent = false) }
                        },
                    )
                }
            }

            // Refresh FLOCK-verified External Session Radar (D10)
            runCatching {
                val obs = supplementaryApi.getObservatoryStatus()
                _state.update { it.copy(externalSessions = obs.externalSessions) }
            }

            // Refresh dynamic host model & custom agent catalog for New Chat sheet
            refreshAvailableModelsInternal()
            refreshAvailableAgentsInternal()
        }
    }

    fun refreshAvailableAgents() {
        scope.launch { refreshAvailableAgentsInternal() }
    }

    private suspend fun refreshAvailableAgentsInternal() {
        runCatching {
            val ws = _state.value.selectedWorkspaceCwd ?: host.defaultCwd
            val res = supplementaryApi.listAvailableAgents(workspace = ws?.ifBlank { null })
            _state.update { cur -> cur.copy(availableAgents = res.items) }
        }
    }

    private suspend fun refreshAvailableModelsInternal() {
        runCatching {
            val res = supplementaryApi.listAvailableModels()
            val models = buildList {
                res.items.map { it.family.ifBlank { it.modelId }.trim() }
                    .filter { it.isNotEmpty() }
                    .forEach { add(it) }
                res.gatewayDefaultModel?.trim()?.takeIf { it.isNotEmpty() }?.let { add(it) }
                res.defaultModelId?.trim()?.takeIf { it.isNotEmpty() }?.let { add(it) }
            }.distinct()
            val gwDefault = res.gatewayDefaultModel?.trim()?.ifEmpty { null }
                ?: res.defaultModelId?.trim()?.ifEmpty { null }
            if (models.isNotEmpty() || gwDefault != null) {
                _state.update { cur ->
                    cur.copy(
                        availableModels = if (models.isNotEmpty()) models else cur.availableModels,
                        gatewayDefaultModel = gwDefault ?: cur.gatewayDefaultModel,
                    )
                }
            }
        }
    }

    fun loadMore() {
        val snap = _state.value
        if (snap.isLoading || snap.isLoadingMore || !snap.hasMoreSessions) return
        val nextOffset = snap.sessions.size
        _state.update { it.copy(isLoadingMore = true, errorBanner = null) }
        scope.launch {
            try {
                val res = gatewayApi.listSessions(
                    status = snap.scope.queryParam,
                    query = snap.searchQuery.trim().ifEmpty { null },
                    cwd = snap.selectedWorkspaceCwd,
                    limit = 100,
                    offset = nextOffset,
                )
                val existingById = cacheStore.listSessions(host.hostId).associateBy { it.sessionId }
                val newPage = res.items.map { dto ->
                    val existing = existingById[dto.sessionId]
                    val titleSource = existing?.titleSource ?: "acp"
                    cacheStore.upsertSession(dto.toCachedSession(host.hostId, existing))
                    dto.toBrowserItem(titleSource = titleSource)
                }
                _state.update { cur ->
                    if (cur.scope != snap.scope || cur.selectedWorkspaceCwd != snap.selectedWorkspaceCwd) {
                        cur.copy(isLoadingMore = false)
                    } else {
                        val seen = cur.sessions.map { it.sessionId }.toHashSet()
                        val merged = cur.sessions + newPage.filter { seen.add(it.sessionId) }
                        val workspaces = collectWorkspaces(
                            (cur.availableWorkspaces + newPage.map { it.cwd }),
                            host.defaultCwd,
                        )
                        cur.copy(
                            sessions = merged,
                            totalSessions = maxOf(res.total, merged.size),
                            availableWorkspaces = workspaces,
                            isLoadingMore = false,
                        )
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                _state.update {
                    it.copy(
                        isLoadingMore = false,
                        errorBanner = mapBannerError(t) { loadMore() },
                    )
                }
            }
        }
    }

    fun setScope(newScope: SessionScopeFilter) {
        if (_state.value.scope == newScope) return
        _state.update { it.copy(scope = newScope) }
        hydrateFromCache()
        refresh()
    }

    fun setSearchQuery(query: String) {
        _state.update { it.copy(searchQuery = query) }
        hydrateFromCache()
        searchJob?.cancel()
        searchJob = scope.launch {
            if (searchDebounceMs > 0L) {
                delay(searchDebounceMs)
            }
            refresh()
        }
    }

    fun selectWorkspace(cwd: String?) {
        _state.update { it.copy(selectedWorkspaceCwd = cwd) }
        hydrateFromCache()
        refresh()
    }

    fun toggleRadarExpanded() {
        _state.update { it.copy(radarExpanded = !it.radarExpanded) }
    }

    fun toggleQuickNotesBannerExpanded() {
        _state.update { it.copy(quickNotesBannerExpanded = !it.quickNotesBannerExpanded) }
    }

    fun dismissNotices() {
        lastFailedAction = null
        _state.update { it.copy(errorBanner = null, infoNotice = null) }
    }

    fun retryLastAction() {
        val action = lastFailedAction
        lastFailedAction = null
        _state.update { it.copy(errorBanner = null) }
        if (action != null) {
            action()
        } else {
            refresh()
        }
    }

    private fun mapBannerError(
        err: Throwable,
        retryAction: (() -> Unit)? = null,
    ): ErrorBannerState {
        val banner = GatewayErrorMapper.map(err)
        lastFailedAction = if (banner.action == ErrorRecoveryAction.RETRY) retryAction else null
        return banner
    }

    fun onSessionRowClick(
        item: SessionBrowserItem,
        onOpenLiveConsole: (String) -> Unit,
    ) {
        if (item.isLive && item.status != "archived" && item.status != "closed") {
            onOpenLiveConsole(item.sessionId)
        } else {
            _state.update { it.copy(resumePromptTarget = item) }
        }
    }

    fun dismissResumePrompt() {
        _state.update { it.copy(resumePromptTarget = null, isResuming = false) }
    }

    fun confirmResumeSession(
        sessionId: String,
        cwd: String?,
        loadHistory: Boolean,
        onResumed: (String) -> Unit,
    ) {
        _state.update { it.copy(isResuming = true, errorBanner = null) }
        scope.launch {
            try {
                val snap = gatewayApi.resumeSession(
                    sessionId = sessionId,
                    body = ResumeSessionRequest(
                        cwd = cwd?.ifBlank { null },
                        loadHistory = loadHistory,
                    ),
                )
                val existing = cacheStore.getSession(host.hostId, snap.sessionId)
                val resetCounters = existing != null && (
                    (snap.cursor > 0L && snap.cursor < existing.lastCursor) ||
                        (snap.seq > 0L && snap.seq < existing.lastSeq)
                    )
                if (resetCounters) {
                    cacheStore.clearSessionEvents(host.hostId, snap.sessionId)
                }
                val updatedCached = snap.toCachedSession(host.hostId, json, existing).let { cached ->
                    if (resetCounters) {
                        cached.copy(lastCursor = snap.cursor, lastSeq = snap.seq)
                    } else {
                        cached
                    }
                }
                cacheStore.upsertSession(updatedCached)
                _state.update { it.copy(resumePromptTarget = null, isResuming = false) }
                refresh()
                onResumed(snap.sessionId)
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                _state.update {
                    it.copy(
                        isResuming = false,
                        errorBanner = mapBannerError(t) {
                            confirmResumeSession(sessionId, cwd, loadHistory, onResumed)
                        },
                    )
                }
            }
        }
    }

    fun openRenameDialog(item: SessionBrowserItem) {
        _state.update { it.copy(renameTarget = item, renameDraft = item.title) }
    }

    fun updateRenameDraft(value: String) {
        _state.update { it.copy(renameDraft = value) }
    }

    fun dismissRenameDialog() {
        _state.update { it.copy(renameTarget = null, renameDraft = "") }
    }

    fun submitRename() {
        val target = _state.value.renameTarget ?: return
        val cleanTitle = _state.value.renameDraft.trim()
        if (cleanTitle.isEmpty()) return

        scope.launch {
            try {
                val snap = gatewayApi.renameSession(
                    sessionId = target.sessionId,
                    body = RenameSessionRequest(title = cleanTitle),
                )
                cacheStore.upsertSession(snap.toCachedSession(host.hostId))
                _state.update { cur ->
                    cur.copy(
                        renameTarget = null,
                        renameDraft = "",
                        sessions = cur.sessions.map { row ->
                            if (row.sessionId == target.sessionId) {
                                row.copy(title = snap.title, titleSource = snap.titleSource)
                            } else {
                                row
                            }
                        },
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                _state.update { it.copy(errorBanner = mapBannerError(t) { submitRename() }) }
            }
        }
    }

    fun closeLiveSession(sessionId: String) {
        scope.launch {
            try {
                gatewayApi.closeSession(sessionId)
                cacheStore.getSession(host.hostId, sessionId)?.let { existing ->
                    cacheStore.upsertSession(existing.copy(isLive = false, status = "closed"))
                }
                refresh()
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                _state.update { it.copy(errorBanner = mapBannerError(t) { closeLiveSession(sessionId) }) }
            }
        }
    }

    fun togglePinSession(item: SessionBrowserItem) {
        val nextPinned = !item.isPinned
        scope.launch {
            try {
                val snap = gatewayApi.renameSession(
                    sessionId = item.sessionId,
                    body = RenameSessionRequest(pinned = nextPinned),
                )
                val existing = cacheStore.getSession(host.hostId, item.sessionId)
                cacheStore.upsertSession(snap.toCachedSession(host.hostId, json, existing))
                refresh()
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                _state.update { it.copy(errorBanner = mapBannerError(t) { togglePinSession(item) }) }
            }
        }
    }

    fun toggleArchiveSession(item: SessionBrowserItem) {
        val nextArchived = !item.isArchived
        scope.launch {
            try {
                val snap = gatewayApi.renameSession(
                    sessionId = item.sessionId,
                    body = RenameSessionRequest(archived = nextArchived),
                )
                val existing = cacheStore.getSession(host.hostId, item.sessionId)
                cacheStore.upsertSession(snap.toCachedSession(host.hostId, json, existing))
                _state.update {
                    it.copy(
                        infoNotice = if (nextArchived) "Archived \"${item.title}\"." else "Unarchived \"${item.title}\".",
                    )
                }
                refresh()
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                _state.update { it.copy(errorBanner = mapBannerError(t) { toggleArchiveSession(item) }) }
            }
        }
    }

    fun requestDeleteSession(item: SessionBrowserItem) {
        _state.update { it.copy(deleteTarget = item, isDeleting = false) }
    }

    fun dismissDeleteSession() {
        _state.update { it.copy(deleteTarget = null, isDeleting = false) }
    }

    fun confirmDeleteSession(onDeleted: (String) -> Unit = {}) {
        val target = _state.value.deleteTarget ?: return
        _state.update { it.copy(isDeleting = true, errorBanner = null) }
        scope.launch {
            try {
                gatewayApi.deleteSessionPermanently(target.sessionId)
                cacheStore.deleteSession(host.hostId, target.sessionId)
                _state.update { cur ->
                    cur.copy(
                        deleteTarget = null,
                        isDeleting = false,
                        sessions = cur.sessions.filterNot { it.sessionId == target.sessionId },
                        infoNotice = "Deleted \"${target.title}\".",
                    )
                }
                onDeleted(target.sessionId)
                refresh()
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                _state.update {
                    it.copy(
                        isDeleting = false,
                        deleteTarget = null,
                        errorBanner = mapBannerError(t) { refresh() },
                    )
                }
            }
        }
    }

    fun attemptForkSession(
        item: SessionBrowserItem,
        onForked: (String) -> Unit = {},
    ) {
        if (!_state.value.capabilities.fork) {
            _state.update {
                it.copy(
                    infoNotice = "-32601 unsupported on agy ${it.agyVersion} — create a new session in ${item.cwdBasename} or resume with Load History.",
                )
            }
            return
        }
        scope.launch {
            try {
                val forked = supplementaryApi.forkSession(
                    sessionId = item.sessionId,
                    body = ForkSessionRequestDto(cwd = item.cwd),
                )
                cacheStore.upsertSession(forked.toCachedSession(host.hostId))
                refresh()
                onForked(forked.sessionId)
            } catch (http: GatewayHttpException) {
                if (http.status == 501 || http.code == "acp_method_unsupported") {
                    _state.update {
                        it.copy(
                            infoNotice = "${http.message} Create a new session in ${item.cwdBasename} or resume with Load History.",
                        )
                    }
                } else {
                    _state.update {
                        it.copy(errorBanner = mapBannerError(http) { attemptForkSession(item, onForked) })
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                _state.update {
                    it.copy(errorBanner = mapBannerError(t) { attemptForkSession(item, onForked) })
                }
            }
        }
    }

    // ── Quick Note Reminders ────────────────────────────────────────────────

    fun openQuickNoteOverlay(highlightNoteId: String? = null) {
        val notes = runCatching { cacheStore.listQuickNotes(includeFired = true) }.getOrDefault(emptyList())
        _state.update { cur ->
            cur.copy(
                quickNote = cur.quickNote.copy(
                    isOpen = true,
                    highlightedNoteId = highlightNoteId?.trim()?.ifEmpty { null },
                    savedNotes = notes,
                    error = null,
                ),
            )
        }
    }

    fun dismissQuickNoteOverlay() {
        _state.update { cur ->
            cur.copy(
                quickNote = cur.quickNote.copy(
                    isOpen = false,
                    highlightedNoteId = null,
                    error = null,
                ),
            )
        }
    }

    fun updateQuickNoteDraft(text: String) {
        _state.update { cur ->
            cur.copy(quickNote = cur.quickNote.copy(noteDraft = text, error = null))
        }
    }

    fun selectQuickNoteDelayHours(hours: Int) {
        if (hours !in QUICK_NOTE_DELAY_OPTIONS) return
        _state.update { cur ->
            cur.copy(quickNote = cur.quickNote.copy(selectedDelayHours = hours, error = null))
        }
    }

    fun saveQuickNoteReminder(
        nowMs: Long = System.currentTimeMillis(),
        scheduleAlarm: (CachedQuickNote) -> Boolean = { true },
    ): CachedQuickNote? {
        val qn = _state.value.quickNote
        val cleanText = qn.noteDraft.trim()
        if (cleanText.isEmpty()) {
            _state.update { it.copy(quickNote = it.quickNote.copy(error = "Enter a note first.")) }
            return null
        }
        val hours = if (qn.selectedDelayHours in QUICK_NOTE_DELAY_OPTIONS) qn.selectedDelayHours else 4
        val note = CachedQuickNote(
            noteId = "qn_${UUID.randomUUID().toString().replace("-", "").take(12)}",
            content = cleanText,
            delayHours = hours,
            createdAtMs = nowMs,
            remindAtMs = nowMs + hours.toLong() * 3_600_000L,
            fired = false,
        )
        cacheStore.upsertQuickNote(note)
        onQuickNotesChanged()
        val scheduled = scheduleAlarm(note)
        val refreshed = runCatching { cacheStore.listQuickNotes(includeFired = true) }.getOrDefault(listOf(note))
        _state.update { cur ->
            cur.copy(
                quickNote = QuickNoteUiState(
                    isOpen = false,
                    noteDraft = "",
                    selectedDelayHours = hours,
                    highlightedNoteId = null,
                    savedNotes = refreshed,
                    error = null,
                ),
                infoNotice = if (scheduled) {
                    "Quick note reminder set for ${hours}h (${formatReminderTargetLabel(note.remindAtMs, nowMs)})."
                } else {
                    "Quick note saved, but reminder alarm could not be scheduled."
                },
            )
        }
        return note
    }

    fun snoozeQuickNote1h(
        noteId: String,
        nowMs: Long = System.currentTimeMillis(),
        scheduleAlarm: (CachedQuickNote) -> Boolean = { true },
        cancelNotification: (String) -> Unit = {},
    ) {
        val existing = cacheStore.getQuickNote(noteId) ?: return
        val snoozed = existing.copy(
            delayHours = 1,
            remindAtMs = nowMs + 3_600_000L,
            fired = false,
        )
        cacheStore.upsertQuickNote(snoozed)
        onQuickNotesChanged()
        cancelNotification(noteId)
        scheduleAlarm(snoozed)
        val refreshed = runCatching { cacheStore.listQuickNotes(includeFired = true) }.getOrDefault(emptyList())
        _state.update { cur ->
            cur.copy(
                quickNote = cur.quickNote.copy(
                    highlightedNoteId = if (cur.quickNote.highlightedNoteId == noteId) null else cur.quickNote.highlightedNoteId,
                    savedNotes = refreshed,
                ),
                infoNotice = "Snoozed quick note for 1h.",
            )
        }
    }

    fun deleteQuickNote(
        noteId: String,
        cancelAlarm: (String) -> Unit = {},
        cancelNotification: (String) -> Unit = {},
    ) {
        cancelAlarm(noteId)
        cancelNotification(noteId)
        cacheStore.deleteQuickNote(noteId)
        onQuickNotesChanged()
        val refreshed = runCatching { cacheStore.listQuickNotes(includeFired = true) }.getOrDefault(emptyList())
        _state.update { cur ->
            cur.copy(
                quickNote = cur.quickNote.copy(
                    highlightedNoteId = if (cur.quickNote.highlightedNoteId == noteId) null else cur.quickNote.highlightedNoteId,
                    savedNotes = refreshed,
                ),
            )
        }
    }

    fun startNewChatFromQuickNote(noteId: String) {
        val note = cacheStore.getQuickNote(noteId)
            ?: _state.value.quickNote.savedNotes.firstOrNull { it.noteId == noteId }
            ?: return
        val defaultCwd = _state.value.selectedWorkspaceCwd
            ?: host.defaultCwd
            ?: _state.value.availableWorkspaces.firstOrNull()
            ?: ""
        _state.update { cur ->
            cur.copy(
                quickNote = cur.quickNote.copy(
                    isOpen = false,
                    highlightedNoteId = null,
                    error = null,
                ),
                showNewSessionSheet = true,
                newSessionForm = NewSessionFormState(
                    cwd = defaultCwd,
                    sourceQuickNoteId = note.noteId,
                    initialPrompt = note.content,
                    sendInitialPromptImmediately = false,
                ),
            )
        }
        if (_state.value.availableModels.isEmpty()) {
            scope.launch { refreshAvailableModelsInternal() }
        }
    }

    // ── New Session Sheet ───────────────────────────────────────────────────

    fun openNewSessionWithPrompt(initialPrompt: String) {
        val defaultCwd = _state.value.selectedWorkspaceCwd
            ?: host.defaultCwd
            ?: _state.value.availableWorkspaces.firstOrNull()
            ?: ""
        _state.update {
            it.copy(
                showNewSessionSheet = true,
                newSessionForm = NewSessionFormState(
                    cwd = defaultCwd,
                    initialPrompt = initialPrompt,
                    sendInitialPromptImmediately = false,
                ),
            )
        }
        if (_state.value.availableModels.isEmpty()) {
            scope.launch { refreshAvailableModelsInternal() }
        }
        scope.launch { refreshAvailableAgentsInternal() }
    }

    fun openNewSessionSheet() {
        val defaultCwd = _state.value.selectedWorkspaceCwd
            ?: host.defaultCwd
            ?: _state.value.availableWorkspaces.firstOrNull()
            ?: ""
        _state.update {
            it.copy(
                showNewSessionSheet = true,
                newSessionForm = NewSessionFormState(cwd = defaultCwd),
            )
        }
        if (_state.value.availableModels.isEmpty()) {
            scope.launch { refreshAvailableModelsInternal() }
        }
        scope.launch { refreshAvailableAgentsInternal() }
    }

    fun openNewSessionForAgent(agent: AgentItemDto) {
        val fallbackCwd = _state.value.selectedWorkspaceCwd
            ?: host.defaultCwd
            ?: _state.value.availableWorkspaces.firstOrNull()
            ?: ""
        val targetCwd = agent.workspace?.trim()?.ifEmpty { null }
            ?: agent.projectPath?.trim()?.ifEmpty { null }
            ?: fallbackCwd
        _state.update { cur ->
            val mergedAgents = if (cur.availableAgents.any { it.effectiveSlug == agent.effectiveSlug && it.scope == agent.scope }) {
                cur.availableAgents
            } else {
                listOf(agent) + cur.availableAgents
            }
            cur.copy(
                availableAgents = mergedAgents,
                showNewSessionSheet = true,
                newSessionForm = NewSessionFormState(
                    cwd = targetCwd,
                    addDirs = agent.extraDirs,
                    model = agent.defaultModel.orEmpty(),
                    thoughtLevel = agent.defaultThoughtLevel.orEmpty(),
                    agent = agent.effectiveSlug,
                    sandbox = agent.defaultSandbox,
                ),
            )
        }
        if (_state.value.availableModels.isEmpty()) {
            scope.launch { refreshAvailableModelsInternal() }
        }
        scope.launch { refreshAvailableAgentsInternal() }
    }

    fun selectAgentInNewSessionForm(agent: AgentItemDto?) {
        _state.update { cur ->
            val form = cur.newSessionForm
            if (agent == null) {
                cur.copy(newSessionForm = form.copy(agent = ""))
            } else {
                val targetCwd = agent.workspace?.trim()?.ifEmpty { null }
                    ?: agent.projectPath?.trim()?.ifEmpty { null }
                    ?: form.cwd
                cur.copy(
                    newSessionForm = form.copy(
                        agent = agent.effectiveSlug,
                        cwd = targetCwd,
                        addDirs = if (agent.extraDirs.isNotEmpty()) agent.extraDirs else form.addDirs,
                        model = agent.defaultModel?.trim()?.ifEmpty { null } ?: form.model,
                        thoughtLevel = agent.defaultThoughtLevel?.trim()?.ifEmpty { null } ?: form.thoughtLevel,
                        sandbox = agent.defaultSandbox,
                        error = null,
                    ),
                )
            }
        }
    }

    fun dismissNewSessionSheet() {
        _state.update {
            it.copy(
                showNewSessionSheet = false,
                folderPicker = FolderPickerState(),
            )
        }
    }

    // ── Host Folder Picker ──────────────────────────────────────────────────

    fun openFolderPicker(
        target: FolderPickerTarget = FolderPickerTarget.PRIMARY_CWD,
        initialPath: String? = null,
    ) {
        val candidate = (initialPath ?: when (target) {
            FolderPickerTarget.PRIMARY_CWD -> _state.value.newSessionForm.cwd
            FolderPickerTarget.EXTRA_DIR -> _state.value.newSessionForm.addDirDraft.ifBlank { _state.value.newSessionForm.cwd }
        }).trim().ifEmpty { null }
        _state.update { cur ->
            cur.copy(
                folderPicker = FolderPickerState(
                    isOpen = true,
                    targetField = target,
                    currentPath = candidate.orEmpty(),
                    showHidden = cur.folderPicker.showHidden,
                    isLoading = true,
                ),
            )
        }
        loadFolderPickerDirectory(path = candidate, allowDefaultFallback = true)
    }

    fun dismissFolderPicker() {
        _state.update { it.copy(folderPicker = it.folderPicker.copy(isOpen = false, error = null)) }
    }

    fun navigateFolderPicker(path: String) {
        val clean = path.trim()
        if (clean.isEmpty()) return
        _state.update { cur ->
            cur.copy(
                folderPicker = cur.folderPicker.copy(
                    currentPath = clean,
                    filterQuery = "",
                    isLoading = true,
                    error = null,
                ),
            )
        }
        loadFolderPickerDirectory(path = clean, allowDefaultFallback = false)
    }

    fun navigateFolderPickerUp() {
        val parent = _state.value.folderPicker.parentPath ?: return
        navigateFolderPicker(parent)
    }

    fun toggleFolderPickerShowHidden() {
        val nextShowHidden = !_state.value.folderPicker.showHidden
        val curPath = _state.value.folderPicker.currentPath.ifBlank { null }
        _state.update { cur ->
            cur.copy(
                folderPicker = cur.folderPicker.copy(
                    showHidden = nextShowHidden,
                    isLoading = true,
                    error = null,
                ),
            )
        }
        loadFolderPickerDirectory(path = curPath, allowDefaultFallback = false)
    }

    fun updateFolderPickerFilter(query: String) {
        _state.update { cur ->
            cur.copy(folderPicker = cur.folderPicker.copy(filterQuery = query))
        }
    }

    fun confirmFolderPickerSelection(selectedPath: String) {
        val clean = selectedPath.trim()
        if (clean.isEmpty()) return
        val target = _state.value.folderPicker.targetField
        _state.update { cur ->
            val updatedForm = when (target) {
                FolderPickerTarget.PRIMARY_CWD -> cur.newSessionForm.copy(cwd = clean, error = null)
                FolderPickerTarget.EXTRA_DIR -> cur.newSessionForm.copy(
                    addDirs = (cur.newSessionForm.addDirs + clean).distinct(),
                    addDirDraft = "",
                    error = null,
                )
            }
            cur.copy(
                newSessionForm = updatedForm,
                folderPicker = cur.folderPicker.copy(isOpen = false, error = null),
            )
        }
    }

    private fun loadFolderPickerDirectory(
        path: String?,
        allowDefaultFallback: Boolean,
    ) {
        val showHidden = _state.value.folderPicker.showHidden
        scope.launch {
            try {
                val res = supplementaryApi.listDirectories(path = path, showHidden = showHidden)
                _state.update { cur ->
                    cur.copy(
                        folderPicker = cur.folderPicker.copy(
                            currentPath = res.path,
                            parentPath = res.parentPath,
                            isCurrentGitRepo = res.isGitRepo,
                            shortcuts = res.shortcuts,
                            items = res.items,
                            isLoading = false,
                            error = null,
                        ),
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                if (allowDefaultFallback && !path.isNullOrBlank()) {
                    try {
                        val fallbackRes = supplementaryApi.listDirectories(path = null, showHidden = showHidden)
                        _state.update { cur ->
                            cur.copy(
                                folderPicker = cur.folderPicker.copy(
                                    currentPath = fallbackRes.path,
                                    parentPath = fallbackRes.parentPath,
                                    isCurrentGitRepo = fallbackRes.isGitRepo,
                                    shortcuts = fallbackRes.shortcuts,
                                    items = fallbackRes.items,
                                    isLoading = false,
                                    error = null,
                                ),
                            )
                        }
                        return@launch
                    } catch (ce2: CancellationException) {
                        throw ce2
                    } catch (_: Throwable) {
                        // Fall through to display original error
                    }
                }
                _state.update { cur ->
                    cur.copy(
                        folderPicker = cur.folderPicker.copy(
                            isLoading = false,
                            error = t.message ?: "Failed to load directories",
                        ),
                    )
                }
            }
        }
    }

    fun updateNewSessionForm(transform: (NewSessionFormState) -> NewSessionFormState) {
        _state.update { it.copy(newSessionForm = transform(it.newSessionForm)) }
    }

    fun addExtraDirectoryChip() {
        val draft = _state.value.newSessionForm.addDirDraft.trim()
        if (draft.isEmpty()) return
        _state.update { cur ->
            val updated = (cur.newSessionForm.addDirs + draft).distinct()
            cur.copy(newSessionForm = cur.newSessionForm.copy(addDirs = updated, addDirDraft = ""))
        }
    }

    fun removeExtraDirectoryChip(dir: String) {
        _state.update { cur ->
            cur.copy(newSessionForm = cur.newSessionForm.copy(addDirs = cur.newSessionForm.addDirs - dir))
        }
    }

    fun submitCreateSession(
        cancelQuickNoteAlarm: (String) -> Unit = {},
        cancelQuickNoteNotification: (String) -> Unit = {},
        onCreated: (String) -> Unit,
    ) {
        val form = _state.value.newSessionForm
        val cleanCwd = form.cwd.trim()
        if (cleanCwd.isEmpty()) {
            updateNewSessionForm { it.copy(error = "Workspace cwd is required.") }
            return
        }
        updateNewSessionForm { it.copy(isSubmitting = true, error = null) }
        scope.launch {
            try {
                val created = gatewayApi.createSession(
                    CreateSessionRequest(
                        cwd = cleanCwd,
                        addDirs = form.addDirs,
                        title = form.title.trim().ifEmpty { null },
                        model = form.model.trim().ifEmpty { null },
                        thoughtLevel = form.thoughtLevel.trim().ifEmpty { null },
                        mode = form.mode.trim().ifEmpty { null },
                        agent = form.agent.trim().ifEmpty { null },
                        sandbox = form.sandbox,
                        createWorktree = form.createWorktree,
                        worktreeBranch = form.worktreeBranch.trim().ifEmpty { null },
                    ),
                )
                cacheStore.upsertSession(created.toCachedSession(host.hostId))

                // Starting a chat for an active quick note cancels its reminder alarm & removes the note.
                val sourceNoteId = form.sourceQuickNoteId
                if (!sourceNoteId.isNullOrBlank()) {
                    cancelQuickNoteAlarm(sourceNoteId)
                    cancelQuickNoteNotification(sourceNoteId)
                    cacheStore.deleteQuickNote(sourceNoteId)
                }

                val cleanInitialPrompt = form.initialPrompt.trim()
                if (cleanInitialPrompt.isNotEmpty()) {
                    val sentImmediately = if (form.sendInitialPromptImmediately) {
                        runCatching {
                            gatewayApi.submitPrompt(
                                sessionId = created.sessionId,
                                body = SubmitPromptRequest(
                                    text = cleanInitialPrompt,
                                    enqueueIfBusy = true,
                                    autoResume = false,
                                    cwd = created.cwd.ifBlank { cleanCwd },
                                ),
                            )
                            true
                        }.getOrDefault(false)
                    } else {
                        false
                    }
                    if (!sentImmediately) {
                        cacheStore.saveComposerDraft(
                            CachedComposerDraft(
                                hostId = host.hostId,
                                sessionId = created.sessionId,
                                draftText = cleanInitialPrompt,
                                attachmentsJson = "[]",
                                updatedAt = Instant.now().toString(),
                            ),
                        )
                    }
                }

                val refreshedNotes = runCatching { cacheStore.listQuickNotes(includeFired = true) }.getOrDefault(emptyList())
                _state.update {
                    it.copy(
                        showNewSessionSheet = false,
                        newSessionForm = NewSessionFormState(cwd = host.defaultCwd.orEmpty()),
                        quickNote = it.quickNote.copy(savedNotes = refreshedNotes),
                        infoNotice = if (!sourceNoteId.isNullOrBlank()) {
                            "Started chat from quick note and cancelled its reminder."
                        } else {
                            it.infoNotice
                        },
                    )
                }
                refresh()
                onCreated(created.sessionId)
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                updateNewSessionForm {
                    it.copy(
                        isSubmitting = false,
                        error = t.message ?: "Failed to create session",
                    )
                }
            }
        }
    }

    fun onWebSocketFrame(frame: WsServerFrame) {
        when (frame) {
            is WsServerFrame.Event -> {
                when (frame.type) {
                    "presence_update" -> {
                        val arr = frame.payload["external_sessions"] as? JsonArray ?: return
                        val parsed = runCatching {
                            json.decodeFromJsonElement<List<ExternalSessionPresenceDto>>(arr)
                        }.getOrNull() ?: return
                        _state.update { it.copy(externalSessions = parsed) }
                    }
                    "session_started",
                    "session_status",
                    "session_info_update",
                    "session_closed",
                    "session_deleted",
                    "permission_requested",
                    "permission_resolved",
                    "question_requested",
                    "question_resolved",
                    "turn_completed",
                    -> {
                        hydrateFromCache()
                        val sid = frame.sessionId
                        if (sid != null) {
                            val cached = cacheStore.getSession(host.hostId, sid)
                            if (cached != null && cached.title.equals("Live Session", ignoreCase = true)) {
                                scheduleSilentRefresh()
                            }
                        }
                    }
                }
            }
            else -> Unit
        }
    }

    companion object {
        internal fun collectWorkspaces(cwds: List<String>, defaultCwd: String?): List<String> {
            val ordered = LinkedHashSet<String>()
            if (!defaultCwd.isNullOrBlank()) ordered += defaultCwd.trim()
            cwds.map { it.trim() }.filter { it.isNotEmpty() }.forEach { ordered += it }
            return ordered.toList()
        }
    }
}

internal fun CachedSession.toBrowserItem(): SessionBrowserItem = SessionBrowserItem(
    sessionId = sessionId,
    title = title,
    titleSource = titleSource,
    preview = preview,
    cwd = cwd,
    isLive = isLive,
    status = status,
    isPinned = isPinned,
    pinnedAt = pinnedAt,
    isArchived = isArchived,
    stepCount = lastSeq.toInt(),
    modelId = modelId,
    thoughtLevel = thoughtLevel,
    modeId = modeId,
    updatedAt = updatedAt,
)

internal fun SessionListItemDto.toBrowserItem(titleSource: String = "acp"): SessionBrowserItem =
    SessionBrowserItem(
        sessionId = sessionId,
        title = title.ifBlank { "Untitled Session" },
        titleSource = titleSource,
        preview = preview,
        cwd = cwd,
        isLive = isLive,
        status = status,
        isPinned = pinned,
        pinnedAt = pinnedAt,
        isArchived = archived,
        stepCount = stepCount,
        modelId = modelId,
        thoughtLevel = thoughtLevel,
        modeId = modeId,
        updatedAt = updatedAt,
    )

internal fun SessionListItemDto.toCachedSession(
    hostId: String,
    existing: CachedSession? = null,
): CachedSession = CachedSession(
    hostId = hostId,
    sessionId = sessionId,
    title = title.ifBlank {
        existing?.title?.takeIf { it.isNotBlank() && !it.equals("Live Session", ignoreCase = true) }
            ?: "Untitled Session"
    },
    titleSource = existing?.titleSource ?: "acp",
    preview = preview.ifBlank { existing?.preview.orEmpty() },
    cwd = cwd.ifBlank { existing?.cwd.orEmpty() },
    addDirsJson = existing?.addDirsJson ?: "[]",
    status = status,
    isLive = isLive,
    isPinned = pinned,
    pinnedAt = pinnedAt ?: if (pinned) existing?.pinnedAt else null,
    isArchived = archived,
    modelId = modelId ?: existing?.modelId,
    thoughtLevel = thoughtLevel ?: existing?.thoughtLevel,
    modeId = modeId ?: existing?.modeId,
    configJson = existing?.configJson ?: "[]",
    commandsJson = existing?.commandsJson ?: "[]",
    usedTokens = existing?.usedTokens ?: 0L,
    contextSize = existing?.contextSize ?: 0L,
    lastCursor = existing?.lastCursor ?: 0L,
    lastSeq = maxOf(existing?.lastSeq ?: 0L, stepCount.toLong()),
    updatedAt = updatedAt.ifBlank { existing?.updatedAt ?: Instant.now().toString() },
)

internal fun SessionSnapshotDto.toCachedSession(
    hostId: String,
    json: Json = NetworkModule.defaultJson,
    existing: CachedSession? = null,
): CachedSession {
    val modelVal = configOptions.firstOrNull { it.id == "model" }?.currentValue ?: existing?.modelId
    val thoughtVal = configOptions.firstOrNull { it.id == "thought_level" }?.currentValue ?: existing?.thoughtLevel
    val modeVal = configOptions.firstOrNull { it.id == "mode" }?.currentValue ?: existing?.modeId
    return CachedSession(
        hostId = hostId,
        sessionId = sessionId,
        title = title.ifBlank {
        existing?.title?.takeIf { it.isNotBlank() && !it.equals("Live Session", ignoreCase = true) }
            ?: "Untitled Session"
    },
        titleSource = titleSource,
        preview = existing?.preview.orEmpty(),
        cwd = cwd.ifBlank { existing?.cwd.orEmpty() },
        addDirsJson = json.encodeToString(addDirs),
        status = status,
        isLive = isLive,
        isPinned = pinned,
        pinnedAt = pinnedAt ?: if (pinned) existing?.pinnedAt else null,
        isArchived = archived,
        modelId = modelVal,
        thoughtLevel = thoughtVal,
        modeId = modeVal,
        configJson = json.encodeToString(configOptions),
        commandsJson = json.encodeToString(availableCommands),
        usedTokens = usage.used,
        contextSize = usage.size,
        lastCursor = maxOf(existing?.lastCursor ?: 0L, cursor),
        lastSeq = maxOf(existing?.lastSeq ?: 0L, seq),
        updatedAt = updatedAt.ifBlank { existing?.updatedAt ?: Instant.now().toString() },
    )
}

internal fun basenameOfPath(path: String): String {
    val clean = path.trimEnd('/')
    if (clean.isEmpty()) return "/"
    return File(clean).name.ifEmpty { clean }
}
