package us.snakepit.gravitywell.ui.shell

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import us.snakepit.gravitywell.service.PendingSharePayload
import us.snakepit.gravitywell.theme.GravityWellTheme
import us.snakepit.gravitywell.ui.sessions.SessionBrowserItem
import us.snakepit.gravitywell.ui.sessions.basenameOfPath

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShareTargetSheet(
    payload: PendingSharePayload,
    attachedSessionId: String?,
    liveSessions: List<SessionBrowserItem>,
    onSendToSession: (String) -> Unit,
    onStartNewChat: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing

    val context = LocalContext.current
    val previewText = payload.formattedDraftText()
    val sharedFilenames = remember(payload.uris, context) {
        payload.uris.map { resolveSharedDisplayName(context, it) }
    }
    val currentSession = attachedSessionId?.let { sid -> liveSessions.firstOrNull { it.sessionId == sid } }
    val otherLive = liveSessions.filter { it.sessionId != attachedSessionId }.take(6)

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
                .heightIn(max = 580.dp)
                .padding(horizontal = spacing.lg, vertical = spacing.xs),
            verticalArrangement = Arrangement.spacedBy(spacing.sm),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("Share to Gravity Well", style = type.titleBar, color = colors.inkPrimary)
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, contentDescription = "Dismiss share sheet", tint = colors.inkSecondary)
                }
            }

            // Shared content preview card
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(shapes.md)
                    .background(colors.stratumWell)
                    .border(spacing.hairlineWidth, colors.hairline, shapes.md)
                    .padding(spacing.md),
                verticalArrangement = Arrangement.spacedBy(spacing.xs),
            ) {
                if (previewText.isNotBlank()) {
                    Text(
                        text = previewText,
                        style = type.bodyCompact,
                        color = colors.inkPrimary,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (payload.uris.isNotEmpty()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AttachFile,
                            contentDescription = null,
                            tint = colors.signalCyan,
                            modifier = Modifier.size(15.dp),
                        )
                        Text(
                            text = "${payload.uris.size} shared ${if (payload.uris.size == 1) "file" else "files"} (<= 10 MiB each)",
                            style = type.monoMicro,
                            color = colors.signalCyan,
                        )
                    }
                    sharedFilenames.take(4).forEach { name ->
                        Text(
                            text = "• $name",
                            style = type.monoMicro,
                            color = colors.inkSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (sharedFilenames.size > 4) {
                        Text(
                            text = "+${sharedFilenames.size - 4} more",
                            style = type.monoMicro,
                            color = colors.inkMuted,
                        )
                    }
                }
            }

            // Option 1: Current open chat
            if (currentSession != null) {
                ShareDestinationRow(
                    title = "Current chat · ${currentSession.title}",
                    subtitle = basenameOfPath(currentSession.cwd),
                    badge = "ACTIVE",
                    accent = true,
                    onClick = { onSendToSession(currentSession.sessionId) },
                )
            }

            // Option 2: Start new chat
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = spacing.touchFloor)
                    .clip(shapes.md)
                    .background(colors.signalCyanDim)
                    .border(spacing.hairlineWidth, colors.signalCyan, shapes.md)
                    .clickable(onClick = onStartNewChat)
                    .padding(horizontal = spacing.md, vertical = spacing.sm),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.sm),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = null,
                    tint = colors.signalCyan,
                    modifier = Modifier.size(18.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text("Start new chat", style = type.labelUi, color = colors.signalCyan)
                    Text(
                        text = if (payload.uris.isNotEmpty()) {
                            "Choose workspace & attach shared content"
                        } else {
                            "Pre-fill prompt in a fresh Antigravity session"
                        },
                        style = type.labelSmallUi,
                        color = colors.inkSecondary,
                    )
                }
            }

            // Option 3: Other live sessions
            if (otherLive.isNotEmpty()) {
                HorizontalDivider(thickness = spacing.hairlineWidth, color = colors.hairline)
                Text("LIVE CHATS", style = type.monoMicro, color = colors.inkMuted)
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(spacing.xs),
                    modifier = Modifier.weight(1f, fill = false),
                ) {
                    items(otherLive, key = { it.sessionId }) { sess ->
                        ShareDestinationRow(
                            title = sess.title,
                            subtitle = basenameOfPath(sess.cwd),
                            badge = if (sess.hasPendingGate) "GATE" else "LIVE",
                            accent = false,
                            onClick = { onSendToSession(sess.sessionId) },
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(spacing.sm))
        }
    }
}

@Composable
private fun ShareDestinationRow(
    title: String,
    subtitle: String,
    badge: String,
    accent: Boolean,
    onClick: () -> Unit,
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = spacing.touchFloor)
            .clip(shapes.md)
            .background(colors.stratumWell)
            .border(
                width = spacing.hairlineWidth,
                color = if (accent) colors.signalCyan else colors.hairline,
                shape = shapes.md,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = spacing.md, vertical = spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.sm),
    ) {
        Icon(
            imageVector = Icons.Rounded.Forum,
            contentDescription = null,
            tint = if (accent) colors.signalCyan else colors.inkSecondary,
            modifier = Modifier.size(18.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = type.labelUi,
                color = colors.inkPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    style = type.monoMicro,
                    color = colors.inkMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Box(
            modifier = Modifier
                .clip(shapes.pill)
                .background(if (accent) colors.signalCyanDim else colors.stratumRaised)
                .padding(horizontal = 8.dp, vertical = 2.dp),
        ) {
            Text(
                text = badge,
                style = type.monoMicro,
                color = if (accent) colors.signalCyan else colors.inkSecondary,
            )
        }
    }
}

private fun resolveSharedDisplayName(context: Context, uri: Uri): String {
    val queried = runCatching {
        context.contentResolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME),
            null,
            null,
            null,
        )?.use { cursor ->
            val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && cursor.moveToFirst()) {
                cursor.getString(idx)?.trim()?.ifEmpty { null }
            } else {
                null
            }
        }
    }.getOrNull()
    if (!queried.isNullOrBlank()) return queried
    val fallback = uri.lastPathSegment?.substringAfterLast('/')?.trim().orEmpty()
    return fallback.ifBlank { "shared-file" }
}
