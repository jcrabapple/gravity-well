import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';
import { GatewayApiError, GatewayClient } from '../api/client';
import { GatewayWsManager } from '../api/ws';
import { ActionJobEditorModal } from '../components/actions/ActionJobEditorModal';
import { ActionsView } from '../components/actions/ActionsView';
import { DiffView, extractToolDiff } from '../components/DiffView';
import { DockedApprovals } from '../components/DockedApprovals';
import { SettingsView } from '../components/settings/SettingsView';
import { formatModelFamilyLabel } from '../utils/format';
import {
  formatTextForSpeech,
  isDestructivePermission,
  parseVoiceCommand,
} from '../utils/voice';

describe('Android-Web parity regression tests', () => {
  it('ActionJobEditorModal only offers gateway-valid permission_policy & notify_on and submits session_mode', async () => {
    const client = new GatewayClient('tok');
    vi.spyOn(client, 'listModels').mockResolvedValue({
      default_model_id: 'gemini-helium',
      gateway_default_model: 'gemini-helium',
      items: [
        {
          model_id: 'gemini-helium',
          display_name: 'Gemini Helium',
          family: 'gemini-helium',
          is_default: true,
        },
      ],
    });
    vi.spyOn(client, 'previewCron').mockResolvedValue({
      cron_expr: '0 7 * * *',
      timezone: 'UTC',
      next_runs: ['2026-12-01T07:00:00Z'],
    });
    const createSpy = vi.spyOn(client, 'createActionJob').mockResolvedValue({
      job_id: 'job_1',
      name: 'Nightly Check',
      description: '',
      enabled: true,
      trigger_type: 'cron',
      cron_expr: '0 7 * * *',
      timezone: 'UTC',
      run_at: null,
      misfire_policy: 'skip',
      cwd: '/tmp',
      add_dirs: [],
      prompt: 'Check status',
      agent: null,
      model: 'gemini-helium',
      thought_level: 'low',
      session_mode: 'rolling',
      permission_policy: 'ask_with_timeout',
      allowed_commands: [],
      approval_timeout_seconds: 300,
      max_duration_seconds: 300,
      max_tool_calls: 40,
      quota_min_5h_percent: 20,
      quota_min_weekly_percent: 15,
      priority: 'normal',
      gate_command: [],
      notify_on: 'attention_and_errors',
      failure_streak: 0,
      auto_paused_reason: null,
      next_run_at: null,
      last_run_at: null,
      last_run_status: null,
      created_at: '2026-11-30T00:00:00Z',
      updated_at: '2026-11-30T00:00:00Z',
    });

    const onSaved = vi.fn();
    render(
      <ActionJobEditorModal
        client={client}
        defaultCwd="/tmp"
        agents={[]}
        onClose={() => {}}
        onSaved={onSaved}
      />
    );

    // Invalid 422 values must not exist in dropdowns
    const allOptionValues = screen
      .getAllByRole('option')
      .map((el) => (el as HTMLOptionElement).value);
    expect(allOptionValues).not.toContain('ask_approval');
    expect(allOptionValues).not.toContain('errors_only');
    // Valid gateway policies must exist (with plain-language labels)
    expect(allOptionValues).toContain('ask_with_timeout');
    expect(allOptionValues).toContain('allowlist_only');
    expect(allOptionValues).toContain('unrestricted');
    expect(screen.getByRole('option', { name: /ask before running/i })).toBeTruthy();
    expect(screen.getByRole('option', { name: /allowed commands only/i })).toBeTruthy();
    expect(screen.getByRole('option', { name: /unrestricted/i })).toBeTruthy();

    // Wait for live model catalog default to load
    await screen.findByRole('option', { name: /Host default \(Gemini Helium\)/i });

    fireEvent.change(screen.getByPlaceholderText('Morning Briefing'), {
      target: { value: 'Nightly Check' },
    });
    fireEvent.change(screen.getByPlaceholderText(/What should Antigravity check/i), {
      target: { value: 'Check status' },
    });
    fireEvent.click(screen.getByRole('button', { name: /Rolling/i }));
    fireEvent.click(screen.getByRole('button', { name: /Create Job/i }));

    await waitFor(() => expect(createSpy).toHaveBeenCalledTimes(1));
    expect(createSpy.mock.calls[0][0]).toMatchObject({
      model: 'gemini-helium',
      session_mode: 'rolling',
      permission_policy: 'auto_sandbox',
      notify_on: 'attention_and_errors',
    });
  });

  it('SettingsView detects MCP oauth_status.authenticated and protects gemini-global rule from delete', async () => {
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
    vi.spyOn(client, 'listModels').mockResolvedValue({
      default_model_id: 'gemini-4-neon',
      items: [{ model_id: 'gemini-4-neon', display_name: 'Gemini 4 Neon', family: 'gemini-4-neon' }],
    });
    vi.spyOn(client, 'listMcpServers').mockResolvedValue({
      items: [
        {
          name: 'linear',
          type: 'http',
          server_url: 'https://mcp.linear.app',
          oauth_status: {
            authenticated: true,
            has_refresh_token: true,
            scope: 'read write',
          },
        },
      ],
    });
    vi.spyOn(client, 'listSkills').mockResolvedValue({ items: [] });
    vi.spyOn(client, 'listRules').mockResolvedValue({
      items: [
        {
          slug: 'gemini-global',
          filename: 'GEMINI.md',
          scope: 'global',
          content: '# Global rules',
          editable: true,
        },
        {
          slug: 'ts-strict',
          filename: 'ts-strict.md',
          scope: 'user',
          content: 'Always use strict mode',
          editable: true,
        },
      ],
    });

    render(
      <SettingsView
        client={client}
        info={{
          gateway_version: '3.0.0',
          agy_version: '1.0.0',
          acp_protocol_version: 1,
          hostname: 'aurora',
          default_cwd: '/home/jason',
          capabilities: {},
          default_config_options: [],
        }}
        onDisconnect={() => {}}
      />
    );

    // Switch to MCP tab -> authenticated: true must reveal Reconnect OAuth, Refresh Token, Sign Out
    fireEvent.click(screen.getByRole('tab', { name: /^MCP$/i }));
    await waitFor(() => expect(screen.getByText('Reconnect OAuth')).toBeTruthy());
    expect(screen.getByText('Refresh Token')).toBeTruthy();
    expect(screen.getByText('Sign Out')).toBeTruthy();
    expect(screen.getByText(/Scope: read write/i)).toBeTruthy();

    // Switch to Skills & Rules -> GEMINI.md must show Edit but NOT Delete
    fireEvent.click(screen.getByRole('tab', { name: /Skills & Rules/i }));
    await waitFor(() => expect(screen.getByText('GEMINI.md')).toBeTruthy());
    const deleteRuleButtons = screen.getAllByTitle('Delete rule');
    expect(deleteRuleButtons).toHaveLength(1); // Only ts-strict, not gemini-global
  });

  it('Voice command parser handles intents, negated-allow, destructive safeguards, and URL stripping', () => {
    expect(parseVoiceCommand('allow once', true)).toEqual({ kind: 'allow_once' });
    expect(parseVoiceCommand('always allow', true)).toEqual({ kind: 'allow_rule' });
    expect(parseVoiceCommand("don't allow that", true)).toEqual({ kind: 'deny' });
    expect(parseVoiceCommand('stop', false)).toEqual({ kind: 'cancel_turn' });
    expect(parseVoiceCommand('goodbye', false)).toEqual({ kind: 'end_call' });
    expect(parseVoiceCommand('allow once', false)).toEqual({
      kind: 'prompt',
      text: 'allow once',
    });

    expect(
      isDestructivePermission({
        request_id: 'p1',
        tool_call: { title: 'Run shell', rawInput: { cmd: 'rm -rf /tmp/foo' } },
        options: [],
      })
    ).toBe(true);
    expect(
      isDestructivePermission({
        request_id: 'p2',
        tool_call: { title: 'Read file', rawInput: { path: 'README.md' } },
        options: [],
      })
    ).toBe(false);

    const speech = formatTextForSpeech(
      'See [the docs](https://example.com/secret?a=1) and ```ts\nconst x = 1;\n```'
    );
    expect(speech).not.toContain('https://example.com');
    expect(speech).toContain('the docs');
    expect(speech).toContain('Code details are in the chat.');
  });

  it('DockedApprovals wires optionId, hides Always allow when omitted, and coerces typed Question answers', async () => {
    const onPerm = vi.fn().mockResolvedValue(undefined);
    const onQuestion = vi.fn().mockResolvedValue(undefined);

    render(
      <DockedApprovals
        workspace="/home/jason/gravity-well"
        permissions={[
          {
            request_id: 'perm_1',
            tool_call: { title: 'Run tests', kind: 'execute' },
            options: [
              { optionId: 'opt_once', name: 'Run once', kind: 'allow_once' },
              { optionId: 'opt_deny', name: 'Reject', kind: 'reject_once' },
            ],
          },
        ]}
        questions={[
          {
            request_id: 'q_1',
            message: 'Configure retries',
            requested_schema: {
              properties: {
                retries: { type: 'integer', title: 'Retry count', default: 2 },
                verbose: { type: 'boolean', title: 'Verbose logs', default: true },
              },
              required: ['retries'],
            },
          },
        ]}
        onResolvePermission={onPerm}
        onResolveQuestion={onQuestion}
      />
    );

    expect(screen.queryByText(/Always allow in project/i)).toBeNull();
    fireEvent.click(screen.getByRole('button', { name: 'Run once' }));
    await waitFor(() => expect(onPerm).toHaveBeenCalledWith('perm_1', 'allow_once', 'opt_once'));

    fireEvent.click(screen.getByRole('button', { name: 'Submit Answer' }));
    await waitFor(() =>
      expect(onQuestion).toHaveBeenCalledWith('q_1', 'accept', { retries: 2, verbose: true })
    );
    expect(screen.getByRole('button', { name: 'Cancel' })).toBeTruthy();
  });

  it('DiffView synthesizes old_string/new_string diffs and renders line counts', () => {
    const diff = extractToolDiff(undefined, {
      path: 'src/app.ts',
      old_string: 'const a = 1;\nconst b = 2;',
      new_string: 'const a = 1;\nconst b = 3;',
    });
    expect(diff).toBeTruthy();
    render(<DiffView diffText={diff!} />);
    expect(screen.getByText('src/app.ts')).toBeTruthy();
    expect(screen.getByText('+2')).toBeTruthy();
    expect(screen.getByText('-2')).toBeTruthy();
  });

  it('ActionsView manual Run now passes bypass_gate: true', async () => {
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
    vi.spyOn(client, 'listAgents').mockResolvedValue({ items: [] });
    vi.spyOn(client, 'listBundles').mockResolvedValue({ actions_enabled: true, items: [] });
    vi.spyOn(client, 'listActionRuns').mockResolvedValue({ items: [], total: 0, limit: 80, offset: 0 });
    vi.spyOn(client, 'listActionJobs').mockResolvedValue({
      actions_enabled: true,
      items: [
        {
          job_id: 'job_gated',
          name: 'Gated Check',
          description: '',
          enabled: true,
          trigger_type: 'cron',
          cron_expr: '0 7 * * *',
          timezone: 'UTC',
          run_at: null,
          misfire_policy: 'skip',
          cwd: '/tmp',
          add_dirs: [],
          prompt: 'Check',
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
    const triggerSpy = vi.spyOn(client, 'triggerActionJob').mockResolvedValue({} as never);

    render(
      <ActionsView
        client={client}
        defaultCwd="/tmp"
        refreshSignal={0}
        onContinueInChat={() => {}}
        onStartChatWithAgent={() => {}}
      />
    );

    fireEvent.click(screen.getByRole('tab', { name: /Jobs/i }));
    await waitFor(() => expect(screen.getByText('Gated Check')).toBeTruthy());
    fireEvent.click(screen.getByRole('button', { name: /Run now/i }));
    await waitFor(() =>
      expect(triggerSpy).toHaveBeenCalledWith('job_gated', { bypass_gate: true })
    );
  });

  it('ActionsView Inbox run cards render as native buttons and open ActionRunDetailModal on activation', async () => {
    const client = new GatewayClient('tok');
    const inboxRun = {
      run_id: 'run_inbox_1',
      job_id: 'job_digest',
      job_name: 'Morning Digest',
      trigger_source: 'schedule',
      status: 'completed',
      attention_level: 'attention' as const,
      attention_reason: 'New findings',
      session_id: null,
      model: 'gemini-helium',
      thought_level: 'low',
      gate_exit_code: 0,
      summary: '3 pull requests need review',
      changed_from_previous: true,
      has_diff: true,
      error_code: null,
      error_message: null,
      tokens_used: 1200,
      tool_call_count: 2,
      duration_ms: 4200,
      is_read: false,
      is_starred: true,
      is_archived: false,
      snoozed_until: null,
      started_at: '2026-12-28T10:00:00Z',
      finished_at: '2026-12-28T10:00:04Z',
      report_markdown: 'Detailed morning digest report body.',
    };
    vi.spyOn(client, 'getActionSummary').mockResolvedValue({
      actions_enabled: true,
      unread_inbox: 1,
      attention_count: 1,
      active_runs: 0,
      awaiting_approval: 0,
      issues_count: 0,
      broken_jobs_count: 0,
      unread_errors_count: 0,
      enabled_jobs: 1,
      total_jobs: 1,
      latest_run_id: inboxRun.run_id,
      latest_run_at: inboxRun.started_at,
    });
    vi.spyOn(client, 'listAgents').mockResolvedValue({ items: [] });
    vi.spyOn(client, 'listBundles').mockResolvedValue({ actions_enabled: true, items: [] });
    vi.spyOn(client, 'listActionRuns').mockResolvedValue({
      items: [inboxRun],
      total: 1,
      limit: 80,
      offset: 0,
    });
    const getRunSpy = vi.spyOn(client, 'getActionRun').mockResolvedValue(inboxRun);
    vi.spyOn(client, 'updateActionRun').mockResolvedValue({ ...inboxRun, is_read: true });

    render(
      <ActionsView
        client={client}
        defaultCwd="/tmp"
        refreshSignal={0}
        onContinueInChat={() => {}}
        onStartChatWithAgent={() => {}}
      />
    );

    const cardButton = await screen.findByRole('button', { name: /Morning Digest/i });
    expect(cardButton.tagName).toBe('BUTTON');
    expect(cardButton.getAttribute('type')).toBe('button');
    expect(cardButton.querySelector('div, p')).toBeNull();

    cardButton.focus();
    expect(document.activeElement).toBe(cardButton);
    fireEvent.click(cardButton);

    await waitFor(() => expect(getRunSpy).toHaveBeenCalledWith('run_inbox_1'));
    expect(await screen.findByText('Detailed morning digest report body.')).toBeTruthy();
  });

  it('ActionsView Issues run cards expose sibling detail and Retry buttons without nesting', async () => {
    const client = new GatewayClient('tok');
    const failedRun = {
      run_id: 'run_failed_1',
      job_id: 'job_backup',
      job_name: 'Nightly Backup',
      trigger_source: 'schedule',
      status: 'failed',
      attention_level: 'error' as const,
      attention_reason: 'Exit code 1',
      session_id: null,
      model: 'gemini-helium',
      thought_level: 'low',
      gate_exit_code: 1,
      summary: 'Backup failed',
      changed_from_previous: false,
      has_diff: false,
      error_code: 'ERR_TIMEOUT',
      error_message: 'Connection timed out while uploading archive',
      tokens_used: 300,
      tool_call_count: 1,
      duration_ms: 1500,
      is_read: true,
      is_starred: false,
      is_archived: false,
      snoozed_until: null,
      started_at: '2026-12-28T09:00:00Z',
      finished_at: '2026-12-28T09:00:02Z',
      report_markdown: 'Failure trace details for Nightly Backup.',
    };
    vi.spyOn(client, 'getActionSummary').mockResolvedValue({
      actions_enabled: true,
      unread_inbox: 0,
      attention_count: 0,
      active_runs: 0,
      awaiting_approval: 0,
      issues_count: 1,
      broken_jobs_count: 0,
      unread_errors_count: 1,
      enabled_jobs: 1,
      total_jobs: 1,
      latest_run_id: failedRun.run_id,
      latest_run_at: failedRun.started_at,
    });
    vi.spyOn(client, 'listAgents').mockResolvedValue({ items: [] });
    vi.spyOn(client, 'listBundles').mockResolvedValue({ actions_enabled: true, items: [] });
    vi.spyOn(client, 'listActionRuns').mockResolvedValue({ items: [], total: 0, limit: 80, offset: 0 });
    vi.spyOn(client, 'getActionIssues').mockResolvedValue({
      broken_jobs: [],
      failed_runs: [failedRun],
      total_issues: 1,
    });

    let resolveRetry!: (value: typeof failedRun) => void;
    const retrySpy = vi.spyOn(client, 'retryActionRun').mockImplementation(
      () =>
        new Promise((resolve) => {
          resolveRetry = resolve;
        })
    );
    const getRunSpy = vi.spyOn(client, 'getActionRun').mockResolvedValue(failedRun);

    render(
      <ActionsView
        client={client}
        defaultCwd="/tmp"
        refreshSignal={0}
        onContinueInChat={() => {}}
        onStartChatWithAgent={() => {}}
      />
    );

    fireEvent.click(screen.getByRole('tab', { name: /Issues/i }));

    const retryButton = await screen.findByRole('button', { name: 'Retry Nightly Backup' });
    const summaryButton = screen.getByRole('button', {
      name: /Nightly Backup.*Connection timed out/i,
    });

    expect(summaryButton.tagName).toBe('BUTTON');
    expect(summaryButton.getAttribute('type')).toBe('button');
    expect(summaryButton.querySelector('div, p, button')).toBeNull();
    expect(retryButton.tagName).toBe('BUTTON');
    expect(retryButton.getAttribute('type')).toBe('button');
    expect(summaryButton.contains(retryButton)).toBe(false);
    expect(retryButton.contains(summaryButton)).toBe(false);

    fireEvent.click(retryButton);
    expect(retryButton).toBeDisabled();
    expect(retrySpy).toHaveBeenCalledWith('run_failed_1');
    expect(getRunSpy).not.toHaveBeenCalled();

    resolveRetry(failedRun);
    await waitFor(() => expect(retryButton).not.toBeDisabled());

    fireEvent.click(summaryButton);
    await waitFor(() => expect(getRunSpy).toHaveBeenCalledWith('run_failed_1'));
    expect(await screen.findByText('Failure trace details for Nightly Backup.')).toBeTruthy();
  });

  it('GatewayWsManager enters auth_failed on HTTP 403 ticket mint failure', async () => {
    const client = new GatewayClient('bad-token');
    vi.spyOn(client, 'mintWsTicket').mockRejectedValue(
      new GatewayApiError(403, 'forbidden', 'Invalid token')
    );
    const states: string[] = [];
    const mgr = new GatewayWsManager(client, {
      onStateChange: (s) => states.push(s),
    });
    mgr.start();
    await waitFor(() => expect(states).toContain('auth_failed'));
    mgr.stop();
  });

  it('formatModelFamilyLabel strips effort suffixes while preserving orchestrator variants', () => {
    expect(formatModelFamilyLabel('Gemini Helium (High)', 'gemini-helium')).toBe('Gemini Helium');
    expect(formatModelFamilyLabel('Gemini Helium (Low)', 'gemini-helium')).toBe('Gemini Helium');
    expect(formatModelFamilyLabel('Gemini 4 Neon (XHigh)', 'gemini-4-neon')).toBe('Gemini 4 Neon');
    expect(formatModelFamilyLabel('Orchestrator (Neon)', 'gemini-pro-orchestrator-neon')).toBe(
      'Orchestrator (Neon)'
    );
    expect(formatModelFamilyLabel('', 'gemini-helium')).toBe('gemini-helium');
  });
});
