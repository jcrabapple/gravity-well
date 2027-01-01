import { describe, expect, it, vi } from 'vitest';
import { act, fireEvent, render, screen, waitFor } from '@testing-library/react';

const { mermaidInitMock, mermaidRenderMock } = vi.hoisted(() => ({
  mermaidInitMock: vi.fn(),
  mermaidRenderMock: vi.fn(async (_id: string, code: string) => ({
    svg: `<svg data-testid="rendered-mermaid"><text>${code.split('\n')[0]}</text></svg>`,
  })),
}));

vi.mock('mermaid', () => ({
  default: {
    initialize: mermaidInitMock,
    render: mermaidRenderMock,
  },
}));
import { GatewayApiError, GatewayClient } from '../api/client';
import type { GatewayEvent } from '../api/types';
import {
  buildExportFilename,
  ChatConsole,
  evaluateContextRescue,
  exportSessionToMarkdown,
  extractActiveStallAlert,
  extractActiveStallMessage,
  extractTurnOutline,
  parseLeadingSlashCommand,
  reduceEventsToTimeline,
} from '../components/ChatConsole';
import { DiffView } from '../components/DiffView';
import { DockedApprovals } from '../components/DockedApprovals';
import { MarkdownMessage, _resetMermaidCacheForTest } from '../components/MarkdownMessage';
import { applyTheme, getNextAppTheme, loadStoredTheme, THEME_STORAGE_KEY } from '../utils/theme';

