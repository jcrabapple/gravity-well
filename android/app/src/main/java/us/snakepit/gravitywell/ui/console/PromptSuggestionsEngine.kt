package us.snakepit.gravitywell.ui.console

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import us.snakepit.gravitywell.theme.GravityWellTheme

@Immutable
data class PromptSuggestionItem(
    val id: String,
    val label: String,
    val prompt: String,
)

@Immutable
data class PromptSuggestionTurnSummary(
    val lastAgentEntryId: String?,
    val suggestions: List<PromptSuggestionItem>,
)

object PromptSuggestionsEngine {
    private val EDIT_TOOL_RE = Regex("""\b(edit|write|patch|create|modify|replace|multi_edit|save)\b""", RegexOption.IGNORE_CASE)
    private val TEST_OR_CMD_RE = Regex("""\b(test|pytest|vitest|jest|gradle|cargo|npm|bash|shell|terminal|command|run)\b""", RegexOption.IGNORE_CASE)
    private val ERROR_TEXT_RE = Regex("""\b(failed|error|exception|traceback|assertionerror|exit code [1-9]|compilation failed|syntax error)\b""", RegexOption.IGNORE_CASE)
    private val PLAN_TEXT_RE = Regex("""(?:^|\n)\s*(?:1\.\s+.+\n\s*2\.\s+|-\s+\[\s\]\s+|##\s*(?:plan|proposal|steps|approach))""", RegexOption.IGNORE_CASE)

    fun extractForSession(
        ledger: List<LedgerItem>,
        isTurnActive: Boolean,
        isSubmitting: Boolean,
        hasPendingGates: Boolean,
        hasDraft: Boolean,
        mode: String?,
        hasPlanSteps: Boolean,
        dismissedTurnId: String?,
    ): PromptSuggestionTurnSummary {
        var lastAgentEntryId: String? = null
        var lastAgentText = ""
        val lastTurnTools = mutableListOf<LedgerItem.ToolCallBlock>()

        for (i in ledger.indices.reversed()) {
            val item = ledger[i]
            if (item is LedgerItem.UserTurn) break
            when (item) {
                is LedgerItem.AgentProse -> {
                    if (lastAgentEntryId == null) {
                        lastAgentEntryId = item.id
                        lastAgentText = item.text
                    }
                }
                is LedgerItem.ToolCallBlock -> {
                    lastTurnTools += item
                }
                else -> {}
            }
        }

        if (
            isTurnActive ||
            isSubmitting ||
            hasPendingGates ||
            hasDraft ||
            lastAgentEntryId == null ||
            lastAgentEntryId == dismissedTurnId
        ) {
            return PromptSuggestionTurnSummary(lastAgentEntryId = lastAgentEntryId, suggestions = emptyList())
        }

        val trimmedAgent = lastAgentText.trim()
        val hasEdits = lastTurnTools.any { t ->
            t.parsedDiff != null ||
                EDIT_TOOL_RE.containsMatchIn(t.kind) ||
                EDIT_TOOL_RE.containsMatchIn(t.title)
        }
        val hasFailedTool = lastTurnTools.any { t ->
            val st = t.status.lowercase()
            st == "failed" || st == "error" || st == "denied"
        }
        val hasTestOrCmdTool = lastTurnTools.any { t ->
            TEST_OR_CMD_RE.containsMatchIn(t.kind) || TEST_OR_CMD_RE.containsMatchIn(t.title)
        }
        val mentionsError = hasFailedTool || ERROR_TEXT_RE.containsMatchIn(trimmedAgent)
        val isPlanTurn =
            mode.orEmpty().equals("plan", ignoreCase = true) ||
                hasPlanSteps ||
                (!hasEdits && PLAN_TEXT_RE.containsMatchIn(trimmedAgent))

        val out = mutableListOf<PromptSuggestionItem>()
        fun push(id: String, label: String, prompt: String) {
            if (out.size < 3 && out.none { it.id == id }) {
                out += PromptSuggestionItem(id = id, label = label, prompt = prompt)
            }
        }

        if (mentionsError) {
            push(
                id = "fix-error",
                label = "Fix the error",
                prompt = "Diagnose the failure above and fix the root cause.",
            )
            push(
                id = "explain-cause",
                label = "Explain cause",
                prompt = "Explain why that error happened in plain terms.",
            )
            if (hasEdits) {
                push(
                    id = "review-diff",
                    label = "Review diff",
                    prompt = "Review the current git diff for bugs, edge cases, or unintended changes.",
                )
            }
            return PromptSuggestionTurnSummary(lastAgentEntryId = lastAgentEntryId, suggestions = out)
        }

        if (hasEdits) {
            if (!hasTestOrCmdTool) {
                push(
                    id = "run-tests",
                    label = "Run tests",
                    prompt = "Run the test suite and fix any failures.",
                )
            }
            push(
                id = "review-diff",
                label = "Review diff",
                prompt = "Review the current git diff for bugs, edge cases, or unintended changes.",
            )
            push(
                id = "commit-changes",
                label = "Commit changes",
                prompt = "Summarize the changes and commit them with a clear commit message.",
            )
        } else if (isPlanTurn) {
            push(
                id = "proceed-plan",
                label = "Proceed",
                prompt = "Proceed with the plan.",
            )
            push(
                id = "tighten-scope",
                label = "Smallest first step",
                prompt = "Keep this minimal. What is the smallest safe first step?",
            )
            push(
                id = "edge-cases",
                label = "Edge cases",
                prompt = "What edge cases or tradeoffs should we watch out for?",
            )
        } else if (trimmedAgent.isNotEmpty()) {
            push(
                id = "implement-this",
                label = "Implement this",
                prompt = "Go ahead and implement the recommended approach.",
            )
            push(
                id = "edge-cases",
                label = "Edge cases",
                prompt = "What edge cases or tradeoffs should we watch out for?",
            )
            push(
                id = "summarize-next",
                label = "Next step",
                prompt = "Give me a brief summary of what we decided and the best next step.",
            )
        }

        return PromptSuggestionTurnSummary(lastAgentEntryId = lastAgentEntryId, suggestions = out)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PromptSuggestionChipsBar(
    suggestions: List<PromptSuggestionItem>,
    onFillDraft: (String) -> Unit,
    onSendNow: (String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing
    val haptics = LocalHapticFeedback.current
    val scrollState = rememberScrollState()

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(colors.stratumBase),
    ) {
        HorizontalDivider(color = colors.hairline, thickness = spacing.hairlineWidth)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = spacing.md, end = spacing.xs, top = spacing.xs, bottom = spacing.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.xs),
        ) {
            Icon(
                imageVector = Icons.Rounded.AutoAwesome,
                contentDescription = null,
                tint = colors.signalCyan,
                modifier = Modifier.size(15.dp),
            )
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(scrollState),
                horizontalArrangement = Arrangement.spacedBy(spacing.xs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                suggestions.forEach { item ->
                    Box(
                        modifier = Modifier
                            .defaultMinSize(minHeight = 32.dp)
                            .clip(shapes.pill)
                            .background(colors.stratumRaised)
                            .border(spacing.hairlineWidth, colors.hairline, shapes.pill)
                            .combinedClickable(
                                onClick = { onFillDraft(item.prompt) },
                                onLongClick = {
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    onSendNow(item.prompt)
                                },
                            )
                            .padding(horizontal = spacing.md, vertical = 6.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = item.label,
                            style = type.labelUi,
                            color = colors.inkSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            IconButton(
                onClick = onDismiss,
                modifier = Modifier.size(32.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Dismiss suggestions",
                    tint = colors.inkMuted,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}
