package us.snakepit.gravitywell.ui.actions

import androidx.annotation.Keep
import androidx.compose.runtime.Immutable
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import us.snakepit.gravitywell.ui.deck.AgentItemDto
import us.snakepit.gravitywell.ui.deck.EcosystemModelItemDto
import us.snakepit.gravitywell.ui.sessions.FolderPickerState

enum class ActionsSubTab(val label: String) {
    INBOX("Inbox"),
    JOBS("Jobs"),
    BUNDLES("Bundles"),
    ISSUES("Issues"),
}

enum class BundleCategoryFilter(val label: String) {
    ALL("All"),
    INSTALLED("Installed"),
    ASSISTANT("Assistant"),
    ENGINEERING("Engineering"),
    CUSTOM("Custom"),
}

enum class InboxFilter(val apiView: String, val label: String) {
    INBOX("inbox", "All"),
    ATTENTION("attention", "Attention"),
    REPORTS("reports", "Reports"),
    ERRORS("errors", "Errors"),
    STARRED("starred", "Starred"),
    QUIET("quiet", "Quiet"),
    ARCHIVE("archive", "Archive"),
}

enum class ReportViewMode(val label: String) {
    REPORT("Report"),
    DIFF("Diff"),
}

@Serializable
data class ActionsSummaryDto(
    @SerialName("actions_enabled") val actionsEnabled: Boolean = false,
    @SerialName("unread_inbox") val unreadInbox: Int = 0,
    @SerialName("attention_count") val attentionCount: Int = 0,
    @SerialName("active_runs") val activeRuns: Int = 0,
    @SerialName("awaiting_approval") val awaitingApproval: Int = 0,
    @SerialName("issues_count") val issuesCount: Int = 0,
    @SerialName("broken_jobs_count") val brokenJobsCount: Int = 0,
    @SerialName("unread_errors_count") val unreadErrorsCount: Int = 0,
    @SerialName("enabled_jobs") val enabledJobs: Int = 0,
    @SerialName("total_jobs") val totalJobs: Int = 0,
    @SerialName("latest_run_id") val latestRunId: String? = null,
    @SerialName("latest_run_at") val latestRunAt: String? = null,
)

@Serializable
data class ActionJobDto(
    @SerialName("job_id") val jobId: String,
    val name: String,
    val description: String = "",
    val enabled: Boolean = true,
    @SerialName("trigger_type") val triggerType: String = "cron",
    @SerialName("cron_expr") val cronExpr: String? = null,
    val timezone: String = "America/New_York",
    @SerialName("run_at") val runAt: String? = null,
    @SerialName("misfire_policy") val misfirePolicy: String = "skip",
    val cwd: String = "",
    @SerialName("add_dirs") val addDirs: List<String> = emptyList(),
    val prompt: String = "",
    val agent: String? = null,
    val model: String = "gemini-helium",
    @SerialName("thought_level") val thoughtLevel: String = "low",
    @SerialName("session_mode") val sessionMode: String = "ephemeral",
    @SerialName("rolling_session_id") val rollingSessionId: String? = null,
    @SerialName("permission_policy") val permissionPolicy: String = "auto_sandbox",
    @SerialName("allowed_commands") val allowedCommands: List<String> = emptyList(),
    @SerialName("approval_timeout_seconds") val approvalTimeoutSeconds: Int = 900,
    @SerialName("max_duration_seconds") val maxDurationSeconds: Int = 300,
    @SerialName("max_tool_calls") val maxToolCalls: Int = 40,
    @SerialName("quota_min_5h_percent") val quotaMin5hPercent: Int = 20,
    @SerialName("quota_min_weekly_percent") val quotaMinWeeklyPercent: Int = 15,
    val priority: String = "normal",
    @SerialName("gate_command") val gateCommand: List<String> = emptyList(),
    @SerialName("notify_on") val notifyOn: String = "attention_and_errors",
    @SerialName("failure_streak") val failureStreak: Int = 0,
    @SerialName("auto_paused_reason") val autoPausedReason: String? = null,
    @SerialName("next_run_at") val nextRunAt: String? = null,
    @SerialName("last_run_at") val lastRunAt: String? = null,
    @SerialName("last_run_status") val lastRunStatus: String? = null,
    @SerialName("issue_reasons") val issueReasons: List<String> = emptyList(),
    @SerialName("created_at") val createdAt: String = "",
    @SerialName("updated_at") val updatedAt: String = "",
)