describe('reduceEventsToTimeline', () => {
  it('merges adjacent chunks and updates tool calls by tool_call_id', () => {
    const events: GatewayEvent[] = [
      {
        cursor: 1,
        seq: 1,
        session_id: 's1',
        type: 'user_message_chunk',
        ts: '2026-11-30T14:00:00Z',
        payload: { text: 'Hello ' },
      },
      {
        cursor: 2,
        seq: 2,
        session_id: 's1',
        type: 'user_message_chunk',
        ts: '2026-11-30T14:00:00Z',
        payload: { text: 'world' },
      },
      {
        cursor: 3,
        seq: 3,
        session_id: 's1',
        type: 'agent_thought_chunk',
        ts: '2026-11-30T14:00:01Z',
        payload: { text: 'Thinking...' },
      },
      {
        cursor: 4,
        seq: 4,
        session_id: 's1',
        type: 'tool_call',
        ts: '2026-11-30T14:00:02Z',
        payload: { tool_call_id: 'tc1', title: 'Edit main.py', kind: 'edit', status: 'in_progress' },
      },
      {
        cursor: 5,
        seq: 5,
        session_id: 's1',
        type: 'tool_call_update',
        ts: '2026-11-30T14:00:03Z',
        payload: {
          tool_call_id: 'tc1',
          status: 'completed',
          diff: '@@ -1 +1 @@\n-old\n+new',
        },
      },
      {
        cursor: 6,
        seq: 6,
        session_id: 's1',
        type: 'agent_message_chunk',
        ts: '2026-11-30T14:00:04Z',
        payload: { text: 'Done!' },
      },
    ];

    const timeline = reduceEventsToTimeline(events);
    expect(timeline).toHaveLength(4);
    expect(timeline[0]).toMatchObject({ kind: 'user', text: 'Hello world' });
    expect(timeline[1]).toMatchObject({ kind: 'thought', text: 'Thinking...' });
    expect(timeline[2]).toMatchObject({
      kind: 'tool',
      toolCallId: 'tc1',
      toolStatus: 'completed',
      diff: '@@ -1 +1 @@\n-old\n+new',
    });
    expect(timeline[3]).toMatchObject({ kind: 'agent', text: 'Done!' });
  });

  it('renders system_notice for silent /compact without duplicating on turn_completed and supports fallback', () => {
    expect(parseLeadingSlashCommand('/compact')).toBe('compact');
    expect(parseLeadingSlashCommand('/compact focus on auth')).toBe('compact');
    expect(parseLeadingSlashCommand('/home/jason/file.ts')).toBeNull();
    expect(parseLeadingSlashCommand('run /compact')).toBeNull();

    // Case 1: Gateway emits system_notice before turn_completed -> single notice entry
    const withNotice: GatewayEvent[] = [
      {
        cursor: 1,
        seq: 1,
        session_id: 's1',
        type: 'user_message_chunk',
        ts: '2026-12-01T14:00:00Z',
        payload: { text: '/compact' },
      },
      {
        cursor: 2,
        seq: 2,
        session_id: 's1',
        type: 'system_notice',
        ts: '2026-12-01T14:00:04Z',
        payload: {
          label: 'COMPACT',
          message: 'Conversation compacted (4.2s).',
          command: 'compact',
          tone: 'info',
        },
      },
      {
        cursor: 3,
        seq: 3,
        session_id: 's1',
        type: 'turn_completed',
        ts: '2026-12-01T14:00:04Z',
        payload: { turn_id: 't1', stop_reason: 'end_turn', command: 'compact' },
      },
    ];
    const timeline1 = reduceEventsToTimeline(withNotice);
    expect(timeline1).toHaveLength(2);
    expect(timeline1[1]).toMatchObject({
      kind: 'notice',
      noticeLabel: 'COMPACT',
      noticeCommand: 'compact',
      noticeTone: 'info',
      text: 'Conversation compacted (4.2s).',
    });

    // Case 2: Older gateway sends only turn_completed after silent /compact -> fallback notice
    const fallbackOnly: GatewayEvent[] = [
      {
        cursor: 10,
        seq: 10,
        session_id: 's1',
        type: 'user_message_chunk',
        ts: '2026-12-01T14:01:00Z',
        payload: { text: '/compact' },
      },
      {
        cursor: 11,
        seq: 11,
        session_id: 's1',
        type: 'turn_completed',
        ts: '2026-12-01T14:01:03Z',
        payload: { turn_id: 't2', stop_reason: 'end_turn' },
      },
    ];
    const timeline2 = reduceEventsToTimeline(fallbackOnly);
    expect(timeline2).toHaveLength(2);
    expect(timeline2[1]).toMatchObject({
      kind: 'notice',
      noticeLabel: 'COMPACT',
      text: 'Conversation compacted.',
    });

    // Case 3: Slash command with normal agent reply -> no redundant notice
    const withAgentReply: GatewayEvent[] = [
      {
        cursor: 20,
        seq: 20,
        session_id: 's1',
        type: 'user_message_chunk',
        ts: '2026-12-01T14:02:00Z',
        payload: { text: '/plan' },
      },
      {
        cursor: 21,
        seq: 21,
        session_id: 's1',
        type: 'agent_message_chunk',
        ts: '2026-12-01T14:02:01Z',
        payload: { text: 'Planning mode is active.' },
      },
      {
        cursor: 22,
        seq: 22,
        session_id: 's1',
        type: 'turn_completed',
        ts: '2026-12-01T14:02:01Z',
        payload: { turn_id: 't3', stop_reason: 'end_turn' },
      },
    ];
    const timeline3 = reduceEventsToTimeline(withAgentReply);
    expect(timeline3).toHaveLength(2);
    expect(timeline3[1]).toMatchObject({ kind: 'agent', text: 'Planning mode is active.' });
  });

  it('ChatConsole displays compacting progress while /compact runs and notice when finished', () => {
    const client = new GatewayClient('tok');
    const baseSession = {
      session_id: 's-compact',
      title: 'Test Session',
      cwd: '/tmp/repo',
      status: 'running' as const,
      is_live: true,
      config_options: [],
      available_models: [],
      available_commands: [{ name: 'compact', description: 'Compact conversation' }],
      usage: { used: 12000, size: 1048576 },
      pending_permissions: [],
      pending_questions: [],
      queued_followups: [],
      updated_at: '2026-12-01T14:00:00Z',
    };
    const runningEvents: GatewayEvent[] = [
      {
        cursor: 1,
        seq: 1,
        session_id: 's-compact',
        type: 'user_message_chunk',
        ts: '2026-12-01T14:00:00Z',
        payload: { text: '/compact' },
      },
    ];

    const { rerender } = render(
      <ChatConsole
        client={client}
        session={baseSession}
        events={runningEvents}
        streamState="live"
        latestCursor={1}
        onSessionUpdated={() => {}}
        onRefreshEvents={() => {}}
      />
    );
    expect(screen.getByText('Compacting conversation…')).toBeInTheDocument();

    rerender(
      <ChatConsole
        client={client}
        session={{ ...baseSession, status: 'idle' }}
        events={[
          ...runningEvents,
          {
            cursor: 2,
            seq: 2,
            session_id: 's-compact',
            type: 'system_notice',
            ts: '2026-12-01T14:00:03Z',
            payload: {
              label: 'COMPACT',
              message: 'Conversation compacted (3.1s).',
              command: 'compact',
              tone: 'info',
            },
          },
          {
            cursor: 3,
            seq: 3,
            session_id: 's-compact',
            type: 'turn_completed',
            ts: '2026-12-01T14:00:03Z',
            payload: { turn_id: 't1', stop_reason: 'end_turn', command: 'compact' },
          },
        ]}
        streamState="live"
        latestCursor={3}
        onSessionUpdated={() => {}}
        onRefreshEvents={() => {}}
      />
    );
    expect(screen.queryByText('Compacting conversation…')).toBeNull();
    expect(screen.getByText('COMPACT')).toBeInTheDocument();
    expect(screen.getByText('Conversation compacted (3.1s).')).toBeInTheDocument();
  });

  it('Group 1 ergonomics: context rescue card, turn outline stepper, and non-destructive fullscreen composer', () => {
    // Pure helper checks
    expect(evaluateContextRescue(79000, 100000, false, null)).toBeNull();
    expect(evaluateContextRescue(84000, 100000, true, null)).toBeNull();
    expect(evaluateContextRescue(84000, 100000, false, null)).toMatchObject({
      percent: 84,
      isCritical: false,
    });
    expect(evaluateContextRescue(86000, 100000, false, 84)).toBeNull();
    expect(evaluateContextRescue(90000, 100000, false, 86)).toMatchObject({
      percent: 90,
      isCritical: true,
    });

    const client = new GatewayClient('tok');
    const sendPromptSpy = vi
      .spyOn(client, 'submitPrompt')
      .mockResolvedValue({ status: 'accepted', turn_id: 't-compact', session_id: 's-ergo' });

    const events: GatewayEvent[] = [
      {
        cursor: 1,
        seq: 1,
        session_id: 's-ergo',
        type: 'user_message_chunk',
        ts: '2026-12-02T05:00:00Z',
        payload: { text: 'Investigate startup latency' },
      },
      {
        cursor: 2,
        seq: 2,
        session_id: 's-ergo',
        type: 'tool_call',
        ts: '2026-12-02T05:00:01Z',
        payload: { tool_call_id: 'tc1', title: 'grep', kind: 'search', status: 'completed' },
      },
      {
        cursor: 3,
        seq: 3,
        session_id: 's-ergo',
        type: 'agent_message_chunk',
        ts: '2026-12-02T05:00:02Z',
        payload: { text: 'Found two hotspots.' },
      },
      {
        cursor: 4,
        seq: 4,
        session_id: 's-ergo',
        type: 'user_message_chunk',
        ts: '2026-12-02T05:01:00Z',
        payload: { text: 'Fix the first hotspot' },
      },
    ];
    const outline = extractTurnOutline(reduceEventsToTimeline(events));
    expect(outline).toHaveLength(2);
    expect(outline[0]).toMatchObject({ turnNumber: 1, toolCount: 1, preview: 'Investigate startup latency' });

    render(
      <ChatConsole
        client={client}
        session={{
          session_id: 's-ergo',
          title: 'Ergonomics Test',
          cwd: '/tmp/repo',
          status: 'idle',
          is_live: true,
          config_options: [],
          available_models: [],
          available_commands: [{ name: 'compact', description: 'Compact conversation' }],
          usage: { used: 84000, size: 100000 },
          pending_permissions: [],
          pending_questions: [],
          queued_followups: [],
          updated_at: '2026-12-02T05:01:00Z',
        }}
        events={events}
        streamState="live"
        latestCursor={4}
        onSessionUpdated={() => {}}
        onRefreshEvents={() => {}}
      />
    );

    // 1. Context rescue card visible at 84%, clicking /compact sends '/compact' and dismisses card
    expect(screen.getByText('Context 84% full')).toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: '/compact' }));
    expect(sendPromptSpy).toHaveBeenCalledWith(
      's-ergo',
      expect.objectContaining({ text: '/compact', attachment_ids: [] })
    );
    expect(screen.queryByText('Context 84% full')).toBeNull();

    // 2. Floating Prompt Jump Stepper shows 2/2 and opens Turn Outline modal
    const outlineBtn = screen.getByRole('button', { name: 'Open turn outline' });
    expect(outlineBtn).toHaveTextContent('2/2');
    fireEvent.click(outlineBtn);
    expect(screen.getByText('Turn Outline')).toBeInTheDocument();
    expect(screen.getByText('2 prompts in this chat')).toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: 'Close turn outline' }));
    expect(screen.queryByText('Turn Outline')).toBeNull();

    // 3. Fullscreen composer preserves draft text non-destructively across open & collapse
    const mainTextarea = screen.getByPlaceholderText(/Message Antigravity/i);
    fireEvent.change(mainTextarea, { target: { value: 'Draft spec line 1' } });
    fireEvent.click(screen.getByRole('button', { name: 'Expand fullscreen composer' }));
    const fsTextarea = screen.getByPlaceholderText(/Write a detailed prompt/i) as HTMLTextAreaElement;
    expect(fsTextarea.value).toBe('Draft spec line 1');
    fireEvent.change(fsTextarea, { target: { value: 'Draft spec line 1\nLine 2' } });
    fireEvent.click(screen.getByRole('button', { name: 'Collapse fullscreen composer' }));
    expect((screen.getByPlaceholderText(/Message Antigravity/i) as HTMLTextAreaElement).value).toBe(
      'Draft spec line 1\nLine 2'
    );

    sendPromptSpy.mockRestore();
  });

  it('Group 2 stall banner: displays turn_stalled while running, cancels turn on click, and clears on progress', () => {
    const stalledEvents: GatewayEvent[] = [
      {
        cursor: 1,
        seq: 1,
        session_id: 's-stall',
        type: 'user_message_chunk',
        ts: '2026-12-02T05:00:00Z',
        payload: { text: 'Run long build' },
      },
      {
        cursor: 2,
        seq: 2,
        session_id: 's-stall',
        type: 'turn_stalled',
        ts: '2026-12-02T05:03:00Z',
        payload: {
          turn_id: 't1',
          idle_seconds: 180,
          message: 'Turn has been quiet for 3m — still running.',
        },
      },
    ];
    expect(extractActiveStallMessage(stalledEvents, true)).toBe(
      'Turn has been quiet for 3m — still running.'
    );
    const firstAlert = extractActiveStallAlert(stalledEvents, true);
    const secondTurnSameText = extractActiveStallAlert(
      [
        ...stalledEvents,
        {
          cursor: 103,
          seq: 13,
          session_id: 's1',
          type: 'turn_stalled',
          ts: '2026-12-02T05:10:00Z',
          payload: { turn_id: 't2', message: 'Turn has been quiet for 3m — still running.' },
        },
      ],
      true
    );
    expect(firstAlert?.key).toBeTruthy();
    expect(secondTurnSameText?.key).toBeTruthy();
    expect(secondTurnSameText?.key).not.toBe(firstAlert?.key);
    expect(extractActiveStallMessage(stalledEvents, false)).toBeNull();
    expect(
      extractActiveStallMessage(
        [
          ...stalledEvents,
          {
            cursor: 3,
            seq: 3,
            session_id: 's-stall',
            type: 'agent_message_chunk',
            ts: '2026-12-02T05:03:04Z',
            payload: { text: 'Build finished.' },
          },
        ],
        true
      )
    ).toBeNull();

    const client = new GatewayClient('tok');
    const cancelSpy = vi.spyOn(client, 'cancelTurn').mockResolvedValue({ status: 'cancelling', session_id: 's-stall' });

    render(
      <ChatConsole
        client={client}
        session={{
          session_id: 's-stall',
          title: 'Stall Test',
          cwd: '/tmp/repo',
          status: 'running',
          is_live: true,
          config_options: [],
          available_models: [],
          available_commands: [],
          usage: { used: 10000, size: 100000 },
          pending_permissions: [],
          pending_questions: [],
          queued_followups: [],
          updated_at: '2026-12-02T05:03:00Z',
        }}
        events={stalledEvents}
        streamState="live"
        latestCursor={2}
        onSessionUpdated={() => {}}
        onRefreshEvents={() => {}}
      />
    );

    expect(screen.getByText('Turn has been quiet for 3m — still running.')).toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: 'Cancel stalled turn' }));
    expect(cancelSpy).toHaveBeenCalledWith('s-stall');
    cancelSpy.mockRestore();
  });

  it('Group 3: exports session to Markdown and renders mermaid fence block safely', async () => {
    expect(buildExportFilename('Auth Flow & Fixes!', 'deadbeef-1234')).toBe('auth-flow-fixes-deadbeef.md');

    const md = exportSessionToMarkdown(
      {
        session_id: 'deadbeef-1234',
        title: 'Auth Flow & Fixes!',
        cwd: '/home/jason/repo',
        status: 'idle',
        is_live: true,
        config_options: [{ id: 'model', name: 'Model', currentValue: 'gemini-4-neon', options: [] }],
        available_models: [],
        available_commands: [],
        usage: { used: 1000, size: 100000 },
        pending_permissions: [],
        pending_questions: [],
        queued_followups: [],
        updated_at: '2026-12-02T06:00:00Z',
      },
      [
        {
          id: 'u1',
          kind: 'user',
          text: 'Show architecture',
          ts: '2026-12-02T06:00:00Z',
          attachments: [{ attachment_id: 'a1', filename: 'spec.md', mime_type: 'text/markdown' }],
        },
        { id: 'th1', kind: 'thought', text: 'Designing diagram', ts: '2026-12-02T06:00:01Z' },
        {
          id: 'tc1',
          kind: 'tool',
          text: 'read spec.md',
          toolTitle: 'read_file',
          toolStatus: 'completed',
          ts: '2026-12-02T06:00:02Z',
        },
        { id: 'a1', kind: 'agent', text: 'Here is the diagram.', ts: '2026-12-02T06:00:03Z' },
        { id: 'n1', kind: 'notice', text: 'Conversation compacted.', noticeLabel: 'COMPACT', ts: '2026-12-02T06:01:00Z' },
      ]
    );
    expect(md).toContain('# Auth Flow & Fixes!');
    expect(md).toContain('_Attachments: `spec.md`_');
    expect(md).toContain('<summary>Thinking</summary>');
    expect(md).toContain('<summary>Tool: read_file (completed)</summary>');
    expect(md).toContain('## Antigravity');
    expect(md).toContain('> **[COMPACT]** Conversation compacted.');

    _resetMermaidCacheForTest();
    mermaidInitMock.mockClear();
    mermaidRenderMock.mockClear();

    const diagramMd = '```mermaid\nflowchart TD\n  A[Start] --> B[Done]\n```';
    const { rerender } = render(<MarkdownMessage content={diagramMd} />);
    expect(screen.getByText('mermaid')).toBeInTheDocument();

    await waitFor(() => {
      expect(screen.getByTestId('rendered-mermaid')).toBeInTheDocument();
    });
    expect(mermaidInitMock).toHaveBeenCalledWith(
      expect.objectContaining({
        securityLevel: 'strict',
        suppressErrorRendering: true,
      })
    );
    expect(mermaidRenderMock).toHaveBeenCalledTimes(1);

    // Toggle to Source and force parent re-renders — toggle and render count must survive
    const sourceBtn = screen.getByRole('button', { name: 'Source' });
    expect(sourceBtn).toHaveAttribute('aria-pressed', 'false');
    fireEvent.click(sourceBtn);
    expect(screen.getByText(/flowchart TD/)).toBeInTheDocument();
    rerender(<MarkdownMessage content={diagramMd} />);
    rerender(<MarkdownMessage content={diagramMd} streaming={false} />);
    expect(screen.getByRole('button', { name: 'Source' })).toHaveAttribute('aria-pressed', 'true');
    expect(mermaidRenderMock).toHaveBeenCalledTimes(1);
  });

  it('Theme switching updates document theme, localStorage, and Mermaid theme variables', async () => {
    _resetMermaidCacheForTest();
    mermaidInitMock.mockClear();
    mermaidRenderMock.mockClear();

    expect(getNextAppTheme('obsidian')).toBe('gravity-well');
    expect(getNextAppTheme('gravity-well')).toBe('antigravity-dark');
    expect(getNextAppTheme('antigravity-dark')).toBe('antigravity-light');
    expect(getNextAppTheme('antigravity-light')).toBe('obsidian');

    applyTheme('gravity-well', true);
    expect(document.documentElement.dataset.theme).toBe('gravity-well');
    expect(document.documentElement.classList.contains('dark')).toBe(true);
    expect(localStorage.getItem(THEME_STORAGE_KEY)).toBe('gravity-well');
    expect(loadStoredTheme()).toBe('gravity-well');

    applyTheme('antigravity-dark', true);
    expect(document.documentElement.dataset.theme).toBe('antigravity-dark');
    expect(document.documentElement.classList.contains('dark')).toBe(true);
    expect(localStorage.getItem(THEME_STORAGE_KEY)).toBe('antigravity-dark');
    expect(loadStoredTheme()).toBe('antigravity-dark');

    applyTheme('antigravity-light', true);
    expect(document.documentElement.dataset.theme).toBe('antigravity-light');
    expect(document.documentElement.classList.contains('dark')).toBe(false);

    render(<MarkdownMessage content={'```mermaid\nflowchart LR\n  X --> Y\n```'} />);
    await waitFor(() => {
      expect(mermaidInitMock).toHaveBeenCalledWith(
        expect.objectContaining({
          theme: 'default',
          securityLevel: 'strict',
          themeVariables: expect.objectContaining({
            darkMode: false,
            primaryBorderColor: '#0B57D0',
          }),
        })
      );
    });

    // Reset back to default theme for subsequent tests
    applyTheme('obsidian', true);
    expect(document.documentElement.dataset.theme).toBeUndefined();
    expect(document.documentElement.classList.contains('dark')).toBe(true);
  });
});

