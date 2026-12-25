package us.snakepit.gravitywell.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

enum class AppTheme(
    val storageValue: String,
    val label: String,
    val description: String,
    val isLight: Boolean,
) {
    OBSIDIAN(
        storageValue = "obsidian",
        label = "Obsidian",
        description = "True OLED obsidian canvas with tonal surfaces and calm sky-blue accents",
        isLight = false,
    ),
    GRAVITY_WELL(
        storageValue = "gravity-well",
        label = "Classic Slate",
        description = "Deep blue-slate dark canvas with electric cyan accents",
        isLight = false,
    ),
    ANTIGRAVITY_DARK(
        storageValue = "antigravity-dark",
        label = "Antigravity Dark",
        description = "Official neutral charcoal dark surfaces with Google Blue accents",
        isLight = false,
    ),
    ANTIGRAVITY_LIGHT(
        storageValue = "antigravity-light",
        label = "Antigravity Light",
        description = "Clean gallery-white surfaces with Google Blue accents",
        isLight = true,
    ),
    ;

    fun colors(): GravityWellColors = when (this) {
        OBSIDIAN -> ObsidianGravityWellColors
        GRAVITY_WELL -> DefaultGravityWellColors
        ANTIGRAVITY_DARK -> AntigravityDarkGravityWellColors
        ANTIGRAVITY_LIGHT -> AntigravityLightGravityWellColors
    }

    fun materialColorScheme(): ColorScheme = when (this) {
        OBSIDIAN -> ObsidianDarkColorScheme
        GRAVITY_WELL -> GravityWellDarkColorScheme
        ANTIGRAVITY_DARK -> AntigravityDarkColorScheme
        ANTIGRAVITY_LIGHT -> AntigravityLightColorScheme
    }

    companion object {
        fun fromStorageValue(value: String?): AppTheme =
            entries.firstOrNull { it.storageValue.equals(value?.trim(), ignoreCase = true) }
                ?: OBSIDIAN
    }
}

/**
 * Primary Material 3 Expressive Obsidian palette (DESIGN.md).
 * Literal Color(0x...) declarations live exclusively in this file.
 */
object ObsidianPalette {
    val ChassisVoid = Color(0xFF050608)
    val StratumBase = Color(0xFF111217)
    val StratumRaised = Color(0xFF1C1E26)
    val StratumElevated = Color(0xFF262833)
    val StratumUser = Color(0xFF1C1E26)
    val StratumWell = Color(0xFF0B0D12)
    val InlineCodeBg = Color(0xFF141925)
    val InlineCodeInk = Color(0xFF93B4E8)
    val AmbientGlow = Color(0xFF1A2B52)

    val Hairline = Color(0xFF232631)
    val HairlineStrong = Color(0xFF343846)

    val InkPrimary = Color(0xFFF3F4F8)
    val InkSecondary = Color(0xFFA6ADBE)
    val InkMuted = Color(0xFF8890A4)
    val InkInverse = Color(0xFF050608)

    val SignalCyan = Color(0xFF8AB4F8)
    val SignalCyanDim = Color(0xFF192840)
    val SignalAmber = Color(0xFFF6C358)
    val SignalAmberDim = Color(0xFF2B2416)
    val SignalEmerald = Color(0xFF6DD58C)
    val SignalEmeraldDim = Color(0xFF0F261A)
    val SignalCrimson = Color(0xFFF28B82)
    val SignalCrimsonDim = Color(0xFF2A1617)
    val SignalViolet = Color(0xFFC58AF9)
    val SignalVioletDim = Color(0xFF261B38)

    val DiffAddBg = Color(0xFF0F261A)
    val DiffAddWordBg = Color(0xFF1B452F)
    val DiffAddInk = Color(0xFF6DD58C)
    val DiffDelBg = Color(0xFF2A1617)
    val DiffDelWordBg = Color(0xFF4F2326)
    val DiffDelInk = Color(0xFFF28B82)
    val DiffHunkBg = Color(0xFF151822)

    val ScrimOverlay = Color(0xCC020305)
}

/**
 * Gravity Well modern dark chat palette (docs/creative/DIRECTION-gravity-well.md).
 * Literal Color(0x...) declarations live exclusively in this file.
 */
