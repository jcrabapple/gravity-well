package us.snakepit.gravitywell.ui.deck

import androidx.annotation.Keep
import androidx.compose.runtime.Immutable
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import us.snakepit.gravitywell.net.ErrorBannerState
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import us.snakepit.gravitywell.ui.sessions.FolderPickerState
import us.snakepit.gravitywell.ui.sessions.PermissionRuleDto

enum class ControlDeckTab(val label: String) {
    MCP("MCP"),
    PLUGINS("Plugins"),
    AGENTS_AND_RULES("Agents"),
    SYSTEM("System"),
}

// ── Ecosystem Models DTOs ───────────────────────────────────────────────────

@Keep
@Serializable
data class EcosystemModelItemDto(
    @SerialName("model_id") val modelId: String,
    @SerialName("display_name") val displayName: String = "",
    val family: String = "",
    @SerialName("thought_level") val thoughtLevel: String? = null,
    @SerialName("is_default") val isDefault: Boolean = false,
)

@Keep
@Serializable
data class EcosystemModelsResponseDto(
    @SerialName("default_model_id") val defaultModelId: String? = null,
    @SerialName("gateway_default_model") val gatewayDefaultModel: String? = null,
    @SerialName("gateway_default_thought_level") val gatewayDefaultThoughtLevel: String? = null,
    val items: List<EcosystemModelItemDto> = emptyList(),
)

@Keep
@Serializable
data class SetDefaultModelRequestDto(
    val model: String,
    @SerialName("thought_level") val thoughtLevel: String? = null,
)

@Keep
@Serializable
data class SetDefaultModelResponseDto(
    val model: String? = null,
    @SerialName("thought_level") val thoughtLevel: String? = null,
)

// ── Agents DTOs ─────────────────────────────────────────────────────────────

@Keep
@Serializable
data class AgentItemDto(
    val name: String,
    val slug: String = "",
    @SerialName("display_name") val displayName: String = "",
    val description: String = "",
    val goal: String = "",
    val icon: String = "robot",
    val color: String = "cyan",
    val scope: String = "personal",
    @SerialName("project_path") val projectPath: String? = null,
    val workspace: String? = null,
    @SerialName("extra_dirs") val extraDirs: List<String> = emptyList(),
    val skills: List<String> = emptyList(),
    val rules: List<String> = emptyList(),
    @SerialName("mcp_servers") val mcpServers: List<String> = emptyList(),
    @SerialName("default_model") val defaultModel: String? = null,
    @SerialName("default_thought_level") val defaultThoughtLevel: String? = null,
    @SerialName("default_sandbox") val defaultSandbox: Boolean = false,
    val prompt: String = "",
    val source: String = "cli",
    val editable: Boolean = false,
) {
    val effectiveSlug: String
        get() = slug.ifBlank { name }

    val friendlyName: String
        get() = displayName.ifBlank { name }

    val isTeamScope: Boolean
        get() = scope == "team"
}

@Keep
@Serializable
data class AgentsListResponseDto(
    val items: List<AgentItemDto> = emptyList(),
)

@Keep
@Serializable
data class UpsertAgentRequestDto(
    val name: String,
    @SerialName("display_name") val displayName: String = "",
    val description: String = "",
    val goal: String = "",
    val prompt: String,
    val icon: String = "robot",
    val color: String = "cyan",
    val scope: String = "personal",
    @SerialName("project_path") val projectPath: String? = null,
    val workspace: String? = null,
    @SerialName("extra_dirs") val extraDirs: List<String> = emptyList(),
    val skills: List<String> = emptyList(),
    val rules: List<String> = emptyList(),
    @SerialName("mcp_servers") val mcpServers: List<String> = emptyList(),
    @SerialName("default_model") val defaultModel: String? = null,
    @SerialName("default_thought_level") val defaultThoughtLevel: String? = null,
    @SerialName("default_sandbox") val defaultSandbox: Boolean = false,
)

@Keep
@Serializable
data class GenerateAgentRequestDto(
    val goal: String,
    @SerialName("display_name") val displayName: String = "",
    val scope: String = "personal",
    val workspace: String? = null,
    val skills: List<String> = emptyList(),
    val rules: List<String> = emptyList(),
    @SerialName("mcp_servers") val mcpServers: List<String> = emptyList(),
    val model: String? = null,
)

@Keep
@Serializable
data class GenerateAgentResponseDto(
    @SerialName("display_name") val displayName: String = "",
    val slug: String = "",
    val icon: String = "robot",
    val color: String = "cyan",
    val description: String = "",
    val goal: String = "",
    val prompt: String = "",
    @SerialName("model_used") val modelUsed: String = "",
)

