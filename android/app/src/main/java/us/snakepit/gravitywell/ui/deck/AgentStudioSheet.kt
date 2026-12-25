package us.snakepit.gravitywell.ui.deck

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.SmartToy
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RichTooltip
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import us.snakepit.gravitywell.theme.GravityWellColors
import us.snakepit.gravitywell.theme.GravityWellTheme
import us.snakepit.gravitywell.ui.components.ExpressiveConnectedSegmentedBar
import us.snakepit.gravitywell.ui.components.ExpressiveLoadingSpinner
import us.snakepit.gravitywell.ui.console.formatModelDisplayName
import us.snakepit.gravitywell.ui.sessions.basenameOfPath

/**
 * Curated icons & accent tokens for custom agents across Agent Studio, Settings cards, and New Chat.
 */
object AgentVisualCatalog {
    data class IconChoice(val id: String, val label: String, val vector: ImageVector)
    data class ColorChoice(val id: String, val label: String)

    val icons: List<IconChoice> = listOf(
        IconChoice("robot", "Assistant", Icons.Rounded.SmartToy),
        IconChoice("rocket", "Release", Icons.Rounded.RocketLaunch),
        IconChoice("shield", "Security", Icons.Rounded.Shield),
        IconChoice("code", "Code", Icons.Rounded.Code),
        IconChoice("bug", "Debug", Icons.Rounded.BugReport),
        IconChoice("search", "Search", Icons.Rounded.Search),
        IconChoice("terminal", "Ops", Icons.Rounded.Terminal),
        IconChoice("sparkles", "Creative", Icons.Rounded.AutoAwesome),
        IconChoice("book", "Docs", Icons.AutoMirrored.Rounded.MenuBook),
        IconChoice("wrench", "Tools", Icons.Rounded.Build),
        IconChoice("analytics", "Analytics", Icons.Rounded.Insights),
        IconChoice("brain", "Planner", Icons.Rounded.Psychology),
    )

    val colors: List<ColorChoice> = listOf(
        ColorChoice("cyan", "Cyan"),
        ColorChoice("violet", "Violet"),
        ColorChoice("emerald", "Emerald"),
        ColorChoice("amber", "Amber"),
        ColorChoice("crimson", "Coral"),
    )

    fun iconFor(id: String): ImageVector =
        icons.firstOrNull { it.id == id.lowercase() }?.vector ?: Icons.Rounded.SmartToy

    fun accentPair(colorId: String, palette: GravityWellColors): Pair<Color, Color> =
        when (colorId.lowercase()) {
            "violet" -> palette.signalViolet to palette.signalVioletDim
            "emerald" -> palette.signalEmerald to palette.signalEmeraldDim
            "amber" -> palette.signalAmber to palette.signalAmberDim
            "crimson" -> palette.signalCrimson to palette.signalCrimsonDim
            else -> palette.signalCyan to palette.signalCyanDim
        }
}

@Composable
fun AgentAvatarBadge(
    iconId: String,
    colorId: String,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    iconSize: Dp = 20.dp,
) {
    val palette = GravityWellTheme.colors
    val shapes = GravityWellTheme.shapes
    val (fg, bg) = AgentVisualCatalog.accentPair(colorId, palette)

    Box(
        modifier = modifier
            .size(size)
            .clip(shapes.iconBox)
            .background(bg),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = AgentVisualCatalog.iconFor(iconId),
            contentDescription = null,
            tint = fg,
            modifier = Modifier.size(iconSize),
        )
    }
}

