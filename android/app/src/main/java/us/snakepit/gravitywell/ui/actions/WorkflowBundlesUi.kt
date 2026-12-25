package us.snakepit.gravitywell.ui.actions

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import us.snakepit.gravitywell.theme.GravityWellTheme
import us.snakepit.gravitywell.ui.components.ExpressiveLoadingSpinner
import us.snakepit.gravitywell.ui.components.LocalBottomNavigationInset
import us.snakepit.gravitywell.ui.deck.AgentAvatarBadge
import us.snakepit.gravitywell.ui.deck.AgentVisualCatalog
import us.snakepit.gravitywell.ui.deck.ControlDeckValidation
import us.snakepit.gravitywell.ui.deck.StudioHelpTooltipButton

@Composable
fun WorkflowBundlesPane(
    bundles: List<WorkflowBundleDto>,
    isLoading: Boolean,
    searchQuery: String,
    categoryFilter: BundleCategoryFilter,
    onSearchQueryChange: (String) -> Unit,
    onSelectCategory: (BundleCategoryFilter) -> Unit,
    onOpenBundle: (WorkflowBundleDto) -> Unit,
    onOpenPackSetup: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing

    val filteredBundles = remember(bundles, searchQuery, categoryFilter) {
        val q = searchQuery.trim().lowercase()
        bundles.filter { b ->
            val catOk = when (categoryFilter) {
                BundleCategoryFilter.ALL -> true
                BundleCategoryFilter.INSTALLED -> b.isInstalled || b.isPartial
                BundleCategoryFilter.ASSISTANT -> b.category == "assistant"
                BundleCategoryFilter.ENGINEERING -> b.category in setOf("engineering", "security", "mobile", "writing")
                BundleCategoryFilter.CUSTOM -> !b.builtin
            }
            val queryOk = q.isEmpty() ||
                b.name.lowercase().contains(q) ||
                b.tagline.lowercase().contains(q) ||
                b.description.lowercase().contains(q) ||
                b.category.lowercase().contains(q)
            catOk && queryOk
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = spacing.lg,
            end = spacing.lg,
            top = spacing.sm,
            bottom = spacing.xxl + LocalBottomNavigationInset.current,
        ),
        verticalArrangement = Arrangement.spacedBy(spacing.md),
    ) {
        item(key = "__bundles_header__") {
            Column(verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f, fill = false)) {
                            Text("Workflow Bundles", style = type.titleBar, color = colors.inkPrimary)
                            Text(
                                text = "One-tap role packs & reusable setups",
                                style = type.bodyCompact,
                                color = colors.inkSecondary,
                            )
                        }
                        StudioHelpTooltipButton(
                            title = "What is a Workflow Bundle?",
                            body = "A Workflow Bundle packages related custom agents, skills, rules, plugins, and optional starter Action jobs into one kit. Preview and apply any role in seconds, or pack your own setup to share.",
                        )
                    }
                    Button(
                        onClick = onOpenPackSetup,
                        shape = shapes.pill,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.signalCyanDim,
                            contentColor = colors.signalCyan,
                        ),
                        elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                        modifier = Modifier.defaultMinSize(
                            minWidth = spacing.touchFloor,
                            minHeight = spacing.touchFloor,
                        ),
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Pack setup", style = type.labelSmallUi)
                    }
                }

                // Borderless tonal search bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = spacing.touchFloor)
                        .clip(shapes.pill)
                        .background(colors.stratumBase)
                        .padding(horizontal = spacing.md, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = colors.inkMuted,
                        modifier = Modifier.size(18.dp),
                    )
                    Box(modifier = Modifier.weight(1f)) {
                        if (searchQuery.isEmpty()) {
                            Text("Search bundles...", style = type.bodyCompact, color = colors.inkMuted)
                        }
                        BasicTextField(
                            value = searchQuery,
                            onValueChange = onSearchQueryChange,
                            singleLine = true,
                            textStyle = type.bodyCompact.copy(color = colors.inkPrimary),
                            cursorBrush = SolidColor(colors.signalCyan),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    if (searchQuery.isNotEmpty()) {
                        IconButton(
                            onClick = { onSearchQueryChange("") },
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

                // Category filter chips
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(spacing.xs),
                ) {
                    BundleCategoryFilter.entries.forEach { cat ->
                        val selected = cat == categoryFilter
                        Box(
                            modifier = Modifier
                                .defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor)
                                .clip(shapes.pill)
                                .clickable(role = Role.Tab) { onSelectCategory(cat) }
                                .padding(vertical = 6.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 36.dp)
                                    .clip(shapes.pill)
                                    .background(if (selected) colors.signalCyanDim else colors.stratumBase)
                                    .padding(horizontal = 14.dp, vertical = 6.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = cat.label,
                                    style = type.labelSmallUi,
                                    color = if (selected) colors.signalCyan else colors.inkSecondary,
                                )
                            }
                        }
                    }
                }
            }
        }

        if (isLoading && bundles.isEmpty()) {
            item(key = "__bundles_loading__") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = spacing.xl),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ExpressiveLoadingSpinner(
                        size = 24.dp,
                        color = colors.signalCyan,
                    )
                    Spacer(Modifier.width(spacing.sm))
                    Text("Loading workflow bundles...", style = type.bodyCompact, color = colors.inkSecondary)
                }
            }
        } else if (filteredBundles.isEmpty()) {
            item(key = "__bundles_empty__") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(shapes.cardRow)
                        .background(colors.stratumBase)
                        .padding(spacing.lg),
                    verticalArrangement = Arrangement.spacedBy(spacing.xs),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                    ) {
                        Icon(Icons.Rounded.Inventory2, contentDescription = null, tint = colors.inkMuted)
                        Text("No matching bundles", style = type.labelUi, color = colors.inkPrimary)
                    }
                    Text(
                        text = if (categoryFilter == BundleCategoryFilter.CUSTOM) {
                            "You haven't packed a custom bundle yet. Tap Pack setup above to snapshot your favorite agents, skills, rules, and jobs."
                        } else {
                            "Try clearing your search or switching category filters."
                        },
                        style = type.bodyCompact,
                        color = colors.inkSecondary,
                    )
                }
            }
        } else {
            items(filteredBundles, key = { "bundle_${it.id}" }) { bundle ->
                WorkflowBundleCard(
                    bundle = bundle,
                    onClick = { onOpenBundle(bundle) },
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WorkflowBundleCard(
    bundle: WorkflowBundleDto,
    onClick: () -> Unit,
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing
    val (accentFg, accentBg) = AgentVisualCatalog.accentPair(bundle.color, colors)

    val (statusLabel, statusFg, statusBg) = when {
        bundle.isInstalled -> Triple("Installed", colors.signalEmerald, colors.signalEmeraldDim)
        bundle.isPartial -> Triple(
            "Partial · ${bundle.installedCount}/${bundle.totalCount}",
            colors.signalAmber,
            colors.signalAmberDim,
        )
        else -> Triple("Available", colors.inkSecondary, colors.stratumRaised)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shapes.cardExpressive)
            .background(colors.stratumBase)
            .clickable(onClick = onClick)
            .padding(spacing.lg),
        verticalArrangement = Arrangement.spacedBy(spacing.sm),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.md),
        ) {
            AgentAvatarBadge(
                iconId = bundle.icon,
                colorId = bundle.color,
                size = 44.dp,
                iconSize = 22.dp,
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(spacing.xs),
                ) {
                    Text(
                        text = bundle.name,
                        style = type.titleBar,
                        color = colors.inkPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Box(
                        modifier = Modifier
                            .clip(shapes.pill)
                            .background(statusBg)
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Text(statusLabel, style = type.monoMicro, color = statusFg)
                    }
                }
                if (bundle.tagline.isNotBlank()) {
                    Text(
                        text = bundle.tagline,
                        style = type.bodyCompact,
                        color = colors.inkSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        val counts = buildList {
            if (bundle.agents.isNotEmpty()) add("${bundle.agents.size} Agent${if (bundle.agents.size == 1) "" else "s"}")
            if (bundle.skills.isNotEmpty()) add("${bundle.skills.size} Skill${if (bundle.skills.size == 1) "" else "s"}")
            if (bundle.rules.isNotEmpty()) add("${bundle.rules.size} Rule${if (bundle.rules.size == 1) "" else "s"}")
            if (bundle.plugins.isNotEmpty()) add("${bundle.plugins.size} Plugin${if (bundle.plugins.size == 1) "" else "s"}")
            if (bundle.actionJobs.isNotEmpty()) add("${bundle.actionJobs.size} Starter Job${if (bundle.actionJobs.size == 1) "" else "s"}")
            if (!bundle.builtin) add("Custom")
        }
        if (counts.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                counts.forEach { label ->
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

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
        ) {
            Button(
                onClick = onClick,
                shape = shapes.pill,
                colors = ButtonDefaults.buttonColors(
                    containerColor = accentBg,
                    contentColor = accentFg,
                ),
                elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                modifier = Modifier.defaultMinSize(minHeight = spacing.touchFloor),
            ) {
                Text(
                    text = if (bundle.isInstalled) "Manage bundle" else "Preview & apply",
                    style = type.labelSmallUi,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BundleDetailSheet(
    bundle: WorkflowBundleDto,
    draft: BundleApplyDraftState,
    actionsEnabled: Boolean,
    onUpdateDraft: ((BundleApplyDraftState) -> BundleApplyDraftState) -> Unit,
    onApply: () -> Unit,
    onRequestRemove: () -> Unit,
    onExportPlugin: () -> Unit,
    onRequestDeleteCustom: () -> Unit,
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
                .verticalScroll(rememberScrollState())
                .padding(horizontal = spacing.xl, vertical = spacing.xs),
            verticalArrangement = Arrangement.spacedBy(spacing.md),
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.md),
            ) {
                AgentAvatarBadge(
                    iconId = bundle.icon,
                    colorId = bundle.color,
                    size = 48.dp,
                    iconSize = 24.dp,
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(bundle.name, style = type.headlineSection, color = colors.inkPrimary)
                    Text(
                        text = bundle.tagline.ifBlank { "Workflow bundle" },
                        style = type.bodyCompact,
                        color = colors.inkSecondary,
                    )
                }
            }

            if (bundle.description.isNotBlank()) {
                Text(bundle.description, style = type.bodyCompact, color = colors.inkSecondary)
            }

            if (!draft.statusMessage.isNullOrBlank()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(shapes.compactRow)
                        .background(colors.signalEmeraldDim)
                        .padding(spacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(spacing.xs),
                ) {
                    Icon(Icons.Rounded.Check, null, tint = colors.signalEmerald, modifier = Modifier.size(16.dp))
                    Text(draft.statusMessage, style = type.bodyCompact, color = colors.signalEmerald)
                }
            }

            if (!draft.errorMessage.isNullOrBlank()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(shapes.compactRow)
                        .background(colors.signalCrimsonDim)
                        .padding(spacing.sm),
                ) {
                    Text(draft.errorMessage, style = type.bodyCompact, color = colors.signalCrimson)
                }
            }

            HorizontalDivider(thickness = spacing.hairlineWidth, color = colors.hairline)

            // 1. Custom Agents
            if (bundle.agents.isNotEmpty()) {
                BundleSectionTitle(
                    title = "Custom Agents (${bundle.agents.size})",
                    tooltipTitle = "Bundled Custom Agents",
                    tooltipBody = "Saved into Agent Studio (~/.gemini/antigravity-cli/agents/) and immediately selectable in New Chat.",
                )
                bundle.agents.forEach { ag ->
                    BundleCheckRow(
                        title = ag.displayName.ifBlank { ag.slug },
                        subtitle = ag.description.ifBlank { "@${ag.slug}" },
                        installed = ag.installed,
                        checked = ag.slug in draft.selectedAgents,
                        enabled = !draft.isBusy,
                        onToggle = { checked ->
                            onUpdateDraft { d ->
                                d.copy(selectedAgents = if (checked) d.selectedAgents + ag.slug else d.selectedAgents - ag.slug)
                            }
                        },
                    )
                }
            }

            // 2. Skills
            if (bundle.skills.isNotEmpty()) {
                BundleSectionTitle(
                    title = "Skills (${bundle.skills.size})",
                    tooltipTitle = "Bundled Skills",
                    tooltipBody = "Reusable step-by-step playbooks saved under ~/.gemini/skills/. Antigravity loads them on demand when relevant.",
                )
                bundle.skills.forEach { sk ->
                    BundleCheckRow(
                        title = sk.slug,
                        subtitle = sk.description,
                        installed = sk.installed,
                        checked = sk.slug in draft.selectedSkills,
                        enabled = !draft.isBusy,
                        onToggle = { checked ->
                            onUpdateDraft { d ->
                                d.copy(selectedSkills = if (checked) d.selectedSkills + sk.slug else d.selectedSkills - sk.slug)
                            }
                        },
                    )
                }
            }

            // 3. Rules
            if (bundle.rules.isNotEmpty()) {
                BundleSectionTitle(
                    title = "Rules (${bundle.rules.size})",
                    tooltipTitle = "Bundled Rules",
                    tooltipBody = "Persistent Markdown guidelines saved in ~/.gemini/rules/ to keep responses aligned with this workflow.",
                )
                bundle.rules.forEach { rl ->
                    BundleCheckRow(
                        title = "${rl.slug}.md",
                        subtitle = "Global workflow rule",
                        installed = rl.installed,
                        checked = rl.slug in draft.selectedRules,
                        enabled = !draft.isBusy,
                        onToggle = { checked ->
                            onUpdateDraft { d ->
                                d.copy(selectedRules = if (checked) d.selectedRules + rl.slug else d.selectedRules - rl.slug)
                            }
                        },
                    )
                }
            }

            // 4. Plugins
            if (bundle.plugins.isNotEmpty()) {
                BundleSectionTitle(
                    title = "Plugins (${bundle.plugins.size})",
                    tooltipTitle = "Bundled Plugins",
                    tooltipBody = "Installs or enables these Antigravity plugins via `agy plugin`.",
                )
                bundle.plugins.forEach { pl ->
                    BundleCheckRow(
                        title = pl.name,
                        subtitle = pl.description.ifBlank { pl.target },
                        installed = pl.installed,
                        checked = pl.name in draft.selectedPlugins,
                        enabled = !draft.isBusy,
                        onToggle = { checked ->
                            onUpdateDraft { d ->
                                d.copy(selectedPlugins = if (checked) d.selectedPlugins + pl.name else d.selectedPlugins - pl.name)
                            }
                        },
                    )
                }
            }

            // 5. Optional Starter Action Jobs
            if (bundle.actionJobs.isNotEmpty()) {
                BundleSectionTitle(
                    title = "Starter Action Jobs (${bundle.actionJobs.size})",
                    tooltipTitle = "Optional Starter Schedules",
                    tooltipBody = "Pre-configured scheduled jobs created PAUSED by default so nothing runs or uses quota until you toggle them on.",
                )
                if (!actionsEnabled) {
                    Text(
                        text = "Proactive Actions is currently disabled on your host (GRAVITY_WELL_ACTIONS_ENABLED=0). Enable it to install starter schedules.",
                        style = type.bodyCompact,
                        color = colors.inkMuted,
                    )
                } else {
                    bundle.actionJobs.forEach { job ->
                        val sched = job.cronExpr?.let { describeCronExpression(it) }.orEmpty()
                        BundleCheckRow(
                            title = job.name,
                            subtitle = listOf(sched, job.description).filter { it.isNotBlank() }.joinToString(" · "),
                            installed = job.installed,
                            checked = job.id in draft.selectedActionJobs,
                            enabled = !draft.isBusy,
                            onToggle = { checked ->
                                onUpdateDraft { d ->
                                    d.copy(
                                        selectedActionJobs = if (checked) d.selectedActionJobs + job.id else d.selectedActionJobs - job.id,
                                    )
                                }
                            },
                        )
                    }
                    if (draft.selectedActionJobs.isNotEmpty()) {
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
                                Text("Enable starter jobs right away", style = type.labelSmallUi, color = colors.inkPrimary)
                                Text(
                                    text = "Off (recommended): creates jobs paused so you can review schedules first.",
                                    style = type.monoMicro,
                                    color = colors.inkSecondary,
                                )
                            }
                            Switch(
                                checked = draft.enableActionJobs,
                                enabled = !draft.isBusy,
                                onCheckedChange = { checked -> onUpdateDraft { it.copy(enableActionJobs = checked) } },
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
            }

            // Overwrite safety toggle
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(shapes.compactRow)
                    .background(colors.stratumWell)
                    .padding(horizontal = spacing.md, vertical = spacing.xs),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Overwrite existing items", style = type.labelSmallUi, color = colors.inkPrimary)
                    Text(
                        text = "Off keeps any customized agents, skills, or rules untouched.",
                        style = type.monoMicro,
                        color = colors.inkSecondary,
                    )
                }
                Switch(
                    checked = draft.overwriteExisting,
                    enabled = !draft.isBusy,
                    onCheckedChange = { checked -> onUpdateDraft { it.copy(overwriteExisting = checked) } },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = colors.inkInverse,
                        checkedTrackColor = colors.signalAmber,
                        uncheckedThumbColor = colors.inkSecondary,
                        uncheckedTrackColor = colors.stratumRaised,
                    ),
                )
            }

            // Primary Apply CTA
            Button(
                onClick = onApply,
                enabled = !draft.isBusy && draft.selectedTotalCount > 0,
                shape = shapes.pill,
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.signalCyan,
                    contentColor = colors.inkInverse,
                    disabledContainerColor = colors.stratumRaised,
                    disabledContentColor = colors.inkMuted,
                ),
                elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = spacing.touchFloor),
            ) {
                if (draft.isBusy) {
                    ExpressiveLoadingSpinner(
                        size = 18.dp,
                        color = colors.inkInverse,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Applying...", style = type.labelUi)
                } else {
                    Text(
                        text = if (bundle.isInstalled) {
                            "Re-apply selected (${draft.selectedTotalCount})"
                        } else {
                            "Apply bundle (${draft.selectedTotalCount})"
                        },
                        style = type.labelUi,
                    )
                }
            }

            // Secondary utility row: Export as agy plugin + Remove / Delete
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(spacing.sm),
            ) {
                Button(
                    onClick = onExportPlugin,
                    enabled = !draft.isBusy,
                    shape = shapes.pill,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.stratumRaised,
                        contentColor = colors.inkPrimary,
                        disabledContainerColor = colors.stratumWell,
                        disabledContentColor = colors.inkMuted,
                    ),
                    elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = spacing.touchFloor),
                ) {
                    Icon(Icons.Rounded.FileUpload, null, tint = colors.signalCyan, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Export plugin", style = type.labelSmallUi)
                }
                if (bundle.isInstalled || bundle.isPartial) {
                    Button(
                        onClick = onRequestRemove,
                        enabled = !draft.isBusy,
                        shape = shapes.pill,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.signalCrimsonDim,
                            contentColor = colors.signalCrimson,
                            disabledContainerColor = colors.stratumWell,
                            disabledContentColor = colors.inkMuted,
                        ),
                        elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = spacing.touchFloor),
                    ) {
                        Text("Remove items", style = type.labelSmallUi)
                    }
                }
            }

            if (!bundle.builtin) {
                Button(
                    onClick = onRequestDeleteCustom,
                    enabled = !draft.isBusy,
                    shape = shapes.pill,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.signalCrimsonDim,
                        contentColor = colors.signalCrimson,
                        disabledContainerColor = colors.stratumWell,
                        disabledContentColor = colors.inkMuted,
                    ),
                    elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = spacing.touchFloor),
                ) {
                    Icon(Icons.Rounded.DeleteOutline, null, tint = colors.signalCrimson, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Delete custom bundle definition", style = type.labelSmallUi)
                }
            }

            Spacer(Modifier.height(spacing.lg))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PackCustomBundleSheet(
    form: PackBundleFormState,
    onUpdateForm: ((PackBundleFormState) -> PackBundleFormState) -> Unit,
    onSubmit: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing

    val derivedId = form.id.trim().ifEmpty { ControlDeckValidation.slugifyAgentName(form.name) }
    val idValid = ControlDeckValidation.isValidAgentSlug(derivedId)
    val canSubmit = form.name.isNotBlank() && idValid && form.selectedTotalCount > 0 && !form.isSubmitting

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
                .padding(horizontal = spacing.xl, vertical = spacing.xs),
            verticalArrangement = Arrangement.spacedBy(spacing.md),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("Pack My Setup", style = type.headlineSection, color = colors.inkPrimary)
                    Text(
                        text = "Snapshot your installed agents, skills, rules, and jobs into a reusable bundle.",
                        style = type.bodyCompact,
                        color = colors.inkSecondary,
                    )
                }
                StudioHelpTooltipButton(
                    title = "Pack My Setup",
                    body = "Saves a portable bundle manifest under ~/.config/gravity-well/bundles/. Re-apply it anytime or export it as a standard Antigravity plugin directory (`plugin.json`).",
                )
            }

            OutlinedTextField(
                value = form.name,
                onValueChange = { v ->
                    onUpdateForm { cur ->
                        val nextId = if (!cur.idManuallyEdited) {
                            ControlDeckValidation.slugifyAgentName(v)
                        } else {
                            cur.id
                        }
                        cur.copy(name = v, id = nextId)
                    }
                },
                singleLine = true,
                textStyle = type.bodyProse,
                label = { Text("Bundle name", style = type.labelSmallUi, color = colors.inkSecondary) },
                placeholder = { Text("e.g. My Daily Dev Stack", style = type.bodyCompact, color = colors.inkMuted) },
                shape = shapes.sm,
                colors = fieldColors,
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
                value = form.tagline,
                onValueChange = { v -> onUpdateForm { it.copy(tagline = v) } },
                singleLine = true,
                textStyle = type.bodyCompact,
                label = { Text("Short tagline (optional)", style = type.labelSmallUi, color = colors.inkSecondary) },
                placeholder = { Text("One-line summary of this workflow", style = type.bodyCompact, color = colors.inkMuted) },
                shape = shapes.sm,
                colors = fieldColors,
                modifier = Modifier.fillMaxWidth(),
            )

            // Icon + Accent Picker
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(spacing.xs),
            ) {
                val (fg, bg) = AgentVisualCatalog.accentPair(form.color, colors)
                AgentVisualCatalog.icons.forEach { choice ->
                    val selected = form.icon == choice.id
                    Box(
                        modifier = Modifier
                            .size(spacing.touchFloor)
                            .clip(shapes.iconBox)
                            .background(if (selected) bg else colors.stratumRaised)
                            .clickable(role = Role.RadioButton) { onUpdateForm { it.copy(icon = choice.id) } },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = choice.vector,
                            contentDescription = "Bundle icon ${choice.label}",
                            tint = if (selected) fg else colors.inkSecondary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }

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
                            .clickable(role = Role.RadioButton) { onUpdateForm { it.copy(color = choice.id) } }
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
                            Box(modifier = Modifier.size(10.dp).clip(CircleShape).background(fg))
                            Text(choice.label, style = type.labelSmallUi, color = if (selected) fg else colors.inkSecondary)
                        }
                    }
                }
            }

            HorizontalDivider(thickness = spacing.hairlineWidth, color = colors.hairline)

            if (form.isLoadingInventory) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = spacing.md),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ExpressiveLoadingSpinner(size = 20.dp, color = colors.signalCyan)
                    Spacer(Modifier.width(spacing.sm))
                    Text("Scanning your installed setup...", style = type.bodyCompact, color = colors.inkSecondary)
                }
            } else {
                val hasAnyInventory = form.availableAgents.isNotEmpty() ||
                    form.availableSkills.isNotEmpty() ||
                    form.availableRules.isNotEmpty() ||
                    form.availablePlugins.isNotEmpty() ||
                    form.availableActionJobs.isNotEmpty()

                if (!hasAnyInventory) {
                    Text(
                        text = "No custom agents, skills, rules, plugins, or jobs found on this host yet. Create one first or apply a starter bundle to customize!",
                        style = type.bodyCompact,
                        color = colors.inkSecondary,
                    )
                } else {
                    if (form.availableAgents.isNotEmpty()) {
                        PackChipGroup(
                            label = "Agents (${form.selectedAgents.size} selected)",
                            items = form.availableAgents,
                            selected = form.selectedAgents,
                            onToggle = { id ->
                                onUpdateForm {
                                    it.copy(selectedAgents = if (id in it.selectedAgents) it.selectedAgents - id else it.selectedAgents + id)
                                }
                            },
                        )
                    }
                    if (form.availableSkills.isNotEmpty()) {
                        PackChipGroup(
                            label = "Skills (${form.selectedSkills.size} selected)",
                            items = form.availableSkills,
                            selected = form.selectedSkills,
                            onToggle = { id ->
                                onUpdateForm {
                                    it.copy(selectedSkills = if (id in it.selectedSkills) it.selectedSkills - id else it.selectedSkills + id)
                                }
                            },
                        )
                    }
                    if (form.availableRules.isNotEmpty()) {
                        PackChipGroup(
                            label = "Rules (${form.selectedRules.size} selected)",
                            items = form.availableRules,
                            selected = form.selectedRules,
                            onToggle = { id ->
                                onUpdateForm {
                                    it.copy(selectedRules = if (id in it.selectedRules) it.selectedRules - id else it.selectedRules + id)
                                }
                            },
                        )
                    }
                    if (form.availablePlugins.isNotEmpty()) {
                        PackChipGroup(
                            label = "Plugins (${form.selectedPlugins.size} selected)",
                            items = form.availablePlugins,
                            selected = form.selectedPlugins,
                            onToggle = { id ->
                                onUpdateForm {
                                    it.copy(selectedPlugins = if (id in it.selectedPlugins) it.selectedPlugins - id else it.selectedPlugins + id)
                                }
                            },
                        )
                    }
                    if (form.availableActionJobs.isNotEmpty()) {
                        PackChipGroup(
                            label = "Action Jobs (${form.selectedActionJobs.size} selected)",
                            items = form.availableActionJobs,
                            selected = form.selectedActionJobs,
                            onToggle = { id ->
                                onUpdateForm {
                                    it.copy(selectedActionJobs = if (id in it.selectedActionJobs) it.selectedActionJobs - id else it.selectedActionJobs + id)
                                }
                            },
                        )
                    }
                }
            }

            if (!form.errorMessage.isNullOrBlank()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(shapes.compactRow)
                        .background(colors.signalCrimsonDim)
                        .padding(spacing.sm),
                ) {
                    Text(form.errorMessage, style = type.bodyCompact, color = colors.signalCrimson)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(spacing.sm),
            ) {
                Button(
                    onClick = onDismiss,
                    enabled = !form.isSubmitting,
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
                    Text("Save bundle (${form.selectedTotalCount})", style = type.labelUi)
                }
            }

            Spacer(Modifier.height(spacing.lg))
        }
    }
}

