import { fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';
import { GatewayClient } from '../api/client';
import type { InfoResponse } from '../api/types';
import { ActionJobEditorModal } from '../components/actions/ActionJobEditorModal';
import { ActionsView } from '../components/actions/ActionsView';
import { ChatConsole } from '../components/ChatConsole';
import { OnboardingScreen } from '../components/OnboardingScreen';
import { SessionToolsDrawer } from '../components/SessionToolsDrawer';
import { SettingsView } from '../components/settings/SettingsView';
import { StatusView } from '../components/StatusView';
import {
  AGENT_MODE_OPTIONS,
  ARTIFACT_REVIEW_POLICY_OPTIONS,
  CLI_SETTING_LABELS,
  formatOptionWithDetail,
  GENERAL_SETTING_LABELS,
  getAgentModeLabel,
  getArtifactReviewPolicyLabel,
  getCliSettingLabel,
  getGeneralSettingLabel,
  getInboxFilterLabel,
  getNotifyOnLabel,
  getPermissionPolicyLabel,
  getQueuedMessagesLabel,
  getSessionModeLabel,
  getToolPermissionLabel,
  getVerbosityLabel,
  humanizeEnumValue,
  INBOX_FILTER_OPTIONS,
  NOTIFY_ON_OPTIONS,
  PERMISSION_POLICY_OPTIONS,
  QUEUED_MESSAGES_OPTIONS,
  SESSION_MODE_OPTIONS,
  TOOL_PERMISSION_OPTIONS,
  VALIDATION_MESSAGES,
  VERBOSITY_OPTIONS,
} from '../utils/uiLabels';

describe('uiLabels shared presentation catalog', () => {
  it('maps every General and CLI schema key to plain-language labels', () => {
    for (const key of Object.keys(GENERAL_SETTING_LABELS)) {
      const label = getGeneralSettingLabel(key);
      expect(label).toBeTruthy();
      expect(label).not.toContain('.');
      expect(getGeneralSettingLabel(`general.${key}`)).toBe(label);
    }

    for (const key of Object.keys(CLI_SETTING_LABELS)) {
      const label = getCliSettingLabel(key);
      expect(label).toBeTruthy();
      expect(label).not.toMatch(/[a-z][A-Z]/);
    }
  });

  it('maps every known CLI and Actions enum option without exposing raw snake_case or kebab-case', () => {
    for (const opt of AGENT_MODE_OPTIONS) {
      expect(getAgentModeLabel(opt.value)).toBe(opt.label);
      expect(formatOptionWithDetail(opt)).not.toMatch(/accept-edits/);
    }
    expect(getAgentModeLabel('default')).toBe('Ask');

    for (const opt of TOOL_PERMISSION_OPTIONS) {
      expect(getToolPermissionLabel(opt.value)).toBe(opt.label);
      expect(opt.label).not.toMatch(/request-review|proceed-in-sandbox|always-proceed/);
    }

    for (const opt of ARTIFACT_REVIEW_POLICY_OPTIONS) {
      expect(getArtifactReviewPolicyLabel(opt.value)).toBe(opt.label);
      expect(opt.label).not.toMatch(/asks-for-review|agent-decides|always-proceed/);
    }

    for (const opt of QUEUED_MESSAGES_OPTIONS) {
      expect(getQueuedMessagesLabel(opt.value)).toBe(opt.label);
      expect(opt.label).not.toMatch(/send-immediately/);
    }

    for (const opt of VERBOSITY_OPTIONS) {
      expect(getVerbosityLabel(opt.value)).toBe(opt.label);
    }

    for (const opt of PERMISSION_POLICY_OPTIONS) {
      expect(getPermissionPolicyLabel(opt.value)).toBe(opt.label);
      expect(getPermissionPolicyLabel(opt.value, true)).toBe(formatOptionWithDetail(opt));
      expect(opt.label).not.toContain('_');
    }

    for (const opt of NOTIFY_ON_OPTIONS) {
      expect(getNotifyOnLabel(opt.value)).toBe(opt.label);
      expect(opt.label).not.toContain('_');
    }

    for (const opt of SESSION_MODE_OPTIONS) {
      expect(getSessionModeLabel(opt.value)).toBe(opt.label);
    }

    for (const opt of INBOX_FILTER_OPTIONS) {
      expect(getInboxFilterLabel(opt.value)).toBe(opt.label);
      expect(opt.label).not.toContain('[SILENT]');
    }
  });

  it('falls back safely to readable spaced labels for unknown server enum values', () => {
    expect(humanizeEnumValue('custom_policy_v2')).toBe('Custom policy v2');
    expect(humanizeEnumValue('fast-sandbox-mode')).toBe('Fast sandbox mode');
    expect(humanizeEnumValue('experimentalFlag')).toBe('Experimental flag');
    expect(humanizeEnumValue('')).toBe('');
    expect(humanizeEnumValue(null)).toBe('');
    expect(humanizeEnumValue(undefined)).toBe('');

    expect(getPermissionPolicyLabel('custom_future_policy')).toBe('Custom future policy');
    expect(getNotifyOnLabel('digest_weekly')).toBe('Digest weekly');
    expect(getSessionModeLabel('shared_workspace')).toBe('Shared workspace');
    expect(getAgentModeLabel('pair-programming')).toBe('Pair programming');
    expect(getToolPermissionLabel('confirm_destructive')).toBe('Confirm destructive');
    expect(getCliSettingLabel('futureToggleSetting')).toBe('Future toggle setting');
  });

  it('provides plain-language validation messages with no regular expression patterns', () => {
    for (const msg of Object.values(VALIDATION_MESSAGES)) {
      expect(msg).not.toContain('^[');
      expect(msg).not.toContain('{0,63}');
      expect(msg).toMatch(/1–64 characters/);
    }
  });
});

describe('Plain-language UI copy across audited views', () => {
  it('SettingsView renders plain-language General/CLI labels, confirmation copy, and validation toasts', async () => {
    const client = new GatewayClient('tok');
    vi.spyOn(client, 'getSettings').mockResolvedValue({
      settings: { general: { previewFeatures: false, enablePromptCompletion: true } },
      gateway_prefs: {},
      allowlist: [],
    });
    vi.spyOn(client, 'getCliSettings').mockResolvedValue({
      settings: {
        agentMode: '',
        toolPermission: 'request-review',
        artifactReviewPolicy: 'asks-for-review',
        queuedMessages: 'queue',
        verbosity: 'medium',
        enableTerminalSandbox: true,
        allowNonWorkspaceAccess: false,
        useG1Credits: false,
        notifications: true,
        showTips: true,
        hideActiveItems: false,
      },
      allowlist: [],
    });
    vi.spyOn(client, 'listModels').mockResolvedValue({ items: [] });
    vi.spyOn(client, 'listMcpServers').mockResolvedValue({ items: [] });
    vi.spyOn(client, 'listSkills').mockResolvedValue({ items: [] });
    vi.spyOn(client, 'listRules').mockResolvedValue({ items: [] });

    const sampleInfo: InfoResponse = {
      gateway_version: '4.2.0',
      agy_version: '1.0.0',
      acp_protocol_version: 2,
      hostname: 'workstation',
      default_cwd: '/workspace',
      capabilities: {},
      default_config_options: [],
    };

    render(
      <SettingsView
        client={client}
        info={sampleInfo}
        onDisconnect={vi.fn()}
      />
    );

    await waitFor(() => {
      expect(screen.getByText('Preview features')).toBeInTheDocument();
    });
    expect(screen.getByText('Prompt autocomplete')).toBeInTheDocument();
    expect(screen.queryByText('general.previewFeatures')).toBeNull();
    expect(screen.queryByText('general.enablePromptCompletion')).toBeNull();

    // CLI select labels & checkboxes use plain language
    expect(screen.getByLabelText('Agent mode')).toBeInTheDocument();
    expect(screen.getByLabelText('Tool permissions')).toBeInTheDocument();
    expect(screen.getByLabelText('Artifact review')).toBeInTheDocument();
    expect(screen.getByLabelText('Follow-up messages')).toBeInTheDocument();
    expect(screen.getByLabelText('Output detail')).toBeInTheDocument();
    expect(screen.getByText('Terminal sandbox')).toBeInTheDocument();
    expect(screen.getByText('Allow access outside workspace')).toBeInTheDocument();
    expect(screen.getByText('Use Google One AI credits')).toBeInTheDocument();
    expect(screen.getByText('CLI notifications')).toBeInTheDocument();

    // Raw kebab-case enum strings are not rendered as option text
    expect(screen.queryByRole('option', { name: 'accept-edits' })).toBeNull();
    expect(screen.queryByRole('option', { name: 'proceed-in-sandbox' })).toBeNull();
    expect(screen.queryByRole('option', { name: 'asks-for-review' })).toBeNull();
    expect(screen.queryByRole('option', { name: 'send-immediately' })).toBeNull();

    // Triggering a risky CLI setting shows the plain-language label in the confirmation dialog
    fireEvent.click(screen.getByLabelText('Allow access outside workspace'));
    const confirmDialog = await screen.findByRole('alertdialog');
    expect(
      within(confirmDialog).getByText('Confirm Risky CLI Setting (Allow access outside workspace)')
    ).toBeInTheDocument();
    fireEvent.click(within(confirmDialog).getAllByRole('button', { name: 'Cancel' })[0]);

    // MCP server name validation shows plain-language guidance (no regex)
    fireEvent.click(screen.getByRole('tab', { name: /MCP/i }));
    await waitFor(() => {
      expect(screen.getByRole('button', { name: /Add MCP Server/i })).toBeInTheDocument();
    });
    fireEvent.click(screen.getByRole('button', { name: /Add MCP Server/i }));
    const mcpNameInput = screen.getByLabelText(/Server name/i);
    fireEvent.change(mcpNameInput, { target: { value: 'bad name!' } });
    fireEvent.change(screen.getByLabelText(/Server URL/i), { target: { value: 'https://mcp.example.com' } });
    fireEvent.submit(mcpNameInput.closest('form')!);
    await waitFor(() => {
      expect(screen.getByText(`Error: ${VALIDATION_MESSAGES.mcpServerName}`)).toBeInTheDocument();
    });
    expect(screen.queryByText(/\^\[a-zA-Z0-9\]/)).toBeNull();

    // Skills & Rules slug validation shows plain-language guidance (no regex)
    fireEvent.click(screen.getByRole('tab', { name: /Skills & Rules/i }));
    await waitFor(() => {
      expect(screen.getByPlaceholderText('skill-slug')).toBeInTheDocument();
    });
    fireEvent.change(screen.getByPlaceholderText('skill-slug'), { target: { value: 'BAD SLUG' } });
    fireEvent.change(screen.getByPlaceholderText(/Skill Markdown/i), { target: { value: '# hi' } });
    fireEvent.click(screen.getByRole('button', { name: /Save Skill/i }));
    await waitFor(() => {
      expect(screen.getByText(`Error: ${VALIDATION_MESSAGES.skillSlug}`)).toBeInTheDocument();
    });

    fireEvent.change(screen.getByPlaceholderText('rule-slug'), { target: { value: 'BAD RULE' } });
    fireEvent.change(screen.getByPlaceholderText(/Always-on rule/i), { target: { value: '# rule' } });
    fireEvent.click(screen.getByRole('button', { name: /Save Rule/i }));
    await waitFor(() => {
      expect(screen.getByText(`Error: ${VALIDATION_MESSAGES.ruleSlug}`)).toBeInTheDocument();
    });
  });

  it('ActionsView and ActionJobEditorModal share plain-language enum labels without FTS5 or 0-tok jargon', async () => {
    const client = new GatewayClient('tok');
    vi.spyOn(client, 'getActionSummary').mockResolvedValue({
      actions_enabled: true,
      unread_inbox: 0,
      attention_count: 0,
      active_runs: 0,
      awaiting_approval: 0,
      issues_count: 0,
      broken_jobs_count: 0,
      unread_errors_count: 0,
      enabled_jobs: 1,
      total_jobs: 1,
      latest_run_id: null,
      latest_run_at: null,
    });
    vi.spyOn(client, 'listActionRuns').mockResolvedValue({ items: [], total: 0, limit: 50, offset: 0 });
    vi.spyOn(client, 'listActionJobs').mockResolvedValue({
      actions_enabled: true,
      items: [
        {
          job_id: 'job_1',
          name: 'Morning Check',
          description: '',
          enabled: true,
          trigger_type: 'cron',
          cron_expr: '0 7 * * *',
          timezone: 'UTC',
          run_at: null,
          misfire_policy: 'skip',
          cwd: '/workspace',
          add_dirs: [],
          prompt: 'Check status',
          agent: null,
          model: 'gemini-helium',
          thought_level: 'low',
          session_mode: 'ephemeral',
          permission_policy: 'auto_sandbox',
          allowed_commands: [],
          approval_timeout_seconds: 300,
          max_duration_seconds: 300,
          max_tool_calls: 40,
          quota_min_5h_percent: 20,
          quota_min_weekly_percent: 15,
          priority: 'normal',
          gate_command: ['git', 'status'],
          notify_on: 'attention_and_errors',
          failure_streak: 0,
          auto_paused_reason: null,
          next_run_at: null,
          last_run_at: null,
          last_run_status: null,
          created_at: '2026-11-30T00:00:00Z',
          updated_at: '2026-11-30T00:00:00Z',
        },
      ],
    });
    vi.spyOn(client, 'getActionIssues').mockResolvedValue({
      broken_jobs: [],
      failed_runs: [],
      total_issues: 0,
    });
    vi.spyOn(client, 'listBundles').mockResolvedValue({ actions_enabled: true, items: [] });
    vi.spyOn(client, 'listAgents').mockResolvedValue({ items: [] });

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
      expect(screen.getByRole('button', { name: 'Quiet runs' })).toBeInTheDocument();
    });
    expect(screen.queryByRole('button', { name: /\[SILENT\]/i })).toBeNull();
    expect(screen.getByPlaceholderText('Search runs…')).toBeInTheDocument();
    expect(screen.queryByPlaceholderText(/FTS5/i)).toBeNull();

    // Jobs tab badges use shared plain-language labels
    fireEvent.click(screen.getByRole('tab', { name: /Jobs/i }));
    await waitFor(() => {
      expect(screen.getByText('Morning Check')).toBeInTheDocument();
    });
    expect(screen.getByText('Sandboxed auto-run')).toBeInTheDocument();
    expect(screen.getByText('Fresh session')).toBeInTheDocument();
    expect(screen.getByText('Pre-flight check')).toBeInTheDocument();
    expect(screen.queryByText('auto_sandbox')).toBeNull();
    expect(screen.queryByText('0-tok gate')).toBeNull();

    // Editor modal reuses shared labels and plain-language gate helper text
    vi.spyOn(client, 'previewCron').mockResolvedValue({
      cron_expr: '0 7 * * *',
      timezone: 'UTC',
      next_runs: [],
    });
    render(
      <ActionJobEditorModal
        client={client}
        defaultCwd="/workspace"
        agents={[]}
        onClose={vi.fn()}
        onSaved={vi.fn()}
      />
    );
    expect(screen.getByRole('option', { name: 'Attention & errors only' })).toBeInTheDocument();
    expect(screen.queryByRole('option', { name: 'attention_and_errors' })).toBeNull();
    expect(screen.getByText(/runs only when this command succeeds/i)).toBeInTheDocument();
    expect(screen.queryByText(/argv space-separated/i)).toBeNull();
  });

  it('SessionToolsDrawer, ChatConsole, StatusView, and OnboardingScreen avoid internal tool and protocol jargon', async () => {
    const client = new GatewayClient('tok');
    vi.spyOn(client, 'getGitChanges').mockResolvedValue({
      is_git_repo: true,
      branch: 'main',
      ahead: 0,
      behind: 0,
      staged: [],
      unstaged: [{ path: 'a.ts', status: 'M' }],
      untracked: [],
      diff: '',
    });
    vi.spyOn(client, 'listArtifacts').mockResolvedValue({ session_id: 'sess_1', items: [] });

    const { unmount } = render(
      <SessionToolsDrawer
        client={client}
        sessionId="sess_1"
        initialTab="git"
        onClose={vi.fn()}
      />
    );
    await waitFor(() => {
      expect(screen.getByText('Amend last commit')).toBeInTheDocument();
    });
    expect(screen.queryByText('--amend')).toBeNull();

    fireEvent.click(screen.getByRole('tab', { name: /Search/i }));
    expect(screen.getByPlaceholderText('Search workspace code…')).toBeInTheDocument();
    expect(screen.queryByPlaceholderText(/ripgrep/i)).toBeNull();

    fireEvent.click(screen.getByRole('tab', { name: /Artifacts/i }));
    await waitFor(() => {
      expect(screen.getByText('No saved artifacts found for this session.')).toBeInTheDocument();
    });
    expect(screen.queryByText(/brain\//i)).toBeNull();
    unmount();

    // ChatConsole archived banner
    const { unmount: unmountChat } = render(
      <ChatConsole
        client={client}
        session={{
          session_id: 'sess_archived',
          title: 'Old chat',
          cwd: '/workspace',
          status: 'idle',
          is_live: false,
        }}
        events={[]}
        streamState="live"
        latestCursor={0}
        onSessionUpdated={vi.fn()}
        onRefreshEvents={vi.fn()}
      />
    );
    expect(
      screen.getByText('ARCHIVED SESSION · Resume to reconnect this session')
    ).toBeInTheDocument();
    expect(screen.queryByText(/ACP supervisor/i)).toBeNull();
    unmountChat();

    // StatusView
    vi.spyOn(client, 'getUsage').mockResolvedValue({ status: 'ok', groups: [] });
    vi.spyOn(client, 'getCredits').mockResolvedValue({ status: 'ok', remaining_credits: 0 });
    vi.spyOn(client, 'getObservatoryStatus').mockResolvedValue({
      vitals: { cpu_percent: 10 },
      external_sessions: [],
      remote_control: { active: false },
    });
    const { unmount: unmountStatus } = render(
      <StatusView
        client={client}
        hostname="workstation"
        agyVersion="1.0.0"
        onResumeExternal={vi.fn()}
      />
    );
    await waitFor(() => {
      expect(
        screen.getByText(/Click Refresh Quotas to check your current usage/i)
      ).toBeInTheDocument();
    });
    expect(screen.queryByText(/agy -p \/usage/i)).toBeNull();
    expect(screen.getByText('Limit to current session')).toBeInTheDocument();
    expect(screen.queryByText(/--session/)).toBeNull();
    expect(screen.getByText('Active Host Sessions')).toBeInTheDocument();
    expect(screen.queryByText(/FLOCK/)).toBeNull();
    unmountStatus();

    // OnboardingScreen
    render(<OnboardingScreen onConnected={vi.fn()} />);
    expect(screen.getByText(/Web Console$/)).toBeInTheDocument();
    expect(screen.queryByText(/ACP Web Console/)).toBeNull();
    fireEvent.click(screen.getByRole('button', { name: /connection details/i }));
    expect(screen.getByText('Checking gateway connection')).toBeInTheDocument();
    expect(screen.getByText('Verifying access token')).toBeInTheDocument();
    expect(screen.getByText('Testing real-time updates')).toBeInTheDocument();
    expect(screen.queryByText('GET /api/health')).toBeNull();
    expect(screen.queryByText('GET /api/info')).toBeNull();
    expect(screen.queryByText(/POST \/api\/ws-ticket/)).toBeNull();
  });
});