@Serializable
data class ActionJobsListResponse(
    @SerialName("actions_enabled") val actionsEnabled: Boolean = false,
    val items: List<ActionJobDto> = emptyList(),
)

@Serializable
data class ActionRunDto(
    @SerialName("run_id") val runId: String,
    @SerialName("job_id") val jobId: String,
    @SerialName("job_name") val jobName: String,
    @SerialName("trigger_source") val triggerSource: String = "schedule",
    val status: String = "queued",
    @SerialName("attention_level") val attentionLevel: String = "normal",
    @SerialName("attention_reason") val attentionReason: String? = null,
    @SerialName("session_id") val sessionId: String? = null,
    val model: String? = null,
    @SerialName("thought_level") val thoughtLevel: String? = null,
    @SerialName("gate_exit_code") val gateExitCode: Int? = null,
    @SerialName("gate_output_excerpt") val gateOutputExcerpt: String? = null,
    val summary: String = "",
    @SerialName("report_markdown") val reportMarkdown: String = "",
    @SerialName("diff_vs_previous") val diffVsPrevious: String? = null,
    @SerialName("changed_from_previous") val changedFromPrevious: Boolean = true,
    @SerialName("has_diff") val hasDiff: Boolean = false,
    @SerialName("error_code") val errorCode: String? = null,
    @SerialName("error_message") val errorMessage: String? = null,
    @SerialName("tokens_used") val tokensUsed: Int = 0,
    @SerialName("tool_call_count") val toolCallCount: Int = 0,
    @SerialName("duration_ms") val durationMs: Int = 0,
    @SerialName("is_read") val isRead: Boolean = false,
    @SerialName("is_starred") val isStarred: Boolean = false,
    @SerialName("is_archived") val isArchived: Boolean = false,
    @SerialName("should_notify") val shouldNotify: Boolean = false,
    @SerialName("snoozed_until") val snoozedUntil: String? = null,
    @SerialName("started_at") val startedAt: String = "",
    @SerialName("finished_at") val finishedAt: String? = null,
)

@Serializable
data class ActionRunsListResponse(
    val items: List<ActionRunDto> = emptyList(),
    val total: Int = 0,
    val limit: Int = 50,
    val offset: Int = 0,
)

@Serializable
data class ActionIssuesResponse(
    @SerialName("broken_jobs") val brokenJobs: List<ActionJobDto> = emptyList(),
    @SerialName("failed_runs") val failedRuns: List<ActionRunDto> = emptyList(),
    @SerialName("total_issues") val totalIssues: Int = 0,
)

@Serializable
data class CreateActionJobRequestDto(
    val name: String,
    val description: String = "",
    val enabled: Boolean = true,
    @SerialName("trigger_type") val triggerType: String = "cron",
    @SerialName("cron_expr") val cronExpr: String? = null,
    val timezone: String = "America/New_York",
    @SerialName("run_at") val runAt: String? = null,
    @SerialName("misfire_policy") val misfirePolicy: String = "skip",
    val cwd: String? = null,
    val prompt: String,
    val agent: String? = null,
    val model: String? = null,
    @SerialName("thought_level") val thoughtLevel: String = "low",
    @SerialName("session_mode") val sessionMode: String = "ephemeral",
    @SerialName("permission_policy") val permissionPolicy: String = "auto_sandbox",
    @SerialName("max_duration_seconds") val maxDurationSeconds: Int = 300,
    @SerialName("max_tool_calls") val maxToolCalls: Int = 40,
    @SerialName("quota_min_5h_percent") val quotaMin5hPercent: Int = 20,
    @SerialName("quota_min_weekly_percent") val quotaMinWeeklyPercent: Int = 15,
    val priority: String = "normal",
    @SerialName("gate_command") val gateCommand: List<String> = emptyList(),
    @SerialName("notify_on") val notifyOn: String = "attention_and_errors",
)

