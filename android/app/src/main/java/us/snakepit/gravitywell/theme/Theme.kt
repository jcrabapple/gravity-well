package us.snakepit.gravitywell.theme

import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf

val LocalAppTheme = staticCompositionLocalOf { AppTheme.OBSIDIAN }

object GravityWellTheme {
    const val DYNAMIC_COLOR: Boolean = false

    val appTheme: AppTheme
        @Composable
        @ReadOnlyComposable
        get() = LocalAppTheme.current

    val colors: GravityWellColors
        @Composable
        @ReadOnlyComposable
        get() = LocalGravityWellColors.current

    val typography: GravityWellTypography
        @Composable
        @ReadOnlyComposable
        get() = LocalGravityWellTypography.current

    val shapes: GravityWellShapes
        @Composable
        @ReadOnlyComposable
        get() = LocalGravityWellShapes.current

    val spacing: GravityWellSpacingTokens
        @Composable
        @ReadOnlyComposable
        get() = LocalGravityWellSpacing.current
}

/**
 * Canonical Material 3 Expressive theme wrapper for Gravity Well supporting Obsidian (default),
 * Classic Slate, Antigravity Dark, and Antigravity Light presets.
 * dynamicColor is strictly disabled (false) so system wallpaper colors never leak in.
 */
@Composable
fun GravityWellTheme(
    appTheme: AppTheme = AppTheme.OBSIDIAN,
    @Suppress("UNUSED_PARAMETER") dynamicColor: Boolean = false,
    content: @Composable () -> Unit,
) {
    // Hard invariant per DESIGN.md & DIRECTION-gravity-well.md: dynamicColor is always false.
    val useDynamicColor = false
    check(!useDynamicColor)

    CompositionLocalProvider(
        LocalAppTheme provides appTheme,
        LocalGravityWellColors provides appTheme.colors(),
        LocalGravityWellTypography provides DefaultGravityWellTypography,
        LocalGravityWellShapes provides DefaultGravityWellShapes,
        LocalGravityWellSpacing provides DefaultGravityWellSpacing,
    ) {
        MaterialExpressiveTheme(
            colorScheme = appTheme.materialColorScheme(),
            motionScheme = MotionScheme.expressive(),
            typography = GravityWellMaterialTypography,
            shapes = GravityWellMaterialShapes,
            content = content,
        )
    }
}
