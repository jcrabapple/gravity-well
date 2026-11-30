package us.snakepit.gravitywell.ui.actions

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import us.snakepit.gravitywell.theme.GravityWellTheme
import us.snakepit.gravitywell.ui.console.ConsoleMarkdownParser
import us.snakepit.gravitywell.ui.console.DiffEngine
import us.snakepit.gravitywell.ui.console.DiffLineKind
import us.snakepit.gravitywell.ui.console.MarkdownStratumContent
import us.snakepit.gravitywell.ui.console.formatModelDisplayName
import us.snakepit.gravitywell.ui.sessions.compactTimestamp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ActionsScreen(
    state: ActionsUiState,
    onSelectSubTab: (ActionsSubTab) -> Unit,
    onSelectInboxFilter: (InboxFilter) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onRefresh: () -> Unit,
    onOpenRun: (String) -> Unit,
    onCloseRunDetail: () -> Unit,
    onSetReportViewMode: (ReportViewMode) -> Unit,
    onToggleStarRun: (ActionRunDto) -> Unit,
    onToggleArchiveRun: (ActionRunDto) -> Unit,
    onRetryRun: (String) -> Unit,
    onCancelRun: (String) -> Unit,
    onContinueInChat: (String) -> Unit,
    onOpenNewJobSheet: () -> Unit,
    onOpenEditJobSheet: (ActionJobDto) -> Unit,
    onDismissJobEditor: () -> Unit,
    onUpdateJobForm: ((ActionJobFormState) -> ActionJobFormState) -> Unit,
    onSubmitJobForm: () -> Unit,
    onToggleJobEnabled: (ActionJobDto, Boolean) -> Unit,
    onRunJobNow: (ActionJobDto) -> Unit,
    onRequestDeleteJob: (ActionJobDto) -> Unit,
    onCancelDeleteJob: () -> Unit,
    onConfirmDeleteJob: () -> Unit,
    onDismissBanners: () -> Unit,
    modifier: Modifier = Modifier,
    onRefreshBundles: () -> Unit = {},
    onBundleSearchQueryChange: (String) -> Unit = {},
    onSelectBundleCategory: (BundleCategoryFilter) -> Unit = {},
    onOpenBundle: (WorkflowBundleDto) -> Unit = {},
    onDismissBundle: () -> Unit = {},
    onUpdateBundleApplyDraft: ((BundleApplyDraftState) -> BundleApplyDraftState) -> Unit = {},
    onApplySelectedBundle: () -> Unit = {},
    onRequestRemoveBundle: (WorkflowBundleDto) -> Unit = {},
    onCancelRemoveBundle: () -> Unit = {},
    onConfirmRemoveBundle: () -> Unit = {},
    onExportBundlePlugin: (WorkflowBundleDto) -> Unit = {},
    onOpenPackBundleSheet: () -> Unit = {},
    onDismissPackBundleSheet: () -> Unit = {},
    onUpdatePackBundleForm: ((PackBundleFormState) -> PackBundleFormState) -> Unit = {},
    onSubmitPackBundleForm: () -> Unit = {},
    onRequestDeleteCustomBundle: (WorkflowBundleDto) -> Unit = {},
    onCancelDeleteCustomBundle: () -> Unit = {},
    onConfirmDeleteCustomBundle: () -> Unit = {},
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(colors.chassisVoid),
    ) {
        val isTwoPane = maxWidth >= 600.dp
        val masterWidth = if (maxWidth >= 840.dp) 360.dp else 300.dp

        BackHandler(enabled = state.selectedRun != null) {
            onCloseRunDetail()
        }

        if (!isTwoPane && state.selectedRun != null) {
            ActionReportDetailPane(
                run = state.selectedRun,
                viewMode = state.reportViewMode,
                showBackButton = true,
                onBack = onCloseRunDetail,
                onSetViewMode = onSetReportViewMode,
                onToggleStar = { onToggleStarRun(state.selectedRun) },
                onToggleArchive = { onToggleArchiveRun(state.selectedRun) },
                onRetry = { onRetryRun(state.selectedRun.runId) },
                onCancel = { onCancelRun(state.selectedRun.runId) },
                onContinueInChat = { onContinueInChat(state.selectedRun.runId) },
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Row(modifier = Modifier.fillMaxSize()) {
                Column(
                    modifier = if (isTwoPane) {
                        Modifier.width(masterWidth).fillMaxHeight()
                    } else {
                        Modifier.fillMaxSize()
                    },
                ) {
                    ActionsSubTabBar(
                        active = state.subTab,
                        summary = state.summary,
                        installedBundlesCount = state.bundles.count { it.isInstalled },
                        actionsEnabled = state.actionsEnabled,
                        onSelect = onSelectSubTab,
                        onPrimaryAddClick = {
                            if (state.subTab == ActionsSubTab.BUNDLES) {
                                onOpenPackBundleSheet()
                            } else {
                                onOpenNewJobSheet()
                            }
                        },
                    )

                    if (state.errorBanner != null) {
                        StatusBanner(
                            text = state.errorBanner,
                            bg = colors.signalCrimsonDim,
                            border = colors.signalCrimson,
                            ink = colors.signalCrimson,
                            onDismiss = onDismissBanners,
                        )
                    } else if (state.noticeBanner != null) {
                        StatusBanner(
                            text = state.noticeBanner,
                            bg = colors.signalEmeraldDim,
                            border = colors.signalEmerald,
                            ink = colors.signalEmerald,
                            onDismiss = onDismissBanners,
                        )
                    }

                    if (state.subTab == ActionsSubTab.INBOX && state.actionsEnabled) {
                        InboxSearchAndFilters(
                            query = state.searchQuery,
                            activeFilter = state.inboxFilter,
                            onQueryChange = onSearchQueryChange,
                            onSelectFilter = onSelectInboxFilter,
                        )
                    }

                    PullToRefreshBox(
                        isRefreshing = if (state.subTab == ActionsSubTab.BUNDLES) state.bundlesLoading else state.isLoading,
                        onRefresh = if (state.subTab == ActionsSubTab.BUNDLES) onRefreshBundles else onRefresh,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                    ) {
                        when {
                            state.subTab == ActionsSubTab.BUNDLES -> {
                                WorkflowBundlesPane(
                                    bundles = state.bundles,
                                    isLoading = state.bundlesLoading,
                                    searchQuery = state.bundleSearchQuery,
                                    categoryFilter = state.bundleCategoryFilter,
                                    onSearchQueryChange = onBundleSearchQueryChange,
                                    onSelectCategory = onSelectBundleCategory,
                                    onOpenBundle = onOpenBundle,
                                    onOpenPackSetup = onOpenPackBundleSheet,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }

                            !state.actionsEnabled -> {
                                ActionsDisabledCard(
                                    onRefresh = onRefresh,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }

                            state.subTab == ActionsSubTab.INBOX -> {
                                InboxRunsList(
                                    runs = state.runs,
                                    selectedRunId = state.selectedRun?.runId,
                                    onOpenRun = onOpenRun,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }

                            state.subTab == ActionsSubTab.JOBS -> {
                                JobsListPane(
                                    jobs = state.jobs,
                                    onToggleEnabled = onToggleJobEnabled,
                                    onRunNow = onRunJobNow,
                                    onEdit = onOpenEditJobSheet,
                                    onDelete = onRequestDeleteJob,
                                    onNewJob = onOpenNewJobSheet,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }

                            else -> {
                                IssuesListPane(
                                    brokenJobs = state.brokenJobs,
                                    failedRuns = state.failedRuns,
                                    onReEnableJob = { job -> onToggleJobEnabled(job, true) },
                                    onRunJobNow = onRunJobNow,
                                    onOpenRun = onOpenRun,
                                    onRetryRun = onRetryRun,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                        }
                    }
                }

                if (isTwoPane) {
                    VerticalDivider(thickness = spacing.hairlineWidth, color = colors.hairline)
                    Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                        val sel = state.selectedRun
                        if (sel != null) {
                            ActionReportDetailPane(
                                run = sel,
                                viewMode = state.reportViewMode,
                                showBackButton = false,
                                onBack = onCloseRunDetail,
                                onSetViewMode = onSetReportViewMode,
                                onToggleStar = { onToggleStarRun(sel) },
                                onToggleArchive = { onToggleArchiveRun(sel) },
                                onRetry = { onRetryRun(sel.runId) },
                                onCancel = { onCancelRun(sel.runId) },
                                onContinueInChat = { onContinueInChat(sel.runId) },
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else {
                            Box(
                                modifier = Modifier.fillMaxSize().padding(spacing.xl),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = "Select a report or error run to inspect its output, diff, or continue in chat.",
                                    style = type.bodyCompact,
                                    color = colors.inkMuted,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (state.showJobEditorSheet) {
        ActionJobEditorSheet(
            form = state.jobForm,
            onUpdateForm = onUpdateJobForm,
            onSubmit = onSubmitJobForm,
            onDismiss = onDismissJobEditor,
        )
    }

    state.confirmDeleteJob?.let { target ->
        AlertDialog(
            onDismissRequest = onCancelDeleteJob,
            containerColor = colors.stratumBase,
            title = { Text("Delete Action?", style = type.titleBar, color = colors.inkPrimary) },
            text = {
                Text(
                    "Delete '${target.name}' and its run history? This cannot be undone.",
                    style = type.bodyCompact,
                    color = colors.inkSecondary,
                )
            },
            confirmButton = {
                TextButton(onClick = onConfirmDeleteJob) {
                    Text("Delete", color = colors.signalCrimson)
                }
            },
            dismissButton = {
                TextButton(onClick = onCancelDeleteJob) {
                    Text("Cancel", color = colors.inkSecondary)
                }
            },
        )
    }

    state.selectedBundle?.let { bundle ->
        BundleDetailSheet(
            bundle = bundle,
            draft = state.bundleApplyDraft,
            actionsEnabled = state.actionsEnabled,
            onUpdateDraft = onUpdateBundleApplyDraft,
            onApply = onApplySelectedBundle,
            onRequestRemove = { onRequestRemoveBundle(bundle) },
            onExportPlugin = { onExportBundlePlugin(bundle) },
            onRequestDeleteCustom = { onRequestDeleteCustomBundle(bundle) },
            onDismiss = onDismissBundle,
        )
    }

    if (state.showPackBundleSheet) {
        PackCustomBundleSheet(
            form = state.packBundleForm,
            onUpdateForm = onUpdatePackBundleForm,
            onSubmit = onSubmitPackBundleForm,
            onDismiss = onDismissPackBundleSheet,
        )
    }

    state.confirmRemoveBundle?.let { target ->
        AlertDialog(
            onDismissRequest = onCancelRemoveBundle,
            containerColor = colors.stratumBase,
            title = { Text("Remove bundle items?", style = type.titleBar, color = colors.inkPrimary) },
            text = {
                Text(
                    "Remove the agents, skills, rules, and starter jobs installed by '${target.name}'?",
                    style = type.bodyCompact,
                    color = colors.inkSecondary,
                )
            },
            confirmButton = {
                TextButton(onClick = onConfirmRemoveBundle) {
                    Text("Remove", color = colors.signalCrimson)
                }
            },
            dismissButton = {
                TextButton(onClick = onCancelRemoveBundle) {
                    Text("Cancel", color = colors.inkSecondary)
                }
            },
        )
    }

    state.confirmDeleteCustomBundle?.let { target ->
        AlertDialog(
            onDismissRequest = onCancelDeleteCustomBundle,
            containerColor = colors.stratumBase,
            title = { Text("Delete custom bundle?", style = type.titleBar, color = colors.inkPrimary) },
            text = {
                Text(
                    "Delete the saved bundle definition '${target.name}'? Installed agents/skills will stay intact.",
                    style = type.bodyCompact,
                    color = colors.inkSecondary,
                )
            },
            confirmButton = {
                TextButton(onClick = onConfirmDeleteCustomBundle) {
                    Text("Delete", color = colors.signalCrimson)
                }
            },
            dismissButton = {
                TextButton(onClick = onCancelDeleteCustomBundle) {
                    Text("Cancel", color = colors.inkSecondary)
                }
            },
        )
    }
}

@Composable
private fun ActionsDisabledCard(
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing

    Column(
        modifier = modifier
            .background(colors.chassisVoid)
            .padding(spacing.xl),
        verticalArrangement = Arrangement.Center,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shapes.md)
                .background(colors.stratumBase)
                .border(spacing.hairlineWidth, colors.hairline, shapes.md)
                .padding(spacing.lg),
            verticalArrangement = Arrangement.spacedBy(spacing.md),
        ) {
            Text(
                text = "PROACTIVE ACTIONS DISABLED",
                style = type.labelTelemetry,
                color = colors.signalAmber,
            )
            Text(
                text = "Proactive personal assistant scheduling is opt-in on the gateway.",
                style = type.titleBar,
                color = colors.inkPrimary,
            )
            Text(
                text = "To enable cron jobs, one-shot timers, reports inbox, and native Gravity Well notifications on this host, add the flag below to ~/.config/gravity-well/gateway.env and restart gravity-well-gateway.service:",
                style = type.bodyCompact,
                color = colors.inkSecondary,
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(shapes.sm)
                    .background(colors.stratumWell)
                    .border(spacing.hairlineWidth, colors.hairline, shapes.sm)
                    .padding(spacing.md),
            ) {
                Text(
                    text = "GRAVITY_WELL_ACTIONS_ENABLED=1",
                    style = type.monoCode,
                    color = colors.signalCyan,
                )
            }
            TextButton(onClick = onRefresh) {
                Icon(Icons.Rounded.Refresh, contentDescription = null, tint = colors.signalCyan)
                Spacer(Modifier.width(6.dp))
                Text("Check Again", color = colors.signalCyan)
            }
        }
    }
}

@Composable
private fun ActionsSubTabBar(
    active: ActionsSubTab,
    summary: ActionsSummaryDto,
    installedBundlesCount: Int,
    actionsEnabled: Boolean,
    onSelect: (ActionsSubTab) -> Unit,
    onPrimaryAddClick: () -> Unit,
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.chassisVoid)
            .padding(horizontal = spacing.md, vertical = spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.xs),
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .clip(shapes.pill)
                .background(colors.stratumBase)
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            ActionsSubTab.entries.forEach { tab ->
                val selected = tab == active
                val count = when (tab) {
                    ActionsSubTab.INBOX -> summary.unreadInbox
                    ActionsSubTab.JOBS -> summary.enabledJobs
                    ActionsSubTab.BUNDLES -> installedBundlesCount
                    ActionsSubTab.ISSUES -> summary.issuesCount
                }
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor)
                        .clip(shapes.pill)
                        .background(if (selected) colors.signalCyanDim else colors.stratumBase)
                        .clickable(role = Role.Tab) { onSelect(tab) }
                        .padding(horizontal = 4.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = tab.label,
                        style = type.labelSmallUi,
                        color = if (selected) colors.signalCyan else colors.inkSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (count > 0) {
                        Spacer(Modifier.width(3.dp))
                        Text(
                            text = count.toString(),
                            style = type.monoMicro,
                            color = when {
                                tab == ActionsSubTab.ISSUES -> colors.signalCrimson
                                selected -> colors.signalCyan
                                else -> colors.inkSecondary
                            },
                        )
                    }
                }
            }
        }

        if (actionsEnabled || active == ActionsSubTab.BUNDLES) {
            Box(
                modifier = Modifier
                    .size(spacing.touchFloor)
                    .clip(CircleShape)
                    .background(colors.signalCyanDim)
                    .border(spacing.hairlineWidth, colors.signalCyan, CircleShape)
                    .clickable(role = Role.Button, onClick = onPrimaryAddClick),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = if (active == ActionsSubTab.BUNDLES) "Pack custom bundle" else "New action",
                    tint = colors.signalCyan,
                    modifier = Modifier.size(22.dp),
                )
            }
        }
    }
}

@Composable
private fun StatusBanner(
    text: String,
    bg: Color,
    border: Color,
    ink: Color,
    onDismiss: () -> Unit,
) {
    val type = GravityWellTheme.typography
    val spacing = GravityWellTheme.spacing
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(bg)
            .border(spacing.hairlineWidth, border)
            .padding(horizontal = spacing.lg, vertical = spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = text,
            style = type.bodyCompact,
            color = ink,
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = onDismiss) {
            Icon(Icons.Rounded.Close, contentDescription = "Dismiss", tint = ink)
        }
    }
}

@Composable
private fun InboxSearchAndFilters(
    query: String,
    activeFilter: InboxFilter,
    onQueryChange: (String) -> Unit,
    onSelectFilter: (InboxFilter) -> Unit,
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.chassisVoid)
            .padding(horizontal = spacing.lg, vertical = spacing.xs),
        verticalArrangement = Arrangement.spacedBy(spacing.xs),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = spacing.touchFloor)
                .clip(shapes.pill)
                .background(colors.stratumBase)
                .border(spacing.hairlineWidth, colors.hairline, shapes.pill)
                .padding(horizontal = spacing.md, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.sm),
        ) {
            Icon(Icons.Rounded.Search, contentDescription = null, tint = colors.inkMuted, modifier = Modifier.size(18.dp))
            Box(modifier = Modifier.weight(1f)) {
                if (query.isEmpty()) {
                    Text("Search reports & errors...", style = type.bodyCompact, color = colors.inkMuted)
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = type.bodyCompact.copy(color = colors.inkPrimary),
                    cursorBrush = SolidColor(colors.signalCyan),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (query.isNotEmpty()) {
                IconButton(
                    onClick = { onQueryChange("") },
                    modifier = Modifier.size(spacing.touchFloor),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Clear search",
                        tint = colors.inkSecondary,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }

        LazyRow(horizontalArrangement = Arrangement.spacedBy(spacing.xs)) {
            items(InboxFilter.entries) { filter ->
                val selected = filter == activeFilter
                Box(
                    modifier = Modifier
                        .defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor)
                        .clip(shapes.pill)
                        .clickable(role = Role.Button) { onSelectFilter(filter) }
                        .padding(vertical = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .defaultMinSize(minHeight = 36.dp)
                            .clip(shapes.pill)
                            .background(if (selected) colors.signalCyanDim else colors.stratumBase)
                            .border(
                                spacing.hairlineWidth,
                                if (selected) colors.signalCyan else colors.hairline,
                                shapes.pill,
                            )
                            .padding(horizontal = 14.dp, vertical = 6.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = filter.label,
                            style = type.labelSmallUi,
                            color = if (selected) colors.signalCyan else colors.inkSecondary,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun InboxRunsList(
    runs: List<ActionRunDto>,
    selectedRunId: String?,
    onOpenRun: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing

    if (runs.isEmpty()) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(spacing.xl),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "No action runs match this view yet.",
                style = type.bodyCompact,
                color = colors.inkSecondary,
            )
        }
        return
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = spacing.md, end = spacing.md, top = spacing.xs, bottom = spacing.xxl),
        verticalArrangement = Arrangement.spacedBy(spacing.sm),
    ) {
        items(runs, key = { it.runId }) { run ->
            val (dotColor, statusDesc) = when {
                run.status in listOf("failed", "timed_out", "approval_timed_out") || run.attentionLevel == "error" ->
                    colors.signalCrimson to "Failed"
                run.status == "awaiting_approval" || run.attentionLevel == "attention" ->
                    colors.signalAmber to "Needs attention"
                run.status in listOf("running", "queued") ->
                    colors.signalCyan to "Running"
                run.status == "completed" ->
                    colors.signalEmerald to "Completed"
                else -> colors.inkMuted to run.status
            }
            val selected = run.runId == selectedRunId
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(shapes.md)
                    .background(if (selected) colors.stratumRaised else colors.stratumBase)
                    .border(
                        width = spacing.hairlineWidth,
                        color = if (selected) colors.signalCyan else colors.hairline,
                        shape = shapes.md,
                    )
                    .clickable { onOpenRun(run.runId) }
                    .padding(horizontal = spacing.lg, vertical = 12.dp),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(spacing.md),
            ) {
                Box(
                    modifier = Modifier
                        .padding(top = 7.dp)
                        .size(9.dp)
                        .clip(CircleShape)
                        .background(dotColor)
                        .semantics {
                            contentDescription = if (!run.isRead) "Unread, $statusDesc" else statusDesc
                        },
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(
                                text = run.jobName,
                                style = type.titleBar,
                                color = colors.inkPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            if (!run.isRead) {
                                Box(
                                    modifier = Modifier
                                        .clip(shapes.pill)
                                        .background(colors.signalCyanDim)
                                        .padding(horizontal = 6.dp, vertical = 2.dp),
                                ) {
                                    Text("New", style = type.labelSmallUi, color = colors.signalCyan)
                                }
                            }
                        }
                        Spacer(Modifier.width(spacing.sm))
                        Text(
                            text = compactTimestamp(run.startedAt),
                            style = type.labelSmallUi,
                            color = colors.inkMuted,
                        )
                    }
                    Text(
                        text = ConsoleMarkdownParser.parseInline(
                            run.summary.ifBlank { run.errorMessage ?: run.status },
                            colors,
                            clickableLinks = false,
                        ),
                        style = type.bodyCompact,
                        color = if (run.isRead) colors.inkMuted else colors.inkSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(top = 2.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(shapes.pill)
                                .background(colors.stratumRaised)
                                .padding(horizontal = 8.dp, vertical = 2.dp),
                        ) {
                            Text(
                                text = run.status.replace('_', ' ').replaceFirstChar { it.titlecase() },
                                style = type.labelSmallUi,
                                color = dotColor,
                            )
                        }
                        if (run.hasDiff) {
                            Box(
                                modifier = Modifier
                                    .clip(shapes.pill)
                                    .background(colors.signalVioletDim)
                                    .padding(horizontal = 8.dp, vertical = 2.dp),
                            ) {
                                Text("Diff", style = type.labelSmallUi, color = colors.signalViolet)
                            }
                        }
                        if (run.isStarred) {
                            Box(
                                modifier = Modifier
                                    .clip(shapes.pill)
                                    .background(colors.signalAmberDim)
                                    .padding(horizontal = 8.dp, vertical = 2.dp),
                            ) {
                                Text("Starred", style = type.labelSmallUi, color = colors.signalAmber)
                            }
                        }
                        if (run.durationMs > 0) {
                            Text(
                                text = String.format(Locale.US, "%.1fs", run.durationMs / 1000.0),
                                style = type.monoMicro,
                                color = colors.inkMuted,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun JobsListPane(
    jobs: List<ActionJobDto>,
    onToggleEnabled: (ActionJobDto, Boolean) -> Unit,
    onRunNow: (ActionJobDto) -> Unit,
    onEdit: (ActionJobDto) -> Unit,
    onDelete: (ActionJobDto) -> Unit,
    onNewJob: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing

    if (jobs.isEmpty()) {
        Column(
            modifier = modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(spacing.xl),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("No scheduled or manual actions yet.", style = type.bodyCompact, color = colors.inkSecondary)
            Spacer(Modifier.height(spacing.md))
            TextButton(
                onClick = onNewJob,
                modifier = Modifier.defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor),
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null, tint = colors.signalCyan)
                Spacer(Modifier.width(6.dp))
                Text("Create First Action", style = type.labelUi, color = colors.signalCyan)
            }
        }
        return
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = spacing.md, end = spacing.md, top = spacing.xs, bottom = spacing.xxl),
        verticalArrangement = Arrangement.spacedBy(spacing.sm),
    ) {
        items(jobs, key = { it.jobId }) { job ->
            val (dotColor, statusDesc) = when {
                job.autoPausedReason != null || job.failureStreak >= 2 -> colors.signalCrimson to "Paused with errors"
                !job.enabled -> colors.inkMuted to "Disabled"
                job.lastRunStatus == "completed" -> colors.signalEmerald to "Healthy"
                else -> colors.signalCyan to "Enabled"
            }
            var menuExpanded by remember(job.jobId) { mutableStateOf(false) }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(shapes.md)
                    .background(colors.stratumBase)
                    .border(spacing.hairlineWidth, colors.hairline, shapes.md)
                    .padding(start = spacing.lg, end = spacing.sm, top = 12.dp, bottom = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                ) {
                    Box(
                        modifier = Modifier
                            .size(9.dp)
                            .clip(CircleShape)
                            .background(dotColor)
                            .semantics { contentDescription = "Action status: $statusDesc" },
                    )
                    Text(
                        text = job.name,
                        style = type.titleBar,
                        color = colors.inkPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(
                        checked = job.enabled,
                        onCheckedChange = { onToggleEnabled(job, it) },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = colors.inkInverse,
                            checkedTrackColor = colors.signalCyan,
                            uncheckedThumbColor = colors.inkSecondary,
                            uncheckedTrackColor = colors.stratumRaised,
                        ),
                    )
                }

                val schedLine = when (job.triggerType) {
                    "cron" -> "${job.cronExpr.orEmpty()} (${job.timezone})"
                    "once" -> "Once · ${formatLocalDateTime(job.runAt.orEmpty())}"
                    else -> job.triggerType.replaceFirstChar { it.titlecase() }
                }
                Text(
                    text = "$schedLine · ${formatModelDisplayName(job.model)} · ${job.permissionPolicy.replace('_', ' ')}",
                    style = type.monoMicro,
                    color = colors.inkSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (job.nextRunAt != null && job.enabled) {
                    Text(
                        text = "Next · ${formatLocalDateTime(job.nextRunAt)}",
                        style = type.labelSmallUi,
                        color = colors.signalCyan,
                    )
                }
                if (job.autoPausedReason != null) {
                    Text(
                        text = job.autoPausedReason,
                        style = type.monoMicro,
                        color = colors.signalCrimson,
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(
                        onClick = { onRunNow(job) },
                        modifier = Modifier.defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor),
                    ) {
                        Icon(
                            Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            tint = colors.signalEmerald,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("Run now", style = type.labelUi, color = colors.signalEmerald)
                    }

                    Box {
                        IconButton(
                            onClick = { menuExpanded = true },
                            modifier = Modifier.defaultMinSize(
                                minWidth = spacing.touchFloor,
                                minHeight = spacing.touchFloor,
                            ),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.MoreVert,
                                contentDescription = "More actions for ${job.name}",
                                tint = colors.inkSecondary,
                            )
                        }
                        DropdownMenu(
                            expanded = menuExpanded,
                            onDismissRequest = { menuExpanded = false },
                            containerColor = colors.stratumRaised,
                            tonalElevation = spacing.elevationZero,
                            shadowElevation = spacing.elevationZero,
                            shape = shapes.md,
                            border = BorderStroke(spacing.hairlineWidth, colors.hairline),
                        ) {
                            DropdownMenuItem(
                                text = { Text("Edit action", style = type.bodyCompact, color = colors.inkPrimary) },
                                onClick = {
                                    menuExpanded = false
                                    onEdit(job)
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("Delete action", style = type.bodyCompact, color = colors.signalCrimson) },
                                onClick = {
                                    menuExpanded = false
                                    onDelete(job)
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun IssuesListPane(
    brokenJobs: List<ActionJobDto>,
    failedRuns: List<ActionRunDto>,
    onReEnableJob: (ActionJobDto) -> Unit,
    onRunJobNow: (ActionJobDto) -> Unit,
    onOpenRun: (String) -> Unit,
    onRetryRun: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing

    if (brokenJobs.isEmpty() && failedRuns.isEmpty()) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(spacing.xl),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "All clear — zero broken jobs or failed runs.",
                style = type.bodyCompact,
                color = colors.signalEmerald,
            )
        }
        return
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = spacing.md, end = spacing.md, top = spacing.xs, bottom = spacing.xxl),
        verticalArrangement = Arrangement.spacedBy(spacing.sm),
    ) {
        if (brokenJobs.isNotEmpty()) {
            item {
                Text(
                    text = "Paused or overdue jobs (${brokenJobs.size})",
                    style = type.labelUi,
                    color = colors.signalCrimson,
                    modifier = Modifier.padding(horizontal = spacing.xs, vertical = spacing.xs),
                )
            }
            items(brokenJobs, key = { "broken_${it.jobId}" }) { job ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(shapes.md)
                        .background(colors.signalCrimsonDim)
                        .border(spacing.hairlineWidth, colors.signalCrimson, shapes.md)
                        .padding(spacing.lg),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(job.name, style = type.titleBar, color = colors.inkPrimary)
                    Text(
                        text = job.issueReasons.joinToString(" · ").ifBlank { "Needs attention" },
                        style = type.bodyCompact,
                        color = colors.signalCrimson,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
                        if (!job.enabled) {
                            TextButton(
                                onClick = { onReEnableJob(job) },
                                modifier = Modifier.defaultMinSize(
                                    minWidth = spacing.touchFloor,
                                    minHeight = spacing.touchFloor,
                                ),
                            ) {
                                Text("Re-enable", style = type.labelUi, color = colors.signalEmerald)
                            }
                        }
                        TextButton(
                            onClick = { onRunJobNow(job) },
                            modifier = Modifier.defaultMinSize(
                                minWidth = spacing.touchFloor,
                                minHeight = spacing.touchFloor,
                            ),
                        ) {
                            Text("Retry now", style = type.labelUi, color = colors.signalCyan)
                        }
                    }
                }
            }
        }

        if (failedRuns.isNotEmpty()) {
            item {
                Text(
                    text = "Recent errors & quota skips (${failedRuns.size})",
                    style = type.labelUi,
                    color = colors.signalAmber,
                    modifier = Modifier.padding(horizontal = spacing.xs, vertical = spacing.xs),
                )
            }
            items(failedRuns, key = { "err_${it.runId}" }) { run ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(shapes.md)
                        .background(colors.stratumBase)
                        .border(spacing.hairlineWidth, colors.hairline, shapes.md)
                        .clickable { onOpenRun(run.runId) }
                        .padding(spacing.lg),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = run.jobName,
                            style = type.titleBar,
                            color = colors.inkPrimary,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Box(
                            modifier = Modifier
                                .clip(shapes.pill)
                                .background(
                                    if (run.status == "skipped_quota") colors.signalAmberDim else colors.signalCrimsonDim,
                                )
                                .padding(horizontal = 8.dp, vertical = 2.dp),
                        ) {
                            Text(
                                text = run.status.replace('_', ' ').replaceFirstChar { it.titlecase() },
                                style = type.labelSmallUi,
                                color = if (run.status == "skipped_quota") colors.signalAmber else colors.signalCrimson,
                            )
                        }
                    }
                    Text(
                        text = run.errorMessage ?: run.summary,
                        style = type.monoCode,
                        color = colors.inkSecondary,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
                        TextButton(
                            onClick = { onRetryRun(run.runId) },
                            modifier = Modifier.defaultMinSize(
                                minWidth = spacing.touchFloor,
                                minHeight = spacing.touchFloor,
                            ),
                        ) {
                            Text("Retry", style = type.labelUi, color = colors.signalCyan)
                        }
                        TextButton(
                            onClick = { onOpenRun(run.runId) },
                            modifier = Modifier.defaultMinSize(
                                minWidth = spacing.touchFloor,
                                minHeight = spacing.touchFloor,
                            ),
                        ) {
                            Text("Inspect", style = type.labelUi, color = colors.inkSecondary)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ActionReportDetailPane(
    run: ActionRunDto,
    viewMode: ReportViewMode,
    showBackButton: Boolean,
    onBack: () -> Unit,
    onSetViewMode: (ReportViewMode) -> Unit,
    onToggleStar: () -> Unit,
    onToggleArchive: () -> Unit,
    onRetry: () -> Unit,
    onCancel: () -> Unit,
    onContinueInChat: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing

    val parsedDiff = remember(run.diffVsPrevious) {
        run.diffVsPrevious?.takeIf { it.isNotBlank() }?.let { DiffEngine.parseUnifiedDiff(it) }
    }

    Column(modifier = modifier.background(colors.chassisVoid)) {
        // Header bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.stratumBase)
                .padding(horizontal = spacing.sm, vertical = spacing.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (showBackButton) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = colors.inkPrimary)
                }
            }
            Column(modifier = Modifier.weight(1f).padding(horizontal = spacing.xs)) {
                Text(run.jobName, style = type.titleBar, color = colors.inkPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    text = "${run.status.uppercase()} · ${run.model ?: "—"} · ${run.tokensUsed} tok · ${"%.1fs".format(run.durationMs / 1000.0)}",
                    style = type.monoMicro,
                    color = colors.inkSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (run.status in listOf("running", "queued", "awaiting_approval")) {
                IconButton(onClick = onCancel) {
                    Icon(Icons.Rounded.Stop, contentDescription = "Cancel run", tint = colors.signalCrimson)
                }
            }
        }
        HorizontalDivider(thickness = spacing.hairlineWidth, color = colors.hairline)

        // Report vs Diff toggle when diff exists
        if (parsedDiff != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.stratumRaised)
                    .padding(horizontal = spacing.lg, vertical = spacing.xs),
                horizontalArrangement = Arrangement.spacedBy(spacing.sm),
            ) {
                ReportViewMode.entries.forEach { m ->
                    val active = m == viewMode
                    Box(
                        modifier = Modifier
                            .defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor)
                            .clip(shapes.pill)
                            .clickable(role = Role.Tab) { onSetViewMode(m) }
                            .padding(vertical = 6.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .defaultMinSize(minHeight = 36.dp)
                                .clip(shapes.pill)
                                .background(if (active) colors.signalCyanDim else colors.stratumBase)
                                .border(spacing.hairlineWidth, if (active) colors.signalCyan else colors.hairline, shapes.pill)
                                .padding(horizontal = 14.dp, vertical = 6.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = if (m == ReportViewMode.DIFF) {
                                    "Diff (+${parsedDiff.addedCount} -${parsedDiff.removedCount})"
                                } else {
                                    "Report"
                                },
                                style = type.labelSmallUi,
                                color = if (active) colors.signalCyan else colors.inkSecondary,
                            )
                        }
                    }
                }
            }
            HorizontalDivider(thickness = spacing.hairlineWidth, color = colors.hairline)
        }

        // Body
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(spacing.lg),
            verticalArrangement = Arrangement.spacedBy(spacing.md),
        ) {
            if (!run.errorMessage.isNullOrBlank()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(shapes.sm)
                        .background(colors.signalCrimsonDim)
                        .border(spacing.hairlineWidth, colors.signalCrimson, shapes.sm)
                        .padding(spacing.md),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = "ERROR · ${run.errorCode ?: "FAILED"}",
                        style = type.labelTelemetry,
                        color = colors.signalCrimson,
                    )
                    SelectionContainer {
                        Text(run.errorMessage, style = type.monoCode, color = colors.inkPrimary)
                    }
                }
            }

            if (!run.gateOutputExcerpt.isNullOrBlank()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(shapes.sm)
                        .background(colors.stratumWell)
                        .border(spacing.hairlineWidth, colors.hairline, shapes.sm)
                        .padding(spacing.md),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = "PRE-FLIGHT GATE OUTPUT (exit=${run.gateExitCode ?: 0})",
                        style = type.labelTelemetry,
                        color = colors.signalViolet,
                    )
                    SelectionContainer {
                        Text(run.gateOutputExcerpt, style = type.monoCode, color = colors.inkSecondary)
                    }
                }
            }

            if (viewMode == ReportViewMode.DIFF && parsedDiff != null) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(shapes.sm)
                        .background(colors.stratumWell)
                        .border(spacing.hairlineWidth, colors.hairline, shapes.sm)
                        .horizontalScroll(rememberScrollState()),
                ) {
                    parsedDiff.hunks.forEach { hunk ->
                        Text(
                            text = hunk.header,
                            style = type.monoCode,
                            color = colors.signalCyan,
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(colors.diffHunkBg)
                                .padding(horizontal = spacing.sm, vertical = 4.dp),
                        )
                        hunk.lines.forEach { line ->
                            val (bg, ink, prefix) = when (line.kind) {
                                DiffLineKind.ADDED -> Triple(colors.diffAddBg, colors.diffAddInk, "+")
                                DiffLineKind.REMOVED -> Triple(colors.diffDelBg, colors.diffDelInk, "-")
                                DiffLineKind.HUNK_HEADER -> Triple(colors.diffHunkBg, colors.signalCyan, "")
                                DiffLineKind.CONTEXT -> Triple(colors.stratumWell, colors.inkSecondary, " ")
                            }
                            Text(
                                text = "$prefix${line.text}",
                                style = type.monoCode,
                                color = ink,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(bg)
                                    .padding(horizontal = spacing.sm, vertical = 2.dp),
                            )
                        }
                    }
                }
            } else {
                MarkdownStratumContent(
                    markdown = run.reportMarkdown.ifBlank { run.summary.ifBlank { "(No report body)" } },
                    horizontalMargin = 0.dp,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        HorizontalDivider(thickness = spacing.hairlineWidth, color = colors.hairline)

        // Bottom Action Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.stratumBase)
                .padding(horizontal = spacing.md, vertical = spacing.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                IconButton(
                    onClick = onToggleStar,
                    modifier = Modifier.defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor),
                ) {
                    Icon(
                        imageVector = if (run.isStarred) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                        contentDescription = "Star",
                        tint = if (run.isStarred) colors.signalAmber else colors.inkSecondary,
                    )
                }
                IconButton(
                    onClick = onToggleArchive,
                    modifier = Modifier.defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor),
                ) {
                    Icon(Icons.Rounded.Archive, contentDescription = "Archive", tint = colors.inkSecondary)
                }
                IconButton(
                    onClick = onRetry,
                    modifier = Modifier.defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor),
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "Re-run job", tint = colors.inkSecondary)
                }
            }

            if (!run.sessionId.isNullOrBlank()) {
                Row(
                    modifier = Modifier
                        .defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor)
                        .clip(shapes.pill)
                        .background(colors.signalCyan)
                        .clickable(role = Role.Button, onClick = onContinueInChat)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Chat,
                        contentDescription = null,
                        tint = colors.inkInverse,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = "Continue in chat",
                        style = type.labelUi,
                        color = colors.inkInverse,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

private val localTimeOnlyFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("h:mm a", Locale.US)

private val localDateTimeFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("MMM d · h:mm a", Locale.US)

internal fun formatLocalDateTime(
    iso: String,
    zoneId: ZoneId = ZoneId.systemDefault(),
): String {
    val clean = iso.trim()
    if (clean.isEmpty()) return ""
    val instant = runCatching { Instant.parse(clean) }.getOrNull()
        ?: runCatching { OffsetDateTime.parse(clean).toInstant() }.getOrNull()
        ?: return clean.take(16).replace('T', ' ')
    val zoned = instant.atZone(zoneId)
    val today = LocalDate.now(zoneId)
    return when (zoned.toLocalDate()) {
        today -> "Today · ${localTimeOnlyFormatter.format(zoned)}"
        today.plusDays(1) -> "Tomorrow · ${localTimeOnlyFormatter.format(zoned)}"
        else -> localDateTimeFormatter.format(zoned)
    }
}
