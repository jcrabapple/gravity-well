package us.snakepit.gravitywell.ui.sessions

import android.content.ClipData
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.toClipEntry
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.launch
import us.snakepit.gravitywell.cache.CachedQuickNote
import us.snakepit.gravitywell.theme.GravityWellTheme

val QUICK_NOTE_DELAY_OPTIONS: List<Int> = listOf(24, 12, 8, 4, 2, 1)

@Immutable
data class QuickNoteUiState(
    val isOpen: Boolean = false,
    val noteDraft: String = "",
    val selectedDelayHours: Int = 4,
    val highlightedNoteId: String? = null,
    val savedNotes: List<CachedQuickNote> = emptyList(),
    val error: String? = null,
) {
    val pendingCount: Int
        get() = savedNotes.count { !it.fired }
}

private val quickNoteTimeFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("h:mm a", Locale.US)

private val quickNoteDateTimeFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("MMM d · h:mm a", Locale.US)

internal fun formatReminderTargetLabel(
    targetEpochMs: Long,
    nowEpochMs: Long = System.currentTimeMillis(),
    zoneId: ZoneId = ZoneId.systemDefault(),
): String {
    val targetDt = Instant.ofEpochMilli(targetEpochMs).atZone(zoneId)
    val today = Instant.ofEpochMilli(nowEpochMs).atZone(zoneId).toLocalDate()
    val targetDate: LocalDate = targetDt.toLocalDate()
    return when {
        targetDate == today -> "Today · ${quickNoteTimeFormatter.format(targetDt)}"
        targetDate == today.plusDays(1) -> "Tomorrow · ${quickNoteTimeFormatter.format(targetDt)}"
        else -> quickNoteDateTimeFormatter.format(targetDt)
    }
}

