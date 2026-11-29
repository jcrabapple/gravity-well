package us.snakepit.gravitywell.ui.sessions

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import us.snakepit.gravitywell.theme.GravityWellTheme

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HostFolderPickerSheet(
    state: FolderPickerState,
    onNavigate: (String) -> Unit,
    onNavigateUp: () -> Unit,
    onToggleShowHidden: () -> Unit,
    onFilterChange: (String) -> Unit,
    onConfirmSelection: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing

    val filteredItems = remember(state.items, state.filterQuery) {
        val q = state.filterQuery.trim().lowercase()
        if (q.isEmpty()) {
            state.items
        } else {
            state.items.filter { it.name.lowercase().contains(q) }
        }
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
                .heightIn(min = 380.dp, max = 660.dp)
                .padding(horizontal = spacing.lg, vertical = spacing.xs),
            verticalArrangement = Arrangement.spacedBy(spacing.sm),
        ) {
            // Header + Up / Show Hidden actions
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = if (state.targetField == FolderPickerTarget.EXTRA_DIR) {
                            "Add extra folder"
                        } else {
                            "Choose project folder"
                        },
                        style = type.headlineSection,
                        color = colors.inkPrimary,
                    )
                    Text(
                        text = state.currentPath.ifBlank { "Loading..." },
                        style = type.monoMicro,
                        color = colors.signalCyan,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onToggleShowHidden,
                        modifier = Modifier.defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor),
                    ) {
                        Icon(
                            imageVector = if (state.showHidden) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff,
                            contentDescription = if (state.showHidden) "Hide hidden folders" else "Show hidden folders",
                            tint = if (state.showHidden) colors.signalCyan else colors.inkMuted,
                        )
                    }
                    IconButton(
                        onClick = onNavigateUp,
                        enabled = state.parentPath != null && !state.isLoading,
                        modifier = Modifier.defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ArrowUpward,
                            contentDescription = "Parent folder",
                            tint = if (state.parentPath != null) colors.inkPrimary else colors.inkMuted,
                        )
                    }
                }
            }

            // Quick shortcut chips (Home, projects, etc.)
            if (state.shortcuts.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(spacing.xs),
                ) {
                    state.shortcuts.forEach { sc ->
                        val active = state.currentPath == sc.path
                        Box(
                            modifier = Modifier
                                .defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor)
                                .clip(shapes.pill)
                                .clickable { onNavigate(sc.path) }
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
                                    text = sc.name,
                                    style = type.labelSmallUi,
                                    color = if (active) colors.signalCyan else colors.inkSecondary,
                                )
                            }
                        }
                    }
                }
            }

            // Filter box for quick lookup inside large folders
            OutlinedTextField(
                value = state.filterQuery,
                onValueChange = onFilterChange,
                singleLine = true,
                textStyle = type.bodyCompact,
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = colors.inkMuted,
                        modifier = Modifier.size(18.dp),
                    )
                },
                trailingIcon = {
                    if (state.filterQuery.isNotEmpty()) {
                        IconButton(onClick = { onFilterChange("") }) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Clear filter",
                                tint = colors.inkMuted,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                },
                placeholder = {
                    Text("Filter subfolders...", style = type.bodyCompact, color = colors.inkMuted)
                },
                shape = shapes.md,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = colors.stratumWell,
                    unfocusedContainerColor = colors.stratumWell,
                    focusedBorderColor = colors.signalCyan,
                    unfocusedBorderColor = colors.hairline,
                    focusedTextColor = colors.inkPrimary,
                    unfocusedTextColor = colors.inkPrimary,
                ),
                modifier = Modifier.fillMaxWidth(),
            )

            if (!state.error.isNullOrBlank()) {
                Text(
                    text = state.error,
                    style = type.bodyCompact,
                    color = colors.signalCrimson,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(shapes.sm)
                        .background(colors.signalCrimsonDim)
                        .padding(horizontal = spacing.md, vertical = spacing.xs),
                )
            }

            // Subfolder list
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .heightIn(min = 160.dp, max = 340.dp)
                    .clip(shapes.md)
                    .background(colors.stratumWell)
                    .border(spacing.hairlineWidth, colors.hairline, shapes.md),
            ) {
                when {
                    state.isLoading -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(spacing.xl),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator(color = colors.signalCyan, modifier = Modifier.size(24.dp))
                        }
                    }
                    filteredItems.isEmpty() -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(spacing.xl),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = if (state.filterQuery.isNotBlank()) {
                                    "No subfolders matching \"${state.filterQuery}\"."
                                } else {
                                    "No subfolders here. Tap \"Select this folder\" below."
                                },
                                style = type.bodyCompact,
                                color = colors.inkMuted,
                            )
                        }
                    }
                    else -> {
                        LazyColumn(modifier = Modifier.fillMaxWidth()) {
                            items(filteredItems, key = { it.path }) { entry ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = spacing.touchFloor)
                                        .clickable { onNavigate(entry.path) }
                                        .padding(start = spacing.md, end = spacing.xs, top = 6.dp, bottom = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                                ) {
                                    Icon(
                                        imageVector = if (entry.isGitRepo) Icons.Rounded.FolderOpen else Icons.Rounded.Folder,
                                        contentDescription = null,
                                        tint = if (entry.isGitRepo) colors.signalCyan else colors.inkSecondary,
                                        modifier = Modifier.size(20.dp),
                                    )
                                    Text(
                                        text = entry.name,
                                        style = type.bodyCompact,
                                        color = colors.inkPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    if (entry.isGitRepo) {
                                        Box(
                                            modifier = Modifier
                                                .clip(shapes.pill)
                                                .background(colors.signalCyanDim)
                                                .padding(horizontal = 6.dp, vertical = 2.dp),
                                        ) {
                                            Text("GIT", style = type.monoMicro, color = colors.signalCyan)
                                        }
                                    }
                                    Box(
                                        modifier = Modifier
                                            .defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor)
                                            .clip(shapes.pill)
                                            .clickable { onConfirmSelection(entry.path) }
                                            .padding(horizontal = 4.dp, vertical = 6.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .defaultMinSize(minWidth = 44.dp, minHeight = 32.dp)
                                                .clip(shapes.pill)
                                                .background(colors.stratumRaised)
                                                .border(spacing.hairlineWidth, colors.hairlineStrong, shapes.pill)
                                                .padding(horizontal = 12.dp, vertical = 4.dp),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text("Use", style = type.labelSmallUi, color = colors.signalCyan)
                                        }
                                    }
                                    Icon(
                                        imageVector = Icons.Rounded.ChevronRight,
                                        contentDescription = "Open ${entry.name}",
                                        tint = colors.inkMuted,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                                HorizontalDivider(thickness = spacing.hairlineWidth, color = colors.hairline)
                            }
                        }
                    }
                }
            }

            // Primary action: select the currently open folder
            Button(
                onClick = { onConfirmSelection(state.currentPath) },
                enabled = state.currentPath.isNotBlank() && !state.isLoading,
                shape = shapes.pill,
                elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.signalCyan,
                    contentColor = colors.inkInverse,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = spacing.touchFloor),
            ) {
                Icon(imageVector = Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Select \"${basenameOfPath(state.currentPath.ifBlank { "/" })}\"",
                    style = type.labelUi,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(modifier = Modifier.height(spacing.sm))
        }
    }
}
