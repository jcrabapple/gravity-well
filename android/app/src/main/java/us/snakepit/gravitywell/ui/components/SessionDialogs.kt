package us.snakepit.gravitywell.ui.components

import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import us.snakepit.gravitywell.theme.GravityWellTheme

@Composable
fun RenameChatDialog(
    draft: String,
    onDraftChange: (String) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val spacing = GravityWellTheme.spacing
    val shapes = GravityWellTheme.shapes

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.stratumBase,
        tonalElevation = spacing.elevationZero,
        shape = shapes.lg,
        title = {
            Text("Rename chat", style = type.titleBar, color = colors.inkPrimary)
        },
        text = {
            OutlinedTextField(
                value = draft,
                onValueChange = onDraftChange,
                singleLine = true,
                textStyle = type.bodyProse,
                shape = shapes.sm,
                colors = gravityWellOutlinedTextFieldColors(),
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                modifier = Modifier.defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor),
            ) {
                Text("Save", style = type.labelUi, color = colors.signalCyan)
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor),
            ) {
                Text("Cancel", style = type.labelUi, color = colors.inkSecondary)
            }
        },
    )
}

@Composable
fun DeleteChatDialog(
    sessionTitle: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    isDeleting: Boolean = false,
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val spacing = GravityWellTheme.spacing
    val shapes = GravityWellTheme.shapes

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.stratumBase,
        tonalElevation = spacing.elevationZero,
        shape = shapes.lg,
        title = {
            Text("Delete chat?", style = type.titleBar, color = colors.inkPrimary)
        },
        text = {
            Text(
                text = "Permanently remove \"$sessionTitle\" from Gravity Well? This cannot be undone.",
                style = type.bodyCompact,
                color = colors.inkSecondary,
            )
        },
        confirmButton = {
            TextButton(
                enabled = !isDeleting,
                onClick = onConfirm,
                modifier = Modifier.defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor),
            ) {
                Text(
                    text = if (isDeleting) "Deleting..." else "Delete",
                    style = type.labelUi,
                    color = colors.signalCrimson,
                )
            }
        },
        dismissButton = {
            TextButton(
                enabled = !isDeleting,
                onClick = onDismiss,
                modifier = Modifier.defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor),
            ) {
                Text("Cancel", style = type.labelUi, color = colors.inkSecondary)
            }
        },
    )
}