object GravityWellPalette {
    val ChassisVoid = Color(0xFF0E1117)
    val StratumBase = Color(0xFF151A23)
    val StratumRaised = Color(0xFF1E2533)
    val StratumElevated = Color(0xFF273042)
    val StratumUser = Color(0xFF1C3554)
    val StratumWell = Color(0xFF0B0E14)
    val InlineCodeBg = Color(0xFF162033)
    val InlineCodeInk = Color(0xFF7DD3FC)
    val AmbientGlow = Color(0xFF13293D)

    val Hairline = Color(0xFF252D3D)
    val HairlineStrong = Color(0xFF364257)

    val InkPrimary = Color(0xFFEDF2F7)
    val InkSecondary = Color(0xFF9BA7BA)
    val InkMuted = Color(0xFF8492A6)
    val InkInverse = Color(0xFF0B0E14)

    val SignalCyan = Color(0xFF38BDF8)
    val SignalCyanDim = Color(0xFF13293D)
    val SignalAmber = Color(0xFFF59E0B)
    val SignalAmberDim = Color(0xFF2E220F)
    val SignalEmerald = Color(0xFF34D399)
    val SignalEmeraldDim = Color(0xFF112C23)
    val SignalCrimson = Color(0xFFF87171)
    val SignalCrimsonDim = Color(0xFF35191F)
    val SignalViolet = Color(0xFFA78BFA)
    val SignalVioletDim = Color(0xFF241C3A)

    val DiffAddBg = Color(0xFF112C23)
    val DiffAddWordBg = Color(0xFF1D4D3C)
    val DiffAddInk = Color(0xFF34D399)
    val DiffDelBg = Color(0xFF35191F)
    val DiffDelWordBg = Color(0xFF5A232B)
    val DiffDelInk = Color(0xFFF87171)
    val DiffHunkBg = Color(0xFF161D29)

    val ScrimOverlay = Color(0xCC07090D)
}

/**
 * Official Google Antigravity desktop dark aesthetic:
 * neutral obsidian/charcoal surfaces + Google/Gemini Blue and calm Material 3 semantic accents.
 */
object AntigravityDarkPalette {
    val ChassisVoid = Color(0xFF131314)
    val StratumBase = Color(0xFF1B1C1E)
    val StratumRaised = Color(0xFF26282B)
    val StratumElevated = Color(0xFF31343A)
    val StratumUser = Color(0xFF242B38)
    val StratumWell = Color(0xFF0E0F10)
    val InlineCodeBg = Color(0xFF20242C)
    val InlineCodeInk = Color(0xFF93B4E8)
    val AmbientGlow = Color(0xFF1D2A3F)

    val Hairline = Color(0xFF2E3033)
    val HairlineStrong = Color(0xFF444746)

    val InkPrimary = Color(0xFFE3E3E3)
    val InkSecondary = Color(0xFFC4C7C5)
    val InkMuted = Color(0xFF8E918F)
    val InkInverse = Color(0xFF0E0F10)

    val SignalCyan = Color(0xFF8AB4F8)
    val SignalCyanDim = Color(0xFF1D2A3F)
    val SignalAmber = Color(0xFFFDD663)
    val SignalAmberDim = Color(0xFF332B14)
    val SignalEmerald = Color(0xFF81C995)
    val SignalEmeraldDim = Color(0xFF152D1E)
    val SignalCrimson = Color(0xFFF28B82)
    val SignalCrimsonDim = Color(0xFF381C1B)
    val SignalViolet = Color(0xFFC58AF9)
    val SignalVioletDim = Color(0xFF2B1F3A)

    val DiffAddBg = Color(0xFF152D1E)
    val DiffAddWordBg = Color(0xFF1E462C)
    val DiffAddInk = Color(0xFF81C995)
    val DiffDelBg = Color(0xFF381C1B)
    val DiffDelWordBg = Color(0xFF5C2624)
    val DiffDelInk = Color(0xFFF28B82)
    val DiffHunkBg = Color(0xFF1E2024)

    val ScrimOverlay = Color(0xCC0A0A0B)
}

