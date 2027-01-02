import React from 'react';
import { describe, expect, it, vi } from 'vitest';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { RefreshCw, Trash2, X } from 'lucide-react';
import { GatewayClient } from '../api/client';
import { IconButton } from '../components/IconButton';
import { NewSessionModal } from '../components/NewSessionModal';
import { StatusView } from '../components/StatusView';
import { ActionRunDetailModal } from '../components/actions/ActionRunDetailModal';
import { ActionsView } from '../components/actions/ActionsView';
import { SettingsView } from '../components/settings/SettingsView';
import { AgentStudioModal } from '../components/studio/AgentStudioModal';

describe('IconButton primitive', () => {
  it('sets aria-label, default title, type="button", decorative icon aria-hidden, and 24px minimum target classes', () => {
    const onClick = vi.fn();
    render(
      <IconButton label="Refresh runs" onClick={onClick}>
        <RefreshCw className="w-4 h-4" />
      </IconButton>
    );

    const btn = screen.getByRole('button', { name: 'Refresh runs' });
    expect(btn).toHaveAttribute('type', 'button');
    expect(btn).toHaveAttribute('aria-label', 'Refresh runs');
    expect(btn).toHaveAttribute('title', 'Refresh runs');
    expect(btn.className).toContain('min-h-6');
    expect(btn.className).toContain('min-w-6');
    expect(btn.className).toContain('inline-flex');
    expect(btn.className).toContain('items-center');
    expect(btn.className).toContain('justify-center');

    const svg = btn.querySelector('svg');
    expect(svg).not.toBeNull();
    expect(svg).toHaveAttribute('aria-hidden', 'true');

    fireEvent.click(btn);
    expect(onClick).toHaveBeenCalledTimes(1);
  });

  it('supports custom tooltip, disabled tooltip, size variants, ref forwarding, and ARIA state props', () => {
    const ref = React.createRef<HTMLButtonElement>();
    const { rerender } = render(
      <IconButton
        ref={ref}
        label="Delete skill lint"
        tooltip="Delete skill"
        size="sm"
        aria-pressed={true}
        aria-expanded={false}
        className="custom-ring"
      >
        <Trash2 className="w-3.5 h-3.5" />
      </IconButton>
    );

    const btn = screen.getByRole('button', { name: 'Delete skill lint' });
    expect(ref.current).toBe(btn);
    expect(btn).toHaveAttribute('title', 'Delete skill');
    expect(btn).toHaveAttribute('aria-pressed', 'true');
    expect(btn).toHaveAttribute('aria-expanded', 'false');
    expect(btn.className).toContain('min-h-6');
    expect(btn.className).toContain('min-w-6');
    expect(btn.className).toContain('min-h-7');
    expect(btn.className).toContain('min-w-7');
    expect(btn.className).toContain('custom-ring');

    rerender(
      <IconButton label="Dismiss banner" tooltip={false} size="lg" disabled>
        <X className="w-4 h-4" />
      </IconButton>
    );

    const disabledBtn = screen.getByRole('button', { name: 'Dismiss banner' });
    expect(disabledBtn).not.toHaveAttribute('title');
    expect(disabledBtn).toBeDisabled();
    expect(disabledBtn.className).toContain('min-h-10');
    expect(disabledBtn.className).toContain('min-w-10');
  });

  it('forwards callback refs to the underlying button element', () => {
    let buttonNode: HTMLButtonElement | null = null;
    const { unmount } = render(
      <IconButton
        ref={(node) => {
          buttonNode = node;
        }}
        label="Close dialog"
      >
        <X className="w-4 h-4" />
      </IconButton>
    );

    const btn = screen.getByRole('button', { name: 'Close dialog' });
    expect(buttonNode).toBe(btn);

    unmount();
    expect(buttonNode).toBeNull();
  });

  it('enforces required label prop at compile time', () => {
    // @ts-expect-error label is required on IconButton
    const invalidElement = <IconButton><X className="w-4 h-4" /></IconButton>;
    expect(invalidElement).toBeTruthy();
  });
});

