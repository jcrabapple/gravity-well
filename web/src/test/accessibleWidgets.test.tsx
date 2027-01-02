import { useState } from 'react';
import { describe, expect, it, vi } from 'vitest';
import { fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import type { GatewayClient } from '../api/client';
import type { GatewayEvent, SessionListItem, SessionSnapshot } from '../api/types';
import { TabBar, getTabId, getTabPanelId } from '../components/ui/TabBar';
import { ProgressBar } from '../components/ui/ProgressBar';
import { ActionMenu } from '../components/ui/ActionMenu';
import { ActionRunDetailModal } from '../components/actions/ActionRunDetailModal';
import { SessionToolsDrawer } from '../components/SessionToolsDrawer';
import { SessionsPanel } from '../components/SessionsPanel';
import { DockedApprovals } from '../components/DockedApprovals';
import { StatusView } from '../components/StatusView';
import { AgentStudioModal } from '../components/studio/AgentStudioModal';
import { ChatConsole } from '../components/ChatConsole';

function TabBarHarness() {
  const [active, setActive] = useState<'one' | 'two' | 'three' | 'four'>('one');
  return (
    <div>
      <TabBar
        idPrefix="demo"
        ariaLabel="Demo tabs"
        activeId={active}
        onChange={setActive}
        items={[
          { id: 'one', label: 'One' },
          { id: 'two', label: 'Two', disabled: true },
          { id: 'three', label: 'Three' },
          { id: 'four', label: 'Four' },
        ]}
      />
      <div
        role="tabpanel"
        id={getTabPanelId('demo', active)}
        aria-labelledby={getTabId('demo', active)}
      >
        Panel {active}
      </div>
    </div>
  );
}

describe('TabBar primitive', () => {
  it('exposes tablist/tab/tabpanel semantics and roving tabIndex, skipping disabled tabs on arrow/Home/End keys', () => {
    render(<TabBarHarness />);

    const tablist = screen.getByRole('tablist', { name: 'Demo tabs' });
    expect(tablist).toBeInTheDocument();

    const tabOne = screen.getByRole('tab', { name: 'One' });
    const tabTwo = screen.getByRole('tab', { name: 'Two' });
    const tabThree = screen.getByRole('tab', { name: 'Three' });
    const tabFour = screen.getByRole('tab', { name: 'Four' });

    expect(tabOne).toHaveAttribute('aria-selected', 'true');
    expect(tabOne).toHaveAttribute('tabindex', '0');
    expect(tabTwo).toBeDisabled();
    expect(tabThree).toHaveAttribute('aria-selected', 'false');
    expect(tabThree).toHaveAttribute('tabindex', '-1');

    const panel = screen.getByRole('tabpanel', { name: 'One' });
    expect(panel).toHaveAttribute('id', tabOne.getAttribute('aria-controls'));

    tabOne.focus();
    // ArrowRight skips disabled tabTwo and lands on tabThree
    fireEvent.keyDown(tabOne, { key: 'ArrowRight' });
    expect(tabThree).toHaveAttribute('aria-selected', 'true');
    expect(document.activeElement).toBe(tabThree);

    // End jumps to last enabled tab (tabFour)
    fireEvent.keyDown(tabThree, { key: 'End' });
    expect(tabFour).toHaveAttribute('aria-selected', 'true');
    expect(document.activeElement).toBe(tabFour);

    // ArrowRight wraps around to tabOne
    fireEvent.keyDown(tabFour, { key: 'ArrowRight' });
    expect(tabOne).toHaveAttribute('aria-selected', 'true');
    expect(document.activeElement).toBe(tabOne);

    // ArrowLeft wraps backward to tabFour
    fireEvent.keyDown(tabOne, { key: 'ArrowLeft' });
    expect(tabFour).toHaveAttribute('aria-selected', 'true');
    expect(document.activeElement).toBe(tabFour);

    // Home jumps to first enabled tab (tabOne)
    fireEvent.keyDown(tabFour, { key: 'Home' });
    expect(tabOne).toHaveAttribute('aria-selected', 'true');
    expect(document.activeElement).toBe(tabOne);
  });
});

describe('ProgressBar primitive', () => {
  it('renders role="progressbar" with clamped numeric ARIA value attributes and label', () => {
    render(
      <ProgressBar
        value={142}
        min={0}
        max={100}
        label="Context usage"
        valueText="100% used"
      />
    );
    const bar = screen.getByRole('progressbar', { name: 'Context usage' });
    expect(bar).toHaveAttribute('aria-valuenow', '100');
    expect(bar).toHaveAttribute('aria-valuemin', '0');
    expect(bar).toHaveAttribute('aria-valuemax', '100');
    expect(bar).toHaveAttribute('aria-valuetext', '100% used');
  });
});

describe('ActionMenu primitive', () => {
  it('supports keyboard open, ArrowDown/ArrowUp/Home/End navigation, Escape focus restoration, and outside pointerdown', () => {
    const onRename = vi.fn();
    const onDelete = vi.fn();

    render(
      <div>
        <button type="button">Outside target</button>
        <ActionMenu
          menuLabel="Item actions"
          renderTrigger={(props) => (
            <button type="button" {...props}>
              Open menu
            </button>
          )}
          items={[
            { id: 'rename', label: 'Rename', onSelect: onRename },
            { id: 'disabled', label: 'Disabled', disabled: true, onSelect: vi.fn() },
            { id: 'delete', label: 'Delete', onSelect: onDelete },
          ]}
        />
      </div>
    );

    const trigger = screen.getByRole('button', { name: 'Open menu' });
    expect(trigger).toHaveAttribute('aria-haspopup', 'menu');
    expect(trigger).toHaveAttribute('aria-expanded', 'false');

    // Open with ArrowDown -> focuses first enabled menuitem
    fireEvent.keyDown(trigger, { key: 'ArrowDown' });
    expect(trigger).toHaveAttribute('aria-expanded', 'true');
    const menu = screen.getByRole('menu', { name: 'Item actions' });
    expect(trigger).toHaveAttribute('aria-controls', menu.id);

    const renameItem = screen.getByRole('menuitem', { name: 'Rename' });
    const deleteItem = screen.getByRole('menuitem', { name: 'Delete' });
    expect(document.activeElement).toBe(renameItem);

    // ArrowDown skips disabled item and moves to Delete
    fireEvent.keyDown(renameItem, { key: 'ArrowDown' });
    expect(document.activeElement).toBe(deleteItem);

    // Home returns to Rename, End moves to Delete
    fireEvent.keyDown(deleteItem, { key: 'Home' });
    expect(document.activeElement).toBe(renameItem);
    fireEvent.keyDown(renameItem, { key: 'End' });
    expect(document.activeElement).toBe(deleteItem);

    // Escape closes menu and restores focus to trigger
    fireEvent.keyDown(deleteItem, { key: 'Escape' });
    expect(screen.queryByRole('menu')).not.toBeInTheDocument();
    expect(trigger).toHaveAttribute('aria-expanded', 'false');
    expect(document.activeElement).toBe(trigger);

    // Open via click, mouse leave does NOT close it, outside pointerdown closes it
    fireEvent.click(trigger);
    const reopenedMenu = screen.getByRole('menu', { name: 'Item actions' });
    fireEvent.mouseLeave(reopenedMenu);
    expect(screen.getByRole('menu', { name: 'Item actions' })).toBeInTheDocument();

    fireEvent.pointerDown(screen.getByRole('button', { name: 'Outside target' }));
    expect(screen.queryByRole('menu')).not.toBeInTheDocument();
  });

  it('does not reset focus to first item on parent re-render and restores focus to trigger on item select', () => {
    const onRename = vi.fn();
    const onDelete = vi.fn();

    function ReRenderHarness({ tick }: { tick: number }) {
      // Fresh items array on every render mimics SessionsPanel live updates
      const items = [
        { id: 'rename', label: `Rename (${tick})`, onSelect: onRename },
        { id: 'delete', label: 'Delete', onSelect: onDelete },
      ];
      return (
        <ActionMenu
          menuLabel="Live actions"
          items={items}
          renderTrigger={(props) => (
            <button type="button" {...props}>
              Open live menu
            </button>
          )}
        />
      );
    }

    const { rerender } = render(<ReRenderHarness tick={1} />);
    const trigger = screen.getByRole('button', { name: 'Open live menu' });
    fireEvent.keyDown(trigger, { key: 'ArrowDown' });
    const renameItem = screen.getByRole('menuitem', { name: 'Rename (1)' });
    const deleteItem = screen.getByRole('menuitem', { name: 'Delete' });
    expect(document.activeElement).toBe(renameItem);

    fireEvent.keyDown(renameItem, { key: 'ArrowDown' });
    expect(document.activeElement).toBe(deleteItem);

    // Re-render with brand-new items array while open -> focus stays on Delete
    rerender(<ReRenderHarness tick={2} />);
    expect(document.activeElement).toBe(deleteItem);

    // Selecting an item closes menu, restores focus to trigger, and calls onSelect
    fireEvent.click(deleteItem);
    expect(screen.queryByRole('menu')).not.toBeInTheDocument();
    expect(document.activeElement).toBe(trigger);
    expect(onDelete).toHaveBeenCalledTimes(1);
  });
});

describe('Integrated ARIA states across views', () => {
  it('SessionsPanel exposes group/pressed filters, expanded disclosures, and keyboard-accessible overflow menu', () => {
    const onRename = vi.fn();
    const session: SessionListItem = {
      session_id: 'sess-1',
      title: 'Fix a11y',
      cwd: '/tmp/repo',
      status: 'idle',
      is_live: true,
      pinned: false,
      archived: false,
      updated_at: new Date().toISOString(),
    };

    render(
      <SessionsPanel
        sessions={[session]}
        loading={false}
        scope="all"
        searchQuery=""
        selectedCwd=""
        selectedSessionId={null}
        externalSessions={[
          {
            session_id: 'ext-1',
            title: 'Host CLI',
            cwd: '/tmp/repo',
            supervised: true,
          },
        ]}
        availableWorkspaces={['/tmp/repo']}
        quickNotes={[
          { id: 'n1', text: 'Check WCAG', createdAt: new Date().toISOString(), remindAt: null },
        ]}
        onScopeChange={() => {}}
        onSearchChange={() => {}}
        onCwdChange={() => {}}
        onSelectSession={() => {}}
        onNewSession={() => {}}
        onRefresh={() => {}}
        onRenameSession={onRename}
        onTogglePin={() => {}}
        onToggleArchive={() => {}}
        onCloseSession={() => {}}
      />
    );

    const scopeGroup = screen.getByRole('group', { name: 'Session scope' });
    expect(scopeGroup).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'all' })).toHaveAttribute('aria-pressed', 'true');
    expect(screen.getByRole('button', { name: 'live' })).toHaveAttribute('aria-pressed', 'false');

    const wsGroup = screen.getByRole('group', { name: 'Filter by workspace' });
    expect(wsGroup).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'All Workspaces' })).toHaveAttribute('aria-pressed', 'true');

    const notesBtn = screen.getByRole('button', { name: /1 QUICK NOTE/i });
    expect(notesBtn).toHaveAttribute('aria-expanded', 'false');
    fireEvent.click(notesBtn);
    expect(notesBtn).toHaveAttribute('aria-expanded', 'true');
    const notesPanelId = notesBtn.getAttribute('aria-controls');
    expect(notesPanelId).toBeTruthy();
    expect(document.getElementById(notesPanelId!)).toBeInTheDocument();

    const radarBtn = screen.getByRole('button', { name: /EXTERNAL RADAR/i });
    expect(radarBtn).toHaveAttribute('aria-expanded', 'false');
    fireEvent.click(radarBtn);
    expect(radarBtn).toHaveAttribute('aria-expanded', 'true');

    const menuTrigger = screen.getByRole('button', { name: 'Session actions for Fix a11y' });
    expect(menuTrigger).toHaveAttribute('aria-haspopup', 'menu');
    expect(menuTrigger).toHaveAttribute('aria-expanded', 'false');
    fireEvent.click(menuTrigger);
    const menu = screen.getByRole('menu', { name: 'Session actions for Fix a11y' });
    fireEvent.mouseLeave(menu);
    expect(screen.getByRole('menu', { name: 'Session actions for Fix a11y' })).toBeInTheDocument();
    fireEvent.click(screen.getByRole('menuitem', { name: 'Rename' }));
    expect(onRename).toHaveBeenCalledWith(session);
  });

  it('ActionRunDetailModal and SessionToolsDrawer expose TabBar and linked tabpanel roles', async () => {
    const runClient = {
      getActionRun: vi.fn().mockResolvedValue({
        run_id: 'run-1',
        job_id: 'job-1',
        job_name: 'Nightly Check',
        status: 'completed',
        summary: 'All clear',
        report_markdown: '# Report',
        diff_vs_previous: null,
        is_starred: false,
        is_read: true,
        is_archived: false,
        created_at: new Date().toISOString(),
      }),
    } as unknown as GatewayClient;

    render(
      <ActionRunDetailModal
        client={runClient}
        runId="run-1"
        onClose={() => {}}
        onUpdated={() => {}}
        onContinueInChat={() => {}}
      />
    );

    const reportTab = await screen.findByRole('tab', { name: 'Report' });
    const diffTab = screen.getByRole('tab', { name: /Diff vs Prev/i });
    expect(reportTab).toHaveAttribute('aria-selected', 'true');
    expect(diffTab).toBeDisabled();
    expect(screen.getByRole('tabpanel', { name: 'Report' })).toBeInTheDocument();

    const toolsClient = {
      getGitChanges: vi.fn().mockResolvedValue({ is_git_repo: true, branch: 'main', files: [] }),
      searchWorkspaceCode: vi.fn().mockResolvedValue({ items: [], matches: [] }),
      listSubagents: vi.fn().mockResolvedValue({ items: [] }),
      listArtifacts: vi.fn().mockResolvedValue({ items: [] }),
    } as unknown as GatewayClient;

    render(
      <SessionToolsDrawer
        client={toolsClient}
        sessionId="sess-1"
        initialTab="git"
        onClose={() => {}}
      />
    );

    const gitTab = screen.getByRole('tab', { name: 'Git' });
    const searchTab = screen.getByRole('tab', { name: 'Search' });
    expect(gitTab).toHaveAttribute('aria-selected', 'true');
    fireEvent.keyDown(gitTab, { key: 'ArrowRight' });
    expect(searchTab).toHaveAttribute('aria-selected', 'true');
    expect(screen.getByRole('tabpanel', { name: 'Search' })).toBeInTheDocument();
  });

  it('DockedApprovals, StatusView, and AgentStudioModal expose pressed, progressbar, and aria-current="step"', async () => {
    render(
      <DockedApprovals
        permissions={[]}
        questions={[
          {
            request_id: 'q1',
            message: 'Pick options',
            requested_schema: {
              type: 'object',
              properties: {
                color: { type: 'string', title: 'Color', enum: ['cyan', 'amber'] },
                tags: {
                  type: 'array',
                  title: 'Tags',
                  items: { type: 'string', enum: ['a', 'b'] },
                },
              },
            },
          },
        ]}
        onResolvePermission={async () => {}}
        onResolveQuestion={async () => {}}
      />
    );

    const cyanBtn = screen.getByRole('button', { name: 'cyan' });
    expect(cyanBtn).toHaveAttribute('aria-pressed', 'false');
    fireEvent.click(cyanBtn);
    expect(cyanBtn).toHaveAttribute('aria-pressed', 'true');

    const statusClient = {
      getUsage: vi.fn().mockResolvedValue({
        groups: [
          {
            id: 'g1',
            label: 'Flash',
            buckets: [{ id: 'b1', name: '5h Window', remaining_percent: 62.5, remaining_fraction: 0.625 }],
          },
        ],
      }),
      getCredits: vi.fn().mockResolvedValue(null),
      getObservatoryStatus: vi.fn().mockResolvedValue(null),
      getObservatoryLogs: vi.fn().mockResolvedValue({ lines: [], file: 'cli.log' }),
    } as unknown as GatewayClient;

    render(<StatusView client={statusClient} hostname="devbox" agyVersion="1.0.0" />);
    const quotaBar = await screen.findByRole('progressbar', { name: '5h Window quota remaining' });
    expect(quotaBar).toHaveAttribute('aria-valuenow', '63');
    expect(quotaBar).toHaveAttribute('aria-valuemin', '0');
    expect(quotaBar).toHaveAttribute('aria-valuemax', '100');
    expect(screen.getByRole('button', { name: 'CLI Log' })).toHaveAttribute('aria-pressed', 'true');
    expect(screen.getByRole('button', { name: 'Crashes' })).toHaveAttribute('aria-pressed', 'false');

    const studioClient = {
      listSkills: vi.fn().mockResolvedValue({ items: [] }),
      listRules: vi.fn().mockResolvedValue({ items: [] }),
      listMcpServers: vi.fn().mockResolvedValue({ items: [] }),
      listProjects: vi.fn().mockResolvedValue({ items: [] }),
      listModels: vi.fn().mockResolvedValue({ items: [] }),
    } as unknown as GatewayClient;

    render(
      <AgentStudioModal
        client={studioClient}
        defaultCwd="/tmp"
        onClose={() => {}}
        onSaved={() => {}}
      />
    );

    const step1 = screen.getByRole('button', { name: '1. Identity' });
    const step2 = screen.getByRole('button', { name: '2. Instructions' });
    expect(step1).toHaveAttribute('aria-current', 'step');
    expect(step2).not.toHaveAttribute('aria-current');
    fireEvent.click(step2);
    expect(step2).toHaveAttribute('aria-current', 'step');
    expect(step1).not.toHaveAttribute('aria-current');
  });

  it('ChatConsole exposes progressbar, disclosure aria-expanded/aria-controls, and keyboard listbox autocomplete', async () => {
    const submitPrompt = vi.fn().mockResolvedValue({});
    const searchFiles = vi.fn().mockResolvedValue({
      items: [{ path: 'src/app.tsx', size_bytes: 512 }],
    });

    const client = {
      submitPrompt,
      searchFiles,
      listAgents: vi.fn().mockResolvedValue({ items: [] }),
      listModels: vi.fn().mockResolvedValue({ items: [] }),
      listPermissionRules: vi.fn().mockResolvedValue({ items: [] }),
      listWorkflows: vi.fn().mockResolvedValue({ items: [] }),
    } as unknown as GatewayClient;

    const session: SessionSnapshot = {
      session_id: 's-chat',
      title: 'Accessible Chat',
      cwd: '/tmp/repo',
      status: 'idle',
      is_live: true,
      pinned: false,
      archived: false,
      sandbox: false,
      updated_at: new Date().toISOString(),
      usage: { used: 4000, size: 10000 },
      available_commands: [
        { name: 'diff', description: 'Show git diff' },
        { name: 'compact', description: 'Compact context' },
      ],
      pending_permissions: [],
      pending_questions: [],
      queued_followups: [],
      config_options: [],
    };

    const events: GatewayEvent[] = [
      {
        cursor: 1,
        seq: 1,
        type: 'agent_thought_chunk',
        session_id: 's-chat',
        ts: new Date().toISOString(),
        payload: { text: 'Analyzing accessibility requirements' },
      },
      {
        cursor: 2,
        seq: 2,
        type: 'tool_call',
        session_id: 's-chat',
        ts: new Date().toISOString(),
        payload: { tool_call_id: 'tc-1', title: 'Read file', status: 'completed', raw_input: { path: 'a.ts' } },
      },
      {
        cursor: 3,
        seq: 3,
        type: 'tool_call',
        session_id: 's-chat',
        ts: new Date().toISOString(),
        payload: {
          tool_call_id: 'tc-2',
          title: 'update_steps',
          status: 'completed',
          raw_input: { steps: [{ title: 'Add ARIA roles', status: 'done' }] },
        },
      },
    ];

    render(
      <ChatConsole
        client={client}
        session={session}
        events={events}
        streamState="live"
        latestCursor={3}
        onSessionUpdated={() => {}}
        onRefreshEvents={() => {}}
        onRenameSession={() => {}}
        onTogglePin={() => {}}
        onToggleArchive={() => {}}
      />
    );

    // Context usage progressbar is consolidated into the anchored settings popover (none while closed)
    expect(screen.queryByRole('progressbar', { name: 'Context window usage' })).toBeNull();

    // Disclosures expose aria-expanded + aria-controls
    const thoughtBtn = screen.getByRole('button', { name: /THINKING/i });
    expect(thoughtBtn).toHaveAttribute('aria-expanded', 'false');
    fireEvent.click(thoughtBtn);
    expect(thoughtBtn).toHaveAttribute('aria-expanded', 'true');
    expect(document.getElementById(thoughtBtn.getAttribute('aria-controls')!)).toBeInTheDocument();

    const toolBtn = screen.getByRole('button', { name: /Read file/i });
    expect(toolBtn).toHaveAttribute('aria-expanded', 'false');
    fireEvent.click(toolBtn);
    expect(toolBtn).toHaveAttribute('aria-expanded', 'true');

    const configBtn = screen.getByRole('button', { name: /Model.*40%/i });
    expect(configBtn).toHaveAttribute('aria-expanded', 'false');
    fireEvent.click(configBtn);
    expect(configBtn).toHaveAttribute('aria-expanded', 'true');
    // Exactly one context window progressbar is rendered inside the settings popover
    const progressBars = screen.getAllByRole('progressbar', { name: 'Context window usage' });
    expect(progressBars).toHaveLength(1);
    expect(progressBars[0]).toHaveAttribute('aria-valuenow', '40');

    const planBtn = screen.getByRole('button', { name: /PLAN · 1\/1 steps/i });
    expect(planBtn).toHaveAttribute('aria-expanded', 'false');
    fireEvent.click(planBtn);
    expect(planBtn).toHaveAttribute('aria-expanded', 'true');

    // Autocomplete listbox with ArrowDown, Enter selection (no submit), Escape dismissal, and normal Enter submit
    const textarea = screen.getByPlaceholderText(/Message Antigravity/i) as HTMLTextAreaElement;
    expect(textarea).not.toHaveAttribute('aria-expanded');
    expect(textarea).not.toHaveAttribute('aria-activedescendant');

    fireEvent.change(textarea, { target: { value: '/', selectionStart: 1 } });
    const listbox = await screen.findByRole('listbox', { name: 'Slash commands' });
    expect(textarea).toHaveAttribute('aria-controls', listbox.id);
    expect(textarea).not.toHaveAttribute('aria-expanded');
    expect(textarea).not.toHaveAttribute('aria-activedescendant');

    const options = within(listbox).getAllByRole('option');
    expect(options.length).toBeGreaterThan(1);
    expect(options[0]).toHaveAttribute('aria-selected', 'true');
    const liveStatus = screen.getByRole('status');
    expect(liveStatus).toHaveTextContent(`1 of ${options.length}`);

    // ArrowDown highlights second option and updates live region announcement
    fireEvent.keyDown(textarea, { key: 'ArrowDown' });
    expect(options[1]).toHaveAttribute('aria-selected', 'true');
    expect(liveStatus).toHaveTextContent(`2 of ${options.length}`);

    // Enter selects highlighted option without submitting message
    fireEvent.keyDown(textarea, { key: 'Enter' });
    expect(submitPrompt).not.toHaveBeenCalled();
    expect(textarea.value).toMatch(/^\/[a-z0-9_-]+ $/i);
    expect(screen.queryByRole('listbox')).not.toBeInTheDocument();

    // Typing '/' again and pressing Escape dismisses popup
    fireEvent.change(textarea, { target: { value: '/', selectionStart: 1 } });
    await screen.findByRole('listbox', { name: 'Slash commands' });
    fireEvent.keyDown(textarea, { key: 'Escape' });
    expect(screen.queryByRole('listbox')).not.toBeInTheDocument();
    expect(submitPrompt).not.toHaveBeenCalled();

    // Typing '@' opens Mentions listbox and Enter selects the file without submitting
    fireEvent.change(textarea, { target: { value: '@app', selectionStart: 4 } });
    const mentionListbox = await screen.findByRole('listbox', { name: 'Mentions' });
    expect(textarea).toHaveAttribute('aria-controls', mentionListbox.id);
    const mentionOption = within(mentionListbox).getByRole('option', { name: /@src\/app\.tsx/i });
    expect(mentionOption).toHaveAttribute('aria-selected', 'true');
    fireEvent.keyDown(textarea, { key: 'Enter' });
    expect(submitPrompt).not.toHaveBeenCalled();
    expect(textarea.value).toBe('@src/app.tsx ');

    // Plain message + Enter still submits prompt
    fireEvent.change(textarea, { target: { value: 'Hello world', selectionStart: 11 } });
    fireEvent.keyDown(textarea, { key: 'Enter' });
    await waitFor(() => expect(submitPrompt).toHaveBeenCalledTimes(1));
  });

  it('preserves typed draft when toggling Slash commands button or selecting a slash command', async () => {
    const submitPrompt = vi.fn().mockResolvedValue({ ok: true });
    const client = {
      submitPrompt,
      searchFiles: vi.fn().mockResolvedValue({ items: [] }),
      listAgents: vi.fn().mockResolvedValue({ items: [] }),
      listModels: vi.fn().mockResolvedValue({ items: [] }),
      listPermissionRules: vi.fn().mockResolvedValue({ items: [] }),
      listWorkflows: vi.fn().mockResolvedValue({ items: [] }),
    } as unknown as GatewayClient;

    const session: SessionSnapshot = {
      session_id: 's-slash-draft',
      title: 'Slash Draft Chat',
      cwd: '/tmp/repo',
      status: 'idle',
      is_live: true,
      pinned: false,
      archived: false,
      sandbox: false,
      updated_at: new Date().toISOString(),
      available_commands: [
        { name: 'diff', description: 'Show git diff' },
        { name: 'compact', description: 'Compact context' },
      ],
      pending_permissions: [],
      pending_questions: [],
      queued_followups: [],
      config_options: [],
    };

    render(
      <ChatConsole
        client={client}
        session={session}
        events={[]}
        streamState="live"
        latestCursor={0}
        onSessionUpdated={() => {}}
        onRefreshEvents={() => {}}
        onRenameSession={() => {}}
        onTogglePin={() => {}}
        onToggleArchive={() => {}}
      />
    );

    const textarea = screen.getByPlaceholderText(/Message Antigravity/i) as HTMLTextAreaElement;
    const slashBtn = screen.getByRole('button', { name: 'Slash commands' });

    // 1. Empty draft: opens slash menu with '/', toggling closes and clears back to ''
    fireEvent.click(slashBtn);
    expect(textarea.value).toBe('/');
    expect(textarea.selectionStart).toBe(1);
    expect(document.activeElement).toBe(textarea);
    await screen.findByRole('listbox', { name: 'Slash commands' });
    expect(slashBtn).toHaveAttribute('aria-pressed', 'true');

    fireEvent.click(slashBtn);
    expect(screen.queryByRole('listbox', { name: 'Slash commands' })).not.toBeInTheDocument();
    expect(slashBtn).toHaveAttribute('aria-pressed', 'false');
    expect(textarea.value).toBe('');

    // 2. Plain draft: prepends '/', sets caret to 1, opens menu; toggling again restores plain draft
    fireEvent.change(textarea, { target: { value: 'Explain this error', selectionStart: 18 } });
    fireEvent.click(slashBtn);
    expect(textarea.value).toBe('/Explain this error');
    expect(textarea.selectionStart).toBe(1);
    expect(document.activeElement).toBe(textarea);
    await screen.findByRole('listbox', { name: 'Slash commands' });

    fireEvent.click(slashBtn);
    expect(screen.queryByRole('listbox', { name: 'Slash commands' })).not.toBeInTheDocument();
    expect(textarea.value).toBe('Explain this error');

    // 3. Selecting a slash command keeps trailing text with a single space and positions caret after the space
    fireEvent.click(slashBtn);
    await screen.findByRole('listbox', { name: 'Slash commands' });
    fireEvent.keyDown(textarea, { key: 'ArrowDown' });
    fireEvent.keyDown(textarea, { key: 'Enter' });
    expect(submitPrompt).not.toHaveBeenCalled();
    expect(textarea.value).toBe('/diff Explain this error');
    expect(textarea.selectionStart).toBe('/diff '.length);
    expect(screen.queryByRole('listbox', { name: 'Slash commands' })).not.toBeInTheDocument();

    // 4. Existing slash draft with closed menu: clicking Slash commands keeps draft unchanged and focuses textarea
    fireEvent.change(textarea, { target: { value: '/btw test', selectionStart: 9 } });
    textarea.blur();
    fireEvent.click(slashBtn);
    expect(textarea.value).toBe('/btw test');
    expect(document.activeElement).toBe(textarea);

    // 5. Partial slash query with open menu: toggling closes menu without stripping '/bt'
    fireEvent.change(textarea, { target: { value: '/bt', selectionStart: 3 } });
    await screen.findByRole('listbox', { name: 'Slash commands' });
    fireEvent.click(slashBtn);
    expect(screen.queryByRole('listbox', { name: 'Slash commands' })).not.toBeInTheDocument();
    expect(textarea.value).toBe('/bt');

    // 6. Selecting a slash command when trailing text already starts with a space avoids double spaces
    fireEvent.change(textarea, { target: { value: '/di Explain this error', selectionStart: 3 } });
    await screen.findByRole('listbox', { name: 'Slash commands' });
    fireEvent.keyDown(textarea, { key: 'Enter' });
    expect(submitPrompt).not.toHaveBeenCalled();
    expect(textarea.value).toBe('/diff Explain this error');
    expect(textarea.selectionStart).toBe('/diff '.length);
    expect(screen.queryByRole('listbox', { name: 'Slash commands' })).not.toBeInTheDocument();
  });
});
