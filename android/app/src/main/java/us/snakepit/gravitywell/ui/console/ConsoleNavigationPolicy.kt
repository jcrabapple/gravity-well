package us.snakepit.gravitywell.ui.console

import androidx.compose.runtime.Immutable
import kotlin.math.roundToInt

@Immutable
data class ContextRescueState(
    val percent: Int,
    val usedTokens: Long,
    val contextSize: Long,
    val isCritical: Boolean,
)

object ContextRescuePolicy {
    const val WARNING_THRESHOLD_PCT = 80
    const val CRITICAL_THRESHOLD_PCT = 90
    const val REARM_STEP_PCT = 5

    fun evaluate(
        usedTokens: Long,
        contextSize: Long,
        isTurnActive: Boolean,
        dismissedAtPct: Int?,
    ): ContextRescueState? {
        if (contextSize <= 0L || usedTokens <= 0L || isTurnActive) return null
        val pct = ((usedTokens.toDouble() / contextSize.toDouble()) * 100.0)
            .roundToInt()
            .coerceIn(0, 100)
        if (pct < WARNING_THRESHOLD_PCT) return null
        if (dismissedAtPct != null) {
            val crossedCritical = dismissedAtPct < CRITICAL_THRESHOLD_PCT && pct >= CRITICAL_THRESHOLD_PCT
            val climbedEnough = pct >= dismissedAtPct + REARM_STEP_PCT
            if (!crossedCritical && !climbedEnough) return null
        }
        return ContextRescueState(
            percent = pct,
            usedTokens = usedTokens,
            contextSize = contextSize,
            isCritical = pct >= CRITICAL_THRESHOLD_PCT,
        )
    }

    fun formatCompactTokens(tokens: Long): String = when {
        tokens >= 1_000_000L -> String.format("%.1fM", tokens / 1_000_000.0).removeSuffix(".0")
        tokens >= 1_000L -> "${(tokens / 1_000.0).roundToInt()}k"
        else -> tokens.toString()
    }
}

@Immutable
data class TurnOutlineEntry(
    val turnNumber: Int,
    val ledgerIndex: Int,
    val id: String,
    val preview: String,
    val ts: String,
    val toolCount: Int,
    val hasAgentReply: Boolean,
)

object TurnOutlinePolicy {
    fun extractTurns(ledger: List<LedgerItem>): List<TurnOutlineEntry> {
        if (ledger.isEmpty()) return emptyList()
        val turns = mutableListOf<TurnOutlineEntry>()
        var idx = 0
        while (idx < ledger.size) {
            val item = ledger[idx]
            if (item is LedgerItem.UserTurn) {
                var toolCount = 0
                var hasAgentReply = false
                var scan = idx + 1
                while (scan < ledger.size && ledger[scan] !is LedgerItem.UserTurn) {
                    when (ledger[scan]) {
                        is LedgerItem.ToolCallBlock -> toolCount += 1
                        is LedgerItem.AgentProse -> hasAgentReply = true
                        else -> Unit
                    }
                    scan += 1
                }
                val cleaned = item.text
                    .replace(Regex("\\s+"), " ")
                    .trim()
                    .ifBlank {
                        if (item.attachmentLabels.isNotEmpty()) {
                            "[${item.attachmentLabels.size} attachment${if (item.attachmentLabels.size == 1) "" else "s"}]"
                        } else {
                            "(empty prompt)"
                        }
                    }
                    .take(160)
                turns += TurnOutlineEntry(
                    turnNumber = turns.size + 1,
                    ledgerIndex = idx,
                    id = item.id,
                    preview = cleaned,
                    ts = item.ts,
                    toolCount = toolCount,
                    hasAgentReply = hasAgentReply,
                )
            }
            idx += 1
        }
        return turns
    }

    fun activeTurnIndex(turns: List<TurnOutlineEntry>, firstVisibleLedgerIndex: Int): Int {
        if (turns.isEmpty()) return -1
        var active = 0
        for (i in turns.indices) {
            if (turns[i].ledgerIndex <= firstVisibleLedgerIndex) {
                active = i
            } else {
                break
            }
        }
        return active
    }

    fun previousTurnTarget(turns: List<TurnOutlineEntry>, firstVisibleLedgerIndex: Int): TurnOutlineEntry? {
        if (turns.isEmpty()) return null
        val activeIdx = activeTurnIndex(turns, firstVisibleLedgerIndex)
        if (activeIdx < 0) return null
        val activeTurn = turns[activeIdx]
        return when {
            firstVisibleLedgerIndex > activeTurn.ledgerIndex -> activeTurn
            activeIdx > 0 -> turns[activeIdx - 1]
            else -> null
        }
    }

    fun nextTurnTarget(turns: List<TurnOutlineEntry>, firstVisibleLedgerIndex: Int): TurnOutlineEntry? {
        if (turns.isEmpty()) return null
        return turns.firstOrNull { it.ledgerIndex > firstVisibleLedgerIndex }
    }
}