describe('Migrated component icon-only buttons', () => {
  it('SettingsView exposes context-specific labels and >=24px targets for MCP and skill actions', async () => {
    const client = new GatewayClient('tok');
    vi.spyOn(client, 'getSettings').mockResolvedValue({
      settings: { general: { previewFeatures: false, enablePromptCompletion: false } },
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
        enableTerminalSandbox: false,
        allowNonWorkspaceAccess: false,
        useG1Credits: false,
        notifications: false,
        showTips: true,
        hideActiveItems: false,
      },
      allowlist: [],
    });
    vi.spyOn(client, 'listMcpServers').mockResolvedValue({
      items: [
        {
          name: 'open-knowledge',
          type: 'http',
          disabled: false,
          server_url: 'https://ok.local/mcp',
          env_keys: [],
        },
      ],
    });
    vi.spyOn(client, 'listSkills').mockResolvedValue({
      items: [
        {
          slug: 'lint-check',
          description: 'Run linter',
          content: '# Lint',
          editable: true,
        },
      ],
    });
    vi.spyOn(client, 'listRules').mockResolvedValue({
      items: [
        {
          slug: 'coding-style',
          filename: 'coding-style.md',
          content: '# Style',
          editable: true,
        },
      ],
    });

    render(
      <SettingsView
        client={client}
        info={{
          gateway_version: '4.0.2',
          agy_version: '1.5.15',
          acp_protocol_version: 1,
          hostname: 'aurora',
          default_cwd: '/home/jason',
          capabilities: {},
          default_config_options: [],
        }}
        onDisconnect={() => {}}
      />
    );

    fireEvent.click(screen.getByRole('tab', { name: 'MCP' }));
    const removeMcpBtn = await screen.findByRole('button', {
      name: 'Remove MCP server open-knowledge',
    });
    expect(removeMcpBtn.className).toContain('min-h-6');
    expect(removeMcpBtn.querySelector('svg')).toHaveAttribute('aria-hidden', 'true');

    fireEvent.click(screen.getByRole('tab', { name: /Skills & Rules/i }));
    const editSkillBtn = await screen.findByRole('button', { name: 'Edit skill lint-check' });
    const deleteSkillBtn = screen.getByRole('button', { name: 'Delete skill lint-check' });
    expect(editSkillBtn.className).toContain('min-h-6');
    expect(editSkillBtn.className).toContain('min-w-6');
    expect(deleteSkillBtn.className).toContain('min-h-6');
    expect(deleteSkillBtn.className).toContain('min-w-6');
    expect(editSkillBtn.querySelector('svg')).toHaveAttribute('aria-hidden', 'true');
    expect(deleteSkillBtn.querySelector('svg')).toHaveAttribute('aria-hidden', 'true');
  });

  it('ActionsView and ActionRunDetailModal expose accessible names on refresh and star buttons', async () => {
    const client = new GatewayClient('tok');
    vi.spyOn(client, 'listActionRuns').mockResolvedValue({
      items: [],
      total: 0,
      limit: 50,
      offset: 0,
    });
    vi.spyOn(client, 'listActionJobs').mockResolvedValue({
      actions_enabled: true,
      items: [],
    });
    vi.spyOn(client, 'listAgents').mockResolvedValue({ items: [] });
    vi.spyOn(client, 'getActionIssues').mockResolvedValue({
      broken_jobs: [],
      failed_runs: [],
      total_issues: 0,
    });

    render(
      <ActionsView
        client={client}
        defaultCwd="/home/jason"
        refreshSignal={0}
        onContinueInChat={() => {}}
        onStartChatWithAgent={() => {}}
      />
    );

    const refreshBtn = await screen.findByRole('button', { name: 'Refresh runs' });
    expect(refreshBtn.className).toContain('min-h-6');
    expect(refreshBtn.querySelector('svg')).toHaveAttribute('aria-hidden', 'true');

    vi.spyOn(client, 'getActionRun').mockResolvedValue({
      run_id: 'run-1',
      job_id: 'job-1',
      job_name: 'Nightly Checks',
      trigger_source: 'manual',
      status: 'completed',
      attention_level: 'normal',
      attention_reason: null,
      session_id: null,
      model: null,
      thought_level: null,
      gate_exit_code: null,
      summary: 'All clear',
      changed_from_previous: false,
      has_diff: false,
      error_code: null,
      error_message: null,
      tokens_used: 120,
      tool_call_count: 1,
      duration_ms: 60000,
      is_starred: false,
      is_read: false,
      is_archived: false,
      snoozed_until: null,
      started_at: '2026-12-28T00:00:00Z',
      finished_at: '2026-12-28T00:01:00Z',
      report_markdown: '# All clear',
    });

    render(
      <ActionRunDetailModal
        client={client}
        runId="run-1"
        onClose={() => {}}
        onUpdated={() => {}}
        onContinueInChat={() => {}}
      />
    );

    const starBtn = await screen.findByRole('button', { name: 'Star run' });
    expect(starBtn).toHaveAttribute('aria-pressed', 'false');
    expect(starBtn.className).toContain('min-h-6');
    expect(starBtn.querySelector('svg')).toHaveAttribute('aria-hidden', 'true');
  });

  it('NewSessionModal exposes accessible names and >=24px targets for add and remove directory buttons', async () => {
    const client = new GatewayClient('tok');
    vi.spyOn(client, 'listModels').mockResolvedValue({ items: [] });
    vi.spyOn(client, 'listProjects').mockResolvedValue({ items: [] });
    vi.spyOn(client, 'listAgents').mockResolvedValue({ items: [] });

    render(
      <NewSessionModal
        client={client}
        defaultCwd="/home/jason"
        defaultConfigOptions={[]}
        recentWorkspaces={[]}
        onClose={() => {}}
        onCreated={() => {}}
      />
    );

    const addDirInput = screen.getByPlaceholderText('/path/to/extra-dir');
    fireEvent.change(addDirInput, { target: { value: '/tmp/ref-repo' } });
    const addBtn = screen.getByRole('button', { name: 'Add extra directory' });
    expect(addBtn.className).toContain('min-h-6');
    fireEvent.click(addBtn);

    const removeBtn = await screen.findByRole('button', {
      name: 'Remove directory /tmp/ref-repo',
    });
    expect(removeBtn.className).toContain('min-h-6');
    expect(removeBtn.className).toContain('min-w-6');
    expect(removeBtn.querySelector('svg')).toHaveAttribute('aria-hidden', 'true');
  });

  it('StatusView exposes accessible names for refresh and clear log filter buttons', async () => {
    const client = new GatewayClient('tok');
    vi.spyOn(client, 'getObservatoryStatus').mockResolvedValue({
      checked_at: '2026-12-28T00:00:00Z',
      host: { cpu_percent: 2, ram_used_mb: 128, ram_total_mb: 1024 },
      external_sessions: [],
    });
    vi.spyOn(client, 'getUsage').mockResolvedValue({
      status: 'ok',
      groups: [],
    });
    vi.spyOn(client, 'getCredits').mockResolvedValue({
      status: 'ok',
      remaining_credits: 100,
    });
    vi.spyOn(client, 'getObservatoryLogs').mockResolvedValue({
      source: 'cli',
      file: '/var/log/gateway.log',
      lines: ['ready'],
    });

    render(<StatusView client={client} hostname="aurora" agyVersion="1.5.15" />);

    const refreshBtn = await screen.findByRole('button', { name: 'Refresh host status' });
    expect(refreshBtn.className).toContain('min-h-6');

    const logInput = screen.getByPlaceholderText(/Filter logs/i);
    fireEvent.change(logInput, { target: { value: 'error' } });
    const clearBtn = screen.getByRole('button', { name: 'Clear log filter' });
    expect(clearBtn.className).toContain('min-h-6');
    expect(clearBtn.className).toContain('min-w-6');
    expect(clearBtn.querySelector('svg')).toHaveAttribute('aria-hidden', 'true');
  });

  it('AgentStudioModal exposes accessible names and >=24px targets for Scope help and tip dismiss', async () => {
    const client = new GatewayClient('tok');
    vi.spyOn(client, 'listSkills').mockResolvedValue({ items: [] });
    vi.spyOn(client, 'listRules').mockResolvedValue({ items: [] });
    vi.spyOn(client, 'listMcpServers').mockResolvedValue({ items: [] });
    vi.spyOn(client, 'listProjects').mockResolvedValue({ items: [] });
    vi.spyOn(client, 'listModels').mockResolvedValue({ items: [] });

    render(
      <AgentStudioModal
        client={client}
        defaultCwd="/home/jason"
        onClose={() => {}}
        onSaved={() => {}}
      />
    );

    const helpBtn = screen.getByRole('button', { name: 'Scope help' });
    expect(helpBtn.className).toContain('min-h-6');
    expect(helpBtn.className).toContain('min-w-6');
    expect(helpBtn.querySelector('svg')).toHaveAttribute('aria-hidden', 'true');

    fireEvent.click(helpBtn);
    const dismissTipBtn = await screen.findByRole('button', { name: 'Dismiss tip' });
    expect(dismissTipBtn.className).toContain('min-h-6');
    expect(dismissTipBtn.className).toContain('min-w-6');
    fireEvent.click(dismissTipBtn);
    await waitFor(() =>
      expect(screen.queryByRole('button', { name: 'Dismiss tip' })).not.toBeInTheDocument()
    );
  });
});