/**
 * Official Google Antigravity desktop light aesthetic:
 * crisp white canvas, soft cool paper panels, and WCAG AA Google Material 3 Blue accents.
 */
object AntigravityLightPalette {
    val ChassisVoid = Color(0xFFFFFFFF)
    val StratumBase = Color(0xFFF8F9FA)
    val StratumRaised = Color(0xFFF0F4F9)
    val StratumElevated = Color(0xFFE3EAF4)
    val StratumUser = Color(0xFFE8F0FE)
    val StratumWell = Color(0xFFF1F3F4)
    val InlineCodeBg = Color(0xFFEEF2F8)
    val InlineCodeInk = Color(0xFF0B57D0)
    val AmbientGlow = Color(0xFFD3E3FD)

    val Hairline = Color(0xFFE3E3E3)
    val HairlineStrong = Color(0xFFC4C7C5)

    val InkPrimary = Color(0xFF1F1F1F)
    val InkSecondary = Color(0xFF444746)
    val InkMuted = Color(0xFF5F6368)
    val InkInverse = Color(0xFFFFFFFF)

    val SignalCyan = Color(0xFF0B57D0)
    val SignalCyanDim = Color(0xFFE8F0FE)
    val SignalAmber = Color(0xFFB06000)
    val SignalAmberDim = Color(0xFFFEF7E0)
    val SignalEmerald = Color(0xFF137333)
    val SignalEmeraldDim = Color(0xFFE6F4EA)
    val SignalCrimson = Color(0xFFC5221F)
    val SignalCrimsonDim = Color(0xFFFCE8E6)
    val SignalViolet = Color(0xFF7627BB)
    val SignalVioletDim = Color(0xFFF3E8FD)

    val DiffAddBg = Color(0xFFE6F4EA)
    val DiffAddWordBg = Color(0xFFCEEAD6)
    val DiffAddInk = Color(0xFF137333)
    val DiffDelBg = Color(0xFFFCE8E6)
    val DiffDelWordBg = Color(0xFFFAD2CF)
    val DiffDelInk = Color(0xFFC5221F)
    val DiffHunkBg = Color(0xFFF0F4F9)

    val ScrimOverlay = Color(0x661F1F1F)
}

@Immutable
data class GravityWellColors(
    val isLight: Boolean = false,
    val chassisVoid: Color = GravityWellPalette.ChassisVoid,
    val stratumBase: Color = GravityWellPalette.StratumBase,
    val stratumRaised: Color = GravityWellPalette.StratumRaised,
    val stratumElevated: Color = GravityWellPalette.StratumElevated,
    val stratumUser: Color = GravityWellPalette.StratumUser,
    val stratumWell: Color = GravityWellPalette.StratumWell,
    val inlineCodeBg: Color = GravityWellPalette.InlineCodeBg,
    val inlineCodeInk: Color = GravityWellPalette.InlineCodeInk,
    val ambientGlow: Color = GravityWellPalette.AmbientGlow,
    val hairline: Color = GravityWellPalette.Hairline,
    val hairlineStrong: Color = GravityWellPalette.HairlineStrong,
    val inkPrimary: Color = GravityWellPalette.InkPrimary,
    val inkSecondary: Color = GravityWellPalette.InkSecondary,
    val inkMuted: Color = GravityWellPalette.InkMuted,
    val inkInverse: Color = GravityWellPalette.InkInverse,
    val signalCyan: Color = GravityWellPalette.SignalCyan,
    val signalCyanDim: Color = GravityWellPalette.SignalCyanDim,
    val signalAmber: Color = GravityWellPalette.SignalAmber,
    val signalAmberDim: Color = GravityWellPalette.SignalAmberDim,
    val signalEmerald: Color = GravityWellPalette.SignalEmerald,
    val signalEmeraldDim: Color = GravityWellPalette.SignalEmeraldDim,
    val signalCrimson: Color = GravityWellPalette.SignalCrimson,
    val signalCrimsonDim: Color = GravityWellPalette.SignalCrimsonDim,
    val signalViolet: Color = GravityWellPalette.SignalViolet,
    val signalVioletDim: Color = GravityWellPalette.SignalVioletDim,
    val diffAddBg: Color = GravityWellPalette.DiffAddBg,
    val diffAddWordBg: Color = GravityWellPalette.DiffAddWordBg,
    val diffAddInk: Color = GravityWellPalette.DiffAddInk,
    val diffDelBg: Color = GravityWellPalette.DiffDelBg,
    val diffDelWordBg: Color = GravityWellPalette.DiffDelWordBg,
    val diffDelInk: Color = GravityWellPalette.DiffDelInk,
    val diffHunkBg: Color = GravityWellPalette.DiffHunkBg,
    val scrimOverlay: Color = GravityWellPalette.ScrimOverlay,
)

