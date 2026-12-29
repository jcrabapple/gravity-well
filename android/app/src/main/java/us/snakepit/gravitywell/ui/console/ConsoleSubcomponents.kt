package us.snakepit.gravitywell.ui.console

import android.content.ClipData
import android.graphics.BitmapFactory
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AlternateEmail
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CheckCircleOutline
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloseFullscreen
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.FormatQuote
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.toClipEntry
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.Instant
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import us.snakepit.gravitywell.net.AvailableCommandDto
import us.snakepit.gravitywell.net.PendingPermissionDto
import us.snakepit.gravitywell.net.PendingQuestionDto
import us.snakepit.gravitywell.net.QueueItemDto
import us.snakepit.gravitywell.net.UsageDto
import us.snakepit.gravitywell.theme.GravityWellTheme
import us.snakepit.gravitywell.ui.components.ExpressiveCircleIconButton
import us.snakepit.gravitywell.ui.components.ExpressiveDropdownMenu
import us.snakepit.gravitywell.ui.components.ExpressiveLoadingSpinner
import us.snakepit.gravitywell.ui.sessions.GitChangesResponseDto
import us.snakepit.gravitywell.ui.sessions.WorkspaceFileItemDto
import us.snakepit.gravitywell.ui.sessions.basenameOfPath
import us.snakepit.gravitywell.ui.sessions.compactTimestamp

@Composable
fun ConsoleTopBar(
    title: String,
    modelId: String,
    thoughtLevel: String,
    modeId: String,
    usage: UsageDto,
    streamIndicator: ConsoleStreamIndicator,
    isTurnActive: Boolean,
    isVoiceModeActive: Boolean = false,
    isPinned: Boolean = false,
    isArchived: Boolean = false,
    showBackButton: Boolean,
    onBack: () -> Unit,
    onRenameTitle: () -> Unit,
    onTogglePin: () -> Unit = {},
    onToggleArchive: () -> Unit = {},
    onRequestDelete: () -> Unit = {},
    onOpenConfigSheet: () -> Unit,
    onQuickSwitchMode: (String) -> Unit = {},
    onToggleVoiceMode: () -> Unit = {},
    onCancelTurn: () -> Unit,
    onOpenChanges: () -> Unit = {},
    onOpenCodeSearch: () -> Unit = {},
    onOpenSwarmBoard: () -> Unit = {},
    onOpenArtifacts: () -> Unit,
    onOpenWorkspaceRules: () -> Unit,
    onExportMarkdown: () -> Unit = {},
    onCloseSession: () -> Unit,
    workspaceName: String? = null,
    hostLabel: String = "",
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing

    var menuExpanded by remember { mutableStateOf(false) }

    val contextFraction = if (usage.size > 0L) {
        (usage.used.toFloat() / usage.size.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    val contextPct = (contextFraction * 100f).toInt().coerceIn(0, 100)
    val contextBarColor = when {
        contextPct >= 90 -> colors.signalCrimson
        contextPct >= 75 -> colors.signalAmber
        else -> colors.signalCyan
    }

    val subtitleParts = buildList {
        workspaceName?.trim()?.takeIf { it.isNotEmpty() }?.let { add(it) }
        hostLabel.trim().takeIf { it.isNotEmpty() }?.let { add(it) }
    }
    val subtitleText = if (subtitleParts.isNotEmpty()) {
        subtitleParts.joinToString(" · ")
    } else {
        "${formatModelDisplayName(modelId)} · ${formatThoughtLevelLabel(thoughtLevel)}"
    }

    val modeTag: Pair<String, Color>? = when (modeId) {
        "auto" -> "Auto" to colors.signalAmber
        "plan" -> "Plan" to colors.signalViolet
        "accept-edits" -> "Accept edits" to colors.signalCyan
        else -> null
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.chassisVoid),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 60.dp)
                .padding(horizontal = spacing.sm, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.xs),
        ) {
            if (showBackButton) {
                ExpressiveCircleIconButton(
                    icon = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                    contentDescription = "Back to Chats",
                    onClick = onBack,
                )
            } else {
                Spacer(modifier = Modifier.width(spacing.sm))
            }

            // Title + project · host subtitle taps cleanly into Chat Settings
            Column(
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = spacing.touchFloor)
                    .clip(shapes.compactRow)
                    .clickable(onClick = onOpenConfigSheet)
                    .padding(horizontal = spacing.xs, vertical = 4.dp),
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    text = title,
                    style = type.titleBar,
                    color = colors.inkPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Text(
                        text = subtitleText,
                        style = type.labelSmallUi,
                        color = colors.inkMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (modeTag != null) {
                        Text(
                            text = "· ${modeTag.first}",
                            style = type.labelSmallUi,
                            color = modeTag.second,
                            maxLines = 1,
                        )
                    }
                    if (streamIndicator != ConsoleStreamIndicator.LIVE) {
                        val (label, tint) = when (streamIndicator) {
                            ConsoleStreamIndicator.REPLAYING -> "Syncing" to colors.signalCyan
                            ConsoleStreamIndicator.RECONNECTING -> "Reconnecting" to colors.signalAmber
                            ConsoleStreamIndicator.RESYNCED -> "Resynced" to colors.signalViolet
                            ConsoleStreamIndicator.OFFLINE -> "Offline" to colors.inkSecondary
                            ConsoleStreamIndicator.LIVE -> "" to colors.signalEmerald
                        }
                        Box(
                            modifier = Modifier
                                .clip(shapes.pill)
                                .background(colors.stratumRaised)
                                .padding(horizontal = 6.dp, vertical = 1.dp),
                        ) {
                            Text(label, style = type.labelSmallUi, color = tint, maxLines = 1)
                        }
                    }
                }
            }

            if (isTurnActive) {
                Box(
                    modifier = Modifier
                        .defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor)
                        .clip(shapes.pill)
                        .clickable(role = Role.Button, onClick = onCancelTurn)
                        .semantics { contentDescription = "Stop response" }
                        .padding(horizontal = 2.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(
                        modifier = Modifier
                            .height(36.dp)
                            .clip(shapes.pill)
                            .background(colors.signalCrimsonDim)
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Stop,
                            contentDescription = null,
                            tint = colors.signalCrimson,
                            modifier = Modifier.size(15.dp),
                        )
                        Text(
                            text = "Stop",
                            style = type.labelUi,
                            color = colors.signalCrimson,
                            maxLines = 1,
                        )
                    }
                }
            }

            Box {
                ExpressiveCircleIconButton(
                    icon = Icons.Rounded.MoreVert,
                    contentDescription = "Chat options",
                    onClick = { menuExpanded = true },
                )
                val overflowTextStyle = type.bodyCompact.copy(fontSize = 15.sp, lineHeight = 20.sp)
                val overflowPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)
                ExpressiveDropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                    modifier = Modifier.widthIn(min = 248.dp),
                ) {
                    // Group 1: Workspace
                    DropdownMenuItem(
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Code,
                                contentDescription = null,
                                tint = colors.inkPrimary,
                                modifier = Modifier.size(19.dp),
                            )
                        },
                        text = { Text("Review Changes", style = overflowTextStyle, color = colors.inkPrimary) },
                        contentPadding = overflowPadding,
                        onClick = {
                            menuExpanded = false
                            onOpenChanges()
                        },
                    )
                    DropdownMenuItem(
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.FolderOpen,
                                contentDescription = null,
                                tint = colors.inkPrimary,
                                modifier = Modifier.size(19.dp),
                            )
                        },
                        text = { Text("Artifacts", style = overflowTextStyle, color = colors.inkPrimary) },
                        contentPadding = overflowPadding,
                        onClick = {
                            menuExpanded = false
                            onOpenArtifacts()
                        },
                    )
                    DropdownMenuItem(
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.AutoAwesome,
                                contentDescription = null,
                                tint = colors.inkPrimary,
                                modifier = Modifier.size(19.dp),
                            )
                        },
                        text = { Text("Subagents & Swarm", style = overflowTextStyle, color = colors.inkPrimary) },
                        contentPadding = overflowPadding,
                        onClick = {
                            menuExpanded = false
                            onOpenSwarmBoard()
                        },
                    )
                    DropdownMenuItem(
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Search,
                                contentDescription = null,
                                tint = colors.inkPrimary,
                                modifier = Modifier.size(19.dp),
                            )
                        },
                        text = { Text("Code Search", style = overflowTextStyle, color = colors.inkPrimary) },
                        contentPadding = overflowPadding,
                        onClick = {
                            menuExpanded = false
                            onOpenCodeSearch()
                        },
                    )
                    DropdownMenuItem(
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Shield,
                                contentDescription = null,
                                tint = colors.inkPrimary,
                                modifier = Modifier.size(19.dp),
                            )
                        },
                        text = { Text("Project Rules", style = overflowTextStyle, color = colors.inkPrimary) },
                        contentPadding = overflowPadding,
                        onClick = {
                            menuExpanded = false
                            onOpenWorkspaceRules()
                        },
                    )
                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 4.dp),
                        thickness = spacing.hairlineWidth,
                        color = colors.hairline,
                    )
                    // Group 2: Chat
                    DropdownMenuItem(
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Tune,
                                contentDescription = null,
                                tint = colors.inkPrimary,
                                modifier = Modifier.size(19.dp),
                            )
                        },
                        text = { Text("Chat Settings", style = overflowTextStyle, color = colors.inkPrimary) },
                        contentPadding = overflowPadding,
                        onClick = {
                            menuExpanded = false
                            onOpenConfigSheet()
                        },
                    )
                    DropdownMenuItem(
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.GraphicEq,
                                contentDescription = null,
                                tint = if (isVoiceModeActive) colors.signalEmerald else colors.inkPrimary,
                                modifier = Modifier.size(19.dp),
                            )
                        },
                        text = {
                            Text(
                                text = if (isVoiceModeActive) "End Voice Call" else "Start Voice Call",
                                style = overflowTextStyle,
                                color = colors.inkPrimary,
                            )
                        },
                        contentPadding = overflowPadding,
                        onClick = {
                            menuExpanded = false
                            onToggleVoiceMode()
                        },
                    )
                    DropdownMenuItem(
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Edit,
                                contentDescription = null,
                                tint = colors.inkPrimary,
                                modifier = Modifier.size(19.dp),
                            )
                        },
                        text = { Text("Rename", style = overflowTextStyle, color = colors.inkPrimary) },
                        contentPadding = overflowPadding,
                        onClick = {
                            menuExpanded = false
                            onRenameTitle()
                        },
                    )
                    DropdownMenuItem(
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.PushPin,
                                contentDescription = null,
                                tint = colors.inkPrimary,
                                modifier = Modifier.size(19.dp),
                            )
                        },
                        text = {
                            Text(
                                text = if (isPinned) "Unpin" else "Pin",
                                style = overflowTextStyle,
                                color = colors.inkPrimary,
                            )
                        },
                        contentPadding = overflowPadding,
                        onClick = {
                            menuExpanded = false
                            onTogglePin()
                        },
                    )
                    DropdownMenuItem(
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Archive,
                                contentDescription = null,
                                tint = colors.inkPrimary,
                                modifier = Modifier.size(19.dp),
                            )
                        },
                        text = {
                            Text(
                                text = if (isArchived) "Unarchive" else "Archive",
                                style = overflowTextStyle,
                                color = colors.inkPrimary,
                            )
                        },
                        contentPadding = overflowPadding,
                        onClick = {
                            menuExpanded = false
                            onToggleArchive()
                        },
                    )
                    DropdownMenuItem(
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Description,
                                contentDescription = null,
                                tint = colors.inkPrimary,
                                modifier = Modifier.size(19.dp),
                            )
                        },
                        text = { Text("Export Markdown", style = overflowTextStyle, color = colors.inkPrimary) },
                        contentPadding = overflowPadding,
                        onClick = {
                            menuExpanded = false
                            onExportMarkdown()
                        },
                    )
                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 4.dp),
                        thickness = spacing.hairlineWidth,
                        color = colors.hairline,
                    )
                    // Group 3: Lifecycle
                    DropdownMenuItem(
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = null,
                                tint = colors.inkSecondary,
                                modifier = Modifier.size(19.dp),
                            )
                        },
                        text = { Text("Close Session", style = overflowTextStyle, color = colors.inkSecondary) },
                        contentPadding = overflowPadding,
                        onClick = {
                            menuExpanded = false
                            onCloseSession()
                        },
                    )
                    DropdownMenuItem(
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = null,
                                tint = colors.signalCrimson,
                                modifier = Modifier.size(19.dp),
                            )
                        },
                        text = { Text("Delete", style = overflowTextStyle, color = colors.signalCrimson) },
                        contentPadding = overflowPadding,
                        onClick = {
                            menuExpanded = false
                            onRequestDelete()
                        },
                    )
                }
            }
        }

        // Ultra-subtle 1.5.dp hairline context window meter
        if (usage.size > 0L) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.5.dp)
                    .background(colors.stratumBase),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(contextFraction.coerceAtLeast(0.01f))
                        .fillMaxHeight()
                        .background(contextBarColor),
                )
            }
        }
    }
}

