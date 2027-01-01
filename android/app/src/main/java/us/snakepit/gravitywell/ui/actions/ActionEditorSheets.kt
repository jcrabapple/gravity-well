package us.snakepit.gravitywell.ui.actions

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import us.snakepit.gravitywell.theme.GravityWellTheme
import us.snakepit.gravitywell.ui.components.ExpressiveConnectedSegmentedBar
import us.snakepit.gravitywell.ui.components.ExpressiveDropdownMenu
import us.snakepit.gravitywell.ui.components.groupedItemShape
import us.snakepit.gravitywell.ui.console.formatModelDisplayName
import us.snakepit.gravitywell.ui.deck.AgentItemDto
import us.snakepit.gravitywell.ui.deck.EcosystemModelItemDto
import us.snakepit.gravitywell.util.IsoTimestamps

private val CRON_PRESETS: List<Pair<String, String>> = listOf(
    "Daily 07:00" to "0 7 * * *",
    "Weekdays 08:30" to "30 8 * * 1-5",
    "Every 4h" to "0 */4 * * *",
    "Hourly" to "@hourly",
    "Weekly Sun" to "0 9 * * 0",
)

private val PERMISSION_POLICIES: List<Triple<String, String, String>> = listOf(
    Triple("auto_sandbox", "Auto Sandbox", "Default — runs inside agy --sandbox with duration & tool caps"),
    Triple("read_only", "Read Only", "Denies unlisted mutating tool calls"),
    Triple("ask_with_timeout", "Ask Phone", "Pushes approval prompt to phone; times out safely"),
    Triple("allowlist_only", "Allowlist", "Only workspace allow-rules permitted"),
    Triple("unrestricted", "Unrestricted", "High risk — auto-approves all commands without sandbox"),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ActionJobEditorSheet(
    form: ActionJobFormState,
    onUpdateForm: ((ActionJobFormState) -> ActionJobFormState) -> Unit,
    onSubmit: () -> Unit,
    onDismiss: () -> Unit,
    availableModels: List<EcosystemModelItemDto> = emptyList(),
    gatewayDefaultModel: String? = null,
    modelsLoadFailed: Boolean = false,
    availableAgents: List<AgentItemDto> = emptyList(),
    onBrowseFolder: () -> Unit = {},
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var showDatePicker by remember { mutableStateOf(false) }
    var showTimePicker by remember { mutableStateOf(false) }
    var modelMenuExpanded by remember { mutableStateOf(false) }
    var agentMenuExpanded by remember { mutableStateOf(false) }
    var useCustomModelInput by remember { mutableStateOf(false) }
    val localZone = remember { ZoneId.systemDefault() }
    val currentOnceZdt = remember(form.runAt, localZone) {
        IsoTimestamps.parseIsoInstantOrNull(form.runAt)?.atZone(localZone)
            ?: ZonedDateTime.now(localZone).plusHours(1).withMinute(0).withSecond(0).withNano(0)
    }
    val modelChoices = remember(availableModels, form.model) {
        val seen = LinkedHashSet<String>()
        val items = mutableListOf<Pair<String, String>>()
        for (m in availableModels) {
            val id = m.family.ifBlank { m.modelId }.trim()
            if (id.isNotEmpty() && seen.add(id)) {
                val label = m.displayName.ifBlank { formatModelDisplayName(id) }
                    .replace(Regex("\\s*\\((?:low|medium|high|xhigh)\\)\\s*$", RegexOption.IGNORE_CASE), "")
                    .trim()
                    .ifBlank { formatModelDisplayName(id) }
                items += id to label
            }
        }
        val current = form.model.trim()
        if (current.isNotEmpty() && seen.add(current)) {
            items.add(0, current to "$current (saved)")
        }
        items
    }
    val hostDefaultLabel = remember(gatewayDefaultModel, modelChoices) {
        val defId = gatewayDefaultModel?.trim().orEmpty()
        if (defId.isEmpty()) {
            "Host default"
        } else {
            val display = modelChoices.firstOrNull { it.first == defId }?.second
                ?: formatModelDisplayName(defId)
            "Host default ($display)"
        }
    }
    val showFallbackModelField = useCustomModelInput || modelsLoadFailed ||
        (modelChoices.isEmpty() && gatewayDefaultModel.isNullOrBlank())

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.stratumBase,
        tonalElevation = 0.dp,
        shape = shapes.sheetTop,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = spacing.lg, vertical = spacing.sm),
            verticalArrangement = Arrangement.spacedBy(spacing.md),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (form.editingJobId == null) "New Proactive Action" else "Edit Action",
                    style = type.headlineSection,
                    color = colors.inkPrimary,
                )
                TextButton(
                    onClick = onSubmit,
                    enabled = form.canSubmit,
                    modifier = Modifier.defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor),
                ) {
                    Text(
                        text = if (form.isSubmitting) "Saving…" else "Save",
                        color = if (form.canSubmit) colors.signalCyan else colors.inkMuted,
                    )
                }
            }

            if (!form.errorMessage.isNullOrBlank()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(shapes.compactRow)
                        .background(colors.signalCrimsonDim)
                        .padding(start = spacing.md, end = spacing.xs, top = spacing.xs, bottom = spacing.xs),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = form.errorMessage,
                        style = type.bodyCompact,
                        color = colors.signalCrimson,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(
                        onClick = { onUpdateForm { it.copy(errorMessage = null) } },
                        modifier = Modifier.defaultMinSize(
                            minWidth = spacing.touchFloor,
                            minHeight = spacing.touchFloor,
                        ),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Dismiss editor error",
                            tint = colors.signalCrimson,
                        )
                    }
                }
            }

            OutlinedTextField(
                value = form.name,
                onValueChange = { v -> onUpdateForm { it.copy(name = v) } },
                label = { Text("Name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            // Trigger type selector
            Text("Trigger", style = type.labelUi, color = colors.inkSecondary)
            val triggerOptions = remember {
                listOf("cron" to "Cron", "once" to "Once", "manual" to "Manual", "webhook" to "Hook")
            }
            val selectedTrigger = triggerOptions.firstOrNull { it.first == form.triggerType } ?: triggerOptions.first()
            ExpressiveConnectedSegmentedBar(
                options = triggerOptions,
                selected = selectedTrigger,
                label = { it.second },
                unselectedContainerColor = colors.stratumRaised,
                onSelect = { (trig, _) ->
                    onUpdateForm { cur ->
                        if (trig == "once" && cur.runAt.isBlank()) {
                            val defaultOnce = ZonedDateTime.now(localZone)
                                .plusHours(1)
                                .withMinute(0)
                                .withSecond(0)
                                .withNano(0)
                                .toInstant()
                                .toString()
                            cur.copy(triggerType = trig, runAt = defaultOnce)
                        } else {
                            cur.copy(triggerType = trig)
                        }
                    }
                },
            )

            if (form.triggerType == "cron") {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(spacing.xs)) {
                    items(CRON_PRESETS) { (label, expr) ->
                        val active = form.cronExpr.trim() == expr
                        Box(
                            modifier = Modifier
                                .defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor)
                                .clip(shapes.pill)
                                .clickable { onUpdateForm { it.copy(cronExpr = expr) } }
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
                val cronError = form.effectiveCronError
                OutlinedTextField(
                    value = form.cronExpr,
                    onValueChange = { v -> onUpdateForm { it.copy(cronExpr = v) } },
                    label = { Text("Cron Expression (5-field)") },
                    isError = cronError != null,
                    supportingText = cronError?.let { err ->
                        {
                            Text(
                                text = err,
                                style = type.bodyCompact,
                                color = colors.signalCrimson,
                            )
                        }
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                val cronSummary = remember(form.cronExpr) { describeCronExpression(form.cronExpr) }
                if (cronError == null && cronSummary != null) {
                    Text(
                        text = cronSummary,
                        style = type.bodyCompact,
                        color = colors.signalCyan,
                    )
                }
                OutlinedTextField(
                    value = form.timezone,
                    onValueChange = { v -> onUpdateForm { it.copy(timezone = v) } },
                    label = { Text("Timezone (IANA, e.g. ${localZone.id})") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (cronError == null && form.nextRunsPreview.isNotEmpty()) {
                    val formattedNext = form.nextRunsPreview.joinToString(" · ") { formatLocalDateTime(it) }
                    Text(
                        text = "Next runs: $formattedNext",
                        style = type.monoMicro,
                        color = colors.signalEmerald,
                    )
                }
            } else if (form.triggerType == "once") {
                val dateLabel = remember(currentOnceZdt) {
                    DateTimeFormatter.ofPattern("EEE, MMM d, yyyy", Locale.US).format(currentOnceZdt)
                }
                val timeLabel = remember(currentOnceZdt) {
                    DateTimeFormatter.ofPattern("h:mm a", Locale.US).format(currentOnceZdt)
                }
                Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
                    Text(
                        text = "Scheduled local time (${localZone.id})",
                        style = type.labelSmallUi,
                        color = colors.inkSecondary,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                    ) {
                        Button(
                            onClick = { showDatePicker = true },
                            shape = shapes.pill,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = colors.stratumRaised,
                                contentColor = colors.inkPrimary,
                            ),
                            elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = spacing.touchFloor),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CalendarMonth,
                                contentDescription = "Pick date",
                                tint = colors.signalCyan,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(dateLabel, style = type.labelSmallUi, color = colors.inkPrimary)
                        }
                        Button(
                            onClick = { showTimePicker = true },
                            shape = shapes.pill,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = colors.stratumRaised,
                                contentColor = colors.inkPrimary,
                            ),
                            elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = spacing.touchFloor),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Schedule,
                                contentDescription = "Pick time",
                                tint = colors.signalCyan,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(timeLabel, style = type.labelSmallUi, color = colors.inkPrimary)
                        }
                    }
                    val runAtError = form.effectiveRunAtError
                    if (runAtError != null) {
                        Text(
                            text = runAtError,
                            style = type.bodyCompact,
                            color = colors.signalCrimson,
                        )
                    } else if (form.runAt.isNotBlank()) {
                        Text(
                            text = "UTC: ${form.runAt}",
                            style = type.monoMicro,
                            color = colors.inkMuted,
                        )
                    }
                }
            } else if (form.triggerType == "webhook") {
                val jobIdSegment = form.editingJobId ?: "<job_id>"
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(shapes.compactRow)
                        .background(colors.stratumWell)
                        .padding(spacing.md),
                    verticalArrangement = Arrangement.spacedBy(spacing.xs),
                ) {
                    Text(
                        text = "AUTHENTICATED WEBHOOK ENDPOINT",
                        style = type.labelTelemetry,
                        color = colors.signalCyan,
                    )
                    Text(
                        text = "POST /api/actions/jobs/$jobIdSegment/run",
                        style = type.monoCode,
                        color = colors.inkPrimary,
                    )
                    Text(
                        text = "Uses your host Bearer token (`Authorization: Bearer <token>`) with body `{\"trigger_source\":\"webhook\",\"payload\":\"...\"}`.",
                        style = type.monoMicro,
                        color = colors.inkSecondary,
                    )
                }
            }

            OutlinedTextField(
                value = form.prompt,
                onValueChange = { v -> onUpdateForm { it.copy(prompt = v) } },
                label = { Text("Prompt (supports {{gate_output}} and OpenKnowledge recall)") },
                minLines = 3,
                maxLines = 6,
                modifier = Modifier.fillMaxWidth(),
            )

            Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Workspace Directory", style = type.labelUi, color = colors.inkSecondary)
                    TextButton(
                        onClick = onBrowseFolder,
                        modifier = Modifier.defaultMinSize(minHeight = spacing.touchFloor),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FolderOpen,
                            contentDescription = "Browse host folders",
                            tint = colors.signalCyan,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Browse", style = type.labelSmallUi, color = colors.signalCyan)
                    }
                }
                OutlinedTextField(
                    value = form.cwd,
                    onValueChange = { v -> onUpdateForm { it.copy(cwd = v) } },
                    label = { Text("Workspace Directory") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            // Model selector with host default + custom override fallback
            Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Model", style = type.labelUi, color = colors.inkSecondary)
                    if (!modelsLoadFailed && (modelChoices.isNotEmpty() || !gatewayDefaultModel.isNullOrBlank())) {
                        TextButton(
                            onClick = { useCustomModelInput = !useCustomModelInput },
                            modifier = Modifier.defaultMinSize(minHeight = spacing.touchFloor),
                        ) {
                            Text(
                                text = if (useCustomModelInput) "Use catalog" else "Custom ID",
                                style = type.labelSmallUi,
                                color = colors.signalCyan,
                            )
                        }
                    }
                }
                if (showFallbackModelField) {
                    OutlinedTextField(
                        value = form.model,
                        onValueChange = { v -> onUpdateForm { it.copy(model = v) } },
                        label = { Text("Model ID") },
                        placeholder = { Text(gatewayDefaultModel ?: "Host default") },
                        supportingText = if (modelsLoadFailed) {
                            {
                                Text(
                                    text = "Model catalog unavailable — enter a model ID manually or leave blank for host default.",
                                    style = type.monoMicro,
                                    color = colors.inkMuted,
                                )
                            }
                        } else {
                            null
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    val selectedModelLabel = if (form.model.isBlank()) {
                        hostDefaultLabel
                    } else {
                        modelChoices.firstOrNull { it.first == form.model.trim() }?.second
                            ?: formatModelDisplayName(form.model.trim())
                    }
                    Box(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = spacing.touchFloor)
                                .clip(shapes.compactRow)
                                .background(colors.stratumRaised)
                                .clickable { modelMenuExpanded = true }
                                .padding(horizontal = spacing.md, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = selectedModelLabel,
                                style = type.bodyCompact,
                                color = colors.inkPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Icon(
                                imageVector = Icons.Rounded.ExpandMore,
                                contentDescription = "Choose model",
                                tint = colors.inkSecondary,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        ExpressiveDropdownMenu(
                            expanded = modelMenuExpanded,
                            onDismissRequest = { modelMenuExpanded = false },
                        ) {
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = hostDefaultLabel,
                                        style = type.labelUi,
                                        color = if (form.model.isBlank()) colors.signalCyan else colors.inkPrimary,
                                    )
                                },
                                trailingIcon = if (form.model.isBlank()) {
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
                                    onUpdateForm { it.copy(model = "") }
                                    modelMenuExpanded = false
                                },
                            )
                            modelChoices.forEach { (id, label) ->
                                val selected = form.model.trim() == id
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = label,
                                            style = type.labelUi,
                                            color = if (selected) colors.signalCyan else colors.inkPrimary,
                                        )
                                    },
                                    trailingIcon = if (selected) {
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
                                        onUpdateForm { it.copy(model = id) }
                                        modelMenuExpanded = false
                                    },
                                )
                            }
                        }
                    }
                }
            }

            // Agent selector
            Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
                Text("Agent (optional)", style = type.labelUi, color = colors.inkSecondary)
                val selectedAgentLabel = remember(form.agent, availableAgents) {
                    val slug = form.agent.trim()
                    if (slug.isEmpty()) {
                        "Default agent"
                    } else {
                        availableAgents.firstOrNull { it.effectiveSlug == slug }?.friendlyName ?: slug
                    }
                }
                Box(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = spacing.touchFloor)
                            .clip(shapes.compactRow)
                            .background(colors.stratumRaised)
                            .clickable { agentMenuExpanded = true }
                            .padding(horizontal = spacing.md, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = selectedAgentLabel,
                            style = type.bodyCompact,
                            color = colors.inkPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Icon(
                            imageVector = Icons.Rounded.ExpandMore,
                            contentDescription = "Choose agent",
                            tint = colors.inkSecondary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    ExpressiveDropdownMenu(
                        expanded = agentMenuExpanded,
                        onDismissRequest = { agentMenuExpanded = false },
                    ) {
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = "Default agent",
                                    style = type.labelUi,
                                    color = if (form.agent.isBlank()) colors.signalCyan else colors.inkPrimary,
                                )
                            },
                            trailingIcon = if (form.agent.isBlank()) {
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
                                onUpdateForm { it.copy(agent = "") }
                                agentMenuExpanded = false
                            },
                        )
                        val savedSlug = form.agent.trim()
                        if (savedSlug.isNotEmpty() && availableAgents.none { it.effectiveSlug == savedSlug }) {
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = "$savedSlug (saved)",
                                        style = type.labelUi,
                                        color = colors.signalCyan,
                                    )
                                },
                                trailingIcon = {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = "Selected",
                                        tint = colors.signalCyan,
                                        modifier = Modifier.size(16.dp),
                                    )
                                },
                                onClick = { agentMenuExpanded = false },
                            )
                        }
                        availableAgents.forEach { ag ->
                            val selected = form.agent.trim() == ag.effectiveSlug
                            DropdownMenuItem(
                                text = {
                                    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                        Text(
                                            text = ag.friendlyName,
                                            style = type.labelUi,
                                            color = if (selected) colors.signalCyan else colors.inkPrimary,
                                        )
                                        val desc = ag.goal.ifBlank { ag.description }
                                        if (desc.isNotBlank()) {
                                            Text(
                                                text = desc,
                                                style = type.monoMicro,
                                                color = colors.inkMuted,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                },
                                trailingIcon = if (selected) {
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
                                    onUpdateForm { it.copy(agent = ag.effectiveSlug) }
                                    agentMenuExpanded = false
                                },
                            )
                        }
                    }
                }
            }

            // Thought Level
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(spacing.xs),
            ) {
                Text("Reasoning", style = type.labelUi, color = colors.inkSecondary)
                val reasoningOptions = remember {
                    listOf("low" to "Low", "medium" to "Med", "high" to "High", "xhigh" to "XHigh")
                }
                val selectedReasoning = reasoningOptions.firstOrNull { it.first == form.thoughtLevel } ?: reasoningOptions[2]
                ExpressiveConnectedSegmentedBar(
                    options = reasoningOptions,
                    selected = selectedReasoning,
                    label = { it.second },
                    unselectedContainerColor = colors.stratumRaised,
                    onSelect = { (lvl, _) -> onUpdateForm { it.copy(thoughtLevel = lvl) } },
                )
            }

            // Session Mode
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(spacing.xs),
            ) {
                Text("Session mode", style = type.labelUi, color = colors.inkSecondary)
                val sessionModeOptions = remember {
                    listOf("ephemeral" to "Ephemeral", "rolling" to "Rolling")
                }
                val selectedSessionMode = sessionModeOptions.firstOrNull { it.first == form.sessionMode } ?: sessionModeOptions.first()
                ExpressiveConnectedSegmentedBar(
                    options = sessionModeOptions,
                    selected = selectedSessionMode,
                    label = { it.second },
                    unselectedContainerColor = colors.stratumRaised,
                    onSelect = { (id, _) -> onUpdateForm { it.copy(sessionMode = id) } },
                )
            }

            // Quota Floor Thresholds
            Text("QUOTA FLOOR THRESHOLDS", style = type.labelTelemetry, color = colors.inkSecondary)
            Row(horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
                OutlinedTextField(
                    value = form.quotaMin5hPercent.toString(),
                    onValueChange = { raw ->
                        val digits = raw.filter { it.isDigit() }.take(3)
                        val parsed = digits.toIntOrNull()?.coerceIn(0, 100) ?: 0
                        onUpdateForm { it.copy(quotaMin5hPercent = parsed) }
                    },
                    label = { Text("Min 5h Quota %") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = form.quotaMinWeeklyPercent.toString(),
                    onValueChange = { raw ->
                        val digits = raw.filter { it.isDigit() }.take(3)
                        val parsed = digits.toIntOrNull()?.coerceIn(0, 100) ?: 0
                        onUpdateForm { it.copy(quotaMinWeeklyPercent = parsed) }
                    },
                    label = { Text("Min Weekly Quota %") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f),
                )
            }

            // Permission Policy
            Text("PERMISSION POLICY", style = type.labelTelemetry, color = colors.inkSecondary)
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                PERMISSION_POLICIES.forEachIndexed { index, (id, title, subtitle) ->
                    val sel = form.permissionPolicy == id
                    val accent = if (id == "unrestricted") colors.signalCrimson else colors.signalCyan
                    val rowBg = when {
                        sel && id == "unrestricted" -> colors.signalCrimsonDim
                        sel -> colors.signalCyanDim
                        else -> colors.stratumRaised
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(
                                groupedItemShape(
                                    index = index,
                                    count = PERMISSION_POLICIES.size,
                                    outerRadius = 20.dp,
                                    innerRadius = 6.dp,
                                ),
                            )
                            .background(rowBg)
                            .clickable { onUpdateForm { it.copy(permissionPolicy = id) } }
                            .padding(horizontal = spacing.md, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(title, style = type.labelUi, color = if (sel) accent else colors.inkPrimary)
                        Text(subtitle, style = type.monoMicro, color = colors.inkMuted)
                    }
                }
            }

            // Notify On
            Text("NOTIFICATIONS", style = type.labelTelemetry, color = colors.inkSecondary)
            Text(
                text = "Delivered via Gravity Well's native Android notifications (controlled by Settings -> Background Keepalive & Notifications).",
                style = type.monoMicro,
                color = colors.inkMuted,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(spacing.xs)) {
                listOf(
                    "attention_and_errors" to "Alerts & Errors",
                    "always" to "Always",
                    "never" to "Never",
                ).forEach { (id, label) ->
                    val sel = form.notifyOn == id
                    Box(
                        modifier = Modifier
                            .defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor)
                            .clip(shapes.pill)
                            .clickable { onUpdateForm { it.copy(notifyOn = id) } }
                            .padding(vertical = 6.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .defaultMinSize(minHeight = 36.dp)
                                .clip(shapes.pill)
                                .background(if (sel) colors.signalCyanDim else colors.stratumRaised)
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(label, style = type.labelSmallUi, color = if (sel) colors.signalCyan else colors.inkSecondary)
                        }
                    }
                }
            }

            OutlinedTextField(
                value = form.gateCommandText,
                onValueChange = { v -> onUpdateForm { it.copy(gateCommandText = v) } },
                label = { Text("Optional Tier-0 Gate Command (0-token argv, e.g. /usr/bin/check.sh)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            Spacer(Modifier.height(spacing.xxl))
        }
    }

    if (showDatePicker) {
        val initialUtcMidnightMillis = currentOnceZdt.toLocalDate()
            .atStartOfDay(ZoneOffset.UTC)
            .toInstant()
            .toEpochMilli()
        val datePickerState = rememberDatePickerState(initialSelectedDateMillis = initialUtcMidnightMillis)
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        val selectedMillis = datePickerState.selectedDateMillis
                        if (selectedMillis != null) {
                            val pickedDate = Instant.ofEpochMilli(selectedMillis).atZone(ZoneOffset.UTC).toLocalDate()
                            val combined = ZonedDateTime.of(pickedDate, currentOnceZdt.toLocalTime(), localZone)
                            onUpdateForm { it.copy(runAt = combined.toInstant().toString()) }
                        }
                        showDatePicker = false
                    },
                ) {
                    Text("OK", color = colors.signalCyan)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) {
                    Text("Cancel", color = colors.inkSecondary)
                }
            },
        ) {
            DatePicker(state = datePickerState)
        }
    }

    if (showTimePicker) {
        val timePickerState = rememberTimePickerState(
            initialHour = currentOnceZdt.hour,
            initialMinute = currentOnceZdt.minute,
            is24Hour = false,
        )
        AlertDialog(
            onDismissRequest = { showTimePicker = false },
            containerColor = colors.stratumRaised,
            shape = shapes.cardExpressive,
            tonalElevation = 0.dp,
            title = { Text("Select run time", style = type.titleBar, color = colors.inkPrimary) },
            text = { TimePicker(state = timePickerState) },
            confirmButton = {
                TextButton(
                    onClick = {
                        val pickedTime = LocalTime.of(timePickerState.hour, timePickerState.minute)
                        val combined = ZonedDateTime.of(currentOnceZdt.toLocalDate(), pickedTime, localZone)
                        onUpdateForm { it.copy(runAt = combined.toInstant().toString()) }
                        showTimePicker = false
                    },
                ) {
                    Text("OK", color = colors.signalCyan)
                }
            },
            dismissButton = {
                TextButton(onClick = { showTimePicker = false }) {
                    Text("Cancel", color = colors.inkSecondary)
                }
            },
        )
    }
}

