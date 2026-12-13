export interface PromptSuggestion {
  id: string;
  label: string;
  prompt: string;
}

export interface SuggestionTurnInput {
  isRunning: boolean;
  hasPendingGates: boolean;
  hasDraft: boolean;
  mode?: string | null;
  hasPlanSteps?: boolean;
  lastTurnTools: Array<{
    kind?: string;
    title?: string;
    status?: string;
    hasDiff?: boolean;
  }>;
  lastAgentText: string;
  lastAgentEntryId: string | null;
}

const EDIT_TOOL_RE = /\b(edit|write|patch|create|modify|replace|multi_edit|save)\b/i;
const TEST_OR_CMD_RE = /\b(test|pytest|vitest|jest|gradle|cargo|npm|bash|shell|terminal|command|run)\b/i;
const ERROR_TEXT_RE = /\b(failed|error|exception|traceback|assertionerror|exit code [1-9]|compilation failed|syntax error)\b/i;
const PLAN_TEXT_RE = /(?:^|\n)\s*(?:1\.\s+.+\n\s*2\.\s+|-\s+\[\s\]\s+|##\s*(?:plan|proposal|steps|approach))/i;

/**
 * Zero-token contextual next-prompt suggestions derived from the latest completed turn.
 * Returns up to 3 concise suggestions, or an empty array when the session is busy,
 * awaiting approval/question, has no completed agent reply yet, or the user is already typing.
 */
export function buildPromptSuggestions(input: SuggestionTurnInput): PromptSuggestion[] {
  if (
    input.isRunning ||
    input.hasPendingGates ||
    input.hasDraft ||
    !input.lastAgentEntryId
  ) {
    return [];
  }

  const trimmedAgent = input.lastAgentText.trim();
  const hasEdits = input.lastTurnTools.some(
    (t) =>
      Boolean(t.hasDiff) ||
      EDIT_TOOL_RE.test(t.kind || '') ||
      EDIT_TOOL_RE.test(t.title || ''),
  );
  const hasFailedTool = input.lastTurnTools.some((t) => {
    const st = (t.status || '').toLowerCase();
    return st === 'failed' || st === 'error' || st === 'denied';
  });
  const hasTestOrCmdTool = input.lastTurnTools.some(
    (t) => TEST_OR_CMD_RE.test(t.kind || '') || TEST_OR_CMD_RE.test(t.title || ''),
  );
  const mentionsError = hasFailedTool || ERROR_TEXT_RE.test(trimmedAgent);
  const isPlanTurn =
    (input.mode || '').toLowerCase() === 'plan' ||
    Boolean(input.hasPlanSteps) ||
    (!hasEdits && PLAN_TEXT_RE.test(trimmedAgent));

  const out: PromptSuggestion[] = [];
  const push = (item: PromptSuggestion) => {
    if (out.length < 3 && !out.some((existing) => existing.id === item.id)) {
      out.push(item);
    }
  };

  if (mentionsError) {
    push({
      id: 'fix-error',
      label: 'Fix the error',
      prompt: 'Diagnose the failure above and fix the root cause.',
    });
    push({
      id: 'explain-cause',
      label: 'Explain cause',
      prompt: 'Explain why that error happened in plain terms.',
    });
    if (hasEdits) {
      push({
        id: 'review-diff',
        label: 'Review diff',
        prompt: 'Review the current git diff for bugs, edge cases, or unintended changes.',
      });
    }
    return out;
  }

  if (hasEdits) {
    if (!hasTestOrCmdTool) {
      push({
        id: 'run-tests',
        label: 'Run tests',
        prompt: 'Run the test suite and fix any failures.',
      });
    }
    push({
      id: 'review-diff',
      label: 'Review diff',
      prompt: 'Review the current git diff for bugs, edge cases, or unintended changes.',
    });
    push({
      id: 'commit-changes',
      label: 'Commit changes',
      prompt: 'Summarize the changes and commit them with a clear commit message.',
    });
  } else if (isPlanTurn) {
    push({
      id: 'proceed-plan',
      label: 'Proceed',
      prompt: 'Proceed with the plan.',
    });
    push({
      id: 'tighten-scope',
      label: 'Smallest first step',
      prompt: 'Keep this minimal. What is the smallest safe first step?',
    });
    push({
      id: 'edge-cases',
      label: 'Edge cases',
      prompt: 'What edge cases or tradeoffs should we watch out for?',
    });
  } else if (trimmedAgent.length > 0) {
    push({
      id: 'implement-this',
      label: 'Implement this',
      prompt: 'Go ahead and implement the recommended approach.',
    });
    push({
      id: 'edge-cases',
      label: 'Edge cases',
      prompt: 'What edge cases or tradeoffs should we watch out for?',
    });
    push({
      id: 'summarize-next',
      label: 'Next step',
      prompt: 'Give me a brief summary of what we decided and the best next step.',
    });
  }

  return out;
}
