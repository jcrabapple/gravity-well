import { afterEach, describe, expect, it, vi } from 'vitest';
import { act, fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { GatewayApiError } from '../api/client';
import type { PendingPermission, PendingQuestion } from '../api/types';
import { DockedApprovals } from '../components/DockedApprovals';
import { VoiceModeOverlay } from '../components/VoiceModeOverlay';

describe('DockedApprovals submit-on-attempt validation and inline error recovery', () => {
  const sampleQuestion: PendingQuestion = {
    request_id: 'q-validate-1',
    message: 'Select target environments and retry limit before continuing.',
    requested_schema: {
      type: 'object',
      required: ['environments', 'max_retries', 'threshold'],
      properties: {
        environments: {
          type: 'array',
          title: 'Target Environments',
          minItems: 2,
          maxItems: 3,
          items: {
            type: 'string',
            enum: ['staging', 'canary', 'production', 'dr'],
            enumNames: ['Staging', 'Canary', 'Production', 'DR'],
          },
        },
        max_retries: {
          type: 'integer',
          title: 'Max Retries',
        },
        threshold: {
          type: 'number',
          title: 'Error Threshold',
        },
      },
    },
  };

  it('keeps Submit Answer enabled, reveals per-field inline errors, displays hints, and focuses the first invalid control', () => {
    const onResolveQuestion = vi.fn().mockResolvedValue(undefined);
    render(
      <DockedApprovals
        permissions={[]}
        questions={[sampleQuestion]}
        onResolvePermission={vi.fn()}
        onResolveQuestion={onResolveQuestion}
      />
    );

    // Constraint hints are displayed for multi-select and numeric fields
    expect(screen.getByText('Select 2–3 options')).toBeInTheDocument();
    expect(screen.getByText('Whole number')).toBeInTheDocument();
    expect(screen.getByText('Decimal number')).toBeInTheDocument();

    const submitBtn = screen.getByRole('button', { name: 'Submit Answer' });
    expect(submitBtn).not.toBeDisabled();

    // Clicking Submit Answer on untouched invalid form reveals inline errors and focuses first invalid control
    fireEvent.click(submitBtn);
    expect(onResolveQuestion).not.toHaveBeenCalled();

    const alerts = screen.getAllByRole('alert');
    expect(alerts.map((a) => a.textContent)).toEqual([
      'Select at least 2 options.',
      'This field is required.',
      'This field is required.',
    ]);
    const envGroup = screen.getByRole('group', { name: /target environments/i });
    const firstOptionBtn = within(envGroup).getByRole('button', { name: 'Staging' });
    expect(document.activeElement).toBe(firstOptionBtn);

    // Satisfy first field, leave second invalid with decimal -> focuses Max Retries input
    fireEvent.click(within(envGroup).getByRole('button', { name: 'Staging' }));
    fireEvent.click(within(envGroup).getByRole('button', { name: 'Canary' }));
    const retriesInput = screen.getByLabelText(/max retries/i);
    fireEvent.change(retriesInput, { target: { value: '2.5' } });
    fireEvent.click(submitBtn);

    expect(onResolveQuestion).not.toHaveBeenCalled();
    expect(document.activeElement).toBe(retriesInput);
    expect(screen.getByText('Enter a whole number.')).toBeInTheDocument();
  });

  it('displays formatted crimson alert with Retry on failed permission request and recovers on Retry', async () => {
    const onResolvePermission = vi
      .fn()
      .mockRejectedValueOnce(new TypeError('Failed to fetch'))
      .mockResolvedValueOnce(undefined);

    const perm: PendingPermission = {
      request_id: 'perm-err-1',
      tool_call: {
        title: 'Run database migration check',
        kind: 'shell',
        raw_input: 'npx prisma migrate status --schema=./prisma/schema.prisma',
      },
      options: [],
    };

    render(
      <DockedApprovals
        permissions={[perm]}
        questions={[]}
        onResolvePermission={onResolvePermission}
        onResolveQuestion={vi.fn()}
      />
    );

    fireEvent.click(screen.getByRole('button', { name: 'Allow once' }));

    await waitFor(() => {
      const alert = screen.getByRole('alert');
      expect(alert).toHaveTextContent(
        'Unable to reach the gateway. Check that the service is running and reachable.'
      );
      expect(alert.textContent).not.toMatch(/TypeError:/i);
    });

    fireEvent.click(screen.getByRole('button', { name: 'Retry' }));
    await waitFor(() => {
      expect(onResolvePermission).toHaveBeenCalledTimes(2);
    });
    expect(onResolvePermission).toHaveBeenLastCalledWith('perm-err-1', 'allow_once', undefined);
    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
  });

  it('displays formatted inline error with Retry on failed question submission, preserves draft answers, and clears on edit', async () => {
    const onResolveQuestion = vi
      .fn()
      .mockRejectedValueOnce(new GatewayApiError(503, 'unavailable', 'Gateway temporarily overloaded'))
      .mockResolvedValueOnce(undefined);

    const simpleQuestion: PendingQuestion = {
      request_id: 'q-err-1',
      message: 'Provide release tag',
      requested_schema: {
        type: 'object',
        required: ['tag'],
        properties: {
          tag: { type: 'string', title: 'Release Tag' },
        },
      },
    };

    render(
      <DockedApprovals
        permissions={[]}
        questions={[simpleQuestion]}
        onResolvePermission={vi.fn()}
        onResolveQuestion={onResolveQuestion}
      />
    );

    const tagInput = screen.getByLabelText(/release tag/i) as HTMLInputElement;
    fireEvent.change(tagInput, { target: { value: 'v2.4.0-rc1' } });
    fireEvent.click(screen.getByRole('button', { name: 'Submit Answer' }));

    await waitFor(() => {
      expect(screen.getByRole('alert')).toHaveTextContent(/Gateway temporarily overloaded/i);
    });
    // Preserves draft answers
    expect(tagInput.value).toBe('v2.4.0-rc1');

    // Retry succeeds with preserved answer
    fireEvent.click(screen.getByRole('button', { name: 'Retry' }));
    await waitFor(() => {
      expect(onResolveQuestion).toHaveBeenCalledTimes(2);
    });
    expect(onResolveQuestion).toHaveBeenLastCalledWith('q-err-1', 'accept', { tag: 'v2.4.0-rc1' });
    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
  });

  it('clears question submit error when the user edits a field', async () => {
    const onResolveQuestion = vi
      .fn()
      .mockRejectedValueOnce(new Error('Error: Gateway timeout\n    at fetch (client.ts:10)'));

    const simpleQuestion: PendingQuestion = {
      request_id: 'q-err-clear',
      message: 'Provide release tag',
      requested_schema: {
        type: 'object',
        required: ['tag'],
        properties: {
          tag: { type: 'string', title: 'Release Tag' },
        },
      },
    };

    render(
      <DockedApprovals
        permissions={[]}
        questions={[simpleQuestion]}
        onResolvePermission={vi.fn()}
        onResolveQuestion={onResolveQuestion}
      />
    );

    const tagInput = screen.getByLabelText(/release tag/i);
    fireEvent.change(tagInput, { target: { value: 'v1.0.0' } });
    fireEvent.click(screen.getByRole('button', { name: 'Submit Answer' }));

    await waitFor(() => {
      const alert = screen.getByRole('alert');
      expect(alert).toHaveTextContent('Gateway timeout');
      expect(alert.textContent).not.toContain('at fetch');
      expect(alert.textContent).not.toContain('Error:');
    });

    fireEvent.change(tagInput, { target: { value: 'v1.0.1' } });
    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
  });
});

describe('VoiceModeOverlay permission rejection recovery', () => {
  const originalSpeechRecognition = (window as unknown as Record<string, unknown>).SpeechRecognition;
  const originalWebkitSpeechRecognition = (window as unknown as Record<string, unknown>)
    .webkitSpeechRecognition;

  afterEach(() => {
    (window as unknown as Record<string, unknown>).SpeechRecognition = originalSpeechRecognition;
    (window as unknown as Record<string, unknown>).webkitSpeechRecognition =
      originalWebkitSpeechRecognition;
    vi.restoreAllMocks();
  });

  it('clears optimistic status, displays formatted error, and resumes listening when voice permission approval fails', async () => {
    class MockSpeechRecognition {
      static instances: MockSpeechRecognition[] = [];
      lang = 'en-US';
      interimResults = false;
      continuous = false;
      onresult: ((ev: { results: ArrayLike<{ isFinal: boolean; 0: { transcript: string } }> }) => void) | null = null;
      onerror: ((ev: { error: string }) => void) | null = null;
      onend: (() => void) | null = null;
      start = vi.fn();
      stop = vi.fn();
      abort = vi.fn();

      constructor() {
        MockSpeechRecognition.instances.push(this);
      }
    }

    (window as unknown as Record<string, unknown>).SpeechRecognition = MockSpeechRecognition;

    const onResolvePermission = vi
      .fn()
      .mockRejectedValueOnce(new TypeError('Failed to fetch'));

    const perm: PendingPermission = {
      request_id: 'perm-voice-1',
      tool_call: { title: 'Run pytest', kind: 'execute', raw_input: 'pytest' },
      options: [{ optionId: 'opt-1', name: 'Allow once', kind: 'allow_once' }],
    };

    render(
      <VoiceModeOverlay
        sessionTitle="Deploy Session"
        isAgentRunning={false}
        latestAgentText=""
        pendingPermissions={[perm]}
        onSendVoicePrompt={vi.fn().mockResolvedValue(undefined)}
        onResolvePermission={onResolvePermission}
        onClose={vi.fn()}
      />
    );

    const initialCount = MockSpeechRecognition.instances.length;
    expect(initialCount).toBeGreaterThan(0);
    const activeRec = MockSpeechRecognition.instances[initialCount - 1];

    await act(async () => {
      activeRec.onresult?.({
        results: [{ isFinal: true, 0: { transcript: 'allow once' } }],
      });
      activeRec.onend?.();
    });

    await waitFor(() => {
      expect(onResolvePermission).toHaveBeenCalledWith('perm-voice-1', 'allow_once', 'opt-1');
    });

    await waitFor(() => {
      expect(screen.getByRole('alert')).toHaveTextContent(
        'Unable to reach the gateway. Check that the service is running and reachable.'
      );
    });

    // No optimistic success confirmation shown
    expect(screen.queryByText(/Allowed once via voice/i)).not.toBeInTheDocument();

    // Listening resumed automatically for retry
    expect(MockSpeechRecognition.instances.length).toBeGreaterThan(initialCount);
    expect(screen.getByText(/Listening…/i)).toBeInTheDocument();
  });
});
