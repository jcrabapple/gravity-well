package us.snakepit.gravitywell.theme

import androidx.compose.foundation.shape.CornerSize
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import us.snakepit.gravitywell.ui.components.groupedItemShape

class ThemeTokensTest {

    @Test
    fun `dynamicColor is strictly disabled`() {
        assertFalse(GravityWellTheme.DYNAMIC_COLOR)
    }

    @Test
    fun `obsidian expressive palette and surface containers match DESIGN md`() {
        val c = AppTheme.OBSIDIAN.colors()
        assertFalse(c.isLight)
        assertEquals(Color(0xFF050608), c.chassisVoid)
        assertEquals(Color(0xFF111217), c.stratumBase)
        assertEquals(Color(0xFF1C1E26), c.stratumRaised)
        assertEquals(Color(0xFF262833), c.stratumElevated)
        assertEquals(Color(0xFF1C1E26), c.stratumUser)
        assertEquals(Color(0xFF0B0D12), c.stratumWell)
        assertEquals(Color(0xFF141925), c.inlineCodeBg)
        assertEquals(Color(0xFF93B4E8), c.inlineCodeInk)
        assertEquals(Color(0xFF1A2B52), c.ambientGlow)
        assertEquals(Color(0xFF232631), c.hairline)
        assertEquals(Color(0xFF343846), c.hairlineStrong)
        assertEquals(Color(0xFFF3F4F8), c.inkPrimary)
        assertEquals(Color(0xFFA6ADBE), c.inkSecondary)
        assertEquals(Color(0xFF8890A4), c.inkMuted)
        assertEquals(Color(0xFF050608), c.inkInverse)
        assertEquals(Color(0xFF8AB4F8), c.signalCyan)
        assertEquals(Color(0xFF192840), c.signalCyanDim)
        assertEquals(Color(0xFFF6C358), c.signalAmber)
        assertEquals(Color(0xFF6DD58C), c.signalEmerald)
        assertEquals(Color(0xFFF28B82), c.signalCrimson)
        assertEquals(Color(0xFFC58AF9), c.signalViolet)

        val scheme = ObsidianDarkColorScheme
        assertEquals(ObsidianPalette.ChassisVoid, scheme.background)
        assertEquals(ObsidianPalette.ChassisVoid, scheme.surfaceContainerLowest)
        assertEquals(ObsidianPalette.StratumBase, scheme.surfaceContainerLow)
        assertEquals(ObsidianPalette.StratumRaised, scheme.surfaceContainerHigh)
        assertEquals(ObsidianPalette.StratumElevated, scheme.surfaceContainerHighest)
        assertEquals(ObsidianPalette.SignalCyan, scheme.primary)
        assertEquals(ObsidianPalette.SignalCyanDim, scheme.primaryContainer)
        assertEquals(ObsidianPalette.Hairline, scheme.outlineVariant)
        assertEquals(ObsidianPalette.HairlineStrong, scheme.outline)
    }

    @Test
    fun `color tokens match refined modern dark chat palette`() {
        val c = DefaultGravityWellColors
        assertEquals(Color(0xFF0E1117), c.chassisVoid)
        assertEquals(Color(0xFF151A23), c.stratumBase)
        assertEquals(Color(0xFF1E2533), c.stratumRaised)
        assertEquals(Color(0xFF1C3554), c.stratumUser)
        assertEquals(Color(0xFF0B0E14), c.stratumWell)

        assertEquals(Color(0xFF252D3D), c.hairline)
        assertEquals(Color(0xFF364257), c.hairlineStrong)

        assertEquals(Color(0xFFEDF2F7), c.inkPrimary)
        assertEquals(Color(0xFF9BA7BA), c.inkSecondary)
        assertEquals(Color(0xFF8492A6), c.inkMuted)
        assertEquals(Color(0xFF0B0E14), c.inkInverse)

        assertEquals(Color(0xFF38BDF8), c.signalCyan)
        assertEquals(Color(0xFF13293D), c.signalCyanDim)
        assertEquals(Color(0xFFF59E0B), c.signalAmber)
        assertEquals(Color(0xFF2E220F), c.signalAmberDim)
        assertEquals(Color(0xFF34D399), c.signalEmerald)
        assertEquals(Color(0xFF112C23), c.signalEmeraldDim)
        assertEquals(Color(0xFFF87171), c.signalCrimson)
        assertEquals(Color(0xFF35191F), c.signalCrimsonDim)
        assertEquals(Color(0xFFA78BFA), c.signalViolet)
        assertEquals(Color(0xFF241C3A), c.signalVioletDim)

        assertEquals(Color(0xFF112C23), c.diffAddBg)
        assertEquals(Color(0xFF1D4D3C), c.diffAddWordBg)
        assertEquals(Color(0xFF34D399), c.diffAddInk)
        assertEquals(Color(0xFF35191F), c.diffDelBg)
        assertEquals(Color(0xFF5A232B), c.diffDelWordBg)
        assertEquals(Color(0xFFF87171), c.diffDelInk)
        assertEquals(Color(0xFF161D29), c.diffHunkBg)
    }