private fun formatCompactTokenCount(tokens: Long): String = when {
    tokens >= 1_000_000L -> {
        val m = tokens / 1_000_000.0
        if (tokens % 1_000_000L == 0L) "${tokens / 1_000_000L}M" else String.format(Locale.US, "%.1fM", m)
    }
    tokens >= 1_000L -> String.format(Locale.US, "%.1fk", tokens / 1_000.0)
    else -> tokens.toString()
}

@Composable
fun SwarmProgressStrip(
    workers: List<SwarmWorkerBadge>,
    onSelectWorker: (SwarmWorkerBadge) -> Unit,
    onOpenSwarmBoard: () -> Unit = {},
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing

    val noun = if (workers.size == 1) "agent" else "agents"

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.stratumBase)
            .padding(horizontal = spacing.lg, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.sm),
    ) {
        Box(
            modifier = Modifier
                .defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor)
                .clip(shapes.pill)
                .clickable(onClick = onOpenSwarmBoard)
                .padding(vertical = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .clip(shapes.pill)
                    .background(colors.signalCyanDim)
                    .padding(horizontal = 12.dp, vertical = 5.dp),
            ) {
                Text(
                    text = "${workers.size} $noun · Board",
                    style = type.labelSmallUi,
                    color = colors.signalCyan,
                )
            }
        }
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(spacing.xs),
            modifier = Modifier.weight(1f),
        ) {
            items(workers, key = { it.toolCallId }) { w ->
                val dotColor = when {
                    w.isActive -> colors.signalCyan
                    w.status == "error" || w.status == "failed" -> colors.signalCrimson
                    else -> colors.signalEmerald
                }
                Box(
                    modifier = Modifier
                        .defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor)
                        .clip(shapes.pill)
                        .clickable { onSelectWorker(w) }
                        .padding(vertical = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(
                        modifier = Modifier
                            .defaultMinSize(minHeight = 36.dp)
                            .clip(shapes.pill)
                            .background(colors.stratumRaised)
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(dotColor),
                        )
                        Text(w.label, style = type.labelSmallUi, color = colors.inkPrimary)
                    }
                }
            }
        }
    }
}

// ── Chat Messages, Thinking Pills & Tool Activity Cards ────────────────────

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun UserTurnStratum(
    item: LedgerItem.UserTurn,
    onQuote: (String) -> Unit = {},
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 52.dp, end = spacing.lg),
        horizontalArrangement = Arrangement.End,
    ) {
        Column(
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 520.dp)
                    .clip(shapes.userBubble)
                    .background(colors.stratumUser)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(spacing.sm),
            ) {
                SelectionContainer {
                    Text(
                        text = item.text,
                        style = type.bodyProse,
                        color = colors.inkPrimary,
                    )
                }
                if (item.attachmentLabels.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(spacing.xs),
                        verticalArrangement = Arrangement.spacedBy(spacing.xs),
                    ) {
                        item.attachmentLabels.forEach { label ->
                            Row(
                                modifier = Modifier
                                    .clip(shapes.pill)
                                    .background(colors.stratumRaised)
                                    .padding(horizontal = 10.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.AttachFile,
                                    contentDescription = null,
                                    tint = colors.inkSecondary,
                                    modifier = Modifier.size(13.dp),
                                )
                                Text(
                                    text = label,
                                    style = type.labelSmallUi,
                                    color = colors.inkSecondary,
                                )
                            }
                        }
                    }
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.xs),
                modifier = Modifier.padding(end = 4.dp),
            ) {
                if (item.text.isNotBlank()) {
                    Row(
                        modifier = Modifier
                            .defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor)
                            .clip(shapes.pill)
                            .clickable { onQuote(item.text) }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FormatQuote,
                            contentDescription = "Quote message",
                            tint = colors.inkMuted,
                            modifier = Modifier.size(14.dp),
                        )
                        Text("Quote", style = type.labelSmallUi, color = colors.inkMuted)
                    }
                }
                if (item.ts.isNotBlank()) {
                    Text(
                        text = compactTimestamp(item.ts),
                        style = type.monoMicro,
                        color = colors.inkMuted,
                    )
                }
            }
        }
    }
}

@Composable
fun AgentProseStratum(
    item: LedgerItem.AgentProse,
    onQuote: (String) -> Unit = {},
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing
    val clipboard = LocalClipboard.current
    val coroutineScope = rememberCoroutineScope()
    var copiedRecently by remember(item.id) { mutableStateOf(false) }

    LaunchedEffect(copiedRecently) {
        if (copiedRecently) {
            delay(1800L)
            copiedRecently = false
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalArrangement = Arrangement.spacedBy(spacing.xs),
    ) {
        MarkdownStratumContent(markdown = item.text)

        if (item.isStreaming) {
            Row(
                modifier = Modifier.padding(horizontal = spacing.proseHorizontalMargin),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ExpressiveLoadingSpinner(
                    color = colors.signalCyan,
                    size = 14.dp,
                )
                Text(
                    text = "Responding...",
                    style = type.labelSmallUi,
                    color = colors.inkMuted,
                )
            }
        } else if (item.text.isNotBlank()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = spacing.proseHorizontalMargin),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.xs),
            ) {
                Row(
                    modifier = Modifier
                        .defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor)
                        .clip(shapes.pill)
                        .clickable {
                            coroutineScope.launch {
                                clipboard.setClipEntry(
                                    ClipData.newPlainText("Response", item.text).toClipEntry(),
                                )
                                copiedRecently = true
                            }
                        }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = if (copiedRecently) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                        contentDescription = "Copy response",
                        tint = if (copiedRecently) colors.signalEmerald else colors.inkMuted,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = if (copiedRecently) "Copied" else "Copy",
                        style = type.labelSmallUi,
                        color = if (copiedRecently) colors.signalEmerald else colors.inkMuted,
                    )
                }
                Row(
                    modifier = Modifier
                        .defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor)
                        .clip(shapes.pill)
                        .clickable { onQuote(item.text) }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.FormatQuote,
                        contentDescription = "Quote response",
                        tint = colors.inkMuted,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = "Quote",
                        style = type.labelSmallUi,
                        color = colors.inkMuted,
                    )
                }
                if (item.ts.isNotBlank()) {
                    Text(
                        text = compactTimestamp(item.ts),
                        style = type.monoMicro,
                        color = colors.inkMuted,
                    )
                }
            }
        }
    }
}

@Immutable
data class TurnDiffSummary(
    val fileCount: Int,
    val additions: Int,
    val deletions: Int,
)

/**
 * Prefers live Git changes when available; otherwise aggregates deduplicated parsed diffs
 * from tool calls emitted after the latest user prompt.
 */
fun computeTurnDiffSummary(
    ledger: List<LedgerItem>,
    gitChanges: GitChangesResponseDto?,
): TurnDiffSummary? {
    if (gitChanges?.isGitRepo == true && gitChanges.files.isNotEmpty()) {
        return TurnDiffSummary(
            fileCount = gitChanges.files.size,
            additions = gitChanges.files.sumOf { it.additions },
            deletions = gitChanges.files.sumOf { it.deletions },
        )
    }

    val startIdx = (ledger.indexOfLast { it is LedgerItem.UserTurn } + 1).coerceAtLeast(0)
    val byFile = LinkedHashMap<String, Pair<Int, Int>>()
    for (i in startIdx until ledger.size) {
        val block = ledger[i] as? LedgerItem.ToolCallBlock ?: continue
        val diff = block.parsedDiff ?: continue
        val key = diff.filePath?.takeIf { it.isNotBlank() } ?: block.title
        val prev = byFile[key]
        if (prev == null) {
            byFile[key] = diff.addedCount to diff.removedCount
        } else {
            byFile[key] = (prev.first + diff.addedCount) to (prev.second + diff.removedCount)
        }
    }
    if (byFile.isEmpty()) return null
    return TurnDiffSummary(
        fileCount = byFile.size,
        additions = byFile.values.sumOf { it.first },
        deletions = byFile.values.sumOf { it.second },
    )
}

@Composable
fun TurnFilesChangedCard(
    summary: TurnDiffSummary,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing
    val noun = if (summary.fileCount == 1) "file" else "files"

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = spacing.proseHorizontalMargin)
            .clip(shapes.cardExpressive)
            .background(colors.stratumBase)
            .border(spacing.hairlineWidth, colors.hairline, shapes.cardExpressive)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = spacing.lg, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.md),
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(shapes.iconBox)
                .background(colors.stratumRaised),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.Code,
                contentDescription = null,
                tint = colors.inkPrimary,
                modifier = Modifier.size(20.dp),
            )
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = "${summary.fileCount} $noun changed",
                style = type.titleBar,
                color = colors.inkPrimary,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
                Text(
                    text = "+${summary.additions}",
                    style = type.monoMicro,
                    color = colors.diffAddInk,
                )
                Text(
                    text = "-${summary.deletions}",
                    style = type.monoMicro,
                    color = colors.diffDelInk,
                )
            }
        }
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = "Review changed files",
            tint = colors.inkMuted,
            modifier = Modifier.size(20.dp),
        )
    }
}

@Composable
fun ThoughtStratum(
    item: LedgerItem.ThoughtBlock,
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing
    val elapsedSec = rememberStreamingElapsedSeconds(item.id, item.ts, item.isStreaming)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = spacing.proseHorizontalMargin)
            .clip(shapes.cardRow)
            .background(colors.stratumBase)
            .animateContentSize(MaterialTheme.motionScheme.defaultSpatialSpec()),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = spacing.touchFloor)
                .clickable(onClick = onToggle)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                modifier = Modifier.weight(1f),
            ) {
                if (item.isStreaming) {
                    ExpressiveLoadingSpinner(
                        color = colors.signalViolet,
                        size = 14.dp,
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = colors.inkSecondary,
                        modifier = Modifier.size(16.dp),
                    )
                }
                Text(
                    text = if (item.isStreaming) {
                        if (elapsedSec > 0L) "Thinking... ${formatElapsedShort(elapsedSec)}" else "Thinking..."
                    } else {
                        "Thought process · ${item.lineCount} lines"
                    },
                    style = type.labelUi,
                    color = colors.inkSecondary,
                )
            }
            Icon(
                imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = if (expanded) "Collapse thought" else "Expand thought",
                tint = colors.inkMuted,
                modifier = Modifier.size(20.dp),
            )
        }

        if (expanded) {
            HorizontalDivider(thickness = spacing.hairlineWidth, color = colors.hairline)
            SelectionContainer {
                Text(
                    text = item.text,
                    style = type.monoCode,
                    color = colors.inkSecondary,
                    modifier = Modifier.padding(14.dp),
                )
            }
        } else if (item.isStreaming && item.text.isNotBlank()) {
            val tailPreview = item.text.trimEnd().lines().takeLast(2).joinToString("\n")
            Text(
                text = tailPreview,
                style = type.bodyCompact,
                color = colors.inkMuted,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 12.dp),
            )
        }
    }
}

