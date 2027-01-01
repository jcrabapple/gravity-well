package us.snakepit.gravitywell.ui.deck

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import us.snakepit.gravitywell.cache.CachedHost
import us.snakepit.gravitywell.net.ErrorBannerState
import us.snakepit.gravitywell.net.ErrorRecoveryAction
import us.snakepit.gravitywell.net.GatewayErrorMapper
import us.snakepit.gravitywell.ui.sessions.FolderPickerState
import us.snakepit.gravitywell.ui.sessions.FolderPickerTarget
import us.snakepit.gravitywell.ui.sessions.SessionSupplementaryApi

/**
 * Stateful controller for Control Deck: MCP servers, plugins, custom agents,
 * revocable workspace allow-rules, allowlisted `settings.json` keys, and default model (SPEC.md D7, D12, D16).
 */
class ControlDeckController(
    private val host: CachedHost,
    private val ecosystemApi: EcosystemApi,
    private val supplementaryApi: SessionSupplementaryApi,
    private val scope: CoroutineScope,
    private val onAgentsChanged: () -> Unit = {},
) {
    private val _state = MutableStateFlow(ControlDeckUiState(hostId = host.hostId))
    val state: StateFlow<ControlDeckUiState> = _state.asStateFlow()

    private var lastFailedAction: (() -> Unit)? = null

    fun selectTab(tab: ControlDeckTab) {
        lastFailedAction = null
        _state.update { it.copy(activeTab = tab, errorBanner = null, infoBanner = null) }
        if (tab == ControlDeckTab.AGENTS_AND_RULES) {
            refreshPermissionRules()
        }
    }

    fun refreshAll() {
        scope.launch {
            _state.update { it.copy(isLoading = true, errorBanner = null) }
            val mcpDef = async { runCatching { ecosystemApi.listMcpServers() } }
            val pluginsDef = async { runCatching { ecosystemApi.listPlugins() } }
            val discoverDef = async { runCatching { ecosystemApi.discoverPlugins() } }
            val agentsDef = async { runCatching { ecosystemApi.listAgents() } }
            val skillsDef = async { runCatching { ecosystemApi.listSkills() } }
            val mdRulesDef = async { runCatching { ecosystemApi.listRules() } }
            val hooksDef = async { runCatching { ecosystemApi.listHooks() } }
            val projectsDef = async { runCatching { ecosystemApi.listProjects() } }
            val rulesDef = async { runCatching { supplementaryApi.listPermissionRules(workspace = null) } }
            val settingsDef = async { runCatching { ecosystemApi.getSettings() } }
            val cliSettingsDef = async { runCatching { ecosystemApi.getCliSettings() } }
            val modelsDef = async { runCatching { ecosystemApi.listModels() } }

            val mcpRes = mcpDef.await()
            val pluginsRes = pluginsDef.await()
            val discoverRes = discoverDef.await()
            val agentsRes = agentsDef.await()
            val skillsRes = skillsDef.await()
            val mdRulesRes = mdRulesDef.await()
            val hooksRes = hooksDef.await()
            val projectsRes = projectsDef.await()
            val rulesRes = rulesDef.await()
            val settingsRes = settingsDef.await()
            val cliSettingsRes = cliSettingsDef.await()
            val modelsRes = modelsDef.await()

            val firstErr = mcpRes.exceptionOrNull()
                ?: pluginsRes.exceptionOrNull()
                ?: agentsRes.exceptionOrNull()
                ?: rulesRes.exceptionOrNull()
                ?: settingsRes.exceptionOrNull()
                ?: modelsRes.exceptionOrNull()

            _state.update { st ->
                val settingsDto = settingsRes.getOrNull()
                val modelsDto = modelsRes.getOrNull()
                st.copy(
                    isLoading = false,
                    mcpServers = mcpRes.getOrNull()?.items ?: st.mcpServers,
                    plugins = pluginsRes.getOrNull()?.let(ControlDeckValidation::mergePluginCatalog) ?: st.plugins,
                    discoverPlugins = discoverRes.getOrNull()?.items ?: st.discoverPlugins,
                    agents = agentsRes.getOrNull()?.items ?: st.agents,
                    skills = skillsRes.getOrNull()?.items ?: st.skills,
                    rules = mdRulesRes.getOrNull()?.items ?: st.rules,
                    hooks = hooksRes.getOrNull()?.items ?: st.hooks,
                    projects = projectsRes.getOrNull()?.items ?: st.projects,
                    permissionRules = rulesRes.getOrNull()?.items ?: st.permissionRules,
                    previewFeaturesEnabled = settingsDto?.settings?.general?.previewFeatures
                        ?: st.previewFeaturesEnabled,
                    promptCompletionEnabled = settingsDto?.settings?.general?.enablePromptCompletion
                        ?: st.promptCompletionEnabled,
                    cliSettings = cliSettingsRes.getOrNull()?.settings ?: st.cliSettings,
                    availableModels = modelsDto?.items ?: st.availableModels,
                    defaultModelId = modelsDto?.defaultModelId ?: st.defaultModelId,
                    gatewayDefaultModel = settingsDto?.gatewayPrefs?.model
                        ?: modelsDto?.gatewayDefaultModel
                        ?: st.gatewayDefaultModel,
                    gatewayDefaultThoughtLevel = settingsDto?.gatewayPrefs?.thoughtLevel
                        ?: modelsDto?.gatewayDefaultThoughtLevel
                        ?: st.gatewayDefaultThoughtLevel,
                    errorBanner = firstErr?.let { err -> mapBannerError(err) { refreshAll() } },
                )
            }
        }
    }

    // ── 1. MCP Servers ──────────────────────────────────────────────────────

    fun openAddMcpSheet() {
        _state.update {
            it.copy(
                showAddMcpSheet = true,
                addMcpForm = AddMcpFormState(),
                errorBanner = null,
            )
        }
    }

    fun dismissAddMcpSheet() {
        _state.update { it.copy(showAddMcpSheet = false) }
    }

    fun updateAddMcpForm(transform: (AddMcpFormState) -> AddMcpFormState) {
        _state.update { st ->
            val updated = transform(st.addMcpForm)
            st.copy(addMcpForm = updated.copy(formError = null))
        }
    }

    fun submitAddMcpServer(authenticateAfterSave: Boolean = false) {
        val form = _state.value.addMcpForm
        val cleanName = form.name.trim()
        val cleanTarget = form.target.trim()
        val cleanType = form.type.trim().lowercase()
        if (!ControlDeckValidation.isValidMcpName(cleanName)) {
            lastFailedAction = null
            _state.update {
                it.copy(addMcpForm = it.addMcpForm.copy(formError = "Invalid MCP name. Use letters, digits, '.', '_', or '-'."))
            }
            return
        }
        if (cleanTarget.isEmpty() || cleanTarget.startsWith("-")) {
            lastFailedAction = null
            _state.update {
                it.copy(addMcpForm = it.addMcpForm.copy(formError = "MCP target command or URL is required and cannot start with '-'."))
            }
            return
        }
        if (cleanType == "http" && !cleanTarget.startsWith("https://") && !cleanTarget.startsWith("http://")) {
            lastFailedAction = null
            _state.update {
                it.copy(addMcpForm = it.addMcpForm.copy(formError = "HTTP MCP target must start with https:// or http://."))
            }
            return
        }
        val args = if (cleanType == "stdio" && form.argsLine.isNotBlank()) {
            form.argsLine.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        } else {
            emptyList()
        }
        val envMap = ControlDeckValidation.parseKeyValueLines(form.envLines, '=')
        for (k in envMap.keys) {
            if (!ControlDeckValidation.isValidEnvKey(k)) {
                lastFailedAction = null
                _state.update {
                    it.copy(addMcpForm = it.addMcpForm.copy(formError = "Invalid env variable key: $k"))
                }
                return
            }
        }
        val headerMap = ControlDeckValidation.parseKeyValueLines(form.headerLines, ':')
        val oauthClientId = form.oauthClientId.trim().ifEmpty { null }
        val oauthClientSecret = form.oauthClientSecret.trim().ifEmpty { null }

        scope.launch {
            _state.update {
                it.copy(
                    isMutating = true,
                    errorBanner = null,
                    addMcpForm = it.addMcpForm.copy(formError = null),
                )
            }
            runCatching {
                ecosystemApi.addMcpServer(
                    CreateMcpServerRequestDto(
                        name = cleanName,
                        type = cleanType,
                        target = cleanTarget,
                        args = args,
                        env = envMap,
                        headers = headerMap,
                        oauthClientId = oauthClientId,
                        oauthClientSecret = oauthClientSecret,
                    ),
                )
                ecosystemApi.listMcpServers()
            }.onSuccess { refreshed ->
                _state.update {
                    it.copy(
                        isMutating = false,
                        showAddMcpSheet = false,
                        mcpServers = refreshed.items,
                        infoBanner = "Added MCP server '$cleanName'.",
                    )
                }
                if (authenticateAfterSave && cleanType == "http") {
                    openMcpOAuthFlow(
                        serverName = cleanName,
                        initialClientId = oauthClientId.orEmpty(),
                        initialClientSecret = oauthClientSecret.orEmpty(),
                        autoStart = true,
                    )
                }
            }.onFailure { err ->
                _state.update {
                    it.copy(
                        isMutating = false,
                        addMcpForm = it.addMcpForm.copy(formError = formatError(err)),
                    )
                }
            }
        }
    }

    fun openMcpOAuthFlow(
        serverName: String,
        initialClientId: String = "",
        initialClientSecret: String = "",
        autoStart: Boolean = true,
    ) {
        _state.update {
            it.copy(
                activeOAuthFlow = McpOAuthFlowUiState(
                    serverName = serverName,
                    isStarting = autoStart,
                    clientIdDraft = initialClientId,
                    clientSecretDraft = initialClientSecret,
                ),
                errorBanner = null,
            )
        }
        if (autoStart) {
            startMcpOAuthDiscovery()
        }
    }

    fun dismissMcpOAuthSheet() {
        _state.update { it.copy(activeOAuthFlow = null) }
    }

    fun updateMcpOAuthFlow(transform: (McpOAuthFlowUiState) -> McpOAuthFlowUiState) {
        _state.update { st ->
            val cur = st.activeOAuthFlow ?: return@update st
            st.copy(activeOAuthFlow = transform(cur))
        }
    }

    fun startMcpOAuthDiscovery() {
        val flow = _state.value.activeOAuthFlow ?: return
        scope.launch {
            _state.update { st ->
                st.copy(
                    activeOAuthFlow = st.activeOAuthFlow?.copy(
                        isStarting = true,
                        error = null,
                    ),
                )
            }
            runCatching {
                ecosystemApi.startMcpOAuth(
                    name = flow.serverName,
                    body = StartMcpOAuthRequestDto(
                        clientId = flow.clientIdDraft.trim().ifEmpty { null },
                        clientSecret = flow.clientSecretDraft.trim().ifEmpty { null },
                    ),
                )
            }.onSuccess { started ->
                _state.update { st ->
                    st.copy(
                        activeOAuthFlow = st.activeOAuthFlow?.copy(
                            isStarting = false,
                            flowId = started.flowId,
                            authorizationUrl = started.authorizationUrl,
                            redirectUri = started.redirectUri.ifBlank { "https://antigravity.google/oauth-callback" },
                            registrationMethod = started.registrationMethod,
                            error = null,
                        ),
                    )
                }
            }.onFailure { err ->
                _state.update { st ->
                    st.copy(
                        activeOAuthFlow = st.activeOAuthFlow?.copy(
                            isStarting = false,
                            error = formatError(err),
                        ),
                    )
                }
            }
        }
    }

    fun submitMcpOAuthCode() {
        val flow = _state.value.activeOAuthFlow ?: return
        val flowId = flow.flowId
        val code = flow.codeDraft.trim()
        if (flowId.isNullOrBlank()) {
            updateMcpOAuthFlow { it.copy(error = "Start OAuth discovery first.") }
            return
        }
        if (code.isEmpty()) {
            updateMcpOAuthFlow { it.copy(error = "Paste the authorization code or callback URL.") }
            return
        }
        scope.launch {
            updateMcpOAuthFlow { it.copy(isCompleting = true, error = null) }
            runCatching {
                ecosystemApi.completeMcpOAuth(
                    name = flow.serverName,
                    body = CompleteMcpOAuthRequestDto(flowId = flowId, code = code),
                )
                ecosystemApi.listMcpServers()
            }.onSuccess { refreshed ->
                _state.update {
                    it.copy(
                        activeOAuthFlow = null,
                        mcpServers = refreshed.items,
                        infoBanner = "Authenticated '${flow.serverName}' via OAuth.",
                    )
                }
            }.onFailure { err ->
                updateMcpOAuthFlow { it.copy(isCompleting = false, error = formatError(err)) }
            }
        }
    }

    fun refreshMcpOAuthToken(serverName: String) {
        scope.launch {
            _state.update { it.copy(isMutating = true, errorBanner = null) }
            runCatching {
                ecosystemApi.refreshMcpOAuth(serverName)
                ecosystemApi.listMcpServers()
            }.onSuccess { refreshed ->
                _state.update {
                    it.copy(
                        isMutating = false,
                        mcpServers = refreshed.items,
                        infoBanner = "Refreshed OAuth token for '$serverName'.",
                    )
                }
            }.onFailure { err ->
                _state.update {
                    it.copy(
                        isMutating = false,
                        errorBanner = mapBannerError(err) { refreshMcpOAuthToken(serverName) },
                    )
                }
            }
        }
    }

    fun signOutMcpOAuth(serverName: String) {
        scope.launch {
            _state.update { it.copy(isMutating = true, errorBanner = null) }
            runCatching {
                ecosystemApi.signOutMcpOAuth(serverName)
                ecosystemApi.listMcpServers()
            }.onSuccess { refreshed ->
                _state.update {
                    it.copy(
                        isMutating = false,
                        mcpServers = refreshed.items,
                        infoBanner = "Signed out OAuth session for '$serverName'.",
                    )
                }
            }.onFailure { err ->
                _state.update {
                    it.copy(
                        isMutating = false,
                        errorBanner = mapBannerError(err) { signOutMcpOAuth(serverName) },
                    )
                }
            }
        }
    }

    fun toggleMcpServerEnabled(name: String, enabled: Boolean) {
        scope.launch {
            _state.update { it.copy(isMutating = true, errorBanner = null) }
            runCatching {
                if (enabled) {
                    ecosystemApi.enableMcpServer(name)
                } else {
                    ecosystemApi.disableMcpServer(name)
                }
            }.onSuccess { res ->
                _state.update { st ->
                    st.copy(
                        isMutating = false,
                        mcpServers = st.mcpServers.map { srv ->
                            if (srv.name == name) {
                                srv.copy(disabled = res.disabled, status = res.status)
                            } else {
                                srv
                            }
                        },
                    )
                }
            }.onFailure { err ->
                _state.update {
                    it.copy(
                        isMutating = false,
                        errorBanner = mapBannerError(err) { toggleMcpServerEnabled(name, enabled) },
                    )
                }
            }
        }
    }

    fun requestRemoveMcpServer(name: String) {
        _state.update { it.copy(pendingRemoveMcpName = name) }
    }

    fun cancelRemoveMcpServer() {
        _state.update { it.copy(pendingRemoveMcpName = null) }
    }

    fun confirmRemoveMcpServer() {
        val targetName = _state.value.pendingRemoveMcpName ?: return
        scope.launch {
            _state.update { it.copy(isMutating = true, errorBanner = null) }
            runCatching { ecosystemApi.removeMcpServer(targetName) }
                .onSuccess {
                    _state.update { st ->
                        st.copy(
                            isMutating = false,
                            pendingRemoveMcpName = null,
                            mcpServers = st.mcpServers.filterNot { it.name == targetName },
                            infoBanner = "Removed MCP server '$targetName'.",
                        )
                    }
                }
                .onFailure { err ->
                    _state.update {
                        it.copy(
                            isMutating = false,
                            pendingRemoveMcpName = null,
                            errorBanner = mapBannerError(err) { refreshAll() },
                        )
                    }
                }
        }
    }

    // ── 2. Plugins ──────────────────────────────────────────────────────────

    fun updatePluginTargetDraft(value: String) {
        _state.update { it.copy(pluginTargetDraft = value) }
    }

    fun setPluginValidateStrict(strict: Boolean) {
        _state.update { it.copy(pluginValidateStrict = strict) }
    }

    fun validatePluginTarget() {
        val target = _state.value.pluginTargetDraft.trim()
        if (target.isEmpty()) {
            lastFailedAction = null
            _state.update {
                it.copy(errorBanner = GatewayErrorMapper.validation("Enter a plugin directory path or URL to validate."))
            }
            return
        }
        val strict = _state.value.pluginValidateStrict
        scope.launch {
            _state.update { it.copy(isMutating = true, errorBanner = null, lastPluginValidation = null) }
            runCatching {
                ecosystemApi.validatePlugin(ValidatePluginRequestDto(target = target, strict = strict))
            }.onSuccess { result ->
                _state.update { it.copy(isMutating = false, lastPluginValidation = result) }
            }.onFailure { err ->
                _state.update {
                    it.copy(
                        isMutating = false,
                        errorBanner = mapBannerError(err) { validatePluginTarget() },
                    )
                }
            }
        }
    }

    fun installPluginTarget() {
        val target = _state.value.pluginTargetDraft.trim()
        if (target.isEmpty()) {
            lastFailedAction = null
            _state.update {
                it.copy(errorBanner = GatewayErrorMapper.validation("Enter a plugin directory path or URL to install."))
            }
            return
        }
        scope.launch {
            _state.update { it.copy(isMutating = true, errorBanner = null) }
            runCatching {
                val installRes = ecosystemApi.installPlugin(InstallPluginRequestDto(target = target))
                val listRes = ecosystemApi.listPlugins()
                installRes to listRes
            }.onSuccess { (installRes, listRes) ->
                _state.update {
                    it.copy(
                        isMutating = false,
                        pluginTargetDraft = "",
                        plugins = ControlDeckValidation.mergePluginCatalog(listRes),
                        lastPluginInstallMessage = installRes.output.ifBlank { "Installed ${installRes.target}" },
                        infoBanner = "Plugin installed.",
                    )
                }
            }.onFailure { err ->
                _state.update {
                    it.copy(
                        isMutating = false,
                        errorBanner = mapBannerError(err) { installPluginTarget() },
                    )
                }
            }
        }
    }

    fun togglePluginEnabled(name: String, enabled: Boolean) {
        scope.launch {
            _state.update { it.copy(isMutating = true, errorBanner = null) }
            runCatching {
                if (enabled) {
                    ecosystemApi.enablePlugin(name)
                } else {
                    ecosystemApi.disablePlugin(name)
                }
            }.onSuccess { res ->
                _state.update { st ->
                    st.copy(
                        isMutating = false,
                        plugins = st.plugins.map { p ->
                            if (p.name == name) p.copy(enabled = res.enabled) else p
                        },
                    )
                }
            }.onFailure { err ->
                _state.update {
                    it.copy(
                        isMutating = false,
                        errorBanner = mapBannerError(err) { togglePluginEnabled(name, enabled) },
                    )
                }
            }
        }
    }

    fun requestUninstallPlugin(name: String) {
        _state.update { it.copy(pendingUninstallPluginName = name) }
    }

    fun cancelUninstallPlugin() {
        _state.update { it.copy(pendingUninstallPluginName = null) }
    }

    fun confirmUninstallPlugin() {
        val targetName = _state.value.pendingUninstallPluginName ?: return
        scope.launch {
            _state.update { it.copy(isMutating = true, errorBanner = null) }
            runCatching { ecosystemApi.uninstallPlugin(targetName) }
                .onSuccess {
                    _state.update { st ->
                        st.copy(
                            isMutating = false,
                            pendingUninstallPluginName = null,
                            plugins = st.plugins.filterNot { it.name == targetName && !it.builtin },
                            infoBanner = "Uninstalled plugin '$targetName'.",
                        )
                    }
                }
                .onFailure { err ->
                    _state.update {
                        it.copy(
                            isMutating = false,
                            pendingUninstallPluginName = null,
                            errorBanner = mapBannerError(err) { refreshAll() },
                        )
                    }
                }
        }
    }

    // ── 3. Agents Studio & Workspace Allow-Rules ────────────────────────────

    fun openNewAgentSheet() {
        _state.update {
            it.copy(
                showAgentEditorSheet = true,
                agentForm = AgentEditorFormState(
                    workspace = host.defaultCwd.orEmpty(),
                ),
                agentFolderPicker = FolderPickerState(),
                errorBanner = null,
            )
        }
    }

    fun openEditAgentSheet(agent: AgentItemDto) {
        if (!agent.editable) return
        _state.update {
            it.copy(
                showAgentEditorSheet = true,
                agentForm = AgentEditorFormState(
                    isEditingExisting = true,
                    displayName = agent.friendlyName,
                    slug = agent.effectiveSlug,
                    slugManuallyEdited = true,
                    description = agent.description,
                    goal = agent.goal.ifBlank { agent.description },
                    icon = agent.icon.ifBlank { "robot" },
                    color = agent.color.ifBlank { "cyan" },
                    scope = agent.scope.ifBlank { "personal" },
                    projectPath = agent.projectPath.orEmpty(),
                    workspace = agent.workspace.orEmpty(),
                    extraDirs = agent.extraDirs,
                    skills = agent.skills,
                    rules = agent.rules,
                    mcpServers = agent.mcpServers,
                    defaultModel = agent.defaultModel.orEmpty(),
                    defaultThoughtLevel = agent.defaultThoughtLevel.orEmpty(),
                    defaultSandbox = agent.defaultSandbox,
                    prompt = agent.prompt,
                ),
                agentFolderPicker = FolderPickerState(),
                errorBanner = null,
            )
        }
    }

    fun openDuplicateAgentSheet(agent: AgentItemDto) {
        val copyName = "${agent.friendlyName} Copy"
        val copySlug = ControlDeckValidation.slugifyAgentName("${agent.effectiveSlug}-copy")
        _state.update {
            it.copy(
                showAgentEditorSheet = true,
                agentForm = AgentEditorFormState(
                    isEditingExisting = false,
                    displayName = copyName,
                    slug = copySlug,
                    slugManuallyEdited = false,
                    description = agent.description,
                    goal = agent.goal.ifBlank { agent.description },
                    icon = agent.icon.ifBlank { "robot" },
                    color = agent.color.ifBlank { "cyan" },
                    scope = agent.scope.ifBlank { "personal" },
                    projectPath = agent.projectPath.orEmpty(),
                    workspace = agent.workspace.orEmpty(),
                    extraDirs = agent.extraDirs,
                    skills = agent.skills,
                    rules = agent.rules,
                    mcpServers = agent.mcpServers,
                    defaultModel = agent.defaultModel.orEmpty(),
                    defaultThoughtLevel = agent.defaultThoughtLevel.orEmpty(),
                    defaultSandbox = agent.defaultSandbox,
                    prompt = agent.prompt,
                    draftMessage = "Copied from ${agent.friendlyName}. Customize anything before saving.",
                ),
                agentFolderPicker = FolderPickerState(),
                errorBanner = null,
            )
        }
    }

    fun dismissAgentEditorSheet() {
        _state.update {
            it.copy(
                showAgentEditorSheet = false,
                agentFolderPicker = FolderPickerState(),
            )
        }
    }

    fun updateAgentForm(transform: (AgentEditorFormState) -> AgentEditorFormState) {
        _state.update { st ->
            val updated = transform(st.agentForm)
            st.copy(agentForm = updated.copy(formError = null))
        }
    }

    fun applyAgentTemplate(template: AgentStudioTemplate) {
        _state.update { st ->
            val cur = st.agentForm
            if (cur.isEditingExisting) return@update st
            st.copy(
                agentForm = cur.copy(
                    displayName = template.displayName,
                    slug = ControlDeckValidation.slugifyAgentName(template.displayName),
                    slugManuallyEdited = false,
                    icon = template.icon,
                    color = template.color,
                    goal = template.goal,
                    description = template.description,
                    prompt = template.prompt,
                    defaultSandbox = template.defaultSandbox,
                    draftMessage = "Loaded the ${template.label} starter template. Tweak anything you like!",
                    formError = null,
                ),
            )
        }
    }

    fun generateAgentDraftWithAi() {
        val form = _state.value.agentForm
        val cleanGoal = form.goal.trim()
        if (cleanGoal.isEmpty()) {
            _state.update {
                it.copy(
                    agentForm = it.agentForm.copy(
                        formError = "Describe what this agent should accomplish first, then tap Draft with AI.",
                    ),
                )
            }
            return
        }
        scope.launch {
            _state.update {
                it.copy(
                    agentForm = it.agentForm.copy(
                        isGeneratingDraft = true,
                        draftMessage = null,
                        formError = null,
                    ),
                )
            }
            runCatching {
                ecosystemApi.generateAgentDraft(
                    GenerateAgentRequestDto(
                        goal = cleanGoal,
                        displayName = form.displayName.trim(),
                        scope = form.scope,
                        workspace = form.workspace.trim().ifEmpty {
                            form.projectPath.trim().ifEmpty { null }
                        },
                        skills = form.skills,
                        rules = form.rules,
                        mcpServers = form.mcpServers,
                    ),
                )
            }.onSuccess { generated ->
                _state.update { st ->
                    val cur = st.agentForm
                    val nextDisplay = cur.displayName.trim().ifEmpty { generated.displayName }
                    val nextSlug = when {
                        cur.isEditingExisting -> cur.slug
                        cur.slugManuallyEdited && cur.slug.isNotBlank() -> cur.slug
                        generated.slug.isNotBlank() -> generated.slug
                        else -> ControlDeckValidation.slugifyAgentName(nextDisplay)
                    }
                    st.copy(
                        agentForm = cur.copy(
                            isGeneratingDraft = false,
                            displayName = nextDisplay,
                            slug = nextSlug,
                            icon = generated.icon.ifBlank { cur.icon },
                            color = generated.color.ifBlank { cur.color },
                            description = generated.description.ifBlank { cur.description },
                            prompt = generated.prompt.ifBlank { cur.prompt },
                            draftMessage = "Drafted with AI (${generated.modelUsed.ifBlank { "Gemini Helium" }}). Review and edit freely before saving.",
                            formError = null,
                        ),
                    )
                }
            }.onFailure { err ->
                _state.update { st ->
                    st.copy(
                        agentForm = st.agentForm.copy(
                            isGeneratingDraft = false,
                            formError = "AI draft failed: ${formatError(err)}",
                        ),
                    )
                }
            }
        }
    }

    fun openAgentFolderPicker(target: AgentFolderPickerTarget) {
        val form = _state.value.agentForm
        val initial = when (target) {
            AgentFolderPickerTarget.TEAM_PROJECT -> form.projectPath.ifBlank { form.workspace }.ifBlank { host.defaultCwd.orEmpty() }
            AgentFolderPickerTarget.WORKSPACE -> form.workspace.ifBlank { form.projectPath }.ifBlank { host.defaultCwd.orEmpty() }
            AgentFolderPickerTarget.EXTRA_DIR -> form.workspace.ifBlank { host.defaultCwd.orEmpty() }
        }.trim().ifEmpty { null }
        val pickerField = if (target == AgentFolderPickerTarget.EXTRA_DIR) {
            FolderPickerTarget.EXTRA_DIR
        } else {
            FolderPickerTarget.PRIMARY_CWD
        }
        _state.update { st ->
            st.copy(
                agentFolderPickerTarget = target,
                agentFolderPicker = FolderPickerState(
                    isOpen = true,
                    targetField = pickerField,
                    currentPath = initial.orEmpty(),
                    showHidden = st.agentFolderPicker.showHidden,
                    isLoading = true,
                ),
            )
        }
        loadAgentFolderPickerDirectory(path = initial, allowDefaultFallback = true)
    }

    fun dismissAgentFolderPicker() {
        _state.update { it.copy(agentFolderPicker = it.agentFolderPicker.copy(isOpen = false, error = null)) }
    }

    fun navigateAgentFolderPicker(path: String) {
        val clean = path.trim()
        if (clean.isEmpty()) return
        _state.update { st ->
            st.copy(
                agentFolderPicker = st.agentFolderPicker.copy(
                    currentPath = clean,
                    filterQuery = "",
                    isLoading = true,
                    error = null,
                ),
            )
        }
        loadAgentFolderPickerDirectory(path = clean, allowDefaultFallback = false)
    }

    fun navigateAgentFolderPickerUp() {
        val parent = _state.value.agentFolderPicker.parentPath ?: return
        navigateAgentFolderPicker(parent)
    }

    fun toggleAgentFolderPickerShowHidden() {
        val nextShow = !_state.value.agentFolderPicker.showHidden
        val curPath = _state.value.agentFolderPicker.currentPath.ifBlank { null }
        _state.update { st ->
            st.copy(
                agentFolderPicker = st.agentFolderPicker.copy(
                    showHidden = nextShow,
                    isLoading = true,
                    error = null,
                ),
            )
        }
        loadAgentFolderPickerDirectory(path = curPath, allowDefaultFallback = false)
    }

    fun updateAgentFolderPickerFilter(query: String) {
        _state.update { st ->
            st.copy(agentFolderPicker = st.agentFolderPicker.copy(filterQuery = query))
        }
    }

    fun confirmAgentFolderPickerSelection(selectedPath: String) {
        val clean = selectedPath.trim()
        if (clean.isEmpty()) return
        val target = _state.value.agentFolderPickerTarget
        _state.update { st ->
            val cur = st.agentForm
            val nextForm = when (target) {
                AgentFolderPickerTarget.TEAM_PROJECT -> cur.copy(
                    projectPath = clean,
                    workspace = cur.workspace.ifBlank { clean },
                    formError = null,
                )
                AgentFolderPickerTarget.WORKSPACE -> cur.copy(
                    workspace = clean,
                    formError = null,
                )
                AgentFolderPickerTarget.EXTRA_DIR -> cur.copy(
                    extraDirs = (cur.extraDirs + clean).distinct(),
                    formError = null,
                )
            }
            st.copy(
                agentForm = nextForm,
                agentFolderPicker = st.agentFolderPicker.copy(isOpen = false, error = null),
            )
        }
    }

    private fun loadAgentFolderPickerDirectory(
        path: String?,
        allowDefaultFallback: Boolean,
    ) {
        val showHidden = _state.value.agentFolderPicker.showHidden
        scope.launch {
            try {
                val res = supplementaryApi.listDirectories(path = path, showHidden = showHidden)
                _state.update { st ->
                    st.copy(
                        agentFolderPicker = st.agentFolderPicker.copy(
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
                        val fallback = supplementaryApi.listDirectories(path = null, showHidden = showHidden)
                        _state.update { st ->
                            st.copy(
                                agentFolderPicker = st.agentFolderPicker.copy(
                                    currentPath = fallback.path,
                                    parentPath = fallback.parentPath,
                                    isCurrentGitRepo = fallback.isGitRepo,
                                    shortcuts = fallback.shortcuts,
                                    items = fallback.items,
                                    isLoading = false,
                                    error = null,
                                ),
                            )
                        }
                        return@launch
                    } catch (ce2: CancellationException) {
                        throw ce2
                    } catch (_: Throwable) {
                        // Fall through
                    }
                }
                _state.update { st ->
                    st.copy(
                        agentFolderPicker = st.agentFolderPicker.copy(
                            isLoading = false,
                            error = t.message ?: "Failed to load host folders",
                        ),
                    )
                }
            }
        }
    }

    fun submitAgentForm() {
        val form = _state.value.agentForm
        val derivedSlug = form.slug.trim().ifEmpty {
            ControlDeckValidation.slugifyAgentName(form.displayName)
        }
        if (!ControlDeckValidation.isValidAgentSlug(derivedSlug)) {
            val msg = "Agent ID must start with a lowercase letter or number and use only a-z, 0-9, _ or -."
            lastFailedAction = null
            _state.update {
                it.copy(
                    errorBanner = GatewayErrorMapper.validation(msg),
                    agentForm = it.agentForm.copy(formError = msg),
                )
            }
            return
        }
        if (form.scope == "team" && form.projectPath.trim().isEmpty() && form.workspace.trim().isEmpty()) {
            val msg = "Choose a project folder to save this shared team agent into (.agents/agents/)."
            lastFailedAction = null
            _state.update {
                it.copy(
                    errorBanner = GatewayErrorMapper.validation(msg),
                    agentForm = it.agentForm.copy(formError = msg),
                )
            }
            return
        }
        if (form.prompt.isBlank()) {
            val msg = "Add system instructions (or tap Draft with AI) before saving."
            lastFailedAction = null
            _state.update {
                it.copy(
                    errorBanner = GatewayErrorMapper.validation(msg),
                    agentForm = it.agentForm.copy(formError = msg),
                )
            }
            return
        }

        val cleanDisplay = form.displayName.trim().ifEmpty { derivedSlug }
        val cleanGoal = form.goal.trim()
        val cleanDesc = form.description.trim().ifEmpty { cleanGoal.take(180) }
        val cleanWorkspace = form.workspace.trim().ifEmpty { null }
        val cleanProjectPath = if (form.scope == "team") {
            form.projectPath.trim().ifEmpty { cleanWorkspace }
        } else {
            null
        }

        scope.launch {
            _state.update { it.copy(isMutating = true, errorBanner = null) }
            runCatching {
                ecosystemApi.upsertAgent(
                    UpsertAgentRequestDto(
                        name = derivedSlug,
                        displayName = cleanDisplay,
                        description = cleanDesc,
                        goal = cleanGoal,
                        prompt = form.prompt,
                        icon = form.icon.ifBlank { "robot" },
                        color = form.color.ifBlank { "cyan" },
                        scope = form.scope.ifBlank { "personal" },
                        projectPath = cleanProjectPath,
                        workspace = cleanWorkspace,
                        extraDirs = form.extraDirs,
                        skills = form.skills,
                        rules = form.rules,
                        mcpServers = form.mcpServers,
                        defaultModel = form.defaultModel.trim().ifEmpty { null },
                        defaultThoughtLevel = form.defaultThoughtLevel.trim().ifEmpty { null },
                        defaultSandbox = form.defaultSandbox,
                    ),
                )
                ecosystemApi.listAgents(workspace = cleanProjectPath)
            }.onSuccess { refreshed ->
                _state.update {
                    it.copy(
                        isMutating = false,
                        showAgentEditorSheet = false,
                        agentFolderPicker = FolderPickerState(),
                        agents = refreshed.items,
                        infoBanner = "Saved agent '$cleanDisplay'.",
                    )
                }
                onAgentsChanged()
            }.onFailure { err ->
                val banner = mapBannerError(err) { submitAgentForm() }
                _state.update {
                    it.copy(
                        isMutating = false,
                        errorBanner = banner,
                        agentForm = it.agentForm.copy(formError = banner.message),
                    )
                }
            }
        }
    }

    fun requestDeleteAgent(slug: String) {
        val matched = _state.value.agents.firstOrNull { it.effectiveSlug == slug && it.editable }
        _state.update {
            it.copy(
                pendingDeleteAgentSlug = slug,
                pendingDeleteAgentScope = matched?.scope ?: "personal",
                pendingDeleteAgentProjectPath = matched?.projectPath,
            )
        }
    }

    fun requestDeleteAgent(agent: AgentItemDto) {
        _state.update {
            it.copy(
                pendingDeleteAgentSlug = agent.effectiveSlug,
                pendingDeleteAgentScope = agent.scope.ifBlank { "personal" },
                pendingDeleteAgentProjectPath = agent.projectPath,
            )
        }
    }

    fun cancelDeleteAgent() {
        _state.update {
            it.copy(
                pendingDeleteAgentSlug = null,
                pendingDeleteAgentScope = "personal",
                pendingDeleteAgentProjectPath = null,
            )
        }
    }

    fun confirmDeleteAgent() {
        val snap = _state.value
        val slug = snap.pendingDeleteAgentSlug ?: return
        val scopeStr = snap.pendingDeleteAgentScope.ifBlank { "personal" }
        val projPath = snap.pendingDeleteAgentProjectPath
        scope.launch {
            _state.update { it.copy(isMutating = true, errorBanner = null) }
            runCatching {
                ecosystemApi.deleteAgent(
                    name = slug,
                    scope = scopeStr,
                    projectPath = projPath,
                )
            }
                .onSuccess {
                    _state.update { st ->
                        st.copy(
                            isMutating = false,
                            pendingDeleteAgentSlug = null,
                            pendingDeleteAgentScope = "personal",
                            pendingDeleteAgentProjectPath = null,
                            agents = st.agents.filterNot {
                                it.effectiveSlug == slug &&
                                    it.scope == scopeStr &&
                                    it.projectPath == projPath &&
                                    it.editable
                            },
                            infoBanner = "Deleted agent '$slug'.",
                        )
                    }
                    onAgentsChanged()
                }
                .onFailure { err ->
                    _state.update {
                        it.copy(
                            isMutating = false,
                            pendingDeleteAgentSlug = null,
                            pendingDeleteAgentScope = "personal",
                            pendingDeleteAgentProjectPath = null,
                            errorBanner = mapBannerError(err) { refreshAll() },
                        )
                    }
                }
        }
    }

    fun refreshPermissionRules() {
        scope.launch {
            runCatching { supplementaryApi.listPermissionRules(workspace = null) }
                .onSuccess { res ->
                    _state.update { it.copy(permissionRules = res.items) }
                }
                .onFailure { err ->
                    _state.update { it.copy(errorBanner = mapBannerError(err) { refreshPermissionRules() }) }
                }
        }
    }

    fun revokePermissionRule(ruleId: String) {
        scope.launch {
            _state.update { it.copy(isMutating = true, errorBanner = null) }
            runCatching { supplementaryApi.revokePermissionRule(ruleId) }
                .onSuccess {
                    _state.update { st ->
                        st.copy(
                            isMutating = false,
                            permissionRules = st.permissionRules.filterNot { it.ruleId == ruleId },
                            infoBanner = "Revoked workspace allow-rule.",
                        )
                    }
                }
                .onFailure { err ->
                    _state.update {
                        it.copy(
                            isMutating = false,
                            errorBanner = mapBannerError(err) { revokePermissionRule(ruleId) },
                        )
                    }
                }
        }
    }

    // ── 4. Allowlisted Settings & Gateway Default Model ─────────────────────

    fun updateAllowlistedSetting(settingKey: String, enabled: Boolean) {
        val patchBody = runCatching {
            ControlDeckValidation.buildAllowlistedSettingsPatch(settingKey, enabled)
        }.getOrElse { err ->
            lastFailedAction = null
            _state.update {
                it.copy(errorBanner = GatewayErrorMapper.validation(err.message ?: "Unsupported setting."))
            }
            return
        }

        scope.launch {
            _state.update { it.copy(isMutating = true, errorBanner = null) }
            runCatching { ecosystemApi.patchSettings(patchBody) }
                .onSuccess { res ->
                    _state.update { st ->
                        st.copy(
                            isMutating = false,
                            previewFeaturesEnabled = res.settings.general.previewFeatures
                                ?: st.previewFeaturesEnabled,
                            promptCompletionEnabled = res.settings.general.enablePromptCompletion
                                ?: st.promptCompletionEnabled,
                        )
                    }
                }
                .onFailure { err ->
                    _state.update {
                        it.copy(
                            isMutating = false,
                            errorBanner = mapBannerError(err) { updateAllowlistedSetting(settingKey, enabled) },
                        )
                    }
                }
        }
    }

    fun updateGatewayDefaultModel(model: String, thoughtLevel: String?) {
        scope.launch {
            _state.update { it.copy(isMutating = true, errorBanner = null) }
            runCatching {
                ecosystemApi.setDefaultModel(
                    SetDefaultModelRequestDto(
                        model = model,
                        thoughtLevel = thoughtLevel,
                    ),
                )
            }.onSuccess { res ->
                _state.update {
                    it.copy(
                        isMutating = false,
                        gatewayDefaultModel = res.model ?: model,
                        gatewayDefaultThoughtLevel = res.thoughtLevel ?: thoughtLevel,
                        infoBanner = "Updated gateway default model.",
                    )
                }
            }.onFailure { err ->
                _state.update {
                    it.copy(
                        isMutating = false,
                        errorBanner = mapBannerError(err) { updateGatewayDefaultModel(model, thoughtLevel) },
                    )
                }
            }
        }
    }

    fun requestDeleteHost(hostId: String) {
        _state.update { it.copy(pendingDeleteHostId = hostId) }
    }

    fun cancelDeleteHost() {
        _state.update { it.copy(pendingDeleteHostId = null) }
    }

    fun consumeDeleteHostTarget(): String? {
        val hid = _state.value.pendingDeleteHostId
        _state.update { it.copy(pendingDeleteHostId = null) }
        return hid
    }

    fun dismissBanners() {
        lastFailedAction = null
        _state.update { it.copy(errorBanner = null, infoBanner = null) }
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

    // ── Group 4 & 5: Skills, Rules, CLI Settings, & Discover Plugins ────────

    fun installDiscoveredPlugin(target: String) {
        _state.update { it.copy(pluginTargetDraft = target) }
        installPluginTarget()
    }

    fun openNewSkillSheet() {
        _state.update {
            it.copy(showSkillEditorSheet = true, skillForm = SkillEditorFormState(), errorBanner = null)
        }
    }

    fun openEditSkillSheet(skill: SkillItemDto) {
        if (!skill.editable) return
        _state.update {
            it.copy(
                showSkillEditorSheet = true,
                skillForm = SkillEditorFormState(
                    isEditingExisting = true,
                    slug = skill.slug,
                    description = skill.description,
                    content = skill.content,
                ),
                errorBanner = null,
            )
        }
    }

    fun dismissSkillEditorSheet() {
        _state.update { it.copy(showSkillEditorSheet = false) }
    }

    fun updateSkillForm(transform: (SkillEditorFormState) -> SkillEditorFormState) {
        _state.update { st ->
            val updated = transform(st.skillForm)
            st.copy(skillForm = updated.copy(formError = null))
        }
    }

    fun submitSkillForm() {
        val form = _state.value.skillForm
        val slug = form.slug.trim()
        if (!ControlDeckValidation.isValidAgentSlug(slug)) {
            lastFailedAction = null
            _state.update {
                it.copy(skillForm = it.skillForm.copy(formError = "Skill slug must match [a-z0-9][a-z0-9_-]{0,63}."))
            }
            return
        }
        if (form.content.isBlank()) {
            lastFailedAction = null
            _state.update {
                it.copy(skillForm = it.skillForm.copy(formError = "Skill SKILL.md instructions cannot be empty."))
            }
            return
        }
        scope.launch {
            _state.update {
                it.copy(
                    isMutating = true,
                    errorBanner = null,
                    skillForm = it.skillForm.copy(formError = null),
                )
            }
            runCatching {
                ecosystemApi.upsertSkill(
                    UpsertSkillRequestDto(
                        slug = slug,
                        description = form.description.trim(),
                        content = form.content,
                    ),
                )
                ecosystemApi.listSkills()
            }.onSuccess { refreshed ->
                _state.update {
                    it.copy(
                        isMutating = false,
                        showSkillEditorSheet = false,
                        skills = refreshed.items,
                        infoBanner = "Saved skill '$slug'.",
                    )
                }
            }.onFailure { err ->
                _state.update {
                    it.copy(
                        isMutating = false,
                        skillForm = it.skillForm.copy(formError = formatError(err)),
                    )
                }
            }
        }
    }

    fun requestDeleteSkill(slug: String) {
        _state.update { it.copy(pendingDeleteSkillSlug = slug) }
    }

    fun cancelDeleteSkill() {
        _state.update { it.copy(pendingDeleteSkillSlug = null) }
    }

    fun confirmDeleteSkill() {
        val slug = _state.value.pendingDeleteSkillSlug ?: return
        _state.update { it.copy(pendingDeleteSkillSlug = null) }
        deleteSkill(slug)
    }

    fun deleteSkill(slug: String) {
        scope.launch {
            _state.update { it.copy(isMutating = true, errorBanner = null) }
            runCatching { ecosystemApi.deleteSkill(slug) }
                .onSuccess {
                    _state.update { st ->
                        st.copy(
                            isMutating = false,
                            skills = st.skills.filterNot { it.slug == slug && it.editable },
                            infoBanner = "Deleted skill '$slug'.",
                        )
                    }
                }
                .onFailure { err ->
                    _state.update {
                        it.copy(
                            isMutating = false,
                            errorBanner = mapBannerError(err) { deleteSkill(slug) },
                        )
                    }
                }
        }
    }

    fun openNewRuleSheet() {
        _state.update {
            it.copy(showRuleEditorSheet = true, ruleForm = RuleEditorFormState(), errorBanner = null)
        }
    }

    fun openEditRuleSheet(rule: RuleItemDto) {
        _state.update {
            it.copy(
                showRuleEditorSheet = true,
                ruleForm = RuleEditorFormState(
                    isEditingExisting = true,
                    slug = rule.slug,
                    content = rule.content,
                ),
                errorBanner = null,
            )
        }
    }

    fun dismissRuleEditorSheet() {
        _state.update { it.copy(showRuleEditorSheet = false) }
    }

    fun updateRuleForm(transform: (RuleEditorFormState) -> RuleEditorFormState) {
        _state.update { st ->
            val updated = transform(st.ruleForm)
            st.copy(ruleForm = updated.copy(formError = null))
        }
    }

    fun submitRuleForm() {
        val form = _state.value.ruleForm
        val slug = form.slug.trim()
        if (slug != "gemini-global" && !ControlDeckValidation.isValidAgentSlug(slug)) {
            lastFailedAction = null
            _state.update {
                it.copy(ruleForm = it.ruleForm.copy(formError = "Rule slug must match [a-z0-9][a-z0-9_-]{0,63}."))
            }
            return
        }
        if (form.content.isBlank()) {
            lastFailedAction = null
            _state.update {
                it.copy(ruleForm = it.ruleForm.copy(formError = "Rule markdown content cannot be empty."))
            }
            return
        }
        scope.launch {
            _state.update {
                it.copy(
                    isMutating = true,
                    errorBanner = null,
                    ruleForm = it.ruleForm.copy(formError = null),
                )
            }
            runCatching {
                ecosystemApi.upsertRule(UpsertRuleRequestDto(slug = slug, content = form.content))
                ecosystemApi.listRules()
            }.onSuccess { refreshed ->
                _state.update {
                    it.copy(
                        isMutating = false,
                        showRuleEditorSheet = false,
                        rules = refreshed.items,
                        infoBanner = "Saved rule '$slug'.",
                    )
                }
            }.onFailure { err ->
                _state.update {
                    it.copy(
                        isMutating = false,
                        ruleForm = it.ruleForm.copy(formError = formatError(err)),
                    )
                }
            }
        }
    }

    fun requestDeleteRule(slug: String) {
        _state.update { it.copy(pendingDeleteRuleSlug = slug) }
    }

    fun cancelDeleteRule() {
        _state.update { it.copy(pendingDeleteRuleSlug = null) }
    }

    fun confirmDeleteRule() {
        val slug = _state.value.pendingDeleteRuleSlug ?: return
        _state.update { it.copy(pendingDeleteRuleSlug = null) }
        deleteRule(slug)
    }

    fun deleteRule(slug: String) {
        scope.launch {
            _state.update { it.copy(isMutating = true, errorBanner = null) }
            runCatching { ecosystemApi.deleteRule(slug) }
                .onSuccess {
                    _state.update { st ->
                        st.copy(
                            isMutating = false,
                            rules = st.rules.filterNot { it.slug == slug },
                            infoBanner = "Deleted rule '$slug'.",
                        )
                    }
                }
                .onFailure { err ->
                    _state.update {
                        it.copy(
                            isMutating = false,
                            errorBanner = mapBannerError(err) { deleteRule(slug) },
                        )
                    }
                }
        }
    }

    fun requestOrUpdateCliBoolSetting(key: String, enabled: Boolean) {
        val pending = when {
            key == "enableTerminalSandbox" && !enabled -> PendingRiskyCliSetting(
                key = key,
                boolValue = false,
                title = "Disable terminal sandbox?",
                detail = "This updates ~/.gemini/antigravity-cli/settings.json on your host and disables OS sandboxing for Antigravity CLI commands.",
            )
            key == "allowNonWorkspaceAccess" && enabled -> PendingRiskyCliSetting(
                key = key,
                boolValue = true,
                title = "Allow non-workspace access?",
                detail = "This updates ~/.gemini/antigravity-cli/settings.json on your host and lets Antigravity CLI read and edit files outside project workspaces.",
            )
            key == "useG1Credits" && enabled -> PendingRiskyCliSetting(
                key = key,
                boolValue = true,
                title = "Enable AI Credits overflow?",
                detail = "This updates ~/.gemini/antigravity-cli/settings.json on your host and allows spending paid AI Credits when plan quota runs out.",
            )
            else -> null
        }
        if (pending != null) {
            _state.update { it.copy(pendingRiskyCliSetting = pending) }
        } else {
            updateCliBoolSetting(key, enabled)
        }
    }

    fun requestOrUpdateCliEnumSetting(key: String, value: String) {
        val pending = when {
            key == "toolPermission" && value == "always-proceed" -> PendingRiskyCliSetting(
                key = key,
                stringValue = value,
                title = "Set host tools to Auto-proceed?",
                detail = "This updates ~/.gemini/antigravity-cli/settings.json on your host so Antigravity CLI runs commands, web requests, and MCP tools without prompting.",
            )
            key == "agentMode" && value == "auto" -> PendingRiskyCliSetting(
                key = key,
                stringValue = value,
                title = "Set default host mode to Auto?",
                detail = "This updates ~/.gemini/antigravity-cli/settings.json on your host so new Antigravity CLI sessions default to auto-executing tools.",
            )
            else -> null
        }
        if (pending != null) {
            _state.update { it.copy(pendingRiskyCliSetting = pending) }
        } else {
            updateCliEnumSetting(key, value)
        }
    }

    fun cancelRiskyCliSetting() {
        _state.update { it.copy(pendingRiskyCliSetting = null) }
    }

    fun confirmRiskyCliSetting() {
        val pending = _state.value.pendingRiskyCliSetting ?: return
        _state.update { it.copy(pendingRiskyCliSetting = null) }
        when {
            pending.boolValue != null -> updateCliBoolSetting(pending.key, pending.boolValue)
            pending.stringValue != null -> updateCliEnumSetting(pending.key, pending.stringValue)
        }
    }

    fun updateCliBoolSetting(key: String, enabled: Boolean) {
        scope.launch {
            _state.update { it.copy(isMutating = true, errorBanner = null) }
            val body = buildJsonObject { put(key, JsonPrimitive(enabled)) }
            runCatching { ecosystemApi.patchCliSettings(body) }
                .onSuccess { res ->
                    _state.update { it.copy(isMutating = false, cliSettings = res.settings) }
                }
                .onFailure { err ->
                    _state.update {
                        it.copy(
                            isMutating = false,
                            errorBanner = mapBannerError(err) { updateCliBoolSetting(key, enabled) },
                        )
                    }
                }
        }
    }

    fun updateCliEnumSetting(key: String, value: String) {
        scope.launch {
            _state.update { it.copy(isMutating = true, errorBanner = null) }
            val body = buildJsonObject { put(key, JsonPrimitive(value)) }
            runCatching { ecosystemApi.patchCliSettings(body) }
                .onSuccess { res ->
                    _state.update { it.copy(isMutating = false, cliSettings = res.settings) }
                }
                .onFailure { err ->
                    _state.update {
                        it.copy(
                            isMutating = false,
                            errorBanner = mapBannerError(err) { updateCliEnumSetting(key, value) },
                        )
                    }
                }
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

    private fun formatError(err: Throwable): String = GatewayErrorMapper.map(err).message
}
