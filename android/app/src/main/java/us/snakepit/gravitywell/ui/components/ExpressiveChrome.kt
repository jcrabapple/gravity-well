package us.snakepit.gravitywell.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import us.snakepit.gravitywell.theme.GravityWellTheme

/**
 * Bottom clearance injected by the adaptive shell while the floating phone navigation
 * capsule is visible, collapsing to 0.dp on expanded tablet rails and detail views.
 */
val LocalBottomNavigationInset = compositionLocalOf { 0.dp }

/**
 * Pure shape helper for Material 3 Expressive grouped settings/action lists:
 * outer corners use [outerRadius] while inner splits use [innerRadius].
 */
fun groupedItemShape(
    index: Int,
    count: Int,
    outerRadius: Dp = 24.dp,
    innerRadius: Dp = 6.dp,
): RoundedCornerShape {
    require(count > 0) { "count must be positive" }
    require(index in 0 until count) { "index $index out of bounds for count $count" }
    return when {
        count == 1 -> RoundedCornerShape(outerRadius)
        index == 0 -> RoundedCornerShape(
            topStart = outerRadius,
            topEnd = outerRadius,
            bottomStart = innerRadius,
            bottomEnd = innerRadius,
        )
        index == count - 1 -> RoundedCornerShape(
            topStart = innerRadius,
            topEnd = innerRadius,
            bottomStart = outerRadius,
            bottomEnd = outerRadius,
        )
        else -> RoundedCornerShape(innerRadius)
    }
}

/**
 * Circular tonal chrome button with a guaranteed 48.dp touch target wrapping a 40.dp circle.
 */
@Composable
fun ExpressiveCircleIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    containerColor: Color = GravityWellTheme.colors.stratumRaised,
    contentColor: Color = GravityWellTheme.colors.inkPrimary,
    enabled: Boolean = true,
) {
    val spacing = GravityWellTheme.spacing
    val resolvedTint = if (enabled) contentColor else GravityWellTheme.colors.inkMuted

    Box(
        modifier = modifier
            .defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor)
            .clip(CircleShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(containerColor),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = resolvedTint,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

/**
 * Material 3 Expressive connected segmented control with pill outer ends,
 * tight 4.dp inner gaps, 8.dp inner corners, and spring-animated selection fills.
 */
@Composable
fun <T> ExpressiveConnectedSegmentedBar(
    options: List<T>,
    selected: T,
    label: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    unselectedContainerColor: Color = GravityWellTheme.colors.stratumBase,
    badgeCount: ((T) -> Int)? = null,
    badgeColor: ((T) -> Color?)? = null,
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing
    val effectsSpec = MaterialTheme.motionScheme.fastEffectsSpec<Color>()

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(shapes.pill)
            .background(unselectedContainerColor),
        horizontalArrangement = Arrangement.spacedBy(0.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        options.forEachIndexed { index, option ->
            val isSelected = option == selected
            val bgColor by animateColorAsState(
                targetValue = if (isSelected) colors.signalCyanDim else unselectedContainerColor,
                animationSpec = effectsSpec,
                label = "segment_bg_$index",
            )
            val fgColor by animateColorAsState(
                targetValue = when {
                    !enabled -> colors.inkMuted
                    isSelected -> colors.signalCyan
                    else -> colors.inkSecondary
                },
                animationSpec = effectsSpec,
                label = "segment_fg_$index",
            )
            val count = badgeCount?.invoke(option) ?: 0
            val countColor = badgeColor?.invoke(option) ?: fgColor

            Box(
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor)
                    .clip(shapes.pill)
                    .clickable(enabled = enabled, role = Role.Tab) { onSelect(option) }
                    .semantics { this.selected = isSelected }
                    .padding(4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 40.dp)
                        .clip(shapes.pill)
                        .background(bgColor)
                        .padding(horizontal = spacing.xs),
                    contentAlignment = Alignment.Center,
                ) {
                    if (count > 0) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = label(option),
                                style = type.labelUi,
                                color = fgColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            Text(
                                text = count.toString(),
                                style = type.monoMicro,
                                color = countColor,
                                maxLines = 1,
                            )
                        }
                    } else {
                        Text(
                            text = label(option),
                            style = type.labelUi,
                            color = fgColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Borderless tonal pill selector wrapping a 38.dp visual pill inside a 48.dp minimum touch target.
 */
@Composable
fun ExpressivePillSelector(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    leadingIcon: ImageVector? = null,
    trailingIcon: ImageVector? = null,
    containerColor: Color = if (selected) {
        GravityWellTheme.colors.signalCyanDim
    } else {
        GravityWellTheme.colors.stratumRaised
    },
    contentColor: Color = if (selected) {
        GravityWellTheme.colors.signalCyan
    } else {
        GravityWellTheme.colors.inkPrimary
    },
) {
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing
    val type = GravityWellTheme.typography

    Box(
        modifier = modifier
            .defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor)
            .clip(shapes.pill)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 5.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier
                .defaultMinSize(minHeight = 38.dp)
                .clip(shapes.pill)
                .background(containerColor)
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (leadingIcon != null) {
                Icon(
                    imageVector = leadingIcon,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(16.dp),
                )
            }
            Text(
                text = label,
                style = type.labelUi,
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (trailingIcon != null) {
                Icon(
                    imageVector = trailingIcon,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

/**
 * Calm floating Material 3 Expressive popover menu with zero drop shadows and whisper hairline.
 */
@Composable
fun ExpressiveDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = GravityWellTheme.colors
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing

    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        containerColor = colors.stratumRaised,
        tonalElevation = spacing.elevationZero,
        shadowElevation = spacing.elevationZero,
        shape = shapes.cardExpressive,
        border = BorderStroke(spacing.hairlineWidth, colors.hairline),
        content = content,
    )
}

/**
 * Morphing Material 3 Expressive loading indicator wrapper.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ExpressiveLoadingSpinner(
    modifier: Modifier = Modifier,
    color: Color = GravityWellTheme.colors.signalCyan,
    size: Dp = 24.dp,
) {
    LoadingIndicator(
        modifier = modifier.size(size),
        color = color,
    )
}

/**
 * Shared GravityWell color mapping for Material 3 [androidx.compose.material3.OutlinedTextField].
 */
@Composable
fun gravityWellOutlinedTextFieldColors(
    containerColor: Color = GravityWellTheme.colors.stratumWell,
    focusedBorderColor: Color = GravityWellTheme.colors.signalCyan,
    unfocusedBorderColor: Color = GravityWellTheme.colors.hairline,
    textColor: Color = GravityWellTheme.colors.inkPrimary,
    errorBorderColor: Color = Color.Unspecified,
    cursorColor: Color = Color.Unspecified,
    focusedLabelColor: Color = Color.Unspecified,
    unfocusedLabelColor: Color = Color.Unspecified,
): TextFieldColors = OutlinedTextFieldDefaults.colors(
    focusedContainerColor = containerColor,
    unfocusedContainerColor = containerColor,
    focusedBorderColor = focusedBorderColor,
    unfocusedBorderColor = unfocusedBorderColor,
    errorBorderColor = errorBorderColor,
    focusedTextColor = textColor,
    unfocusedTextColor = textColor,
    cursorColor = cursorColor,
    focusedLabelColor = focusedLabelColor,
    unfocusedLabelColor = unfocusedLabelColor,
)
