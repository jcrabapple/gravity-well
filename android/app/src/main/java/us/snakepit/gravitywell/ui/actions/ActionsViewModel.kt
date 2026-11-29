package us.snakepit.gravitywell.ui.actions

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
import us.snakepit.gravitywell.cache.CachedActionJob
import us.snakepit.gravitywell.cache.CachedActionRun
import us.snakepit.gravitywell.cache.CachedHost
import us.snakepit.gravitywell.cache.OfflineCacheStore
import us.snakepit.gravitywell.net.GatewayException
import us.snakepit.gravitywell.net.GatewayHttpException
import us.snakepit.gravitywell.net.NetworkModule
import us.snakepit.gravitywell.net.WsServerFrame

class ActionsController(
    private val host: CachedHost,
    private val api: ActionsApi,
    private val cacheStore: OfflineCacheStore,
    private val scope: CoroutineScope,
    private val json: Json = NetworkModule.defaultJson,
    private val initialActionsEnabled: Boolean = true,
) {
    private val _state = MutableStateFlow(
        ActionsUiState(
            actionsEnabled = initialActionsEnabled,
            jobForm = ActionJobFormState(cwd = host.defaultCwd.orEmpty()),
        ),
    )
    val state: StateFlow<ActionsUiState> = _state.asStateFlow()

    private var searchDebounceJob: Job? = null
    private var cronPreviewJob: Job? = null

    init {
        hydrateFromCache()
    }

    private fun hydrateFromCache() {
        val cachedJobs = cacheStore.listActionJobs(host.hostId).mapNotNull { row ->
            runCatching { json.decodeFromString<ActionJobDto>(row.payloadJson) }.getOrNull()
        }
        val cachedRuns = cacheStore.listActionRuns(host.hostId).mapNotNull { row ->
            runCatching { json.decodeFromString<ActionRunDto>(row.payloadJson) }.getOrNull()
        }
        if (cachedJobs.isNotEmpty() || cachedRuns.isNotEmpty()) {
            _state.update { it.copy(jobs = cachedJobs, runs = cachedRuns) }
        }
    }

    fun refreshSummaryOnly() {
        scope.launch {
            runCatching { api.getSummary() }
                .onSuccess { summary ->
                    _state.update {
                        it.copy(
                            actionsEnabled = summary.actionsEnabled,
                            summary = summary,
                        )
                    }
                }
        }
    }

    fun refreshAll() {
        scope.launch {
            _state.update { it.copy(isLoading = true, errorBanner = null) }
            try {
                val summary = api.getSummary()
                _state.update {
                    it.copy(
                        actionsEnabled = summary.actionsEnabled,
                        summary = summary,
                    )
                }
                if (!summary.actionsEnabled) {
                    _state.update { it.copy(isLoading = false) }
                    return@launch
                }
                val jobsResp = api.listJobs()
                val cur = _state.value
                val runsResp = api.listRuns(
                    view = cur.inboxFilter.apiView,
                    q = cur.searchQuery.trim().ifEmpty { null },
                    limit = 50,
                )
                val issuesResp = api.getIssues()
                val openId = activeOpenRunId ?: _state.value.selectedRun?.runId
                val refreshedOpenRun = if (!openId.isNullOrBlank()) {
                    runCatching { api.getRun(openId) }.getOrNull()
                } else {
                    null
                }

                persistJobsToCache(jobsResp.items)
                persistRunsToCache(runsResp.items, preserveExistingBody = true)
                if (refreshedOpenRun != null) {
                    persistRunsToCache(listOf(refreshedOpenRun), preserveExistingBody = false)
                }

                val mergedRuns = if (refreshedOpenRun != null) {
                    runsResp.items.map { if (it.runId == refreshedOpenRun.runId) refreshedOpenRun else it }
                } else {
                    runsResp.items
                }
                val mergedFailedRuns = if (refreshedOpenRun != null) {
                    issuesResp.failedRuns.map { if (it.runId == refreshedOpenRun.runId) refreshedOpenRun else it }
                } else {
                    issuesResp.failedRuns
                }

                _state.update { st ->
                    val currentOpenId = activeOpenRunId ?: st.selectedRun?.runId
                    st.copy(
                        isLoading = false,
                        actionsEnabled = jobsResp.actionsEnabled,
                        jobs = jobsResp.items,
                        runs = mergedRuns,
                        brokenJobs = issuesResp.brokenJobs,
                        failedRuns = mergedFailedRuns,
                        selectedRun = if (refreshedOpenRun != null && refreshedOpenRun.runId == currentOpenId) {
                            refreshedOpenRun
                        } else {
                            st.selectedRun
                        },
                    )
                }
            } catch (exc: Exception) {
                _state.update {
                    it.copy(
                        isLoading = false,
                        errorBanner = formatError(exc),
                    )
                }
            }
        }
    }

    fun selectSubTab(tab: ActionsSubTab) {
        _state.update { it.copy(subTab = tab) }
        refreshAll()
    }

    fun selectInboxFilter(filter: InboxFilter) {
        _state.update { it.copy(inboxFilter = filter) }
        refreshRunsOnly()
    }

    fun setSearchQuery(query: String) {
        _state.update { it.copy(searchQuery = query) }
        searchDebounceJob?.cancel()
        searchDebounceJob = scope.launch {
            delay(250L)
            refreshRunsOnly()
        }
    }

    private fun refreshRunsOnly() {
        scope.launch {
            val cur = _state.value
            if (!cur.actionsEnabled) return@launch
            try {
                val runsResp = api.listRuns(
                    view = cur.inboxFilter.apiView,
                    q = cur.searchQuery.trim().ifEmpty { null },
                    limit = 50,
                )
                persistRunsToCache(runsResp.items, preserveExistingBody = true)
                _state.update { it.copy(runs = runsResp.items, errorBanner = null) }
            } catch (exc: Exception) {
                _state.update { it.copy(errorBanner = formatError(exc)) }
            }
        }
    }

    @Volatile
    private var activeOpenRunId: String? = null

    fun openRun(runId: String) {
        val cleanId = runId.trim()
        if (cleanId.isEmpty()) return
        activeOpenRunId = cleanId
        // Show cached version immediately for offline support
        val cached = cacheStore.getActionRun(host.hostId, cleanId)?.let { row ->
            runCatching { json.decodeFromString<ActionRunDto>(row.payloadJson) }.getOrNull()
        } ?: _state.value.runs.firstOrNull { it.runId == cleanId }
            ?: _state.value.failedRuns.firstOrNull { it.runId == cleanId }

        if (cached != null) {
            _state.update {
                it.copy(
                    selectedRun = cached,
                    reportViewMode = ReportViewMode.REPORT,
                )
            }
        }

        scope.launch {
            try {
                val full = api.getRun(cleanId)
                val marked = if (!full.isRead) {
                    runCatching { api.updateRun(cleanId, UpdateRunTriageRequestDto(isRead = true)) }
                        .getOrDefault(full.copy(isRead = true))
                } else {
                    full
                }
                persistRunsToCache(listOf(marked))
                _state.update { st ->
                    st.copy(
                        selectedRun = if (activeOpenRunId == cleanId) marked else st.selectedRun,
                        runs = st.runs.map { if (it.runId == cleanId) marked else it },
                        failedRuns = st.failedRuns.map { if (it.runId == cleanId) marked else it },
                    )
                }
                refreshSummaryOnly()
            } catch (exc: Exception) {
                if (cached == null && activeOpenRunId == cleanId) {
                    _state.update { it.copy(errorBanner = formatError(exc)) }
                }
            }
        }
    }

    fun closeRunDetail() {
        activeOpenRunId = null
        _state.update { it.copy(selectedRun = null, reportViewMode = ReportViewMode.REPORT) }
    }

    fun setReportViewMode(mode: ReportViewMode) {
        _state.update { it.copy(reportViewMode = mode) }
    }

    fun toggleStarRun(run: ActionRunDto) {
        val nextStarred = !run.isStarred
        scope.launch {
            try {
                val updated = api.updateRun(run.runId, UpdateRunTriageRequestDto(isStarred = nextStarred))
                applyRunUpdate(updated)
            } catch (exc: Exception) {
                _state.update { it.copy(errorBanner = formatError(exc)) }
            }
        }
    }

    fun toggleArchiveRun(run: ActionRunDto) {
        val nextArchived = !run.isArchived
        scope.launch {
            try {
                val updated = api.updateRun(run.runId, UpdateRunTriageRequestDto(isArchived = nextArchived))
                applyRunUpdate(updated)
                if (nextArchived && _state.value.selectedRun?.runId == run.runId) {
                    _state.update { it.copy(selectedRun = null) }
                }
                refreshAll()
            } catch (exc: Exception) {
                _state.update { it.copy(errorBanner = formatError(exc)) }
            }
        }
    }

    fun retryRun(runId: String) {
        scope.launch {
            try {
                val newRun = api.retryRun(runId)
                _state.update { it.copy(noticeBanner = "Retrying ${newRun.jobName}…") }
                refreshAll()
            } catch (exc: Exception) {
                _state.update { it.copy(errorBanner = formatError(exc)) }
            }
        }
    }

    fun cancelRun(runId: String) {
        scope.launch {
            try {
                val updated = api.cancelRun(runId)
                applyRunUpdate(updated)
                refreshSummaryOnly()
            } catch (exc: Exception) {
                _state.update { it.copy(errorBanner = formatError(exc)) }
            }
        }
    }

    fun continueRunInChat(runId: String, onOpenSession: (String) -> Unit) {
        scope.launch {
            try {
                val snap = api.continueInChat(runId)
                _state.update { it.copy(selectedRun = null) }
                onOpenSession(snap.sessionId)
            } catch (exc: Exception) {
                _state.update { it.copy(errorBanner = formatError(exc)) }
            }
        }
    }

    // ── Job CRUD & Trigger ───────────────────────────────────────────────────

    fun openNewJobSheet() {
        val defaultForm = ActionJobFormState(
            cwd = host.defaultCwd.orEmpty(),
            cronExpr = "0 7 * * *",
            permissionPolicy = "auto_sandbox",
        )
        _state.update { it.copy(showJobEditorSheet = true, jobForm = defaultForm, errorBanner = null) }
        scheduleCronPreview(defaultForm.cronExpr, defaultForm.timezone)
    }

    fun openEditJobSheet(job: ActionJobDto) {
        val form = ActionJobFormState(
            editingJobId = job.jobId,
            name = job.name,
            description = job.description,
            triggerType = job.triggerType,
            cronExpr = job.cronExpr.orEmpty().ifBlank { "0 7 * * *" },
            timezone = job.timezone,
            runAt = job.runAt.orEmpty(),
            cwd = job.cwd.ifBlank { host.defaultCwd.orEmpty() },
            prompt = job.prompt,
            agent = job.agent.orEmpty(),
            model = job.model,
            thoughtLevel = job.thoughtLevel,
            sessionMode = job.sessionMode,
            permissionPolicy = job.permissionPolicy,
            quotaMin5hPercent = job.quotaMin5hPercent,
            quotaMinWeeklyPercent = job.quotaMinWeeklyPercent,
            priority = job.priority,
            gateCommandText = job.gateCommand.joinToString(" "),
            notifyOn = job.notifyOn,
        )
        _state.update { it.copy(showJobEditorSheet = true, jobForm = form, errorBanner = null) }
        if (form.triggerType == "cron") {
            scheduleCronPreview(form.cronExpr, form.timezone)
        }
    }

    fun dismissJobEditorSheet() {
        _state.update {
            it.copy(
                showJobEditorSheet = false,
                jobForm = it.jobForm.copy(errorMessage = null, isSubmitting = false),
            )
        }
    }

    fun updateJobForm(transform: (ActionJobFormState) -> ActionJobFormState) {
        val prev = _state.value.jobForm
        val transformed = transform(prev)
        val next = if (transformed.errorMessage == prev.errorMessage && prev.errorMessage != null) {
            transformed.copy(errorMessage = null)
        } else {
            transformed
        }
        _state.update { it.copy(jobForm = next) }
        if (next.triggerType == "cron" && (next.cronExpr != prev.cronExpr || next.timezone != prev.timezone)) {
            scheduleCronPreview(next.cronExpr, next.timezone)
        }
    }

    private fun scheduleCronPreview(cronExpr: String, tz: String) {
        cronPreviewJob?.cancel()
        if (cronExpr.isBlank()) return
        cronPreviewJob = scope.launch {
            delay(250L)
            runCatching {
                api.previewCron(CronPreviewRequestDto(cronExpr = cronExpr.trim(), timezone = tz.trim(), count = 3))
            }.onSuccess { preview ->
                _state.update { it.copy(jobForm = it.jobForm.copy(nextRunsPreview = preview.nextRuns)) }
            }.onFailure {
                _state.update { it.copy(jobForm = it.jobForm.copy(nextRunsPreview = emptyList())) }
            }
        }
    }

    fun submitJobForm() {
        val form = _state.value.jobForm
        if (form.name.isBlank() || form.prompt.isBlank()) {
            _state.update {
                it.copy(
                    jobForm = it.jobForm.copy(errorMessage = "Job name and prompt are required."),
                )
            }
            return
        }
        val gateTokens = form.gateCommandText
            .trim()
            .takeIf { it.isNotEmpty() }
            ?.split(Regex("\\s+"))
            .orEmpty()

        scope.launch {
            _state.update {
                it.copy(
                    jobForm = it.jobForm.copy(isSubmitting = true, errorMessage = null),
                    errorBanner = null,
                )
            }
            try {
                if (form.editingJobId == null) {
                    api.createJob(
                        CreateActionJobRequestDto(
                            name = form.name.trim(),
                            description = form.description.trim(),
                            triggerType = form.triggerType,
                            cronExpr = if (form.triggerType == "cron") form.cronExpr.trim() else null,
                            timezone = form.timezone.trim().ifBlank { "America/New_York" },
                            runAt = if (form.triggerType == "once") form.runAt.trim() else null,
                            cwd = form.cwd.trim().ifBlank { null },
                            prompt = form.prompt.trim(),
                            agent = form.agent.trim().ifBlank { null },
                            model = form.model.trim().ifBlank { "gemini-3.8-flash" },
                            thoughtLevel = form.thoughtLevel,
                            sessionMode = form.sessionMode,
                            permissionPolicy = form.permissionPolicy,
                            quotaMin5hPercent = form.quotaMin5hPercent,
                            quotaMinWeeklyPercent = form.quotaMinWeeklyPercent,
                            priority = form.priority,
                            gateCommand = gateTokens,
                            notifyOn = form.notifyOn,
                        ),
                    )
                } else {
                    api.updateJob(
                        form.editingJobId,
                        UpdateActionJobRequestDto(
                            name = form.name.trim(),
                            description = form.description.trim(),
                            triggerType = form.triggerType,
                            cronExpr = if (form.triggerType == "cron") form.cronExpr.trim() else null,
                            timezone = form.timezone.trim().ifBlank { "America/New_York" },
                            runAt = if (form.triggerType == "once") form.runAt.trim() else null,
                            cwd = form.cwd.trim().ifBlank { null },
                            prompt = form.prompt.trim(),
                            agent = form.agent.trim().ifBlank { null },
                            model = form.model.trim().ifBlank { "gemini-3.8-flash" },
                            thoughtLevel = form.thoughtLevel,
                            sessionMode = form.sessionMode,
                            permissionPolicy = form.permissionPolicy,
                            quotaMin5hPercent = form.quotaMin5hPercent,
                            quotaMinWeeklyPercent = form.quotaMinWeeklyPercent,
                            priority = form.priority,
                            gateCommand = gateTokens,
                            notifyOn = form.notifyOn,
                        ),
                    )
                }
                _state.update {
                    it.copy(
                        showJobEditorSheet = false,
                        jobForm = it.jobForm.copy(isSubmitting = false, errorMessage = null),
                        noticeBanner = if (form.editingJobId == null) "Action created." else "Action updated.",
                    )
                }
                refreshAll()
            } catch (exc: Exception) {
                val errMsg = formatError(exc)
                _state.update {
                    it.copy(
                        jobForm = it.jobForm.copy(isSubmitting = false, errorMessage = errMsg),
                        errorBanner = errMsg,
                    )
                }
            }
        }
    }

    fun toggleJobEnabled(job: ActionJobDto, enabled: Boolean) {
        scope.launch {
            try {
                api.updateJob(job.jobId, UpdateActionJobRequestDto(enabled = enabled))
                refreshAll()
            } catch (exc: Exception) {
                _state.update { it.copy(errorBanner = formatError(exc)) }
            }
        }
    }

    fun runJobNow(job: ActionJobDto) {
        scope.launch {
            try {
                api.triggerJob(job.jobId, TriggerJobRequestDto(triggerSource = "manual", bypassGate = true))
                _state.update { it.copy(noticeBanner = "Started '${job.name}'…") }
                refreshAll()
            } catch (exc: Exception) {
                _state.update { it.copy(errorBanner = formatError(exc)) }
            }
        }
    }

    fun requestDeleteJob(job: ActionJobDto) {
        _state.update { it.copy(confirmDeleteJob = job) }
    }

    fun cancelDeleteJob() {
        _state.update { it.copy(confirmDeleteJob = null) }
    }

    fun confirmDeleteJob() {
        val target = _state.value.confirmDeleteJob ?: return
        scope.launch {
            try {
                api.deleteJob(target.jobId)
                _state.update { it.copy(confirmDeleteJob = null, noticeBanner = "Deleted '${target.name}'.") }
                refreshAll()
            } catch (exc: Exception) {
                _state.update { it.copy(confirmDeleteJob = null, errorBanner = formatError(exc)) }
            }
        }
    }

    fun dismissBanners() {
        _state.update { it.copy(noticeBanner = null, errorBanner = null) }
    }

    // ── Live WebSocket Events ────────────────────────────────────────────────

    fun onWebSocketFrame(frame: WsServerFrame.Event) {
        if (frame.type == "action_run_started" ||
            frame.type == "action_run_updated" ||
            frame.type == "action_job_updated"
        ) {
            refreshAll()
        }
    }

    // ── Helpers ──────────────────────────────────────────────────────────────

    private fun applyRunUpdate(updated: ActionRunDto) {
        persistRunsToCache(listOf(updated))
        _state.update { st ->
            st.copy(
                selectedRun = if (st.selectedRun?.runId == updated.runId) updated else st.selectedRun,
                runs = st.runs.map { if (it.runId == updated.runId) updated else it },
                failedRuns = st.failedRuns.map { if (it.runId == updated.runId) updated else it },
            )
        }
    }

    private fun persistJobsToCache(items: List<ActionJobDto>) {
        runCatching {
            cacheStore.replaceActionJobs(
                host.hostId,
                items.map { job ->
                    CachedActionJob(
                        hostId = host.hostId,
                        jobId = job.jobId,
                        name = job.name,
                        enabled = job.enabled,
                        triggerType = job.triggerType,
                        payloadJson = json.encodeToString(job),
                        updatedAt = job.updatedAt,
                    )
                },
            )
        }
    }

    private fun persistRunsToCache(
        items: List<ActionRunDto>,
        preserveExistingBody: Boolean = false,
    ) {
        if (items.isEmpty()) return
        runCatching {
            cacheStore.upsertActionRuns(
                host.hostId,
                items.map { run ->
                    val effectiveRun = if (preserveExistingBody &&
                        run.reportMarkdown.isEmpty() &&
                        run.diffVsPrevious == null &&
                        run.gateOutputExcerpt == null
                    ) {
                        val existing = cacheStore.getActionRun(host.hostId, run.runId)?.let { row ->
                            runCatching { json.decodeFromString<ActionRunDto>(row.payloadJson) }.getOrNull()
                        }
                        if (existing != null && (
                                existing.reportMarkdown.isNotEmpty() ||
                                    existing.diffVsPrevious != null ||
                                    existing.gateOutputExcerpt != null
                                )
                        ) {
                            run.copy(
                                reportMarkdown = existing.reportMarkdown,
                                diffVsPrevious = existing.diffVsPrevious,
                                gateOutputExcerpt = existing.gateOutputExcerpt,
                            )
                        } else {
                            run
                        }
                    } else {
                        run
                    }
                    CachedActionRun(
                        hostId = host.hostId,
                        runId = effectiveRun.runId,
                        jobId = effectiveRun.jobId,
                        jobName = effectiveRun.jobName,
                        status = effectiveRun.status,
                        attentionLevel = effectiveRun.attentionLevel,
                        isRead = effectiveRun.isRead,
                        isStarred = effectiveRun.isStarred,
                        isArchived = effectiveRun.isArchived,
                        payloadJson = json.encodeToString(effectiveRun),
                        startedAt = effectiveRun.startedAt,
                    )
                },
            )
        }
    }

    private fun formatError(exc: Exception): String = when (exc) {
        is GatewayHttpException -> exc.message.ifBlank { "Gateway error (${exc.status})" }
        is GatewayException -> exc.message.ifBlank { "Gateway error" }
        else -> exc.message ?: "Request failed."
    }
}
