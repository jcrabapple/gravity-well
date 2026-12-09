package us.snakepit.gravitywell.ui.console

import android.graphics.BitmapFactory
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
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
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
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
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
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import us.snakepit.gravitywell.net.AvailableCommandDto
import us.snakepit.gravitywell.net.PendingPermissionDto
import us.snakepit.gravitywell.net.PendingQuestionDto
import us.snakepit.gravitywell.net.QueueItemDto
import us.snakepit.gravitywell.net.UsageDto
import us.snakepit.gravitywell.theme.GravityWellTheme
import us.snakepit.gravitywell.ui.sessions.WorkspaceFileItemDto
import us.snakepit.gravitywell.ui.sessions.basenameOfPath
import us.snakepit.gravitywell.ui.sessions.compactTimestamp

private data class HeaderModeTone(
    val label: String,
    val color: Color,
    val background: Color,
    val border: Color,
    val dot: Color,
)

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
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing

    var menuExpanded by remember { mutableStateOf(false) }
    var modeMenuExpanded by remember { mutableStateOf(false) }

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

    val thoughtLabel = formatThoughtLevelLabel(thoughtLevel)
    val modeTone = when (modeId) {
        "auto" -> HeaderModeTone(
            label = formatModeLabel("auto"),
            color = colors.signalAmber,
            background = colors.signalAmberDim,
            border = colors.signalAmber.copy(alpha = 0.45f),
            dot = colors.signalAmber,
        )
        "plan" -> HeaderModeTone(
            label = formatModeLabel("plan"),
            color = colors.signalViolet,
            background = colors.signalVioletDim,
            border = colors.signalViolet.copy(alpha = 0.45f),
            dot = colors.signalViolet,
        )
        "accept-edits" -> HeaderModeTone(
            label = formatModeLabel("accept-edits"),
            color = colors.signalCyan,
            background = colors.signalCyanDim,
            border = colors.signalCyan.copy(alpha = 0.45f),
            dot = colors.signalCyan,
        )
        else -> HeaderModeTone(
            label = formatModeLabel("default"),
            color = colors.inkSecondary,
            background = colors.stratumRaised,
            border = colors.hairline,
            dot = colors.inkMuted,
        )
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
                .padding(horizontal = spacing.xs, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (showBackButton) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back to Chats",
                        tint = colors.inkPrimary,
                    )
                }
            } else {
                Spacer(modifier = Modifier.width(spacing.md))
            }

            // Title + model/effort/context readout taps cleanly to open Chat settings (rename lives in overflow)
            Column(
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = spacing.touchFloor)
                    .clip(shapes.sm)
                    .clickable(onClick = onOpenConfigSheet)
                    .padding(horizontal = 4.dp, vertical = 4.dp),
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
                        text = "${formatModelDisplayName(modelId)} · $thoughtLabel",
                        style = type.labelSmallUi,
                        color = colors.inkSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (usage.size > 0L) {
                        Text(
                            text = "${formatCompactTokenCount(usage.used)}/${formatCompactTokenCount(usage.size)}",
                            style = type.monoMicro,
                            color = if (contextPct >= 75) contextBarColor else colors.inkMuted,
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
                    Icon(
                        imageVector = Icons.Rounded.ExpandMore,
                        contentDescription = "Change model or chat settings",
                        tint = colors.inkMuted,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }

            // Mode quick-switcher pill inside a full 48dp touch target
            Box {
                Box(
                    modifier = Modifier
                        .defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor)
                        .clip(shapes.pill)
                        .clickable(
                            role = Role.DropdownList,
                            onClickLabel = "Change approval mode",
                        ) { modeMenuExpanded = true }
                        .semantics { contentDescription = "Approval mode: ${modeTone.label}" }
                        .padding(horizontal = 2.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(
                        modifier = Modifier
                            .height(34.dp)
                            .clip(shapes.pill)
                            .background(modeTone.background)
                            .border(spacing.hairlineWidth, modeTone.border, shapes.pill)
                            .padding(start = 10.dp, end = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(modeTone.dot),
                        )
                        Text(
                            text = modeTone.label,
                            style = type.labelUi,
                            color = modeTone.color,
                            maxLines = 1,
                        )
                        Icon(
                            imageVector = Icons.Rounded.ExpandMore,
                            contentDescription = null,
                            tint = modeTone.color.copy(alpha = 0.85f),
                            modifier = Modifier
                                .size(15.dp)
                                .rotate(if (modeMenuExpanded) 180f else 0f),
                        )
                    }
                }
                DropdownMenu(
                    expanded = modeMenuExpanded,
                    onDismissRequest = { modeMenuExpanded = false },
                    containerColor = colors.stratumRaised,
                    tonalElevation = spacing.elevationZero,
                    shadowElevation = spacing.elevationZero,
                    shape = shapes.md,
                    border = BorderStroke(spacing.hairlineWidth, colors.hairline),
                ) {
                    Text(
                        text = "APPROVAL MODE",
                        style = type.monoMicro,
                        color = colors.inkMuted,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                    )
                    listOf(
                        Triple("default", formatModeLabel("default"), "Ask before mutating tools"),
                        Triple("accept-edits", formatModeLabel("accept-edits"), "Auto-accept workspace edits"),
                        Triple("auto", formatModeLabel("auto"), "Auto-approve all tool calls"),
                        Triple("plan", formatModeLabel("plan"), "Read-only planning mode"),
                    ).forEach { (key, label, subtitle) ->
                        val isSelected = key == modeId || (key == "default" && modeId.isBlank())
                        val itemDot = when (key) {
                            "auto" -> colors.signalAmber
                            "plan" -> colors.signalViolet
                            "accept-edits" -> colors.signalCyan
                            else -> colors.inkMuted
                        }
                        DropdownMenuItem(
                            leadingIcon = {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(itemDot),
                                )
                            },
                            text = {
                                Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                    Text(
                                        text = label,
                                        style = type.bodyCompact,
                                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (isSelected) colors.signalCyan else colors.inkPrimary,
                                    )
                                    Text(
                                        text = subtitle,
                                        style = type.labelSmallUi,
                                        color = colors.inkMuted,
                                    )
                                }
                            },
                            trailingIcon = if (isSelected) {
                                {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = "Selected",
                                        tint = colors.signalCyan,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            } else {
                                null
                            },
                            onClick = {
                                modeMenuExpanded = false
                                onQuickSwitchMode(key)
                            },
                        )
                    }
                }
            }

            if (isTurnActive) {
                Box(
                    modifier = Modifier
                        .defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor)
                        .clip(shapes.pill)
                        .clickable(
                            role = Role.Button,
                            onClick = onCancelTurn,
                        )
                        .semantics { contentDescription = "Stop response" }
                        .padding(horizontal = 2.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(
                        modifier = Modifier
                            .height(34.dp)
                            .clip(shapes.pill)
                            .background(colors.signalCrimsonDim)
                            .border(
                                spacing.hairlineWidth,
                                colors.signalCrimson.copy(alpha = 0.55f),
                                shapes.pill,
                            )
                            .padding(horizontal = 11.dp),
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
            } else {
                IconButton(
                    onClick = onToggleVoiceMode,
                    modifier = Modifier.defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor),
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(if (isVoiceModeActive) colors.signalCyanDim else colors.stratumBase)
                            .border(
                                spacing.hairlineWidth,
                                if (isVoiceModeActive) colors.signalCyan else colors.hairline,
                                CircleShape,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.GraphicEq,
                            contentDescription = if (isVoiceModeActive) "End voice call" else "Start voice call",
                            tint = if (isVoiceModeActive) colors.signalCyan else colors.inkSecondary,
                            modifier = Modifier.size(18.dp),
                        )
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
                        contentDescription = "Chat options",
                        tint = colors.inkSecondary,
                    )
                }
                val overflowTextStyle = type.bodyCompact.copy(fontSize = 15.sp, lineHeight = 20.sp)
                val overflowPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                    modifier = Modifier.widthIn(min = 252.dp),
                    containerColor = colors.stratumRaised,
                    tonalElevation = spacing.elevationZero,
                    shadowElevation = spacing.elevationZero,
                    shape = shapes.md,
                    border = BorderStroke(spacing.hairlineWidth, colors.hairlineStrong),
                ) {
                    Text(
                        text = "CHAT",
                        style = type.monoMicro,
                        color = colors.inkMuted,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                    )
                    DropdownMenuItem(
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Tune,
                                contentDescription = null,
                                tint = colors.signalCyan,
                                modifier = Modifier.size(19.dp),
                            )
                        },
                        text = { Text("Chat settings", style = overflowTextStyle, color = colors.inkPrimary) },
                        contentPadding = overflowPadding,
                        onClick = {
                            menuExpanded = false
                            onOpenConfigSheet()
                        },
                    )
                    DropdownMenuItem(
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Edit,
                                contentDescription = null,
                                tint = colors.signalCyan,
                                modifier = Modifier.size(19.dp),
                            )
                        },
                        text = { Text("Rename chat", style = overflowTextStyle, color = colors.inkPrimary) },
                        contentPadding = overflowPadding,
                        onClick = {
                            menuExpanded = false
                            onRenameTitle()
                        },
                    )
                    DropdownMenuItem(
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.GraphicEq,
                                contentDescription = null,
                                tint = if (isVoiceModeActive) colors.signalEmerald else colors.signalCyan,
                                modifier = Modifier.size(19.dp),
                            )
                        },
                        text = {
                            Text(
                                text = if (isVoiceModeActive) "End voice call" else "Start voice call",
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
                                imageVector = Icons.Rounded.PushPin,
                                contentDescription = null,
                                tint = colors.signalAmber,
                                modifier = Modifier.size(19.dp),
                            )
                        },
                        text = {
                            Text(
                                text = if (isPinned) "Unpin chat" else "Pin to top",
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
                                tint = colors.inkSecondary,
                                modifier = Modifier.size(19.dp),
                            )
                        },
                        text = {
                            Text(
                                text = if (isArchived) "Unarchive chat" else "Archive chat",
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
                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 4.dp),
                        thickness = spacing.hairlineWidth,
                        color = colors.hairline,
                    )
                    Text(
                        text = "WORKSPACE",
                        style = type.monoMicro,
                        color = colors.inkMuted,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                    )
                    DropdownMenuItem(
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Code,
                                contentDescription = null,
                                tint = colors.signalEmerald,
                                modifier = Modifier.size(19.dp),
                            )
                        },
                        text = { Text("Changes & Git diff", style = overflowTextStyle, color = colors.inkPrimary) },
                        contentPadding = overflowPadding,
                        onClick = {
                            menuExpanded = false
                            onOpenChanges()
                        },
                    )
                    DropdownMenuItem(
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Search,
                                contentDescription = null,
                                tint = colors.signalCyan,
                                modifier = Modifier.size(19.dp),
                            )
                        },
                        text = { Text("Code search", style = overflowTextStyle, color = colors.inkPrimary) },
                        contentPadding = overflowPadding,
                        onClick = {
                            menuExpanded = false
                            onOpenCodeSearch()
                        },
                    )
                    DropdownMenuItem(
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.AutoAwesome,
                                contentDescription = null,
                                tint = colors.signalViolet,
                                modifier = Modifier.size(19.dp),
                            )
                        },
                        text = { Text("Swarm & subagents", style = overflowTextStyle, color = colors.inkPrimary) },
                        contentPadding = overflowPadding,
                        onClick = {
                            menuExpanded = false
                            onOpenSwarmBoard()
                        },
                    )
                    DropdownMenuItem(
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.FolderOpen,
                                contentDescription = null,
                                tint = colors.signalAmber,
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
                                imageVector = Icons.Rounded.Shield,
                                contentDescription = null,
                                tint = colors.signalViolet,
                                modifier = Modifier.size(19.dp),
                            )
                        },
                        text = { Text("Project rules", style = overflowTextStyle, color = colors.inkPrimary) },
                        contentPadding = overflowPadding,
                        onClick = {
                            menuExpanded = false
                            onOpenWorkspaceRules()
                        },
                    )
                    DropdownMenuItem(
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Description,
                                contentDescription = null,
                                tint = colors.inkSecondary,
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
                    DropdownMenuItem(
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = null,
                                tint = colors.signalAmber,
                                modifier = Modifier.size(19.dp),
                            )
                        },
                        text = { Text("Close session", style = overflowTextStyle, color = colors.signalAmber) },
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
                        text = { Text("Delete chat", style = overflowTextStyle, color = colors.signalCrimson) },
                        contentPadding = overflowPadding,
                        onClick = {
                            menuExpanded = false
                            onRequestDelete()
                        },
                    )
                }
            }
        }

        // Persistent 2.dp hairline context window meter
        if (usage.size > 0L) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp)
                    .background(colors.stratumRaised),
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
                    .border(spacing.hairlineWidth, colors.signalCyan, shapes.pill)
                    .padding(horizontal = 10.dp, vertical = 5.dp),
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
                            .border(spacing.hairlineWidth, colors.hairline, shapes.pill)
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
                    .border(spacing.hairlineWidth, colors.hairlineStrong, shapes.userBubble)
                    .padding(horizontal = 15.dp, vertical = 11.dp),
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
                                    .background(colors.stratumBase)
                                    .border(spacing.hairlineWidth, colors.hairline, shapes.pill)
                                    .padding(horizontal = 10.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.AttachFile,
                                    contentDescription = null,
                                    tint = colors.signalCyan,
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
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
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
            val transition = rememberInfiniteTransition(label = "stream_pulse")
            val dotAlpha by transition.animateFloat(
                initialValue = 1f,
                targetValue = 0.25f,
                animationSpec = infiniteRepeatable(tween(650), RepeatMode.Reverse),
                label = "stream_dot_alpha",
            )
            Row(
                modifier = Modifier.padding(horizontal = spacing.proseHorizontalMargin),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .alpha(dotAlpha)
                        .clip(CircleShape)
                        .background(colors.signalCyan),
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
                            clipboard.setText(AnnotatedString(item.text))
                            copiedRecently = true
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
            }
        }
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
            .clip(shapes.md)
            .background(colors.stratumBase)
            .border(spacing.hairlineWidth, colors.hairline, shapes.md),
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
                Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = colors.signalViolet,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = if (item.isStreaming) {
                        if (elapsedSec > 0L) "Thinking... ${formatElapsedShort(elapsedSec)}" else "Thinking..."
                    } else {
                        "Thought process · ${item.lineCount} lines"
                    },
                    style = type.labelUi,
                    color = colors.signalViolet,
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
            .clip(shapes.md)
            .background(colors.stratumBase)
            .border(spacing.hairlineWidth, colors.hairline, shapes.md),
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
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(colors.stratumRaised),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = kindIcon,
                    contentDescription = kindLabel,
                    tint = colors.signalCyan,
                    modifier = Modifier.size(15.dp),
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
                isRunning -> CircularProgressIndicator(
                    modifier = Modifier.size(14.dp),
                    strokeWidth = 2.dp,
                    color = colors.signalCyan,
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
            .clip(shapes.sm)
            .border(spacing.hairlineWidth, colors.hairlineStrong, shapes.sm)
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
            .clip(shapes.md)
            .background(colors.stratumBase)
            .border(spacing.hairlineWidth, colors.signalAmber, shapes.md)
            .padding(spacing.md),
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
                    imageVector = Icons.Rounded.WarningAmber,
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
                            .border(spacing.hairlineWidth, colors.signalAmber.copy(alpha = 0.5f), shapes.pill)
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
                .clip(shapes.sm)
                .background(colors.stratumWell)
                .border(spacing.hairlineWidth, colors.hairline, shapes.sm)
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
                OutlinedButton(
                    onClick = { onResolve("allow_rule", allowAlwaysOpt?.optionId) },
                    shape = shapes.pill,
                    border = BorderStroke(spacing.hairlineWidth, colors.signalCyan),
                    colors = ButtonDefaults.outlinedButtonColors(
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
                OutlinedButton(
                    onClick = { onResolve("deny", rejectOpt?.optionId) },
                    shape = shapes.pill,
                    border = BorderStroke(spacing.hairlineWidth, colors.signalCrimson),
                    colors = ButtonDefaults.outlinedButtonColors(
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
            .heightIn(max = 300.dp)
            .clip(shapes.md)
            .background(colors.stratumBase)
            .border(spacing.hairlineWidth, colors.signalCyan, shapes.md)
            .verticalScroll(rememberScrollState())
            .padding(spacing.md),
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
                                    .clip(shapes.sm)
                                    .background(if (active) colors.signalCyanDim else colors.stratumRaised)
                                    .border(
                                        spacing.hairlineWidth,
                                        if (active) colors.signalCyan else colors.hairline,
                                        shapes.sm,
                                    )
                                    .clickable { onUpdateAnswer(field.key, rawVal) }
                                    .padding(horizontal = spacing.md),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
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

            OutlinedButton(
                onClick = { onResolve("decline") },
                shape = shapes.pill,
                border = BorderStroke(spacing.hairlineWidth, colors.hairlineStrong),
                modifier = Modifier.defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor),
            ) {
                Text("Decline", style = type.labelUi, color = colors.inkSecondary)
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

// ── Modern Rounded Chat Composer Dock ──────────────────────────────────────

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
                    .clip(shapes.md)
                    .background(colors.stratumRaised)
                    .border(spacing.hairlineWidth, colors.signalCyan, shapes.md),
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
                    .clip(shapes.md)
                    .background(colors.stratumRaised)
                    .border(spacing.hairlineWidth, colors.signalCyan, shapes.md),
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

        // 4. Unified Two-Tier Rounded Chat Input Box (full-width text input + uniform compact action bar)
        val hasReadyContent = draftText.isNotBlank() ||
            attachments.any { it.state == AttachmentUploadState.READY }
        val anyUploading = attachments.any { it.state == AttachmentUploadState.UPLOADING }
        val canSend = hasReadyContent && !anyUploading && !isSubmitting

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = spacing.md, vertical = spacing.sm)
                .clip(shapes.lg)
                .background(colors.stratumBase)
                .border(
                    width = spacing.hairlineWidth,
                    color = if (isDictating) colors.signalCrimson else colors.hairlineStrong,
                    shape = shapes.lg,
                )
                .padding(start = 14.dp, end = 10.dp, top = 12.dp, bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Tier 1: Full-width multi-line text field with generous typing room
            BasicTextField(
                value = fieldValue,
                onValueChange = { next ->
                    fieldValue = next
                    onDraftChange(next.text, next.selection.end)
                },
                textStyle = type.bodyProse.copy(color = colors.inkPrimary),
                cursorBrush = SolidColor(colors.signalCyan),
                maxLines = 6,
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 26.dp),
                decorationBox = { innerTextField ->
                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        if (fieldValue.text.isEmpty()) {
                            Text(
                                text = when {
                                    isDictating -> "Listening... speak your prompt"
                                    isTurnActive -> "Queue a follow-up..."
                                    else -> "Message Antigravity..."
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

            // Tier 2: Compact, uniformly sized (36dp visual circles inside 48dp touch targets) action row
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(0.dp),
                ) {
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
                    if (onOpenFullscreenComposer != null) {
                        ComposerActionCircle(
                            icon = Icons.Rounded.OpenInFull,
                            contentDescription = "Expand fullscreen composer",
                            tint = colors.inkSecondary,
                            containerColor = colors.stratumRaised,
                            onClick = onOpenFullscreenComposer,
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(0.dp),
                ) {
                    ComposerActionCircle(
                        icon = Icons.Rounded.Mic,
                        contentDescription = if (isDictating) "Stop dictation" else "Dictate message",
                        tint = if (isDictating) colors.inkInverse else colors.inkSecondary,
                        containerColor = if (isDictating) colors.signalCrimson else colors.stratumRaised,
                        onClick = onToggleDictation,
                    )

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
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = colors.inkInverse,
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
            .clip(shapes.md)
            .background(colors.signalAmberDim)
            .border(spacing.hairlineWidth, colors.signalAmber, shapes.md)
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
            .clip(shapes.md)
            .background(bg)
            .border(spacing.hairlineWidth, accent, shapes.md)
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
            .border(spacing.hairlineWidth, colors.hairlineStrong, shapes.pill)
            .padding(horizontal = 4.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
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
                .clip(shapes.pill)
                .clickable(onClick = onOpenOutline)
                .padding(horizontal = 8.dp, vertical = 6.dp),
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
                .size(34.dp)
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
