import { useRef, useState } from 'react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import type { GatewayClient } from '../api/client';
import type { SessionSnapshot } from '../api/types';
import { AccessibleDialog } from '../components/ui/AccessibleDialog';
import { ConfirmDialog } from '../components/ConfirmDialog';
import { FolderPickerModal } from '../components/FolderPickerModal';
import { NewSessionModal } from '../components/NewSessionModal';
import { QuickNotesDrawer } from '../components/QuickNotesDrawer';
import { SessionToolsDrawer } from '../components/SessionToolsDrawer';
import { ActionJobEditorModal } from '../components/actions/ActionJobEditorModal';
import { ActionRunDetailModal } from '../components/actions/ActionRunDetailModal';
import { AgentStudioModal } from '../components/studio/AgentStudioModal';
import { BundlesView } from '../components/actions/BundlesView';
import { StatusView } from '../components/StatusView';
import { ChatConsole } from '../components/ChatConsole';

afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
});

function createMockClient(overrides: Partial<GatewayClient> = {}): GatewayClient {
  return {
    listDirectories: vi.fn().mockResolvedValue({
      path: '/home/dev/project',
      parent_path: '/home/dev',
      items: [{ name: 'src', path: '/home/dev/project/src', is_git_repo: false }],
      shortcuts: [],
    }),
    listAgents: vi.fn().mockResolvedValue({ items: [] }),
    listModels: vi.fn().mockResolvedValue({ items: [] }),
    listEcosystemModels: vi.fn().mockResolvedValue({ items: [] }),
    getUsage: vi.fn().mockResolvedValue({ buckets: [] }),
    getCredits: vi.fn().mockResolvedValue({
      remaining_credits: 1000,
      monthly_credits: 2000,
      plan_tier: 'Pro',
    }),
    getLogs: vi.fn().mockResolvedValue({
      file: '/var/log/gateway.log',
      lines: ['2026-12-29 INFO gateway ready'],
      total_matched: 1,
    }),
    listSkills: vi.fn().mockResolvedValue({ items: [] }),
    listRules: vi.fn().mockResolvedValue({ items: [] }),
    listMcpServers: vi.fn().mockResolvedValue({ items: [] }),
    listProjects: vi.fn().mockResolvedValue({ items: [] }),
    listPlugins: vi.fn().mockResolvedValue({ items: [] }),
    listActionJobs: vi.fn().mockResolvedValue({ items: [] }),
    listBundles: vi.fn().mockResolvedValue({ items: [] }),
    getActionRun: vi.fn().mockResolvedValue({
      id: 'run-1',
      job_id: 'job-1',
      job_name: 'Nightly Audit',
      status: 'completed',
      trigger_source: 'manual',
      started_at: new Date().toISOString(),
      duration_ms: 1200,
      tokens_used: 340,
      report_markdown: 'All checks green.',
    }),
    getObservatoryStatus: vi.fn().mockResolvedValue({
      host: { hostname: 'devbox', os: 'linux', cpu_percent: 12, memory_percent: 40 },
      gateway: { uptime_sec: 120, version: '4.1.0' },
      agy: { version: '1.5.15', available: true },
    }),
    getObservatoryUsage: vi.fn().mockResolvedValue({ buckets: [] }),
    getObservatoryCredits: vi.fn().mockResolvedValue({}),
    getObservatoryLogs: vi.fn().mockResolvedValue({
      file: '/var/log/gateway.log',
      lines: ['2026-12-29 INFO gateway ready'],
      total_matched: 1,
    }),
    listExternalSessions: vi.fn().mockResolvedValue({ items: [] }),
    getGitChanges: vi.fn().mockResolvedValue({ branch: 'main', files: [] }),
    listArtifacts: vi.fn().mockResolvedValue({ items: [] }),
    listSubagents: vi.fn().mockResolvedValue({ items: [] }),
    listPermissionRules: vi.fn().mockResolvedValue({ items: [] }),
    listSlashCommands: vi.fn().mockResolvedValue({ items: [] }),
    listWorkspaceFiles: vi.fn().mockResolvedValue({ items: [] }),
    ...overrides,
  } as unknown as GatewayClient;
}