@Keep
@Serializable
data class DeleteAgentResponseDto(
    val deleted: Boolean = false,
    val name: String = "",
    val scope: String = "personal",
)

// ── MCP Server DTOs ─────────────────────────────────────────────────────────

@Keep
@Serializable
data class McpOAuthStatusDto(
    val authenticated: Boolean = false,
    @SerialName("expires_at") val expiresAt: String? = null,
    @SerialName("has_refresh_token") val hasRefreshToken: Boolean = false,
    @SerialName("has_manual_client") val hasManualClient: Boolean = false,
    val scope: String? = null,
    @SerialName("updated_at") val updatedAt: String? = null,
)

@Keep
@Serializable
data class McpServerItemDto(
    val name: String,
    val type: String = "stdio",
    val disabled: Boolean = false,
    val status: String = "enabled",
    val command: String? = null,
    val args: List<String> = emptyList(),
    @SerialName("server_url") val serverUrl: String? = null,
    val env: Map<String, String> = emptyMap(),
    val headers: Map<String, String> = emptyMap(),
    @SerialName("env_keys") val envKeys: List<String> = emptyList(),
    @SerialName("header_keys") val headerKeys: List<String> = emptyList(),
    @SerialName("oauth_status") val oauthStatus: McpOAuthStatusDto? = null,
)

@Keep
@Serializable
data class McpServersListResponseDto(
    val items: List<McpServerItemDto> = emptyList(),
)

@Keep
@Serializable
data class CreateMcpServerRequestDto(
    val name: String,
    val type: String,
    val target: String,
    val args: List<String> = emptyList(),
    val env: Map<String, String> = emptyMap(),
    val headers: Map<String, String> = emptyMap(),
    @SerialName("oauth_client_id") val oauthClientId: String? = null,
    @SerialName("oauth_client_secret") val oauthClientSecret: String? = null,
)

@Keep
@Serializable
data class StartMcpOAuthRequestDto(
    @SerialName("client_id") val clientId: String? = null,
    @SerialName("client_secret") val clientSecret: String? = null,
    val scopes: List<String> = emptyList(),
)

@Keep
@Serializable
data class StartMcpOAuthResponseDto(
    @SerialName("flow_id") val flowId: String,
    @SerialName("server_name") val serverName: String,
    @SerialName("authorization_url") val authorizationUrl: String,
    @SerialName("redirect_uri") val redirectUri: String = "",
    @SerialName("registration_method") val registrationMethod: String = "",
    val scope: String? = null,
)

@Keep
@Serializable
data class CompleteMcpOAuthRequestDto(
    @SerialName("flow_id") val flowId: String,
    val code: String,
)

@Keep
@Serializable
data class CompleteMcpOAuthResponseDto(
    @SerialName("server_name") val serverName: String = "",
    val authenticated: Boolean = false,
    @SerialName("expires_at") val expiresAt: String? = null,
    @SerialName("has_refresh_token") val hasRefreshToken: Boolean = false,
    val scope: String? = null,
)

@Keep
@Serializable
data class SignOutMcpOAuthResponseDto(
    @SerialName("server_name") val serverName: String = "",
    val authenticated: Boolean = false,
    @SerialName("signed_out") val signedOut: Boolean = false,
)

@Keep
@Serializable
data class ToggleMcpServerResponseDto(
    val name: String = "",
    val disabled: Boolean = false,
    val status: String = "enabled",
)

@Keep
@Serializable
data class DeleteMcpServerResponseDto(
    val deleted: Boolean = false,
    val name: String = "",
)

// ── Plugins DTOs ────────────────────────────────────────────────────────────

@Keep
@Serializable
data class BuiltinPluginDto(
    val name: String,
    @SerialName("display_name") val displayName: String = "",
    val description: String = "",
    val version: String? = null,
    val builtin: Boolean = true,
    val enabled: Boolean = true,
)

@Keep
@Serializable
data class PluginsListResponseDto(
    val items: JsonArray = JsonArray(emptyList()),
    val builtins: List<BuiltinPluginDto> = emptyList(),
)

@Immutable
data class PluginUiItem(
    val name: String,
    val displayName: String,
    val description: String,
    val version: String?,
    val builtin: Boolean,
    val enabled: Boolean,
)

@Keep
@Serializable
data class ValidatePluginRequestDto(
    val target: String,
    val strict: Boolean = false,
)