@Composable
fun ToolGutterStratum(
    item: LedgerItem.ToolCallBlock,
    expanded: Boolean,
    diffMode: DiffDisplayMode,
    onToggleExpanded: () -> Unit,
    onSelectDiffMode: (DiffDisplayMode) -> Unit,
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing

    val lowerStatus = item.status.lowercase()
    val isRunning = lowerStatus == "pending" || lowerStatus == "in_progress" || lowerStatus == "running"
    val isError = lowerStatus == "error" || lowerStatus == "failed" || lowerStatus == "rejected" || lowerStatus == "cancelled"
    val elapsedSec = rememberStreamingElapsedSeconds(item.id, item.ts, isRunning)

    val (kindIcon, kindLabel) = toolKindPresentation(item.normalizedKindBadge)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = spacing.proseHorizontalMargin)
            .clip(shapes.cardRow)
            .background(colors.stratumBase)
            .animateContentSize(MaterialTheme.motionScheme.defaultSpatialSpec()),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = spacing.touchFloor)
                .clickable(onClick = onToggleExpanded)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.sm),
        ) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(shapes.iconBox)
                    .background(colors.stratumRaised),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = kindIcon,
                    contentDescription = kindLabel,
                    tint = colors.inkSecondary,
                    modifier = Modifier.size(16.dp),
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.title,
                    style = type.bodyCompact,
                    color = colors.inkPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = if (isRunning && elapsedSec > 0L) {
                        "$kindLabel · ${formatElapsedShort(elapsedSec)}"
                    } else {
                        kindLabel
                    },
                    style = type.labelSmallUi,
                    color = colors.inkMuted,
                )
            }

            if (item.autoReview != null) {
                val arBg = if (item.autoReview.escalated) colors.signalAmberDim else colors.signalCyanDim
                val arFg = if (item.autoReview.escalated) colors.signalAmber else colors.signalCyan
                Box(
                    modifier = Modifier
                        .clip(shapes.pill)
                        .background(arBg)
                        .border(spacing.hairlineWidth, arFg.copy(alpha = 0.45f), shapes.pill)
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = item.autoReview.badge,
                        style = type.monoMicro,
                        color = arFg,
                    )
                }
            }

            if (item.parsedDiff != null) {
                Row(
                    modifier = Modifier
                        .clip(shapes.pill)
                        .background(colors.stratumRaised)
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = "+${item.parsedDiff.addedCount}",
                        style = type.monoMicro,
                        color = colors.diffAddInk,
                    )
                    Text(
                        text = "-${item.parsedDiff.removedCount}",
                        style = type.monoMicro,
                        color = colors.diffDelInk,
                    )
                }
            }

            when {
                isRunning -> ExpressiveLoadingSpinner(
                    color = colors.signalCyan,
                    size = 16.dp,
                )
                isError -> Icon(
                    imageVector = Icons.Rounded.ErrorOutline,
                    contentDescription = "Failed",
                    tint = colors.signalCrimson,
                    modifier = Modifier.size(16.dp),
                )
                else -> Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = "Completed",
                    tint = colors.signalEmerald,
                    modifier = Modifier.size(16.dp),
                )
            }

            Icon(
                imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = if (expanded) "Collapse tool details" else "Expand tool details",
                tint = colors.inkMuted,
                modifier = Modifier.size(20.dp),
            )
        }

        if (expanded) {
            HorizontalDivider(thickness = spacing.hairlineWidth, color = colors.hairline)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.stratumWell)
                    .padding(spacing.md),
                verticalArrangement = Arrangement.spacedBy(spacing.md),
            ) {
                if (item.rawInputSummary.isNotBlank()) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Input", style = type.labelSmallUi, color = colors.inkMuted)
                        SelectionContainer {
                            Text(
                                text = item.rawInputSummary,
                                style = type.monoCode,
                                color = colors.inkPrimary,
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                            )
                        }
                    }
                }

                if (item.parsedDiff != null) {
                    DiffPanel(
                        diff = item.parsedDiff,
                        mode = diffMode,
                        onSelectMode = onSelectDiffMode,
                    )
                }

                if (item.rawOutputSummary.isNotBlank()) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Output", style = type.labelSmallUi, color = colors.inkMuted)
                        SelectionContainer {
                            Text(
                                text = item.rawOutputSummary,
                                style = type.monoCode,
                                color = colors.inkSecondary,
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun toolKindPresentation(badge: String): Pair<ImageVector, String> = when (badge) {
    "EXECUTE" -> Icons.Rounded.Terminal to "Run command"
    "EDIT" -> Icons.Rounded.Edit to "Edit file"
    "READ" -> Icons.Rounded.Description to "Read file"
    "SEARCH" -> Icons.Rounded.Search to "Search"
    else -> Icons.Rounded.Build to badge.lowercase().replaceFirstChar { it.titlecase() }
}

@Composable
fun DiffPanel(
    diff: ParsedDiff,
    mode: DiffDisplayMode,
    onSelectMode: (DiffDisplayMode) -> Unit,
    showModeToggle: Boolean = true,
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing
    val diffScrollState = rememberScrollState()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shapes.compactRow)
            .background(colors.stratumWell),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.stratumBase)
                .padding(horizontal = spacing.md, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = diff.filePath ?: "Diff",
                style = type.monoMicro,
                color = colors.inkSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )

            if (showModeToggle) {
                Row(
                    modifier = Modifier
                        .clip(shapes.pill)
                        .background(colors.stratumRaised)
                        .padding(2.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    DiffDisplayMode.entries.forEach { m ->
                        val selected = m == mode
                        Box(
                            modifier = Modifier
                                .defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor)
                                .clip(shapes.pill)
                                .clickable { onSelectMode(m) }
                                .padding(vertical = 6.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 36.dp)
                                    .clip(shapes.pill)
                                    .background(if (selected) colors.signalCyanDim else colors.stratumRaised)
                                    .padding(horizontal = spacing.sm),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = if (m == DiffDisplayMode.UNIFIED) "Unified" else "Word",
                                    style = type.labelSmallUi,
                                    color = if (selected) colors.signalCyan else colors.inkSecondary,
                                )
                            }
                        }
                    }
                }
            }
        }

        HorizontalDivider(thickness = spacing.hairlineWidth, color = colors.hairline)

        Box(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(diffScrollState),
            ) {
                diff.hunks.forEach { hunk ->
                    hunk.lines.forEach { line ->
                        val rowBg = when (line.kind) {
                            DiffLineKind.HUNK_HEADER -> colors.diffHunkBg
                            DiffLineKind.ADDED -> colors.diffAddBg
                            DiffLineKind.REMOVED -> colors.diffDelBg
                            DiffLineKind.CONTEXT -> colors.stratumWell
                        }
                        val rowInk = when (line.kind) {
                            DiffLineKind.HUNK_HEADER -> colors.signalCyan
                            DiffLineKind.ADDED -> colors.diffAddInk
                            DiffLineKind.REMOVED -> colors.diffDelInk
                            DiffLineKind.CONTEXT -> colors.inkSecondary
                        }
                        val prefix = when (line.kind) {
                            DiffLineKind.HUNK_HEADER -> ""
                            DiffLineKind.ADDED -> "+"
                            DiffLineKind.REMOVED -> "-"
                            DiffLineKind.CONTEXT -> " "
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(rowBg)
                                .padding(horizontal = spacing.sm, vertical = 2.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            if (line.kind != DiffLineKind.HUNK_HEADER) {
                                Text(
                                    text = String.format(
                                        Locale.US,
                                        "%4s %4s ",
                                        line.oldLineNumber?.toString() ?: "",
                                        line.newLineNumber?.toString() ?: "",
                                    ),
                                    style = type.monoMicro,
                                    color = colors.inkMuted,
                                )
                            }

                            val styledLine = if (mode == DiffDisplayMode.WORD && line.wordSpans != null) {
                                buildAnnotatedString {
                                    append(prefix)
                                    line.wordSpans.forEach { span ->
                                        when (span) {
                                            is WordDiffSpan.Unchanged -> append(span.text)
                                            is WordDiffSpan.Added -> withStyle(
                                                SpanStyle(background = colors.diffAddWordBg, color = colors.diffAddInk),
                                            ) {
                                                append(span.text)
                                            }
                                            is WordDiffSpan.Removed -> withStyle(
                                                SpanStyle(background = colors.diffDelWordBg, color = colors.diffDelInk),
                                            ) {
                                                append(span.text)
                                            }
                                        }
                                    }
                                }
                            } else {
                                buildAnnotatedString {
                                    append(prefix)
                                    append(line.text)
                                }
                            }

                            Text(
                                text = styledLine,
                                style = type.monoCode,
                                color = rowInk,
                            )
                        }
                    }
                }
            }
            if (diffScrollState.canScrollForward) {
                Box(
                    modifier = Modifier.matchParentSize(),
                    contentAlignment = Alignment.CenterEnd,
                ) {
                    Box(
                        modifier = Modifier
                            .width(24.dp)
                            .fillMaxHeight()
                            .background(
                                Brush.horizontalGradient(
                                    colors = listOf(
                                        colors.stratumWell.copy(alpha = 0f),
                                        colors.stratumWell,
                                    ),
                                ),
                            ),
                    )
                }
            }
        }
    }
}

@Composable
fun SystemNoticeStratum(item: LedgerItem.SystemNotice) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing

    val accent = if (item.isError) colors.signalCrimson else colors.signalViolet
    val bg = if (item.isError) colors.signalCrimsonDim else colors.stratumBase

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = spacing.xl),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier
                .clip(shapes.pill)
                .background(bg)
                .border(spacing.hairlineWidth, if (item.isError) colors.signalCrimson else colors.hairline, shapes.pill)
                .padding(horizontal = 14.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(spacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(item.label, style = type.labelSmallUi, color = accent)
            Text(item.message, style = type.bodyCompact, color = colors.inkPrimary)
        }
    }
}

// ── Docked Permission & Question Cards ─────────────────────────────────────

