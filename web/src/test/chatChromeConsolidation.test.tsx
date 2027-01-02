import { afterEach, describe, expect, it, vi } from 'vitest';
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import type { GatewayClient } from '../api/client';
import type { GatewayEvent, SessionSnapshot } from '../api/types';
import { ChatConsole } from '../components/ChatConsole';

afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
});

function createMockClient(overrides: Partial<GatewayClient> = {}): GatewayClient {
  return {
    listModels: vi.fn().mockResolvedValue({ items: [] }),
    listAgents: vi.fn().mockResolvedValue({ items: [] }),
    listPermissionRules: vi.fn().mockResolvedValue({ items: [] }),
    listWorkflows: vi.fn().mockResolvedValue({ items: [] }),
    searchFiles: vi.fn().mockResolvedValue({ items: [] }),
    submitPrompt: vi.fn().mockResolvedValue({}),
    cancelTurn: vi.fn().mockResolvedValue({}),
    updateSessionConfig: vi.fn().mockResolvedValue({}),
    resumeSession: vi.fn().mockResolvedValue({}),
    ...overrides,
  } as unknown as GatewayClient;
}

function createSession(overrides: Partial<SessionSnapshot> = {}): SessionSnapshot {
  return {
    session_id: 'sess-chrome-1',
    title: 'Refactor auth middleware',
    cwd: '/workspace/gravity-well',
    status: 'idle',
    is_live: true,
    sandbox: true,
    usage: { used: 64000, size: 200000 },
    config_options: [
      {
        id: 'model',
        name: 'Model',
        category: 'model',
        currentValue: 'gemini-2.5-pro',
        options: [
          { value: 'gemini-2.5-pro', name: 'gemini-2.5-pro' },
          { value: 'gemini-2.5-flash', name: 'gemini-2.5-flash' },
        ],
      },
      {
        id: 'thought_level',
        name: 'Thought Level',
        category: 'thought_level',
        currentValue: 'high',
        options: [
          { value: 'high', name: 'High' },
          { value: 'low', name: 'Low' },
        ],
      },
      {
        id: 'mode',
        name: 'Mode',
        category: 'mode',
        currentValue: 'default',
        options: [
          { value: 'default', name: 'Ask' },
          { value: 'auto', name: 'Auto' },
        ],
      },
    ],
    available_models: [],
    available_commands: [{ name: 'compact', description: 'Compact context' }],
    pending_permissions: [],
    pending_questions: [],
    queued_followups: [],
    updated_at: '2026-12-31T12:00:00Z',
    ...overrides,
  };
}