val ObsidianGravityWellColors = GravityWellColors(
    isLight = false,
    chassisVoid = ObsidianPalette.ChassisVoid,
    stratumBase = ObsidianPalette.StratumBase,
    stratumRaised = ObsidianPalette.StratumRaised,
    stratumElevated = ObsidianPalette.StratumElevated,
    stratumUser = ObsidianPalette.StratumUser,
    stratumWell = ObsidianPalette.StratumWell,
    inlineCodeBg = ObsidianPalette.InlineCodeBg,
    inlineCodeInk = ObsidianPalette.InlineCodeInk,
    ambientGlow = ObsidianPalette.AmbientGlow,
    hairline = ObsidianPalette.Hairline,
    hairlineStrong = ObsidianPalette.HairlineStrong,
    inkPrimary = ObsidianPalette.InkPrimary,
    inkSecondary = ObsidianPalette.InkSecondary,
    inkMuted = ObsidianPalette.InkMuted,
    inkInverse = ObsidianPalette.InkInverse,
    signalCyan = ObsidianPalette.SignalCyan,
    signalCyanDim = ObsidianPalette.SignalCyanDim,
    signalAmber = ObsidianPalette.SignalAmber,
    signalAmberDim = ObsidianPalette.SignalAmberDim,
    signalEmerald = ObsidianPalette.SignalEmerald,
    signalEmeraldDim = ObsidianPalette.SignalEmeraldDim,
    signalCrimson = ObsidianPalette.SignalCrimson,
    signalCrimsonDim = ObsidianPalette.SignalCrimsonDim,
    signalViolet = ObsidianPalette.SignalViolet,
    signalVioletDim = ObsidianPalette.SignalVioletDim,
    diffAddBg = ObsidianPalette.DiffAddBg,
    diffAddWordBg = ObsidianPalette.DiffAddWordBg,
    diffAddInk = ObsidianPalette.DiffAddInk,
    diffDelBg = ObsidianPalette.DiffDelBg,
    diffDelWordBg = ObsidianPalette.DiffDelWordBg,
    diffDelInk = ObsidianPalette.DiffDelInk,
    diffHunkBg = ObsidianPalette.DiffHunkBg,
    scrimOverlay = ObsidianPalette.ScrimOverlay,
)

val DefaultGravityWellColors = GravityWellColors()

val AntigravityDarkGravityWellColors = GravityWellColors(
    isLight = false,
    chassisVoid = AntigravityDarkPalette.ChassisVoid,
    stratumBase = AntigravityDarkPalette.StratumBase,
    stratumRaised = AntigravityDarkPalette.StratumRaised,
    stratumElevated = AntigravityDarkPalette.StratumElevated,
    stratumUser = AntigravityDarkPalette.StratumUser,
    stratumWell = AntigravityDarkPalette.StratumWell,
    inlineCodeBg = AntigravityDarkPalette.InlineCodeBg,
    inlineCodeInk = AntigravityDarkPalette.InlineCodeInk,
    ambientGlow = AntigravityDarkPalette.AmbientGlow,
    hairline = AntigravityDarkPalette.Hairline,
    hairlineStrong = AntigravityDarkPalette.HairlineStrong,
    inkPrimary = AntigravityDarkPalette.InkPrimary,
    inkSecondary = AntigravityDarkPalette.InkSecondary,
    inkMuted = AntigravityDarkPalette.InkMuted,
    inkInverse = AntigravityDarkPalette.InkInverse,
    signalCyan = AntigravityDarkPalette.SignalCyan,
    signalCyanDim = AntigravityDarkPalette.SignalCyanDim,
    signalAmber = AntigravityDarkPalette.SignalAmber,
    signalAmberDim = AntigravityDarkPalette.SignalAmberDim,
    signalEmerald = AntigravityDarkPalette.SignalEmerald,
    signalEmeraldDim = AntigravityDarkPalette.SignalEmeraldDim,
    signalCrimson = AntigravityDarkPalette.SignalCrimson,
    signalCrimsonDim = AntigravityDarkPalette.SignalCrimsonDim,
    signalViolet = AntigravityDarkPalette.SignalViolet,
    signalVioletDim = AntigravityDarkPalette.SignalVioletDim,
    diffAddBg = AntigravityDarkPalette.DiffAddBg,
    diffAddWordBg = AntigravityDarkPalette.DiffAddWordBg,
    diffAddInk = AntigravityDarkPalette.DiffAddInk,
    diffDelBg = AntigravityDarkPalette.DiffDelBg,
    diffDelWordBg = AntigravityDarkPalette.DiffDelWordBg,
    diffDelInk = AntigravityDarkPalette.DiffDelInk,
    diffHunkBg = AntigravityDarkPalette.DiffHunkBg,
    scrimOverlay = AntigravityDarkPalette.ScrimOverlay,
)

