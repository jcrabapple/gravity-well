import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';
import { GatewayClient } from '../api/client';
import type { ActionJob } from '../api/types';
import { ActionJobEditorModal } from '../components/actions/ActionJobEditorModal';

function makeExistingJob(overrides: Partial<ActionJob> = {}): ActionJob {
  return {
    job_id: 'job_existing',
    name: 'Legacy Audit',
    description: 'Older job',
    enabled: true,
    trigger_type: 'cron',
    cron_expr: '0 7 * * *',
    timezone: 'America/New_York',
    run_at: null,
    misfire_policy: 'skip',
    cwd: '/workspace/legacy',
    add_dirs: [],
    prompt: 'Summarize open PRs',
    agent: 'legacy-agent',
    model: 'legacy-deprecated-model',
    thought_level: 'medium',
    session_mode: 'ephemeral',
    permission_policy: 'auto_sandbox',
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
    ...overrides,
  };
}

describe('ActionJobEditorModal catalog pickers and pre-submit guards', () => {
  it('loads models via client.listModels(), defaults new jobs to host default model, and does not hardcode gemini-helium', async () => {
    const client = new GatewayClient('tok');
    vi.spyOn(client, 'listModels').mockResolvedValue({
      default_model_id: 'gemini-2.5-pro',
      gateway_default_model: 'gemini-2.5-pro',
      items: [
        {
          model_id: 'gemini-2.5-pro-high',
          display_name: 'Gemini 2.5 Pro (High)',
          family: 'gemini-2.5-pro',
          is_default: true,
        },
        {
          model_id: 'gemini-2.5-pro-low',
          display_name: 'Gemini 2.5 Pro (Low)',
          family: 'gemini-2.5-pro',
        },
        {
          model_id: 'claude-sonnet-4',
          display_name: 'Claude Sonnet 4',
          family: 'claude-sonnet-4',
        },
      ],
    });
    vi.spyOn(client, 'previewCron').mockResolvedValue({
      cron_expr: '0 7 * * *',
      timezone: 'America/New_York',
      next_runs: ['2026-12-01T12:00:00Z'],
    });
    const createSpy = vi.spyOn(client, 'createActionJob').mockResolvedValue(
      makeExistingJob({ job_id: 'job_new', model: 'gemini-2.5-pro' })
    );

    render(
      <ActionJobEditorModal
        client={client}
        defaultCwd="/workspace"
        agents={[]}
        onClose={vi.fn()}
        onSaved={vi.fn()}
      />
    );

    const modelSelect = await screen.findByLabelText(/^model$/i);
    expect(modelSelect.tagName).toBe('SELECT');

    await waitFor(() => {
      expect(screen.getByRole('option', { name: 'Host default (Gemini 2.5 Pro)' })).toBeInTheDocument();
    });
    expect(screen.getByRole('option', { name: 'Gemini 2.5 Pro' })).toBeInTheDocument();
    expect(screen.getByRole('option', { name: 'Claude Sonnet 4' })).toBeInTheDocument();
    expect(screen.queryByRole('option', { name: /gemini-helium/i })).toBeNull();

    fireEvent.change(screen.getByLabelText(/job name/i), { target: { value: 'Morning Digest' } });
    fireEvent.change(screen.getByLabelText(/prompt instructions/i), {
      target: { value: 'Check overnight CI' },
    });
    fireEvent.click(screen.getByRole('button', { name: /create job/i }));

    await waitFor(() => expect(createSpy).toHaveBeenCalledTimes(1));
    expect(createSpy.mock.calls[0][0]).toMatchObject({
      model: 'gemini-2.5-pro',
    });
  });

  it('preserves saved deprecated model and agent when editing an existing job', async () => {
    const client = new GatewayClient('tok');
    vi.spyOn(client, 'listModels').mockResolvedValue({
      gateway_default_model: 'gemini-2.5-pro',
      items: [
        {
          model_id: 'gemini-2.5-pro',
          display_name: 'Gemini 2.5 Pro',
          family: 'gemini-2.5-pro',
        },
      ],
    });
    vi.spyOn(client, 'previewCron').mockResolvedValue({
      cron_expr: '0 7 * * *',
      timezone: 'America/New_York',
      next_runs: ['2026-12-01T12:00:00Z'],
    });
    const updateSpy = vi
      .spyOn(client, 'updateActionJob')
      .mockResolvedValue(makeExistingJob());

    render(
      <ActionJobEditorModal
        client={client}
        defaultCwd="/workspace"
        existingJob={makeExistingJob()}
        agents={[{ name: 'reviewer', slug: 'reviewer', display_name: 'Reviewer' }]}
        onClose={vi.fn()}
        onSaved={vi.fn()}
      />
    );

    await waitFor(() => {
      expect(screen.getByRole('option', { name: /legacy-deprecated-model/i })).toBeInTheDocument();
    });
    expect((screen.getByLabelText(/^model$/i) as HTMLSelectElement).value).toBe(
      'legacy-deprecated-model'
    );
    expect((screen.getByLabelText(/^agent$/i) as HTMLSelectElement).value).toBe('legacy-agent');

    fireEvent.click(screen.getByRole('button', { name: /save changes/i }));
    await waitFor(() => expect(updateSpy).toHaveBeenCalledTimes(1));
    expect(updateSpy.mock.calls[0][1]).toMatchObject({
      cwd: '/workspace/legacy',
      agent: 'legacy-agent',
      model: 'legacy-deprecated-model',
    });
  });

  it('falls back to manual model text input when listModels fails', async () => {
    const client = new GatewayClient('tok');
    vi.spyOn(client, 'listModels').mockRejectedValue(new Error('Catalog unreachable'));
    vi.spyOn(client, 'previewCron').mockResolvedValue({
      cron_expr: '0 7 * * *',
      timezone: 'America/New_York',
      next_runs: ['2026-12-01T12:00:00Z'],
    });
    const createSpy = vi
      .spyOn(client, 'createActionJob')
      .mockResolvedValue(makeExistingJob({ model: 'custom-model-v2' }));

    render(
      <ActionJobEditorModal
        client={client}
        defaultCwd="/workspace"
        agents={[]}
        onClose={vi.fn()}
        onSaved={vi.fn()}
      />
    );

    await waitFor(() => {
      expect(screen.getByLabelText(/^model$/i).tagName).toBe('INPUT');
    });
    expect(screen.getByText(/model catalog unavailable/i)).toBeInTheDocument();

    fireEvent.change(screen.getByLabelText(/job name/i), { target: { value: 'Fallback Job' } });
    fireEvent.change(screen.getByLabelText(/prompt instructions/i), {
      target: { value: 'Run checks' },
    });
    fireEvent.change(screen.getByLabelText(/^model$/i), {
      target: { value: 'custom-model-v2' },
    });
    fireEvent.click(screen.getByRole('button', { name: /create job/i }));

    await waitFor(() => expect(createSpy).toHaveBeenCalledTimes(1));
    expect(createSpy.mock.calls[0][0]).toMatchObject({
      model: 'custom-model-v2',
    });
  });

  it('blocks submission and disables Create Job when cron is invalid or blank', async () => {
    const client = new GatewayClient('tok');
    vi.spyOn(client, 'listModels').mockResolvedValue({
      gateway_default_model: 'gemini-2.5-pro',
      items: [],
    });
    vi.spyOn(client, 'previewCron').mockImplementation(async (expr: string) => {
      if (expr === '0 25 * * *') {
        throw new Error('Cron value 25 out of range [0..23]');
      }
      return {
        cron_expr: expr,
        timezone: 'America/New_York',
        next_runs: ['2026-12-01T12:00:00Z'],
      };
    });
    const createSpy = vi.spyOn(client, 'createActionJob');

    render(
      <ActionJobEditorModal
        client={client}
        defaultCwd="/workspace"
        agents={[]}
        onClose={vi.fn()}
        onSaved={vi.fn()}
      />
    );

    fireEvent.change(screen.getByLabelText(/job name/i), { target: { value: 'Morning Digest' } });
    fireEvent.change(screen.getByLabelText(/prompt instructions/i), {
      target: { value: 'Check overnight CI' },
    });

    const submitBtn = screen.getByRole('button', { name: /create job/i });
    expect(submitBtn).toBeEnabled();

    // Blank cron
    const cronInput = screen.getByLabelText(/5-field cron/i);
    fireEvent.change(cronInput, { target: { value: '   ' } });
    expect(screen.getByRole('alert')).toHaveTextContent(/cron expression is required/i);
    expect(submitBtn).toBeDisabled();

    // Invalid cron via previewCron
    fireEvent.change(cronInput, { target: { value: '0 25 * * *' } });
    await waitFor(() => {
      expect(screen.getByRole('alert')).toHaveTextContent(/cron value 25 out of range/i);
    });
    expect(submitBtn).toBeDisabled();

    // Even direct form submit must be blocked
    fireEvent.submit(submitBtn.closest('form')!);
    expect(createSpy).not.toHaveBeenCalled();

    // Fixing cron re-enables submit
    fireEvent.change(cronInput, { target: { value: '0 7 * * *' } });
    await waitFor(() => {
      expect(submitBtn).toBeEnabled();
    });
  });

  it('displays inline validation error and blocks submission when one-shot timestamp is cleared', async () => {
    const client = new GatewayClient('tok');
    vi.spyOn(client, 'listModels').mockResolvedValue({
      gateway_default_model: 'gemini-2.5-pro',
      items: [],
    });
    vi.spyOn(client, 'previewCron').mockResolvedValue({
      cron_expr: '0 7 * * *',
      timezone: 'America/New_York',
      next_runs: [],
    });
    const createSpy = vi.spyOn(client, 'createActionJob');

    render(
      <ActionJobEditorModal
        client={client}
        defaultCwd="/workspace"
        agents={[]}
        onClose={vi.fn()}
        onSaved={vi.fn()}
      />
    );

    fireEvent.change(screen.getByLabelText(/job name/i), { target: { value: 'One-Shot Check' } });
    fireEvent.change(screen.getByLabelText(/prompt instructions/i), {
      target: { value: 'Run once' },
    });
    fireEvent.click(screen.getByRole('button', { name: /^once$/i }));

    const runAtInput = screen.getByLabelText(/run at/i);
    const submitBtn = screen.getByRole('button', { name: /create job/i });
    expect(submitBtn).toBeEnabled();

    // Clear the datetime-local field
    fireEvent.change(runAtInput, { target: { value: '' } });
    expect(screen.getByRole('alert')).toHaveTextContent(/run date and time is required/i);
    expect(runAtInput).toHaveAttribute('aria-invalid', 'true');
    expect(submitBtn).toBeDisabled();

    fireEvent.submit(submitBtn.closest('form')!);
    expect(createSpy).not.toHaveBeenCalled();

    // Restore valid timestamp
    fireEvent.change(runAtInput, { target: { value: '2026-12-31T20:00' } });
    expect(screen.queryByRole('alert')).toBeNull();
    expect(submitBtn).toBeEnabled();
  });
});