@Serializable
data class UpdateActionJobRequestDto(
    val name: String? = null,
    val description: String? = null,
    val enabled: Boolean? = null,
    @SerialName("trigger_type") val triggerType: String? = null,
    @SerialName("cron_expr") val cronExpr: String? = null,
    val timezone: String? = null,
    @SerialName("run_at") val runAt: String? = null,
    @SerialName("misfire_policy") val misfirePolicy: String? = null,
    val cwd: String? = null,
    val prompt: String? = null,
    val agent: String? = null,
    val model: String? = null,
    @SerialName("thought_level") val thoughtLevel: String? = null,
    @SerialName("session_mode") val sessionMode: String? = null,
    @SerialName("permission_policy") val permissionPolicy: String? = null,
    @SerialName("quota_min_5h_percent") val quotaMin5hPercent: Int? = null,
    @SerialName("quota_min_weekly_percent") val quotaMinWeeklyPercent: Int? = null,
    val priority: String? = null,
    @SerialName("gate_command") val gateCommand: List<String>? = null,
    @SerialName("notify_on") val notifyOn: String? = null,
)

@Serializable
data class TriggerJobRequestDto(
    @SerialName("trigger_source") val triggerSource: String = "manual",
    val payload: String? = null,
    @SerialName("bypass_gate") val bypassGate: Boolean = false,
    @SerialName("bypass_quota") val bypassQuota: Boolean = false,
)

@Serializable
data class UpdateRunTriageRequestDto(
    @SerialName("is_read") val isRead: Boolean? = null,
    @SerialName("is_starred") val isStarred: Boolean? = null,
    @SerialName("is_archived") val isArchived: Boolean? = null,
)

@Serializable
data class CronPreviewRequestDto(
    @SerialName("cron_expr") val cronExpr: String,
    val timezone: String = "America/New_York",
    val count: Int = 3,
)

@Serializable
data class CronPreviewResponseDto(
    @SerialName("cron_expr") val cronExpr: String = "",
    val timezone: String = "",
    @SerialName("next_runs") val nextRuns: List<String> = emptyList(),
)

internal fun parseActionIsoInstantOrNull(iso: String): Instant? {
    val clean = iso.trim()
    if (clean.isEmpty()) return null
    return runCatching { Instant.parse(clean) }.getOrNull()
        ?: runCatching { OffsetDateTime.parse(clean).toInstant() }.getOrNull()
}

@Immutable
data class ActionJobFormState(
    val editingJobId: String? = null,
    val name: String = "",
    val description: String = "",
    val triggerType: String = "cron",
    val cronExpr: String = "0 7 * * *",
    val timezone: String = ZoneId.systemDefault().id,
    val runAt: String = "",
    val cwd: String = "",
    val prompt: String = "",
    val agent: String = "",
    val model: String = "",
    val thoughtLevel: String = "low",
    val sessionMode: String = "ephemeral",
    val permissionPolicy: String = "auto_sandbox",
    val quotaMin5hPercent: Int = 20,
    val quotaMinWeeklyPercent: Int = 15,
    val priority: String = "normal",
    val gateCommandText: String = "",
    val notifyOn: String = "attention_and_errors",
    val nextRunsPreview: List<String> = emptyList(),
    val cronError: String? = null,
    val isSubmitting: Boolean = false,
    val errorMessage: String? = null,
) {
    val effectiveCronError: String?
        get() = when {
            triggerType != "cron" -> null
            cronExpr.isBlank() -> "Cron expression is required."
            else -> cronError?.takeIf { it.isNotBlank() }
        }

    val effectiveRunAtError: String?
        get() = when {
            triggerType != "once" -> null
            runAt.isBlank() -> "Run date and time is required."
            parseActionIsoInstantOrNull(runAt) == null -> "Enter a valid date and time."
            else -> null
        }

    val canSubmit: Boolean
        get() = !isSubmitting &&
            name.isNotBlank() &&
            prompt.isNotBlank() &&
            effectiveCronError == null &&
            effectiveRunAtError == null
}

// ── Workflow Bundles DTOs & UI State ────────────────────────────────────────