val AntigravityLightGravityWellColors = GravityWellColors(
    isLight = true,
    chassisVoid = AntigravityLightPalette.ChassisVoid,
    stratumBase = AntigravityLightPalette.StratumBase,
    stratumRaised = AntigravityLightPalette.StratumRaised,
    stratumElevated = AntigravityLightPalette.StratumElevated,
    stratumUser = AntigravityLightPalette.StratumUser,
    stratumWell = AntigravityLightPalette.StratumWell,
    inlineCodeBg = AntigravityLightPalette.InlineCodeBg,
    inlineCodeInk = AntigravityLightPalette.InlineCodeInk,
    ambientGlow = AntigravityLightPalette.AmbientGlow,
    hairline = AntigravityLightPalette.Hairline,
    hairlineStrong = AntigravityLightPalette.HairlineStrong,
    inkPrimary = AntigravityLightPalette.InkPrimary,
    inkSecondary = AntigravityLightPalette.InkSecondary,
    inkMuted = AntigravityLightPalette.InkMuted,
    inkInverse = AntigravityLightPalette.InkInverse,
    signalCyan = AntigravityLightPalette.SignalCyan,
    signalCyanDim = AntigravityLightPalette.SignalCyanDim,
    signalAmber = AntigravityLightPalette.SignalAmber,
    signalAmberDim = AntigravityLightPalette.SignalAmberDim,
    signalEmerald = AntigravityLightPalette.SignalEmerald,
    signalEmeraldDim = AntigravityLightPalette.SignalEmeraldDim,
    signalCrimson = AntigravityLightPalette.SignalCrimson,
    signalCrimsonDim = AntigravityLightPalette.SignalCrimsonDim,
    signalViolet = AntigravityLightPalette.SignalViolet,
    signalVioletDim = AntigravityLightPalette.SignalVioletDim,
    diffAddBg = AntigravityLightPalette.DiffAddBg,
    diffAddWordBg = AntigravityLightPalette.DiffAddWordBg,
    diffAddInk = AntigravityLightPalette.DiffAddInk,
    diffDelBg = AntigravityLightPalette.DiffDelBg,
    diffDelWordBg = AntigravityLightPalette.DiffDelWordBg,
    diffDelInk = AntigravityLightPalette.DiffDelInk,
    diffHunkBg = AntigravityLightPalette.DiffHunkBg,
    scrimOverlay = AntigravityLightPalette.ScrimOverlay,
)

val LocalGravityWellColors = staticCompositionLocalOf { ObsidianGravityWellColors }

