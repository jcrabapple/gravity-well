import { describe, expect, it, vi } from 'vitest';
import { fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import type { GatewayClient } from '../api/client';
import type {
  AgentSummary,
  ConfigOption,
  InfoResponse,
  PendingQuestion,
  SessionSnapshot,
} from '../api/types';
import { FormField } from '../components/ui/FormField';
import { NewSessionModal } from '../components/NewSessionModal';
import { ActionJobEditorModal } from '../components/actions/ActionJobEditorModal';
import { SettingsView } from '../components/settings/SettingsView';
import { BundlesView } from '../components/actions/BundlesView';
import { AgentStudioModal } from '../components/studio/AgentStudioModal';
import { OnboardingScreen } from '../components/OnboardingScreen';
import { SessionToolsDrawer } from '../components/SessionToolsDrawer';
import { ChatConsole } from '../components/ChatConsole';
import { ActionsView } from '../components/actions/ActionsView';
import { StatusView } from '../components/StatusView';
import { FolderPickerModal } from '../components/FolderPickerModal';
import { QuickNotesDrawer } from '../components/QuickNotesDrawer';
import { SessionsPanel } from '../components/SessionsPanel';
import { ConfirmDialog } from '../components/ConfirmDialog';
import { DockedApprovals } from '../components/DockedApprovals';

function createMockClient(overrides: Record<string, unknown> = {}): GatewayClient {
  const base = {
    listAgents: vi.fn().mockResolvedValue({ items: [] }),
    previewCron: vi.fn().mockResolvedValue({ next_runs: ['2026-12-02T07:00:00Z'] }),
    listModels: vi.fn().mockResolvedValue({
      models: [
        { id: 'gemini-2.5-pro', name: 'Gemini 2.5 Pro', label: 'Gemini 2.5 Pro' },
        { id: 'gemini-2.5-flash', name: 'Gemini 2.5 Flash', label: 'Gemini 2.5 Flash' },
      ],
      default_model: 'gemini-2.5-pro',
    }),
    listDirectories: vi.fn().mockResolvedValue({
      current: '/workspace',
      parent: '/',
      directories: [{ name: 'app', path: '/workspace/app' }],
    }),
    createSession: vi.fn().mockResolvedValue({}),
    createActionJob: vi.fn().mockResolvedValue({}),
    updateActionJob: vi.fn().mockResolvedValue({}),
    listActionJobs: vi.fn().mockResolvedValue({ items: [] }),
    listActionRuns: vi.fn().mockResolvedValue({ items: [], runs: [], total: 0 }),
    getActionIssues: vi.fn().mockResolvedValue({ failed_runs: [], stale_jobs: [] }),
    getActionSummary: vi.fn().mockResolvedValue({
      enabled_jobs: 0,
      running_runs: 0,
      awaiting_approval: 0,
      failed_recent: 0,
      attention_count: 0,
    }),
    getCliSettings: vi.fn().mockResolvedValue({
      settings: {
        agentMode: 'default',
        toolPermission: 'ask',
        artifactReviewPolicy: 'auto',
        queuedMessages: 'queue',
        verbosity: 'normal',
        model: 'gemini-2.5-pro',
      },
      model_choices: ['gemini-2.5-pro', 'gemini-2.5-flash'],
    }),
    getSettings: vi.fn().mockResolvedValue({
      default_model: 'gemini-2.5-pro',
      default_thought_level: 'medium',
      default_mode: 'code',
    }),
    patchCliSettings: vi.fn().mockResolvedValue({}),
    patchSettings: vi.fn().mockResolvedValue({}),
    listMcpServers: vi.fn().mockResolvedValue({ items: [] }),
    listPlugins: vi.fn().mockResolvedValue({ items: [] }),
    listSkills: vi.fn().mockResolvedValue({ items: [] }),
    listRules: vi.fn().mockResolvedValue({ items: [] }),
    listProjects: vi.fn().mockResolvedValue({ items: [] }),
    listHooks: vi.fn().mockResolvedValue({ items: [] }),
    listPermissionRules: vi.fn().mockResolvedValue({ items: [] }),
    getUsage: vi.fn().mockResolvedValue({
      available: true,
      five_hour_remaining_pct: 85,
      weekly_remaining_pct: 90,
      models: [],
    }),
    getCredits: vi.fn().mockResolvedValue({ remaining_credits: 1200 }),
    getObservatoryStatus: vi.fn().mockResolvedValue({
      hostname: 'devbox',
      platform: 'linux',
      uptime_seconds: 1200,
      memory_total_mb: 16000,
      memory_used_mb: 4000,
      disk_total_gb: 200,
      disk_used_gb: 50,
      gateway_version: '1.0.0',
      agy_version: '0.5.0',
      active_sessions: 1,
      external_sessions: [],
      remote_control: {
        available: true,
        active: false,
        instance_name: '',
        url: null,
        pid: null,
        error: null,
      },
    }),
    getObservatoryLogs: vi.fn().mockResolvedValue({
      lines: ['2026-12-01 INFO Gateway ready'],
      path: '/var/log/gateway.log',
    }),
    listBundles: vi.fn().mockResolvedValue({
      items: [],
      installed_ids: [],
    }),
    getGitChanges: vi.fn().mockResolvedValue({
      available: true,
      branch: 'main',
      clean: false,
      staged: ['README.md'],
      unstaged: [],
      untracked: [],
      ahead: 0,
      behind: 0,
    }),
    searchWorkspaceCode: vi.fn().mockResolvedValue({ items: [], matches: [], truncated: false }),
    askBtw: vi.fn().mockResolvedValue({ answer: 'ok' }),
    submitPrompt: vi.fn().mockResolvedValue({ status: 'ok' }),
    ...overrides,
  };
  return base as unknown as GatewayClient;
}

const DEFAULT_CONFIG_OPTIONS: ConfigOption[] = [
  {
    id: 'model',
    name: 'Model',
    category: 'model',
    currentValue: 'gemini-2.5-pro',
    options: [
      { value: 'gemini-2.5-pro', name: 'Gemini 2.5 Pro' },
      { value: 'gemini-2.5-flash', name: 'Gemini 2.5 Flash' },
    ],
  },
  {
    id: 'thought_level',
    name: 'Thought Level',
    category: 'thought_level',
    currentValue: 'medium',
    options: [
      { value: 'low', name: 'low' },
      { value: 'medium', name: 'medium' },
      { value: 'high', name: 'high' },
    ],
  },
  {
    id: 'mode',
    name: 'Mode',
    category: 'mode',
    currentValue: 'code',
    options: [
      { value: 'code', name: 'Code' },
      { value: 'plan', name: 'Plan' },
    ],
  },
];

const SAMPLE_AGENT: AgentSummary = {
  name: 'release-helper',
  slug: 'release-helper',
  display_name: 'Release Helper',
  description: 'Prepares releases',
  icon: 'rocket',
  color: 'cyan',
  scope: 'personal',
  workspace: '/workspace',
  extra_dirs: [],
  default_model: 'gemini-2.5-pro',
  default_thought_level: 'medium',
  editable: true,
};

const SAMPLE_INFO: InfoResponse = {
  gateway_version: '1.0.0',
  acp_protocol_version: 1,
  hostname: 'devbox',
  default_cwd: '/workspace',
  agy_version: '0.5.0',
  default_config_options: DEFAULT_CONFIG_OPTIONS,
  capabilities: {
    resume_session: true,
    load_session: true,
    elicitation: true,
    acp_rename: true,
    fork: true,
    actions: true,
  },
};

const SAMPLE_SESSION: SessionSnapshot = {
  session_id: 'sess-1',
  title: 'Test Session',
  cwd: '/workspace',
  status: 'idle',
  is_live: true,
  updated_at: '2026-12-01T10:00:00Z',
  config_options: DEFAULT_CONFIG_OPTIONS,
  pending_permissions: [],
  pending_questions: [],
  queued_followups: [],
  available_commands: [],
  pinned: false,
  archived: false,
  cursor: 0,
};

describe('FormField primitive', () => {
  it('links label htmlFor to control id and wires required, hint, and error ARIA attributes', () => {
    render(
      <FormField
        label="Workspace Path"
        required
        hint="Absolute path on host"
        error="Path must start with /"
        labelAction={<button type="button">Browse</button>}
      >
        {(props) => <input {...props} type="text" />}
      </FormField>
    );

    const input = screen.getByLabelText(/workspace path/i);
    expect(input).toHaveAttribute('aria-required', 'true');
    expect(input).toHaveAttribute('aria-invalid', 'true');

    const alert = screen.getByRole('alert');
    expect(alert).toHaveTextContent('Path must start with /');

    const describedBy = input.getAttribute('aria-describedby') ?? '';
    expect(describedBy).toContain(alert.id);
    const hintEl = screen.getByText('Absolute path on host');
    expect(describedBy).toContain(hintEl.id);
    expect(screen.getByRole('button', { name: 'Browse' })).toBeInTheDocument();
  });

  it('renders sr-only label when hideLabel is true while preserving label association', () => {
    render(
      <FormField label="Search items" hideLabel>
        {(props) => <input {...props} type="search" placeholder="Search..." />}
      </FormField>
    );

    const input = screen.getByLabelText('Search items');
    expect(input).toHaveAttribute('placeholder', 'Search...');
    const label = document.querySelector(`label[for="${input.id}"]`);
    expect(label).toHaveClass('sr-only');
  });

  it('enforces 24px minimum target size classes on labelAction row and slotted buttons', () => {
    render(
      <FormField
        label="Workspace Path"
        labelAction={<button type="button">Browse</button>}
      >
        {(props) => <input {...props} type="text" />}
      </FormField>
    );

    const browseButton = screen.getByRole('button', { name: 'Browse' });
    const actionRow = browseButton.parentElement;
    expect(actionRow).toHaveClass(
      'min-h-6',
      '[&_button]:min-h-6',
      '[&_button]:min-w-6',
      '[&_button]:inline-flex',
      '[&_button]:items-center'
    );
  });
});

describe('Accessible form labeling across modals and views', () => {
  it('NewSessionModal associates labels for all controls and groups Agent Picker in a fieldset', async () => {
    const client = createMockClient({
      listAgents: vi.fn().mockResolvedValue({ items: [SAMPLE_AGENT] }),
    });

    render(
      <NewSessionModal
        client={client}
        defaultCwd="/workspace"
        defaultConfigOptions={DEFAULT_CONFIG_OPTIONS}
        recentWorkspaces={['/workspace']}
        initialNote={{
          id: 'n1',
          text: 'Check deployment logs',
          createdAt: '2026-12-01T10:00:00Z',
          remindAt: null,
        }}
        onClose={vi.fn()}
        onCreated={vi.fn()}
      />
    );

    expect(screen.getByLabelText(/quick note prompt/i)).toBeInTheDocument();
    expect(screen.getByLabelText(/workspace directory/i)).toBeInTheDocument();
    expect(screen.getByLabelText(/title/i)).toBeInTheDocument();
    expect(screen.getByLabelText(/^model$/i)).toBeInTheDocument();
    expect(screen.getByLabelText(/thought level/i)).toBeInTheDocument();
    expect(screen.getByLabelText(/^mode$/i)).toBeInTheDocument();

    await waitFor(() => {
      expect(screen.getByRole('group', { name: /agent/i })).toBeInTheDocument();
    });

    fireEvent.click(screen.getByRole('button', { name: /advanced/i }));
    expect(screen.getByLabelText(/additional directories/i)).toBeInTheDocument();
    fireEvent.click(screen.getByRole('checkbox', { name: /worktree/i }));
    expect(screen.getByLabelText(/git worktree branch/i)).toBeInTheDocument();
    expect(screen.getByLabelText(/model id override/i)).toBeInTheDocument();
    expect(screen.getByLabelText(/custom agent slug/i)).toBeInTheDocument();
  });

  it('ActionJobEditorModal labels all controls, groups Session Mode, and exposes cron validation errors via ARIA', async () => {
    const client = createMockClient({
      previewCron: vi.fn().mockImplementation(async (expr: string) => {
        if (expr === 'invalid cron') {
          throw new Error('Cron must have 5 fields');
        }
        return { next_runs: ['2026-12-02T07:00:00Z'] };
      }),
    });

    render(
      <ActionJobEditorModal
        client={client}
        defaultCwd="/workspace"
        agents={[SAMPLE_AGENT]}
        onClose={vi.fn()}
        onSaved={vi.fn()}
      />
    );

    expect(screen.getByLabelText(/job name/i)).toBeInTheDocument();
    expect(screen.getByLabelText(/description/i)).toBeInTheDocument();
    const cronInput = screen.getByLabelText(/5-field cron/i);
    expect(cronInput).toBeInTheDocument();
    expect(screen.getByLabelText(/timezone/i)).toBeInTheDocument();
    expect(screen.getByLabelText(/prompt instructions/i)).toBeInTheDocument();
    expect(screen.getByLabelText(/workspace \(cwd\)/i)).toBeInTheDocument();
    expect(screen.getByLabelText(/^agent$/i)).toBeInTheDocument();
    expect(screen.getByLabelText(/^model$/i)).toBeInTheDocument();
    expect(screen.getByLabelText(/thought level/i)).toBeInTheDocument();
    expect(screen.getByLabelText(/permission policy/i)).toBeInTheDocument();
    expect(screen.getByLabelText(/notify on/i)).toBeInTheDocument();
    expect(screen.getByRole('group', { name: /session mode/i })).toBeInTheDocument();

    // Trigger invalid cron expression
    fireEvent.change(cronInput, { target: { value: 'invalid cron' } });
    await waitFor(() => {
      expect(cronInput).toHaveAttribute('aria-invalid', 'true');
    });
    const alert = screen.getByRole('alert');
    expect(alert).toHaveTextContent(/cron must have 5 fields/i);
    expect(cronInput.getAttribute('aria-describedby')).toContain(alert.id);

    // Switch to one-time schedule
    fireEvent.click(screen.getByRole('button', { name: /^once$/i }));
    expect(screen.getByLabelText(/run at/i)).toBeInTheDocument();

    // Advanced options are visible in the modal
    expect(screen.getByLabelText(/min 5h quota/i)).toBeInTheDocument();
    expect(screen.getByLabelText(/min weekly/i)).toBeInTheDocument();
    expect(screen.getByLabelText(/max secs/i)).toBeInTheDocument();
    expect(screen.getByLabelText(/max tool calls/i)).toBeInTheDocument();
    expect(screen.getByLabelText(/pre-flight gate command/i)).toBeInTheDocument();
  });

  it('ActionJobEditorModal enforces 24px Browse target size and omits m-0 on Session Mode fieldset', () => {
    const client = createMockClient();

    render(
      <ActionJobEditorModal
        client={client}
        defaultCwd="/workspace"
        agents={[SAMPLE_AGENT]}
        onClose={vi.fn()}
        onSaved={vi.fn()}
      />
    );

    const sessionModeFieldset = screen.getByRole('group', { name: /session mode/i });
    expect(sessionModeFieldset).toHaveClass('mx-0');
    expect(sessionModeFieldset).not.toHaveClass('m-0');

    const browseButton = screen.getByRole('button', { name: /^browse$/i });
    expect(browseButton).toHaveClass('min-h-6', 'min-w-6', 'px-1.5', '-mr-1.5', 'rounded');
    const icon = browseButton.querySelector('svg');
    expect(icon).toHaveAttribute('aria-hidden', 'true');
  });

  it('NewSessionModal and AgentStudioModal enforce 24px minimum target size on inline labelAction buttons', () => {
    const client = createMockClient();

    const { unmount } = render(
      <NewSessionModal
        client={client}
        defaultCwd="/workspace"
        defaultConfigOptions={DEFAULT_CONFIG_OPTIONS}
        recentWorkspaces={['/workspace']}
        onClose={vi.fn()}
        onCreated={vi.fn()}
      />
    );

    expect(screen.getByRole('button', { name: /browse host/i })).toHaveClass('min-h-6', 'min-w-6');
    fireEvent.click(screen.getByRole('button', { name: /advanced/i }));
    expect(screen.getByRole('button', { name: /^browse$/i })).toHaveClass('min-h-6', 'min-w-6');

    unmount();

    render(
      <AgentStudioModal
        client={client}
        defaultCwd="/workspace"
        onClose={vi.fn()}
        onSaved={vi.fn()}
      />
    );

    // Step 1: Team scope Browse button
    fireEvent.click(screen.getByRole('button', { name: /for my team/i }));
    expect(screen.getByRole('button', { name: /^browse$/i })).toHaveClass('min-h-6', 'min-w-6');

    // Step 3: Workspace Clear + Browse and Extra Folders Browse
    fireEvent.click(screen.getByRole('button', { name: /^3\./i }));
    const workspaceInput = screen.getByLabelText(/default workspace folder/i);
    fireEvent.change(workspaceInput, { target: { value: '/workspace' } });

    const clearButton = screen.getByRole('button', { name: /^clear$/i });
    expect(clearButton).toHaveClass('min-h-6', 'min-w-6');
    expect(clearButton.parentElement).toHaveClass('gap-2');

    const browseButtons = screen.getAllByRole('button', { name: /^browse$/i });
    expect(browseButtons).toHaveLength(2);
    for (const btn of browseButtons) {
      expect(btn).toHaveClass('min-h-6', 'min-w-6');
    }
  });

  it('SettingsView labels all Antigravity CLI selects and custom model input', async () => {
    const client = createMockClient();

    render(<SettingsView client={client} info={SAMPLE_INFO} onDisconnect={vi.fn()} />);

    await waitFor(() => {
      expect(screen.getByLabelText(/agent mode/i)).toBeInTheDocument();
    });
    expect(screen.getByLabelText(/tool permissions/i)).toBeInTheDocument();
    expect(screen.getByLabelText(/artifact review/i)).toBeInTheDocument();
    expect(screen.getByLabelText(/follow-up messages/i)).toBeInTheDocument();
    expect(screen.getByLabelText(/output detail/i)).toBeInTheDocument();
    expect(screen.getByLabelText(/custom model id/i)).toBeInTheDocument();
  });

  it('BundlesView labels search and creation inputs and shows accessible Bundle ID validation error', async () => {
    const client = createMockClient();

    render(<BundlesView client={client} defaultCwd="/workspace" />);

    await waitFor(() => {
      expect(screen.getByLabelText(/search bundles/i)).toBeInTheDocument();
    });

    fireEvent.click(screen.getByRole('button', { name: /pack my setup/i }));

    expect(screen.getByLabelText(/bundle name/i)).toBeInTheDocument();
    const bundleIdInput = screen.getByLabelText(/bundle id/i);
    expect(screen.getByLabelText(/tagline/i)).toBeInTheDocument();
    expect(screen.getByLabelText(/description/i)).toBeInTheDocument();

    fireEvent.change(bundleIdInput, { target: { value: 'INVALID ID!' } });
    expect(bundleIdInput).toHaveAttribute('aria-invalid', 'true');
    const alert = screen.getByRole('alert');
    expect(alert).toHaveTextContent(/lowercase letters, numbers/i);
    expect(bundleIdInput.getAttribute('aria-describedby')).toContain(alert.id);
  });

  it('AgentStudioModal labels all controls, groups Icon & Accent Color, and exposes Agent Slug validation error', () => {
    const client = createMockClient();

    render(
      <AgentStudioModal
        client={client}
        defaultCwd="/workspace"
        onClose={vi.fn()}
        onSaved={vi.fn()}
      />
    );

    // Step 1: Identity
    expect(screen.getByLabelText(/display name/i)).toBeInTheDocument();
    const slugInput = screen.getByLabelText(/agent slug/i);
    expect(screen.getByLabelText(/short description/i)).toBeInTheDocument();
    expect(screen.getByRole('group', { name: /icon/i })).toBeInTheDocument();
    expect(screen.getByRole('group', { name: /accent color/i })).toBeInTheDocument();

    fireEvent.change(slugInput, { target: { value: 'Bad Slug!' } });
    expect(slugInput).toHaveAttribute('aria-invalid', 'true');
    const alert = screen.getByRole('alert');
    expect(alert).toHaveTextContent(/lowercase letters, numbers/i);
    expect(slugInput.getAttribute('aria-describedby')).toContain(alert.id);

    // Step 2: Instructions
    fireEvent.click(screen.getByRole('button', { name: /2\.\s*instructions/i }));
    expect(screen.getByLabelText(/goal/i)).toBeInTheDocument();
    expect(screen.getByLabelText(/system instructions/i)).toBeInTheDocument();

    // Step 3: Workspace & Tools
    fireEvent.click(screen.getByRole('button', { name: /^3\./i }));
    expect(screen.getByLabelText(/default workspace folder/i)).toBeInTheDocument();
    expect(screen.getByLabelText(/extra folders/i)).toBeInTheDocument();

    // Step 4: Model & Defaults
    fireEvent.click(screen.getByRole('button', { name: /^4\./i }));
    expect(screen.getByLabelText(/default model/i)).toBeInTheDocument();
    expect(screen.getByLabelText(/default thought level/i)).toBeInTheDocument();
  });

  it('OnboardingScreen labels unified pairing and access token input', () => {
    render(<OnboardingScreen onConnected={vi.fn()} />);
    expect(screen.getByLabelText(/pairing code, link, or access token/i)).toBeInTheDocument();
  });

  it('SessionToolsDrawer labels Commit message, Search workspace code, and Quick side question', async () => {
    const client = createMockClient();

    const { rerender } = render(
      <SessionToolsDrawer
        client={client}
        sessionId="sess-1"
        initialTab="git"
        onClose={vi.fn()}
      />
    );
    await waitFor(() => {
      expect(screen.getByLabelText(/commit message/i)).toBeInTheDocument();
    });

    rerender(
      <SessionToolsDrawer
        client={client}
        sessionId="sess-1"
        initialTab="search"
        onClose={vi.fn()}
      />
    );
    fireEvent.click(screen.getByRole('tab', { name: /search/i }));
    expect(screen.getByLabelText(/search workspace code/i)).toBeInTheDocument();

    fireEvent.click(screen.getByRole('tab', { name: /btw/i }));
    expect(screen.getByLabelText(/quick side question/i)).toBeInTheDocument();
  });

  it('ChatConsole labels selects and composer textarea and preserves Enter-to-send', async () => {
    const submitPrompt = vi.fn().mockResolvedValue({ status: 'ok' });
    const client = createMockClient({ submitPrompt });

    render(
      <ChatConsole
        client={client}
        session={SAMPLE_SESSION}
        events={[]}
        streamState="live"
        latestCursor={0}
        onSessionUpdated={vi.fn()}
        onRefreshEvents={vi.fn()}
      />
    );

    fireEvent.click(screen.getByRole('button', { name: /gemini-2\.5-pro/i }));
    expect(screen.getByLabelText(/^model$/i)).toBeInTheDocument();
    expect(screen.getByLabelText(/thought level/i)).toBeInTheDocument();
    expect(screen.queryByLabelText(/^mode$/i)).toBeNull();
    expect(screen.getByRole('button', { name: /Approval mode:/i })).toBeInTheDocument();

    const composer = screen.getByLabelText(/message antigravity/i);
    fireEvent.change(composer, { target: { value: 'Hello agent' } });
    fireEvent.keyDown(composer, { key: 'Enter', shiftKey: false });

    await waitFor(() => {
      expect(submitPrompt).toHaveBeenCalledWith(
        'sess-1',
        expect.objectContaining({ text: 'Hello agent' })
      );
    });
  });

  it('ActionsView labels Search runs input', async () => {
    const client = createMockClient();

    render(
      <ActionsView
        client={client}
        defaultCwd="/workspace"
        refreshSignal={0}
        onContinueInChat={vi.fn()}
        onStartChatWithAgent={vi.fn()}
      />
    );

    await waitFor(() => {
      expect(screen.getByLabelText(/search runs/i)).toBeInTheDocument();
    });
  });

  it('StatusView labels Remote control instance name and Filter logs inputs', async () => {
    const client = createMockClient();

    render(
      <StatusView
        client={client}
        hostname="devbox"
        agyVersion="0.5.0"
      />
    );

    await waitFor(() => {
      expect(screen.getByLabelText(/remote control instance name/i)).toBeInTheDocument();
    });

    fireEvent.click(screen.getByRole('button', { name: /logs/i }));
    await waitFor(() => {
      expect(screen.getByLabelText(/filter logs/i)).toBeInTheDocument();
    });
  });

  it('FolderPickerModal labels Filter subfolders input', async () => {
    const client = createMockClient();

    render(
      <FolderPickerModal
        client={client}
        initialPath="/workspace"
        onSelect={vi.fn()}
        onClose={vi.fn()}
      />
    );

    await waitFor(() => {
      expect(screen.getByLabelText(/filter subfolders/i)).toBeInTheDocument();
    });
  });

  it('QuickNotesDrawer labels Quick note or reminder textarea', () => {
    render(
      <QuickNotesDrawer
        notes={[]}
        onChange={vi.fn()}
        onStartChatFromNote={vi.fn()}
        onClose={vi.fn()}
      />
    );

    expect(screen.getByLabelText(/quick note or reminder/i)).toBeInTheDocument();
  });

  it('SessionsPanel labels Search chats and archived history input', () => {
    render(
      <SessionsPanel
        sessions={[]}
        loading={false}
        scope="all"
        searchQuery=""
        selectedCwd=""
        selectedSessionId={null}
        externalSessions={[]}
        onScopeChange={vi.fn()}
        onSearchChange={vi.fn()}
        onCwdChange={vi.fn()}
        onRefresh={vi.fn()}
        onSelectSession={vi.fn()}
        onNewSession={vi.fn()}
        onRenameSession={vi.fn()}
        onTogglePin={vi.fn()}
        onToggleArchive={vi.fn()}
        onCloseSession={vi.fn()}
        onResumeExternal={vi.fn()}
      />
    );

    expect(screen.getByLabelText(/search chats and archived history/i)).toBeInTheDocument();
  });

  it('ConfirmDialog labels prompt input', () => {
    render(
      <ConfirmDialog
        title="Rename Session"
        inputPlaceholder="Enter session title"
        inputDefaultValue="Old title"
        onConfirm={vi.fn()}
        onCancel={vi.fn()}
      />
    );

    expect(screen.getByLabelText(/enter session title/i)).toBeInTheDocument();
  });

  it('DockedApprovals labels all question controls, uses fieldsets for choices, and wires inline validation errors', () => {
    const question: PendingQuestion = {
      request_id: 'q-1',
      message: 'Configure deployment parameters',
      requested_schema: {
        type: 'object',
        required: ['service_name', 'port', 'env', 'regions'],
        properties: {
          service_name: {
            type: 'string',
            title: 'Service Name',
          },
          port: {
            type: 'integer',
            title: 'Port',
          },
          dry_run: {
            type: 'boolean',
            title: 'Dry Run',
          },
          env: {
            type: 'string',
            title: 'Environment',
            enum: ['staging', 'prod'],
          },
          regions: {
            type: 'array',
            title: 'Regions',
            minItems: 2,
            items: { type: 'string', enum: ['us-east', 'eu-west'] },
          },
        },
      },
    };

    render(
      <DockedApprovals
        permissions={[]}
        questions={[question]}
        onResolvePermission={vi.fn()}
        onResolveQuestion={vi.fn()}
      />
    );

    const serviceInput = screen.getByLabelText(/service name/i);
    const portInput = screen.getByLabelText(/port/i);
    expect(screen.getByLabelText(/dry run/i)).toBeInTheDocument();

    const envGroup = screen.getByRole('group', { name: /environment/i });
    expect(within(envGroup).getByRole('button', { name: 'staging' })).toHaveAttribute('aria-pressed', 'false');
    const regionsGroup = screen.getByRole('group', { name: /regions/i });
    expect(within(regionsGroup).getByRole('button', { name: 'us-east' })).toHaveAttribute('aria-pressed', 'false');

    // No premature role="alert" error storm on initial mount
    expect(screen.queryAllByRole('alert')).toHaveLength(0);
    expect(serviceInput).not.toHaveAttribute('aria-invalid');

    // Boolean checkbox text label toggles the checkbox when clicked
    const dryRunCheckbox = screen.getByLabelText(/dry run/i) as HTMLInputElement;
    expect(dryRunCheckbox.checked).toBe(false);
    fireEvent.click(screen.getByText('Disabled (false)'));
    expect(dryRunCheckbox.checked).toBe(true);

    // Blurring an empty required field shows inline error + aria-invalid + aria-describedby
    fireEvent.blur(serviceInput);
    expect(serviceInput).toHaveAttribute('aria-invalid', 'true');
    const serviceDesc = serviceInput.getAttribute('aria-describedby') ?? '';
    const serviceErr = document.getElementById(serviceDesc);
    expect(serviceErr).toHaveTextContent(/this field is required/i);

    // Non-integer input for integer field shows whole-number validation error
    fireEvent.change(portInput, { target: { value: '3.5' } });
    expect(portInput).toHaveAttribute('aria-invalid', 'true');
    const portDesc = portInput.getAttribute('aria-describedby') ?? '';
    const portErr = document.getElementById(portDesc);
    expect(portErr).toHaveTextContent(/enter a whole number/i);

    // Multi-choice group with 1 of minItems=2 selected exposes error via aria-describedby (no invalid aria-invalid on fieldset)
    fireEvent.click(within(regionsGroup).getByRole('button', { name: 'us-east' }));
    expect(regionsGroup).not.toHaveAttribute('aria-invalid');
    const regionsDesc = regionsGroup.getAttribute('aria-describedby') ?? '';
    const regionsErr = document.getElementById(regionsDesc);
    expect(regionsErr).toHaveTextContent(/select at least 2 options/i);
  });
});
