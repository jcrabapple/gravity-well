package us.snakepit.gravitywell.ui.shell

import androidx.compose.ui.graphics.Color
import java.time.ZoneId
import kotlin.math.pow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import us.snakepit.gravitywell.theme.GravityWellPalette
import us.snakepit.gravitywell.theme.ObsidianPalette
import us.snakepit.gravitywell.ui.actions.describeCronExpression
import us.snakepit.gravitywell.ui.actions.formatLocalDateTime
import us.snakepit.gravitywell.ui.console.formatModelDisplayName

class UiAuditFixesTest {

    @Test
    fun `inkMuted meets WCAG 2_2 AA contrast on ChassisVoid, StratumBase, and StratumRaised`() {
        val onVoid = contrastRatio(GravityWellPalette.InkMuted, GravityWellPalette.ChassisVoid)
        val onBase = contrastRatio(GravityWellPalette.InkMuted, GravityWellPalette.StratumBase)
        val onRaised = contrastRatio(GravityWellPalette.InkMuted, GravityWellPalette.StratumRaised)
        assertTrue("InkMuted on ChassisVoid must be >= 4.5:1 (was $onVoid)", onVoid >= 4.5)
        assertTrue("InkMuted on StratumBase must be >= 4.5:1 (was $onBase)", onBase >= 4.5)
        assertTrue("InkMuted on StratumRaised must be >= 4.5:1 (was $onRaised)", onRaised >= 4.5)
    }

    @Test
    fun `obsidian expressive tokens meet WCAG 2_2 AA contrast across target surfaces`() {
        val mutedChecks = listOf(
            "ChassisVoid" to ObsidianPalette.ChassisVoid,
            "StratumBase" to ObsidianPalette.StratumBase,
            "StratumRaised" to ObsidianPalette.StratumRaised,
            "StratumElevated" to ObsidianPalette.StratumElevated,
        )
        mutedChecks.forEach { (surfaceName, bg) ->
            val ratio = contrastRatio(ObsidianPalette.InkMuted, bg)
            assertTrue("Obsidian InkMuted on $surfaceName must be >= 4.5:1 (was $ratio)", ratio >= 4.5)
        }

        val semanticChecks = listOf(
            Triple("InlineCodeInk on InlineCodeBg", ObsidianPalette.InlineCodeInk, ObsidianPalette.InlineCodeBg),
            Triple("SignalCyan on SignalCyanDim", ObsidianPalette.SignalCyan, ObsidianPalette.SignalCyanDim),
            Triple("SignalEmerald on SignalEmeraldDim", ObsidianPalette.SignalEmerald, ObsidianPalette.SignalEmeraldDim),
            Triple("SignalCrimson on SignalCrimsonDim", ObsidianPalette.SignalCrimson, ObsidianPalette.SignalCrimsonDim),
        )
        semanticChecks.forEach { (label, fg, bg) ->
            val ratio = contrastRatio(fg, bg)
            assertTrue("$label must be >= 4.5:1 (was $ratio)", ratio >= 4.5)
        }
    }

    @Test
    fun `formatModelDisplayName joins adjacent numeric tokens with dots`() {
        assertEquals("Claude Sonnet 5.5", formatModelDisplayName("claude-sonnet-5-5"))
        assertEquals("Gemini 3.8 Flash", formatModelDisplayName("gemini-3.8-flash"))
        assertEquals("Gemini Helium", formatModelDisplayName("gemini-helium"))
        assertEquals("Gemini 4 Neon", formatModelDisplayName("gemini-4-neon"))
        assertEquals("Gpt 4.5 Turbo", formatModelDisplayName("gpt-4-5-turbo"))
        assertEquals("Default model", formatModelDisplayName("   "))
    }

    @Test
    fun `describeCronExpression formats common presets into human-readable schedules`() {
        assertEquals("Every day at 7:00 AM", describeCronExpression("0 7 * * *"))
        assertEquals("Weekdays (Mon–Fri) at 8:30 AM", describeCronExpression("30 8 * * 1-5"))
        assertEquals("Every 4 hours", describeCronExpression("0 */4 * * *"))
        assertEquals("Every hour on the hour", describeCronExpression("@hourly"))
        assertEquals("Every Sunday at 9:00 AM", describeCronExpression("0 9 * * 0"))
    }

    @Test
    fun `formatLocalDateTime converts UTC ISO timestamp to local zone`() {
        val formatted = formatLocalDateTime(
            iso = "2026-01-15T18:30:00Z",
            zoneId = ZoneId.of("America/New_York"),
        )
        assertEquals("Jan 15 · 1:30 PM", formatted)
    }

    private fun contrastRatio(fg: Color, bg: Color): Double {
        val l1 = relativeLuminance(fg)
        val l2 = relativeLuminance(bg)
        val hi = maxOf(l1, l2)
        val lo = minOf(l1, l2)
        return (hi + 0.05) / (lo + 0.05)
    }

    private fun relativeLuminance(c: Color): Double {
        fun linear(v: Float): Double =
            if (v <= 0.04045f) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
        return 0.2126 * linear(c.red) + 0.7152 * linear(c.green) + 0.0722 * linear(c.blue)
    }
}