val ObsidianDarkColorScheme: ColorScheme = darkColorScheme(
    primary = ObsidianPalette.SignalCyan,
    onPrimary = ObsidianPalette.InkInverse,
    primaryContainer = ObsidianPalette.SignalCyanDim,
    onPrimaryContainer = ObsidianPalette.InkPrimary,
    secondary = ObsidianPalette.SignalAmber,
    onSecondary = ObsidianPalette.InkInverse,
    secondaryContainer = ObsidianPalette.SignalAmberDim,
    onSecondaryContainer = ObsidianPalette.InkPrimary,
    tertiary = ObsidianPalette.SignalViolet,
    onTertiary = ObsidianPalette.InkInverse,
    tertiaryContainer = ObsidianPalette.SignalVioletDim,
    onTertiaryContainer = ObsidianPalette.InkPrimary,
    background = ObsidianPalette.ChassisVoid,
    onBackground = ObsidianPalette.InkPrimary,
    surface = ObsidianPalette.StratumBase,
    onSurface = ObsidianPalette.InkPrimary,
    surfaceVariant = ObsidianPalette.StratumRaised,
    onSurfaceVariant = ObsidianPalette.InkSecondary,
    surfaceDim = ObsidianPalette.ChassisVoid,
    surfaceBright = ObsidianPalette.StratumElevated,
    surfaceContainerLowest = ObsidianPalette.ChassisVoid,
    surfaceContainerLow = ObsidianPalette.StratumBase,
    surfaceContainer = ObsidianPalette.StratumBase,
    surfaceContainerHigh = ObsidianPalette.StratumRaised,
    surfaceContainerHighest = ObsidianPalette.StratumElevated,
    outline = ObsidianPalette.HairlineStrong,
    outlineVariant = ObsidianPalette.Hairline,
    error = ObsidianPalette.SignalCrimson,
    onError = ObsidianPalette.InkInverse,
    errorContainer = ObsidianPalette.SignalCrimsonDim,
    onErrorContainer = ObsidianPalette.SignalCrimson,
    scrim = ObsidianPalette.ScrimOverlay,
)

val GravityWellDarkColorScheme: ColorScheme = darkColorScheme(
    primary = GravityWellPalette.SignalCyan,
    onPrimary = GravityWellPalette.InkInverse,
    primaryContainer = GravityWellPalette.SignalCyanDim,
    onPrimaryContainer = GravityWellPalette.InkPrimary,
    secondary = GravityWellPalette.SignalAmber,
    onSecondary = GravityWellPalette.InkInverse,
    secondaryContainer = GravityWellPalette.SignalAmberDim,
    onSecondaryContainer = GravityWellPalette.InkPrimary,
    tertiary = GravityWellPalette.SignalViolet,
    onTertiary = GravityWellPalette.InkInverse,
    tertiaryContainer = GravityWellPalette.SignalVioletDim,
    onTertiaryContainer = GravityWellPalette.InkPrimary,
    background = GravityWellPalette.ChassisVoid,
    onBackground = GravityWellPalette.InkPrimary,
    surface = GravityWellPalette.StratumBase,
    onSurface = GravityWellPalette.InkPrimary,
    surfaceVariant = GravityWellPalette.StratumRaised,
    onSurfaceVariant = GravityWellPalette.InkSecondary,
    surfaceDim = GravityWellPalette.ChassisVoid,
    surfaceBright = GravityWellPalette.StratumElevated,
    surfaceContainerLowest = GravityWellPalette.StratumWell,
    surfaceContainerLow = GravityWellPalette.ChassisVoid,
    surfaceContainer = GravityWellPalette.StratumBase,
    surfaceContainerHigh = GravityWellPalette.StratumRaised,
    surfaceContainerHighest = GravityWellPalette.StratumElevated,
    outline = GravityWellPalette.HairlineStrong,
    outlineVariant = GravityWellPalette.Hairline,
    error = GravityWellPalette.SignalCrimson,
    onError = GravityWellPalette.InkInverse,
    errorContainer = GravityWellPalette.SignalCrimsonDim,
    onErrorContainer = GravityWellPalette.SignalCrimson,
    scrim = GravityWellPalette.ScrimOverlay,
)

