package us.snakepit.gravitywell.ui.sessions

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.SmartToy
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.time.LocalTime
import us.snakepit.gravitywell.theme.GravityWellTheme
import us.snakepit.gravitywell.ui.components.ExpressiveCircleIconButton
import us.snakepit.gravitywell.ui.components.ExpressiveConnectedSegmentedBar
import us.snakepit.gravitywell.ui.components.ExpressiveDropdownMenu
import us.snakepit.gravitywell.ui.components.ExpressiveLoadingSpinner
import us.snakepit.gravitywell.ui.components.ExpressivePillSelector
import us.snakepit.gravitywell.ui.console.formatModeLabel
import us.snakepit.gravitywell.ui.console.formatModelDisplayName
import us.snakepit.gravitywell.ui.console.formatThoughtLevelLabel
import us.snakepit.gravitywell.ui.deck.AgentAvatarBadge
import us.snakepit.gravitywell.ui.deck.AgentItemDto
import us.snakepit.gravitywell.ui.deck.AgentVisualCatalog
import us.snakepit.gravitywell.ui.deck.StudioHelpTooltipButton

/**
 * Pure helper mapping local hour-of-day (0..23) to a calm editorial greeting.
 */
internal fun computeTimeOfDayGreeting(hourOfDay: Int = LocalTime.now().hour): String = when (hourOfDay) {
    in 5..11 -> "Good morning"
    in 12..16 -> "Good afternoon"
    else -> "Good evening"
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun NewChatWelcomeCanvas(
    form: NewSessionFormState,
    hostLabel: String,
    recentWorkspaces: List<String>,
    availableModels: List<String>,
    availableAgents: List<AgentItemDto>,
    gatewayDefaultModel: String?,
    spawnAddDirSupported: Boolean,
    onOpenHostSwitcher: () -> Unit,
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

    var showProjectSheet by remember { mutableStateOf(false) }
    var showAgentSheet by remember { mutableStateOf(false) }
    var showModelSheet by remember { mutableStateOf(false) }
    var showAdvancedSheet by remember { mutableStateOf(false) }
    var plusMenuExpanded by remember { mutableStateOf(false) }
    var shieldMenuExpanded by remember { mutableStateOf(false) }

    val greeting = remember { computeTimeOfDayGreeting() }
    val activeAgent = remember(availableAgents, form.agent) {
        availableAgents.firstOrNull { it.effectiveSlug == form.agent.trim() }
    }

    val modelLabel = remember(form.model, form.thoughtLevel) {
        val base = if (form.model.isBlank()) "Default" else formatModelDisplayName(form.model)
        val effort = if (form.thoughtLevel.isBlank()) "" else " · ${formatThoughtLevelLabel(form.thoughtLevel)}"
        "$base$effort"
    }

    val projectPillLabel = remember(form.cwd, form.createWorktree) {
        val name = basenameOfPath(form.cwd).ifBlank { "Choose folder" }
        if (form.createWorktree) "$name · worktree" else name
    }

    val shieldTint = when {
        form.mode == "auto" -> colors.signalAmber
        form.mode == "plan" -> colors.signalViolet
        form.mode == "accept-edits" || form.sandbox -> colors.signalCyan
        else -> colors.inkSecondary
    }

    val canStart = !form.isSubmitting && form.cwd.isNotBlank()

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedContainerColor = colors.stratumWell,
        unfocusedContainerColor = colors.stratumWell,
        focusedBorderColor = colors.signalCyan,
        unfocusedBorderColor = colors.hairline,
        focusedTextColor = colors.inkPrimary,
        unfocusedTextColor = colors.inkPrimary,
    )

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
            // Top bar: single circular tonal close button
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = spacing.sm, vertical = spacing.xs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ExpressiveCircleIconButton(
                    icon = Icons.Rounded.Close,
                    contentDescription = "Close new chat",
                    onClick = onDismiss,
                )
            }

            // Center editorial hero
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = spacing.xxl),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Box(
                    modifier = Modifier.size(200.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.radialGradient(
                                    colors = listOf(
                                        colors.ambientGlow.copy(alpha = 0.72f),
                                        colors.chassisVoid.copy(alpha = 0f),
                                    ),
                                ),
                            ),
                    )
                    GravityWellOrbitalEmblem(modifier = Modifier.size(84.dp))
                }

                Text(
                    text = greeting,
                    style = type.displayGreeting,
                    color = colors.inkPrimary,
                    textAlign = TextAlign.Center,
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "What should we work on?",
                    style = type.bodyProse,
                    color = colors.inkMuted,
                    textAlign = TextAlign.Center,
                )

                if (form.sourceQuickNoteId != null) {
                    Spacer(modifier = Modifier.height(spacing.lg))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(shapes.cardRow)
                            .background(colors.signalAmberDim)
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
                                text = "From quick note · reminder will be cancelled",
                                style = type.labelSmallUi,
                                color = colors.signalAmber,
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Send immediately", style = type.labelUi, color = colors.inkPrimary)
                                Text(
                                    text = if (form.sendInitialPromptImmediately) {
                                        "Sends note as the first message"
                                    } else {
                                        "Off: prefills the composer so you can edit first"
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
            }

            // Floating selector pills row (Host, Project folder, optional Agent)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = spacing.md, vertical = spacing.xs),
                horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ExpressivePillSelector(
                    label = hostLabel.ifBlank { "Host" },
                    leadingIcon = Icons.Rounded.Dns,
                    trailingIcon = Icons.Rounded.ExpandMore,
                    containerColor = colors.stratumBase,
                    contentColor = colors.inkPrimary,
                    onClick = onOpenHostSwitcher,
                )
                ExpressivePillSelector(
                    label = projectPillLabel,
                    leadingIcon = Icons.Rounded.FolderOpen,
                    trailingIcon = Icons.Rounded.ExpandMore,
                    containerColor = colors.stratumBase,
                    contentColor = if (form.cwd.isBlank()) colors.signalAmber else colors.inkPrimary,
                    onClick = { showProjectSheet = true },
                )
                if (availableAgents.isNotEmpty() || form.agent.isNotBlank()) {
                    ExpressivePillSelector(
                        label = activeAgent?.friendlyName ?: form.agent.ifBlank { "Agent" },
                        leadingIcon = activeAgent?.let { AgentVisualCatalog.iconFor(it.icon) } ?: Icons.Rounded.SmartToy,
                        trailingIcon = Icons.Rounded.ExpandMore,
                        selected = activeAgent != null || form.agent.isNotBlank(),
                        containerColor = if (activeAgent != null || form.agent.isNotBlank()) {
                            colors.signalCyanDim
                        } else {
                            colors.stratumBase
                        },
                        contentColor = if (activeAgent != null || form.agent.isNotBlank()) {
                            colors.signalCyan
                        } else {
                            colors.inkPrimary
                        },
                        onClick = { showAgentSheet = true },
                    )
                }
            }

            if (form.error != null) {
                Text(
                    text = form.error,
                    style = type.bodyCompact,
                    color = colors.signalCrimson,
                    modifier = Modifier.padding(horizontal = spacing.lg, vertical = 2.dp),
                )
            }

            // Bottom 28.dp expressive composer capsule
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = spacing.md, vertical = spacing.sm)
                    .clip(shapes.dock)
                    .background(colors.stratumBase)
                    .padding(start = 16.dp, end = 8.dp, top = 14.dp, bottom = 6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                BasicTextField(
                    value = form.initialPrompt,
                    onValueChange = { v -> onUpdateForm { it.copy(initialPrompt = v) } },
                    textStyle = type.bodyProse.copy(color = colors.inkPrimary),
                    cursorBrush = SolidColor(colors.signalCyan),
                    maxLines = 5,
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 44.dp),
                    decorationBox = { innerTextField ->
                        Box(
                            modifier = Modifier.fillMaxWidth(),
                            contentAlignment = Alignment.TopStart,
                        ) {
                            if (form.initialPrompt.isEmpty()) {
                                Text(
                                    text = "Describe a task or ask a question",
                                    style = type.bodyProse,
                                    color = colors.inkMuted,
                                )
                            }
                            innerTextField()
                        }
                    },
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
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
                                    contentDescription = "New chat options",
                                    tint = colors.inkPrimary,
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                            val menuStyle = type.bodyCompact.copy(fontSize = 15.sp, lineHeight = 20.sp)
                            val menuPad = PaddingValues(horizontal = 16.dp, vertical = 10.dp)
                            ExpressiveDropdownMenu(
                                expanded = plusMenuExpanded,
                                onDismissRequest = { plusMenuExpanded = false },
                                modifier = Modifier.widthIn(min = 228.dp),
                            ) {
                                DropdownMenuItem(
                                    leadingIcon = {
                                        Icon(Icons.Rounded.FolderOpen, contentDescription = null, tint = colors.inkPrimary, modifier = Modifier.size(19.dp))
                                    },
                                    text = { Text("Browse project folder", style = menuStyle, color = colors.inkPrimary) },
                                    contentPadding = menuPad,
                                    onClick = {
                                        plusMenuExpanded = false
                                        onBrowseFolder()
                                    },
                                )
                                DropdownMenuItem(
                                    leadingIcon = {
                                        Icon(Icons.Rounded.Tune, contentDescription = null, tint = colors.inkPrimary, modifier = Modifier.size(19.dp))
                                    },
                                    text = { Text("Advanced options", style = menuStyle, color = colors.inkPrimary) },
                                    contentPadding = menuPad,
                                    onClick = {
                                        plusMenuExpanded = false
                                        showAdvancedSheet = true
                                    },
                                )
                                DropdownMenuItem(
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Rounded.Check,
                                            contentDescription = null,
                                            tint = if (form.createWorktree) colors.signalCyan else colors.inkMuted,
                                            modifier = Modifier.size(19.dp),
                                        )
                                    },
                                    text = {
                                        Text(
                                            text = if (form.createWorktree) "Git worktree (On)" else "New Git worktree",
                                            style = menuStyle,
                                            color = if (form.createWorktree) colors.signalCyan else colors.inkPrimary,
                                        )
                                    },
                                    contentPadding = menuPad,
                                    onClick = {
                                        plusMenuExpanded = false
                                        onUpdateForm { it.copy(createWorktree = !it.createWorktree) }
                                    },
                                )
                            }
                        }

                        ExpressivePillSelector(
                            label = modelLabel,
                            leadingIcon = Icons.Rounded.AutoAwesome,
                            containerColor = colors.stratumRaised,
                            contentColor = colors.inkPrimary,
                            onClick = { showModelSheet = true },
                        )

                        Box {
                            IconButton(
                                onClick = { shieldMenuExpanded = true },
                                modifier = Modifier.defaultMinSize(
                                    minWidth = spacing.touchFloor,
                                    minHeight = spacing.touchFloor,
                                ),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Shield,
                                    contentDescription = "Approval mode and sandbox",
                                    tint = shieldTint,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                            ExpressiveDropdownMenu(
                                expanded = shieldMenuExpanded,
                                onDismissRequest = { shieldMenuExpanded = false },
                                modifier = Modifier.widthIn(min = 240.dp),
                            ) {
                                Text(
                                    text = "APPROVAL MODE",
                                    style = type.monoMicro,
                                    color = colors.inkMuted,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                                )
                                listOf(
                                    "default" to formatModeLabel("default"),
                                    "accept-edits" to formatModeLabel("accept-edits"),
                                    "auto" to formatModeLabel("auto"),
                                    "plan" to formatModeLabel("plan"),
                                ).forEach { (key, label) ->
                                    val selected = form.mode == key
                                    val itemTint = when {
                                        selected && key == "auto" -> colors.signalAmber
                                        selected && key == "plan" -> colors.signalViolet
                                        selected -> colors.signalCyan
                                        else -> colors.inkPrimary
                                    }
                                    DropdownMenuItem(
                                        text = { Text(label, style = type.bodyCompact, color = itemTint) },
                                        trailingIcon = if (selected) {
                                            { Icon(Icons.Rounded.Check, contentDescription = "Selected", tint = itemTint, modifier = Modifier.size(16.dp)) }
                                        } else {
                                            null
                                        },
                                        onClick = {
                                            shieldMenuExpanded = false
                                            onUpdateForm { it.copy(mode = key) }
                                        },
                                    )
                                }
                                HorizontalDivider(
                                    modifier = Modifier.padding(vertical = 4.dp),
                                    thickness = spacing.hairlineWidth,
                                    color = colors.hairline,
                                )
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = "Sandbox mode",
                                            style = type.bodyCompact,
                                            color = if (form.sandbox) colors.signalCyan else colors.inkPrimary,
                                        )
                                    },
                                    trailingIcon = {
                                        Switch(
                                            checked = form.sandbox,
                                            onCheckedChange = { checked ->
                                                onUpdateForm { it.copy(sandbox = checked) }
                                            },
                                        )
                                    },
                                    onClick = {
                                        onUpdateForm { it.copy(sandbox = !it.sandbox) }
                                    },
                                )
                            }
                        }
                    }

                    // Send / Start button
                    Box(
                        modifier = Modifier
                            .size(spacing.touchFloor)
                            .clip(CircleShape)
                            .clickable(enabled = canStart) {
                                if (form.sourceQuickNoteId == null && form.initialPrompt.isNotBlank()) {
                                    onUpdateForm { it.copy(sendInitialPromptImmediately = true) }
                                }
                                onSubmit()
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(if (canStart) colors.signalCyan else colors.stratumRaised),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (form.isSubmitting) {
                                ExpressiveLoadingSpinner(
                                    color = colors.inkInverse,
                                    size = 18.dp,
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.ArrowUpward,
                                    contentDescription = if (form.initialPrompt.isNotBlank()) "Start chat and send" else "Start chat",
                                    tint = if (canStart) colors.inkInverse else colors.inkMuted,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // ── Project Picker Bottom Sheet ──────────────────────────────────────────
    if (showProjectSheet) {
        ModalBottomSheet(
            onDismissRequest = { showProjectSheet = false },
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
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Project folder", style = type.headlineSection, color = colors.inkPrimary)
                    Button(
                        onClick = {
                            showProjectSheet = false
                            onBrowseFolder()
                        },
                        shape = shapes.pill,
                        elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.signalCyanDim,
                            contentColor = colors.signalCyan,
                        ),
                        modifier = Modifier.defaultMinSize(minHeight = spacing.touchFloor),
                    ) {
                        Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Browse host", style = type.labelSmallUi)
                    }
                }

                if (recentWorkspaces.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(spacing.xs),
                        verticalArrangement = Arrangement.spacedBy(spacing.xs),
                    ) {
                        recentWorkspaces.forEach { ws ->
                            val selected = form.cwd == ws
                            ExpressivePillSelector(
                                label = basenameOfPath(ws),
                                selected = selected,
                                containerColor = if (selected) colors.signalCyanDim else colors.stratumRaised,
                                contentColor = if (selected) colors.signalCyan else colors.inkSecondary,
                                onClick = {
                                    onUpdateForm { it.copy(cwd = ws, error = null) }
                                    showProjectSheet = false
                                },
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = form.cwd,
                    onValueChange = { v -> onUpdateForm { it.copy(cwd = v, error = null) } },
                    placeholder = { Text("/home/user/projects/my-app", style = type.monoCode, color = colors.inkMuted) },
                    textStyle = type.monoCode,
                    singleLine = true,
                    shape = shapes.compactRow,
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth(),
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(shapes.cardRow)
                        .background(colors.stratumRaised)
                        .padding(horizontal = spacing.md, vertical = spacing.xs),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("New Git worktree", style = type.labelUi, color = colors.inkPrimary)
                        Text(
                            text = "Isolate this chat on its own branch",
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
                        label = { Text("Branch name (optional)", style = type.labelSmallUi) },
                        placeholder = { Text("gw/feature-branch", style = type.monoCode, color = colors.inkMuted) },
                        textStyle = type.monoCode,
                        singleLine = true,
                        shape = shapes.compactRow,
                        colors = fieldColors,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                Spacer(modifier = Modifier.height(spacing.lg))
            }
        }
    }

    // ── Agent Picker Bottom Sheet ────────────────────────────────────────────
    if (showAgentSheet) {
        ModalBottomSheet(
            onDismissRequest = { showAgentSheet = false },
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
                verticalArrangement = Arrangement.spacedBy(spacing.sm),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Choose agent", style = type.headlineSection, color = colors.inkPrimary)
                    StudioHelpTooltipButton(
                        title = "Choose a Custom Agent",
                        body = "Select a custom agent from Agent Studio to automatically apply its instructions, project folder, and launch defaults.",
                    )
                }

                val defaultSelected = form.agent.isBlank()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = spacing.touchFloor)
                        .clip(shapes.cardRow)
                        .background(if (defaultSelected) colors.signalCyanDim else colors.stratumRaised)
                        .clickable {
                            onSelectAgent(null)
                            showAgentSheet = false
                        }
                        .padding(horizontal = spacing.md, vertical = spacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(spacing.md),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = if (defaultSelected) colors.signalCyan else colors.inkSecondary,
                        modifier = Modifier.size(20.dp),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Default Antigravity",
                            style = type.titleBar,
                            color = if (defaultSelected) colors.signalCyan else colors.inkPrimary,
                        )
                        Text("Standard workspace assistant", style = type.bodyCompact, color = colors.inkSecondary)
                    }
                    if (defaultSelected) {
                        Icon(Icons.Rounded.Check, contentDescription = "Selected", tint = colors.signalCyan)
                    }
                }

                availableAgents.forEach { ag ->
                    val selected = form.agent.trim() == ag.effectiveSlug
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = spacing.touchFloor)
                            .clip(shapes.cardRow)
                            .background(if (selected) colors.signalCyanDim else colors.stratumRaised)
                            .clickable {
                                onSelectAgent(ag)
                                showAgentSheet = false
                            }
                            .padding(horizontal = spacing.md, vertical = spacing.sm),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(spacing.md),
                    ) {
                        AgentAvatarBadge(
                            iconId = ag.icon,
                            colorId = ag.color,
                            size = 36.dp,
                            iconSize = 18.dp,
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = ag.friendlyName,
                                style = type.titleBar,
                                color = if (selected) colors.signalCyan else colors.inkPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            val desc = ag.goal.ifBlank { ag.description }
                            if (desc.isNotBlank()) {
                                Text(
                                    text = desc,
                                    style = type.bodyCompact,
                                    color = colors.inkSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        if (selected) {
                            Icon(Icons.Rounded.Check, contentDescription = "Selected", tint = colors.signalCyan)
                        }
                    }
                }
                Spacer(modifier = Modifier.height(spacing.lg))
            }
        }
    }

    // ── Model & Thinking Effort Bottom Sheet ─────────────────────────────────
    if (showModelSheet) {
        val modelPresets = remember(form.model, availableModels) {
            buildList {
                add("")
                if (availableModels.isNotEmpty()) {
                    addAll(availableModels)
                } else {
                    addAll(listOf("gemini-4-neon", "gemini-helium", "claude-sonnet-5-5"))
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

        ModalBottomSheet(
            onDismissRequest = { showModelSheet = false },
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
                    Text("Model & effort", style = type.headlineSection, color = colors.inkPrimary)
                    if (!gatewayDefaultModel.isNullOrBlank()) {
                        Text(
                            text = "Host default: ${formatModelDisplayName(gatewayDefaultModel)}",
                            style = type.monoMicro,
                            color = colors.inkMuted,
                        )
                    }
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(spacing.xs),
                    verticalArrangement = Arrangement.spacedBy(spacing.xs),
                ) {
                    modelPresets.forEach { m ->
                        val selected = form.model == m
                        ExpressivePillSelector(
                            label = if (m.isBlank()) "Default" else formatModelDisplayName(m),
                            selected = selected,
                            containerColor = if (selected) colors.signalCyanDim else colors.stratumRaised,
                            contentColor = if (selected) colors.signalCyan else colors.inkPrimary,
                            onClick = { onUpdateForm { it.copy(model = m) } },
                        )
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
                    Text("Thinking effort", style = type.labelUi, color = colors.inkSecondary)
                    val selectedThought = thoughtOptions.firstOrNull { it.first == form.thoughtLevel } ?: thoughtOptions.first()
                    ExpressiveConnectedSegmentedBar(
                        options = thoughtOptions,
                        selected = selectedThought,
                        label = { it.second },
                        unselectedContainerColor = colors.stratumRaised,
                        onSelect = { (lvl, _) -> onUpdateForm { it.copy(thoughtLevel = lvl) } },
                    )
                }
                Spacer(modifier = Modifier.height(spacing.lg))
            }
        }
    }

    // ── Advanced Options Bottom Sheet ────────────────────────────────────────
    if (showAdvancedSheet) {
        ModalBottomSheet(
            onDismissRequest = { showAdvancedSheet = false },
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
                Text("Advanced options", style = type.headlineSection, color = colors.inkPrimary)

                OutlinedTextField(
                    value = form.title,
                    onValueChange = { v -> onUpdateForm { it.copy(title = v) } },
                    label = { Text("Custom title (optional)", style = type.labelSmallUi) },
                    textStyle = type.bodyProse,
                    singleLine = true,
                    shape = shapes.compactRow,
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth(),
                )

                OutlinedTextField(
                    value = form.model,
                    onValueChange = { v -> onUpdateForm { it.copy(model = v) } },
                    label = { Text("Model ID override", style = type.labelSmallUi) },
                    textStyle = type.monoCode,
                    singleLine = true,
                    shape = shapes.compactRow,
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth(),
                )

                OutlinedTextField(
                    value = form.agent,
                    onValueChange = { v -> onUpdateForm { it.copy(agent = v) } },
                    label = { Text("Custom agent slug (optional)", style = type.labelSmallUi) },
                    textStyle = type.monoCode,
                    singleLine = true,
                    shape = shapes.compactRow,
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
                            label = { Text("Extra workspace folder", style = type.labelSmallUi) },
                            trailingIcon = {
                                IconButton(
                                    onClick = {
                                        showAdvancedSheet = false
                                        onBrowseExtraDir()
                                    },
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.FolderOpen,
                                        contentDescription = "Browse extra folder",
                                        tint = colors.signalCyan,
                                    )
                                }
                            },
                            textStyle = type.monoCode,
                            singleLine = true,
                            shape = shapes.compactRow,
                            colors = fieldColors,
                            modifier = Modifier.weight(1f),
                        )
                        Button(
                            onClick = onAddExtraDir,
                            shape = shapes.pill,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = colors.signalCyanDim,
                                contentColor = colors.signalCyan,
                            ),
                            elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                            modifier = Modifier.defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor),
                        ) {
                            Text("Add", style = type.labelUi)
                        }
                    }

                    if (form.addDirs.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(spacing.xs),
                            verticalArrangement = Arrangement.spacedBy(0.dp),
                        ) {
                            form.addDirs.forEach { dir ->
                                Box(
                                    modifier = Modifier
                                        .defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor)
                                        .clip(shapes.pill)
                                        .clickable { onRemoveExtraDir(dir) }
                                        .padding(vertical = 6.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .defaultMinSize(minHeight = 36.dp)
                                            .clip(shapes.pill)
                                            .background(colors.stratumRaised)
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
                }
                Spacer(modifier = Modifier.height(spacing.lg))
            }
        }
    }
}

@Composable
private fun GravityWellOrbitalEmblem(
    modifier: Modifier = Modifier,
) {
    val colors = GravityWellTheme.colors
    val primary = colors.signalCyan
    val violet = colors.signalViolet
    val core = colors.inkPrimary

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val strokeOuter = w * 0.065f
        val strokeInner = w * 0.055f

        drawArc(
            brush = Brush.linearGradient(listOf(primary, violet)),
            startAngle = 195f,
            sweepAngle = 290f,
            useCenter = false,
            topLeft = Offset(strokeOuter, strokeOuter),
            size = Size(w - strokeOuter * 2f, h - strokeOuter * 2f),
            style = Stroke(width = strokeOuter, cap = StrokeCap.Round),
        )
        drawArc(
            brush = Brush.linearGradient(listOf(violet, primary)),
            startAngle = 20f,
            sweepAngle = 240f,
            useCenter = false,
            topLeft = Offset(w * 0.24f, h * 0.24f),
            size = Size(w * 0.52f, h * 0.52f),
            style = Stroke(width = strokeInner, cap = StrokeCap.Round),
        )
        drawCircle(
            color = core,
            radius = w * 0.09f,
            center = Offset(w / 2f, h / 2f),
        )
    }
}
