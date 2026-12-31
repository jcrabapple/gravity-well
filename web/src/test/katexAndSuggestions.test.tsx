import { describe, expect, it, vi } from 'vitest';
import { act, fireEvent, render, screen } from '@testing-library/react';
import { MarkdownMessage, normalizeLatexDelimiters } from '../components/MarkdownMessage';
import { buildPromptSuggestions } from '../utils/promptSuggestions';
import { ChatConsole } from '../components/ChatConsole';
import type { GatewayClient } from '../api/client';
import type { GatewayEvent, SessionSnapshot } from '../api/types';

function makeSession(overrides: Partial<SessionSnapshot> = {}): SessionSnapshot {
  return {
    session_id: 'sess-katex-1',
    title: 'Math & Suggestions',
    cwd: '/tmp/repo',
    status: 'idle',
    is_live: true,
    updated_at: '2026-12-12T10:01:00Z',
    pending_permissions: [],
    pending_questions: [],
    config_options: [],
    available_commands: [],
    ...overrides,
  };
}

function makeMockClient(): GatewayClient {
  return {
    submitPrompt: vi.fn().mockResolvedValue({
      session_id: 'sess-katex-1',
      status: 'running',
      queued: false,
    }),
    cancelTurn: vi.fn().mockResolvedValue({ session_id: 'sess-katex-1', status: 'idle' }),
    updateSessionConfig: vi.fn().mockResolvedValue({ session_id: 'sess-katex-1', status: 'idle' }),
    resolvePermission: vi.fn().mockResolvedValue({ session_id: 'sess-katex-1', status: 'running' }),
    resolveQuestion: vi.fn().mockResolvedValue({ session_id: 'sess-katex-1', status: 'running' }),
    listWorkspaceFiles: vi.fn().mockResolvedValue({ files: [] }),
    listEcosystemModels: vi.fn().mockResolvedValue({ models: [] }),
    listCustomAgents: vi.fn().mockResolvedValue({ agents: [] }),
    listArtifacts: vi.fn().mockResolvedValue({ artifacts: [] }),
    getGitDiff: vi.fn().mockResolvedValue({ files: [], branch: 'main', clean: true }),
    listSubagents: vi.fn().mockResolvedValue({ subagents: [] }),
    listPermissionRules: vi.fn().mockResolvedValue({ rules: [] }),
  } as unknown as GatewayClient;
}

describe('Offline KaTeX math rendering', () => {
  it('normalizes \\[...\\] and \\(...\\) outside code fences and inline code', () => {
    const src = [
      'Inline \\(E = mc^2\\) and block:',
      '\\[',
      'a^2 + b^2 = c^2',
      '\\]',
      'Code span `\\(not_math\\)` stays literal.',
      '```tex',
      '\\[raw_code\\]',
      '```',
    ].join('\n');

    const normalized = normalizeLatexDelimiters(src);
    expect(normalized).toContain('Inline $E = mc^2$ and block:');
    expect(normalized).toContain('$$\na^2 + b^2 = c^2\n$$');
    expect(normalized).toContain('`\\(not_math\\)`');
    expect(normalized).toContain('```tex\n\\[raw_code\\]\n```');
  });

  it('renders inline and display math with KaTeX DOM nodes', () => {
    const { container } = render(
      <MarkdownMessage content={'Euler: $e^{i\\pi} + 1 = 0$\n\n$$\n\\sum_{n=1}^{\\infty} \\frac{1}{n^2} = \\frac{\\pi^2}{6}\n$$'} />,
    );
    expect(container.querySelectorAll('.katex').length).toBeGreaterThanOrEqual(2);
    expect(container.querySelector('.katex-display')).not.toBeNull();
  });

  it('renders fenced ```latex blocks with Source toggle and aria-pressed state', () => {
    const { container } = render(
      <MarkdownMessage content={'```latex\n\\int_0^1 x^2 \\, dx = \\frac{1}{3}\n```'} />,
    );
    expect(container.querySelector('.katex')).not.toBeNull();
    const toggle = screen.getByRole('button', { name: 'Source' });
    expect(toggle).toHaveAttribute('aria-pressed', 'false');
    fireEvent.click(toggle);
    expect(container.querySelector('code')?.textContent).toContain('\\int_0^1');
    expect(toggle).toHaveAttribute('aria-pressed', 'true');
    fireEvent.click(toggle);
    expect(toggle).toHaveAttribute('aria-pressed', 'false');
    expect(container.querySelector('.katex')).not.toBeNull();
  });

  it('keeps currency text intact without crashing', () => {
    const { container } = render(
      <MarkdownMessage content="The plan costs $10 per month or $100 per year." />,
    );
    expect(container.textContent).toContain('$10');
    expect(container.textContent).toContain('$100');
  });

  it('copies fenced ```latex source and hides Source/Rendered toggle while streaming', async () => {
    const originalClipboard = navigator.clipboard;
    const writeText = vi.fn().mockResolvedValue(undefined);
    Object.defineProperty(navigator, 'clipboard', {
      configurable: true,
      value: { writeText },
    });

    try {
      const { rerender } = render(
        <MarkdownMessage content={'```latex\nx^2 + y^2 = z^2'} streaming />,
      );
      expect(screen.getByText(/streaming/i)).toBeInTheDocument();
      expect(screen.queryByRole('button', { name: /Source|Rendered/i })).toBeNull();

      rerender(<MarkdownMessage content={'```latex\nx^2 + y^2 = z^2\n```'} streaming={false} />);
      expect(screen.getByRole('button', { name: /Source/i })).toBeInTheDocument();

      await act(async () => {
        fireEvent.click(screen.getByRole('button', { name: /Copy/i }));
        await Promise.resolve();
      });
      expect(writeText).toHaveBeenCalledWith('x^2 + y^2 = z^2');
      expect(screen.getByRole('button', { name: /Copied/i })).toBeInTheDocument();
    } finally {
      Object.defineProperty(navigator, 'clipboard', {
        configurable: true,
        value: originalClipboard,
      });
    }
  });
});