val AntigravityDarkColorScheme: ColorScheme = darkColorScheme(
    primary = AntigravityDarkPalette.SignalCyan,
    onPrimary = AntigravityDarkPalette.InkInverse,
    primaryContainer = AntigravityDarkPalette.SignalCyanDim,
    onPrimaryContainer = AntigravityDarkPalette.InkPrimary,
    secondary = AntigravityDarkPalette.SignalAmber,
    onSecondary = AntigravityDarkPalette.InkInverse,
    secondaryContainer = AntigravityDarkPalette.SignalAmberDim,
    onSecondaryContainer = AntigravityDarkPalette.InkPrimary,
    tertiary = AntigravityDarkPalette.SignalViolet,
    onTertiary = AntigravityDarkPalette.InkInverse,
    tertiaryContainer = AntigravityDarkPalette.SignalVioletDim,
    onTertiaryContainer = AntigravityDarkPalette.InkPrimary,
    background = AntigravityDarkPalette.ChassisVoid,
    onBackground = AntigravityDarkPalette.InkPrimary,
    surface = AntigravityDarkPalette.StratumBase,
    onSurface = AntigravityDarkPalette.InkPrimary,
    surfaceVariant = AntigravityDarkPalette.StratumRaised,
    onSurfaceVariant = AntigravityDarkPalette.InkSecondary,
    surfaceDim = AntigravityDarkPalette.ChassisVoid,
    surfaceBright = AntigravityDarkPalette.StratumElevated,
    surfaceContainerLowest = AntigravityDarkPalette.StratumWell,
    surfaceContainerLow = AntigravityDarkPalette.ChassisVoid,
    surfaceContainer = AntigravityDarkPalette.StratumBase,
    surfaceContainerHigh = AntigravityDarkPalette.StratumRaised,
    surfaceContainerHighest = AntigravityDarkPalette.StratumElevated,
    outline = AntigravityDarkPalette.HairlineStrong,
    outlineVariant = AntigravityDarkPalette.Hairline,
    error = AntigravityDarkPalette.SignalCrimson,
    onError = AntigravityDarkPalette.InkInverse,
    errorContainer = AntigravityDarkPalette.SignalCrimsonDim,
    onErrorContainer = AntigravityDarkPalette.SignalCrimson,
    scrim = AntigravityDarkPalette.ScrimOverlay,
)

val AntigravityLightColorScheme: ColorScheme = lightColorScheme(
    primary = AntigravityLightPalette.SignalCyan,
    onPrimary = AntigravityLightPalette.InkInverse,
    primaryContainer = AntigravityLightPalette.SignalCyanDim,
    onPrimaryContainer = AntigravityLightPalette.InkPrimary,
    secondary = AntigravityLightPalette.SignalAmber,
    onSecondary = AntigravityLightPalette.InkInverse,
    secondaryContainer = AntigravityLightPalette.SignalAmberDim,
    onSecondaryContainer = AntigravityLightPalette.InkPrimary,
    tertiary = AntigravityLightPalette.SignalViolet,
    onTertiary = AntigravityLightPalette.InkInverse,
    tertiaryContainer = AntigravityLightPalette.SignalVioletDim,
    onTertiaryContainer = AntigravityLightPalette.InkPrimary,
    background = AntigravityLightPalette.ChassisVoid,
    onBackground = AntigravityLightPalette.InkPrimary,
    surface = AntigravityLightPalette.StratumBase,
    onSurface = AntigravityLightPalette.InkPrimary,
    surfaceVariant = AntigravityLightPalette.StratumRaised,
    onSurfaceVariant = AntigravityLightPalette.InkSecondary,
    surfaceDim = AntigravityLightPalette.StratumElevated,
    surfaceBright = AntigravityLightPalette.ChassisVoid,
    surfaceContainerLowest = AntigravityLightPalette.ChassisVoid,
    surfaceContainerLow = AntigravityLightPalette.StratumBase,
    surfaceContainer = AntigravityLightPalette.StratumWell,
    surfaceContainerHigh = AntigravityLightPalette.StratumRaised,
    surfaceContainerHighest = AntigravityLightPalette.StratumElevated,
    outline = AntigravityLightPalette.HairlineStrong,
    outlineVariant = AntigravityLightPalette.Hairline,
    error = AntigravityLightPalette.SignalCrimson,
    onError = AntigravityLightPalette.InkInverse,
    errorContainer = AntigravityLightPalette.SignalCrimsonDim,
    onErrorContainer = AntigravityLightPalette.SignalCrimson,
    scrim = AntigravityLightPalette.ScrimOverlay,
)
