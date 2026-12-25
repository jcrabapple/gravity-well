package us.snakepit.gravitywell.ui.deck

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.MoreVert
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
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import us.snakepit.gravitywell.theme.GravityWellTheme
import us.snakepit.gravitywell.ui.components.ExpressiveDropdownMenu
import us.snakepit.gravitywell.ui.components.groupedItemShape

@Composable
fun DiscoverPluginCard(
    item: DiscoverPluginItemDto,
    isMutating: Boolean,
    onInstallDiscovered: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(shapes.cardRow)
            .background(colors.stratumBase)
            .padding(spacing.md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.xs),
            ) {
                Text(item.displayName.ifBlank { item.name }, style = type.labelUi, color = colors.inkPrimary)
                Box(
                    modifier = Modifier
                        .clip(shapes.pill)
                        .background(colors.stratumRaised)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text(item.marketplace, style = type.monoMicro, color = colors.inkSecondary)
                }
            }
            if (item.description.isNotBlank()) {
                Text(
                    text = item.description,
                    style = type.bodyCompact,
                    color = colors.inkSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(modifier = Modifier.width(spacing.sm))
        if (item.installed) {
            Box(
                modifier = Modifier
                    .clip(shapes.pill)
                    .background(colors.signalEmeraldDim)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            ) {
                Text("Installed", style = type.labelSmallUi, color = colors.signalEmerald)
            }
        } else {
            Button(
                onClick = { onInstallDiscovered(item.installTarget.ifBlank { item.name }) },
                enabled = !isMutating,
                shape = shapes.pill,
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.signalCyanDim,
                    contentColor = colors.signalCyan,
                    disabledContainerColor = colors.stratumRaised,
                    disabledContentColor = colors.inkMuted,
                ),
                elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                modifier = Modifier.defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor),
            ) {
                Text("Install", style = type.labelSmallUi)
            }
        }
    }
}

@Composable
fun DiscoverPluginsSection(
    items: List<DiscoverPluginItemDto>,
    isMutating: Boolean,
    onInstallDiscovered: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (items.isEmpty()) return
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val spacing = GravityWellTheme.spacing

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(spacing.sm),
    ) {
        Text("Discover plugins", style = type.titleBar, color = colors.inkPrimary)
        items.forEach { item ->
            DiscoverPluginCard(
                item = item,
                isMutating = isMutating,
                onInstallDiscovered = onInstallDiscovered,
            )
        }
    }
}

@Composable
fun SkillItemCard(
    skill: SkillItemDto,
    isMutating: Boolean,
    onEditSkill: (SkillItemDto) -> Unit,
    onDeleteSkill: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing
    var menuExpanded by remember(skill.slug) { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shapes.cardRow)
            .background(colors.stratumBase)
            .padding(start = spacing.md, end = spacing.xs, top = spacing.sm, bottom = spacing.md),
        verticalArrangement = Arrangement.spacedBy(spacing.xs),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.xs),
                modifier = Modifier.weight(1f),
            ) {
                Text(
                    text = skill.name.ifBlank { skill.slug },
                    style = type.labelUi,
                    color = colors.inkPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Box(
                    modifier = Modifier
                        .clip(shapes.pill)
                        .background(if (skill.editable) colors.signalCyanDim else colors.stratumRaised)
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = skill.source,
                        style = type.monoMicro,
                        color = if (skill.editable) colors.signalCyan else colors.inkSecondary,
                    )
                }
            }
            if (skill.editable) {
                Box {
                    IconButton(
                        onClick = { menuExpanded = true },
                        enabled = !isMutating,
                        modifier = Modifier.defaultMinSize(
                            minWidth = spacing.touchFloor,
                            minHeight = spacing.touchFloor,
                        ),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MoreVert,
                            contentDescription = "Skill actions for ${skill.name.ifBlank { skill.slug }}",
                            tint = colors.inkSecondary,
                        )
                    }
                    ExpressiveDropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false },
                    ) {
                        DropdownMenuItem(
                            text = { Text("Edit skill", style = type.bodyCompact, color = colors.inkPrimary) },
                            onClick = {
                                menuExpanded = false
                                onEditSkill(skill)
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Delete skill", style = type.bodyCompact, color = colors.signalCrimson) },
                            onClick = {
                                menuExpanded = false
                                onDeleteSkill(skill.slug)
                            },
                        )
                    }
                }
            } else {
                Spacer(modifier = Modifier.width(spacing.sm))
            }
        }
        if (skill.description.isNotBlank()) {
            Text(
                text = skill.description,
                style = type.bodyCompact,
                color = colors.inkSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(end = spacing.sm),
            )
        }
    }
}

