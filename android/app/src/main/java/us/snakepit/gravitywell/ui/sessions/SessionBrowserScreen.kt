package us.snakepit.gravitywell.ui.sessions

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DensityMedium
import androidx.compose.material.icons.rounded.DensitySmall
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.Duration
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import us.snakepit.gravitywell.service.GravityWellNotifications
import us.snakepit.gravitywell.theme.GravityWellTheme
import us.snakepit.gravitywell.ui.console.formatModeLabel
import us.snakepit.gravitywell.ui.console.formatModelDisplayName
import us.snakepit.gravitywell.ui.console.formatThoughtLevelLabel
import us.snakepit.gravitywell.ui.deck.AgentAvatarBadge
import us.snakepit.gravitywell.ui.deck.AgentItemDto
import us.snakepit.gravitywell.ui.deck.AgentVisualCatalog
import us.snakepit.gravitywell.ui.deck.StudioHelpTooltipButton

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SessionBrowserScreen(
    state: SessionBrowserUiState,
    selectedSessionId: String?,
    onScopeChange: (SessionScopeFilter) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onSelectWorkspace: (String?) -> Unit,
    onToggleRadar: () -> Unit,
    onRefresh: () -> Unit,
    onOpenNewSession: () -> Unit,
    onSessionClick: (SessionBrowserItem) -> Unit,
    onRenameRequest: (SessionBrowserItem) -> Unit,
    onCloseSession: (String) -> Unit,
    onForkSession: (SessionBrowserItem) -> Unit,
    onResumeExternalSession: (ExternalSessionPresenceDto) -> Unit,
    onDismissResumePrompt: () -> Unit,
    onConfirmResume: (sessionId: String, cwd: String?, loadHistory: Boolean) -> Unit,
    onUpdateRenameDraft: (String) -> Unit,
    onDismissRename: () -> Unit,
    onSubmitRename: () -> Unit,
    onDismissNewSession: () -> Unit,
    onUpdateNewSessionForm: ((NewSessionFormState) -> NewSessionFormState) -> Unit,
    onAddExtraDir: () -> Unit,
    onRemoveExtraDir: (String) -> Unit,
    onSubmitCreateSession: () -> Unit,
    onDismissNotices: () -> Unit,
    modifier: Modifier = Modifier,
    onLoadMore: () -> Unit = {},
    onTogglePin: (SessionBrowserItem) -> Unit = {},
    onToggleArchive: (SessionBrowserItem) -> Unit = {},
    onRequestDelete: (SessionBrowserItem) -> Unit = {},
    onDismissDelete: () -> Unit = {},
    onConfirmDelete: () -> Unit = {},
    onOpenFolderPicker: (FolderPickerTarget) -> Unit = {},
    onDismissFolderPicker: () -> Unit = {},
    onNavigateFolderPicker: (String) -> Unit = {},
    onNavigateFolderPickerUp: () -> Unit = {},
    onToggleFolderPickerHidden: () -> Unit = {},
    onUpdateFolderPickerFilter: (String) -> Unit = {},
    onConfirmFolderPicker: (String) -> Unit = {},
    onOpenQuickNote: () -> Unit = {},
    onDismissQuickNote: () -> Unit = {},
    onUpdateQuickNoteDraft: (String) -> Unit = {},
    onSelectQuickNoteDelayHours: (Int) -> Unit = {},
    onSaveQuickNote: () -> Unit = {},
    onSnoozeQuickNote: (String) -> Unit = {},
    onDeleteQuickNote: (String) -> Unit = {},
    onToggleQuickNotesBanner: () -> Unit = {},
    onStartChatFromQuickNote: (String) -> Unit = {},
    density: ChatListDensity = ChatListDensity.COMFORTABLE,
    onDensityChange: (ChatListDensity) -> Unit = {},
    onSelectAgentForNewSession: (AgentItemDto?) -> Unit = {},
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing
    val densityMetrics = remember(density) { density.metrics() }
    val context = LocalContext.current
    val notifPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = { _ -> },
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colors.chassisVoid),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // ── Search + Filter Pills ────────────────────────────────────────
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.chassisVoid)
                    .padding(horizontal = spacing.lg, vertical = spacing.xs),
                verticalArrangement = Arrangement.spacedBy(densityMetrics.headerSectionSpacing),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(spacing.xs),
                ) {
                    OutlinedTextField(
                        value = state.searchQuery,
                        onValueChange = onSearchQueryChange,
                        singleLine = true,
                        textStyle = type.bodyProse,
                        placeholder = {
                            Text(
                                text = "Search chats...",
                                style = type.bodyProse,
                                color = colors.inkMuted,
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Search,
                                contentDescription = null,
                                tint = colors.inkMuted,
                            )
                        },
                        trailingIcon = {
                            if (state.searchQuery.isNotEmpty()) {
                                IconButton(
                                    onClick = { onSearchQueryChange("") },
                                    modifier = Modifier.defaultMinSize(
                                        minWidth = spacing.touchFloor,
                                        minHeight = spacing.touchFloor,
                                    ),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "Clear search query",
                                        tint = colors.inkSecondary,
                                    )
                                }
                            }
                        },
                        shape = shapes.pill,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = colors.stratumBase,
                            unfocusedContainerColor = colors.stratumBase,
                            focusedBorderColor = colors.signalCyan,
                            unfocusedBorderColor = colors.hairline,
                            focusedTextColor = colors.inkPrimary,
                            unfocusedTextColor = colors.inkPrimary,
                            cursorColor = colors.signalCyan,
                        ),
                        modifier = Modifier.weight(1f),
                    )

                    val pendingNotes = state.quickNote.pendingCount
                    Box(contentAlignment = Alignment.TopEnd) {
                        Box(
                            modifier = Modifier
                                .size(spacing.touchFloor)
                                .clip(CircleShape)
                                .background(if (pendingNotes > 0) colors.signalAmberDim else colors.stratumBase)
                                .border(
                                    spacing.hairlineWidth,
                                    if (pendingNotes > 0) colors.signalAmber else colors.hairline,
                                    CircleShape,
                                )
                                .clickable(role = Role.Button, onClick = onOpenQuickNote),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Bolt,
                                contentDescription = if (pendingNotes > 0) {
                                    "Quick note reminders ($pendingNotes active)"
                                } else {
                                    "Quick note reminder"
                                },
                                tint = colors.signalAmber,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                        if (pendingNotes > 0) {
                            Box(
                                modifier = Modifier
                                    .defaultMinSize(minWidth = 18.dp, minHeight = 18.dp)
                                    .clip(CircleShape)
                                    .background(colors.signalAmber)
                                    .padding(horizontal = 4.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = if (pendingNotes > 9) "9+" else pendingNotes.toString(),
                                    style = type.monoMicro,
                                    color = colors.inkInverse,
                                )
                            }
                        }
                    }

                    ChatDensityMenuButton(
                        density = density,
                        onSelectDensity = onDensityChange,
                    )
                }

                // Scope pills (All / Active / Archived)
                ScopeSegmentedStrip(
                    selected = state.scope,
                    onSelect = onScopeChange,
                    modifier = Modifier.fillMaxWidth(),
                )

                // Workspace Filter Chips (shown when multiple workspaces exist or one is selected)
                if (state.availableWorkspaces.size > 1 || state.selectedWorkspaceCwd != null) {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(spacing.xs),
                    ) {
                        item(key = "__all_ws__") {
                            WorkspaceFilterChip(
                                label = "All projects",
                                selected = state.selectedWorkspaceCwd == null,
                                onClick = { onSelectWorkspace(null) },
                            )
                        }
                        items(state.availableWorkspaces, key = { it }) { ws ->
                            WorkspaceFilterChip(
                                label = basenameOfPath(ws),
                                selected = state.selectedWorkspaceCwd == ws,
                                onClick = { onSelectWorkspace(ws) },
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(densityMetrics.headerBottomSpacer))

            // ── Active Quick Note Reminders Strip ────────────────────────────
            if (state.quickNote.savedNotes.isNotEmpty()) {
                ActiveQuickNotesStrip(
                    notes = state.quickNote.savedNotes,
                    expanded = state.quickNotesBannerExpanded,
                    onToggle = onToggleQuickNotesBanner,
                    onStartChatFromNote = onStartChatFromQuickNote,
                    onDeleteNote = onDeleteQuickNote,
                    modifier = Modifier.padding(horizontal = spacing.lg, vertical = spacing.xs),
                )
            }

            // ── Active External Host Sessions Banner (FLOCK-verified, D10) ───
            if (state.externalSessions.isNotEmpty()) {
                ExternalSessionRadarStrip(
                    externalSessions = state.externalSessions,
                    expanded = state.radarExpanded,
                    onToggle = onToggleRadar,
                    onResumeExternal = onResumeExternalSession,
                    modifier = Modifier.padding(horizontal = spacing.lg, vertical = spacing.xs),
                )
            }

            // ── Inline Error / Notice Banner ─────────────────────────────────
            val bannerText = state.errorBanner ?: state.infoNotice
            if (bannerText != null) {
                val isError = state.errorBanner != null
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = spacing.lg, vertical = spacing.xs)
                        .clip(shapes.sm)
                        .background(if (isError) colors.signalCrimsonDim else colors.signalAmberDim)
                        .border(
                            spacing.hairlineWidth,
                            if (isError) colors.signalCrimson else colors.signalAmber,
                            shapes.sm,
                        )
                        .padding(start = spacing.md, end = spacing.xs, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = bannerText,
                        style = type.bodyCompact,
                        color = if (isError) colors.signalCrimson else colors.signalAmber,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(
                        onClick = onDismissNotices,
                        modifier = Modifier.defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Dismiss notice",
                            tint = if (isError) colors.signalCrimson else colors.signalAmber,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }

            // ── Chat List with Pull-to-Refresh & Loading Skeleton ───────────
            PullToRefreshBox(
                isRefreshing = state.isLoading && state.sessions.isNotEmpty(),
                onRefresh = onRefresh,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                when {
                    state.sessions.isEmpty() && state.isLoading -> {
                        SessionListLoadingSkeleton(
                            density = density,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    state.sessions.isEmpty() -> {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(spacing.xxl),
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(spacing.sm),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(52.dp)
                                        .clip(CircleShape)
                                        .background(colors.stratumBase),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Forum,
                                        contentDescription = null,
                                        tint = colors.inkMuted,
                                        modifier = Modifier.size(24.dp),
                                    )
                                }
                                Text(
                                    text = "No chats yet",
                                    style = type.titleBar,
                                    color = colors.inkPrimary,
                                )
                                Text(
                                    text = "Start a new conversation or pull down to refresh.",
                                    style = type.bodyCompact,
                                    color = colors.inkSecondary,
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }
                    }
                    else -> {
                        LazyColumn(
                            contentPadding = PaddingValues(
                                start = spacing.md,
                                end = spacing.md,
                                top = densityMetrics.listTopPadding,
                                bottom = 108.dp,
                            ),
                            verticalArrangement = Arrangement.spacedBy(densityMetrics.listItemSpacing),
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            items(
                                items = state.sessions,
                                key = { it.sessionId },
                            ) { item ->
                                TelemetrySessionRow(
                                    item = item,
                                    density = density,
                                    isSelected = item.sessionId == selectedSessionId,
                                    forkSupported = state.capabilities.fork,
                                    agyVersion = state.agyVersion,
                                    onClick = { onSessionClick(item) },
                                    onTogglePin = { onTogglePin(item) },
                                    onRename = { onRenameRequest(item) },
                                    onToggleArchive = { onToggleArchive(item) },
                                    onClose = { onCloseSession(item.sessionId) },
                                    onDelete = { onRequestDelete(item) },
                                    onFork = { onForkSession(item) },
                                )
                            }
                            if (state.hasMoreSessions) {
                                item(key = "__load_more__") {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = spacing.sm),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        OutlinedButton(
                                            onClick = onLoadMore,
                                            enabled = !state.isLoadingMore,
                                            shape = shapes.pill,
                                            border = BorderStroke(spacing.hairlineWidth, colors.hairlineStrong),
                                            modifier = Modifier.defaultMinSize(minHeight = spacing.touchFloor),
                                        ) {
                                            Text(
                                                text = if (state.isLoadingMore) {
                                                    "Loading more chats..."
                                                } else {
                                                    "Load more (${state.sessions.size} of ${state.totalSessions})"
                                                },
                                                style = type.labelUi,
                                                color = colors.signalCyan,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // ── Floating New Chat Primary CTA ────────────────────────────────────
        Button(
            onClick = onOpenNewSession,
            shape = shapes.pill,
            elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = colors.signalCyan,
                contentColor = colors.inkInverse,
            ),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(spacing.lg)
                .defaultMinSize(minWidth = spacing.touchFloor, minHeight = 52.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Add,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text("New chat", style = type.labelUi)
        }
    }

    // ── Resume Archived Chat Sheet ───────────────────────────────────────────
    val resumeTarget = state.resumePromptTarget
    if (resumeTarget != null) {
        ResumeSessionSheet(
            target = resumeTarget,
            isResuming = state.isResuming,
            onResumeFast = {
                onConfirmResume(resumeTarget.sessionId, resumeTarget.cwd, false)
            },
            onResumeWithHistory = {
                onConfirmResume(resumeTarget.sessionId, resumeTarget.cwd, true)
            },
            onDismiss = onDismissResumePrompt,
        )
    }

    // ── Rename Chat Dialog ───────────────────────────────────────────────────
    val renameTarget = state.renameTarget
    if (renameTarget != null) {
        AlertDialog(
            onDismissRequest = onDismissRename,
            containerColor = colors.stratumBase,
            tonalElevation = spacing.elevationZero,
            shape = shapes.lg,
            title = {
                Text("Rename chat", style = type.titleBar, color = colors.inkPrimary)
            },
            text = {
                OutlinedTextField(
                    value = state.renameDraft,
                    onValueChange = onUpdateRenameDraft,
                    singleLine = true,
                    textStyle = type.bodyProse,
                    shape = shapes.sm,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = colors.stratumWell,
                        unfocusedContainerColor = colors.stratumWell,
                        focusedBorderColor = colors.signalCyan,
                        unfocusedBorderColor = colors.hairline,
                        focusedTextColor = colors.inkPrimary,
                        unfocusedTextColor = colors.inkPrimary,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = onSubmitRename,
                    modifier = Modifier.defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor),
                ) {
                    Text("Save", style = type.labelUi, color = colors.signalCyan)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = onDismissRename,
                    modifier = Modifier.defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor),
                ) {
                    Text("Cancel", style = type.labelUi, color = colors.inkSecondary)
                }
            },
        )
    }

    // ── Delete Chat Confirmation Dialog ──────────────────────────────────────
    val deleteTarget = state.deleteTarget
    if (deleteTarget != null) {
        AlertDialog(
            onDismissRequest = onDismissDelete,
            containerColor = colors.stratumBase,
            tonalElevation = spacing.elevationZero,
            shape = shapes.lg,
            title = {
                Text("Delete chat?", style = type.titleBar, color = colors.inkPrimary)
            },
            text = {
                Text(
                    text = "Permanently remove \"${deleteTarget.title}\" from Gravity Well? This cannot be undone.",
                    style = type.bodyCompact,
                    color = colors.inkSecondary,
                )
            },
            confirmButton = {
                TextButton(
                    enabled = !state.isDeleting,
                    onClick = onConfirmDelete,
                    modifier = Modifier.defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor),
                ) {
                    Text(
                        text = if (state.isDeleting) "Deleting..." else "Delete",
                        style = type.labelUi,
                        color = colors.signalCrimson,
                    )
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !state.isDeleting,
                    onClick = onDismissDelete,
                    modifier = Modifier.defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor),
                ) {
                    Text("Cancel", style = type.labelUi, color = colors.inkSecondary)
                }
            },
        )
    }

    // ── New Chat Sheet ───────────────────────────────────────────────────────
    if (state.showNewSessionSheet) {
        NewSessionBottomSheet(
            form = state.newSessionForm,
            recentWorkspaces = state.availableWorkspaces,
            availableModels = state.availableModels,
            availableAgents = state.availableAgents,
            gatewayDefaultModel = state.gatewayDefaultModel,
            spawnAddDirSupported = state.capabilities.spawnAddDir,
            onUpdateForm = onUpdateNewSessionForm,
            onSelectAgent = onSelectAgentForNewSession,
            onBrowseFolder = { onOpenFolderPicker(FolderPickerTarget.PRIMARY_CWD) },
            onBrowseExtraDir = { onOpenFolderPicker(FolderPickerTarget.EXTRA_DIR) },
            onAddExtraDir = onAddExtraDir,
            onRemoveExtraDir = onRemoveExtraDir,
            onSubmit = onSubmitCreateSession,
            onDismiss = onDismissNewSession,
        )
    }

    // ── Host Folder Picker Sheet ─────────────────────────────────────────────
    if (state.folderPicker.isOpen) {
        HostFolderPickerSheet(
            state = state.folderPicker,
            onNavigate = onNavigateFolderPicker,
            onNavigateUp = onNavigateFolderPickerUp,
            onToggleShowHidden = onToggleFolderPickerHidden,
            onFilterChange = onUpdateFolderPickerFilter,
            onConfirmSelection = onConfirmFolderPicker,
            onDismiss = onDismissFolderPicker,
        )
    }

    // ── Quick Note Reminder Overlay ──────────────────────────────────────────
    if (state.quickNote.isOpen) {
        QuickNoteOverlayDialog(
            state = state.quickNote,
            onDraftChange = onUpdateQuickNoteDraft,
            onSelectDelayHours = onSelectQuickNoteDelayHours,
            onSaveReminder = {
                if (
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    !GravityWellNotifications.hasPostNotificationsPermission(context)
                ) {
                    notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
                onSaveQuickNote()
            },
            onStartChatFromNote = onStartChatFromQuickNote,
            onSnoozeNote = onSnoozeQuickNote,
            onDeleteNote = onDeleteQuickNote,
            onDismiss = onDismissQuickNote,
        )
    }
}

@Composable
private fun ChatDensityMenuButton(
    density: ChatListDensity,
    onSelectDensity: (ChatListDensity) -> Unit,
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing
    val isCompact = density == ChatListDensity.COMPACT
    var menuExpanded by remember { mutableStateOf(false) }

    Box {
        Box(
            modifier = Modifier
                .size(spacing.touchFloor)
                .clip(CircleShape)
                .background(if (isCompact) colors.signalCyanDim else colors.stratumBase)
                .border(
                    spacing.hairlineWidth,
                    if (isCompact) colors.signalCyan else colors.hairline,
                    CircleShape,
                )
                .clickable(role = Role.Button) { menuExpanded = true },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (isCompact) Icons.Rounded.DensitySmall else Icons.Rounded.DensityMedium,
                contentDescription = "Chat list density: ${density.label}",
                tint = if (isCompact) colors.signalCyan else colors.inkSecondary,
                modifier = Modifier.size(20.dp),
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
            ChatListDensity.entries.forEach { option ->
                val selected = option == density
                DropdownMenuItem(
                    leadingIcon = {
                        Icon(
                            imageVector = if (option == ChatListDensity.COMPACT) {
                                Icons.Rounded.DensitySmall
                            } else {
                                Icons.Rounded.DensityMedium
                            },
                            contentDescription = null,
                            tint = if (selected) colors.signalCyan else colors.inkSecondary,
                            modifier = Modifier.size(18.dp),
                        )
                    },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                            Text(
                                text = option.label,
                                style = type.labelUi,
                                color = if (selected) colors.signalCyan else colors.inkPrimary,
                            )
                            Text(
                                text = option.description,
                                style = type.labelSmallUi,
                                color = colors.inkSecondary,
                            )
                        }
                    },
                    trailingIcon = {
                        if (selected) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = "Selected",
                                tint = colors.signalCyan,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    },
                    onClick = {
                        menuExpanded = false
                        onSelectDensity(option)
                    },
                )
            }
        }
    }
}

@Composable
private fun SessionListLoadingSkeleton(
    density: ChatListDensity,
    modifier: Modifier = Modifier,
) {
    val colors = GravityWellTheme.colors
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing
    val metrics = remember(density) { density.metrics() }
    val isCompact = density == ChatListDensity.COMPACT
    val cardShape = if (isCompact) shapes.sm else shapes.md
    val transition = rememberInfiniteTransition(label = "session_skeleton")
    val shimmerAlpha by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 0.75f,
        animationSpec = infiniteRepeatable(tween(800), RepeatMode.Reverse),
        label = "skeleton_alpha",
    )
    LazyColumn(
        contentPadding = PaddingValues(
            start = spacing.md,
            end = spacing.md,
            top = metrics.listTopPadding,
            bottom = 108.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(metrics.listItemSpacing),
        modifier = modifier,
    ) {
        items(metrics.skeletonItemCount) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = metrics.minRowHeight)
                    .clip(cardShape)
                    .background(colors.stratumBase)
                    .border(spacing.hairlineWidth, colors.hairline, cardShape)
                    .padding(
                        horizontal = if (isCompact) spacing.md else spacing.lg,
                        vertical = if (isCompact) 10.dp else spacing.lg,
                    )
                    .alpha(shimmerAlpha),
                verticalArrangement = Arrangement.spacedBy(if (isCompact) 6.dp else 8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.62f)
                        .height(if (isCompact) 13.dp else 16.dp)
                        .clip(shapes.pill)
                        .background(colors.stratumRaised),
                )
                if (metrics.showPreview) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.9f)
                            .height(12.dp)
                            .clip(shapes.pill)
                            .background(colors.stratumRaised),
                    )
                }
                Box(
                    modifier = Modifier
                        .width(if (isCompact) 96.dp else 110.dp)
                        .height(if (isCompact) 11.dp else 18.dp)
                        .clip(shapes.pill)
                        .background(colors.stratumRaised),
                )
            }
        }
    }
}