describe('Next-Prompt Suggestion Chips engine & UI', () => {
  it('suppresses suggestions when running, gated, typing, or before first reply', () => {
    expect(
      buildPromptSuggestions({
        isRunning: true,
        hasPendingGates: false,
        hasDraft: false,
        lastTurnTools: [],
        lastAgentText: 'Done.',
        lastAgentEntryId: 'a1',
      }),
    ).toEqual([]);

    expect(
      buildPromptSuggestions({
        isRunning: false,
        hasPendingGates: true,
        hasDraft: false,
        lastTurnTools: [],
        lastAgentText: 'Done.',
        lastAgentEntryId: 'a1',
      }),
    ).toEqual([]);

    expect(
      buildPromptSuggestions({
        isRunning: false,
        hasPendingGates: false,
        hasDraft: true,
        lastTurnTools: [],
        lastAgentText: 'Done.',
        lastAgentEntryId: 'a1',
      }),
    ).toEqual([]);

    expect(
      buildPromptSuggestions({
        isRunning: false,
        hasPendingGates: false,
        hasDraft: false,
        lastTurnTools: [],
        lastAgentText: '',
        lastAgentEntryId: null,
      }),
    ).toEqual([]);
  });

  it('suggests Run tests, Review diff, and Commit changes after file edits', () => {
    const items = buildPromptSuggestions({
      isRunning: false,
      hasPendingGates: false,
      hasDraft: false,
      lastTurnTools: [{ kind: 'edit', title: 'Edit main.ts', status: 'completed', hasDiff: true }],
      lastAgentText: 'Updated main.ts with the new handler.',
      lastAgentEntryId: 'a2',
    });
    expect(items.map((i) => i.id)).toEqual(['run-tests', 'review-diff', 'commit-changes']);
  });

  it('suggests Fix the error and Explain cause after a failed tool or error output', () => {
    const items = buildPromptSuggestions({
      isRunning: false,
      hasPendingGates: false,
      hasDraft: false,
      lastTurnTools: [{ kind: 'terminal', title: 'pytest', status: 'failed' }],
      lastAgentText: 'pytest exited with exit code 1.',
      lastAgentEntryId: 'a3',
    });
    expect(items.map((i) => i.id)).toEqual(['fix-error', 'explain-cause']);
  });

  it('suggests Proceed when in plan mode or presenting a plan', () => {
    const items = buildPromptSuggestions({
      isRunning: false,
      hasPendingGates: false,
      hasDraft: false,
      mode: 'plan',
      lastTurnTools: [],
      lastAgentText: '1. Create schema\n2. Wire endpoints',
      lastAgentEntryId: 'a4',
    });
    expect(items[0]?.id).toBe('proceed-plan');
  });

  it('renders suggestion chips in ChatConsole: click fills composer, Shift+Click sends, dismiss hides', () => {
    const client = makeMockClient();
    const events: GatewayEvent[] = [
      {
        seq: 1,
        cursor: 1,
        ts: '2026-12-12T10:00:01Z',
        session_id: 'sess-katex-1',
        type: 'user_message_chunk',
        payload: { text: 'Refactor the parser' },
      },
      {
        seq: 2,
        cursor: 2,
        ts: '2026-12-12T10:00:02Z',
        session_id: 'sess-katex-1',
        type: 'tool_call',
        payload: { toolCallId: 'tc-1', kind: 'edit', title: 'Patch parser.ts', status: 'completed' },
      },
      {
        seq: 3,
        cursor: 3,
        ts: '2026-12-12T10:00:03Z',
        session_id: 'sess-katex-1',
        type: 'agent_message_chunk',
        payload: { text: 'Refactored parser.ts cleanly.' },
      },
    ];

    render(
      <ChatConsole
        client={client}
        session={makeSession()}
        events={events}
        latestCursor={3}
        streamState="live"
        onSessionUpdated={vi.fn()}
        onRefreshEvents={vi.fn()}
      />,
    );

    const runTestsChip = screen.getByRole('button', { name: 'Run tests' });
    expect(runTestsChip).toBeInTheDocument();

    // Shift+Click sends immediately
    fireEvent.click(runTestsChip, { shiftKey: true });
    expect(client.submitPrompt).toHaveBeenCalledWith(
      'sess-katex-1',
      expect.objectContaining({
        text: 'Run the test suite and fix any failures.',
      }),
    );

    // Regular click populates the composer draft
    const reviewDiffChip = screen.getByRole('button', { name: 'Review diff' });
    fireEvent.click(reviewDiffChip);
    const textarea = screen.getByRole('textbox') as HTMLTextAreaElement;
    expect(textarea.value).toContain('Review the current git diff');

    // Clearing draft brings suggestions back, then Dismiss hides them
    fireEvent.change(textarea, { target: { value: '' } });
    const dismissBtn = screen.getByRole('button', { name: 'Dismiss suggestions' });
    fireEvent.click(dismissBtn);
    expect(screen.queryByRole('button', { name: 'Run tests' })).toBeNull();
  });
});