describe('AccessibleDialog primitive & useDialogA11y focus stack', () => {
  it('sets dialog ARIA semantics, focuses first focusable element, traps Tab/Shift+Tab, isolates background, and restores focus on Escape', () => {
    function Harness() {
      const [open, setOpen] = useState(false);
      return (
        <div>
          <button type="button" onClick={() => setOpen(true)}>
            Open Settings
          </button>
          {open && (
            <AccessibleDialog onClose={() => setOpen(false)}>
              {({ titleId }) => (
                <>
                  <h2 id={titleId}>Dialog Title</h2>
                  <button type="button">First Action</button>
                  <button type="button">Last Action</button>
                </>
              )}
            </AccessibleDialog>
          )}
        </div>
      );
    }

    const { container } = render(<Harness />);
    const trigger = screen.getByRole('button', { name: 'Open Settings' });
    trigger.focus();
    fireEvent.click(trigger);

    const dialog = screen.getByRole('dialog', { name: 'Dialog Title' });
    expect(dialog).toHaveAttribute('aria-modal', 'true');
    expect(container).toHaveAttribute('aria-hidden', 'true');
    expect(container).toHaveAttribute('inert');

    const firstBtn = screen.getByRole('button', { name: 'First Action' });
    const lastBtn = screen.getByRole('button', { name: 'Last Action' });

    expect(document.activeElement).toBe(firstBtn);

    // Shift+Tab from first wraps to last
    fireEvent.keyDown(firstBtn, { key: 'Tab', shiftKey: true });
    expect(document.activeElement).toBe(lastBtn);

    // Tab from last wraps to first
    fireEvent.keyDown(lastBtn, { key: 'Tab' });
    expect(document.activeElement).toBe(firstBtn);

    // Escape closes dialog, restores background inert/aria-hidden, and restores focus
    fireEvent.keyDown(dialog, { key: 'Escape' });
    expect(screen.queryByRole('dialog')).toBeNull();
    expect(container).not.toHaveAttribute('aria-hidden');
    expect(container).not.toHaveAttribute('inert');
    expect(document.activeElement).toBe(trigger);
  });

  it('supports initialFocusRef and falls back to dialog container when no focusable children exist', () => {
    function InitialFocusHarness() {
      const inputRef = useRef<HTMLInputElement>(null);
      return (
        <AccessibleDialog onClose={() => {}} initialFocusRef={inputRef}>
          {({ titleId }) => (
            <>
              <h2 id={titleId}>Custom Focus</h2>
              <button type="button">Before Input</button>
              <input ref={inputRef} aria-label="Target Input" />
            </>
          )}
        </AccessibleDialog>
      );
    }

    render(<InitialFocusHarness />);
    expect(document.activeElement).toBe(screen.getByLabelText('Target Input'));
    cleanup();

    render(
      <AccessibleDialog onClose={() => {}} ariaLabel="Empty Dialog">
        <p>No interactive controls</p>
      </AccessibleDialog>
    );
    const emptyDialog = screen.getByRole('dialog', { name: 'Empty Dialog' });
    expect(emptyDialog).toHaveAttribute('tabindex', '-1');
    expect(document.activeElement).toBe(emptyDialog);
  });

  it('handles nested LIFO dialog stack Escape and focus restoration without closing parent', () => {
    function NestedHarness() {
      const [parentOpen, setParentOpen] = useState(false);
      const [childOpen, setChildOpen] = useState(false);

      return (
        <div>
          <button type="button" onClick={() => setParentOpen(true)}>
            Launch Parent
          </button>
          {parentOpen && (
            <AccessibleDialog onClose={() => setParentOpen(false)}>
              {({ titleId }) => (
                <>
                  <h2 id={titleId}>Parent Modal</h2>
                  <button type="button" onClick={() => setChildOpen(true)}>
                    Launch Child
                  </button>
                </>
              )}
            </AccessibleDialog>
          )}
          {childOpen && (
            <AccessibleDialog onClose={() => setChildOpen(false)}>
              {({ titleId }) => (
                <>
                  <h2 id={titleId}>Child Modal</h2>
                  <button type="button">Child Action</button>
                </>
              )}
            </AccessibleDialog>
          )}
        </div>
      );
    }

    render(<NestedHarness />);
    const parentTrigger = screen.getByRole('button', { name: 'Launch Parent' });
    parentTrigger.focus();
    fireEvent.click(parentTrigger);

    const childTrigger = screen.getByRole('button', { name: 'Launch Child' });
    expect(document.activeElement).toBe(childTrigger);
    fireEvent.click(childTrigger);

    const childAction = screen.getByRole('button', { name: 'Child Action' });
    expect(document.activeElement).toBe(childAction);

    // First Escape closes only child and returns focus to childTrigger inside parent
    fireEvent.keyDown(window, { key: 'Escape' });
    expect(screen.queryByText('Child Modal')).toBeNull();
    expect(screen.getByRole('dialog', { name: 'Parent Modal' })).toBeInTheDocument();
    expect(document.activeElement).toBe(childTrigger);

    // Second Escape closes parent and returns focus to parentTrigger
    fireEvent.keyDown(window, { key: 'Escape' });
    expect(screen.queryByRole('dialog')).toBeNull();
    expect(document.activeElement).toBe(parentTrigger);
  });

  it('restores focus safely when the trigger element is removed from the DOM before close', () => {
    function RemovedTriggerHarness() {
      const [showTrigger, setShowTrigger] = useState(true);
      const [open, setOpen] = useState(false);
      return (
        <div>
          {showTrigger && (
            <button
              type="button"
              onClick={() => {
                setOpen(true);
                setShowTrigger(false);
              }}
            >
              Ephemeral Trigger
            </button>
          )}
          {open && (
            <AccessibleDialog onClose={() => setOpen(false)} ariaLabel="Ephemeral Dialog">
              <button type="button" onClick={() => setOpen(false)}>
                Close
              </button>
            </AccessibleDialog>
          )}
        </div>
      );
    }

    render(<RemovedTriggerHarness />);
    const btn = screen.getByRole('button', { name: 'Ephemeral Trigger' });
    btn.focus();
    fireEvent.click(btn);
    expect(() => fireEvent.keyDown(window, { key: 'Escape' })).not.toThrow();
    expect(screen.queryByRole('dialog')).toBeNull();
  });
});