@Composable
private fun ScopeSegmentedStrip(
    selected: SessionScopeFilter,
    onSelect: (SessionScopeFilter) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing

    Row(
        modifier = modifier
            .clip(shapes.pill)
            .background(colors.stratumBase)
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        SessionScopeFilter.entries.forEach { option ->
            val isSelected = option == selected
            Box(
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor)
                    .clip(shapes.pill)
                    .background(if (isSelected) colors.signalCyanDim else colors.stratumBase)
                    .clickable(role = Role.Tab) { onSelect(option) }
                    .padding(horizontal = spacing.sm),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = option.label,
                    style = type.labelUi,
                    color = if (isSelected) colors.signalCyan else colors.inkSecondary,
                )
            }
        }
    }
}

@Composable
private fun WorkspaceFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing

    Box(
        modifier = Modifier
            .defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor)
            .clip(shapes.pill)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .defaultMinSize(minHeight = 36.dp)
                .clip(shapes.pill)
                .background(if (selected) colors.signalCyanDim else colors.stratumBase)
                .border(
                    width = spacing.hairlineWidth,
                    color = if (selected) colors.signalCyan else colors.hairline,
                    shape = shapes.pill,
                )
                .padding(horizontal = 14.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                style = type.labelSmallUi,
                color = if (selected) colors.signalCyan else colors.inkSecondary,
            )
        }
    }
}