@Composable
fun QuickNoteOverlayDialog(
    state: QuickNoteUiState,
    onDraftChange: (String) -> Unit,
    onSelectDelayHours: (Int) -> Unit,
    onSaveReminder: () -> Unit,
    onStartChatFromNote: (String) -> Unit = {},
    onSnoozeNote: (String) -> Unit,
    onDeleteNote: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing
    val clipboard = LocalClipboard.current
    val coroutineScope = rememberCoroutineScope()
    var copiedNoteId by remember { mutableStateOf<String?>(null) }

    val highlighted = remember(state.highlightedNoteId, state.savedNotes) {
        state.highlightedNoteId?.let { id -> state.savedNotes.firstOrNull { it.noteId == id } }
    }
    val previewTargetMs = remember(state.selectedDelayHours, state.isOpen) {
        System.currentTimeMillis() + state.selectedDelayHours.toLong() * 3_600_000L
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .widthIn(max = 460.dp)
                .heightIn(max = 640.dp)
                .clip(shapes.cardExpressive)
                .background(colors.stratumBase)
                .border(spacing.hairlineWidth, colors.hairline, shapes.cardExpressive)
                .verticalScroll(rememberScrollState())
                .padding(spacing.lg),
            verticalArrangement = Arrangement.spacedBy(spacing.md),
        ) {
            // ── Header ───────────────────────────────────────────────────────
            Row(
                modifier = Modifier.fillMaxWidth(),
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
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(colors.signalAmberDim),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Bolt,
                            contentDescription = null,
                            tint = colors.signalAmber,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Column {
                        Text("Quick note", style = type.headlineSection, color = colors.inkPrimary)
                        Text(
                            text = "Set a reminder for a bug or idea to tackle later",
                            style = type.labelSmallUi,
                            color = colors.inkSecondary,
                        )
                    }
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.defaultMinSize(
                        minWidth = spacing.touchFloor,
                        minHeight = spacing.touchFloor,
                    ),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close quick note",
                        tint = colors.inkSecondary,
                    )
                }
            }

            // ── Highlighted Reminder (when opened from a notification tap) ───
            if (highlighted != null) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(shapes.cardRow)
                        .background(colors.signalAmberDim)
                        .padding(spacing.md),
                    verticalArrangement = Arrangement.spacedBy(spacing.sm),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.NotificationsActive,
                            contentDescription = null,
                            tint = colors.signalAmber,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = "REMINDER",
                            style = type.monoMicro,
                            color = colors.signalAmber,
                        )
                    }
                    Text(
                        text = highlighted.content,
                        style = type.bodyProse,
                        color = colors.inkPrimary,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(spacing.xs, Alignment.End),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TextButton(
                            onClick = {
                                coroutineScope.launch {
                                    clipboard.setClipEntry(
                                        ClipData.newPlainText("Quick note", highlighted.content).toClipEntry(),
                                    )
                                    copiedNoteId = highlighted.noteId
                                }
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            modifier = Modifier.defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor),
                        ) {
                            Text(
                                text = if (copiedNoteId == highlighted.noteId) "Copied" else "Copy",
                                style = type.labelSmallUi,
                                color = colors.inkPrimary,
                            )
                        }
                        OutlinedButton(
                            onClick = { onSnoozeNote(highlighted.noteId) },
                            shape = shapes.pill,
                            border = BorderStroke(spacing.hairlineWidth, colors.signalAmber),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier.defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor),
                        ) {
                            Text("Snooze 1h", style = type.labelSmallUi, color = colors.signalAmber)
                        }
                        Button(
                            onClick = { onStartChatFromNote(highlighted.noteId) },
                            shape = shapes.pill,
                            elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = colors.signalCyan,
                                contentColor = colors.inkInverse,
                            ),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                            modifier = Modifier.defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor),
                        ) {
                            Text("Start chat", style = type.labelSmallUi)
                        }
                    }
                }
            }

            // ── Medium Note Text Box ─────────────────────────────────────────
            OutlinedTextField(
                value = state.noteDraft,
                onValueChange = onDraftChange,
                placeholder = {
                    Text(
                        text = "What do you want to build or fix later?",
                        style = type.bodyProse,
                        color = colors.inkMuted,
                    )
                },
                minLines = 4,
                maxLines = 7,
                textStyle = type.bodyProse,
                shape = shapes.md,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = colors.stratumWell,
                    unfocusedContainerColor = colors.stratumWell,
                    focusedBorderColor = colors.signalAmber,
                    unfocusedBorderColor = colors.hairline,
                    focusedTextColor = colors.inkPrimary,
                    unfocusedTextColor = colors.inkPrimary,
                    cursorColor = colors.signalAmber,
                ),
                modifier = Modifier.fillMaxWidth(),
            )

            // ── Remind-In Duration Pills (24h, 12h, 8h, 4h, 2h, 1h) ──────────
            Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Remind me in", style = type.labelUi, color = colors.inkSecondary)
                    Text(
                        text = formatReminderTargetLabel(previewTargetMs),
                        style = type.monoMicro,
                        color = colors.signalAmber,
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    QUICK_NOTE_DELAY_OPTIONS.forEach { hours ->
                        val selected = state.selectedDelayHours == hours
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor)
                                .clip(shapes.pill)
                                .clickable(role = Role.RadioButton) { onSelectDelayHours(hours) }
                                .padding(vertical = 4.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 40.dp)
                                    .clip(shapes.pill)
                                    .background(if (selected) colors.signalAmberDim else colors.stratumRaised)
                                    .border(
                                        spacing.hairlineWidth,
                                        if (selected) colors.signalAmber else colors.hairline,
                                        shapes.pill,
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = "${hours}h",
                                    style = type.labelSmallUi,
                                    color = if (selected) colors.signalAmber else colors.inkSecondary,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }

            if (!state.error.isNullOrBlank()) {
                Text(
                    text = state.error,
                    style = type.bodyCompact,
                    color = colors.signalCrimson,
                )
            }

            // ── Save Button ──────────────────────────────────────────────────
            Button(
                onClick = onSaveReminder,
                enabled = state.noteDraft.isNotBlank(),
                shape = shapes.pill,
                elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.signalAmber,
                    contentColor = colors.inkInverse,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = spacing.touchFloor),
            ) {
                Icon(
                    imageVector = Icons.Rounded.NotificationsActive,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Remind me in ${state.selectedDelayHours}h",
                    style = type.labelUi,
                )
            }

            // ── Existing Scheduled & Recent Notes ────────────────────────────
            val remainingNotes = state.savedNotes.filterNot { it.noteId == highlighted?.noteId }
            if (remainingNotes.isNotEmpty()) {
                HorizontalDivider(thickness = spacing.hairlineWidth, color = colors.hairline)
                Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
                    Text(
                        text = "Scheduled notes (${remainingNotes.size})",
                        style = type.labelSmallUi,
                        color = colors.inkMuted,
                    )
                    remainingNotes.take(6).forEach { note ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(shapes.sm)
                                .background(colors.stratumRaised)
                                .border(spacing.hairlineWidth, colors.hairline, shapes.sm)
                                .padding(start = spacing.md, end = spacing.xs, top = spacing.xs, bottom = spacing.xs),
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
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Schedule,
                                        contentDescription = null,
                                        tint = if (note.fired) colors.signalEmerald else colors.signalAmber,
                                        modifier = Modifier.size(12.dp),
                                    )
                                    Text(
                                        text = if (note.fired) {
                                            "Notified · ${formatReminderTargetLabel(note.remindAtMs)}"
                                        } else {
                                            formatReminderTargetLabel(note.remindAtMs)
                                        },
                                        style = type.monoMicro,
                                        color = if (note.fired) colors.signalEmerald else colors.inkMuted,
                                    )
                                }
                            }
                            IconButton(
                                onClick = { onStartChatFromNote(note.noteId) },
                                modifier = Modifier.size(spacing.touchFloor),
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.Chat,
                                    contentDescription = "Start chat from quick note",
                                    tint = colors.signalCyan,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            IconButton(
                                onClick = {
                                    coroutineScope.launch {
                                        clipboard.setClipEntry(
                                            ClipData.newPlainText("Quick note", note.content).toClipEntry(),
                                        )
                                        copiedNoteId = note.noteId
                                    }
                                },
                                modifier = Modifier.size(spacing.touchFloor),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ContentCopy,
                                    contentDescription = "Copy quick note",
                                    tint = if (copiedNoteId == note.noteId) colors.signalEmerald else colors.inkMuted,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                            IconButton(
                                onClick = { onDeleteNote(note.noteId) },
                                modifier = Modifier.size(spacing.touchFloor),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = "Delete quick note",
                                    tint = colors.signalCrimson,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