@Composable
fun RuleItemCard(
    rule: RuleItemDto,
    isMutating: Boolean,
    onEditRule: (RuleItemDto) -> Unit,
    onDeleteRule: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing
    var menuExpanded by remember(rule.slug) { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shapes.cardRow)
            .background(colors.stratumBase)
            .padding(start = spacing.md, end = spacing.xs, top = spacing.sm, bottom = spacing.md),
        verticalArrangement = Arrangement.spacedBy(spacing.xs),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.xs),
                modifier = Modifier.weight(1f),
            ) {
                Text(
                    text = rule.filename.ifBlank { rule.slug },
                    style = type.monoCode,
                    color = colors.inkPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Text(rule.scope, style = type.monoMicro, color = colors.inkMuted)
            }
            Box {
                IconButton(
                    onClick = { menuExpanded = true },
                    enabled = !isMutating,
                    modifier = Modifier.defaultMinSize(
                        minWidth = spacing.touchFloor,
                        minHeight = spacing.touchFloor,
                    ),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MoreVert,
                        contentDescription = "Rule actions for ${rule.filename.ifBlank { rule.slug }}",
                        tint = colors.inkSecondary,
                    )
                }
                ExpressiveDropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                ) {
                    DropdownMenuItem(
                        text = { Text("Edit rule", style = type.bodyCompact, color = colors.inkPrimary) },
                        onClick = {
                            menuExpanded = false
                            onEditRule(rule)
                        },
                    )
                    if (rule.slug != "gemini-global") {
                        DropdownMenuItem(
                            text = { Text("Delete rule", style = type.bodyCompact, color = colors.signalCrimson) },
                            onClick = {
                                menuExpanded = false
                                onDeleteRule(rule.slug)
                            },
                        )
                    }
                }
            }
        }
        if (rule.content.isNotBlank()) {
            Text(
                text = rule.content,
                style = type.monoMicro,
                color = colors.inkSecondary,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(end = spacing.sm),
            )
        }
    }
}

