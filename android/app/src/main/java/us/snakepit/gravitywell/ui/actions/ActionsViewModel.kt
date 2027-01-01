package us.snakepit.gravitywell.ui.actions

import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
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
import us.snakepit.gravitywell.cache.CachedActionSummary
import us.snakepit.gravitywell.cache.CachedHost
import us.snakepit.gravitywell.cache.OfflineCacheStore
import us.snakepit.gravitywell.net.ErrorBannerState
import us.snakepit.gravitywell.net.ErrorRecoveryAction
import us.snakepit.gravitywell.net.GatewayErrorMapper
import us.snakepit.gravitywell.net.GatewayHttpException
import us.snakepit.gravitywell.net.NetworkModule
import us.snakepit.gravitywell.net.WsServerFrame
import us.snakepit.gravitywell.ui.deck.ControlDeckValidation
import us.snakepit.gravitywell.ui.deck.EcosystemApi
import us.snakepit.gravitywell.ui.sessions.FolderPickerState
import us.snakepit.gravitywell.ui.sessions.FolderPickerTarget
import us.snakepit.gravitywell.ui.sessions.SessionSupplementaryApi

class ActionsController(
    private val host: CachedHost,
    private val api: ActionsApi,
    private val cacheStore: OfflineCacheStore,
    private val scope: CoroutineScope,
    private val json: Json = NetworkModule.defaultJson,
    private val initialActionsEnabled: Boolean = true,
    private val ecosystemApi: EcosystemApi? = null,
    private val supplementaryApi: SessionSupplementaryApi? = null,
    private val onEcosystemChanged: () -> Unit = {},
    private val onActionsPersisted: () -> Unit = {},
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
    private var lastFailedAction: (() -> Unit)? = null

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
        val cachedSummary = cacheStore.getActionSummary(host.hostId)?.let { row ->
            runCatching { json.decodeFromString<ActionsSummaryDto>(row.payloadJson) }.getOrNull()
        }
        if (cachedJobs.isNotEmpty() || cachedRuns.isNotEmpty() || cachedSummary != null) {
            _state.update {
                it.copy(
                    jobs = cachedJobs,
                    runs = cachedRuns,
                    summary = cachedSummary ?: it.summary,
                    actionsEnabled = cachedSummary?.actionsEnabled ?: it.actionsEnabled,
                )
            }
        }
    }

    fun refreshSummaryOnly() {
        scope.launch {
            runCatching { api.getSummary() }
                .onSuccess { summary ->
                    persistSummaryToCache(summary)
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
                persistSummaryToCache(summary)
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

                val isUnfilteredInbox = cur.inboxFilter == InboxFilter.INBOX && cur.searchQuery.isBlank()
                persistJobsToCache(jobsResp.items)
                persistRunsToCache(
                    runsResp.items,
                    preserveExistingBody = true,
                    replaceAll = isUnfilteredInbox,
                )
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
                        errorBanner = mapBannerError(exc) { refreshAll() },
                    )
                }
            }
        }
    }

    fun selectSubTab(tab: ActionsSubTab) {
        _state.update { it.copy(subTab = tab) }
        if (tab == ActionsSubTab.BUNDLES) {
            refreshBundles()
        } else {
            refreshAll()
        }
    }

    // ── Workflow Bundles ────────────────────────────────────────────────────

    fun refreshBundles() {
        val eco = ecosystemApi ?: return
        scope.launch {
            _state.update { it.copy(bundlesLoading = true, errorBanner = null) }
            try {
                val resp = eco.listBundles()
                _state.update { st ->
                    val updatedSelected = st.selectedBundle?.let { sel ->
                        resp.items.firstOrNull { it.id == sel.id }
                    }
                    st.copy(
                        bundlesLoading = false,
                        actionsEnabled = resp.actionsEnabled || st.actionsEnabled,
                        bundles = resp.items,
                        selectedBundle = updatedSelected,
                    )
                }
            } catch (exc: Exception) {
                _state.update {
                    it.copy(
                        bundlesLoading = false,
                        errorBanner = mapBannerError(exc) { refreshBundles() },
                    )
                }
            }
        }
    }

    fun setBundleSearchQuery(query: String) {
        _state.update { it.copy(bundleSearchQuery = query) }
    }

    fun selectBundleCategory(filter: BundleCategoryFilter) {
        _state.update { it.copy(bundleCategoryFilter = filter) }
    }

    fun openBundleDetail(bundle: WorkflowBundleDto) {
        val actionsOn = _state.value.actionsEnabled
        _state.update {
            it.copy(
                selectedBundle = bundle,
                bundleApplyDraft = BundleApplyDraftState(
                    selectedAgents = bundle.agents.map { a -> a.slug }.toSet(),
                    selectedSkills = bundle.skills.map { s -> s.slug }.toSet(),
                    selectedRules = bundle.rules.map { r -> r.slug }.toSet(),
                    selectedPlugins = bundle.plugins.map { p -> p.name }.toSet(),
                    selectedActionJobs = if (actionsOn) {
                        bundle.actionJobs.map { j -> j.id }.toSet()
                    } else {
                        emptySet()
                    },
                    enableActionJobs = false,
                    overwriteExisting = false,
                ),
            )
        }
    }

    fun dismissBundleDetail() {
        _state.update {
            it.copy(
                selectedBundle = null,
                bundleApplyDraft = BundleApplyDraftState(),
            )
        }
    }

    fun updateBundleApplyDraft(transform: (BundleApplyDraftState) -> BundleApplyDraftState) {
        _state.update { st ->
            st.copy(bundleApplyDraft = transform(st.bundleApplyDraft).copy(errorMessage = null))
        }
    }

    fun applySelectedBundle() {
        val eco = ecosystemApi ?: return
        val bundle = _state.value.selectedBundle ?: return
        val draft = _state.value.bundleApplyDraft
        if (draft.selectedTotalCount == 0) {
            updateBundleApplyDraft { it.copy(errorMessage = "Select at least one component to apply.") }
            return
        }
        scope.launch {
            _state.update {
                it.copy(
                    bundleApplyDraft = it.bundleApplyDraft.copy(
                        isBusy = true,
                        errorMessage = null,
                        statusMessage = null,
                    ),
                )
            }
            try {
                val res = eco.applyBundle(
                    bundleId = bundle.id,
                    body = ApplyBundleRequestDto(
                        includeAgents = draft.selectedAgents.toList(),
                        includeSkills = draft.selectedSkills.toList(),
                        includeRules = draft.selectedRules.toList(),
                        includePlugins = draft.selectedPlugins.toList(),
                        includeActionJobs = draft.selectedActionJobs.toList(),
                        enableActionJobs = draft.enableActionJobs,
                        overwriteExisting = draft.overwriteExisting,
                        workspace = host.defaultCwd?.ifBlank { null },
                    ),
                )
                val summaryMsg = buildString {
                    append("Applied '${res.bundle.name}': ${res.applied.size} installed")
                    if (res.skipped.isNotEmpty()) append(", ${res.skipped.size} kept existing")
                    if (res.errors.isNotEmpty()) append(", ${res.errors.size} error(s)")
                    append(".")
                }
                _state.update { st ->
                    st.copy(
                        bundles = st.bundles.map { if (it.id == res.bundle.id) res.bundle else it },
                        selectedBundle = res.bundle,
                        bundleApplyDraft = st.bundleApplyDraft.copy(
                            isBusy = false,
                            statusMessage = summaryMsg,
                            errorMessage = res.errors.firstOrNull(),
                        ),
                        noticeBanner = summaryMsg,
                    )
                }
                onEcosystemChanged()
                if (_state.value.actionsEnabled && draft.selectedActionJobs.isNotEmpty()) {
                    refreshSummaryOnly()
                    runCatching { api.listJobs() }.onSuccess { jobsResp ->
                        persistJobsToCache(jobsResp.items)
                        _state.update { it.copy(jobs = jobsResp.items) }
                    }
                }
            } catch (exc: Exception) {
                _state.update { st ->
                    st.copy(
                        bundleApplyDraft = st.bundleApplyDraft.copy(
                            isBusy = false,
                            errorMessage = formatError(exc),
                        ),
                    )
                }
            }
        }
    }

    fun requestRemoveBundle(bundle: WorkflowBundleDto) {
        _state.update { it.copy(confirmRemoveBundle = bundle) }
    }

    fun cancelRemoveBundle() {
        _state.update { it.copy(confirmRemoveBundle = null) }
    }

    fun confirmRemoveBundle() {
        val eco = ecosystemApi ?: return
        val target = _state.value.confirmRemoveBundle ?: return
        _state.update { it.copy(confirmRemoveBundle = null) }
        scope.launch {
            _state.update {
                it.copy(
                    bundleApplyDraft = it.bundleApplyDraft.copy(isBusy = true, errorMessage = null),
                )
            }
            try {
                val res = eco.removeBundle(target.id)
                val msg = "Removed '${res.bundle.name}' (${res.removed.size} item(s) cleaned up)."
                _state.update { st ->
                    st.copy(
                        bundles = st.bundles.map { if (it.id == res.bundle.id) res.bundle else it },
                        selectedBundle = if (st.selectedBundle?.id == res.bundle.id) res.bundle else st.selectedBundle,
                        bundleApplyDraft = st.bundleApplyDraft.copy(isBusy = false, statusMessage = msg),
                        noticeBanner = msg,
                    )
                }
                onEcosystemChanged()
                if (_state.value.actionsEnabled) {
                    refreshSummaryOnly()
                    runCatching { api.listJobs() }.onSuccess { jobsResp ->
                        persistJobsToCache(jobsResp.items)
                        _state.update { it.copy(jobs = jobsResp.items) }
                    }
                }
            } catch (exc: Exception) {
                val banner = mapBannerError(exc) { refreshBundles() }
                _state.update { st ->
                    st.copy(
                        bundleApplyDraft = st.bundleApplyDraft.copy(isBusy = false, errorMessage = banner.message),
                        errorBanner = banner,
                    )
                }
            }
        }
    }

    fun exportBundleAsPlugin(bundle: WorkflowBundleDto) {
        val eco = ecosystemApi ?: return
        scope.launch {
            _state.update {
                it.copy(
                    bundleApplyDraft = it.bundleApplyDraft.copy(isBusy = true, errorMessage = null),
                )
            }
            try {
                val res = eco.exportBundlePlugin(bundle.id)
                val msg = "Exported plugin to ${res.pluginPath} (${res.files.size} files)."
                _state.update { st ->
                    st.copy(
                        bundleApplyDraft = st.bundleApplyDraft.copy(isBusy = false, statusMessage = msg),
                        noticeBanner = msg,
                    )
                }
            } catch (exc: Exception) {
                val banner = mapBannerError(exc) { exportBundleAsPlugin(bundle) }
                _state.update { st ->
                    st.copy(
                        bundleApplyDraft = st.bundleApplyDraft.copy(isBusy = false, errorMessage = banner.message),
                        errorBanner = banner,
                    )
                }
            }
        }
    }

    fun openPackBundleSheet() {
        val eco = ecosystemApi ?: return
        _state.update {
            it.copy(
                showPackBundleSheet = true,
                packBundleForm = PackBundleFormState(isLoadingInventory = true),
            )
        }
        scope.launch {
            val agentsDef = async { runCatching { eco.listAgents() } }
            val skillsDef = async { runCatching { eco.listSkills() } }
            val rulesDef = async { runCatching { eco.listRules() } }
            val pluginsDef = async { runCatching { eco.listPlugins() } }
            val jobsDef = async {
                if (_state.value.actionsEnabled) runCatching { api.listJobs() } else Result.success(ActionJobsListResponse())
            }

            val agents = agentsDef.await().getOrNull()?.items
                .orEmpty()
                .filter { it.editable }
                .map { it.effectiveSlug to it.friendlyName }
            val skills = skillsDef.await().getOrNull()?.items
                .orEmpty()
                .filter { it.editable }
                .map { it.slug to it.name.ifBlank { it.slug } }
            val rules = rulesDef.await().getOrNull()?.items
                .orEmpty()
                .filter { it.slug != "gemini-global" }
                .map { it.slug to it.filename.ifBlank { it.slug } }
            val plugins = pluginsDef.await().getOrNull()
                ?.let(ControlDeckValidation::mergePluginCatalog)
                .orEmpty()
                .filterNot { it.builtin }
                .map { it.name to it.displayName.ifBlank { it.name } }
            val jobs = jobsDef.await().getOrNull()?.items
                .orEmpty()
                .map { it.jobId to it.name }

            _state.update { st ->
                st.copy(
                    packBundleForm = st.packBundleForm.copy(
                        isLoadingInventory = false,
                        availableAgents = agents,
                        availableSkills = skills,
                        availableRules = rules,
                        availablePlugins = plugins,
                        availableActionJobs = jobs,
                    ),
                )
            }
        }
    }

    fun dismissPackBundleSheet() {
        _state.update { it.copy(showPackBundleSheet = false) }
    }

    fun updatePackBundleForm(transform: (PackBundleFormState) -> PackBundleFormState) {
        _state.update { st ->
            st.copy(packBundleForm = transform(st.packBundleForm).copy(errorMessage = null))
        }
    }

    fun submitPackBundleForm() {
        val eco = ecosystemApi ?: return
        val form = _state.value.packBundleForm
        val cleanName = form.name.trim()
        val derivedId = form.id.trim().ifEmpty { ControlDeckValidation.slugifyAgentName(cleanName) }
        if (cleanName.isEmpty() || !ControlDeckValidation.isValidAgentSlug(derivedId)) {
            updatePackBundleForm { it.copy(errorMessage = "Enter a valid bundle name (and lowercase ID).") }
            return
        }
        if (form.selectedTotalCount == 0) {
            updatePackBundleForm { it.copy(errorMessage = "Pick at least one agent, skill, rule, plugin, or job to pack.") }
            return
        }
        scope.launch {
            updatePackBundleForm { it.copy(isSubmitting = true, errorMessage = null) }
            try {
                val created = eco.packCustomBundle(
                    PackCustomBundleRequestDto(
                        id = derivedId,
                        name = cleanName,
                        tagline = form.tagline.trim(),
                        description = form.description.trim(),
                        icon = form.icon,
                        color = form.color,
                        agentSlugs = form.selectedAgents.toList(),
                        skillSlugs = form.selectedSkills.toList(),
                        ruleSlugs = form.selectedRules.toList(),
                        pluginNames = form.selectedPlugins.toList(),
                        actionJobIds = form.selectedActionJobs.toList(),
                    ),
                )
                _state.update { st ->
                    val replaced = st.bundles.filterNot { it.id == created.id } + created
                    st.copy(
                        showPackBundleSheet = false,
                        packBundleForm = PackBundleFormState(),
                        bundles = replaced,
                        noticeBanner = "Packed custom bundle '${created.name}'.",
                    )
                }
            } catch (exc: Exception) {
                updatePackBundleForm { it.copy(isSubmitting = false, errorMessage = formatError(exc)) }
            }
        }
    }

    fun requestDeleteCustomBundle(bundle: WorkflowBundleDto) {
        if (bundle.builtin) return
        _state.update { it.copy(confirmDeleteCustomBundle = bundle) }
    }

    fun cancelDeleteCustomBundle() {
        _state.update { it.copy(confirmDeleteCustomBundle = null) }
    }

    fun confirmDeleteCustomBundle() {
        val eco = ecosystemApi ?: return
        val target = _state.value.confirmDeleteCustomBundle ?: return
        _state.update { it.copy(confirmDeleteCustomBundle = null) }
        scope.launch {
            try {
                eco.deleteCustomBundle(target.id)
                _state.update { st ->
                    st.copy(
                        bundles = st.bundles.filterNot { it.id == target.id },
                        selectedBundle = if (st.selectedBundle?.id == target.id) null else st.selectedBundle,
                        noticeBanner = "Deleted custom bundle '${target.name}'.",
                    )
                }
            } catch (exc: Exception) {
                _state.update { it.copy(errorBanner = mapBannerError(exc) { refreshBundles() }) }
            }
        }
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
                _state.update { it.copy(errorBanner = mapBannerError(exc) { refreshRunsOnly() }) }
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
                    _state.update { it.copy(errorBanner = mapBannerError(exc) { openRun(cleanId) }) }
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
                _state.update { it.copy(errorBanner = mapBannerError(exc) { toggleStarRun(run) }) }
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
                _state.update { it.copy(errorBanner = mapBannerError(exc) { toggleArchiveRun(run) }) }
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
                _state.update { it.copy(errorBanner = mapBannerError(exc) { retryRun(runId) }) }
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
                _state.update { it.copy(errorBanner = mapBannerError(exc) { cancelRun(runId) }) }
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
                _state.update {
                    it.copy(errorBanner = mapBannerError(exc) { continueRunInChat(runId, onOpenSession) })
                }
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
        _state.update {
            it.copy(
                showJobEditorSheet = true,
                jobForm = defaultForm,
                folderPicker = FolderPickerState(),
                errorBanner = null,
            )
        }
        scheduleCronPreview(defaultForm.cronExpr, defaultForm.timezone)
        loadEditorCatalogs()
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
        _state.update {
            it.copy(
                showJobEditorSheet = true,
                jobForm = form,
                folderPicker = FolderPickerState(),
                errorBanner = null,
            )
        }
        if (form.triggerType == "cron") {
            scheduleCronPreview(form.cronExpr, form.timezone)
        }
        loadEditorCatalogs()
    }

    private fun loadEditorCatalogs() {
        val eco = ecosystemApi ?: return
        scope.launch {
            try {
                val res = eco.listModels()
                val defaultModel = res.gatewayDefaultModel?.trim()?.ifEmpty { null }
                    ?: res.defaultModelId?.trim()?.ifEmpty { null }
                _state.update {
                    it.copy(
                        availableModels = res.items,
                        gatewayDefaultModel = defaultModel,
                        modelsLoadFailed = false,
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                _state.update { it.copy(modelsLoadFailed = true) }
            }
        }
        scope.launch {
            try {
                val res = eco.listAgents()
                _state.update { it.copy(availableAgents = res.items) }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                // Keep any previously loaded agents; do not block editing
            }
        }
    }

    fun dismissJobEditorSheet() {
        cronPreviewJob?.cancel()
        _state.update {
            it.copy(
                showJobEditorSheet = false,
                folderPicker = FolderPickerState(),
                jobForm = it.jobForm.copy(errorMessage = null, isSubmitting = false),
            )
        }
    }

    fun openFolderPicker() {
        val candidate = _state.value.jobForm.cwd.trim().ifEmpty { host.defaultCwd?.trim()?.ifEmpty { null } }
        _state.update { cur ->
            cur.copy(
                folderPicker = FolderPickerState(
                    isOpen = true,
                    targetField = FolderPickerTarget.PRIMARY_CWD,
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
        _state.update { cur ->
            cur.copy(
                jobForm = cur.jobForm.copy(cwd = clean, errorMessage = null),
                folderPicker = cur.folderPicker.copy(isOpen = false, error = null),
            )
        }
    }

    private fun loadFolderPickerDirectory(
        path: String?,
        allowDefaultFallback: Boolean,
    ) {
        val supp = supplementaryApi
        if (supp == null) {
            _state.update { cur ->
                cur.copy(
                    folderPicker = cur.folderPicker.copy(
                        isLoading = false,
                        error = "Host folder browser is unavailable.",
                    ),
                )
            }
            return
        }
        val showHidden = _state.value.folderPicker.showHidden
        scope.launch {
            try {
                val res = supp.listDirectories(path = path, showHidden = showHidden)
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
                        val fallbackRes = supp.listDirectories(path = null, showHidden = showHidden)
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

    fun updateJobForm(transform: (ActionJobFormState) -> ActionJobFormState) {
        val prev = _state.value.jobForm
        val transformed = transform(prev)
        val clearedError = if (transformed.errorMessage == prev.errorMessage && prev.errorMessage != null) {
            transformed.copy(errorMessage = null)
        } else {
            transformed
        }
        val next = when {
            clearedError.triggerType != "cron" -> clearedError.copy(cronError = null, nextRunsPreview = emptyList())
            clearedError.cronExpr.isBlank() -> clearedError.copy(cronError = null, nextRunsPreview = emptyList())
            else -> clearedError
        }
        _state.update { it.copy(jobForm = next) }
        if (next.triggerType != "cron") {
            cronPreviewJob?.cancel()
        } else if (next.cronExpr != prev.cronExpr || next.timezone != prev.timezone || prev.triggerType != "cron") {
            scheduleCronPreview(next.cronExpr, next.timezone)
        }
    }

    private fun scheduleCronPreview(cronExpr: String, tz: String) {
        cronPreviewJob?.cancel()
        if (cronExpr.isBlank()) {
            _state.update { it.copy(jobForm = it.jobForm.copy(nextRunsPreview = emptyList(), cronError = null)) }
            return
        }
        cronPreviewJob = scope.launch {
            delay(250L)
            try {
                val preview = api.previewCron(
                    CronPreviewRequestDto(
                        cronExpr = cronExpr.trim(),
                        timezone = tz.trim().ifBlank { "UTC" },
                        count = 3,
                    ),
                )
                _state.update {
                    it.copy(
                        jobForm = it.jobForm.copy(
                            nextRunsPreview = preview.nextRuns,
                            cronError = null,
                        ),
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (exc: Exception) {
                val inlineCronError = if (
                    exc is GatewayHttpException &&
                    (exc.status == 400 || exc.status == 422) &&
                    exc.message.isNotBlank()
                ) {
                    exc.message
                } else {
                    formatError(exc)
                }
                _state.update {
                    it.copy(
                        jobForm = it.jobForm.copy(
                            nextRunsPreview = emptyList(),
                            cronError = inlineCronError,
                        ),
                    )
                }
            }
        }
    }

    fun submitJobForm() {
        val form = _state.value.jobForm
        if (form.isSubmitting) return
        if (form.name.isBlank() || form.prompt.isBlank()) {
            _state.update {
                it.copy(
                    jobForm = it.jobForm.copy(errorMessage = "Job name and prompt are required."),
                )
            }
            return
        }
        val cronErr = form.effectiveCronError
        if (cronErr != null) {
            _state.update {
                it.copy(
                    jobForm = it.jobForm.copy(errorMessage = cronErr),
                )
            }
            return
        }
        val runAtErr = form.effectiveRunAtError
        if (runAtErr != null) {
            _state.update {
                it.copy(
                    jobForm = it.jobForm.copy(errorMessage = runAtErr),
                )
            }
            return
        }
        val gateTokens = form.gateCommandText
            .trim()
            .takeIf { it.isNotEmpty() }
            ?.split(Regex("\\s+"))
            .orEmpty()
        val effectiveModel = form.model.trim().ifBlank { _state.value.gatewayDefaultModel?.trim().orEmpty() }.ifBlank { null }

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
                            model = effectiveModel,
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
                            model = effectiveModel,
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
                val banner = mapBannerError(exc) { submitJobForm() }
                val formError = if (exc is GatewayHttpException && exc.status == 400 && exc.message.isNotBlank()) {
                    exc.message
                } else {
                    banner.message
                }
                _state.update {
                    it.copy(
                        jobForm = it.jobForm.copy(isSubmitting = false, errorMessage = formError),
                        errorBanner = banner,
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
                _state.update { it.copy(errorBanner = mapBannerError(exc) { toggleJobEnabled(job, enabled) }) }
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
                _state.update { it.copy(errorBanner = mapBannerError(exc) { runJobNow(job) }) }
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
                _state.update {
                    it.copy(confirmDeleteJob = null, errorBanner = mapBannerError(exc) { refreshAll() })
                }
            }
        }
    }

    fun dismissBanners() {
        lastFailedAction = null
        _state.update { it.copy(noticeBanner = null, errorBanner = null) }
    }

    fun retryLastAction() {
        val action = lastFailedAction
        lastFailedAction = null
        _state.update { it.copy(errorBanner = null) }
        if (action != null) {
            action()
        } else {
            refreshAll()
        }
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
            onActionsPersisted()
        }
    }

    private fun persistSummaryToCache(summary: ActionsSummaryDto) {
        runCatching {
            cacheStore.saveActionSummary(
                CachedActionSummary(
                    hostId = host.hostId,
                    payloadJson = json.encodeToString(summary),
                    fetchedAt = Instant.now().toString(),
                ),
            )
            onActionsPersisted()
        }
    }

    private fun persistRunsToCache(
        items: List<ActionRunDto>,
        preserveExistingBody: Boolean = false,
        replaceAll: Boolean = false,
    ) {
        if (items.isEmpty() && !replaceAll) return
        runCatching {
            val cachedRows = items.map { run ->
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
            }
            if (replaceAll) {
                cacheStore.replaceActionRuns(host.hostId, cachedRows)
            } else {
                cacheStore.upsertActionRuns(host.hostId, cachedRows)
            }
            onActionsPersisted()
        }
    }

    private fun mapBannerError(
        exc: Throwable,
        retryAction: (() -> Unit)? = null,
    ): ErrorBannerState {
        val banner = GatewayErrorMapper.map(exc)
        lastFailedAction = if (banner.action == ErrorRecoveryAction.RETRY) retryAction else null
        return banner
    }

    private fun formatError(exc: Exception): String = GatewayErrorMapper.map(exc).message
}