@Keep
@Serializable
data class BundleAgentItemDto(
    val slug: String,
    @SerialName("display_name") val displayName: String = "",
    val description: String = "",
    val icon: String = "robot",
    val color: String = "cyan",
    val installed: Boolean = false,
)

@Keep
@Serializable
data class BundleSkillItemDto(
    val slug: String,
    val description: String = "",
    val installed: Boolean = false,
)

@Keep
@Serializable
data class BundleRuleItemDto(
    val slug: String,
    val installed: Boolean = false,
)

@Keep
@Serializable
data class BundlePluginItemDto(
    val name: String,
    val target: String = "",
    val description: String = "",
    val installed: Boolean = false,
)

@Keep
@Serializable
data class BundleActionJobItemDto(
    val id: String,
    val name: String,
    val description: String = "",
    @SerialName("cron_expr") val cronExpr: String? = null,
    val agent: String? = null,
    val installed: Boolean = false,
)

@Keep
@Serializable
data class WorkflowBundleDto(
    val id: String,
    val name: String,
    val tagline: String = "",
    val description: String = "",
    val category: String = "custom",
    val icon: String = "sparkles",
    val color: String = "cyan",
    val builtin: Boolean = false,
    val status: String = "available",
    @SerialName("installed_count") val installedCount: Int = 0,
    @SerialName("total_count") val totalCount: Int = 0,
    @SerialName("applied_at") val appliedAt: String? = null,
    val agents: List<BundleAgentItemDto> = emptyList(),
    val skills: List<BundleSkillItemDto> = emptyList(),
    val rules: List<BundleRuleItemDto> = emptyList(),
    val plugins: List<BundlePluginItemDto> = emptyList(),
    @SerialName("action_jobs") val actionJobs: List<BundleActionJobItemDto> = emptyList(),
) {
    val isInstalled: Boolean get() = status == "installed"
    val isPartial: Boolean get() = status == "partial"
}

@Keep
@Serializable
data class BundlesListResponseDto(
    @SerialName("actions_enabled") val actionsEnabled: Boolean = false,
    val items: List<WorkflowBundleDto> = emptyList(),
)

@Keep
@Serializable
data class ApplyBundleRequestDto(
    @SerialName("include_agents") val includeAgents: List<String>? = null,
    @SerialName("include_skills") val includeSkills: List<String>? = null,
    @SerialName("include_rules") val includeRules: List<String>? = null,
    @SerialName("include_plugins") val includePlugins: List<String>? = null,
    @SerialName("include_action_jobs") val includeActionJobs: List<String>? = null,
    @SerialName("enable_action_jobs") val enableActionJobs: Boolean = false,
    @SerialName("overwrite_existing") val overwriteExisting: Boolean = false,
    val workspace: String? = null,
)

@Keep
@Serializable
data class ApplyBundleResponseDto(
    val bundle: WorkflowBundleDto,
    val applied: List<String> = emptyList(),
    val skipped: List<String> = emptyList(),
    val errors: List<String> = emptyList(),
)

@Keep
@Serializable
data class RemoveBundleResponseDto(
    val bundle: WorkflowBundleDto,
    val removed: List<String> = emptyList(),
    val skipped: List<String> = emptyList(),
)

@Keep
@Serializable
data class PackCustomBundleRequestDto(
    val id: String,
    val name: String,
    val tagline: String = "",
    val description: String = "",
    val category: String = "custom",
    val icon: String = "sparkles",
    val color: String = "cyan",
    @SerialName("agent_slugs") val agentSlugs: List<String> = emptyList(),
    @SerialName("skill_slugs") val skillSlugs: List<String> = emptyList(),
    @SerialName("rule_slugs") val ruleSlugs: List<String> = emptyList(),
    @SerialName("plugin_names") val pluginNames: List<String> = emptyList(),
    @SerialName("action_job_ids") val actionJobIds: List<String> = emptyList(),
)

@Keep
@Serializable
data class DeleteBundleResponseDto(
    val deleted: Boolean = false,
    val id: String = "",
)

@Keep
@Serializable
data class ExportBundlePluginRequestDto(
    @SerialName("target_parent_dir") val targetParentDir: String? = null,
)