@Composable
fun HooksSummaryCard(
    hooks: List<HookItemDto>,
    modifier: Modifier = Modifier,
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shapes.cardRow)
            .background(colors.stratumBase)
            .padding(spacing.md),
        verticalArrangement = Arrangement.spacedBy(spacing.sm),
    ) {
        Text("Hooks (${hooks.size})", style = type.titleBar, color = colors.inkPrimary)
        if (hooks.isEmpty()) {
            Text("No hooks configured in hooks.json.", style = type.bodyCompact, color = colors.inkMuted)
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                hooks.forEachIndexed { index, hook ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(
                                groupedItemShape(
                                    index = index,
                                    count = hooks.size,
                                    outerRadius = 14.dp,
                                    innerRadius = 6.dp,
                                ),
                            )
                            .background(colors.stratumRaised)
                            .padding(spacing.sm),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text("${hook.event} · ${hook.matcher}", style = type.monoMicro, color = colors.signalCyan)
                        Text(
                            text = hook.command.ifBlank { "(${hook.type})" },
                            style = type.monoCode,
                            color = colors.inkPrimary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun ProjectsSummaryCard(
    projects: List<ProjectItemDto>,
    modifier: Modifier = Modifier,
) {
    if (projects.isEmpty()) return
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shapes.cardRow)
            .background(colors.stratumBase)
            .padding(spacing.md),
        verticalArrangement = Arrangement.spacedBy(spacing.sm),
    ) {
        Text("Projects (${projects.size})", style = type.titleBar, color = colors.inkPrimary)
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            projects.forEachIndexed { index, proj ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(
                            groupedItemShape(
                                index = index,
                                count = projects.size,
                                outerRadius = 14.dp,
                                innerRadius = 6.dp,
                            ),
                        )
                        .background(colors.stratumRaised)
                        .padding(spacing.sm),
                ) {
                    Text(proj.name, style = type.labelUi, color = colors.inkPrimary)
                    Text(proj.path, style = type.monoMicro, color = colors.inkSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
fun SkillsRulesHooksSection(
    skills: List<SkillItemDto>,
    rules: List<RuleItemDto>,
    hooks: List<HookItemDto>,
    projects: List<ProjectItemDto>,
    isMutating: Boolean,
    onNewSkill: () -> Unit,
    onEditSkill: (SkillItemDto) -> Unit,
    onDeleteSkill: (String) -> Unit,
    onNewRule: () -> Unit,
    onEditRule: (RuleItemDto) -> Unit,
    onDeleteRule: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(spacing.lg),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Skills (${skills.size})", style = type.titleBar, color = colors.inkPrimary)
                Button(
                    onClick = onNewSkill,
                    shape = shapes.pill,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.signalCyanDim,
                        contentColor = colors.signalCyan,
                    ),
                    elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                    modifier = Modifier.defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor),
                ) {
                    Icon(Icons.Rounded.Add, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("New skill", style = type.labelUi)
                }
            }
            if (skills.isEmpty()) {
                Text("No skills found in ~/.gemini/skills or ~/.agents/skills.", style = type.bodyCompact, color = colors.inkMuted)
            } else {
                skills.forEach { skill ->
                    SkillItemCard(
                        skill = skill,
                        isMutating = isMutating,
                        onEditSkill = onEditSkill,
                        onDeleteSkill = onDeleteSkill,
                    )
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Rules & GEMINI.md (${rules.size})", style = type.titleBar, color = colors.inkPrimary)
                Button(
                    onClick = onNewRule,
                    shape = shapes.pill,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.signalCyanDim,
                        contentColor = colors.signalCyan,
                    ),
                    elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                    modifier = Modifier.defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor),
                ) {
                    Icon(Icons.Rounded.Add, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("New rule", style = type.labelUi)
                }
            }
            if (rules.isEmpty()) {
                Text("No global rules configured in ~/.gemini/rules/ or GEMINI.md.", style = type.bodyCompact, color = colors.inkMuted)
            } else {
                rules.forEach { rule ->
                    RuleItemCard(
                        rule = rule,
                        isMutating = isMutating,
                        onEditRule = onEditRule,
                        onDeleteRule = onDeleteRule,
                    )
                }
            }
        }

        HooksSummaryCard(hooks = hooks)
        ProjectsSummaryCard(projects = projects)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AntigravityCliSettingsPanel(
    cliSettings: CliSettingsValuesDto,
    isMutating: Boolean,
    onToggleBool: (key: String, enabled: Boolean) -> Unit,
    onSelectEnum: (key: String, value: String) -> Unit,
    modifier: Modifier = Modifier,
    previewFeaturesEnabled: Boolean = false,
    promptCompletionEnabled: Boolean = false,
    onToggleAllowlistedSetting: ((key: String, enabled: Boolean) -> Unit)? = null,
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shapes.cardExpressive)
            .background(colors.stratumBase)
            .padding(spacing.lg),
        verticalArrangement = Arrangement.spacedBy(spacing.md),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("Antigravity preferences", style = type.titleBar, color = colors.inkPrimary)
            Text(
                text = "Synced safely with ~/.gemini/antigravity-cli/settings.json",
                style = type.bodyCompact,
                color = colors.inkSecondary,
            )
        }

        // Enum pickers
        CliEnumSettingRow(
            title = "Default execution mode",
            selected = cliSettings.agentMode,
            options = listOf("" to "Ask", "accept-edits" to "Accept edits", "auto" to "Auto", "plan" to "Plan"),
            enabled = !isMutating,
            onSelect = { onSelectEnum("agentMode", it) },
        )
        CliEnumSettingRow(
            title = "Tool permission preset",
            selected = cliSettings.toolPermission,
            options = listOf(
                "request-review" to "Review",
                "proceed-in-sandbox" to "Sandbox",
                "always-proceed" to "Auto",
                "strict" to "Strict",
            ),
            enabled = !isMutating,
            onSelect = { onSelectEnum("toolPermission", it) },
        )
        CliEnumSettingRow(
            title = "Artifact review policy",
            selected = cliSettings.artifactReviewPolicy,
            options = listOf(
                "asks-for-review" to "Ask review",
                "agent-decides" to "Agent decides",
                "always-proceed" to "Always proceed",
            ),
            enabled = !isMutating,
            onSelect = { onSelectEnum("artifactReviewPolicy", it) },
        )
        CliEnumSettingRow(
            title = "Queued messages behavior",
            selected = cliSettings.queuedMessages,
            options = listOf("queue" to "Queue", "send-immediately" to "Interrupt"),
            enabled = !isMutating,
            onSelect = { onSelectEnum("queuedMessages", it) },
        )
        CliEnumSettingRow(
            title = "Verbosity",
            selected = cliSettings.verbosity,
            options = listOf("low" to "Low", "medium" to "Medium", "high" to "High"),
            enabled = !isMutating,
            onSelect = { onSelectEnum("verbosity", it) },
        )

        HorizontalDivider(thickness = spacing.hairlineWidth, color = colors.hairline)

        val toggles = buildList<Pair<Triple<String, String, Boolean>, (Boolean) -> Unit>> {
            if (onToggleAllowlistedSetting != null) {
                add(
                    Triple(ControlDeckValidation.KEY_PREVIEW_FEATURES, "Preview features", previewFeaturesEnabled) to
                        { checked -> onToggleAllowlistedSetting(ControlDeckValidation.KEY_PREVIEW_FEATURES, checked) },
                )
                add(
                    Triple(ControlDeckValidation.KEY_ENABLE_PROMPT_COMPLETION, "Prompt completion", promptCompletionEnabled) to
                        { checked -> onToggleAllowlistedSetting(ControlDeckValidation.KEY_ENABLE_PROMPT_COMPLETION, checked) },
                )
            }
            add(
                Triple("enableTerminalSandbox", "Terminal sandbox", cliSettings.enableTerminalSandbox) to
                    { checked -> onToggleBool("enableTerminalSandbox", checked) },
            )
            add(
                Triple("allowNonWorkspaceAccess", "Allow non-workspace access", cliSettings.allowNonWorkspaceAccess) to
                    { checked -> onToggleBool("allowNonWorkspaceAccess", checked) },
            )
            add(
                Triple("useG1Credits", "Use AI Credits overflow", cliSettings.useG1Credits) to
                    { checked -> onToggleBool("useG1Credits", checked) },
            )
            add(
                Triple("notifications", "Host CLI notifications", cliSettings.notifications) to
                    { checked -> onToggleBool("notifications", checked) },
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            toggles.forEachIndexed { index, (meta, handler) ->
                val (_, label, checked) = meta
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = spacing.touchFloor)
                        .clip(
                            groupedItemShape(
                                index = index,
                                count = toggles.size,
                                outerRadius = 18.dp,
                                innerRadius = 6.dp,
                            ),
                        )
                        .background(colors.stratumRaised)
                        .padding(horizontal = spacing.md, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(label, style = type.bodyCompact, color = colors.inkPrimary, modifier = Modifier.weight(1f))
                    Switch(
                        checked = checked,
                        enabled = !isMutating,
                        onCheckedChange = handler,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = colors.inkInverse,
                            checkedTrackColor = colors.signalCyan,
                            uncheckedThumbColor = colors.inkSecondary,
                            uncheckedTrackColor = colors.stratumWell,
                        ),
                    )
                }
            }
        }

        Text(
            text = "Security and authentication keys stay locked on the host.",
            style = type.labelSmallUi,
            color = colors.inkMuted,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CliEnumSettingRow(
    title: String,
    selected: String,
    options: List<Pair<String, String>>,
    enabled: Boolean,
    onSelect: (String) -> Unit,
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing

    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, style = type.labelSmallUi, color = colors.inkSecondary)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(spacing.xs),
            verticalArrangement = Arrangement.spacedBy(0.dp),
        ) {
            options.forEach { (value, label) ->
                val active = selected == value
                Box(
                    modifier = Modifier
                        .defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor)
                        .clip(shapes.pill)
                        .clickable(enabled = enabled) { onSelect(value) }
                        .padding(vertical = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .defaultMinSize(minHeight = 36.dp)
                            .clip(shapes.pill)
                            .background(if (active) colors.signalCyanDim else colors.stratumRaised)
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label,
                            style = type.labelSmallUi,
                            color = if (active) colors.signalCyan else colors.inkSecondary,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SkillEditorSheet(
    form: SkillEditorFormState,
    isMutating: Boolean,
    onUpdateForm: ((SkillEditorFormState) -> SkillEditorFormState) -> Unit,
    onSubmit: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing
    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedContainerColor = colors.stratumWell,
        unfocusedContainerColor = colors.stratumWell,
        focusedBorderColor = colors.signalCyan,
        unfocusedBorderColor = colors.hairline,
        focusedTextColor = colors.inkPrimary,
        unfocusedTextColor = colors.inkPrimary,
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
            Text(
                text = if (form.isEditingExisting) "Edit skill" else "New skill",
                style = type.headlineSection,
                color = colors.inkPrimary,
            )
            OutlinedTextField(
                value = form.slug,
                onValueChange = { v -> onUpdateForm { it.copy(slug = v) } },
                enabled = !form.isEditingExisting,
                label = { Text("Skill slug (e.g. code-review)", style = type.labelSmallUi) },
                singleLine = true,
                textStyle = type.monoCode,
                shape = shapes.sm,
                colors = fieldColors,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = form.description,
                onValueChange = { v -> onUpdateForm { it.copy(description = v) } },
                label = { Text("Description", style = type.labelSmallUi) },
                singleLine = true,
                textStyle = type.bodyCompact,
                shape = shapes.sm,
                colors = fieldColors,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = form.content,
                onValueChange = { v -> onUpdateForm { it.copy(content = v) } },
                label = { Text("SKILL.md instructions", style = type.labelSmallUi) },
                minLines = 6,
                maxLines = 12,
                textStyle = type.monoCode,
                shape = shapes.sm,
                colors = fieldColors,
                modifier = Modifier.fillMaxWidth(),
            )
            Button(
                onClick = onSubmit,
                enabled = !isMutating && form.slug.isNotBlank() && form.content.isNotBlank(),
                shape = shapes.pill,
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.signalCyan,
                    contentColor = colors.inkInverse,
                ),
                modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = spacing.touchFloor),
            ) {
                Text("Save skill", style = type.labelUi)
            }
            Spacer(modifier = Modifier.height(spacing.md))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RuleEditorSheet(
    form: RuleEditorFormState,
    isMutating: Boolean,
    onUpdateForm: ((RuleEditorFormState) -> RuleEditorFormState) -> Unit,
    onSubmit: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing
    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedContainerColor = colors.stratumWell,
        unfocusedContainerColor = colors.stratumWell,
        focusedBorderColor = colors.signalCyan,
        unfocusedBorderColor = colors.hairline,
        focusedTextColor = colors.inkPrimary,
        unfocusedTextColor = colors.inkPrimary,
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
            Text(
                text = if (form.isEditingExisting) "Edit rule" else "New rule",
                style = type.headlineSection,
                color = colors.inkPrimary,
            )
            OutlinedTextField(
                value = form.slug,
                onValueChange = { v -> onUpdateForm { it.copy(slug = v) } },
                enabled = !form.isEditingExisting,
                label = { Text("Rule slug (e.g. coding-style)", style = type.labelSmallUi) },
                singleLine = true,
                textStyle = type.monoCode,
                shape = shapes.sm,
                colors = fieldColors,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = form.content,
                onValueChange = { v -> onUpdateForm { it.copy(content = v) } },
                label = { Text("Markdown rule instructions", style = type.labelSmallUi) },
                minLines = 6,
                maxLines = 12,
                textStyle = type.monoCode,
                shape = shapes.sm,
                colors = fieldColors,
                modifier = Modifier.fillMaxWidth(),
            )
            Button(
                onClick = onSubmit,
                enabled = !isMutating && form.slug.isNotBlank() && form.content.isNotBlank(),
                shape = shapes.pill,
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.signalCyan,
                    contentColor = colors.inkInverse,
                ),
                modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = spacing.touchFloor),
            ) {
                Text("Save rule", style = type.labelUi)
            }
            Spacer(modifier = Modifier.height(spacing.md))
        }
    }
}
