package us.snakepit.gravitywell.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import us.snakepit.gravitywell.net.ErrorBannerState
import us.snakepit.gravitywell.net.ErrorRecoveryAction
import us.snakepit.gravitywell.theme.GravityWellTheme

/**
 * Shared actionable error recovery banner modeled on VoiceRecoveryBanner.
 * Renders a leading alert icon, plain-language copy in [GravityWellTheme.colors.inkPrimary],
 * an optional primary recovery pill ("Retry" or "Check Host"), and a dismiss icon button.
 * All interactive targets honor [GravityWellTheme.spacing.touchFloor] (48dp).
 */
@Composable
fun RecoveryErrorBanner(
    banner: ErrorBannerState,
    onRetry: () -> Unit,
    onCheckHost: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing

    val primaryActionLabel = banner.actionLabel
    val onPrimaryAction: (() -> Unit)? = when (banner.action) {
        ErrorRecoveryAction.RETRY -> onRetry
        ErrorRecoveryAction.CHECK_HOST -> onCheckHost
        ErrorRecoveryAction.NONE -> null
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(shapes.cardRow)
            .background(colors.signalCrimsonDim)
            .border(spacing.hairlineWidth, colors.signalCrimson.copy(alpha = 0.35f), shapes.cardRow)
            .padding(start = spacing.md, end = spacing.xs, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.sm),
    ) {
        Icon(
            imageVector = Icons.Rounded.WarningAmber,
            contentDescription = null,
            tint = colors.signalCrimson,
            modifier = Modifier.size(20.dp),
        )
        Text(
            text = banner.message,
            style = type.bodyCompact,
            color = colors.inkPrimary,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            if (primaryActionLabel != null && onPrimaryAction != null) {
                Box(
                    modifier = Modifier
                        .defaultMinSize(minHeight = spacing.touchFloor)
                        .clickable(role = Role.Button, onClick = onPrimaryAction),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .defaultMinSize(minHeight = 36.dp)
                            .clip(shapes.pill)
                            .background(colors.signalCrimson)
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = primaryActionLabel,
                            style = type.labelSmallUi,
                            color = colors.inkInverse,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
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
                    contentDescription = "Dismiss error",
                    tint = colors.inkSecondary,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}