describe('DiffView', () => {
  it('renders hunks, removals, additions and toggles word diff', () => {
    render(<DiffView diffText={'@@ -1,1 +1,1 @@\n-const a = 1;\n+const a = 2;'} />);
    expect(screen.getByText('@@ -1,1 +1,1 @@')).toBeInTheDocument();
    const toggle = screen.getByRole('button', { name: 'Word diff' });
    fireEvent.click(toggle);
    expect(screen.getByRole('button', { name: 'Unified' })).toBeInTheDocument();
  });
});

describe('DockedApprovals', () => {
  it('invokes permission decision and question acceptance callbacks', async () => {
    const onPerm = vi.fn().mockResolvedValue(undefined);
    const onQuestion = vi.fn().mockResolvedValue(undefined);

    render(
      <DockedApprovals
        permissions={[
          {
            request_id: 'perm-1',
            tool_call: { title: 'Run pytest', kind: 'execute', raw_input: { cmd: 'pytest' } },
            options: [],
          },
        ]}
        questions={[
          {
            request_id: 'q-1',
            message: 'Choose a color',
            requested_schema: {
              properties: { q_0: { title: 'Color', enum: ['Cyan', 'Amber'] } },
              required: ['q_0'],
            },
          },
        ]}
        onResolvePermission={onPerm}
        onResolveQuestion={onQuestion}
      />
    );

    fireEvent.click(screen.getByRole('button', { name: 'Allow once' }));
    expect(onPerm).toHaveBeenCalledWith('perm-1', 'allow_once', undefined);

    const submitBtn = screen.getByRole('button', { name: 'Submit Answer' });
    expect(submitBtn).not.toBeDisabled();
    fireEvent.click(submitBtn);
    expect(onQuestion).not.toHaveBeenCalled();
    expect(screen.getByRole('alert')).toHaveTextContent('Select an option.');

    fireEvent.click(screen.getByRole('button', { name: 'Cyan' }));
    fireEvent.click(submitBtn);
    expect(onQuestion).toHaveBeenCalledWith('q-1', 'accept', { q_0: 'Cyan' });
  });
});