describe('Migrated overlays accessibility & keyboard behavior', () => {
  it('ConfirmDialog exposes alertdialog + aria-describedby for destructive flows and focuses prompt input', () => {
    const onCancel = vi.fn();
    render(
      <ConfirmDialog
        title="Delete Session?"
        message="This permanently removes the transcript."
        destructive
        onConfirm={vi.fn()}
        onCancel={onCancel}
      />
    );

    const alertDialog = screen.getByRole('alertdialog', { name: 'Delete Session?' });
    expect(alertDialog).toHaveAttribute('aria-modal', 'true');
    expect(alertDialog).toHaveAccessibleDescription('This permanently removes the transcript.');

    fireEvent.keyDown(window, { key: 'Escape' });
    expect(onCancel).toHaveBeenCalledTimes(1);
    cleanup();

    render(
      <ConfirmDialog
        title="Rename Session"
        inputDefaultValue="Old Name"
        inputPlaceholder="Enter new name"
        onConfirm={vi.fn()}
        onCancel={vi.fn()}
      />
    );
    const promptDialog = screen.getByRole('dialog', { name: 'Rename Session' });
    expect(promptDialog).toHaveAttribute('aria-modal', 'true');
    expect(document.activeElement).toBe(screen.getByPlaceholderText('Enter new name'));
  });

  it('NewSessionModal + nested FolderPickerModal closes only FolderPickerModal on Escape and restores focus', async () => {
    const client = createMockClient();
    const onClose = vi.fn();

    render(
      <NewSessionModal
        client={client}
        defaultCwd="/home/dev/project"
        defaultConfigOptions={[]}
        recentWorkspaces={[]}
        onClose={onClose}
        onCreated={vi.fn()}
      />
    );

    const parentDialog = screen.getByRole('dialog', { name: 'New Chat Session' });
    expect(parentDialog).toHaveAttribute('aria-modal', 'true');

    const browseBtn = screen.getAllByRole('button', { name: /Browse/i })[0];
    browseBtn.focus();
    fireEvent.click(browseBtn);

    const pickerDialog = await screen.findByRole('dialog', { name: 'Select Workspace Directory' });
    expect(pickerDialog).toHaveAttribute('aria-modal', 'true');

    // Escape closes only FolderPickerModal
    fireEvent.keyDown(window, { key: 'Escape' });
    expect(screen.queryByText('Select Workspace Directory')).toBeNull();
    expect(onClose).not.toHaveBeenCalled();
    expect(document.activeElement).toBe(browseBtn);

    // Second Escape closes NewSessionModal
    fireEvent.keyDown(window, { key: 'Escape' });
    expect(onClose).toHaveBeenCalledTimes(1);
  });

  it('FolderPickerModal, QuickNotesDrawer, and SessionToolsDrawer expose dialog roles and close on Escape', () => {
    const client = createMockClient();

    const onClosePicker = vi.fn();
    render(
      <FolderPickerModal
        client={client}
        initialPath="/home/dev"
        onSelect={vi.fn()}
        onClose={onClosePicker}
      />
    );
    expect(screen.getByRole('dialog', { name: 'Browse Host Directories' })).toHaveAttribute(
      'aria-modal',
      'true'
    );
    fireEvent.keyDown(window, { key: 'Escape' });
    expect(onClosePicker).toHaveBeenCalledTimes(1);
    cleanup();

    const onCloseNotes = vi.fn();
    render(
      <QuickNotesDrawer
        notes={[]}
        onChange={vi.fn()}
        onStartChatFromNote={vi.fn()}
        onClose={onCloseNotes}
      />
    );
    expect(screen.getByRole('dialog', { name: 'Quick Notes & Reminders' })).toHaveAttribute(
      'aria-modal',
      'true'
    );
    fireEvent.keyDown(window, { key: 'Escape' });
    expect(onCloseNotes).toHaveBeenCalledTimes(1);
    cleanup();

    const onCloseTools = vi.fn();
    render(
      <SessionToolsDrawer
        client={client}
        sessionId="sess-1"
        onJumpToTool={vi.fn()}
        onInsertToComposer={vi.fn()}
        onSendPrompt={vi.fn()}
        onClose={onCloseTools}
      />
    );
    expect(screen.getByRole('dialog', { name: 'Session Tools' })).toHaveAttribute(
      'aria-modal',
      'true'
    );
    fireEvent.keyDown(window, { key: 'Escape' });
    expect(onCloseTools).toHaveBeenCalledTimes(1);
  });

  it('ActionJobEditorModal + nested FolderPickerModal, ActionRunDetailModal, and AgentStudioModal support dialog semantics and Escape stack', async () => {
    const client = createMockClient();

    // ActionJobEditorModal + nested FolderPickerModal
    const onCloseJob = vi.fn();
    render(
      <ActionJobEditorModal
        client={client}
        defaultCwd="/home/dev"
        agents={[]}
        onClose={onCloseJob}
        onSaved={vi.fn()}
      />
    );
    expect(screen.getByRole('dialog', { name: 'New Action Job' })).toHaveAttribute(
      'aria-modal',
      'true'
    );
    const browseJobBtn = screen.getByRole('button', { name: /Browse/i });
    browseJobBtn.focus();
    fireEvent.click(browseJobBtn);
    await screen.findByRole('dialog', { name: 'Select Job Workspace' });
    fireEvent.keyDown(window, { key: 'Escape' });
    expect(screen.queryByText('Select Job Workspace')).toBeNull();
    expect(onCloseJob).not.toHaveBeenCalled();
    expect(document.activeElement).toBe(browseJobBtn);
    fireEvent.keyDown(window, { key: 'Escape' });
    expect(onCloseJob).toHaveBeenCalledTimes(1);
    cleanup();

    // ActionRunDetailModal
    const onCloseRun = vi.fn();
    render(
      <ActionRunDetailModal
        client={client}
        runId="run-1"
        onClose={onCloseRun}
        onUpdated={vi.fn()}
        onContinueInChat={vi.fn()}
      />
    );
    await waitFor(() => {
      expect(screen.getByRole('dialog', { name: 'Nightly Audit' })).toHaveAttribute(
        'aria-modal',
        'true'
      );
    });
    fireEvent.keyDown(window, { key: 'Escape' });
    expect(onCloseRun).toHaveBeenCalledTimes(1);
    cleanup();

    // AgentStudioModal
    const onCloseStudio = vi.fn();
    render(
      <AgentStudioModal
        client={client}
        defaultCwd="/home/dev"
        onClose={onCloseStudio}
        onSaved={vi.fn()}
      />
    );
    expect(screen.getByRole('dialog', { name: 'Agent Studio' })).toHaveAttribute(
      'aria-modal',
      'true'
    );
    fireEvent.keyDown(window, { key: 'Escape' });
    expect(onCloseStudio).toHaveBeenCalledTimes(1);
  });

  it('BundlesView PackSetupModal and StatusView Expanded Log Viewer expose dialog semantics and Escape dismissal', async () => {
    const client = createMockClient();

    // BundlesView PackSetupModal
    render(<BundlesView client={client} defaultCwd="/home/dev" />);
    const packBtn = await screen.findByRole('button', { name: /Pack My Setup/i });
    packBtn.focus();
    fireEvent.click(packBtn);
    expect(screen.getByRole('dialog', { name: 'Pack My Setup into Bundle' })).toHaveAttribute(
      'aria-modal',
      'true'
    );
    fireEvent.keyDown(window, { key: 'Escape' });
    expect(screen.queryByRole('dialog')).toBeNull();
    expect(document.activeElement).toBe(packBtn);
    cleanup();

    // StatusView Expanded Log Viewer
    render(<StatusView client={client} hostname="devbox" agyVersion="1.5.15" />);
    const expandBtn = await screen.findByRole('button', { name: /Expand/i });
    expandBtn.focus();
    fireEvent.click(expandBtn);
    const logDialog = screen.getByRole('dialog', { name: /gateway\.log/i });
    expect(logDialog).toHaveAttribute('aria-modal', 'true');
    expect(screen.getByRole('button', { name: 'Close expanded log viewer' })).toBeInTheDocument();
    fireEvent.keyDown(window, { key: 'Escape' });
    expect(screen.queryByRole('dialog')).toBeNull();
    expect(document.activeElement).toBe(expandBtn);
  });

  it('ChatConsole Turn Outline, Fullscreen Composer, and Project Permission Rules expose dialog semantics and Escape dismissal', async () => {
    const client = createMockClient();
    const session: SessionSnapshot = {
      session_id: 'sess-chat-1',
      title: 'Test Session',
      cwd: '/home/dev/project',
      status: 'idle',
      is_live: true,
    };

    render(
      <ChatConsole
        client={client}
        session={session}
        events={[
          {
            seq: 1,
            cursor: 1,
            session_id: 'sess-chat-1',
            type: 'user_message_chunk',
            ts: new Date().toISOString(),
            payload: { text: 'First prompt' },
          },
          {
            seq: 2,
            cursor: 2,
            session_id: 'sess-chat-1',
            type: 'agent_message_chunk',
            ts: new Date().toISOString(),
            payload: { text: 'First answer' },
          },
          {
            seq: 3,
            cursor: 3,
            session_id: 'sess-chat-1',
            type: 'user_message_chunk',
            ts: new Date().toISOString(),
            payload: { text: 'Second prompt' },
          },
        ]}
        streamState="live"
        latestCursor={3}
        onSessionUpdated={vi.fn()}
        onRefreshEvents={vi.fn()}
      />
    );

    // Fullscreen Composer
    const expandComposerBtn = screen.getByRole('button', { name: /Expand fullscreen composer/i });
    expandComposerBtn.focus();
    fireEvent.click(expandComposerBtn);
    const fullscreenDialog = screen.getByRole('dialog', { name: 'Compose message' });
    expect(fullscreenDialog).toHaveAttribute('aria-modal', 'true');
    expect(document.activeElement?.tagName).toBe('TEXTAREA');
    fireEvent.keyDown(window, { key: 'Escape' });
    expect(screen.queryByRole('dialog')).toBeNull();
    expect(document.activeElement).toBe(expandComposerBtn);

    // Turn Outline Modal
    const outlineBtn = screen.getByRole('button', { name: /Open turn outline/i });
    outlineBtn.focus();
    fireEvent.click(outlineBtn);
    const outlineDialog = screen.getByRole('dialog', { name: 'Turn Outline' });
    expect(outlineDialog).toHaveAttribute('aria-modal', 'true');
    fireEvent.keyDown(window, { key: 'Escape' });
    expect(screen.queryByRole('dialog')).toBeNull();
    expect(document.activeElement).toBe(outlineBtn);

    // Project Permission Rules Modal (via header More menu)
    const moreBtn = screen.getByRole('button', { name: /Console actions/i });
    fireEvent.click(moreBtn);
    const rulesMenuItem = screen.getByRole('menuitem', { name: /Project Rules/i });
    fireEvent.click(rulesMenuItem);
    const rulesDialog = await screen.findByRole('dialog', { name: 'Project Permission Rules' });
    expect(rulesDialog).toHaveAttribute('aria-modal', 'true');
    expect(screen.getByRole('button', { name: 'Close permission rules' })).toBeInTheDocument();
    fireEvent.keyDown(window, { key: 'Escape' });
    expect(screen.queryByRole('dialog')).toBeNull();
  });

  it('restores focus to trigger when prompt ConfirmDialog closes (no autoFocus race)', () => {
    function PromptHarness() {
      const [open, setOpen] = useState(false);
      return (
        <div>
          <button type="button" onClick={() => setOpen(true)}>
            Rename Trigger
          </button>
          {open && (
            <ConfirmDialog
              title="Rename Session"
              inputDefaultValue="Old Name"
              inputPlaceholder="Enter new name"
              onConfirm={() => setOpen(false)}
              onCancel={() => setOpen(false)}
            />
          )}
        </div>
      );
    }

    render(<PromptHarness />);
    const trigger = screen.getByRole('button', { name: 'Rename Trigger' });
    trigger.focus();
    fireEvent.click(trigger);

    expect(document.activeElement).toBe(screen.getByPlaceholderText('Enter new name'));
    fireEvent.keyDown(window, { key: 'Escape' });
    expect(screen.queryByRole('dialog')).toBeNull();
    expect(document.activeElement).toBe(trigger);
  });

  it('toggling closeOnEscape does not tear down the dialog stack or steal focus', () => {
    function EscapeToggleHarness() {
      const [open, setOpen] = useState(true);
      const [busy, setBusy] = useState(false);
      return (
        <div>
          <button type="button">Outside Button</button>
          {open && (
            <AccessibleDialog
              onClose={() => setOpen(false)}
              closeOnEscape={!busy}
              ariaLabel="Busy Dialog"
            >
              <button type="button" onClick={() => setBusy((b) => !b)}>
                Toggle Busy
              </button>
              <input aria-label="Dialog Field" />
            </AccessibleDialog>
          )}
        </div>
      );
    }

    render(<EscapeToggleHarness />);
    const field = screen.getByLabelText('Dialog Field');
    field.focus();
    expect(document.activeElement).toBe(field);

    fireEvent.click(screen.getByRole('button', { name: 'Toggle Busy' }));
    field.focus();
    fireEvent.keyDown(window, { key: 'Escape' });
    expect(screen.getByRole('dialog', { name: 'Busy Dialog' })).toBeInTheDocument();
    expect(document.activeElement).toBe(field);

    fireEvent.click(screen.getByRole('button', { name: 'Toggle Busy' }));
    fireEvent.keyDown(window, { key: 'Escape' });
    expect(screen.queryByRole('dialog')).toBeNull();
  });

  it('focuses parent dialog panel when nested dialog closes after its trigger unmounted', () => {
    function NestedRemovedTriggerHarness() {
      const [showChildTrigger, setShowChildTrigger] = useState(true);
      const [childOpen, setChildOpen] = useState(false);
      return (
        <AccessibleDialog onClose={() => {}} ariaLabel="Parent Drawer">
          {showChildTrigger && (
            <button
              type="button"
              onClick={() => {
                setChildOpen(true);
                setShowChildTrigger(false);
              }}
            >
              Discard Row
            </button>
          )}
          {childOpen && (
            <AccessibleDialog onClose={() => setChildOpen(false)} ariaLabel="Confirm Discard">
              <button type="button" onClick={() => setChildOpen(false)}>
                Confirm
              </button>
            </AccessibleDialog>
          )}
        </AccessibleDialog>
      );
    }

    render(<NestedRemovedTriggerHarness />);
    const trigger = screen.getByRole('button', { name: 'Discard Row' });
    trigger.focus();
    fireEvent.click(trigger);
    expect(screen.getByRole('dialog', { name: 'Confirm Discard' })).toBeInTheDocument();

    fireEvent.keyDown(window, { key: 'Escape' });
    expect(screen.queryByRole('dialog', { name: 'Confirm Discard' })).toBeNull();
    expect(document.activeElement).toBe(screen.getByRole('dialog', { name: 'Parent Drawer' }));
  });

  it('dismisses modal and drawer overlays on backdrop click while keeping fullscreen and submitting ConfirmDialog guarded', async () => {
    const client = createMockClient();

    // 1. FolderPickerModal (modal -> closes on backdrop click, ignores panel click)
    const onClosePicker = vi.fn();
    render(
      <FolderPickerModal
        client={client}
        initialPath="/home/dev"
        onSelect={vi.fn()}
        onClose={onClosePicker}
      />
    );
    fireEvent.click(screen.getByRole('dialog', { name: 'Browse Host Directories' }));
    expect(onClosePicker).not.toHaveBeenCalled();
    fireEvent.click(document.querySelector('[data-accessible-dialog-backdrop="modal"]')!);
    expect(onClosePicker).toHaveBeenCalledTimes(1);
    cleanup();

    // 2. NewSessionModal (modal -> closes on backdrop click)
    const onCloseNewSession = vi.fn();
    render(
      <NewSessionModal
        client={client}
        defaultCwd="/home/dev/project"
        defaultConfigOptions={[]}
        recentWorkspaces={[]}
        onClose={onCloseNewSession}
        onCreated={vi.fn()}
      />
    );
    fireEvent.click(document.querySelector('[data-accessible-dialog-backdrop="modal"]')!);
    expect(onCloseNewSession).toHaveBeenCalledTimes(1);
    cleanup();

    // 3. QuickNotesDrawer (drawer -> closes on backdrop click)
    const onCloseNotes = vi.fn();
    render(
      <QuickNotesDrawer
        notes={[]}
        onChange={vi.fn()}
        onStartChatFromNote={vi.fn()}
        onClose={onCloseNotes}
      />
    );
    fireEvent.click(document.querySelector('[data-accessible-dialog-backdrop="drawer"]')!);
    expect(onCloseNotes).toHaveBeenCalledTimes(1);
    cleanup();

    // 4. SessionToolsDrawer (drawer -> closes on backdrop click)
    const onCloseTools = vi.fn();
    render(
      <SessionToolsDrawer
        client={client}
        sessionId="sess-1"
        onJumpToTool={vi.fn()}
        onInsertToComposer={vi.fn()}
        onSendPrompt={vi.fn()}
        onClose={onCloseTools}
      />
    );
    fireEvent.click(document.querySelector('[data-accessible-dialog-backdrop="drawer"]')!);
    expect(onCloseTools).toHaveBeenCalledTimes(1);
    cleanup();

    // 5. Idle ConfirmDialog closes on backdrop click; submitting ConfirmDialog ignores backdrop click
    let resolveConfirm!: () => void;
    const onCancelConfirm = vi.fn();
    render(
      <ConfirmDialog
        title="Delete Session?"
        message="This cannot be undone."
        destructive
        onConfirm={() =>
          new Promise<void>((resolve) => {
            resolveConfirm = resolve;
          })
        }
        onCancel={onCancelConfirm}
      />
    );
    // Start submitting
    fireEvent.click(screen.getByRole('button', { name: 'Confirm' }));
    fireEvent.click(document.querySelector('[data-accessible-dialog-backdrop="modal"]')!);
    expect(onCancelConfirm).not.toHaveBeenCalled();

    // Finish submitting -> idle again -> backdrop click now dismisses
    resolveConfirm();
    await waitFor(() => {
      expect(screen.getByRole('button', { name: 'Confirm' })).not.toBeDisabled();
    });
    fireEvent.click(document.querySelector('[data-accessible-dialog-backdrop="modal"]')!);
    expect(onCancelConfirm).toHaveBeenCalledTimes(1);
    cleanup();

    // 6. ChatConsole: Project Permission Rules & Turn Outline close on backdrop click; Fullscreen Composer ignores it
    const session: SessionSnapshot = {
      session_id: 'sess-backdrop',
      title: 'Backdrop Test',
      cwd: '/home/dev/project',
      status: 'idle',
      is_live: true,
    };
    render(
      <ChatConsole
        client={client}
        session={session}
        events={[
          {
            seq: 1,
            cursor: 1,
            session_id: 'sess-backdrop',
            type: 'user_message_chunk',
            ts: new Date().toISOString(),
            payload: { text: 'First prompt' },
          },
          {
            seq: 2,
            cursor: 2,
            session_id: 'sess-backdrop',
            type: 'agent_message_chunk',
            ts: new Date().toISOString(),
            payload: { text: 'First answer' },
          },
          {
            seq: 3,
            cursor: 3,
            session_id: 'sess-backdrop',
            type: 'user_message_chunk',
            ts: new Date().toISOString(),
            payload: { text: 'Second prompt' },
          },
        ]}
        streamState="live"
        latestCursor={3}
        onSessionUpdated={vi.fn()}
        onRefreshEvents={vi.fn()}
      />
    );

    // Project Permission Rules -> closes on backdrop click
    fireEvent.click(screen.getByRole('button', { name: /Console actions/i }));
    fireEvent.click(screen.getByRole('menuitem', { name: /Project Rules/i }));
    await screen.findByRole('dialog', { name: 'Project Permission Rules' });
    fireEvent.click(document.querySelector('[data-accessible-dialog-backdrop="modal"]')!);
    expect(screen.queryByRole('dialog', { name: 'Project Permission Rules' })).toBeNull();

    // Turn Outline -> closes on backdrop click
    fireEvent.click(screen.getByRole('button', { name: /Open turn outline/i }));
    expect(screen.getByRole('dialog', { name: 'Turn Outline' })).toBeInTheDocument();
    fireEvent.click(document.querySelector('[data-accessible-dialog-backdrop="modal"]')!);
    expect(screen.queryByRole('dialog', { name: 'Turn Outline' })).toBeNull();

    // Fullscreen Composer -> ignores backdrop click
    fireEvent.click(screen.getByRole('button', { name: /Expand fullscreen composer/i }));
    expect(screen.getByRole('dialog', { name: 'Compose message' })).toBeInTheDocument();
    fireEvent.click(document.querySelector('[data-accessible-dialog-backdrop="fullscreen"]')!);
    expect(screen.getByRole('dialog', { name: 'Compose message' })).toBeInTheDocument();
  });
});