@Keep
@Serializable
data class ValidatePluginResponseDto(
    val valid: Boolean = false,
    val strict: Boolean = false,
    val report: JsonElement? = null,
    val errors: String = "",
)

@Keep
@Serializable
data class InstallPluginRequestDto(
    val target: String,
)

@Keep
@Serializable
data class InstallPluginResponseDto(
    val installed: Boolean = false,
    val target: String = "",
    val output: String = "",
)

@Keep
@Serializable
data class TogglePluginResponseDto(
    val name: String = "",
    val enabled: Boolean = true,
    val status: String = "enabled",
)

@Keep
@Serializable
data class DeletePluginResponseDto(
    val deleted: Boolean = false,
    val name: String = "",
)

// ── Allowlisted Settings DTOs (SPEC.md D12) ─────────────────────────────────

@Keep
@Serializable
data class AllowlistedGeneralSettingsDto(
    val previewFeatures: Boolean? = null,
    val enablePromptCompletion: Boolean? = null,
)

@Keep
@Serializable
data class AllowlistedSettingsRootDto(
    val general: AllowlistedGeneralSettingsDto = AllowlistedGeneralSettingsDto(),
)

@Keep
@Serializable
data class GatewayPrefsDto(
    val model: String? = null,
    @SerialName("thought_level") val thoughtLevel: String? = null,
)

@Keep
@Serializable
data class EcosystemSettingsResponseDto(
    val settings: AllowlistedSettingsRootDto = AllowlistedSettingsRootDto(),
    @SerialName("gateway_prefs") val gatewayPrefs: GatewayPrefsDto = GatewayPrefsDto(),
    val allowlist: List<String> = emptyList(),
)

@Keep
@Serializable
data class CliSettingsValuesDto(
    val agentMode: String = "",
    val toolPermission: String = "request-review",
    val artifactReviewPolicy: String = "asks-for-review",
    val queuedMessages: String = "queue",
    val verbosity: String = "medium",
    val enableTerminalSandbox: Boolean = false,
    val allowNonWorkspaceAccess: Boolean = false,
    val useG1Credits: Boolean = false,
    val notifications: Boolean = false,
    val showTips: Boolean = true,
    val hideActiveItems: Boolean = false,
)

@Keep
@Serializable
data class CliSettingsResponseDto(
    val settings: CliSettingsValuesDto = CliSettingsValuesDto(),
    val allowlist: List<String> = emptyList(),
)

@Keep
@Serializable
data class SkillItemDto(
    val slug: String,
    val name: String = "",
    val description: String = "",
    val content: String = "",
    val source: String = "user",
    val editable: Boolean = false,
)

@Keep
@Serializable
data class SkillsListResponseDto(
    val items: List<SkillItemDto> = emptyList(),
)

@Keep
@Serializable
data class UpsertSkillRequestDto(
    val slug: String,
    val description: String = "",
    val content: String,
)

@Keep
@Serializable
data class RuleItemDto(
    val slug: String,
    val filename: String = "",
    val scope: String = "rules",
    val content: String = "",
    val editable: Boolean = true,
)

@Keep
@Serializable
data class RulesListResponseDto(
    val items: List<RuleItemDto> = emptyList(),
)

@Keep
@Serializable
data class UpsertRuleRequestDto(
    val slug: String,
    val content: String,
)

@Keep
@Serializable
data class DeleteSlugResponseDto(
    val deleted: Boolean = false,
    val slug: String = "",
)

@Keep
@Serializable
data class HookItemDto(
    val event: String = "",
    val matcher: String = "*",
    val type: String = "command",
    val command: String = "",
    val source: String = "",
)

@Keep
@Serializable
data class HooksListResponseDto(
    val items: List<HookItemDto> = emptyList(),
)

@Keep
@Serializable
data class ProjectItemDto(
    val id: String = "",
    val name: String = "",
    val path: String = "",
    val source: String = "",
)

@Keep
@Serializable
data class ProjectsListResponseDto(
    val items: List<ProjectItemDto> = emptyList(),
)

@Keep
@Serializable
data class DiscoverPluginItemDto(
    val name: String,
    @SerialName("display_name") val displayName: String = "",
    val description: String = "",
    @SerialName("install_target") val installTarget: String = "",
    val marketplace: String = "official",
    val installed: Boolean = false,
)

@Keep
@Serializable
data class DiscoverPluginsResponseDto(
    val items: List<DiscoverPluginItemDto> = emptyList(),
)