@Composable
fun DockedPermissionGateBar(
    permission: PendingPermissionDto,
    onResolve: (decision: String, optionId: String?) -> Unit,
    workspaceName: String? = null,
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing

    var expandedPreview by remember(permission.requestId) { mutableStateOf(false) }

    val toolKind = (permission.toolCall["kind"] as? JsonPrimitive)?.contentOrNull ?: "tool"
    val rawInputObj = (permission.toolCall["rawInput"] ?: permission.toolCall["raw_input"])
        as? kotlinx.serialization.json.JsonObject
    val previewText = rawInputObj?.let { ConsoleStreamReducer.formatJsonCompact(it) }
        ?.ifBlank { null }
        ?: ConsoleStreamReducer.formatJsonCompact(permission.toolCall)

    val allowOnceOpt = permission.options.firstOrNull { it.kind == "allow_once" }
    val allowAlwaysOpt = permission.options.firstOrNull { it.kind == "allow_always" }
    val rejectOpt = permission.options.firstOrNull { it.kind == "reject_once" || it.kind == "reject_always" }
    val autoReviewInfo = remember(permission.autoReview) { parseAutoReview(permission.autoReview) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = spacing.md, vertical = spacing.xs)
            .clip(shapes.cardExpressive)
            .background(colors.stratumRaised)
            .border(spacing.hairlineWidth, colors.hairline, shapes.cardExpressive)
            .padding(spacing.lg),
        verticalArrangement = Arrangement.spacedBy(spacing.sm),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.sm),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Shield,
                    contentDescription = null,
                    tint = colors.signalAmber,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = "Approval needed",
                    style = type.titleBar,
                    color = colors.inkPrimary,
                )
                Box(
                    modifier = Modifier
                        .clip(shapes.pill)
                        .background(colors.signalAmberDim)
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = toolKind.replaceFirstChar { it.titlecase() },
                        style = type.labelSmallUi,
                        color = colors.signalAmber,
                    )
                }
                if (autoReviewInfo != null) {
                    Box(
                        modifier = Modifier
                            .clip(shapes.pill)
                            .background(colors.signalAmberDim)
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = autoReviewInfo.badge,
                            style = type.labelSmallUi,
                            color = colors.signalAmber,
                        )
                    }
                }
            }
            TextButton(
                onClick = { expandedPreview = !expandedPreview },
                modifier = Modifier.defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor),
            ) {
                Text(
                    text = if (expandedPreview) "Less" else "Details",
                    style = type.labelSmallUi,
                    color = colors.inkSecondary,
                )
            }
        }

        if (autoReviewInfo?.detail != null) {
            Text(
                text = "Auto Review: ${autoReviewInfo.detail}",
                style = type.labelSmallUi,
                color = colors.inkSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = if (expandedPreview) 180.dp else 104.dp)
                .clip(shapes.compactRow)
                .background(colors.stratumWell)
                .verticalScroll(rememberScrollState())
                .padding(spacing.md),
        ) {
            Text(
                text = previewText.ifBlank { "Antigravity wants to run a tool that requires your approval." },
                style = type.monoCode,
                color = colors.inkPrimary,
                maxLines = if (expandedPreview) Int.MAX_VALUE else 4,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
            if (allowAlwaysOpt != null || permission.options.isEmpty()) {
                Button(
                    onClick = { onResolve("allow_rule", allowAlwaysOpt?.optionId) },
                    shape = shapes.pill,
                    elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.signalCyanDim,
                        contentColor = colors.signalCyan,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor),
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Always allow in project", style = type.labelUi)
                        Text(
                            text = if (!workspaceName.isNullOrBlank()) {
                                "Scoped to $workspaceName"
                            } else {
                                "Scoped to current project"
                            },
                            style = type.monoMicro,
                            color = colors.inkSecondary,
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(spacing.sm),
            ) {
                Button(
                    onClick = { onResolve("deny", rejectOpt?.optionId) },
                    shape = shapes.pill,
                    elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.signalCrimsonDim,
                        contentColor = colors.signalCrimson,
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor),
                ) {
                    Text("Deny", style = type.labelUi)
                }

                Button(
                    onClick = { onResolve("allow_once", allowOnceOpt?.optionId) },
                    shape = shapes.pill,
                    elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.signalAmber,
                        contentColor = colors.inkInverse,
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor),
                ) {
                    Text(
                        text = allowOnceOpt?.name?.ifBlank { "Allow once" } ?: "Allow once",
                        style = type.labelUi,
                    )
                }
            }
        }
    }
}

@Composable
fun DockedQuestionBrokerBar(
    question: PendingQuestionDto,
    draftAnswers: Map<String, String>,
    onUpdateAnswer: (propKey: String, value: String) -> Unit,
    onResolve: (action: String) -> Unit,
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing

    val fields = remember(question.requestedSchema) {
        QuestionSchemaParser.parseFields(question.requestedSchema)
    }
    val canSubmit = QuestionSchemaParser.areRequiredAnswersSatisfied(fields, draftAnswers)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = spacing.md, vertical = spacing.xs)
            .heightIn(max = 360.dp)
            .clip(shapes.cardExpressive)
            .background(colors.stratumRaised)
            .border(spacing.hairlineWidth, colors.hairline, shapes.cardExpressive)
            .verticalScroll(rememberScrollState())
            .padding(spacing.lg),
        verticalArrangement = Arrangement.spacedBy(spacing.md),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.sm),
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.HelpOutline,
                contentDescription = null,
                tint = colors.signalCyan,
                modifier = Modifier.size(18.dp),
            )
            Text("Question from Antigravity", style = type.titleBar, color = colors.inkPrimary)
        }

        if (question.message.isNotBlank()) {
            Text(question.message, style = type.bodyProse, color = colors.inkPrimary)
        }

        fields.forEach { field ->
            Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
                Text(
                    text = buildString {
                        append(field.title)
                        if (field.required) append(" *")
                    },
                    style = type.labelUi,
                    color = colors.inkSecondary,
                )
                if (!field.description.isNullOrBlank()) {
                    Text(field.description.orEmpty(), style = type.bodyCompact, color = colors.inkMuted)
                }

                when (field) {
                    is QuestionFieldSpec.EnumSelect -> {
                        val selectedVal = draftAnswers[field.key]
                        field.options.forEach { (rawVal, displayLabel) ->
                            val active = selectedVal == rawVal
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = spacing.touchFloor)
                                    .clip(shapes.compactRow)
                                    .background(if (active) colors.signalCyanDim else colors.stratumBase)
                                    .clickable {
                                        val nextVal = if (active && !field.required) "" else rawVal
                                        onUpdateAnswer(field.key, nextVal)
                                    }
                                    .padding(horizontal = spacing.md, vertical = spacing.xs),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                            ) {
                                Icon(
                                    imageVector = if (active) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                                    contentDescription = null,
                                    tint = if (active) colors.signalCyan else colors.inkMuted,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = displayLabel,
                                    style = type.bodyCompact,
                                    color = if (active) colors.signalCyan else colors.inkPrimary,
                                )
                            }
                        }
                    }

                    is QuestionFieldSpec.MultiEnumSelect -> {
                        val selectedSet = QuestionSchemaParser.decodeMultiSelectDraft(draftAnswers[field.key]).toSet()
                        field.options.forEach { (rawVal, displayLabel) ->
                            val active = rawVal in selectedSet
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = spacing.touchFloor)
                                    .clip(shapes.compactRow)
                                    .background(if (active) colors.signalCyanDim else colors.stratumBase)
                                    .clickable {
                                        val nextEncoded = QuestionSchemaParser.toggleMultiSelectOption(
                                            raw = draftAnswers[field.key],
                                            optionValue = rawVal,
                                            orderedOptions = field.options,
                                        )
                                        onUpdateAnswer(field.key, nextEncoded)
                                    }
                                    .padding(horizontal = spacing.md, vertical = spacing.xs),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                            ) {
                                Icon(
                                    imageVector = if (active) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                                    contentDescription = null,
                                    tint = if (active) colors.signalCyan else colors.inkMuted,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = displayLabel,
                                    style = type.bodyCompact,
                                    color = if (active) colors.signalCyan else colors.inkPrimary,
                                )
                            }
                        }
                    }

                    is QuestionFieldSpec.TextField -> {
                        OutlinedTextField(
                            value = draftAnswers[field.key].orEmpty(),
                            onValueChange = { onUpdateAnswer(field.key, it) },
                            singleLine = true,
                            textStyle = type.bodyProse,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = if (field.numericOnly) KeyboardType.Number else KeyboardType.Text,
                            ),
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

                    is QuestionFieldSpec.BooleanField -> {
                        val checked = draftAnswers[field.key]?.toBooleanStrictOrNull() ?: field.defaultValue
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = spacing.touchFloor)
                                .clip(shapes.sm)
                                .background(colors.stratumRaised)
                                .padding(horizontal = spacing.md),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(field.title, style = type.bodyCompact, color = colors.inkPrimary)
                            Switch(
                                checked = checked,
                                onCheckedChange = { onUpdateAnswer(field.key, it.toString()) },
                            )
                        }
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(spacing.sm),
        ) {
            Button(
                onClick = { onResolve("accept") },
                enabled = canSubmit,
                shape = shapes.pill,
                elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.signalCyan,
                    contentColor = colors.inkInverse,
                    disabledContainerColor = colors.stratumRaised,
                    disabledContentColor = colors.inkMuted,
                ),
                modifier = Modifier.defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor),
            ) {
                Text("Submit", style = type.labelUi)
            }

            Button(
                onClick = { onResolve("decline") },
                shape = shapes.pill,
                elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.stratumBase,
                    contentColor = colors.inkSecondary,
                ),
                modifier = Modifier.defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor),
            ) {
                Text("Decline", style = type.labelUi)
            }

            TextButton(
                onClick = { onResolve("cancel") },
                modifier = Modifier.defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor),
            ) {
                Text("Cancel", style = type.labelUi, color = colors.signalCrimson)
            }
        }
    }
}

// ── Queued Follow-Up Tray (Send Now Preserves Composer Draft!) ──────────────

@Composable
fun QueuedFollowupTray(
    items: List<QueueItemDto>,
    queuePaused: Boolean,
    editingItemId: String?,
    editingText: String,
    onResumeQueue: () -> Unit,
    onStartEdit: (QueueItemDto) -> Unit,
    onUpdateEditText: (String) -> Unit,
    onSaveEdit: () -> Unit,
    onCancelEdit: () -> Unit,
    onDelete: (String) -> Unit,
    onSendNow: (String) -> Unit,
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = spacing.md, vertical = spacing.xs)
            .clip(shapes.md)
            .background(colors.stratumBase)
            .border(spacing.hairlineWidth, colors.hairline, shapes.md),
    ) {
        if (queuePaused) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.signalAmberDim)
                    .padding(horizontal = spacing.md, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Queue paused after stop or error",
                    style = type.labelSmallUi,
                    color = colors.signalAmber,
                )
                if (items.isNotEmpty()) {
                    TextButton(
                        onClick = onResumeQueue,
                        modifier = Modifier.defaultMinSize(
                            minWidth = spacing.touchFloor,
                            minHeight = spacing.touchFloor,
                        ),
                    ) {
                        Text("Resume", style = type.labelUi, color = colors.signalAmber)
                    }
                }
            }
            HorizontalDivider(thickness = spacing.hairlineWidth, color = colors.hairline)
        } else if (items.isNotEmpty()) {
            Text(
                text = "Up next · ${items.size} queued",
                style = type.labelSmallUi,
                color = colors.inkMuted,
                modifier = Modifier.padding(start = spacing.md, top = spacing.sm, bottom = 2.dp),
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 180.dp)
                .verticalScroll(rememberScrollState()),
        ) {
        items.sortedBy { it.position }.forEachIndexed { idx, item ->
            if (editingItemId == item.itemId) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(spacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(spacing.xs),
                ) {
                    OutlinedTextField(
                        value = editingText,
                        onValueChange = onUpdateEditText,
                        singleLine = true,
                        textStyle = type.bodyCompact,
                        shape = shapes.sm,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = onSaveEdit,
                        modifier = Modifier.defaultMinSize(
                            minWidth = spacing.touchFloor,
                            minHeight = spacing.touchFloor,
                        ),
                    ) {
                        Text("Save", style = type.labelUi, color = colors.signalCyan)
                    }
                    TextButton(
                        onClick = onCancelEdit,
                        modifier = Modifier.defaultMinSize(
                            minWidth = spacing.touchFloor,
                            minHeight = spacing.touchFloor,
                        ),
                    ) {
                        Text("Cancel", style = type.labelUi, color = colors.inkMuted)
                    }
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = spacing.touchFloor)
                        .padding(start = spacing.md, end = spacing.xs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "${item.position + 1}.",
                        style = type.monoMicro,
                        color = colors.signalAmber,
                    )
                    Spacer(modifier = Modifier.width(spacing.sm))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = item.text,
                            style = type.bodyCompact,
                            color = colors.inkPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (item.attachmentIds.isNotEmpty()) {
                            Text(
                                text = "${item.attachmentIds.size} attachment(s)",
                                style = type.labelSmallUi,
                                color = colors.inkMuted,
                            )
                        }
                    }

                    IconButton(
                        onClick = { onStartEdit(item) },
                        modifier = Modifier.defaultMinSize(
                            minWidth = spacing.touchFloor,
                            minHeight = spacing.touchFloor,
                        ),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Edit,
                            contentDescription = "Edit queued prompt ${item.position + 1}",
                            tint = colors.inkSecondary,
                            modifier = Modifier.size(18.dp),
                        )
                    }

                    IconButton(
                        onClick = { onDelete(item.itemId) },
                        modifier = Modifier.defaultMinSize(
                            minWidth = spacing.touchFloor,
                            minHeight = spacing.touchFloor,
                        ),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = "Delete queued prompt ${item.position + 1}",
                            tint = colors.signalCrimson,
                            modifier = Modifier.size(18.dp),
                        )
                    }

                    TextButton(
                        onClick = { onSendNow(item.itemId) },
                        modifier = Modifier.defaultMinSize(
                            minWidth = spacing.touchFloor,
                            minHeight = spacing.touchFloor,
                        ),
                    ) {
                        Text("Send now", style = type.labelUi, color = colors.signalCyan)
                    }
                }
            }
            if (idx < items.lastIndex) {
                HorizontalDivider(thickness = spacing.hairlineWidth, color = colors.hairline)
            }
        }
        }
    }
}