internal fun describeCronExpression(rawExpr: String): String? {
    val expr = rawExpr.trim()
    if (expr.isEmpty()) return null
    when (expr.lowercase(Locale.US)) {
        "@hourly" -> return "Every hour on the hour"
        "@daily", "@midnight" -> return "Every day at 12:00 AM"
        "@weekly" -> return "Every Sunday at 12:00 AM"
        "@monthly" -> return "On the 1st of every month at 12:00 AM"
    }
    val parts = expr.split(Regex("\\s+"))
    if (parts.size != 5) return null
    val (min, hour, dom, mon, dow) = parts
    if (dom != "*" || mon != "*") return null

    if (min.startsWith("*/") && hour == "*" && dow == "*") {
        val step = min.removePrefix("*/").toIntOrNull() ?: return null
        return if (step == 1) "Every minute" else "Every $step minutes"
    }
    if (hour.startsWith("*/") && dow == "*") {
        val step = hour.removePrefix("*/").toIntOrNull() ?: return null
        val m = min.toIntOrNull() ?: 0
        return if (m == 0) "Every $step hours" else "Every $step hours at :%02d".format(Locale.US, m)
    }
    val h = hour.toIntOrNull() ?: return null
    val m = min.toIntOrNull() ?: return null
    if (h !in 0..23 || m !in 0..59) return null
    val timeStr = DateTimeFormatter.ofPattern("h:mm a", Locale.US).format(LocalTime.of(h, m))
    val dayStr = when (dow) {
        "*" -> "Every day"
        "1-5" -> "Weekdays (Mon–Fri)"
        "0,6", "6,0" -> "Weekends (Sat–Sun)"
        "0", "7" -> "Every Sunday"
        "1" -> "Every Monday"
        "2" -> "Every Tuesday"
        "3" -> "Every Wednesday"
        "4" -> "Every Thursday"
        "5" -> "Every Friday"
        "6" -> "Every Saturday"
        else -> "On day-of-week $dow"
    }
    return "$dayStr at $timeStr"
}