describe('GatewayClient', () => {
  it('attaches Bearer token and parses canonical error envelope', async () => {
    const onUnauthorized = vi.fn();
    const fetchMock = vi.spyOn(globalThis, 'fetch').mockResolvedValueOnce(
      new Response(
        JSON.stringify({
          error: { code: 'unauthorized', message: 'Invalid token', status: 401, details: {} },
        }),
        { status: 401, headers: { 'content-type': 'application/json' } }
      )
    );

    const client = new GatewayClient('tok-123', onUnauthorized);
    await expect(client.getInfo()).rejects.toBeInstanceOf(GatewayApiError);
    expect(onUnauthorized).toHaveBeenCalledTimes(1);
    const headers = fetchMock.mock.calls[0][1]?.headers as Headers;
    expect(headers.get('Authorization')).toBe('Bearer tok-123');
    fetchMock.mockRestore();
  });

  it('ChatConsole header renders consistent Stop button and approval mode picker', async () => {
    const client = new GatewayClient('tok');
    const cancelSpy = vi.spyOn(client, 'cancelTurn').mockResolvedValue({
      session_id: 's-header',
      status: 'idle',
    });
    const configSpy = vi.spyOn(client, 'updateSessionConfig').mockResolvedValue({
      session_id: 's-header',
      title: 'Header Test',
      cwd: '/tmp/repo',
      status: 'running',
      is_live: true,
      config_options: [
        {
          id: 'mode',
          name: 'Mode',
          category: 'mode',
          currentValue: 'auto',
          options: [
            { value: 'default', name: 'Ask', description: 'Ask before running mutating tools' },
            { value: 'accept-edits', name: 'Accept edits', description: 'Auto-approve file edits' },
            { value: 'auto', name: 'Auto', description: 'Auto-approve all tool calls' },
            { value: 'plan', name: 'Plan', description: 'Read-only planning mode' },
          ],
        },
      ],
      available_models: [],
      available_commands: [],
      usage: { used: 0, size: 100000 },
      pending_permissions: [],
      pending_questions: [],
      queued_followups: [],
      updated_at: '2026-12-01T14:00:00Z',
    });

    render(
      <ChatConsole
        client={client}
        session={{
          session_id: 's-header',
          title: 'Header Test',
          cwd: '/tmp/repo',
          status: 'running',
          is_live: true,
          config_options: [
            {
              id: 'mode',
              name: 'Mode',
              category: 'mode',
              currentValue: 'default',
              options: [
                { value: 'default', name: 'Ask', description: 'Ask before running mutating tools' },
                { value: 'accept-edits', name: 'Accept edits', description: 'Auto-approve file edits' },
                { value: 'auto', name: 'Auto', description: 'Auto-approve all tool calls' },
                { value: 'plan', name: 'Plan', description: 'Read-only planning mode' },
              ],
            },
          ],
          available_models: [],
          available_commands: [],
          usage: { used: 0, size: 100000 },
          pending_permissions: [],
          pending_questions: [],
          queued_followups: [],
          updated_at: '2026-12-01T14:00:00Z',
        }}
        events={[]}
        streamState="live"
        latestCursor={0}
        onSessionUpdated={() => {}}
        onRefreshEvents={() => {}}
      />
    );

    const stopBtn = screen.getByRole('button', { name: 'Stop response' });
    expect(stopBtn).toHaveTextContent('Stop');
    fireEvent.click(stopBtn);
    expect(cancelSpy).toHaveBeenCalledWith('s-header');

    const modeBtn = screen.getByRole('button', { name: 'Approval mode: Ask' });
    fireEvent.click(modeBtn);
    const askItem = screen.getByRole('menuitemradio', { name: /Ask/i });
    expect(askItem).toHaveAttribute('aria-checked', 'true');

    const autoItem = screen.getByRole('menuitemradio', { name: /Auto-approve all tool calls/i });
    fireEvent.click(autoItem);
    expect(configSpy).toHaveBeenCalledWith('s-header', { mode: 'auto' });

    cancelSpy.mockRestore();
    configSpy.mockRestore();
  });

  it('parses and submits oneOf single-select and items.anyOf multi-select ask_question forms', async () => {
    const onResolveQuestion = vi.fn().mockResolvedValue(undefined);
    render(
      <DockedApprovals
        permissions={[]}
        questions={[
          {
            request_id: 'qst_v2',
            mode: 'form',
            message: 'Configure deployment',
            requested_schema: {
              type: 'object',
              properties: {
                q_0: {
                  type: 'string',
                  title: 'Primary database',
                  oneOf: [
                    { const: 'opt_pg', title: '(Recommended) PostgreSQL' },
                    { const: 'opt_sqlite', title: 'SQLite' },
                  ],
                },
                q_0_other: {
                  type: 'string',
                  title: 'Other (write-in)',
                },
                q_1: {
                  type: 'array',
                  title: 'Features to enable',
                  items: {
                    anyOf: [
                      { const: 'feat_cache', title: 'Redis Cache' },
                      { const: 'feat_metrics', title: 'Prometheus Metrics' },
                      { const: 'feat_audit', title: 'Audit Logs' },
                    ],
                  },
                },
              },
            },
          },
        ]}
        onResolvePermission={vi.fn()}
        onResolveQuestion={onResolveQuestion}
      />
    );

    fireEvent.click(screen.getByRole('button', { name: '(Recommended) PostgreSQL' }));
    fireEvent.click(screen.getByRole('button', { name: 'Redis Cache' }));
    fireEvent.click(screen.getByRole('button', { name: 'Audit Logs' }));
    fireEvent.click(screen.getByRole('button', { name: 'Submit Answer' }));

    await waitFor(() => {
      expect(onResolveQuestion).toHaveBeenCalledWith('qst_v2', 'accept', {
        q_0: 'opt_pg',
        q_1: ['feat_cache', 'feat_audit'],
      });
    });
  });
});