@Composable
private fun ActiveQuickNotesStrip(
    notes: List<us.snakepit.gravitywell.cache.CachedQuickNote>,
    expanded: Boolean,
    onToggle: () -> Unit,
    onStartChatFromNote: (String) -> Unit,
    onDeleteNote: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing

    val pendingCount = notes.count { !it.fired }
    val headerLabel = if (pendingCount > 0) {
        val noun = if (pendingCount == 1) "reminder" else "reminders"
        "$pendingCount active quick note $noun"
    } else {
        val noun = if (notes.size == 1) "quick note" else "quick notes"
        "${notes.size} recent $noun"
    }
    val nextPending = notes.firstOrNull { !it.fired }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shapes.md)
            .background(colors.signalAmberDim)
            .border(spacing.hairlineWidth, colors.signalAmber, shapes.md),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = spacing.touchFloor)
                .clickable(onClick = onToggle)
                .padding(horizontal = spacing.md, vertical = spacing.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.xs),
                modifier = Modifier.weight(1f),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Bolt,
                    contentDescription = null,
                    tint = colors.signalAmber,
                    modifier = Modifier.size(18.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = headerLabel,
                        style = type.labelUi,
                        color = colors.signalAmber,
                    )
                    if (!expanded && nextPending != null) {
                        Text(
                            text = "${formatReminderTargetLabel(nextPending.remindAtMs)} · ${nextPending.content}",
                            style = type.labelSmallUi,
                            color = colors.inkSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            Icon(
                imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = if (expanded) "Collapse quick notes" else "Expand quick notes",
                tint = colors.signalAmber,
            )
        }

        if (expanded) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = spacing.md, end = spacing.md, bottom = spacing.md),
                verticalArrangement = Arrangement.spacedBy(spacing.xs),
            ) {
                notes.forEach { note ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(shapes.sm)
                            .background(colors.stratumBase)
                            .padding(start = spacing.md, end = spacing.xs, top = spacing.sm, bottom = spacing.sm),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(spacing.xs),
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = note.content,
                                style = type.bodyCompact,
                                color = colors.inkPrimary,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = if (note.fired) {
                                    "Notified · ${formatReminderTargetLabel(note.remindAtMs)}"
                                } else {
                                    "Reminds ${formatReminderTargetLabel(note.remindAtMs)}"
                                },
                                style = type.monoMicro,
                                color = if (note.fired) colors.signalEmerald else colors.signalAmber,
                            )
                        }
                        TextButton(
                            onClick = { onStartChatFromNote(note.noteId) },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier.defaultMinSize(minHeight = spacing.touchFloor),
                        ) {
                            Text("Start chat", style = type.labelUi, color = colors.signalCyan)
                        }
                        IconButton(
                            onClick = { onDeleteNote(note.noteId) },
                            modifier = Modifier.size(spacing.touchFloor),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Dismiss quick note",
                                tint = colors.inkMuted,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ExternalSessionRadarStrip(
    externalSessions: List<ExternalSessionPresenceDto>,
    expanded: Boolean,
    onToggle: () -> Unit,
    onResumeExternal: (ExternalSessionPresenceDto) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing

    val hasUnsupervised = externalSessions.any { !it.supervised }
    val accent = if (hasUnsupervised) colors.signalAmber else colors.signalCyan
    val bgTint = if (hasUnsupervised) colors.signalAmberDim else colors.signalCyanDim
    val noun = if (externalSessions.size == 1) "session" else "sessions"

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shapes.md)
            .background(bgTint)
            .border(spacing.hairlineWidth, accent, shapes.md),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = spacing.touchFloor)
                .clickable(onClick = onToggle)
                .padding(horizontal = spacing.md, vertical = spacing.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "${externalSessions.size} active host $noun",
                style = type.labelUi,
                color = accent,
            )
            Icon(
                imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = if (expanded) "Collapse active host sessions" else "Expand active host sessions",
                tint = accent,
            )
        }

        if (expanded) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = spacing.md, end = spacing.md, bottom = spacing.md),
                verticalArrangement = Arrangement.spacedBy(spacing.xs),
            ) {
                externalSessions.forEach { ext ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(shapes.sm)
                            .background(colors.stratumBase)
                            .padding(horizontal = spacing.md, vertical = spacing.sm),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(spacing.xs),
                            ) {
                                Text(
                                    text = ext.title,
                                    style = type.bodyCompact,
                                    color = colors.inkPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                                Box(
                                    modifier = Modifier
                                        .clip(shapes.pill)
                                        .background(if (ext.supervised) colors.signalCyanDim else colors.signalAmberDim)
                                        .padding(horizontal = 8.dp, vertical = 2.dp),
                                ) {
                                    Text(
                                        text = if (ext.supervised) "Connected" else "External",
                                        style = type.labelSmallUi,
                                        color = if (ext.supervised) colors.signalCyan else colors.signalAmber,
                                    )
                                }
                            }
                            Text(
                                text = ext.cwd?.let { basenameOfPath(it) } ?: "Unknown folder",
                                style = type.labelSmallUi,
                                color = colors.inkSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (!ext.supervised) {
                            TextButton(
                                onClick = { onResumeExternal(ext) },
                                modifier = Modifier.defaultMinSize(
                                    minWidth = spacing.touchFloor,
                                    minHeight = spacing.touchFloor,
                                ),
                            ) {
                                Text("Resume", style = type.labelUi, color = colors.signalCyan)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TelemetrySessionRow(
    item: SessionBrowserItem,
    density: ChatListDensity,
    isSelected: Boolean,
    forkSupported: Boolean,
    agyVersion: String,
    onClick: () -> Unit,
    onTogglePin: () -> Unit,
    onRename: () -> Unit,
    onToggleArchive: () -> Unit,
    onClose: () -> Unit,
    onDelete: () -> Unit,
    onFork: () -> Unit,
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing
    val metrics = remember(density) { density.metrics() }
    val isCompact = density == ChatListDensity.COMPACT
    val cardShape = if (isCompact) shapes.sm else shapes.md

    val isPulsing = item.status == "running" || item.status == "starting"
    val pulseAlpha = if (isPulsing) {
        val transition = rememberInfiniteTransition(label = "session_dot_pulse")
        val anim by transition.animateFloat(
            initialValue = 1f,
            targetValue = 0.3f,
            animationSpec = infiniteRepeatable(tween(750), RepeatMode.Reverse),
            label = "dot_alpha",
        )
        anim
    } else {
        1f
    }

    val (dotColor, statusDescription) = when (item.status) {
        "running" -> colors.signalCyan to "Running"
        "starting" -> colors.signalCyan to "Starting"
        "awaiting_approval" -> colors.signalAmber to "Needs approval"
        "awaiting_question" -> colors.signalAmber to "Waiting for answer"
        "idle" -> colors.signalEmerald to "Active and ready"
        "error" -> colors.signalCrimson to "Error"
        else -> colors.inkMuted to if (item.isArchived) "Archived" else "Inactive"
    }

    var menuExpanded by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = metrics.minRowHeight)
            .clip(cardShape)
            .background(if (isSelected) colors.stratumRaised else colors.stratumBase)
            .border(
                width = spacing.hairlineWidth,
                color = when {
                    isSelected -> colors.signalCyan
                    item.isPinned -> colors.signalCyan.copy(alpha = 0.45f)
                    else -> colors.hairline
                },
                shape = cardShape,
            )
            .clickable(onClick = onClick)
            .padding(
                start = metrics.rowStartPadding,
                end = metrics.rowEndPadding,
                top = metrics.rowVerticalPadding,
                bottom = metrics.rowVerticalPadding,
            ),
        verticalAlignment = if (isCompact) Alignment.CenterVertically else Alignment.Top,
    ) {
        Box(
            modifier = Modifier
                .then(if (isCompact) Modifier else Modifier.padding(top = 7.dp))
                .size(metrics.statusDotSize)
                .alpha(pulseAlpha)
                .clip(CircleShape)
                .background(dotColor)
                .semantics { contentDescription = "Status: $statusDescription" },
        )

        Spacer(modifier = Modifier.width(metrics.statusDotGap))

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(metrics.rowContentSpacing),
        ) {
            // Line 1: Pin badge + Title + Relative Timestamp
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(if (isCompact) 4.dp else 5.dp),
                ) {
                    if (item.isPinned) {
                        Icon(
                            imageVector = Icons.Rounded.PushPin,
                            contentDescription = "Pinned chat",
                            tint = colors.signalCyan,
                            modifier = Modifier.size(metrics.pinIconSize),
                        )
                    }
                    Text(
                        text = item.title,
                        style = if (isCompact) {
                            type.bodyCompact.copy(fontWeight = FontWeight.SemiBold)
                        } else {
                            type.titleBar
                        },
                        color = colors.inkPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
                Spacer(modifier = Modifier.width(spacing.sm))
                Text(
                    text = compactTimestamp(item.updatedAt),
                    style = type.labelSmallUi,
                    color = colors.inkMuted,
                )
            }

            // Line 2 (Comfortable only): Preview snippet
            if (metrics.showPreview && item.preview.isNotBlank()) {
                Text(
                    text = item.preview,
                    style = type.bodyCompact,
                    color = colors.inkSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            // Metadata line (full pills in Comfortable, crisp single-line inline metadata in Compact)
            if (metrics.useFolderPill) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(top = 2.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .clip(shapes.pill)
                            .background(colors.stratumRaised)
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FolderOpen,
                            contentDescription = null,
                            tint = colors.inkMuted,
                            modifier = Modifier.size(12.dp),
                        )
                        Text(
                            text = item.cwdBasename,
                            style = type.labelSmallUi,
                            color = colors.inkSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    if (item.hasPendingGate) {
                        Box(
                            modifier = Modifier
                                .clip(shapes.pill)
                                .background(colors.signalAmberDim)
                                .padding(horizontal = 8.dp, vertical = 3.dp),
                        ) {
                            Text("Needs approval", style = type.labelSmallUi, color = colors.signalAmber)
                        }
                    } else if (item.isArchived) {
                        Box(
                            modifier = Modifier
                                .clip(shapes.pill)
                                .background(colors.stratumRaised)
                                .padding(horizontal = 8.dp, vertical = 3.dp),
                        ) {
                            Text("Archived", style = type.labelSmallUi, color = colors.inkSecondary)
                        }
                    } else if (!item.isLive) {
                        Text(
                            text = "Inactive",
                            style = type.labelSmallUi,
                            color = colors.inkMuted,
                        )
                    } else if (!item.modelId.isNullOrBlank()) {
                        Text(
                            text = formatModelDisplayName(item.modelId),
                            style = type.labelSmallUi,
                            color = colors.inkMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                        modifier = Modifier.weight(1f, fill = false),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FolderOpen,
                            contentDescription = null,
                            tint = colors.inkMuted,
                            modifier = Modifier.size(11.dp),
                        )
                        Text(
                            text = item.cwdBasename,
                            style = type.labelSmallUi,
                            color = colors.inkSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    if (item.hasPendingGate) {
                        Box(
                            modifier = Modifier
                                .clip(shapes.pill)
                                .background(colors.signalAmberDim)
                                .padding(horizontal = 6.dp, vertical = 1.dp),
                        ) {
                            Text("Needs approval", style = type.labelSmallUi, color = colors.signalAmber)
                        }
                    } else if (item.isArchived) {
                        Text(
                            text = "· Archived",
                            style = type.labelSmallUi,
                            color = colors.inkSecondary,
                            maxLines = 1,
                        )
                    } else if (!item.isLive) {
                        Text(
                            text = "· Inactive",
                            style = type.labelSmallUi,
                            color = colors.inkMuted,
                            maxLines = 1,
                        )
                    } else if (!item.modelId.isNullOrBlank()) {
                        Text(
                            text = "· ${formatModelDisplayName(item.modelId)}",
                            style = type.labelSmallUi,
                            color = colors.inkMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        Box {
            IconButton(
                onClick = { menuExpanded = true },
                modifier = Modifier.defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor),
            ) {
                Icon(
                    imageVector = Icons.Rounded.MoreVert,
                    contentDescription = "Chat actions for ${item.title}",
                    tint = colors.inkMuted,
                    modifier = if (isCompact) Modifier.size(18.dp) else Modifier,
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
                    text = {
                        Text(
                            text = if (item.isPinned) "Unpin" else "Pin to top",
                            style = type.bodyCompact,
                            color = colors.inkPrimary,
                        )
                    },
                    onClick = {
                        menuExpanded = false
                        onTogglePin()
                    },
                )
                DropdownMenuItem(
                    text = { Text("Rename", style = type.bodyCompact, color = colors.inkPrimary) },
                    onClick = {
                        menuExpanded = false
                        onRename()
                    },
                )
                DropdownMenuItem(
                    text = {
                        Text(
                            text = if (item.isArchived) "Unarchive" else "Archive",
                            style = type.bodyCompact,
                            color = colors.inkPrimary,
                        )
                    },
                    onClick = {
                        menuExpanded = false
                        onToggleArchive()
                    },
                )
                if (item.isLive) {
                    DropdownMenuItem(
                        text = { Text("Close session", style = type.bodyCompact, color = colors.inkSecondary) },
                        onClick = {
                            menuExpanded = false
                            onClose()
                        },
                    )
                }
                HorizontalDivider(thickness = spacing.hairlineWidth, color = colors.hairline)
                DropdownMenuItem(
                    text = { Text("Delete", style = type.bodyCompact, color = colors.signalCrimson) },
                    onClick = {
                        menuExpanded = false
                        onDelete()
                    },
                )
                DropdownMenuItem(
                    enabled = forkSupported,
                    text = {
                        Column {
                            Text(
                                text = "Fork chat",
                                style = type.bodyCompact,
                                color = if (forkSupported) colors.inkPrimary else colors.inkMuted,
                            )
                            if (!forkSupported) {
                                Text(
                                    text = "Not supported on agy $agyVersion",
                                    style = type.labelSmallUi,
                                    color = colors.inkMuted,
                                )
                            }
                        }
                    },
                    onClick = {
                        menuExpanded = false
                        onFork()
                    },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ResumeSessionSheet(
    target: SessionBrowserItem,
    isResuming: Boolean,
    onResumeFast: () -> Unit,
    onResumeWithHistory: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = colors.stratumBase,
        contentColor = colors.inkPrimary,
        tonalElevation = spacing.elevationZero,
        shape = shapes.sheetTop,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = spacing.xl, vertical = spacing.sm),
            verticalArrangement = Arrangement.spacedBy(spacing.md),
        ) {
            Text("Continue chat", style = type.headlineSection, color = colors.inkPrimary)
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(target.title, style = type.titleBar, color = colors.inkPrimary)
                Text(target.cwd, style = type.monoMicro, color = colors.inkSecondary)
            }

            Button(
                onClick = onResumeWithHistory,
                enabled = !isResuming,
                shape = shapes.pill,
                elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.signalCyan,
                    contentColor = colors.inkInverse,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = spacing.touchFloor),
            ) {
                Text(
                    text = if (isResuming) "Resuming..." else "Resume with full history",
                    style = type.labelUi,
                )
            }

            OutlinedButton(
                onClick = onResumeFast,
                enabled = !isResuming,
                shape = shapes.pill,
                border = BorderStroke(spacing.hairlineWidth, colors.hairlineStrong),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = colors.stratumRaised,
                    contentColor = colors.inkPrimary,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = spacing.touchFloor),
            ) {
                Text("Quick resume (skip history replay)", style = type.labelUi)
            }
            Spacer(modifier = Modifier.height(spacing.lg))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun NewSessionBottomSheet(
    form: NewSessionFormState,
    recentWorkspaces: List<String>,
    availableModels: List<String>,
    availableAgents: List<AgentItemDto>,
    gatewayDefaultModel: String?,
    spawnAddDirSupported: Boolean,
    onUpdateForm: ((NewSessionFormState) -> NewSessionFormState) -> Unit,
    onSelectAgent: (AgentItemDto?) -> Unit,
    onBrowseFolder: () -> Unit,
    onBrowseExtraDir: () -> Unit,
    onAddExtraDir: () -> Unit,
    onRemoveExtraDir: (String) -> Unit,
    onSubmit: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing

    var showAdvanced by remember { mutableStateOf(false) }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedContainerColor = colors.stratumWell,
        unfocusedContainerColor = colors.stratumWell,
        focusedBorderColor = colors.signalCyan,
        unfocusedBorderColor = colors.hairline,
        focusedTextColor = colors.inkPrimary,
        unfocusedTextColor = colors.inkPrimary,
    )

    val modelPresets = remember(form.model, availableModels) {
        buildList {
            add("") // Use host/gateway default model
            if (availableModels.isNotEmpty()) {
                addAll(availableModels)
            } else {
                addAll(listOf("gemini-4-neon", "gemini-3.8-flash", "claude-sonnet-5-5"))
            }
            if (form.model.isNotBlank()) add(form.model)
        }.distinct()
    }

    val thoughtOptions = listOf(
        "" to formatThoughtLevelLabel(""),
        "low" to formatThoughtLevelLabel("low"),
        "medium" to formatThoughtLevelLabel("medium"),
        "high" to formatThoughtLevelLabel("high"),
        "xhigh" to formatThoughtLevelLabel("xhigh"),
    )

    val modeOptions = listOf(
        "default" to formatModeLabel("default"),
        "accept-edits" to formatModeLabel("accept-edits"),
        "auto" to formatModeLabel("auto"),
        "plan" to formatModeLabel("plan"),
    )

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = colors.stratumBase,
        contentColor = colors.inkPrimary,
        tonalElevation = spacing.elevationZero,
        shape = shapes.sheetTop,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = spacing.xl, vertical = spacing.sm),
            verticalArrangement = Arrangement.spacedBy(spacing.md),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("New chat", style = type.headlineSection, color = colors.inkPrimary)
                Text(
                    text = if (form.sourceQuickNoteId != null) {
                        if (form.sendInitialPromptImmediately) {
                            "Pick a project folder to start chatting and send your quick note."
                        } else {
                            "Pick a project folder to open a new chat prefilled with your quick note."
                        }
                    } else {
                        "Pick a workspace and model to start chatting with Antigravity."
                    },
                    style = type.bodyCompact,
                    color = colors.inkSecondary,
                )
            }

            if (form.sourceQuickNoteId != null) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(shapes.md)
                        .background(colors.signalAmberDim)
                        .border(spacing.hairlineWidth, colors.signalAmber, shapes.md)
                        .padding(spacing.md),
                    verticalArrangement = Arrangement.spacedBy(spacing.xs),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Bolt,
                            contentDescription = null,
                            tint = colors.signalAmber,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = "From quick note · Reminder will be cancelled",
                            style = type.labelSmallUi,
                            color = colors.signalAmber,
                        )
                    }
                    OutlinedTextField(
                        value = form.initialPrompt,
                        onValueChange = { v -> onUpdateForm { it.copy(initialPrompt = v) } },
                        minLines = 2,
                        maxLines = 5,
                        textStyle = type.bodyCompact,
                        shape = shapes.sm,
                        colors = fieldColors,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Send immediately",
                                style = type.labelSmallUi,
                                color = colors.inkPrimary,
                            )
                            Text(
                                text = if (form.sendInitialPromptImmediately) {
                                    "Note will be sent as the first message"
                                } else {
                                    "Off: prefills the chat input so you can review or edit first"
                                },
                                style = type.monoMicro,
                                color = colors.inkSecondary,
                            )
                        }
                        Switch(
                            checked = form.sendInitialPromptImmediately,
                            onCheckedChange = { checked ->
                                onUpdateForm { it.copy(sendInitialPromptImmediately = checked) }
                            },
                        )
                    }
                }
            }

            // 0. Custom Agent Picker (shown when agents exist or one is selected)
            if (availableAgents.isNotEmpty() || form.agent.isNotBlank()) {
                val activeAgent = remember(availableAgents, form.agent) {
                    availableAgents.firstOrNull { it.effectiveSlug == form.agent.trim() }
                }
                Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("Agent", style = type.labelUi, color = colors.inkSecondary)
                        StudioHelpTooltipButton(
                            title = "Choose a Custom Agent",
                            body = "Select a custom agent from Agent Studio to automatically apply its instructions, project folder, and launch defaults. Leave Default for standard Antigravity.",
                        )
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(spacing.xs),
                    ) {
                        val defaultSelected = form.agent.isBlank()
                        Box(
                            modifier = Modifier
                                .defaultMinSize(minHeight = 40.dp)
                                .clip(shapes.pill)
                                .background(if (defaultSelected) colors.signalCyanDim else colors.stratumRaised)
                                .border(
                                    spacing.hairlineWidth,
                                    if (defaultSelected) colors.signalCyan else colors.hairline,
                                    shapes.pill,
                                )
                                .clickable { onSelectAgent(null) }
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "Default",
                                style = type.labelSmallUi,
                                color = if (defaultSelected) colors.signalCyan else colors.inkPrimary,
                            )
                        }
                        availableAgents.forEach { ag ->
                            val selected = form.agent.trim() == ag.effectiveSlug
                            val (fg, bg) = AgentVisualCatalog.accentPair(ag.color, colors)
                            Row(
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 40.dp)
                                    .clip(shapes.pill)
                                    .background(if (selected) bg else colors.stratumRaised)
                                    .border(
                                        spacing.hairlineWidth,
                                        if (selected) fg else colors.hairline,
                                        shapes.pill,
                                    )
                                    .clickable { onSelectAgent(ag) }
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(
                                    imageVector = AgentVisualCatalog.iconFor(ag.icon),
                                    contentDescription = null,
                                    tint = if (selected) fg else colors.inkSecondary,
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(
                                    text = ag.friendlyName,
                                    style = type.labelSmallUi,
                                    color = if (selected) fg else colors.inkPrimary,
                                )
                            }
                        }
                    }
                    if (activeAgent != null) {
                        val (fg, bg) = AgentVisualCatalog.accentPair(activeAgent.color, colors)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(shapes.sm)
                                .background(bg)
                                .border(spacing.hairlineWidth, fg.copy(alpha = 0.45f), shapes.sm)
                                .padding(horizontal = spacing.sm, vertical = spacing.xs),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                        ) {
                            AgentAvatarBadge(
                                iconId = activeAgent.icon,
                                colorId = activeAgent.color,
                                size = 28.dp,
                                iconSize = 15.dp,
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Using ${activeAgent.friendlyName}",
                                    style = type.labelSmallUi,
                                    color = fg,
                                )
                                val sub = activeAgent.goal.ifBlank { activeAgent.description }
                                if (sub.isNotBlank()) {
                                    Text(
                                        text = sub,
                                        style = type.monoMicro,
                                        color = colors.inkSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 1. Workspace Picker
            Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("Project folder", style = type.labelUi, color = colors.inkSecondary)
                    OutlinedButton(
                        onClick = onBrowseFolder,
                        shape = shapes.pill,
                        border = BorderStroke(spacing.hairlineWidth, colors.signalCyan),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = colors.signalCyanDim,
                            contentColor = colors.signalCyan,
                        ),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                        modifier = Modifier.defaultMinSize(minHeight = 36.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FolderOpen,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Browse", style = type.labelSmallUi)
                    }
                }
                if (recentWorkspaces.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(spacing.xs),
                    ) {
                        recentWorkspaces.forEach { ws ->
                            WorkspaceFilterChip(
                                label = basenameOfPath(ws),
                                selected = form.cwd == ws,
                                onClick = { onUpdateForm { it.copy(cwd = ws, error = null) } },
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = form.cwd,
                    onValueChange = { v -> onUpdateForm { it.copy(cwd = v, error = null) } },
                    placeholder = { Text("/home/user/projects/my-app", style = type.monoCode, color = colors.inkMuted) },
                    trailingIcon = {
                        IconButton(
                            onClick = onBrowseFolder,
                            modifier = Modifier.defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.FolderOpen,
                                contentDescription = "Browse host folders",
                                tint = colors.signalCyan,
                            )
                        }
                    },
                    textStyle = type.monoCode,
                    singleLine = true,
                    shape = shapes.sm,
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            // 2. Model Selector Chips
            Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("Model", style = type.labelUi, color = colors.inkSecondary)
                    if (!gatewayDefaultModel.isNullOrBlank()) {
                        Text(
                            text = "Host default: ${formatModelDisplayName(gatewayDefaultModel)}",
                            style = type.monoMicro,
                            color = colors.inkMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(spacing.xs),
                    verticalArrangement = Arrangement.spacedBy(spacing.xs),
                ) {
                    modelPresets.forEach { m ->
                        val selected = form.model == m
                        Box(
                            modifier = Modifier
                                .defaultMinSize(minHeight = 40.dp)
                                .clip(shapes.pill)
                                .background(if (selected) colors.signalCyanDim else colors.stratumRaised)
                                .border(
                                    spacing.hairlineWidth,
                                    if (selected) colors.signalCyan else colors.hairline,
                                    shapes.pill,
                                )
                                .clickable { onUpdateForm { it.copy(model = m) } }
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = if (m.isBlank()) "Default" else formatModelDisplayName(m),
                                style = type.labelSmallUi,
                                color = if (selected) colors.signalCyan else colors.inkPrimary,
                            )
                        }
                    }
                }
            }

            // 3. Thinking Effort
            Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
                Text("Thinking effort", style = type.labelUi, color = colors.inkSecondary)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(shapes.pill)
                        .background(colors.stratumRaised)
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    thoughtOptions.forEach { (lvl, label) ->
                        val selected = form.thoughtLevel == lvl
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 40.dp)
                                .clip(shapes.pill)
                                .background(if (selected) colors.signalCyanDim else colors.stratumRaised)
                                .clickable { onUpdateForm { it.copy(thoughtLevel = lvl) } },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = label,
                                style = type.labelSmallUi,
                                color = if (selected) colors.signalCyan else colors.inkSecondary,
                            )
                        }
                    }
                }
            }

            // 4. Tool Approval Mode
            Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
                Text("Tool approvals", style = type.labelUi, color = colors.inkSecondary)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(spacing.xs),
                    verticalArrangement = Arrangement.spacedBy(spacing.xs),
                ) {
                    modeOptions.forEach { (m, label) ->
                        val selected = form.mode == m
                        val isRisky = m == "auto"
                        Box(
                            modifier = Modifier
                                .defaultMinSize(minWidth = spacing.touchFloor, minHeight = 40.dp)
                                .clip(shapes.pill)
                                .background(
                                    when {
                                        selected && isRisky -> colors.signalAmberDim
                                        selected -> colors.signalCyanDim
                                        else -> colors.stratumRaised
                                    },
                                )
                                .border(
                                    spacing.hairlineWidth,
                                    when {
                                        selected && isRisky -> colors.signalAmber
                                        selected -> colors.signalCyan
                                        else -> colors.hairline
                                    },
                                    shapes.pill,
                                )
                                .clickable { onUpdateForm { it.copy(mode = m) } }
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = label,
                                style = type.labelSmallUi,
                                color = when {
                                    selected && isRisky -> colors.signalAmber
                                    selected -> colors.signalCyan
                                    else -> colors.inkSecondary
                                },
                            )
                        }
                    }
                }
            }

            // 5. Collapsible Advanced Options (all features preserved!)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = spacing.touchFloor)
                    .clip(shapes.sm)
                    .background(colors.stratumRaised)
                    .clickable { showAdvanced = !showAdvanced }
                    .padding(horizontal = spacing.md, vertical = spacing.xs),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Tune,
                        contentDescription = null,
                        tint = colors.inkSecondary,
                        modifier = Modifier.size(18.dp),
                    )
                    Text("Advanced options", style = type.labelUi, color = colors.inkPrimary)
                }
                Icon(
                    imageVector = if (showAdvanced) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = if (showAdvanced) "Hide advanced options" else "Show advanced options",
                    tint = colors.inkMuted,
                )
            }

            if (showAdvanced) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(spacing.md),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    OutlinedTextField(
                        value = form.title,
                        onValueChange = { v -> onUpdateForm { it.copy(title = v) } },
                        label = { Text("Custom title (optional)", style = type.labelSmallUi) },
                        textStyle = type.bodyProse,
                        singleLine = true,
                        shape = shapes.sm,
                        colors = fieldColors,
                        modifier = Modifier.fillMaxWidth(),
                    )

                    OutlinedTextField(
                        value = form.model,
                        onValueChange = { v -> onUpdateForm { it.copy(model = v) } },
                        label = { Text("Model ID override", style = type.labelSmallUi) },
                        textStyle = type.monoCode,
                        singleLine = true,
                        shape = shapes.sm,
                        colors = fieldColors,
                        modifier = Modifier.fillMaxWidth(),
                    )

                    if (spawnAddDirSupported) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(spacing.xs),
                        ) {
                            OutlinedTextField(
                                value = form.addDirDraft,
                                onValueChange = { v -> onUpdateForm { it.copy(addDirDraft = v) } },
                                label = { Text("Extra workspace directory", style = type.labelSmallUi) },
                                trailingIcon = {
                                    IconButton(onClick = onBrowseExtraDir) {
                                        Icon(
                                            imageVector = Icons.Rounded.FolderOpen,
                                            contentDescription = "Browse extra folder",
                                            tint = colors.signalCyan,
                                        )
                                    }
                                },
                                textStyle = type.monoCode,
                                singleLine = true,
                                shape = shapes.sm,
                                colors = fieldColors,
                                modifier = Modifier.weight(1f),
                            )
                            OutlinedButton(
                                onClick = onAddExtraDir,
                                shape = shapes.pill,
                                border = BorderStroke(spacing.hairlineWidth, colors.hairlineStrong),
                                modifier = Modifier.defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor),
                            ) {
                                Text("Add", style = type.labelUi, color = colors.signalCyan)
                            }
                        }

                        if (form.addDirs.isNotEmpty()) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(spacing.xs),
                                verticalArrangement = Arrangement.spacedBy(spacing.xs),
                            ) {
                                form.addDirs.forEach { dir ->
                                    Row(
                                        modifier = Modifier
                                            .clip(shapes.pill)
                                            .background(colors.stratumRaised)
                                            .border(spacing.hairlineWidth, colors.hairline, shapes.pill)
                                            .defaultMinSize(minHeight = 36.dp)
                                            .clickable { onRemoveExtraDir(dir) }
                                            .padding(horizontal = 12.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Text(dir, style = type.monoMicro, color = colors.inkPrimary)
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = "Remove $dir",
                                            tint = colors.inkMuted,
                                            modifier = Modifier.size(14.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }

                    OutlinedTextField(
                        value = form.agent,
                        onValueChange = { v -> onUpdateForm { it.copy(agent = v) } },
                        label = { Text("Custom agent slug (optional)", style = type.labelSmallUi) },
                        textStyle = type.monoCode,
                        singleLine = true,
                        shape = shapes.sm,
                        colors = fieldColors,
                        modifier = Modifier.fillMaxWidth(),
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(shapes.sm)
                            .background(colors.stratumRaised)
                            .padding(horizontal = spacing.md, vertical = spacing.xs),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Sandbox mode", style = type.labelUi, color = colors.inkPrimary)
                            Text("Isolate command execution (--sandbox)", style = type.bodyCompact, color = colors.inkSecondary)
                        }
                        Switch(
                            checked = form.sandbox,
                            onCheckedChange = { checked -> onUpdateForm { it.copy(sandbox = checked) } },
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(shapes.sm)
                            .background(colors.stratumRaised)
                            .padding(horizontal = spacing.md, vertical = spacing.xs),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("New Git worktree", style = type.labelUi, color = colors.inkPrimary)
                            Text(
                                "Create an isolated Git branch & worktree for parallel work",
                                style = type.bodyCompact,
                                color = colors.inkSecondary,
                            )
                        }
                        Switch(
                            checked = form.createWorktree,
                            onCheckedChange = { checked -> onUpdateForm { it.copy(createWorktree = checked) } },
                        )
                    }

                    if (form.createWorktree) {
                        OutlinedTextField(
                            value = form.worktreeBranch,
                            onValueChange = { v -> onUpdateForm { it.copy(worktreeBranch = v) } },
                            label = { Text("Worktree branch name (optional)", style = type.labelSmallUi) },
                            placeholder = { Text("gw/feature-branch", style = type.monoCode, color = colors.inkMuted) },
                            textStyle = type.monoCode,
                            singleLine = true,
                            shape = shapes.sm,
                            colors = fieldColors,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }

            if (form.error != null) {
                Text(form.error, style = type.bodyCompact, color = colors.signalCrimson)
            }

            Button(
                onClick = onSubmit,
                enabled = !form.isSubmitting && form.cwd.isNotBlank(),
                shape = shapes.pill,
                elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.signalCyan,
                    contentColor = colors.inkInverse,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = spacing.touchFloor),
            ) {
                Text(
                    text = if (form.isSubmitting) "Starting chat..." else "Start chat",
                    style = type.labelUi,
                )
            }
            Spacer(modifier = Modifier.height(spacing.lg))
        }
    }
}

private val shortDateFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("MMM d", Locale.US).withZone(ZoneId.systemDefault())

internal fun compactTimestamp(iso: String): String {
    if (iso.isBlank()) return ""
    val parsed = runCatching { Instant.parse(iso) }.getOrNull()
        ?: runCatching { OffsetDateTime.parse(iso).toInstant() }.getOrNull()
    if (parsed != null) {
        val elapsed = Duration.between(parsed, Instant.now())
        val mins = elapsed.toMinutes()
        return when {
            mins < 1 -> "Now"
            mins < 60 -> "${mins}m"
            mins < 24 * 60 -> "${elapsed.toHours()}h"
            mins < 7 * 24 * 60 -> "${elapsed.toDays()}d"
            else -> shortDateFormatter.format(parsed)
        }
    }
    val tIdx = iso.indexOf('T')
    if (tIdx >= 0 && iso.length >= tIdx + 6) {
        return iso.substring(tIdx + 1, tIdx + 6)
    }
    return iso.take(10)
}