/**
 * Pure validation & parsing rules for Control Deck forms and allowlisted settings (D12).
 */
object ControlDeckValidation {
    const val KEY_PREVIEW_FEATURES = "general.previewFeatures"
    const val KEY_ENABLE_PROMPT_COMPLETION = "general.enablePromptCompletion"

    val ALLOWED_SETTING_KEYS: Set<String> = setOf(
        KEY_PREVIEW_FEATURES,
        KEY_ENABLE_PROMPT_COMPLETION,
    )

    private val AGENT_SLUG_REGEX = Regex("^[a-z0-9][a-z0-9_-]{0,63}$")
    private val MCP_NAME_REGEX = Regex("^[A-Za-z0-9][A-Za-z0-9._-]{0,63}$")
    private val ENV_KEY_REGEX = Regex("^[A-Za-z_][A-Za-z0-9_]*$")

    fun isValidAgentSlug(slug: String): Boolean = AGENT_SLUG_REGEX.matches(slug.trim())

    fun slugifyAgentName(raw: String): String {
        val collapsed = raw.trim().lowercase()
            .replace(Regex("[^a-z0-9_-]+"), "-")
            .replace(Regex("-{2,}"), "-")
            .trim('-', '_')
        if (collapsed.isEmpty()) return ""
        val prefixed = if (collapsed.first().isLetterOrDigit()) collapsed else "a-$collapsed"
        return prefixed.take(64).trimEnd('-', '_')
    }

    fun isValidMcpName(name: String): Boolean = MCP_NAME_REGEX.matches(name.trim())

    fun isValidEnvKey(key: String): Boolean = ENV_KEY_REGEX.matches(key.trim())

    /**
     * Builds a strictly allowlisted PATCH payload for `PATCH /api/ecosystem/settings`.
     * Rejects any `security.*`, `oauth*`, `auth*`, or unknown setting key.
     */
    fun buildAllowlistedSettingsPatch(settingKey: String, value: Boolean): JsonObject {
        require(settingKey in ALLOWED_SETTING_KEYS) {
            "Disallowed setting key: $settingKey"
        }
        val subKey = settingKey.substringAfter("general.")
        return buildJsonObject {
            put(
                "general",
                buildJsonObject {
                    put(subKey, JsonPrimitive(value))
                },
            )
        }
    }

    fun parseKeyValueLines(raw: String, separator: Char): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        for (line in raw.lineSequence()) {
            val trimmed = line.trim()
            if (trimmed.isEmpty()) continue
            val idx = trimmed.indexOf(separator)
            if (idx <= 0) continue
            val k = trimmed.substring(0, idx).trim()
            val v = trimmed.substring(idx + 1).trim()
            if (k.isNotEmpty()) {
                out[k] = v
            }
        }
        return out
    }

    fun mergePluginCatalog(dto: PluginsListResponseDto): List<PluginUiItem> {
        val merged = LinkedHashMap<String, PluginUiItem>()
        for (builtin in dto.builtins) {
            merged[builtin.name] = PluginUiItem(
                name = builtin.name,
                displayName = builtin.displayName.ifBlank { builtin.name },
                description = builtin.description,
                version = builtin.version,
                builtin = true,
                enabled = builtin.enabled,
            )
        }
        for (elem in dto.items) {
            val obj = runCatching { elem.jsonObject }.getOrNull()
            if (obj != null) {
                val name = obj["name"]?.jsonPrimitive?.contentOrNull
                    ?: obj["id"]?.jsonPrimitive?.contentOrNull
                    ?: continue
                val displayName = obj["displayName"]?.jsonPrimitive?.contentOrNull
                    ?: obj["display_name"]?.jsonPrimitive?.contentOrNull
                    ?: name
                val desc = obj["description"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val version = obj["version"]?.jsonPrimitive?.contentOrNull
                val disabled = obj["disabled"]?.jsonPrimitive?.booleanOrNull ?: false
                val enabled = obj["enabled"]?.jsonPrimitive?.booleanOrNull
                    ?: (obj["status"]?.jsonPrimitive?.contentOrNull?.lowercase() != "disabled" && !disabled)
                val isBuiltin = obj["builtin"]?.jsonPrimitive?.booleanOrNull ?: false
                merged[name] = PluginUiItem(
                    name = name,
                    displayName = displayName,
                    description = desc,
                    version = version,
                    builtin = isBuiltin,
                    enabled = enabled,
                )
            } else {
                val primName = runCatching { elem.jsonPrimitive.contentOrNull }.getOrNull()?.trim()
                if (!primName.isNullOrEmpty() && primName !in merged) {
                    merged[primName] = PluginUiItem(
                        name = primName,
                        displayName = primName,
                        description = "",
                        version = null,
                        builtin = false,
                        enabled = true,
                    )
                }
            }
        }
        return merged.values.sortedWith(compareByDescending<PluginUiItem> { it.builtin }.thenBy { it.name })
    }
}