@Keep
@Serializable
data class ExportBundlePluginResponseDto(
    val exported: Boolean = false,
    val id: String = "",
    @SerialName("plugin_path") val pluginPath: String = "",
    val files: List<String> = emptyList(),
)

@Immutable
data class BundleApplyDraftState(
    val selectedAgents: Set<String> = emptySet(),
    val selectedSkills: Set<String> = emptySet(),
    val selectedRules: Set<String> = emptySet(),
    val selectedPlugins: Set<String> = emptySet(),
    val selectedActionJobs: Set<String> = emptySet(),
    val enableActionJobs: Boolean = false,
    val overwriteExisting: Boolean = false,
    val isBusy: Boolean = false,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
) {
    val selectedTotalCount: Int
        get() = selectedAgents.size + selectedSkills.size + selectedRules.size +
            selectedPlugins.size + selectedActionJobs.size
}

@Immutable
data class PackBundleFormState(
    val name: String = "",
    val id: String = "",
    val idManuallyEdited: Boolean = false,
    val tagline: String = "",
    val description: String = "",
    val icon: String = "sparkles",
    val color: String = "cyan",
    val availableAgents: List<Pair<String, String>> = emptyList(),
    val availableSkills: List<Pair<String, String>> = emptyList(),
    val availableRules: List<Pair<String, String>> = emptyList(),
    val availablePlugins: List<Pair<String, String>> = emptyList(),
    val availableActionJobs: List<Pair<String, String>> = emptyList(),
    val selectedAgents: Set<String> = emptySet(),
    val selectedSkills: Set<String> = emptySet(),
    val selectedRules: Set<String> = emptySet(),
    val selectedPlugins: Set<String> = emptySet(),
    val selectedActionJobs: Set<String> = emptySet(),
    val isLoadingInventory: Boolean = false,
    val isSubmitting: Boolean = false,
    val errorMessage: String? = null,
) {
    val selectedTotalCount: Int
        get() = selectedAgents.size + selectedSkills.size + selectedRules.size +
            selectedPlugins.size + selectedActionJobs.size
}

@Immutable
data class ActionsUiState(
    val actionsEnabled: Boolean = true,
    val isLoading: Boolean = false,
    val subTab: ActionsSubTab = ActionsSubTab.INBOX,
    val inboxFilter: InboxFilter = InboxFilter.INBOX,
    val searchQuery: String = "",
    val summary: ActionsSummaryDto = ActionsSummaryDto(),
    val runs: List<ActionRunDto> = emptyList(),
    val jobs: List<ActionJobDto> = emptyList(),
    val brokenJobs: List<ActionJobDto> = emptyList(),
    val failedRuns: List<ActionRunDto> = emptyList(),
    val selectedRun: ActionRunDto? = null,
    val reportViewMode: ReportViewMode = ReportViewMode.REPORT,
    val showJobEditorSheet: Boolean = false,
    val jobForm: ActionJobFormState = ActionJobFormState(),
    val availableModels: List<EcosystemModelItemDto> = emptyList(),
    val gatewayDefaultModel: String? = null,
    val modelsLoadFailed: Boolean = false,
    val availableAgents: List<AgentItemDto> = emptyList(),
    val folderPicker: FolderPickerState = FolderPickerState(),
    val confirmDeleteJob: ActionJobDto? = null,
    val bundles: List<WorkflowBundleDto> = emptyList(),
    val bundlesLoading: Boolean = false,
    val bundleSearchQuery: String = "",
    val bundleCategoryFilter: BundleCategoryFilter = BundleCategoryFilter.ALL,
    val selectedBundle: WorkflowBundleDto? = null,
    val bundleApplyDraft: BundleApplyDraftState = BundleApplyDraftState(),
    val showPackBundleSheet: Boolean = false,
    val packBundleForm: PackBundleFormState = PackBundleFormState(),
    val confirmRemoveBundle: WorkflowBundleDto? = null,
    val confirmDeleteCustomBundle: WorkflowBundleDto? = null,
    val noticeBanner: String? = null,
    val errorBanner: String? = null,
)