describe('ChatConsole chrome consolidation', () => {
  it('renders a single 52px header above the timeline in idle chats with anchored settings popover and no duplicates', () => {
    const client = createMockClient();
    const { container } = render(
      <ChatConsole
        client={client}
        session={createSession()}
        events={[
          {
            cursor: 1,
            seq: 1,
            session_id: 'sess-chrome-1',
            type: 'user_message_chunk',
            ts: '2026-12-31T12:00:00Z',
            payload: { text: 'Refactor the auth middleware' },
          },
          {
            cursor: 2,
            seq: 2,
            session_id: 'sess-chrome-1',
            type: 'agent_message_chunk',
            ts: '2026-12-31T12:00:05Z',
            payload: { text: 'Updated authMiddleware.ts cleanly.' },
          },
        ]}
        streamState="live"
        latestCursor={142}
        onSessionUpdated={vi.fn()}
        onRefreshEvents={vi.fn()}
      />
    );

    // No 2px context hairline or 28px telemetry sub-header
    expect(container.querySelector('.h-\\[2px\\]')).toBeNull();
    expect(container.querySelector('.h-7')).toBeNull();
    // No activity strip when idle with no plan steps or delegations
    expect(screen.queryByRole('button', { name: /PLAN ·|agents? active/i })).toBeNull();
    // Stream cursor is not duplicated outside the popover
    expect(screen.queryByText('LIVE #142')).toBeNull();

    // Model + context trigger chip in the single top bar
    const modelChip = screen.getByRole('button', { name: /gemini-2\.5-pro.*32%/i });
    expect(modelChip).toHaveAttribute('aria-expanded', 'false');

    // Open anchored settings popover
    fireEvent.click(modelChip);
    expect(modelChip).toHaveAttribute('aria-expanded', 'true');
    expect(screen.getByText('Context Window')).toBeInTheDocument();
    expect(screen.getByText('Sandbox ON')).toBeInTheDocument();
    expect(screen.getByText('/workspace/gravity-well')).toBeInTheDocument();
    expect(screen.getAllByText('LIVE #142')).toHaveLength(1);
    expect(screen.queryByText(/Cursor #142/)).toBeNull();
    expect(screen.getAllByRole('button', { name: /\/compact/i })).toHaveLength(1);
    expect(screen.getByLabelText(/^Model$/i)).toBeInTheDocument();
    expect(screen.getByLabelText(/^Thought Level$/i)).toBeInTheDocument();
    // Duplicate Mode <select> is removed; approval mode is only in the top-bar quick-switcher
    expect(screen.queryByLabelText(/^Mode$/i)).toBeNull();
    expect(screen.getByRole('button', { name: 'Approval mode: Ask' })).toBeInTheDocument();

    // Dismisses on Escape and restores focus to trigger chip
    fireEvent.keyDown(document, { key: 'Escape' });
    expect(modelChip).toHaveAttribute('aria-expanded', 'false');
    expect(screen.queryByText('Context Window')).toBeNull();
    expect(document.activeElement).toBe(modelChip);

    // Re-open and dismiss on outside mousedown
    fireEvent.click(modelChip);
    expect(screen.getByText('Context Window')).toBeInTheDocument();
    fireEvent.mouseDown(document.body);
    expect(screen.queryByText('Context Window')).toBeNull();
  });

  it('combines plan steps and live subagent delegations into one collapsible activity strip', () => {
    const client = createMockClient();
    const events: GatewayEvent[] = [
      {
        cursor: 1,
        seq: 1,
        session_id: 'sess-chrome-1',
        type: 'tool_call',
        ts: '2026-12-31T12:00:00Z',
        payload: {
          tool_call_id: 'tc-plan',
          title: 'update_steps',
          status: 'completed',
          raw_input: {
            steps: [
              { title: 'Inspect middleware', status: 'done' },
              { title: 'Add rotating refresh tokens', status: 'in_progress' },
            ],
          },
        },
      },
      {
        cursor: 2,
        seq: 2,
        session_id: 'sess-chrome-1',
        type: 'tool_call',
        ts: '2026-12-31T12:00:01Z',
        payload: {
          tool_call_id: 'tc-sub-1',
          kind: 'subagent',
          title: 'subagent: auth-reviewer',
          status: 'in_progress',
          raw_input: { name: 'auth-reviewer' },
        },
      },
      {
        cursor: 3,
        seq: 3,
        session_id: 'sess-chrome-1',
        type: 'tool_call',
        ts: '2026-12-31T12:00:02Z',
        payload: {
          tool_call_id: 'tc-sub-2',
          kind: 'subagent',
          title: 'subagent: test-writer',
          status: 'in_progress',
          raw_input: { name: 'test-writer' },
        },
      },
    ];

    render(
      <ChatConsole
        client={client}
        session={createSession({ status: 'running' })}
        events={events}
        streamState="live"
        latestCursor={3}
        onSessionUpdated={vi.fn()}
        onRefreshEvents={vi.fn()}
      />
    );

    const activityToggle = screen.getByRole('button', {
      name: /PLAN · 1\/2 steps · 2 agents active/i,
    });
    expect(activityToggle).toHaveAttribute('aria-expanded', 'false');
    expect(screen.queryByRole('button', { name: 'Board' })).toBeNull();

    // Expanding reveals both plan steps and subagent chips with >=32px/44px classes
    fireEvent.click(activityToggle);
    expect(activityToggle).toHaveAttribute('aria-expanded', 'true');
    expect(screen.getByText('Inspect middleware')).toBeInTheDocument();
    expect(screen.getByText('Add rotating refresh tokens')).toBeInTheDocument();

    const boardBtn = screen.getByRole('button', { name: 'Board' });
    const agentChip = screen.getByRole('button', { name: 'auth-reviewer' });
    expect(boardBtn.className).toContain('min-h-8');
    expect(boardBtn.className).toContain('pointer-coarse:min-h-11');
    expect(agentChip.className).toContain('min-h-8');
    expect(agentChip.className).toContain('pointer-coarse:min-h-11');
  });

  it('shows at most one priority-ranked banner above the composer (error > stall > context > archived)', async () => {
    const client = createMockClient({
      cancelTurn: vi.fn().mockRejectedValue(new Error('Cancel failed')),
    });
    const stalledEvents: GatewayEvent[] = [
      {
        cursor: 1,
        seq: 1,
        session_id: 'sess-chrome-1',
        type: 'user_message_chunk',
        ts: '2026-12-31T12:00:00Z',
        payload: { text: 'Run tests' },
      },
      {
        cursor: 2,
        seq: 2,
        session_id: 'sess-chrome-1',
        type: 'turn_stalled',
        ts: '2026-12-31T12:02:00Z',
        payload: { message: 'Turn stalled waiting for worker', idle_seconds: 120 },
      },
    ];

    // Both stall alert AND 92% critical context warning active while running
    const { container, rerender } = render(
      <ChatConsole
        client={client}
        session={createSession({
          status: 'running',
          usage: { used: 184000, size: 200000 },
        })}
        events={stalledEvents}
        streamState="live"
        latestCursor={2}
        onSessionUpdated={vi.fn()}
        onRefreshEvents={vi.fn()}
      />
    );

    // Only stall banner renders (higher priority than context warning)
    expect(container.querySelectorAll('[data-priority-banner]')).toHaveLength(1);
    expect(container.querySelector('[data-priority-banner="stall"]')).not.toBeNull();
    expect(screen.queryByText(/Context nearly full/i)).toBeNull();

    // Triggering an error (failed Stop) elevates error banner above stall
    fireEvent.click(screen.getByRole('button', { name: 'Stop response' }));
    await waitFor(() => {
      expect(container.querySelector('[data-priority-banner="error"]')).not.toBeNull();
    });
    expect(container.querySelectorAll('[data-priority-banner]')).toHaveLength(1);

    // Dismiss error -> stall banner returns
    fireEvent.click(screen.getByRole('button', { name: 'Dismiss error banner' }));
    expect(container.querySelector('[data-priority-banner="stall"]')).not.toBeNull();

    // Dismiss stall -> context warning appears (once idle, since evaluateContextRescue shows when idle)
    fireEvent.click(screen.getByRole('button', { name: 'Dismiss stall alert' }));
    rerender(
      <ChatConsole
        client={client}
        session={createSession({
          status: 'idle',
          is_live: false,
          usage: { used: 184000, size: 200000 },
        })}
        events={stalledEvents}
        streamState="live"
        latestCursor={2}
        onSessionUpdated={vi.fn()}
        onRefreshEvents={vi.fn()}
      />
    );

    // Context warning takes precedence over archived notice
    expect(container.querySelectorAll('[data-priority-banner]')).toHaveLength(1);
    expect(container.querySelector('[data-priority-banner="context"]')).not.toBeNull();
    expect(screen.queryByText(/ARCHIVED SESSION/i)).toBeNull();

    // Dismiss context warning -> archived notice appears
    fireEvent.click(screen.getByRole('button', { name: 'Dismiss context warning' }));
    expect(container.querySelectorAll('[data-priority-banner]')).toHaveLength(1);
    expect(container.querySelector('[data-priority-banner="archived"]')).not.toBeNull();
  });

  it('applies 32px desktop and 44px touch target classes to Quote, Copy, suggestion chips, and banner actions', () => {
    const client = createMockClient();
    render(
      <ChatConsole
        client={client}
        session={createSession({
          status: 'idle',
          usage: { used: 170000, size: 200000 },
        })}
        events={[
          {
            cursor: 1,
            seq: 1,
            session_id: 'sess-chrome-1',
            type: 'user_message_chunk',
            ts: '2026-12-31T12:00:00Z',
            payload: { text: 'Please update auth' },
          },
          {
            cursor: 2,
            seq: 2,
            session_id: 'sess-chrome-1',
            type: 'agent_message_chunk',
            ts: '2026-12-31T12:00:05Z',
            payload: { text: 'Done updating authMiddleware.ts.' },
          },
        ]}
        streamState="live"
        latestCursor={2}
        onSessionUpdated={vi.fn()}
        onRefreshEvents={vi.fn()}
      />
    );

    const copyBtn = screen.getByRole('button', { name: 'Copy' });
    const quoteBtns = screen.getAllByRole('button', { name: 'Quote' });
    const compactBannerBtn = screen.getByRole('button', { name: '/compact' });

    for (const btn of [copyBtn, ...quoteBtns, compactBannerBtn]) {
      expect(btn.className).toContain('min-h-8');
      expect(btn.className).toContain('pointer-coarse:min-h-11');
    }

    // Open settings popover and verify /compact context button
    fireEvent.click(screen.getByRole('button', { name: /gemini-2\.5-pro/i }));
    const compactPopoverBtn = screen.getByRole('button', { name: '/compact context' });
    expect(compactPopoverBtn.className).toContain('min-h-8');
    expect(compactPopoverBtn.className).toContain('pointer-coarse:min-h-11');
  });

  it('supports keyboard navigation, Tab/Escape dismissal, and focus restoration on the Approval mode header menu', async () => {
    const updateSessionConfig = vi.fn().mockResolvedValue({});
    const client = createMockClient({ updateSessionConfig });

    render(
      <ChatConsole
        client={client}
        session={createSession()}
        events={[]}
        streamState="live"
        latestCursor={0}
        onSessionUpdated={vi.fn()}
        onRefreshEvents={vi.fn()}
      />
    );

    const modeTrigger = screen.getByRole('button', { name: 'Approval mode: Ask' });
    expect(modeTrigger).toHaveAttribute('aria-haspopup', 'menu');
    expect(modeTrigger).toHaveAttribute('aria-expanded', 'false');

    // Open with ArrowDown -> focuses first menuitemradio
    fireEvent.keyDown(modeTrigger, { key: 'ArrowDown' });
    expect(modeTrigger).toHaveAttribute('aria-expanded', 'true');
    const menu = screen.getByRole('menu', { name: 'Approval modes' });
    expect(modeTrigger).toHaveAttribute('aria-controls', menu.id);

    const askItem = screen.getByRole('menuitemradio', { name: /Ask/i });
    const autoItem = screen.getByRole('menuitemradio', { name: /Auto/i });
    expect(askItem).toHaveAttribute('aria-checked', 'true');
    expect(autoItem).toHaveAttribute('aria-checked', 'false');
    expect(document.activeElement).toBe(askItem);

    // ArrowDown, ArrowUp, End, Home navigation
    fireEvent.keyDown(askItem, { key: 'ArrowDown' });
    expect(document.activeElement).toBe(autoItem);
    fireEvent.keyDown(autoItem, { key: 'ArrowUp' });
    expect(document.activeElement).toBe(askItem);
    fireEvent.keyDown(askItem, { key: 'End' });
    expect(document.activeElement).toBe(autoItem);
    fireEvent.keyDown(autoItem, { key: 'Home' });
    expect(document.activeElement).toBe(askItem);

    // Escape closes menu and restores focus to trigger
    fireEvent.keyDown(askItem, { key: 'Escape' });
    expect(screen.queryByRole('menu', { name: 'Approval modes' })).toBeNull();
    expect(modeTrigger).toHaveAttribute('aria-expanded', 'false');
    expect(document.activeElement).toBe(modeTrigger);

    // Open again and Tab closes menu
    fireEvent.keyDown(modeTrigger, { key: 'ArrowDown' });
    const askAgain = screen.getByRole('menuitemradio', { name: /Ask/i });
    fireEvent.keyDown(askAgain, { key: 'Tab' });
    expect(screen.queryByRole('menu', { name: 'Approval modes' })).toBeNull();
    expect(modeTrigger).toHaveAttribute('aria-expanded', 'false');

    // Open via click and select Auto -> updates config, closes menu, and restores focus to trigger
    fireEvent.click(modeTrigger);
    const autoToSelect = screen.getByRole('menuitemradio', { name: /Auto/i });
    fireEvent.click(autoToSelect);
    expect(screen.queryByRole('menu', { name: 'Approval modes' })).toBeNull();
    expect(document.activeElement).toBe(modeTrigger);
    await waitFor(() => {
      expect(updateSessionConfig).toHaveBeenCalledWith('sess-chrome-1', { mode: 'auto' });
    });
  });

  it('supports keyboard navigation, Tab/Escape dismissal, and focus restoration on the Console actions header menu', () => {
    const client = createMockClient();
    const onTogglePin = vi.fn();
    const onToggleArchive = vi.fn();
    const onCloseSession = vi.fn();
    const onDeletePermanent = vi.fn();

    render(
      <ChatConsole
        client={client}
        session={createSession()}
        events={[]}
        streamState="live"
        latestCursor={0}
        onSessionUpdated={vi.fn()}
        onRefreshEvents={vi.fn()}
        onTogglePin={onTogglePin}
        onToggleArchive={onToggleArchive}
        onCloseSession={onCloseSession}
        onDeletePermanent={onDeletePermanent}
      />
    );

    const actionsTrigger = screen.getByRole('button', { name: 'Console actions' });
    expect(actionsTrigger).toHaveAttribute('aria-haspopup', 'menu');
    expect(actionsTrigger).toHaveAttribute('aria-expanded', 'false');

    // Open with ArrowDown -> focuses first menuitem (Rename)
    fireEvent.keyDown(actionsTrigger, { key: 'ArrowDown' });
    expect(actionsTrigger).toHaveAttribute('aria-expanded', 'true');
    const menu = screen.getByRole('menu', { name: 'Chat options' });
    expect(actionsTrigger).toHaveAttribute('aria-controls', menu.id);

    // Decorative section labels and separators are present
    expect(screen.getByText('Chat')).toHaveAttribute('aria-hidden', 'true');
    expect(screen.getByText('Workspace')).toHaveAttribute('aria-hidden', 'true');
    expect(screen.getAllByRole('separator')).toHaveLength(2);

    const renameItem = screen.getByRole('menuitem', { name: 'Rename' });
    const pinItem = screen.getByRole('menuitem', { name: 'Pin' });
    const deleteItem = screen.getByRole('menuitem', { name: 'Delete Chat' });
    expect(document.activeElement).toBe(renameItem);

    // ArrowDown, ArrowUp, End, Home skip decorative headings and separators
    fireEvent.keyDown(renameItem, { key: 'ArrowDown' });
    expect(document.activeElement).toBe(pinItem);
    fireEvent.keyDown(pinItem, { key: 'ArrowUp' });
    expect(document.activeElement).toBe(renameItem);
    fireEvent.keyDown(renameItem, { key: 'End' });
    expect(document.activeElement).toBe(deleteItem);
    fireEvent.keyDown(deleteItem, { key: 'Home' });
    expect(document.activeElement).toBe(renameItem);

    // Escape closes menu and restores focus to trigger
    fireEvent.keyDown(renameItem, { key: 'Escape' });
    expect(screen.queryByRole('menu', { name: 'Chat options' })).toBeNull();
    expect(actionsTrigger).toHaveAttribute('aria-expanded', 'false');
    expect(document.activeElement).toBe(actionsTrigger);

    // Open again and Tab closes menu
    fireEvent.keyDown(actionsTrigger, { key: 'ArrowDown' });
    fireEvent.keyDown(screen.getByRole('menuitem', { name: 'Rename' }), { key: 'Tab' });
    expect(screen.queryByRole('menu', { name: 'Chat options' })).toBeNull();

    // Selecting a non-dialog action invokes callback, closes menu, and restores focus to trigger
    fireEvent.click(actionsTrigger);
    fireEvent.click(screen.getByRole('menuitem', { name: 'Pin' }));
    expect(onTogglePin).toHaveBeenCalledTimes(1);
    expect(screen.queryByRole('menu', { name: 'Chat options' })).toBeNull();
    expect(document.activeElement).toBe(actionsTrigger);
  });
});
