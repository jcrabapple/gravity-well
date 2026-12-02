package us.snakepit.gravitywell.ui.console

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FormatQuote
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import us.snakepit.gravitywell.theme.GravityWellTheme
import us.snakepit.gravitywell.ui.sessions.CodeSearchHitDto
import us.snakepit.gravitywell.ui.sessions.GitChangesResponseDto
import us.snakepit.gravitywell.ui.sessions.GitFileChangeDto
import us.snakepit.gravitywell.ui.sessions.SubagentConversationDto
import us.snakepit.gravitywell.ui.sessions.SubagentTranscriptResponseDto
import us.snakepit.gravitywell.ui.sessions.compactTimestamp

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun GitChangesReviewSheet(
    scope: String,
    changes: GitChangesResponseDto?,
    isLoading: Boolean,
    isRunningAction: Boolean,
    notice: String?,
    commitMessage: String,
    commitAmend: Boolean,
    onSelectScope: (String) -> Unit,
    onRefresh: () -> Unit,
    onStagePath: (String) -> Unit,
    onUnstagePath: (String) -> Unit,
    onDiscardPath: (String) -> Unit,
    onCommentFile: (GitFileChangeDto) -> Unit,
    onUpdateCommitMessage: (String) -> Unit,
    onToggleAmend: () -> Unit,
    onCommit: () -> Unit,
    onPush: () -> Unit,
    onDismissNotice: () -> Unit = {},
    onDismiss: () -> Unit,
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing
    var expandedPaths by remember(scope) { mutableStateOf<Set<String>>(emptySet()) }
    var fileDiffModes by remember(scope) { mutableStateOf<Map<String, DiffDisplayMode>>(emptyMap()) }
    var confirmDiscardPath by remember { mutableStateOf<String?>(null) }
    var confirmPush by remember { mutableStateOf(false) }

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
                .heightIn(min = 360.dp, max = 680.dp)
                .padding(horizontal = spacing.lg, vertical = spacing.xs),
            verticalArrangement = Arrangement.spacedBy(spacing.sm),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Changes & Git Review", style = type.headlineSection, color = colors.inkPrimary)
                    if (changes?.isGitRepo == true) {
                        val syncHint = buildString {
                            append(changes.branch.ifBlank { "HEAD" })
                            if (changes.ahead > 0) append(" · ↑${changes.ahead}")
                            if (changes.behind > 0) append(" · ↓${changes.behind}")
                            if (scope == "branch" && changes.baseRef.isNotBlank()) {
                                append(" vs ${changes.baseRef}")
                            }
                        }
                        Text(syncHint, style = type.monoMicro, color = colors.signalCyan)
                    }
                }
                IconButton(onClick = onRefresh, enabled = !isLoading && !isRunningAction) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "Refresh changes",
                        tint = colors.inkSecondary,
                    )
                }
            }

            // Uncommitted / Branch tabs
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(spacing.sm),
            ) {
                listOf("uncommitted" to "Uncommitted", "branch" to "Branch").forEach { (key, label) ->
                    val selected = scope == key
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor)
                            .clip(shapes.pill)
                            .background(if (selected) colors.signalCyanDim else colors.stratumRaised)
                            .border(
                                spacing.hairlineWidth,
                                if (selected) colors.signalCyan else colors.hairline,
                                shapes.pill,
                            )
                            .clickable { onSelectScope(key) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label,
                            style = type.labelUi,
                            color = if (selected) colors.signalCyan else colors.inkSecondary,
                        )
                    }
                }
            }

            if (scope == "branch" && changes?.isGitRepo == true && changes.baseRef == "HEAD~1") {
                Text(
                    text = "On default branch — comparing against last commit (HEAD~1)",
                    style = type.labelSmallUi,
                    color = colors.inkMuted,
                )
            }

            if (!notice.isNullOrBlank()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(shapes.sm)
                        .background(colors.signalCyanDim)
                        .padding(start = spacing.md, end = spacing.xs, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = notice,
                        style = type.labelSmallUi,
                        color = colors.signalCyan,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(
                        onClick = onDismissNotice,
                        modifier = Modifier.size(spacing.touchFloor),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Dismiss git notice",
                            tint = colors.signalCyan,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }

            if (isLoading && changes == null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(spacing.xl),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(color = colors.signalCyan)
                }
            } else if (changes == null || !changes.isGitRepo) {
                Text(
                    text = "This chat's workspace is not a Git repository.",
                    style = type.bodyCompact,
                    color = colors.inkMuted,
                    modifier = Modifier.padding(vertical = spacing.lg),
                )
            } else {
                if (scope == "uncommitted" && changes.files.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                    ) {
                        OutlinedButton(
                            onClick = { onStagePath(".") },
                            enabled = !isRunningAction,
                            shape = shapes.pill,
                            border = BorderStroke(spacing.hairlineWidth, colors.hairlineStrong),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                        ) {
                            Text("Stage all", style = type.labelSmallUi, color = colors.inkPrimary)
                        }
                        OutlinedButton(
                            onClick = { onUnstagePath(".") },
                            enabled = !isRunningAction,
                            shape = shapes.pill,
                            border = BorderStroke(spacing.hairlineWidth, colors.hairlineStrong),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                        ) {
                            Text("Unstage all", style = type.labelSmallUi, color = colors.inkSecondary)
                        }
                    }
                }

                if (changes.files.isEmpty()) {
                    Text(
                        text = if (scope == "uncommitted") {
                            "Working tree is clean — no uncommitted edits."
                        } else {
                            "No committed branch changes found relative to base."
                        },
                        style = type.bodyCompact,
                        color = colors.inkMuted,
                        modifier = Modifier.padding(vertical = spacing.md),
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false),
                        verticalArrangement = Arrangement.spacedBy(spacing.sm),
                    ) {
                        items(changes.files, key = { it.path }) { file ->
                            val isExpanded = file.path in expandedPaths
                            val parsedDiff = remember(file.path, file.diff) {
                                DiffEngine.parseUnifiedDiff(file.diff)
                            }
                            val badgeColor = when (file.status) {
                                "added", "untracked" -> colors.signalEmerald
                                "deleted" -> colors.signalCrimson
                                else -> colors.signalAmber
                            }
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(shapes.sm)
                                    .background(colors.stratumRaised)
                                    .border(spacing.hairlineWidth, colors.hairline, shapes.sm),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            expandedPaths = if (isExpanded) {
                                                expandedPaths - file.path
                                            } else {
                                                expandedPaths + file.path
                                            }
                                        }
                                        .padding(horizontal = spacing.md, vertical = spacing.sm),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = file.path,
                                            style = type.monoCode,
                                            color = colors.inkPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(
                                                text = file.status.uppercase(),
                                                style = type.monoMicro,
                                                color = badgeColor,
                                            )
                                            if (file.staged && scope == "uncommitted") {
                                                Text(
                                                    text = "STAGED",
                                                    style = type.monoMicro,
                                                    color = colors.signalCyan,
                                                )
                                            }
                                            if (file.additions > 0 || file.deletions > 0) {
                                                Text(
                                                    text = "+${file.additions} / -${file.deletions}",
                                                    style = type.monoMicro,
                                                    color = colors.inkMuted,
                                                )
                                            }
                                        }
                                    }
                                    Icon(
                                        imageVector = if (isExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                        contentDescription = if (isExpanded) "Collapse diff" else "Expand diff",
                                        tint = colors.inkMuted,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }

                                if (isExpanded) {
                                    HorizontalDivider(thickness = spacing.hairlineWidth, color = colors.hairline)
                                    FlowRow(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = spacing.sm, vertical = 6.dp),
                                        horizontalArrangement = Arrangement.spacedBy(spacing.xs),
                                        verticalArrangement = Arrangement.spacedBy(spacing.xs),
                                    ) {
                                        if (scope == "uncommitted") {
                                            if (!file.staged || file.unstaged) {
                                                TextButton(
                                                    onClick = { onStagePath(file.path) },
                                                    enabled = !isRunningAction,
                                                ) {
                                                    Icon(Icons.Rounded.Add, null, modifier = Modifier.size(15.dp))
                                                    Spacer(Modifier.width(4.dp))
                                                    Text("Stage", style = type.labelSmallUi)
                                                }
                                            }
                                            if (file.staged) {
                                                TextButton(
                                                    onClick = { onUnstagePath(file.path) },
                                                    enabled = !isRunningAction,
                                                ) {
                                                    Icon(Icons.Rounded.Remove, null, modifier = Modifier.size(15.dp))
                                                    Spacer(Modifier.width(4.dp))
                                                    Text("Unstage", style = type.labelSmallUi)
                                                }
                                            }
                                            if (confirmDiscardPath == file.path) {
                                                TextButton(
                                                    onClick = {
                                                        confirmDiscardPath = null
                                                        onDiscardPath(file.path)
                                                    },
                                                    enabled = !isRunningAction,
                                                ) {
                                                    Text(
                                                        "Confirm discard",
                                                        style = type.labelSmallUi,
                                                        color = colors.signalCrimson,
                                                    )
                                                }
                                            } else {
                                                TextButton(
                                                    onClick = { confirmDiscardPath = file.path },
                                                    enabled = !isRunningAction,
                                                ) {
                                                    Icon(
                                                        Icons.Rounded.DeleteOutline,
                                                        null,
                                                        tint = colors.signalCrimson,
                                                        modifier = Modifier.size(15.dp),
                                                    )
                                                    Spacer(Modifier.width(4.dp))
                                                    Text(
                                                        "Discard",
                                                        style = type.labelSmallUi,
                                                        color = colors.signalCrimson,
                                                    )
                                                }
                                            }
                                        }
                                        TextButton(onClick = { onCommentFile(file) }) {
                                            Icon(
                                                Icons.Rounded.FormatQuote,
                                                null,
                                                tint = colors.signalCyan,
                                                modifier = Modifier.size(15.dp),
                                            )
                                            Spacer(Modifier.width(4.dp))
                                            Text("Comment to agent", style = type.labelSmallUi, color = colors.signalCyan)
                                        }
                                    }

                                    if (parsedDiff != null && parsedDiff.hunks.isNotEmpty()) {
                                        val diffMode = fileDiffModes[file.path] ?: DiffDisplayMode.UNIFIED
                                        Box(modifier = Modifier.padding(horizontal = spacing.sm, vertical = 4.dp)) {
                                            DiffPanel(
                                                diff = parsedDiff,
                                                mode = diffMode,
                                                onSelectMode = { next ->
                                                    fileDiffModes = fileDiffModes + (file.path to next)
                                                },
                                            )
                                        }
                                    } else if (file.diff.isNotBlank()) {
                                        Text(
                                            text = file.diff.take(2000),
                                            style = type.monoCode,
                                            color = colors.inkSecondary,
                                            modifier = Modifier.padding(spacing.sm),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Commit & Push dock
                HorizontalDivider(thickness = spacing.hairlineWidth, color = colors.hairline)
                Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
                    OutlinedTextField(
                        value = commitMessage,
                        onValueChange = onUpdateCommitMessage,
                        placeholder = {
                            Text("Commit message...", style = type.bodyCompact, color = colors.inkMuted)
                        },
                        singleLine = true,
                        textStyle = type.bodyCompact,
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
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.clickable(onClick = onToggleAmend),
                        ) {
                            Checkbox(
                                checked = commitAmend,
                                onCheckedChange = { onToggleAmend() },
                                colors = CheckboxDefaults.colors(
                                    checkedColor = colors.signalCyan,
                                    uncheckedColor = colors.inkMuted,
                                ),
                            )
                            Text("Amend", style = type.labelSmallUi, color = colors.inkSecondary)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
                            if (confirmPush) {
                                OutlinedButton(
                                    onClick = {
                                        confirmPush = false
                                        onPush()
                                    },
                                    enabled = !isRunningAction,
                                    shape = shapes.pill,
                                    border = BorderStroke(spacing.hairlineWidth, colors.signalAmber),
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        containerColor = colors.signalAmberDim,
                                        contentColor = colors.signalAmber,
                                    ),
                                ) {
                                    Text("Confirm push", style = type.labelUi)
                                }
                            } else {
                                OutlinedButton(
                                    onClick = { confirmPush = true },
                                    enabled = !isRunningAction,
                                    shape = shapes.pill,
                                    border = BorderStroke(spacing.hairlineWidth, colors.hairlineStrong),
                                ) {
                                    Icon(Icons.Rounded.CloudUpload, null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Push", style = type.labelUi)
                                }
                            }
                            Button(
                                onClick = {
                                    confirmPush = false
                                    onCommit()
                                },
                                enabled = !isRunningAction && commitMessage.isNotBlank(),
                                shape = shapes.pill,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = colors.signalCyan,
                                    contentColor = colors.inkInverse,
                                ),
                            ) {
                                Text("Commit", style = type.labelUi)
                            }
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(spacing.sm))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkspaceCodeSearchSheet(
    query: String,
    results: List<CodeSearchHitDto>,
    truncated: Boolean,
    isSearching: Boolean,
    onQueryChange: (String) -> Unit,
    onSelectHit: (CodeSearchHitDto) -> Unit,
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
                .heightIn(min = 320.dp, max = 640.dp)
                .padding(horizontal = spacing.lg, vertical = spacing.xs),
            verticalArrangement = Arrangement.spacedBy(spacing.sm),
        ) {
            Text("Code search", style = type.headlineSection, color = colors.inkPrimary)
            OutlinedTextField(
                value = query,
                onValueChange = onQueryChange,
                singleLine = true,
                leadingIcon = {
                    Icon(Icons.Rounded.Search, contentDescription = null, tint = colors.inkMuted)
                },
                placeholder = {
                    Text("Search symbols, functions, or strings...", style = type.bodyCompact, color = colors.inkMuted)
                },
                textStyle = type.bodyCompact,
                shape = shapes.md,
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

            if (isSearching) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                    modifier = Modifier.padding(vertical = spacing.sm),
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = colors.signalCyan)
                    Text("Searching workspace...", style = type.labelSmallUi, color = colors.inkMuted)
                }
            } else if (query.trim().length < 2) {
                Text(
                    text = "Type at least 2 characters to search across workspace files. Tap any match to quote it in chat.",
                    style = type.bodyCompact,
                    color = colors.inkMuted,
                    modifier = Modifier.padding(vertical = spacing.md),
                )
            } else if (results.isEmpty()) {
                Text(
                    text = "No matches found for \"$query\".",
                    style = type.bodyCompact,
                    color = colors.inkMuted,
                    modifier = Modifier.padding(vertical = spacing.md),
                )
            } else {
                Text(
                    text = "${results.size} matches${if (truncated) " (showing first ${results.size})" else ""} · Tap to quote",
                    style = type.labelSmallUi,
                    color = colors.inkMuted,
                )
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f, fill = false),
                    verticalArrangement = Arrangement.spacedBy(spacing.xs),
                ) {
                    items(results, key = { "${it.path}:${it.line}:${it.column}" }) { hit ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(shapes.sm)
                                .background(colors.stratumRaised)
                                .border(spacing.hairlineWidth, colors.hairline, shapes.sm)
                                .clickable { onSelectHit(hit) }
                                .padding(horizontal = spacing.md, vertical = spacing.sm),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Text(
                                text = "${hit.path}:${hit.line}",
                                style = type.monoMicro,
                                color = colors.signalCyan,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = hit.text,
                                style = type.monoCode,
                                color = colors.inkPrimary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(spacing.sm))
        }
    }
}