/**
 * Mobile-friendly tap-to-open rich tooltip button with 48dp touch target.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StudioHelpTooltipButton(
    title: String,
    body: String,
    modifier: Modifier = Modifier,
    contentDescription: String = "Learn more about $title",
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing
    val tooltipState = rememberTooltipState(isPersistent = true)
    val coroutineScope = rememberCoroutineScope()

    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(
            positioning = TooltipAnchorPosition.Above,
        ),
        tooltip = {
            RichTooltip(
                title = {
                    Text(
                        text = title,
                        style = type.labelUi,
                        color = colors.inkPrimary,
                    )
                },
                action = {
                    TextButton(onClick = { tooltipState.dismiss() }) {
                        Text("Got it", style = type.labelSmallUi, color = colors.signalCyan)
                    }
                },
                shape = shapes.md,
                colors = TooltipDefaults.richTooltipColors(
                    containerColor = colors.stratumRaised,
                    titleContentColor = colors.inkPrimary,
                    contentColor = colors.inkSecondary,
                    actionContentColor = colors.signalCyan,
                ),
            ) {
                Text(
                    text = body,
                    style = type.bodyCompact,
                    color = colors.inkSecondary,
                )
            }
        },
        state = tooltipState,
        modifier = modifier,
    ) {
        IconButton(
            onClick = { coroutineScope.launch { tooltipState.show() } },
            modifier = Modifier.defaultMinSize(
                minWidth = spacing.touchFloor,
                minHeight = spacing.touchFloor,
            ),
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.HelpOutline,
                contentDescription = contentDescription,
                tint = colors.inkMuted,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun StudioSectionHeader(
    step: String,
    title: String,
    subtitle: String,
    tooltipTitle: String,
    tooltipBody: String,
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.sm),
        ) {
            Box(
                modifier = Modifier
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(colors.signalCyanDim),
                contentAlignment = Alignment.Center,
            ) {
                Text(step, style = type.monoMicro, color = colors.signalCyan)
            }
            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(title, style = type.titleBar, color = colors.inkPrimary)
                Text(subtitle, style = type.bodyCompact, color = colors.inkSecondary)
            }
        }
        StudioHelpTooltipButton(
            title = tooltipTitle,
            body = tooltipBody,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AgentStudioSheet(
    form: AgentEditorFormState,
    availableSkills: List<SkillItemDto>,
    availableRules: List<RuleItemDto>,
    availableMcpServers: List<McpServerItemDto>,
    availableProjects: List<ProjectItemDto>,
    availableModels: List<EcosystemModelItemDto>,
    isMutating: Boolean,
    onUpdateForm: ((AgentEditorFormState) -> AgentEditorFormState) -> Unit,
    onApplyTemplate: (AgentStudioTemplate) -> Unit,
    onGenerateDraft: () -> Unit,
    onBrowseFolder: (AgentFolderPickerTarget) -> Unit,
    onSubmit: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing

    val derivedSlug = form.slug.trim().ifEmpty { ControlDeckValidation.slugifyAgentName(form.displayName) }
    val slugValid = ControlDeckValidation.isValidAgentSlug(derivedSlug)
    val teamProjectReady = form.scope != "team" ||
        form.projectPath.trim().isNotEmpty() ||
        form.workspace.trim().isNotEmpty()
    val canSubmit = slugValid && teamProjectReady && form.prompt.isNotBlank() && !isMutating && !form.isGeneratingDraft

    var showSlugField by remember(form.isEditingExisting) { mutableStateOf(form.isEditingExisting) }
    var showLaunchDefaults by remember(form.defaultModel, form.defaultThoughtLevel, form.defaultSandbox) {
        mutableStateOf(
            form.defaultModel.isNotBlank() || form.defaultThoughtLevel.isNotBlank() || form.defaultSandbox,
        )
    }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedContainerColor = colors.stratumWell,
        unfocusedContainerColor = colors.stratumWell,
        focusedBorderColor = colors.signalCyan,
        unfocusedBorderColor = colors.hairline,
        focusedTextColor = colors.inkPrimary,
        unfocusedTextColor = colors.inkPrimary,
    )

    val modelFamilies = remember(availableModels) {
        val base = availableModels.map { it.family.ifBlank { it.modelId }.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
        listOf("") + base
    }
    val thoughtOptions = remember {
        listOf("" to "Auto", "low" to "Low", "medium" to "Med", "high" to "High", "xhigh" to "Max")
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
                .verticalScroll(rememberScrollState())
                .padding(horizontal = spacing.xl, vertical = spacing.xs),
            verticalArrangement = Arrangement.spacedBy(spacing.lg),
        ) {
            // ── Header ───────────────────────────────────────────────────────
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = if (form.isEditingExisting) "Edit Agent" else "Agent Studio",
                        style = type.headlineSection,
                        color = colors.inkPrimary,
                    )
                    Text(
                        text = "Build a reusable AI specialist with its own goal, resources, and defaults.",
                        style = type.bodyCompact,
                        color = colors.inkSecondary,
                    )
                }
                StudioHelpTooltipButton(
                    title = "What is a Custom Agent?",
                    body = "A custom agent saves a persona, instructions, and attached folders/tools as a standard Antigravity Markdown file. Launch it in one tap from New Chat or Settings.",
                )
            }

            // ── Live Agent Preview Card ──────────────────────────────────────
            AgentStudioPreviewCard(
                form = form,
                effectiveSlug = derivedSlug,
            )

            // ── Quick-Start Templates (Create mode only) ─────────────────────
            if (!form.isEditingExisting) {
                Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "Start from a template (optional)",
                            style = type.labelUi,
                            color = colors.inkSecondary,
                        )
                        StudioHelpTooltipButton(
                            title = "Starter Templates",
                            body = "Tap any role below to pre-fill a proven icon, goal, and instruction set. You can edit every field or refine it with AI afterward.",
                        )
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(spacing.xs),
                    ) {
                        AGENT_STUDIO_TEMPLATES.forEach { tpl ->
                            val (fg, bg) = AgentVisualCatalog.accentPair(tpl.color, colors)
                            val active = form.displayName == tpl.displayName && form.icon == tpl.icon
                            Box(
                                modifier = Modifier
                                    .defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor)
                                    .clip(shapes.pill)
                                    .clickable { onApplyTemplate(tpl) }
                                    .padding(vertical = 4.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Row(
                                    modifier = Modifier
                                        .defaultMinSize(minHeight = 40.dp)
                                        .clip(shapes.pill)
                                        .background(if (active) bg else colors.stratumRaised)
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(
                                        imageVector = AgentVisualCatalog.iconFor(tpl.icon),
                                        contentDescription = null,
                                        tint = fg,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Text(
                                        text = tpl.label,
                                        style = type.labelSmallUi,
                                        color = if (active) fg else colors.inkPrimary,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            HorizontalDivider(thickness = spacing.hairlineWidth, color = colors.hairline)

            // ── Step 1: Identity & Scope ─────────────────────────────────────
            Column(verticalArrangement = Arrangement.spacedBy(spacing.md)) {
                StudioSectionHeader(
                    step = "1",
                    title = "Identity & scope",
                    subtitle = "Pick a name, icon, and who can use this agent",
                    tooltipTitle = "Personal vs. Team Agents",
                    tooltipBody = "'For Me' saves privately on this host (~/.gemini/antigravity-cli/agents/). 'For My Team' saves inside a project's .agents/agents/ folder so teammates get it via Git.",
                )

                // Name + Icon preview row
                OutlinedTextField(
                    value = form.displayName,
                    onValueChange = { v ->
                        onUpdateForm { cur ->
                            val nextSlug = if (!cur.isEditingExisting && !cur.slugManuallyEdited) {
                                ControlDeckValidation.slugifyAgentName(v)
                            } else {
                                cur.slug
                            }
                            cur.copy(displayName = v, slug = nextSlug)
                        }
                    },
                    singleLine = true,
                    textStyle = type.bodyProse,
                    label = { Text("Agent name", style = type.labelSmallUi, color = colors.inkSecondary) },
                    placeholder = { Text("e.g. Release Helper", style = type.bodyCompact, color = colors.inkMuted) },
                    shape = shapes.sm,
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth(),
                )

                // Compact Agent ID row (auto-generated from name, expandable for advanced edits)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(spacing.xs),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(
                            text = "CLI ID:",
                            style = type.labelSmallUi,
                            color = colors.inkSecondary,
                        )
                        Text(
                            text = derivedSlug.ifBlank { "auto-generated" },
                            style = type.monoCode,
                            color = if (derivedSlug.isNotBlank() && !slugValid) colors.signalCrimson else colors.signalCyan,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (!form.isEditingExisting) {
                            TextButton(
                                onClick = { showSlugField = !showSlugField },
                                modifier = Modifier.defaultMinSize(minHeight = spacing.touchFloor),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Edit,
                                    contentDescription = null,
                                    tint = colors.signalCyan,
                                    modifier = Modifier.size(14.dp),
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = if (showSlugField) "Hide ID" else "Customize",
                                    style = type.labelSmallUi,
                                    color = colors.signalCyan,
                                )
                            }
                        }
                        StudioHelpTooltipButton(
                            title = "Agent CLI ID (Slug)",
                            body = "Antigravity uses this filename-safe ID when launching `--agent <id>`. It is automatically generated from your Agent Name—lowercase letters, numbers, '-' and '_' only.",
                        )
                    }
                }

                AnimatedVisibility(visible = showSlugField) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        OutlinedTextField(
                            value = form.slug,
                            onValueChange = { v ->
                                if (!form.isEditingExisting) {
                                    onUpdateForm { it.copy(slug = v, slugManuallyEdited = true) }
                                }
                            },
                            readOnly = form.isEditingExisting,
                            singleLine = true,
                            textStyle = type.monoCode,
                            label = { Text("Agent slug", style = type.labelSmallUi, color = colors.inkSecondary) },
                            placeholder = { Text("release-helper", style = type.monoCode, color = colors.inkMuted) },
                            shape = shapes.sm,
                            colors = fieldColors,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (derivedSlug.isNotEmpty() && !slugValid) {
                            Text(
                                text = "Start with a lowercase letter or digit and use only a-z, 0-9, _ or - (max 64 chars).",
                                style = type.bodyCompact,
                                color = colors.signalCrimson,
                            )
                        }
                    }
                }

                // Icon Picker
                Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
                    Text("Icon & accent color", style = type.labelSmallUi, color = colors.inkSecondary)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(spacing.xs),
                    ) {
                        val (accentFg, accentBg) = AgentVisualCatalog.accentPair(form.color, colors)
                        AgentVisualCatalog.icons.forEach { choice ->
                            val selected = form.icon == choice.id
                            Box(
                                modifier = Modifier
                                    .size(spacing.touchFloor)
                                    .clip(shapes.iconBox)
                                    .background(if (selected) accentBg else colors.stratumRaised)
                                    .clickable(role = Role.RadioButton) {
                                        onUpdateForm { it.copy(icon = choice.id) }
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = choice.vector,
                                    contentDescription = "Icon ${choice.label}",
                                    tint = if (selected) accentFg else colors.inkSecondary,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                    // Color accent pills
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(spacing.xs),
                    ) {
                        AgentVisualCatalog.colors.forEach { choice ->
                            val (fg, bg) = AgentVisualCatalog.accentPair(choice.id, colors)
                            val selected = form.color == choice.id
                            Box(
                                modifier = Modifier
                                    .defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor)
                                    .clip(shapes.pill)
                                    .clickable(role = Role.RadioButton) {
                                        onUpdateForm { it.copy(color = choice.id) }
                                    }
                                    .padding(vertical = 6.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Row(
                                    modifier = Modifier
                                        .defaultMinSize(minHeight = 36.dp)
                                        .clip(shapes.pill)
                                        .background(if (selected) bg else colors.stratumRaised)
                                        .padding(horizontal = 12.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(10.dp)
                                            .clip(CircleShape)
                                            .background(fg),
                                    )
                                    Text(
                                        text = choice.label,
                                        style = type.labelSmallUi,
                                        color = if (selected) fg else colors.inkSecondary,
                                    )
                                }
                            }
                        }
                    }
                }

                // Scope Selector: For Me vs For My Team
                Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
                    Text("Availability", style = type.labelSmallUi, color = colors.inkSecondary)
                    val scopeOptions = remember {
                        listOf("personal" to "For Me", "team" to "For My Team")
                    }
                    val selectedScope = scopeOptions.firstOrNull { it.first == form.scope } ?: scopeOptions.first()
                    ExpressiveConnectedSegmentedBar(
                        options = scopeOptions,
                        selected = selectedScope,
                        label = { it.second },
                        enabled = !form.isEditingExisting,
                        unselectedContainerColor = colors.stratumRaised,
                        onSelect = { (scopeVal, _) ->
                            onUpdateForm { cur ->
                                cur.copy(
                                    scope = scopeVal,
                                    projectPath = if (scopeVal == "team" && cur.projectPath.isBlank()) {
                                        cur.workspace
                                    } else {
                                        cur.projectPath
                                    },
                                )
                            }
                        },
                    )
                    Text(
                        text = if (form.scope == "team") {
                            "Saved inside <project>/.agents/agents/${derivedSlug.ifBlank { "<slug>" }}.md so teammates can use it via Git."
                        } else {
                            "Saved privately on your host at ~/.gemini/antigravity-cli/agents/${derivedSlug.ifBlank { "<slug>" }}.md."
                        },
                        style = type.monoMicro,
                        color = colors.inkMuted,
                    )
                }

                // Team Project Picker when scope == "team"
                AnimatedVisibility(visible = form.scope == "team") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(shapes.cardRow)
                            .background(colors.stratumRaised)
                            .padding(spacing.md),
                        verticalArrangement = Arrangement.spacedBy(spacing.xs),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text("Team repository folder", style = type.labelUi, color = colors.inkPrimary)
                            Button(
                                onClick = { onBrowseFolder(AgentFolderPickerTarget.TEAM_PROJECT) },
                                enabled = !form.isEditingExisting,
                                shape = shapes.pill,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = colors.signalCyanDim,
                                    contentColor = colors.signalCyan,
                                    disabledContainerColor = colors.stratumWell,
                                    disabledContentColor = colors.inkMuted,
                                ),
                                elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
                                modifier = Modifier.defaultMinSize(minHeight = spacing.touchFloor),
                            ) {
                                Icon(Icons.Rounded.FolderOpen, null, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Browse", style = type.labelSmallUi)
                            }
                        }
                        if (availableProjects.isNotEmpty() && !form.isEditingExisting) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(spacing.xs),
                            ) {
                                availableProjects.forEach { proj ->
                                    val selected = form.projectPath == proj.path
                                    Box(
                                        modifier = Modifier
                                            .defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor)
                                            .clip(shapes.pill)
                                            .clickable {
                                                onUpdateForm {
                                                    it.copy(
                                                        projectPath = proj.path,
                                                        workspace = it.workspace.ifBlank { proj.path },
                                                    )
                                                }
                                            }
                                            .padding(vertical = 6.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .defaultMinSize(minHeight = 36.dp)
                                                .clip(shapes.pill)
                                                .background(if (selected) colors.signalCyanDim else colors.stratumBase)
                                                .padding(horizontal = 12.dp, vertical = 6.dp),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text(
                                                text = proj.name.ifBlank { basenameOfPath(proj.path) },
                                                style = type.labelSmallUi,
                                                color = if (selected) colors.signalCyan else colors.inkPrimary,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        Text(
                            text = form.projectPath.ifBlank { "No team repository chosen yet — tap Browse above." },
                            style = type.monoMicro,
                            color = if (form.projectPath.isBlank()) colors.signalAmber else colors.inkSecondary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            HorizontalDivider(thickness = spacing.hairlineWidth, color = colors.hairline)

            // ── Step 2: Goal & Draft with AI ─────────────────────────────────
            Column(verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
                StudioSectionHeader(
                    step = "2",
                    title = "Goal & AI drafting",
                    subtitle = "Describe what you want — let AI write the prompt",
                    tooltipTitle = "Draft with AI",
                    tooltipBody = "Describe your agent's job in plain English and tap 'Draft with AI'. Gravity Well runs a fast, read-only Gemini Helium prompt to generate a name, icon, summary, and detailed Markdown instructions you can review and edit.",
                )

                OutlinedTextField(
                    value = form.goal,
                    onValueChange = { v -> onUpdateForm { it.copy(goal = v) } },
                    minLines = 3,
                    maxLines = 5,
                    textStyle = type.bodyProse,
                    label = { Text("What should this agent accomplish?", style = type.labelSmallUi, color = colors.inkSecondary) },
                    placeholder = {
                        Text(
                            "e.g. Check my git diff before releases, run pytest, verify version bumps, and write crisp release notes.",
                            style = type.bodyCompact,
                            color = colors.inkMuted,
                        )
                    },
                    shape = shapes.sm,
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth(),
                )

                Button(
                    onClick = onGenerateDraft,
                    enabled = form.goal.isNotBlank() && !form.isGeneratingDraft && !isMutating,
                    shape = shapes.pill,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.signalVioletDim,
                        contentColor = colors.signalViolet,
                        disabledContainerColor = colors.stratumRaised,
                        disabledContentColor = colors.inkMuted,
                    ),
                    elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = spacing.touchFloor),
                ) {
                    if (form.isGeneratingDraft) {
                        ExpressiveLoadingSpinner(
                            size = 18.dp,
                            color = colors.signalViolet,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Drafting instructions with AI...", style = type.labelUi)
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Draft instructions with AI", style = type.labelUi)
                    }
                }

                if (!form.draftMessage.isNullOrBlank()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(shapes.compactRow)
                            .background(colors.signalEmeraldDim)
                            .padding(spacing.sm),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(spacing.xs),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = null,
                            tint = colors.signalEmerald,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = form.draftMessage,
                            style = type.bodyCompact,
                            color = colors.signalEmerald,
                        )
                    }
                }
            }

            HorizontalDivider(thickness = spacing.hairlineWidth, color = colors.hairline)

            // ── Step 3: Attached Resources ───────────────────────────────────
            Column(verticalArrangement = Arrangement.spacedBy(spacing.md)) {
                StudioSectionHeader(
                    step = "3",
                    title = "Resources (optional)",
                    subtitle = "Attach folders, skills, rules, and MCP tools",
                    tooltipTitle = "Attached Resources",
                    tooltipBody = "Attached folders automatically pre-fill when you launch a chat with this agent. Attached skills, rules, and MCP servers are included when drafting with AI and can be inserted directly into the instructions.",
                )

                // Primary project folder
                Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("Default project folder", style = type.labelSmallUi, color = colors.inkSecondary)
                        Row(horizontalArrangement = Arrangement.spacedBy(spacing.xs)) {
                            if (form.workspace.isNotBlank()) {
                                TextButton(
                                    onClick = { onUpdateForm { it.copy(workspace = "") } },
                                    modifier = Modifier.defaultMinSize(minHeight = 36.dp),
                                ) {
                                    Text("Clear", style = type.labelSmallUi, color = colors.inkSecondary)
                                }
                            }
                            Button(
                                onClick = { onBrowseFolder(AgentFolderPickerTarget.WORKSPACE) },
                                shape = shapes.pill,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = colors.signalCyanDim,
                                    contentColor = colors.signalCyan,
                                ),
                                elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
                                modifier = Modifier.defaultMinSize(minHeight = spacing.touchFloor),
                            ) {
                                Icon(Icons.Rounded.FolderOpen, null, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Browse", style = type.labelSmallUi)
                            }
                        }
                    }
                    if (availableProjects.isNotEmpty()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(spacing.xs),
                        ) {
                            availableProjects.forEach { proj ->
                                val selected = form.workspace == proj.path
                                Box(
                                    modifier = Modifier
                                        .defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor)
                                        .clip(shapes.pill)
                                        .clickable {
                                            onUpdateForm {
                                                it.copy(workspace = if (selected) "" else proj.path)
                                            }
                                        }
                                        .padding(vertical = 6.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .defaultMinSize(minHeight = 36.dp)
                                            .clip(shapes.pill)
                                            .background(if (selected) colors.signalCyanDim else colors.stratumRaised)
                                            .padding(horizontal = 12.dp, vertical = 6.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = proj.name.ifBlank { basenameOfPath(proj.path) },
                                            style = type.labelSmallUi,
                                            color = if (selected) colors.signalCyan else colors.inkPrimary,
                                        )
                                    }
                                }
                            }
                        }
                    }
                    if (form.workspace.isNotBlank()) {
                        Text(
                            text = form.workspace,
                            style = type.monoMicro,
                            color = colors.signalCyan,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                // Extra folders (--add-dir)
                Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("Extra context folders", style = type.labelSmallUi, color = colors.inkSecondary)
                        Button(
                            onClick = { onBrowseFolder(AgentFolderPickerTarget.EXTRA_DIR) },
                            shape = shapes.pill,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = colors.stratumRaised,
                                contentColor = colors.signalCyan,
                            ),
                            elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
                            modifier = Modifier.defaultMinSize(minHeight = spacing.touchFloor),
                        ) {
                            Icon(Icons.Rounded.Add, null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Add folder", style = type.labelSmallUi)
                        }
                    }
                    if (form.extraDirs.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(spacing.xs),
                            verticalArrangement = Arrangement.spacedBy(spacing.xs),
                        ) {
                            form.extraDirs.forEach { dir ->
                                Box(
                                    modifier = Modifier
                                        .defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor)
                                        .clip(shapes.pill)
                                        .clickable {
                                            onUpdateForm { it.copy(extraDirs = it.extraDirs - dir) }
                                        }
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
                                        Text(basenameOfPath(dir), style = type.monoMicro, color = colors.inkPrimary)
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

                // Skills toggle chips
                if (availableSkills.isNotEmpty()) {
                    ResourceMultiSelectChips(
                        label = "Skills (${form.skills.size} attached)",
                        items = availableSkills.map { it.slug to it.name.ifBlank { it.slug } },
                        selectedIds = form.skills,
                        onToggle = { slug ->
                            onUpdateForm { cur ->
                                val next = if (slug in cur.skills) cur.skills - slug else cur.skills + slug
                                cur.copy(skills = next)
                            }
                        },
                    )
                }

                // Rules toggle chips
                if (availableRules.isNotEmpty()) {
                    ResourceMultiSelectChips(
                        label = "Rules (${form.rules.size} attached)",
                        items = availableRules.map { it.slug to it.filename.ifBlank { it.slug } },
                        selectedIds = form.rules,
                        onToggle = { slug ->
                            onUpdateForm { cur ->
                                val next = if (slug in cur.rules) cur.rules - slug else cur.rules + slug
                                cur.copy(rules = next)
                            }
                        },
                    )
                }

                // MCP servers toggle chips
                if (availableMcpServers.isNotEmpty()) {
                    ResourceMultiSelectChips(
                        label = "MCP tools (${form.mcpServers.size} attached)",
                        items = availableMcpServers.map { it.name to it.name },
                        selectedIds = form.mcpServers,
                        onToggle = { name ->
                            onUpdateForm { cur ->
                                val next = if (name in cur.mcpServers) cur.mcpServers - name else cur.mcpServers + name
                                cur.copy(mcpServers = next)
                            }
                        },
                    )
                }
            }

            HorizontalDivider(thickness = spacing.hairlineWidth, color = colors.hairline)

            // ── Step 4: Instructions & Launch Defaults ───────────────────────
            Column(verticalArrangement = Arrangement.spacedBy(spacing.md)) {
                StudioSectionHeader(
                    step = "4",
                    title = "Instructions & defaults",
                    subtitle = "Fine-tune how this agent behaves when launched",
                    tooltipTitle = "System Instructions",
                    tooltipBody = "These Markdown instructions are sent to Antigravity whenever you start a chat with this agent. Clear bullet points, concrete steps, and boundaries produce the best results.",
                )

                OutlinedTextField(
                    value = form.description,
                    onValueChange = { v -> onUpdateForm { it.copy(description = v) } },
                    singleLine = true,
                    textStyle = type.bodyProse,
                    label = { Text("Short summary (optional)", style = type.labelSmallUi, color = colors.inkSecondary) },
                    placeholder = { Text("Shown on agent cards and in New Chat", style = type.bodyCompact, color = colors.inkMuted) },
                    shape = shapes.sm,
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth(),
                )

                val hasAttachedRefs = form.skills.isNotEmpty() || form.rules.isNotEmpty() || form.mcpServers.isNotEmpty()
                if (hasAttachedRefs) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        TextButton(
                            onClick = {
                                val guideBlock = buildAttachedResourcesMarkdown(
                                    skills = form.skills,
                                    rules = form.rules,
                                    mcpServers = form.mcpServers,
                                )
                                onUpdateForm { cur ->
                                    val base = cur.prompt.trimEnd()
                                    val nextPrompt = if (base.isEmpty()) guideBlock else "$base\n\n$guideBlock"
                                    cur.copy(prompt = nextPrompt)
                                }
                            },
                            modifier = Modifier.defaultMinSize(minHeight = spacing.touchFloor),
                        ) {
                            Icon(Icons.Rounded.Add, null, tint = colors.signalCyan, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Insert resource guide into instructions", style = type.labelSmallUi, color = colors.signalCyan)
                        }
                    }
                }

                OutlinedTextField(
                    value = form.prompt,
                    onValueChange = { v -> onUpdateForm { it.copy(prompt = v) } },
                    minLines = 6,
                    maxLines = 12,
                    textStyle = type.monoCode,
                    label = { Text("System instructions (Markdown)", style = type.labelSmallUi, color = colors.inkSecondary) },
                    placeholder = {
                        Text(
                            "Write clear instructions here, or tap 'Draft instructions with AI' above.",
                            style = type.bodyCompact,
                            color = colors.inkMuted,
                        )
                    },
                    shape = shapes.sm,
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth(),
                )

                // Collapsible Launch Defaults
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = spacing.touchFloor)
                        .clip(shapes.compactRow)
                        .background(colors.stratumRaised)
                        .clickable { showLaunchDefaults = !showLaunchDefaults }
                        .padding(start = spacing.md, end = spacing.xs, top = spacing.xs, bottom = spacing.xs),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Rounded.Tune, null, tint = colors.inkSecondary, modifier = Modifier.size(18.dp))
                        Text("Launch defaults (optional)", style = type.labelUi, color = colors.inkPrimary)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        StudioHelpTooltipButton(
                            title = "Launch Defaults",
                            body = "When you pick this agent in New Chat, Gravity Well automatically pre-selects its default model, thinking effort, and sandbox toggle. You can always override them per chat.",
                        )
                        Icon(
                            imageVector = if (showLaunchDefaults) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = if (showLaunchDefaults) "Hide launch defaults" else "Show launch defaults",
                            tint = colors.inkMuted,
                            modifier = Modifier.padding(end = spacing.sm),
                        )
                    }
                }

                AnimatedVisibility(visible = showLaunchDefaults) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(shapes.cardRow)
                            .background(colors.stratumWell)
                            .padding(spacing.md),
                        verticalArrangement = Arrangement.spacedBy(spacing.md),
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
                            Text("Default model", style = type.labelSmallUi, color = colors.inkSecondary)
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(spacing.xs),
                                verticalArrangement = Arrangement.spacedBy(0.dp),
                            ) {
                                modelFamilies.forEach { m ->
                                    val selected = form.defaultModel == m
                                    Box(
                                        modifier = Modifier
                                            .defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor)
                                            .clip(shapes.pill)
                                            .clickable { onUpdateForm { it.copy(defaultModel = m) } }
                                            .padding(vertical = 6.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .defaultMinSize(minHeight = 36.dp)
                                                .clip(shapes.pill)
                                                .background(if (selected) colors.signalCyanDim else colors.stratumRaised)
                                                .padding(horizontal = 12.dp, vertical = 6.dp),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text(
                                                text = if (m.isBlank()) "Host default" else formatModelDisplayName(m),
                                                style = type.labelSmallUi,
                                                color = if (selected) colors.signalCyan else colors.inkPrimary,
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
                            Text("Thinking effort", style = type.labelSmallUi, color = colors.inkSecondary)
                            val selectedThought = thoughtOptions.firstOrNull { it.first == form.defaultThoughtLevel } ?: thoughtOptions.first()
                            ExpressiveConnectedSegmentedBar(
                                options = thoughtOptions,
                                selected = selectedThought,
                                label = { it.second },
                                unselectedContainerColor = colors.stratumRaised,
                                onSelect = { (lvl, _) -> onUpdateForm { it.copy(defaultThoughtLevel = lvl) } },
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Run in sandbox by default", style = type.labelUi, color = colors.inkPrimary)
                                Text(
                                    text = "Starts chats with --sandbox enabled for safer command execution.",
                                    style = type.bodyCompact,
                                    color = colors.inkSecondary,
                                )
                            }
                            Switch(
                                checked = form.defaultSandbox,
                                onCheckedChange = { checked -> onUpdateForm { it.copy(defaultSandbox = checked) } },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = colors.inkInverse,
                                    checkedTrackColor = colors.signalCyan,
                                    uncheckedThumbColor = colors.inkSecondary,
                                    uncheckedTrackColor = colors.stratumRaised,
                                ),
                            )
                        }
                    }
                }
            }

            // ── Error or Helpful Readiness Hint ──────────────────────────────
            if (!form.formError.isNullOrBlank()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(shapes.compactRow)
                        .background(colors.signalCrimsonDim)
                        .padding(spacing.md),
                ) {
                    Text(form.formError, style = type.bodyCompact, color = colors.signalCrimson)
                }
            } else if (!canSubmit && !isMutating && !form.isGeneratingDraft) {
                val missing = buildList {
                    if (!slugValid) add("give your agent a name")
                    if (!teamProjectReady) add("pick a team repository folder")
                    if (form.prompt.isBlank()) add("add instructions (or tap Draft with AI)")
                }
                if (missing.isNotEmpty()) {
                    Text(
                        text = "To save: ${missing.joinToString(", ")}.",
                        style = type.bodyCompact,
                        color = colors.inkMuted,
                    )
                }
            }

            // ── Footer CTA Buttons ───────────────────────────────────────────
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(spacing.sm),
            ) {
                Button(
                    onClick = onDismiss,
                    enabled = !isMutating,
                    shape = shapes.pill,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.stratumRaised,
                        contentColor = colors.inkSecondary,
                        disabledContainerColor = colors.stratumWell,
                        disabledContentColor = colors.inkMuted,
                    ),
                    elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = spacing.touchFloor),
                ) {
                    Text("Cancel", style = type.labelUi)
                }
                Button(
                    onClick = onSubmit,
                    enabled = canSubmit,
                    shape = shapes.pill,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.signalCyan,
                        contentColor = colors.inkInverse,
                        disabledContainerColor = colors.stratumRaised,
                        disabledContentColor = colors.inkMuted,
                    ),
                    elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = spacing.touchFloor),
                ) {
                    if (isMutating) {
                        ExpressiveLoadingSpinner(
                            size = 18.dp,
                            color = colors.inkInverse,
                        )
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(
                        text = if (form.isEditingExisting) "Save changes" else "Create agent",
                        style = type.labelUi,
                    )
                }
            }

            Spacer(modifier = Modifier.height(spacing.lg))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AgentStudioPreviewCard(
    form: AgentEditorFormState,
    effectiveSlug: String,
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing
    val (fg, bg) = AgentVisualCatalog.accentPair(form.color, colors)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shapes.cardExpressive)
            .background(colors.stratumRaised)
            .padding(spacing.lg),
        verticalArrangement = Arrangement.spacedBy(spacing.sm),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.md),
        ) {
            AgentAvatarBadge(
                iconId = form.icon,
                colorId = form.color,
                size = 44.dp,
                iconSize = 22.dp,
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(spacing.xs),
                ) {
                    Text(
                        text = form.displayName.trim().ifBlank { "Untitled Agent" },
                        style = type.titleBar,
                        color = colors.inkPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Box(
                        modifier = Modifier
                            .clip(shapes.pill)
                            .background(bg)
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = if (form.scope == "team") "For My Team" else "For Me",
                            style = type.monoMicro,
                            color = fg,
                        )
                    }
                }
                Text(
                    text = form.goal.trim()
                        .ifBlank { form.description.trim() }
                        .ifBlank { "Add a goal below to preview your agent card." },
                    style = type.bodyCompact,
                    color = colors.inkSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        val badges = buildList {
            if (effectiveSlug.isNotBlank()) add("@$effectiveSlug")
            if (form.workspace.isNotBlank()) add(basenameOfPath(form.workspace))
            if (form.skills.isNotEmpty()) add("${form.skills.size} skill${if (form.skills.size == 1) "" else "s"}")
            if (form.rules.isNotEmpty()) add("${form.rules.size} rule${if (form.rules.size == 1) "" else "s"}")
            if (form.mcpServers.isNotEmpty()) add("${form.mcpServers.size} MCP")
            if (form.defaultSandbox) add("Sandbox")
        }
        if (badges.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                badges.forEach { label ->
                    Box(
                        modifier = Modifier
                            .clip(shapes.pill)
                            .background(colors.stratumRaised)
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                    ) {
                        Text(label, style = type.monoMicro, color = colors.inkSecondary)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ResourceMultiSelectChips(
    label: String,
    items: List<Pair<String, String>>,
    selectedIds: List<String>,
    onToggle: (String) -> Unit,
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing

    Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
        Text(label, style = type.labelSmallUi, color = colors.inkSecondary)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(spacing.xs),
            verticalArrangement = Arrangement.spacedBy(spacing.xs),
        ) {
            items.forEach { (id, display) ->
                val selected = id in selectedIds
                Box(
                    modifier = Modifier
                        .defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor)
                        .clip(shapes.pill)
                        .clickable { onToggle(id) }
                        .padding(vertical = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(
                        modifier = Modifier
                            .defaultMinSize(minHeight = 36.dp)
                            .clip(shapes.pill)
                            .background(if (selected) colors.signalCyanDim else colors.stratumRaised)
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (selected) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = null,
                                tint = colors.signalCyan,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                        Text(
                            text = display,
                            style = type.labelSmallUi,
                            color = if (selected) colors.signalCyan else colors.inkPrimary,
                        )
                    }
                }
            }
        }
    }
}

internal fun buildAttachedResourcesMarkdown(
    skills: List<String>,
    rules: List<String>,
    mcpServers: List<String>,
): String = buildString {
    appendLine("## Attached Resources")
    if (skills.isNotEmpty()) {
        appendLine("- **Skills to follow:** ${skills.joinToString(", ") { "`$it`" }}")
    }
    if (rules.isNotEmpty()) {
        appendLine("- **Rules to enforce:** ${rules.joinToString(", ") { "`$it`" }}")
    }
    if (mcpServers.isNotEmpty()) {
        appendLine("- **MCP servers to use when helpful:** ${mcpServers.joinToString(", ") { "`$it`" }}")
    }
}.trimEnd()