    @Test
    fun `material dark color scheme maps semantic tokens`() {
        val scheme = GravityWellDarkColorScheme
        assertEquals(GravityWellPalette.SignalCyan, scheme.primary)
        assertEquals(GravityWellPalette.InkInverse, scheme.onPrimary)
        assertEquals(GravityWellPalette.SignalAmber, scheme.secondary)
        assertEquals(GravityWellPalette.SignalViolet, scheme.tertiary)
        assertEquals(GravityWellPalette.ChassisVoid, scheme.background)
        assertEquals(GravityWellPalette.StratumBase, scheme.surface)
        assertEquals(GravityWellPalette.StratumRaised, scheme.surfaceVariant)
        assertEquals(GravityWellPalette.StratumElevated, scheme.surfaceContainerHighest)
        assertEquals(GravityWellPalette.HairlineStrong, scheme.outline)
        assertEquals(GravityWellPalette.Hairline, scheme.outlineVariant)
        assertEquals(GravityWellPalette.SignalCrimson, scheme.error)
    }

    @Test
    fun `telemetry and code typography enforce tabular monospace figures`() {
        val t = DefaultGravityWellTypography
        listOf(t.displayMetric, t.labelTelemetry, t.monoCode, t.monoMicro).forEach { style ->
            assertEquals(FontFamily.Monospace, style.fontFamily)
            assertEquals("tnum", style.fontFeatureSettings)
        }
        listOf(
            t.displayGreeting,
            t.headlineScreen,
            t.headlineSection,
            t.titleBar,
            t.bodyProse,
            t.bodyCompact,
            t.labelUi,
            t.labelSmallUi,
        ).forEach { style ->
            assertEquals(FontFamily.SansSerif, style.fontFamily)
        }
        assertEquals(t.displayGreeting, GravityWellMaterialTypography.displayMedium)
        assertEquals(t.headlineScreen, GravityWellMaterialTypography.headlineMedium)
    }

    @Test
    fun `shapes and spacing provide expressive geometry and preserve touch floor`() {
        val shapes = DefaultGravityWellShapes
        val spacing = DefaultGravityWellSpacing
        assertEquals(0.dp, spacing.elevationZero)
        assertEquals(48.dp, spacing.touchFloor)
        assertEquals(18.dp, spacing.proseHorizontalMargin)
        assertEquals(1.dp, spacing.hairlineWidth)
        assertEquals(3.dp, spacing.statusRailWidth)
        assertEquals(112.dp, spacing.floatingNavBottomClearance)
        assertTrue(shapes.none != shapes.md)
        assertTrue(shapes.userBubble != shapes.sm)
        assertTrue(shapes.pill != shapes.md)
        assertEquals(CornerSize(6.dp), shapes.inlineCode.topStart)
        assertEquals(CornerSize(12.dp), shapes.iconBox.topStart)
        assertEquals(CornerSize(14.dp), shapes.compactRow.topStart)
        assertEquals(CornerSize(20.dp), shapes.cardRow.topStart)
        assertEquals(CornerSize(24.dp), shapes.cardExpressive.topStart)
        assertEquals(CornerSize(28.dp), shapes.dock.topStart)
    }