// ── Unified Expressive Bottom Dock (Steps + Queue + Composer) ──────────────

@Composable
fun ThumbZoneComposerDock(
    draftText: String,
    draftCursorIndex: Int,
    isTurnActive: Boolean,
    isSubmitting: Boolean,
    attachments: List<DraftAttachmentRecord>,
    attachmentThumbnails: Map<String, ByteArray>,
    atFileCandidates: List<WorkspaceFileItemDto>,
    atMentionCandidates: List<AtMentionCandidate> = emptyList(),
    slashCommands: List<AvailableCommandDto>,
    isVoiceModeActive: Boolean = false,
    isDictating: Boolean = false,
    onDraftChange: (text: String, cursor: Int) -> Unit,
    onPickAttachment: () -> Unit,
    onRemoveAttachment: (String) -> Unit,
    onToggleSlashBar: () -> Unit,
    onSelectSlashCommand: (String) -> Unit,
    onSelectAtFile: (WorkspaceFileItemDto) -> Unit,
    onSelectAtMention: (AtMentionCandidate) -> Unit = {},
    onToggleDictation: () -> Unit = {},
    onToggleVoiceMode: () -> Unit = {},
    onOpenFullscreenComposer: (() -> Unit)? = null,
    onSubmit: () -> Unit,
    planSteps: List<PlanStepItem> = emptyList(),
    stepsExpanded: Boolean = false,
    onToggleStepsExpanded: () -> Unit = {},
    queuedFollowups: List<QueueItemDto> = emptyList(),
    queuePaused: Boolean = false,
    editingQueueItemId: String? = null,
    editingQueueText: String = "",
    onResumeQueue: () -> Unit = {},
    onStartEditQueueItem: (QueueItemDto) -> Unit = {},
    onUpdateEditQueueText: (String) -> Unit = {},
    onSaveEditQueueItem: () -> Unit = {},
    onCancelEditQueueItem: () -> Unit = {},
    onDeleteQueueItem: (String) -> Unit = {},
    onSendQueueItemNow: (String) -> Unit = {},
    onOpenCodeSearch: () -> Unit = {},
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing

    var fieldValue by remember {
        mutableStateOf(
            TextFieldValue(
                text = draftText,
                selection = TextRange(draftCursorIndex.coerceIn(0, draftText.length)),
            ),
        )
    }
    var plusMenuExpanded by remember { mutableStateOf(false) }

    LaunchedEffect(draftText, draftCursorIndex) {
        if (fieldValue.text != draftText) {
            fieldValue = TextFieldValue(
                text = draftText,
                selection = TextRange(draftCursorIndex.coerceIn(0, draftText.length)),
            )
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.chassisVoid)
            .imePadding(),
    ) {
        // 1. IME-Bounded @ Mention Autocomplete (Agents, Past Chats, and Workspace Files)
        val mergedMentions = remember(atMentionCandidates, atFileCandidates) {
            if (atMentionCandidates.isNotEmpty()) {
                atMentionCandidates
            } else {
                atFileCandidates.map { fileItem ->
                    AtMentionCandidate(
                        kind = AtMentionKind.FILE,
                        insertValue = fileItem.path,
                        title = "@${fileItem.path}",
                        subtitle = basenameOfPath(fileItem.root),
                    )
                }
            }
        }
        if (mergedMentions.isNotEmpty()) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = spacing.md, vertical = spacing.xs)
                    .heightIn(max = 190.dp)
                    .clip(shapes.cardRow)
                    .background(colors.stratumRaised)
                    .border(spacing.hairlineWidth, colors.hairline, shapes.cardRow),
            ) {
                items(mergedMentions, key = { "${it.kind}:${it.insertValue}:${it.subtitle}" }) { cand ->
                    val (badgeText, badgeColor, badgeBg) = when (cand.kind) {
                        AtMentionKind.AGENT -> Triple("AGENT", colors.signalViolet, colors.signalVioletDim)
                        AtMentionKind.CHAT -> Triple("CHAT", colors.signalAmber, colors.signalAmberDim)
                        AtMentionKind.FILE -> Triple("FILE", colors.signalCyan, colors.signalCyanDim)
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = spacing.touchFloor)
                            .clickable {
                                if (atMentionCandidates.isNotEmpty()) {
                                    onSelectAtMention(cand)
                                } else {
                                    atFileCandidates.firstOrNull { it.path == cand.insertValue }?.let(onSelectAtFile)
                                }
                            }
                            .padding(horizontal = spacing.md, vertical = spacing.xs),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(shapes.pill)
                                .background(badgeBg)
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        ) {
                            Text(badgeText, style = type.monoMicro, color = badgeColor)
                        }
                        Text(
                            text = cand.title,
                            style = type.monoCode,
                            color = colors.inkPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (cand.subtitle.isNotBlank()) {
                            Text(
                                text = cand.subtitle,
                                style = type.labelSmallUi,
                                color = colors.inkMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    HorizontalDivider(thickness = spacing.hairlineWidth, color = colors.hairline)
                }
            }
        }

        // 2. Vertical Scrolling Slash Commands List
        if (slashCommands.isNotEmpty()) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = spacing.md, vertical = spacing.xs)
                    .heightIn(max = 220.dp)
                    .clip(shapes.cardRow)
                    .background(colors.stratumRaised)
                    .border(spacing.hairlineWidth, colors.hairline, shapes.cardRow),
            ) {
                items(slashCommands, key = { it.name }) { cmd ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = spacing.touchFloor)
                            .clickable { onSelectSlashCommand(cmd.name) }
                            .padding(horizontal = spacing.md, vertical = spacing.sm),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = "/${cmd.name}",
                            style = type.monoCode,
                            color = colors.signalCyan,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (cmd.description.isNotBlank()) {
                            Text(
                                text = cmd.description,
                                style = type.labelSmallUi,
                                color = colors.inkSecondary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    HorizontalDivider(thickness = spacing.hairlineWidth, color = colors.hairline)
                }
            }
        }

        // 3. Magic-Byte Attachment Preview Strip
        if (attachments.isNotEmpty()) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = spacing.md, vertical = spacing.xs),
                horizontalArrangement = Arrangement.spacedBy(spacing.xs),
                modifier = Modifier.fillMaxWidth(),
            ) {
                items(attachments, key = { it.localId }) { att ->
                    AttachmentPreviewChip(
                        record = att,
                        thumbnailBytes = attachmentThumbnails[att.localId],
                        onRemove = { onRemoveAttachment(att.localId) },
                    )
                }
            }
        }

        // 4. Unified 28.dp Expressive Capsule (Steps Drawer + Queue Drawer + Composer Row)
        val hasReadyContent = draftText.isNotBlank() ||
            attachments.any { it.state == AttachmentUploadState.READY }
        val anyUploading = attachments.any { it.state == AttachmentUploadState.UPLOADING }
        val canSend = hasReadyContent && !anyUploading && !isSubmitting
        val showSendButton = hasReadyContent || isSubmitting

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = spacing.md, vertical = spacing.sm)
                .clip(shapes.dock)
                .background(colors.stratumBase)
                .border(
                    width = spacing.hairlineWidth,
                    color = if (isDictating) colors.signalCrimson else colors.hairline,
                    shape = shapes.dock,
                )
                .animateContentSize(MaterialTheme.motionScheme.defaultSpatialSpec()),
        ) {
            // 4a. Integrated Steps Drawer (stays visible when steps exist, e.g. "5/5 steps")
            if (planSteps.isNotEmpty()) {
                val doneCount = planSteps.count { it.status == "done" }
                val failedCount = planSteps.count { it.status == "failed" }
                val hasInProgress = planSteps.any { it.status == "in_progress" }
                val activeStep = planSteps.firstOrNull { it.status == "in_progress" }
                    ?: planSteps.firstOrNull { it.status == "pending" }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = spacing.touchFloor)
                        .clickable(role = Role.Button, onClick = onToggleStepsExpanded)
                        .padding(start = spacing.lg, end = spacing.md, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                        modifier = Modifier.weight(1f),
                    ) {
                        when {
                            hasInProgress -> ExpressiveLoadingSpinner(
                                color = colors.signalCyan,
                                size = 14.dp,
                            )
                            failedCount > 0 -> Icon(
                                imageVector = Icons.Rounded.ErrorOutline,
                                contentDescription = "Step failed",
                                tint = colors.signalCrimson,
                                modifier = Modifier.size(16.dp),
                            )
                            else -> Icon(
                                imageVector = Icons.Rounded.RadioButtonUnchecked,
                                contentDescription = null,
                                tint = colors.inkPrimary,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                        Text(
                            text = activeStep?.title ?: "$doneCount/${planSteps.size} steps",
                            style = type.labelUi,
                            color = colors.inkPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = "$doneCount/${planSteps.size}",
                            style = type.monoMicro,
                            color = colors.inkMuted,
                        )
                        Icon(
                            imageVector = if (stepsExpanded) Icons.Rounded.ExpandMore else Icons.Rounded.ExpandLess,
                            contentDescription = if (stepsExpanded) "Collapse step checklist" else "Expand step checklist",
                            tint = colors.inkMuted,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }

                if (stepsExpanded) {
                    HorizontalDivider(thickness = spacing.hairlineWidth, color = colors.hairline)
                    val maxVisible = 7
                    val activeIdx = planSteps.indexOfFirst { it.status == "in_progress" }.takeIf { it >= 0 }
                        ?: planSteps.indexOfFirst { it.status == "pending" }.takeIf { it >= 0 }
                        ?: (planSteps.size - 1)
                    val windowStart = if (planSteps.size <= maxVisible) {
                        0
                    } else {
                        (activeIdx - 2).coerceIn(0, planSteps.size - maxVisible)
                    }
                    val windowEnd = (windowStart + maxVisible).coerceAtMost(planSteps.size)

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = spacing.lg, vertical = spacing.sm),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (windowStart > 0) {
                            Text(
                                text = "⋮ $windowStart earlier",
                                style = type.labelSmallUi,
                                color = colors.inkMuted,
                            )
                        }
                        for (idx in windowStart until windowEnd) {
                            val step = planSteps[idx]
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                            ) {
                                when (step.status) {
                                    "done" -> Icon(
                                        imageVector = Icons.Rounded.CheckCircleOutline,
                                        contentDescription = "Done",
                                        tint = colors.inkSecondary,
                                        modifier = Modifier.size(15.dp),
                                    )
                                    "in_progress" -> ExpressiveLoadingSpinner(
                                        color = colors.signalCyan,
                                        size = 14.dp,
                                    )
                                    "failed" -> Icon(
                                        imageVector = Icons.Rounded.ErrorOutline,
                                        contentDescription = "Failed",
                                        tint = colors.signalCrimson,
                                        modifier = Modifier.size(15.dp),
                                    )
                                    "skipped" -> Icon(
                                        imageVector = Icons.Rounded.RemoveCircleOutline,
                                        contentDescription = "Skipped",
                                        tint = colors.inkMuted,
                                        modifier = Modifier.size(15.dp),
                                    )
                                    else -> Icon(
                                        imageVector = Icons.Rounded.RadioButtonUnchecked,
                                        contentDescription = "Pending",
                                        tint = colors.inkMuted,
                                        modifier = Modifier.size(15.dp),
                                    )
                                }
                                Text(
                                    text = step.title,
                                    style = type.bodyCompact,
                                    color = when (step.status) {
                                        "in_progress" -> colors.inkPrimary
                                        "failed" -> colors.signalCrimson
                                        "done", "skipped" -> colors.inkMuted
                                        else -> colors.inkSecondary
                                    },
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        val laterCount = planSteps.size - windowEnd
                        if (laterCount > 0) {
                            Text(
                                text = "⋮ $laterCount more",
                                style = type.labelSmallUi,
                                color = colors.inkMuted,
                            )
                        }
                    }
                }
                HorizontalDivider(thickness = spacing.hairlineWidth, color = colors.hairline)
            }

            // 4b. Integrated Queue Drawer (Send now preserves composer draft!)
            if (queuedFollowups.isNotEmpty() || queuePaused) {
                if (queuePaused) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(colors.signalAmberDim)
                            .padding(horizontal = spacing.lg, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "Queue paused after stop or error",
                            style = type.labelSmallUi,
                            color = colors.signalAmber,
                        )
                        if (queuedFollowups.isNotEmpty()) {
                            TextButton(
                                onClick = onResumeQueue,
                                modifier = Modifier.defaultMinSize(
                                    minWidth = spacing.touchFloor,
                                    minHeight = spacing.touchFloor,
                                ),
                            ) {
                                Text("Resume", style = type.labelUi, color = colors.signalAmber)
                            }
                        }
                    }
                } else {
                    Text(
                        text = "Up next · ${queuedFollowups.size} queued",
                        style = type.labelSmallUi,
                        color = colors.inkMuted,
                        modifier = Modifier.padding(start = spacing.lg, top = spacing.sm, bottom = 2.dp),
                    )
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 180.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    queuedFollowups.sortedBy { it.position }.forEachIndexed { idx, qItem ->
                        if (editingQueueItemId == qItem.itemId) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = spacing.md, vertical = spacing.xs),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(spacing.xs),
                            ) {
                                OutlinedTextField(
                                    value = editingQueueText,
                                    onValueChange = onUpdateEditQueueText,
                                    singleLine = true,
                                    textStyle = type.bodyCompact,
                                    shape = shapes.compactRow,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(
                                    onClick = onSaveEditQueueItem,
                                    modifier = Modifier.defaultMinSize(
                                        minWidth = spacing.touchFloor,
                                        minHeight = spacing.touchFloor,
                                    ),
                                ) {
                                    Text("Save", style = type.labelUi, color = colors.signalCyan)
                                }
                                TextButton(
                                    onClick = onCancelEditQueueItem,
                                    modifier = Modifier.defaultMinSize(
                                        minWidth = spacing.touchFloor,
                                        minHeight = spacing.touchFloor,
                                    ),
                                ) {
                                    Text("Cancel", style = type.labelUi, color = colors.inkMuted)
                                }
                            }
                        } else {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = spacing.touchFloor)
                                    .padding(start = spacing.lg, end = spacing.xs),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "${qItem.position + 1}.",
                                    style = type.monoMicro,
                                    color = colors.inkMuted,
                                )
                                Spacer(modifier = Modifier.width(spacing.sm))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = qItem.text,
                                        style = type.bodyCompact,
                                        color = colors.inkPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (qItem.attachmentIds.isNotEmpty()) {
                                        Text(
                                            text = "${qItem.attachmentIds.size} attachment(s)",
                                            style = type.labelSmallUi,
                                            color = colors.inkMuted,
                                        )
                                    }
                                }
                                IconButton(
                                    onClick = { onStartEditQueueItem(qItem) },
                                    modifier = Modifier.defaultMinSize(
                                        minWidth = spacing.touchFloor,
                                        minHeight = spacing.touchFloor,
                                    ),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Edit,
                                        contentDescription = "Edit queued prompt ${qItem.position + 1}",
                                        tint = colors.inkSecondary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                                IconButton(
                                    onClick = { onDeleteQueueItem(qItem.itemId) },
                                    modifier = Modifier.defaultMinSize(
                                        minWidth = spacing.touchFloor,
                                        minHeight = spacing.touchFloor,
                                    ),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.DeleteOutline,
                                        contentDescription = "Delete queued prompt ${qItem.position + 1}",
                                        tint = colors.signalCrimson,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                                TextButton(
                                    onClick = { onSendQueueItemNow(qItem.itemId) },
                                    modifier = Modifier.defaultMinSize(
                                        minWidth = spacing.touchFloor,
                                        minHeight = spacing.touchFloor,
                                    ),
                                ) {
                                    Text("Send now", style = type.labelUi, color = colors.signalCyan)
                                }
                            }
                        }
                        if (idx < queuedFollowups.lastIndex) {
                            HorizontalDivider(
                                thickness = spacing.hairlineWidth,
                                color = colors.hairline.copy(alpha = 0.6f),
                            )
                        }
                    }
                }
                HorizontalDivider(thickness = spacing.hairlineWidth, color = colors.hairline)
            }

            // 4c. Minimalist Composer Row: [+] [Steer or ask...] [Mic] [↑ Send/Queue]
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                Box {
                    IconButton(
                        onClick = { plusMenuExpanded = true },
                        modifier = Modifier.defaultMinSize(
                            minWidth = spacing.touchFloor,
                            minHeight = spacing.touchFloor,
                        ),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = "Add attachments or tools",
                            tint = colors.inkPrimary,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                    val menuTextStyle = type.bodyCompact.copy(fontSize = 15.sp, lineHeight = 20.sp)
                    val menuPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)
                    ExpressiveDropdownMenu(
                        expanded = plusMenuExpanded,
                        onDismissRequest = { plusMenuExpanded = false },
                        modifier = Modifier.widthIn(min = 216.dp),
                    ) {
                        DropdownMenuItem(
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.AttachFile,
                                    contentDescription = null,
                                    tint = colors.inkPrimary,
                                    modifier = Modifier.size(19.dp),
                                )
                            },
                            text = { Text("Attach file", style = menuTextStyle, color = colors.inkPrimary) },
                            contentPadding = menuPadding,
                            onClick = {
                                plusMenuExpanded = false
                                onPickAttachment()
                            },
                        )
                        DropdownMenuItem(
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.Terminal,
                                    contentDescription = null,
                                    tint = colors.inkPrimary,
                                    modifier = Modifier.size(19.dp),
                                )
                            },
                            text = { Text("Slash commands", style = menuTextStyle, color = colors.inkPrimary) },
                            contentPadding = menuPadding,
                            onClick = {
                                plusMenuExpanded = false
                                onToggleSlashBar()
                            },
                        )
                        DropdownMenuItem(
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.AlternateEmail,
                                    contentDescription = null,
                                    tint = colors.inkPrimary,
                                    modifier = Modifier.size(19.dp),
                                )
                            },
                            text = { Text("Mention (@)", style = menuTextStyle, color = colors.inkPrimary) },
                            contentPadding = menuPadding,
                            onClick = {
                                plusMenuExpanded = false
                                val cursor = fieldValue.selection.end.coerceIn(0, draftText.length)
                                val inserted = draftText.substring(0, cursor) + "@" + draftText.substring(cursor)
                                val nextCursor = cursor + 1
                                fieldValue = TextFieldValue(
                                    text = inserted,
                                    selection = TextRange(nextCursor),
                                )
                                onDraftChange(inserted, nextCursor)
                            },
                        )
                        DropdownMenuItem(
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.Search,
                                    contentDescription = null,
                                    tint = colors.inkPrimary,
                                    modifier = Modifier.size(19.dp),
                                )
                            },
                            text = { Text("Code search", style = menuTextStyle, color = colors.inkPrimary) },
                            contentPadding = menuPadding,
                            onClick = {
                                plusMenuExpanded = false
                                onOpenCodeSearch()
                            },
                        )
                        if (onOpenFullscreenComposer != null) {
                            DropdownMenuItem(
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Rounded.OpenInFull,
                                        contentDescription = null,
                                        tint = colors.inkPrimary,
                                        modifier = Modifier.size(19.dp),
                                    )
                                },
                                text = { Text("Fullscreen editor", style = menuTextStyle, color = colors.inkPrimary) },
                                contentPadding = menuPadding,
                                onClick = {
                                    plusMenuExpanded = false
                                    onOpenFullscreenComposer()
                                },
                            )
                        }
                        DropdownMenuItem(
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.GraphicEq,
                                    contentDescription = null,
                                    tint = if (isVoiceModeActive) colors.signalEmerald else colors.inkPrimary,
                                    modifier = Modifier.size(19.dp),
                                )
                            },
                            text = {
                                Text(
                                    text = if (isVoiceModeActive) "End voice call" else "Voice call",
                                    style = menuTextStyle,
                                    color = if (isVoiceModeActive) colors.signalEmerald else colors.inkPrimary,
                                )
                            },
                            contentPadding = menuPadding,
                            onClick = {
                                plusMenuExpanded = false
                                onToggleVoiceMode()
                            },
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = spacing.touchFloor)
                        .padding(horizontal = 4.dp, vertical = 12.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    BasicTextField(
                        value = fieldValue,
                        onValueChange = { next ->
                            fieldValue = next
                            onDraftChange(next.text, next.selection.end)
                        },
                        textStyle = type.bodyProse.copy(color = colors.inkPrimary),
                        cursorBrush = SolidColor(colors.signalCyan),
                        maxLines = 6,
                        modifier = Modifier.fillMaxWidth(),
                        decorationBox = { innerTextField ->
                            Box(
                                modifier = Modifier.fillMaxWidth(),
                                contentAlignment = Alignment.CenterStart,
                            ) {
                                if (fieldValue.text.isEmpty()) {
                                    Text(
                                        text = when {
                                            isDictating -> "Listening..."
                                            isTurnActive -> "Queue a follow-up..."
                                            else -> "Steer or ask"
                                        },
                                        style = type.bodyProse,
                                        color = if (isDictating) colors.signalCrimson else colors.inkMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                innerTextField()
                            }
                        },
                    )
                }

                ComposerActionCircle(
                    icon = Icons.Rounded.Mic,
                    contentDescription = if (isDictating) "Stop dictation" else "Dictate message",
                    tint = if (isDictating) colors.inkInverse else colors.inkSecondary,
                    containerColor = if (isDictating) colors.signalCrimson else colors.stratumBase,
                    onClick = onToggleDictation,
                )

                if (showSendButton) {
                    val buttonBg = when {
                        !canSend -> colors.stratumRaised
                        isTurnActive -> colors.signalAmber
                        else -> colors.signalCyan
                    }
                    val iconTint = if (canSend) colors.inkInverse else colors.inkSecondary

                    Box(
                        modifier = Modifier
                            .size(spacing.touchFloor)
                            .clip(CircleShape)
                            .clickable(enabled = canSend, onClick = onSubmit),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(buttonBg),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (isSubmitting) {
                                ExpressiveLoadingSpinner(
                                    color = colors.inkInverse,
                                    size = 18.dp,
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.ArrowUpward,
                                    contentDescription = if (isTurnActive) "Queue follow-up" else "Send message",
                                    tint = iconTint,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ComposerActionCircle(
    icon: ImageVector,
    contentDescription: String,
    tint: Color,
    containerColor: Color,
    onClick: () -> Unit,
) {
    val spacing = GravityWellTheme.spacing
    Box(
        modifier = Modifier
            .size(spacing.touchFloor)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(containerColor),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = tint,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun AttachmentPreviewChip(
    record: DraftAttachmentRecord,
    thumbnailBytes: ByteArray?,
    onRemove: () -> Unit,
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing

    val isFailed = record.state == AttachmentUploadState.FAILED
    val borderColor = when (record.state) {
        AttachmentUploadState.FAILED -> colors.signalCrimson
        AttachmentUploadState.UPLOADING -> colors.signalCyan
        AttachmentUploadState.READY -> colors.hairlineStrong
    }
    val bgColor = if (isFailed) colors.signalCrimsonDim else colors.stratumBase

    val decodedBitmap = remember(thumbnailBytes) {
        thumbnailBytes?.let { bytes ->
            runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() }.getOrNull()
        }
    }

    Row(
        modifier = Modifier
            .clip(shapes.sm)
            .background(bgColor)
            .border(spacing.hairlineWidth, borderColor, shapes.sm)
            .padding(start = spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.xs),
    ) {
        if (decodedBitmap != null) {
            Image(
                bitmap = decodedBitmap,
                contentDescription = record.filename,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(32.dp)
                    .clip(shapes.xs),
            )
        } else {
            Box(
                modifier = Modifier
                    .clip(shapes.xs)
                    .background(colors.stratumRaised)
                    .padding(horizontal = 6.dp, vertical = 3.dp),
            ) {
                Text(
                    text = mimeBadgeLabel(record.mimeType),
                    style = type.monoMicro,
                    color = if (isFailed) colors.signalCrimson else colors.signalCyan,
                )
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(
                text = record.filename,
                style = type.labelSmallUi,
                color = colors.inkPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            when (record.state) {
                AttachmentUploadState.UPLOADING -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(10.dp),
                            strokeWidth = 1.5.dp,
                            color = colors.signalCyan,
                        )
                        Text("Uploading", style = type.labelSmallUi, color = colors.signalCyan)
                    }
                }
                AttachmentUploadState.READY -> {
                    Text(
                        text = formatByteSize(record.sizeBytes),
                        style = type.monoMicro,
                        color = colors.signalEmerald,
                    )
                }
                AttachmentUploadState.FAILED -> {
                    val codeBadge = listOfNotNull(record.errorStatus?.toString(), record.errorCode)
                        .joinToString(" ")
                        .ifBlank { "Rejected" }
                    Text(
                        text = codeBadge,
                        style = type.monoMicro,
                        color = colors.signalCrimson,
                    )
                }
            }
        }

        IconButton(
            onClick = onRemove,
            modifier = Modifier.defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor),
        ) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = "Remove attachment ${record.filename}",
                tint = if (isFailed) colors.signalCrimson else colors.inkSecondary,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

private fun mimeBadgeLabel(mime: String): String = when {
    mime == "application/pdf" -> "PDF"
    mime.startsWith("image/") -> mime.removePrefix("image/").uppercase().take(4)
    mime.startsWith("text/") || mime.contains("json") -> "TEXT"
    else -> "FILE"
}

@Composable
fun LiveStepChecklistBar(
    steps: List<PlanStepItem>,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
) {
    if (steps.isEmpty()) return
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing

    val doneCount = steps.count { it.status == "done" }
    val failedCount = steps.count { it.status == "failed" }
    val skippedCount = steps.count { it.status == "skipped" }
    val activeStep = steps.firstOrNull { it.status == "in_progress" }
        ?: steps.firstOrNull { it.status == "pending" }

    val summarySuffix = buildList {
        if (failedCount > 0) add("$failedCount failed")
        if (skippedCount > 0) add("$skippedCount skipped")
    }.joinToString(" · ")

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = spacing.md, vertical = spacing.xs)
            .clip(shapes.md)
            .background(colors.stratumBase)
            .border(spacing.hairlineWidth, colors.hairlineStrong, shapes.md),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = spacing.touchFloor)
                .clickable(onClick = onToggleExpanded)
                .padding(horizontal = spacing.md, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                modifier = Modifier.weight(1f),
            ) {
                Box(
                    modifier = Modifier
                        .clip(shapes.pill)
                        .background(if (failedCount > 0) colors.signalCrimsonDim else colors.signalCyanDim)
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = "$doneCount/${steps.size} steps",
                        style = type.monoMicro,
                        color = if (failedCount > 0) colors.signalCrimson else colors.signalCyan,
                    )
                }
                Text(
                    text = activeStep?.title
                        ?: if (summarySuffix.isNotEmpty()) "Completed ($summarySuffix)" else "All steps completed",
                    style = type.bodyCompact,
                    color = colors.inkPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                imageVector = if (expanded) Icons.Rounded.ExpandMore else Icons.Rounded.ExpandLess,
                contentDescription = if (expanded) "Collapse step checklist" else "Expand step checklist",
                tint = colors.inkMuted,
                modifier = Modifier.size(18.dp),
            )
        }

        if (expanded) {
            HorizontalDivider(thickness = spacing.hairlineWidth, color = colors.hairline)
            val maxVisible = 7
            val activeIdx = steps.indexOfFirst { it.status == "in_progress" }.takeIf { it >= 0 }
                ?: steps.indexOfFirst { it.status == "pending" }.takeIf { it >= 0 }
                ?: (steps.size - 1)
            val windowStart = if (steps.size <= maxVisible) {
                0
            } else {
                (activeIdx - 2).coerceIn(0, steps.size - maxVisible)
            }
            val windowEnd = (windowStart + maxVisible).coerceAtMost(steps.size)
            val earlierCount = windowStart
            val laterCount = steps.size - windowEnd

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = spacing.md, vertical = spacing.sm),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (earlierCount > 0) {
                    Text(
                        text = "⋮ $earlierCount earlier",
                        style = type.labelSmallUi,
                        color = colors.inkMuted,
                    )
                }
                for (idx in windowStart until windowEnd) {
                    val step = steps[idx]
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                    ) {
                        when (step.status) {
                            "done" -> Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = "Done",
                                tint = colors.signalEmerald,
                                modifier = Modifier.size(15.dp),
                            )
                            "in_progress" -> CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp,
                                color = colors.signalCyan,
                            )
                            "failed" -> Icon(
                                imageVector = Icons.Rounded.ErrorOutline,
                                contentDescription = "Failed",
                                tint = colors.signalCrimson,
                                modifier = Modifier.size(15.dp),
                            )
                            "skipped" -> Icon(
                                imageVector = Icons.Rounded.RemoveCircleOutline,
                                contentDescription = "Skipped",
                                tint = colors.inkMuted,
                                modifier = Modifier.size(15.dp),
                            )
                            else -> Icon(
                                imageVector = Icons.Rounded.RadioButtonUnchecked,
                                contentDescription = "Pending",
                                tint = colors.inkMuted,
                                modifier = Modifier.size(15.dp),
                            )
                        }
                        Text(
                            text = step.title,
                            style = type.bodyCompact,
                            color = when (step.status) {
                                "in_progress" -> colors.inkPrimary
                                "failed" -> colors.signalCrimson
                                "done", "skipped" -> colors.inkMuted
                                else -> colors.inkSecondary
                            },
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (laterCount > 0) {
                    Text(
                        text = "⋮ $laterCount more",
                        style = type.labelSmallUi,
                        color = colors.inkMuted,
                    )
                }
            }
        }
    }
}

@Composable
private fun rememberStreamingElapsedSeconds(
    itemKey: String,
    startedTsIso: String,
    active: Boolean,
): Long {
    var elapsed by remember(itemKey) { mutableLongStateOf(0L) }
    LaunchedEffect(itemKey, active) {
        if (!active) return@LaunchedEffect
        val baseEpochMs = runCatching { Instant.parse(startedTsIso).toEpochMilli() }
            .getOrElse { System.currentTimeMillis() }
            .coerceAtMost(System.currentTimeMillis())
        while (true) {
            elapsed = ((System.currentTimeMillis() - baseEpochMs) / 1000L).coerceAtLeast(0L)
            delay(1000L)
        }
    }
    return elapsed
}

private fun formatElapsedShort(seconds: Long): String {
    val mins = seconds / 60L
    val rem = seconds % 60L
    return if (mins > 0L) "${mins}m ${rem}s" else "${rem}s"
}

internal fun formatTokenCompact(tokens: Long): String = when {
    tokens >= 1_000_000L -> String.format(Locale.US, "%.1fM", tokens / 1_000_000.0)
    tokens >= 1_000L -> String.format(Locale.US, "%.1fk", tokens / 1_000.0)
    else -> tokens.toString()
}

// ── Group 1 Ergonomics: Context Rescue Card, Prompt Stepper & Fullscreen Composer ──

@Composable
fun TurnStalledBanner(
    message: String,
    onCancelTurn: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = spacing.md, vertical = spacing.xs)
            .clip(shapes.cardRow)
            .background(colors.signalAmberDim)
            .padding(start = spacing.md, end = spacing.xs, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.sm),
    ) {
        Icon(
            imageVector = Icons.Rounded.WarningAmber,
            contentDescription = null,
            tint = colors.signalAmber,
            modifier = Modifier.size(16.dp),
        )
        Text(
            text = message,
            style = type.bodyCompact,
            color = colors.inkPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Box(
            modifier = Modifier
                .clip(shapes.pill)
                .background(colors.signalCrimson)
                .clickable(onClick = onCancelTurn)
                .padding(horizontal = 10.dp, vertical = 6.dp),
        ) {
            Text(
                text = "Cancel",
                style = type.monoMicro,
                color = colors.inkInverse,
            )
        }
        IconButton(
            onClick = onDismiss,
            modifier = Modifier.size(34.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = "Dismiss stall alert",
                tint = colors.inkSecondary,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

@Composable
fun ContextRescueCard(
    rescue: ContextRescueState,
    onCompactNow: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing
    val accent = if (rescue.isCritical) colors.signalCrimson else colors.signalAmber
    val bg = if (rescue.isCritical) colors.signalCrimsonDim else colors.signalAmberDim

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = spacing.md, vertical = spacing.xs)
            .clip(shapes.cardRow)
            .background(bg)
            .padding(start = spacing.md, end = spacing.xs, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.sm),
    ) {
        Icon(
            imageVector = Icons.Rounded.Compress,
            contentDescription = null,
            tint = accent,
            modifier = Modifier.size(16.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = if (rescue.isCritical) {
                    "Context nearly full · ${rescue.percent}%"
                } else {
                    "Context ${rescue.percent}% full"
                },
                style = type.labelSmallUi,
                color = accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "${ContextRescuePolicy.formatCompactTokens(rescue.usedTokens)} / ${ContextRescuePolicy.formatCompactTokens(rescue.contextSize)} tokens",
                style = type.monoMicro,
                color = colors.inkSecondary,
                maxLines = 1,
            )
        }
        Box(
            modifier = Modifier
                .clip(shapes.pill)
                .background(accent)
                .clickable(onClick = onCompactNow)
                .padding(horizontal = 12.dp, vertical = 6.dp),
        ) {
            Text(
                text = "/compact",
                style = type.monoMicro,
                color = colors.inkInverse,
            )
        }
        IconButton(
            onClick = onDismiss,
            modifier = Modifier.size(36.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = "Dismiss context warning",
                tint = colors.inkSecondary,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

@Composable
fun PromptJumpStepperPill(
    currentTurnNumber: Int,
    totalTurns: Int,
    canJumpPrev: Boolean,
    canJumpNext: Boolean,
    onJumpPrev: () -> Unit,
    onJumpNext: () -> Unit,
    onOpenOutline: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing

    Row(
        modifier = modifier
            .clip(shapes.pill)
            .background(colors.stratumRaised.copy(alpha = 0.94f))
            .border(spacing.hairlineWidth, colors.hairline, shapes.pill)
            .padding(horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor)
                .clip(CircleShape)
                .clickable(enabled = canJumpPrev, onClick = onJumpPrev),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.KeyboardArrowUp,
                contentDescription = "Previous prompt",
                tint = if (canJumpPrev) colors.inkPrimary else colors.inkMuted.copy(alpha = 0.4f),
                modifier = Modifier.size(18.dp),
            )
        }
        Box(
            modifier = Modifier
                .defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor)
                .clip(shapes.pill)
                .clickable(onClick = onOpenOutline)
                .padding(horizontal = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "$currentTurnNumber/$totalTurns",
                style = type.monoMicro,
                color = colors.signalCyan,
            )
        }
        Box(
            modifier = Modifier
                .defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor)
                .clip(CircleShape)
                .clickable(enabled = canJumpNext, onClick = onJumpNext),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.KeyboardArrowDown,
                contentDescription = "Next prompt",
                tint = if (canJumpNext) colors.inkPrimary else colors.inkMuted.copy(alpha = 0.4f),
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
fun FullscreenComposerDialog(
    draftText: String,
    draftCursorIndex: Int,
    isTurnActive: Boolean,
    isSubmitting: Boolean,
    attachments: List<DraftAttachmentRecord>,
    attachmentThumbnails: Map<String, ByteArray>,
    atFileCandidates: List<WorkspaceFileItemDto>,
    atMentionCandidates: List<AtMentionCandidate> = emptyList(),
    slashCommands: List<AvailableCommandDto>,
    isDictating: Boolean = false,
    onDraftChange: (text: String, cursor: Int) -> Unit,
    onPickAttachment: () -> Unit,
    onRemoveAttachment: (String) -> Unit,
    onToggleSlashBar: () -> Unit,
    onSelectSlashCommand: (String) -> Unit,
    onSelectAtFile: (WorkspaceFileItemDto) -> Unit,
    onSelectAtMention: (AtMentionCandidate) -> Unit = {},
    onToggleDictation: () -> Unit = {},
    onSubmitAndClose: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing

    var fieldValue by remember {
        mutableStateOf(
            TextFieldValue(
                text = draftText,
                selection = TextRange(draftCursorIndex.coerceIn(0, draftText.length)),
            ),
        )
    }

    LaunchedEffect(draftText, draftCursorIndex) {
        if (fieldValue.text != draftText) {
            fieldValue = TextFieldValue(
                text = draftText,
                selection = TextRange(draftCursorIndex.coerceIn(0, draftText.length)),
            )
        }
    }

    val hasReadyContent = draftText.isNotBlank() ||
        attachments.any { it.state == AttachmentUploadState.READY }
    val anyUploading = attachments.any { it.state == AttachmentUploadState.UPLOADING }
    val canSend = hasReadyContent && !anyUploading && !isSubmitting
    val lineCount = remember(draftText) { if (draftText.isEmpty()) 0 else draftText.count { it == '\n' } + 1 }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(colors.chassisVoid)
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding(),
        ) {
            // Top bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.stratumBase)
                    .padding(horizontal = spacing.sm, vertical = spacing.xs),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(spacing.xs),
                ) {
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CloseFullscreen,
                            contentDescription = "Collapse fullscreen composer",
                            tint = colors.inkPrimary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Column {
                        Text(
                            text = if (isTurnActive) "Compose follow-up" else "Compose message",
                            style = type.titleBar,
                            color = colors.inkPrimary,
                        )
                        Text(
                            text = "${draftText.length} chars · $lineCount ${if (lineCount == 1) "line" else "lines"}",
                            style = type.monoMicro,
                            color = colors.inkMuted,
                        )
                    }
                }

                Button(
                    onClick = onSubmitAndClose,
                    enabled = canSend,
                    shape = shapes.pill,
                    elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isTurnActive) colors.signalAmber else colors.signalCyan,
                        contentColor = colors.inkInverse,
                        disabledContainerColor = colors.stratumRaised,
                        disabledContentColor = colors.inkMuted,
                    ),
                    contentPadding = PaddingValues(horizontal = spacing.lg, vertical = spacing.xs),
                    modifier = Modifier
                        .padding(end = spacing.xs)
                        .defaultMinSize(minHeight = 40.dp),
                ) {
                    if (isSubmitting) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = colors.inkInverse,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.ArrowUpward,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = if (isTurnActive) "Queue" else "Send",
                            style = type.labelUi,
                        )
                    }
                }
            }
            HorizontalDivider(thickness = spacing.hairlineWidth, color = colors.hairline)

            // Full-height editor
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = spacing.lg, vertical = spacing.md),
            ) {
                BasicTextField(
                    value = fieldValue,
                    onValueChange = { next ->
                        fieldValue = next
                        onDraftChange(next.text, next.selection.end)
                    },
                    textStyle = type.bodyProse.copy(color = colors.inkPrimary),
                    cursorBrush = SolidColor(colors.signalCyan),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 240.dp),
                    decorationBox = { innerTextField ->
                        Box(modifier = Modifier.fillMaxWidth()) {
                            if (fieldValue.text.isEmpty()) {
                                Text(
                                    text = if (isDictating) {
                                        "Listening... speak your prompt"
                                    } else {
                                        "Write a detailed prompt, paste logs, use @file or /command..."
                                    },
                                    style = type.bodyProse,
                                    color = if (isDictating) colors.signalCrimson else colors.inkMuted,
                                )
                            }
                            innerTextField()
                        }
                    },
                )
            }

            // Inline @mention autocomplete
            val mergedMentions = remember(atMentionCandidates, atFileCandidates) {
                if (atMentionCandidates.isNotEmpty()) {
                    atMentionCandidates
                } else {
                    atFileCandidates.map { fileItem ->
                        AtMentionCandidate(
                            kind = AtMentionKind.FILE,
                            insertValue = fileItem.path,
                            title = "@${fileItem.path}",
                            subtitle = basenameOfPath(fileItem.root),
                        )
                    }
                }
            }
            if (mergedMentions.isNotEmpty()) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = spacing.md, vertical = spacing.xs)
                        .heightIn(max = 170.dp)
                        .clip(shapes.md)
                        .background(colors.stratumRaised)
                        .border(spacing.hairlineWidth, colors.signalCyan, shapes.md),
                ) {
                    items(mergedMentions, key = { "fs:${it.kind}:${it.insertValue}:${it.subtitle}" }) { cand ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = spacing.touchFloor)
                                .clickable {
                                    if (atMentionCandidates.isNotEmpty()) {
                                        onSelectAtMention(cand)
                                    } else {
                                        atFileCandidates.firstOrNull { it.path == cand.insertValue }?.let(onSelectAtFile)
                                    }
                                }
                                .padding(horizontal = spacing.md, vertical = spacing.xs),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                        ) {
                            Text(
                                text = cand.title,
                                style = type.monoCode,
                                color = colors.inkPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            if (cand.subtitle.isNotBlank()) {
                                Text(
                                    text = cand.subtitle,
                                    style = type.labelSmallUi,
                                    color = colors.inkMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        HorizontalDivider(thickness = spacing.hairlineWidth, color = colors.hairline)
                    }
                }
            }

            // Inline slash command picker
            if (slashCommands.isNotEmpty()) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = spacing.md, vertical = spacing.xs)
                        .heightIn(max = 190.dp)
                        .clip(shapes.md)
                        .background(colors.stratumRaised)
                        .border(spacing.hairlineWidth, colors.signalCyan, shapes.md),
                ) {
                    items(slashCommands, key = { "fs_cmd:${it.name}" }) { cmd ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = spacing.touchFloor)
                                .clickable { onSelectSlashCommand(cmd.name) }
                                .padding(horizontal = spacing.md, vertical = spacing.sm),
                        ) {
                            Text("/${cmd.name}", style = type.monoCode, color = colors.signalCyan)
                            if (cmd.description.isNotBlank()) {
                                Text(
                                    text = cmd.description,
                                    style = type.labelSmallUi,
                                    color = colors.inkSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        HorizontalDivider(thickness = spacing.hairlineWidth, color = colors.hairline)
                    }
                }
            }

            // Attachment preview strip
            if (attachments.isNotEmpty()) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = spacing.md, vertical = spacing.xs),
                    horizontalArrangement = Arrangement.spacedBy(spacing.xs),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    items(attachments, key = { "fs_att:${it.localId}" }) { att ->
                        AttachmentPreviewChip(
                            record = att,
                            thumbnailBytes = attachmentThumbnails[att.localId],
                            onRemove = { onRemoveAttachment(att.localId) },
                        )
                    }
                }
            }

            HorizontalDivider(thickness = spacing.hairlineWidth, color = colors.hairline)

            // Bottom utility bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.stratumBase)
                    .padding(horizontal = spacing.md, vertical = spacing.xs),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ComposerActionCircle(
                        icon = Icons.Rounded.AttachFile,
                        contentDescription = "Attach file",
                        tint = colors.inkSecondary,
                        containerColor = colors.stratumRaised,
                        onClick = onPickAttachment,
                    )
                    ComposerActionCircle(
                        icon = Icons.Rounded.Code,
                        contentDescription = "Slash commands",
                        tint = if (slashCommands.isNotEmpty()) colors.inkInverse else colors.signalCyan,
                        containerColor = if (slashCommands.isNotEmpty()) colors.signalCyan else colors.stratumRaised,
                        onClick = onToggleSlashBar,
                    )
                }
                ComposerActionCircle(
                    icon = Icons.Rounded.Mic,
                    contentDescription = if (isDictating) "Stop dictation" else "Dictate message",
                    tint = if (isDictating) colors.inkInverse else colors.inkSecondary,
                    containerColor = if (isDictating) colors.signalCrimson else colors.stratumRaised,
                    onClick = onToggleDictation,
                )
            }
        }
    }
}

internal fun formatByteSize(bytes: Long): String = when {
    bytes >= 1024L * 1024L -> String.format(Locale.US, "%.2f MiB", bytes / (1024.0 * 1024.0))
    bytes >= 1024L -> String.format(Locale.US, "%.1f KiB", bytes / 1024.0)
    else -> "$bytes B"
}