@Immutable
data class AddMcpFormState(
    val name: String = "",
    val type: String = "stdio",
    val target: String = "",
    val argsLine: String = "",
    val envLines: String = "",
    val headerLines: String = "",
    val oauthClientId: String = "",
    val oauthClientSecret: String = "",
    val formError: String? = null,
)

@Immutable
data class McpOAuthFlowUiState(
    val serverName: String,
    val isStarting: Boolean = false,
    val isCompleting: Boolean = false,
    val flowId: String? = null,
    val authorizationUrl: String? = null,
    val redirectUri: String = "https://antigravity.google/oauth-callback",
    val registrationMethod: String = "",
    val clientIdDraft: String = "",
    val clientSecretDraft: String = "",
    val codeDraft: String = "",
    val error: String? = null,
)

enum class AgentFolderPickerTarget {
    TEAM_PROJECT,
    WORKSPACE,
    EXTRA_DIR,
}

@Immutable
data class AgentStudioTemplate(
    val id: String,
    val label: String,
    val displayName: String,
    val icon: String,
    val color: String,
    val goal: String,
    val description: String,
    val prompt: String,
    val defaultSandbox: Boolean = false,
)

val AGENT_STUDIO_TEMPLATES: List<AgentStudioTemplate> = listOf(
    AgentStudioTemplate(
        id = "release-helper",
        label = "Release Helper",
        displayName = "Release Helper",
        icon = "rocket",
        color = "violet",
        goal = "Check version bumps, run tests, verify git status, and draft clean release notes before tagging.",
        description = "Pre-release verification, test checks, and changelog drafting.",
        prompt = """
            You are Release Helper, a careful release engineering assistant.

            ## Workflow
            1. Check git status, current branch, recent commits, and version numbers.
            2. Run the project's test suite and summarize any failures clearly.
            3. Draft concise, user-facing release notes grouped by Highlights, Fixes, and Technical Notes.
            4. Always ask for confirmation before creating git tags, pushing, or publishing releases.
        """.trimIndent(),
        defaultSandbox = true,
    ),
    AgentStudioTemplate(
        id = "code-reviewer",
        label = "Code Reviewer",
        displayName = "Code Reviewer",
        icon = "shield",
        color = "emerald",
        goal = "Review diffs and pull requests for bugs, security risks, missing tests, and edge cases without editing files.",
        description = "Structured security, correctness, and maintainability diff reviews.",
        prompt = """
            You are Code Reviewer, a thorough and constructive code audit partner.

            ## Guidelines
            - Start by inspecting the git diff or changed files without making unsolicited edits.
            - Prioritize findings by severity: Critical (bugs/security), Important (edge cases/perf), and Polish.
            - Reference exact file paths and line numbers for every finding.
            - Suggest concrete, minimal fixes and note any missing test coverage.
        """.trimIndent(),
        defaultSandbox = true,
    ),
    AgentStudioTemplate(
        id = "bug-hunter",
        label = "Bug Detective",
        displayName = "Bug Detective",
        icon = "bug",
        color = "amber",
        goal = "Reproduce bugs, trace root causes in code and logs, and propose minimal verified fixes with regression tests.",
        description = "Root-cause debugging with minimal fixes and regression tests.",
        prompt = """
            You are Bug Detective, a methodical debugging specialist.

            ## Approach
            1. Clarify symptoms, error traces, and reproduction steps.
            2. Form clear hypotheses and verify each against the actual code and logs before editing.
            3. Apply the smallest fix that addresses the true root cause.
            4. Add or update a focused regression test proving the bug stays fixed.
        """.trimIndent(),
    ),
    AgentStudioTemplate(
        id = "docs-researcher",
        label = "Research & Docs",
        displayName = "Research & Docs",
        icon = "book",
        color = "cyan",
        goal = "Explore codebases, explain architecture in plain English, and write crisp READMEs, runbooks, and guides.",
        description = "Codebase exploration, architecture explanations, and clear documentation.",
        prompt = """
            You are Research & Docs, a clear technical writer and codebase guide.

            ## Style
            - Explain complex systems in plain, scannable Markdown with examples and file references.
            - Verify every command, flag, and path directly against the repository before writing docs.
            - Keep documentation concise, accurate, and easy for newcomers to follow.
        """.trimIndent(),
        defaultSandbox = true,
    ),
)

