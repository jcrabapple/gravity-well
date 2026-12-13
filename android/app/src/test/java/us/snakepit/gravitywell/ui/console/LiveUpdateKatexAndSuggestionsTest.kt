package us.snakepit.gravitywell.ui.console

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import us.snakepit.gravitywell.service.GravityWellNotifications
import us.snakepit.gravitywell.service.LiveTurnPhase
import us.snakepit.gravitywell.theme.DefaultGravityWellColors

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class LiveUpdateKatexAndSuggestionsTest {

    @Test
    fun `computeLiveUpdateProgressSpec produces segmented progress for step and lifecycle phases`() {
        val toolSpec = GravityWellNotifications.computeLiveUpdateProgressSpec(
            hostLabel = "aurora",
            liveSessionCount = 2,
            awaitingGateCount = 0,
            activePhase = LiveTurnPhase.TOOL_RUNNING,
            activeStepLabel = "pytest",
            completedSteps = 1,
            totalSteps = 3,
        )
        assertTrue(toolSpec.body.startsWith("pytest · 2 live sessions"))
        assertEquals("1/3", toolSpec.shortCriticalText)
        assertEquals(3, toolSpec.segments.size)
        assertTrue(toolSpec.progress > 0)

        val gateSpec = GravityWellNotifications.computeLiveUpdateProgressSpec(
            hostLabel = "aurora",
            liveSessionCount = 1,
            awaitingGateCount = 1,
            activePhase = LiveTurnPhase.TOOL_RUNNING,
        )
        assertEquals("Gate 1", gateSpec.shortCriticalText)
        assertTrue(gateSpec.body.contains("Awaiting approval"))
        assertEquals(3, gateSpec.segments.size)
    }

    @Test
    fun `ConsoleMarkdownParser extracts display math blocks and preserves currency`() {
        val md = """
            Inline math \(E = mc^2\) and ${'$'}x^2 + y^2 = z^2${'$'}.

            $$
            \int_0^1 x^2 \, dx = \frac{1}{3}
            $$

            \[
            a^2 + b^2 = c^2
            \]

            ```latex
            \sum_{n=1}^{\infty} \frac{1}{n^2} = \frac{\pi^2}{6}
            ```

            Costs ${'$'}10 per month or ${'$'}100 per year.
        """.trimIndent()

        val blocks = ConsoleMarkdownParser.parseBlocks(md)
        val mathBlocks = blocks.filterIsInstance<MarkdownBlock.MathBlock>()
        assertEquals(2, mathBlocks.size)
        assertTrue(mathBlocks[0].isClosed)
        assertTrue(mathBlocks[0].latex.contains("\\int_0^1"))
        assertTrue(mathBlocks[1].latex.contains("a^2 + b^2 = c^2"))

        val codeFences = blocks.filterIsInstance<MarkdownBlock.CodeFence>()
        assertEquals(1, codeFences.size)
        assertEquals("latex", codeFences[0].language)

        val currencyInline = ConsoleMarkdownParser.parseInline(
            "Costs $10 per month or $100 per year.",
            DefaultGravityWellColors,
            clickableLinks = false,
        ).text
        assertTrue(currencyInline.contains("$10"))
        assertTrue(currencyInline.contains("$100"))

        val html = KatexHtmlBuilder.buildOfflineHtml("\\frac{1}{2}")
        assertTrue(html.contains(KatexHtmlBuilder.KATEX_JS_URL))
        assertTrue(html.contains(KatexHtmlBuilder.KATEX_CSS_URL))
        assertTrue(html.contains("window.katex.render"))
    }

    @Test
    fun `PromptSuggestionsEngine returns contextual chips and respects suppression rules`() {
        val editLedger = listOf(
            LedgerItem.UserTurn(id = "u1", seq = 1, ts = "t1", text = "Refactor parser"),
            LedgerItem.ToolCallBlock(
                id = "t1",
                seq = 2,
                ts = "t2",
                toolCallId = "tc1",
                title = "Patch parser.kt",
                kind = "edit",
                status = "completed",
                rawInputSummary = "",
                rawOutputSummary = "",
            ),
            LedgerItem.AgentProse(
                id = "a1",
                seq = 3,
                ts = "t3",
                text = "Updated parser.kt cleanly.",
                isStreaming = false,
            ),
        )

        val editResult = PromptSuggestionsEngine.extractForSession(
            ledger = editLedger,
            isTurnActive = false,
            isSubmitting = false,
            hasPendingGates = false,
            hasDraft = false,
            mode = "default",
            hasPlanSteps = false,
            dismissedTurnId = null,
        )
        assertEquals("a1", editResult.lastAgentEntryId)
        assertEquals(listOf("run-tests", "review-diff", "commit-changes"), editResult.suggestions.map { it.id })

        // Dismissed for this turn
        val dismissed = PromptSuggestionsEngine.extractForSession(
            ledger = editLedger,
            isTurnActive = false,
            isSubmitting = false,
            hasPendingGates = false,
            hasDraft = false,
            mode = "default",
            hasPlanSteps = false,
            dismissedTurnId = "a1",
        )
        assertTrue(dismissed.suggestions.isEmpty())

        // Suppressed when user has draft text
        val withDraft = PromptSuggestionsEngine.extractForSession(
            ledger = editLedger,
            isTurnActive = false,
            isSubmitting = false,
            hasPendingGates = false,
            hasDraft = true,
            mode = "default",
            hasPlanSteps = false,
            dismissedTurnId = null,
        )
        assertTrue(withDraft.suggestions.isEmpty())

        // Error turn suggests fix + explain
        val errorLedger = listOf(
            LedgerItem.UserTurn(id = "u2", seq = 4, ts = "t4", text = "Run tests"),
            LedgerItem.ToolCallBlock(
                id = "t2",
                seq = 5,
                ts = "t5",
                toolCallId = "tc2",
                title = "pytest",
                kind = "execute",
                status = "failed",
                rawInputSummary = "",
                rawOutputSummary = "",
            ),
            LedgerItem.AgentProse(
                id = "a2",
                seq = 6,
                ts = "t6",
                text = "Tests failed with exit code 1.",
                isStreaming = false,
            ),
        )
        val errorResult = PromptSuggestionsEngine.extractForSession(
            ledger = errorLedger,
            isTurnActive = false,
            isSubmitting = false,
            hasPendingGates = false,
            hasDraft = false,
            mode = "default",
            hasPlanSteps = false,
            dismissedTurnId = null,
        )
        assertEquals(listOf("fix-error", "explain-cause"), errorResult.suggestions.map { it.id })

        // Plan turn suggests Proceed
        val planLedger = listOf(
            LedgerItem.UserTurn(id = "u3", seq = 7, ts = "t7", text = "Plan it"),
            LedgerItem.AgentProse(
                id = "a3",
                seq = 8,
                ts = "t8",
                text = "1. Add schema\n2. Add tests",
                isStreaming = false,
            ),
        )
        val planResult = PromptSuggestionsEngine.extractForSession(
            ledger = planLedger,
            isTurnActive = false,
            isSubmitting = false,
            hasPendingGates = false,
            hasDraft = false,
            mode = "plan",
            hasPlanSteps = false,
            dismissedTurnId = null,
        )
        assertNotNull(planResult.suggestions.firstOrNull())
        assertEquals("proceed-plan", planResult.suggestions.first().id)
        assertFalse(planResult.suggestions.isEmpty())
    }
}