describe('MarkdownMessage fenced blocks', () => {
  it('supports Wrap/Unwrap toggle, Copy timer reset, and clipboard denial handling in CodeBlock', async () => {
    const originalClipboard = navigator.clipboard;
    const writeText = vi.fn().mockResolvedValue(undefined);
    Object.defineProperty(navigator, 'clipboard', {
      configurable: true,
      value: { writeText },
    });

    try {
      const { container } = render(
        <MarkdownMessage content={'```ts\nconst answer = 42;\n```'} />
      );
      expect(screen.getByText('ts')).toBeInTheDocument();

      const pre = container.querySelector('pre')!;
      expect(pre.className).toContain('overflow-x-auto');

      const wrapBtn = screen.getByRole('button', { name: 'Wrap' });
      expect(wrapBtn).toHaveAttribute('aria-pressed', 'false');

      fireEvent.click(wrapBtn);
      expect(wrapBtn).toHaveAttribute('aria-pressed', 'true');
      expect(pre.className).toContain('whitespace-pre-wrap');

      fireEvent.click(wrapBtn);
      expect(wrapBtn).toHaveAttribute('aria-pressed', 'false');
      expect(pre.className).toContain('overflow-x-auto');

      vi.useFakeTimers();
      try {
        await act(async () => {
          fireEvent.click(screen.getByRole('button', { name: /Copy/i }));
          await Promise.resolve();
        });
        expect(writeText).toHaveBeenCalledWith('const answer = 42;');
        expect(screen.getByRole('button', { name: /Copied/i })).toBeInTheDocument();

        act(() => {
          vi.advanceTimersByTime(1800);
        });
        expect(screen.getByRole('button', { name: /Copy/i })).toBeInTheDocument();

        // Clipboard rejection is suppressed cleanly without switching to Copied
        writeText.mockRejectedValueOnce(new Error('Permission denied'));
        await act(async () => {
          fireEvent.click(screen.getByRole('button', { name: /Copy/i }));
          await Promise.resolve();
        });
        expect(screen.getByRole('button', { name: /Copy/i })).toBeInTheDocument();
      } finally {
        vi.useRealTimers();
      }
    } finally {
      Object.defineProperty(navigator, 'clipboard', {
        configurable: true,
        value: originalClipboard,
      });
    }
  });

  it('hides Mermaid source toggle while streaming and copies Mermaid source when rendered', async () => {
    _resetMermaidCacheForTest();
    const originalClipboard = navigator.clipboard;
    const writeText = vi.fn().mockResolvedValue(undefined);
    Object.defineProperty(navigator, 'clipboard', {
      configurable: true,
      value: { writeText },
    });

    try {
      const streamingMd = '```mermaid\nflowchart TD\n  A --> B';
      const { rerender } = render(<MarkdownMessage content={streamingMd} streaming />);
      expect(screen.getByText(/streaming/i)).toBeInTheDocument();
      expect(screen.queryByRole('button', { name: /Source|Diagram/i })).toBeNull();

      const completedMd = '```mermaid\nflowchart TD\n  A --> B\n```';
      rerender(<MarkdownMessage content={completedMd} streaming={false} />);
      await waitFor(() => {
        expect(screen.getByTestId('rendered-mermaid')).toBeInTheDocument();
      });
      expect(screen.getByRole('button', { name: /Source/i })).toBeInTheDocument();

      await act(async () => {
        fireEvent.click(screen.getByRole('button', { name: /Copy/i }));
        await Promise.resolve();
      });
      expect(writeText).toHaveBeenCalledWith('flowchart TD\n  A --> B');
      expect(screen.getByRole('button', { name: /Copied/i })).toBeInTheDocument();
    } finally {
      Object.defineProperty(navigator, 'clipboard', {
        configurable: true,
        value: originalClipboard,
      });
    }
  });
});