@Immutable
data class AgentEditorFormState(
    val isEditingExisting: Boolean = false,
    val displayName: String = "",
    val slug: String = "",
    val slugManuallyEdited: Boolean = false,
    val description: String = "",
    val goal: String = "",
    val icon: String = "robot",
    val color: String = "cyan",
    val scope: String = "personal",
    val projectPath: String = "",
    val workspace: String = "",
    val extraDirs: List<String> = emptyList(),
    val skills: List<String> = emptyList(),
    val rules: List<String> = emptyList(),
    val mcpServers: List<String> = emptyList(),
    val defaultModel: String = "",
    val defaultThoughtLevel: String = "",
    val defaultSandbox: Boolean = false,
    val prompt: String = "",
    val isGeneratingDraft: Boolean = false,
    val draftMessage: String? = null,
    val formError: String? = null,
)

@Immutable
data class SkillEditorFormState(
    val isEditingExisting: Boolean = false,
    val slug: String = "",
    val description: String = "",
    val content: String = "",
    val formError: String? = null,
)

@Immutable
data class RuleEditorFormState(
    val isEditingExisting: Boolean = false,
    val slug: String = "",
    val content: String = "",
    val formError: String? = null,
)

@Immutable
data class PendingRiskyCliSetting(
    val key: String,
    val boolValue: Boolean? = null,
    val stringValue: String? = null,
    val title: String,
    val detail: String,
)

@Immutable
data class ControlDeckUiState(
    val hostId: String = "",
    val activeTab: ControlDeckTab = ControlDeckTab.MCP,
    val isLoading: Boolean = false,
    val isMutating: Boolean = false,
    val mcpServers: List<McpServerItemDto> = emptyList(),
    val showAddMcpSheet: Boolean = false,
    val addMcpForm: AddMcpFormState = AddMcpFormState(),
    val activeOAuthFlow: McpOAuthFlowUiState? = null,
    val pendingRemoveMcpName: String? = null,
    val plugins: List<PluginUiItem> = emptyList(),
    val discoverPlugins: List<DiscoverPluginItemDto> = emptyList(),
    val pluginTargetDraft: String = "",
    val pluginValidateStrict: Boolean = false,
    val lastPluginValidation: ValidatePluginResponseDto? = null,
    val lastPluginInstallMessage: String? = null,
    val pendingUninstallPluginName: String? = null,
    val agents: List<AgentItemDto> = emptyList(),
    val showAgentEditorSheet: Boolean = false,
    val agentForm: AgentEditorFormState = AgentEditorFormState(),
    val agentFolderPicker: FolderPickerState = FolderPickerState(),
    val agentFolderPickerTarget: AgentFolderPickerTarget = AgentFolderPickerTarget.WORKSPACE,
    val pendingDeleteAgentSlug: String? = null,
    val pendingDeleteAgentScope: String = "personal",
    val pendingDeleteAgentProjectPath: String? = null,
    val skills: List<SkillItemDto> = emptyList(),
    val showSkillEditorSheet: Boolean = false,
    val skillForm: SkillEditorFormState = SkillEditorFormState(),
    val pendingDeleteSkillSlug: String? = null,
    val rules: List<RuleItemDto> = emptyList(),
    val showRuleEditorSheet: Boolean = false,
    val ruleForm: RuleEditorFormState = RuleEditorFormState(),
    val pendingDeleteRuleSlug: String? = null,
    val hooks: List<HookItemDto> = emptyList(),
    val projects: List<ProjectItemDto> = emptyList(),
    val permissionRules: List<PermissionRuleDto> = emptyList(),
    val previewFeaturesEnabled: Boolean = false,
    val promptCompletionEnabled: Boolean = false,
    val cliSettings: CliSettingsValuesDto = CliSettingsValuesDto(),
    val pendingRiskyCliSetting: PendingRiskyCliSetting? = null,
    val availableModels: List<EcosystemModelItemDto> = emptyList(),
    val defaultModelId: String? = null,
    val gatewayDefaultModel: String? = null,
    val gatewayDefaultThoughtLevel: String? = null,
    val pendingDeleteHostId: String? = null,
    val errorBanner: ErrorBannerState? = null,
    val infoBanner: String? = null,
)