    @Test
    fun `groupedItemShape computes single first middle and last corner radii`() {
        val single = groupedItemShape(index = 0, count = 1, outerRadius = 24.dp, innerRadius = 6.dp)
        assertEquals(CornerSize(24.dp), single.topStart)
        assertEquals(CornerSize(24.dp), single.bottomEnd)

        val first = groupedItemShape(index = 0, count = 3, outerRadius = 24.dp, innerRadius = 6.dp)
        assertEquals(CornerSize(24.dp), first.topStart)
        assertEquals(CornerSize(24.dp), first.topEnd)
        assertEquals(CornerSize(6.dp), first.bottomStart)
        assertEquals(CornerSize(6.dp), first.bottomEnd)

        val middle = groupedItemShape(index = 1, count = 3, outerRadius = 24.dp, innerRadius = 6.dp)
        assertEquals(CornerSize(6.dp), middle.topStart)
        assertEquals(CornerSize(6.dp), middle.bottomEnd)

        val last = groupedItemShape(index = 2, count = 3, outerRadius = 24.dp, innerRadius = 6.dp)
        assertEquals(CornerSize(6.dp), last.topStart)
        assertEquals(CornerSize(6.dp), last.topEnd)
        assertEquals(CornerSize(24.dp), last.bottomStart)
        assertEquals(CornerSize(24.dp), last.bottomEnd)
    }

    @Test
    fun `Obsidian default and legacy presets persist cleanly via ThemePreferences`() {
        val agDark = AppTheme.ANTIGRAVITY_DARK.colors()
        assertFalse(agDark.isLight)
        assertEquals(Color(0xFF131314), agDark.chassisVoid)
        assertEquals(Color(0xFF1B1C1E), agDark.stratumBase)
        assertEquals(Color(0xFF8AB4F8), agDark.signalCyan)
        assertEquals(AntigravityDarkPalette.ChassisVoid, AppTheme.ANTIGRAVITY_DARK.materialColorScheme().background)

        val agLight = AppTheme.ANTIGRAVITY_LIGHT.colors()
        assertTrue(agLight.isLight)
        assertEquals(Color(0xFFFFFFFF), agLight.chassisVoid)
        assertEquals(Color(0xFFF8F9FA), agLight.stratumBase)
        assertEquals(Color(0xFF0B57D0), agLight.signalCyan)
        assertEquals(Color(0xFF1F1F1F), agLight.inkPrimary)
        assertEquals(AntigravityLightPalette.ChassisVoid, AppTheme.ANTIGRAVITY_LIGHT.materialColorScheme().background)

        assertEquals(AppTheme.OBSIDIAN, AppTheme.fromStorageValue(null))
        assertEquals(AppTheme.OBSIDIAN, AppTheme.fromStorageValue("unknown"))
        assertEquals(AppTheme.OBSIDIAN, AppTheme.fromStorageValue("obsidian"))
        assertEquals(AppTheme.GRAVITY_WELL, AppTheme.fromStorageValue("gravity-well"))
        assertEquals(AppTheme.ANTIGRAVITY_DARK, AppTheme.fromStorageValue("antigravity-dark"))
        assertEquals(AppTheme.ANTIGRAVITY_LIGHT, AppTheme.fromStorageValue("ANTIGRAVITY-LIGHT"))

        val prefs = ThemePreferences.inMemory()
        assertEquals(AppTheme.OBSIDIAN, prefs.currentTheme)
        prefs.setTheme(AppTheme.ANTIGRAVITY_LIGHT)
        assertEquals(AppTheme.ANTIGRAVITY_LIGHT, prefs.appTheme.value)

        val darkHtml = us.snakepit.gravitywell.ui.console.MermaidHtmlBuilder.buildOfflineHtml("graph TD; A-->B;", agDark)
        assertTrue(darkHtml.contains("theme: 'dark'"))
        assertTrue(darkHtml.contains("#8AB4F8"))

        val lightHtml = us.snakepit.gravitywell.ui.console.MermaidHtmlBuilder.buildOfflineHtml("graph TD; A-->B;", agLight)
        assertTrue(lightHtml.contains("theme: 'default'"))
        assertTrue(lightHtml.contains("darkMode: false"))
        assertTrue(lightHtml.contains("#0B57D0"))
    }
}