@Composable
fun SideQuestionFloatingCard(
    history: List<SideQuestionRecord>,
    activeIndex: Int,
    onSelectIndex: (Int) -> Unit,
    onPromoteToComposer: (SideQuestionRecord) -> Unit,
    onDismiss: () -> Unit,
) {
    val record = history.getOrNull(activeIndex) ?: history.lastOrNull() ?: return
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = spacing.md, vertical = spacing.xs)
            .clip(shapes.md)
            .background(colors.stratumBase)
            .border(
                spacing.hairlineWidth,
                if (record.isError) colors.signalCrimson else colors.signalViolet,
                shapes.md,
            )
            .padding(spacing.md),
        verticalArrangement = Arrangement.spacedBy(spacing.xs),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.weight(1f),
            ) {
                Box(
                    modifier = Modifier
                        .clip(shapes.pill)
                        .background(colors.signalVioletDim)
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                ) {
                    Text("/btw", style = type.monoMicro, color = colors.signalViolet)
                }
                Text(
                    text = record.question,
                    style = type.labelUi,
                    color = colors.inkPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (history.size > 1) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = { onSelectIndex(activeIndex - 1) },
                        enabled = activeIndex > 0,
                        modifier = Modifier.size(spacing.touchFloor),
                    ) {
                        Icon(Icons.Rounded.ChevronLeft, contentDescription = "Previous /btw", tint = colors.inkSecondary)
                    }
                    Text("${activeIndex + 1}/${history.size}", style = type.monoMicro, color = colors.inkMuted)
                    IconButton(
                        onClick = { onSelectIndex(activeIndex + 1) },
                        enabled = activeIndex < history.lastIndex,
                        modifier = Modifier.size(spacing.touchFloor),
                    ) {
                        Icon(Icons.Rounded.ChevronRight, contentDescription = "Next /btw", tint = colors.inkSecondary)
                    }
                }
            }
            IconButton(onClick = onDismiss, modifier = Modifier.size(spacing.touchFloor)) {
                Icon(Icons.Rounded.Close, contentDescription = "Dismiss side question", tint = colors.inkMuted)
            }
        }

        if (record.isPending) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.sm),
            ) {
                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = colors.signalViolet)
                Text(record.answer, style = type.bodyCompact, color = colors.inkSecondary)
            }
        } else {
            var expandedAnswer by remember(record.id) { mutableStateOf(false) }
            val isLongAnswer = record.answer.length > 420 || record.answer.count { it == '\n' } >= 8
            Text(
                text = record.answer,
                style = type.bodyCompact,
                color = if (record.isError) colors.signalCrimson else colors.inkPrimary,
                maxLines = if (expandedAnswer) Int.MAX_VALUE else 10,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.clickable(enabled = isLongAnswer) { expandedAnswer = !expandedAnswer },
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (isLongAnswer) {
                    TextButton(
                        onClick = { expandedAnswer = !expandedAnswer },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = if (expandedAnswer) "Show less" else "Expand",
                            style = type.labelSmallUi,
                            color = colors.signalViolet,
                        )
                    }
                    Spacer(Modifier.weight(1f))
                }
                TextButton(
                    onClick = { clipboard.setText(AnnotatedString(record.answer)) },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                ) {
                    Icon(Icons.Rounded.ContentCopy, null, modifier = Modifier.size(14.dp), tint = colors.inkSecondary)
                    Spacer(Modifier.width(4.dp))
                    Text("Copy", style = type.labelSmallUi, color = colors.inkSecondary)
                }
                TextButton(
                    onClick = { onPromoteToComposer(record) },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                ) {
                    Icon(Icons.Rounded.FormatQuote, null, modifier = Modifier.size(14.dp), tint = colors.signalCyan)
                    Spacer(Modifier.width(4.dp))
                    Text("Quote to chat", style = type.labelSmallUi, color = colors.signalCyan)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SwarmBoardSheet(
    liveWorkers: List<SwarmWorkerBadge>,
    subagents: List<SubagentConversationDto>,
    isLoadingSubagents: Boolean,
    selectedTranscript: SubagentTranscriptResponseDto?,
    isLoadingTranscript: Boolean,
    onRefresh: () -> Unit,
    onOpenSubagentTranscript: (String) -> Unit,
    onBackToMembers: () -> Unit,
    onMessageWorker: (String) -> Unit,
    onJumpToWorkerTool: (SwarmWorkerBadge) -> Unit,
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
                .heightIn(min = 320.dp, max = 660.dp)
                .padding(horizontal = spacing.lg, vertical = spacing.xs),
            verticalArrangement = Arrangement.spacedBy(spacing.sm),
        ) {
            if (selectedTranscript != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(spacing.xs),
                ) {
                    IconButton(onClick = onBackToMembers) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back to swarm", tint = colors.inkPrimary)
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = selectedTranscript.agentName.ifBlank { selectedTranscript.title },
                            style = type.titleBar,
                            color = colors.inkPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "Status: ${selectedTranscript.status} · ${selectedTranscript.entries.size} entries",
                            style = type.monoMicro,
                            color = colors.inkMuted,
                        )
                    }
                    TextButton(onClick = { onMessageWorker(selectedTranscript.agentName.ifBlank { selectedTranscript.title }) }) {
                        Text("Mention @", style = type.labelSmallUi, color = colors.signalCyan)
                    }
                }
                HorizontalDivider(thickness = spacing.hairlineWidth, color = colors.hairline)
                if (selectedTranscript.entries.isEmpty()) {
                    Text(
                        text = "No transcript entries recorded yet for this subagent.",
                        style = type.bodyCompact,
                        color = colors.inkMuted,
                        modifier = Modifier.padding(vertical = spacing.md),
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().weight(1f, fill = false),
                        verticalArrangement = Arrangement.spacedBy(spacing.xs),
                    ) {
                        items(selectedTranscript.entries, key = { "${it.index}:${it.role}" }) { entry ->
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(shapes.sm)
                                    .background(colors.stratumRaised)
                                    .padding(spacing.sm),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(entry.role.uppercase(), style = type.monoMicro, color = colors.signalCyan)
                                    if (entry.ts.isNotBlank()) {
                                        Text(compactTimestamp(entry.ts), style = type.monoMicro, color = colors.inkMuted)
                                    }
                                }
                                Text(entry.text, style = type.bodyCompact, color = colors.inkPrimary)
                            }
                        }
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column {
                        Text("Swarm & Subagents", style = type.headlineSection, color = colors.inkPrimary)
                        Text(
                            text = "Inspect workers, transcripts, or mention @worker in chat",
                            style = type.bodyCompact,
                            color = colors.inkSecondary,
                        )
                    }
                    IconButton(onClick = onRefresh, enabled = !isLoadingSubagents) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Refresh subagents", tint = colors.inkSecondary)
                    }
                }

                if (isLoadingSubagents || isLoadingTranscript) {
                    Box(
                        modifier = Modifier.fillMaxWidth().padding(spacing.md),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(color = colors.signalCyan, modifier = Modifier.size(22.dp))
                    }
                }

                if (liveWorkers.isEmpty() && subagents.isEmpty() && !isLoadingSubagents) {
                    Text(
                        text = "No subagents or swarm workers active in this chat yet. Start one with /swarm <task>.",
                        style = type.bodyCompact,
                        color = colors.inkMuted,
                        modifier = Modifier.padding(vertical = spacing.lg),
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().weight(1f, fill = false),
                        verticalArrangement = Arrangement.spacedBy(spacing.sm),
                    ) {
                        if (liveWorkers.isNotEmpty()) {
                            item(key = "live_hdr") {
                                Text("LIVE DELEGATIONS", style = type.monoMicro, color = colors.inkMuted)
                            }
                            items(liveWorkers, key = { "live_${it.toolCallId}" }) { w ->
                                val dotColor = when {
                                    w.isActive -> colors.signalCyan
                                    w.status == "error" || w.status == "failed" -> colors.signalCrimson
                                    else -> colors.signalEmerald
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(shapes.sm)
                                        .background(colors.stratumRaised)
                                        .border(spacing.hairlineWidth, colors.hairline, shapes.sm)
                                        .clickable { onJumpToWorkerTool(w) }
                                        .padding(horizontal = spacing.md, vertical = spacing.sm),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .clip(CircleShape)
                                            .background(dotColor),
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(w.label, style = type.labelUi, color = colors.inkPrimary)
                                        Text("Status: ${w.status}", style = type.monoMicro, color = colors.inkMuted)
                                    }
                                    TextButton(onClick = { onMessageWorker(w.label) }) {
                                        Text("@${w.label}", style = type.labelSmallUi, color = colors.signalCyan)
                                    }
                                }
                            }
                        }

                        if (subagents.isNotEmpty()) {
                            item(key = "sub_hdr") {
                                Text("SUBAGENT CONVERSATIONS", style = type.monoMicro, color = colors.inkMuted)
                            }
                            items(subagents, key = { it.conversationId }) { sub ->
                                val dotColor = when (sub.status.lowercase()) {
                                    "working", "running", "in_progress" -> colors.signalCyan
                                    "killed", "failed", "error" -> colors.signalCrimson
                                    else -> colors.signalEmerald
                                }
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(shapes.sm)
                                        .background(colors.stratumRaised)
                                        .border(spacing.hairlineWidth, colors.hairline, shapes.sm)
                                        .clickable { onOpenSubagentTranscript(sub.conversationId) }
                                        .padding(horizontal = spacing.md, vertical = spacing.sm),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(8.dp)
                                                .clip(CircleShape)
                                                .background(dotColor),
                                        )
                                        Text(
                                            text = sub.agentName.ifBlank { sub.title },
                                            style = type.labelUi,
                                            color = colors.inkPrimary,
                                            modifier = Modifier.weight(1f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = "${sub.stepCount} steps · ${sub.status}",
                                            style = type.monoMicro,
                                            color = colors.inkMuted,
                                        )
                                    }
                                    if (sub.preview.isNotBlank()) {
                                        Text(
                                            text = sub.preview,
                                            style = type.bodyCompact,
                                            color = colors.inkSecondary,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.End,
                                    ) {
                                        TextButton(
                                            onClick = { onMessageWorker(sub.agentName.ifBlank { sub.title }) },
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                        ) {
                                            Text("Mention @", style = type.labelSmallUi, color = colors.signalCyan)
                                        }
                                        TextButton(
                                            onClick = { onOpenSubagentTranscript(sub.conversationId) },
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                        ) {
                                            Text("View transcript", style = type.labelSmallUi, color = colors.inkPrimary)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(spacing.sm))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TurnOutlineSheet(
    turns: List<TurnOutlineEntry>,
    activeTurnIndex: Int,
    onSelectTurn: (TurnOutlineEntry) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing
    var filterQuery by remember { mutableStateOf("") }

    val filteredTurns = remember(turns, filterQuery) {
        val q = filterQuery.trim().lowercase()
        if (q.isEmpty()) turns else turns.filter { it.preview.lowercase().contains(q) || "#${it.turnNumber}".contains(q) }
    }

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
                .heightIn(min = 240.dp, max = 600.dp)
                .padding(horizontal = spacing.lg, vertical = spacing.xs),
            verticalArrangement = Arrangement.spacedBy(spacing.sm),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column {
                    Text("Turn Outline", style = type.titleBar, color = colors.inkPrimary)
                    Text(
                        text = "${turns.size} ${if (turns.size == 1) "prompt" else "prompts"} in this chat",
                        style = type.monoMicro,
                        color = colors.inkMuted,
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close turn outline", tint = colors.inkSecondary)
                }
            }

            if (turns.size >= 6) {
                OutlinedTextField(
                    value = filterQuery,
                    onValueChange = { filterQuery = it },
                    placeholder = { Text("Filter prompts...", style = type.bodyCompact, color = colors.inkMuted) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = null,
                            tint = colors.inkMuted,
                            modifier = Modifier.size(18.dp),
                        )
                    },
                    singleLine = true,
                    textStyle = type.bodyCompact,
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
            }

            if (filteredTurns.isEmpty()) {
                Text(
                    text = "No matching prompts.",
                    style = type.bodyCompact,
                    color = colors.inkMuted,
                    modifier = Modifier.padding(vertical = spacing.lg),
                )
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(spacing.xs),
                    modifier = Modifier.weight(1f, fill = false),
                ) {
                    items(filteredTurns, key = { it.id }) { turn ->
                        val isActive = turn.turnNumber - 1 == activeTurnIndex
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(shapes.md)
                                .background(if (isActive) colors.signalCyanDim else colors.stratumWell)
                                .border(
                                    width = spacing.hairlineWidth,
                                    color = if (isActive) colors.signalCyan else colors.hairline,
                                    shape = shapes.md,
                                )
                                .clickable { onSelectTurn(turn) }
                                .padding(horizontal = spacing.md, vertical = spacing.sm),
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                        ) {
                            Box(
                                modifier = Modifier
                                    .clip(shapes.pill)
                                    .background(if (isActive) colors.signalCyan else colors.stratumRaised)
                                    .padding(horizontal = 8.dp, vertical = 2.dp),
                            ) {
                                Text(
                                    text = "#${turn.turnNumber}",
                                    style = type.monoMicro,
                                    color = if (isActive) colors.inkInverse else colors.inkSecondary,
                                )
                            }
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Text(
                                    text = turn.preview,
                                    style = type.bodyCompact,
                                    color = colors.inkPrimary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    if (turn.ts.isNotBlank()) {
                                        Text(
                                            text = compactTimestamp(turn.ts),
                                            style = type.monoMicro,
                                            color = colors.inkMuted,
                                        )
                                    }
                                    if (turn.toolCount > 0) {
                                        Text(
                                            text = "${turn.toolCount} ${if (turn.toolCount == 1) "tool" else "tools"}",
                                            style = type.monoMicro,
                                            color = colors.signalCyan,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(spacing.sm))
        }
    }
}