@Composable
private fun BundleSectionTitle(
    title: String,
    tooltipTitle: String,
    tooltipBody: String,
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(title, style = type.labelUi, color = colors.inkPrimary)
        StudioHelpTooltipButton(title = tooltipTitle, body = tooltipBody)
    }
}

@Composable
private fun BundleCheckRow(
    title: String,
    subtitle: String,
    installed: Boolean,
    checked: Boolean,
    enabled: Boolean,
    onToggle: (Boolean) -> Unit,
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = spacing.touchFloor)
            .clip(shapes.compactRow)
            .background(colors.stratumRaised)
            .clickable(enabled = enabled) { onToggle(!checked) }
            .padding(horizontal = spacing.sm, vertical = spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.xs),
    ) {
        Checkbox(
            checked = checked,
            enabled = enabled,
            onCheckedChange = onToggle,
            colors = CheckboxDefaults.colors(
                checkedColor = colors.signalCyan,
                checkmarkColor = colors.inkInverse,
                uncheckedColor = colors.inkMuted,
            ),
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.xs),
            ) {
                Text(
                    text = title,
                    style = type.labelUi,
                    color = colors.inkPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (installed) {
                    Box(
                        modifier = Modifier
                            .clip(shapes.pill)
                            .background(colors.signalEmeraldDim)
                            .padding(horizontal = 6.dp, vertical = 1.dp),
                    ) {
                        Text("Installed", style = type.monoMicro, color = colors.signalEmerald)
                    }
                }
            }
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    style = type.bodyCompact,
                    color = colors.inkSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PackChipGroup(
    label: String,
    items: List<Pair<String, String>>,
    selected: Set<String>,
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
                val isSelected = id in selected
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
                            .background(if (isSelected) colors.signalCyanDim else colors.stratumRaised)
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (isSelected) {
                            Icon(Icons.Rounded.Check, null, tint = colors.signalCyan, modifier = Modifier.size(14.dp))
                        }
                        Text(
                            text = display,
                            style = type.labelSmallUi,
                            color = if (isSelected) colors.signalCyan else colors.inkPrimary,
                        )
                    }
                }
            }
        }
    }
}
