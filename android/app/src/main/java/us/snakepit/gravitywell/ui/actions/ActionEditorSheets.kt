package us.snakepit.gravitywell.ui.actions

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import us.snakepit.gravitywell.theme.GravityWellTheme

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
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var showDatePicker by remember { mutableStateOf(false) }
    var showTimePicker by remember { mutableStateOf(false) }
    val localZone = remember { ZoneId.systemDefault() }
    val currentOnceZdt = remember(form.runAt, localZone) {
        parseIsoInstantOrNull(form.runAt)?.atZone(localZone)
            ?: ZonedDateTime.now(localZone).plusHours(1).withMinute(0).withSecond(0).withNano(0)
    }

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
                    enabled = !form.isSubmitting,
                    modifier = Modifier.defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor),
                ) {
                    Text(if (form.isSubmitting) "Saving…" else "Save", color = colors.signalCyan)
                }
            }

            if (!form.errorMessage.isNullOrBlank()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(shapes.sm)
                        .background(colors.signalCrimsonDim)
                        .border(spacing.hairlineWidth, colors.signalCrimson, shapes.sm)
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
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(shapes.pill)
                    .background(colors.stratumRaised)
                    .padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                listOf("cron" to "Cron", "once" to "Once", "manual" to "Manual", "webhook" to "Hook").forEach { (trig, label) ->
                    val sel = form.triggerType == trig
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor)
                            .clip(shapes.pill)
                            .background(if (sel) colors.signalCyanDim else colors.stratumRaised)
                            .clickable(role = Role.Tab) {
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
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(label, style = type.labelSmallUi, color = if (sel) colors.signalCyan else colors.inkSecondary)
                    }
                }
            }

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
                                    .border(
                                        spacing.hairlineWidth,
                                        if (active) colors.signalCyan else colors.hairline,
                                        shapes.pill,
                                    )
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
                OutlinedTextField(
                    value = form.cronExpr,
                    onValueChange = { v -> onUpdateForm { it.copy(cronExpr = v) } },
                    label = { Text("Cron Expression (5-field)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                val cronSummary = remember(form.cronExpr) { describeCronExpression(form.cronExpr) }
                if (cronSummary != null) {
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
                if (form.nextRunsPreview.isNotEmpty()) {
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
                        OutlinedButton(
                            onClick = { showDatePicker = true },
                            shape = shapes.pill,
                            border = BorderStroke(spacing.hairlineWidth, colors.signalCyan),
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
                        OutlinedButton(
                            onClick = { showTimePicker = true },
                            shape = shapes.pill,
                            border = BorderStroke(spacing.hairlineWidth, colors.signalCyan),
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
                    if (form.runAt.isNotBlank()) {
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
                        .clip(shapes.sm)
                        .background(colors.stratumWell)
                        .border(spacing.hairlineWidth, colors.hairline, shapes.sm)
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

            OutlinedTextField(
                value = form.cwd,
                onValueChange = { v -> onUpdateForm { it.copy(cwd = v) } },
                label = { Text("Workspace Directory") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            Row(horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
                OutlinedTextField(
                    value = form.model,
                    onValueChange = { v -> onUpdateForm { it.copy(model = v) } },
                    label = { Text("Model") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = form.agent,
                    onValueChange = { v -> onUpdateForm { it.copy(agent = v) } },
                    label = { Text("Agent (optional)") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
            }

            // Thought Level & Session Mode
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(spacing.md),
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(spacing.xs),
                ) {
                    Text("Reasoning", style = type.labelUi, color = colors.inkSecondary)
                    Row(horizontalArrangement = Arrangement.spacedBy(spacing.xs)) {
                        listOf("low" to "Low", "medium" to "Med", "high" to "High").forEach { (lvl, label) ->
                            val sel = form.thoughtLevel == lvl
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor)
                                    .clip(shapes.pill)
                                    .clickable { onUpdateForm { it.copy(thoughtLevel = lvl) } }
                                    .padding(vertical = 6.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = 36.dp)
                                        .clip(shapes.pill)
                                        .background(if (sel) colors.signalCyanDim else colors.stratumRaised)
                                        .border(spacing.hairlineWidth, if (sel) colors.signalCyan else colors.hairline, shapes.pill),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = label,
                                        style = type.labelSmallUi,
                                        color = if (sel) colors.signalCyan else colors.inkSecondary,
                                    )
                                }
                            }
                        }
                    }
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(spacing.xs),
                ) {
                    Text("Session mode", style = type.labelUi, color = colors.inkSecondary)
                    Row(horizontalArrangement = Arrangement.spacedBy(spacing.xs)) {
                        listOf("ephemeral" to "Ephemeral", "rolling" to "Rolling").forEach { (id, label) ->
                            val sel = form.sessionMode == id
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor)
                                    .clip(shapes.pill)
                                    .clickable { onUpdateForm { it.copy(sessionMode = id) } }
                                    .padding(vertical = 6.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = 36.dp)
                                        .clip(shapes.pill)
                                        .background(if (sel) colors.signalCyanDim else colors.stratumRaised)
                                        .border(spacing.hairlineWidth, if (sel) colors.signalCyan else colors.hairline, shapes.pill),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = label,
                                        style = type.labelSmallUi,
                                        color = if (sel) colors.signalCyan else colors.inkSecondary,
                                    )
                                }
                            }
                        }
                    }
                }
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
            Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
                PERMISSION_POLICIES.forEach { (id, title, subtitle) ->
                    val sel = form.permissionPolicy == id
                    val accent = if (id == "unrestricted") colors.signalCrimson else colors.signalCyan
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(shapes.sm)
                            .background(if (sel) colors.stratumRaised else colors.chassisVoid)
                            .border(spacing.hairlineWidth, if (sel) accent else colors.hairline, shapes.sm)
                            .clickable { onUpdateForm { it.copy(permissionPolicy = id) } }
                            .padding(spacing.sm),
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
                                .border(spacing.hairlineWidth, if (sel) colors.signalCyan else colors.hairline, shapes.pill)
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
            containerColor = colors.stratumBase,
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

private fun parseIsoInstantOrNull(iso: String): Instant? {
    val clean = iso.trim()
    if (clean.isEmpty()) return null
    return runCatching { Instant.parse(clean) }.getOrNull()
        ?: runCatching { OffsetDateTime.parse(clean).toInstant() }.getOrNull()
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
