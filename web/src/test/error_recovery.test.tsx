import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { act, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { App } from '../App';
import {
  clearStoredToken,
  GatewayApiError,
  GatewayClient,
  getStoredToken,
  storeToken,
} from '../api/client';
import type { InfoResponse, SessionSnapshot } from '../api/types';
import { ActionsView } from '../components/actions/ActionsView';
import { ChatConsole } from '../components/ChatConsole';
import { ConfirmDialog } from '../components/ConfirmDialog';
import { SessionsPanel } from '../components/SessionsPanel';
import { SessionToolsDrawer } from '../components/SessionToolsDrawer';
import { SettingsView } from '../components/settings/SettingsView';

const SAMPLE_INFO: InfoResponse = {
  gateway_version: '4.0.2',
  agy_version: '1.8.0',
  acp_protocol_version: 1,
  hostname: 'aurora',
  default_cwd: '/home/operator/project',
  capabilities: {
    resume_session: true,
    load_session: true,
    elicitation: true,
    acp_rename: true,
    fork: true,
    actions: true,
  },
  default_config_options: [],
};

const SAMPLE_HEALTH = {
  status: 'ok',
  gateway_version: '4.0.2',
  agy_version: '1.8.0',
  protocol_version: 1,
};

function jsonResponse(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json' },
  });
}

class MockWebSocket {
  static instances: MockWebSocket[] = [];
  static OPEN = 1;
  readyState = MockWebSocket.OPEN;
  url: string;
  onopen: (() => void) | null = null;
  onmessage: ((ev: { data: string }) => void) | null = null;
  onerror: (() => void) | null = null;
  onclose: ((ev: { code: number; reason?: string }) => void) | null = null;

  constructor(url: string) {
    this.url = url;
    MockWebSocket.instances.push(this);
    queueMicrotask(() => {
      this.onopen?.();
    });
  }

  send = vi.fn();
  close = vi.fn();

  emitFrame(frame: Record<string, unknown>) {
    this.onmessage?.({ data: JSON.stringify(frame) });
  }
}

describe('Auth-safe bootstrap and console error recovery (App)', () => {
  const originalFetch = globalThis.fetch;
  const originalWebSocket = globalThis.WebSocket;

  beforeEach(() => {
    clearStoredToken();
    MockWebSocket.instances = [];
    window.history.replaceState(null, '', '/');
    globalThis.WebSocket = MockWebSocket as unknown as typeof WebSocket;
  });

  afterEach(() => {
    clearStoredToken();
    globalThis.fetch = originalFetch;
    globalThis.WebSocket = originalWebSocket;
    vi.restoreAllMocks();
  });

  it('preserves stored bearer token on 502 bootstrap error and recovers on Retry connection', async () => {
    storeToken('saved-secret-token', true);
    let infoCalls = 0;

    globalThis.fetch = vi.fn(async (input: RequestInfo | URL) => {
      const url = String(input);
      if (url.endsWith('/api/health')) {
        return jsonResponse(SAMPLE_HEALTH);
      }
      if (url.endsWith('/api/info')) {
        infoCalls += 1;
        if (infoCalls === 1) {
          return jsonResponse(
            { error: { code: 'bad_gateway', message: 'Upstream gateway restarting' } },
            502
          );
        }
        return jsonResponse(SAMPLE_INFO);
      }
      if (url.includes('/api/sessions')) {
        return jsonResponse({ items: [], total: 0 });
      }
      if (url.includes('/api/ws-ticket')) {
        return jsonResponse({ ticket: 'ws-tkt-1', expires_in: 60 });
      }
      return jsonResponse({});
    }) as typeof fetch;

    render(<App />);

    await waitFor(() => {
      expect(screen.getByText('Gateway unreachable')).toBeInTheDocument();
    });
    expect(screen.getByText(/Upstream gateway restarting/i)).toBeInTheDocument();
    expect(getStoredToken()).toBe('saved-secret-token');
    expect(localStorage.getItem('gw_bearer_token')).toBe('saved-secret-token');

    fireEvent.click(screen.getByRole('button', { name: /Retry connection/i }));

    await waitFor(() => {
      expect(screen.getByText(/aurora · Gravity Well/i)).toBeInTheDocument();
    });
    expect(getStoredToken()).toBe('saved-secret-token');
  });

  it('clears stored token on 401 bootstrap error and shows OnboardingScreen with auth notice', async () => {
    storeToken('expired-token', false);

    globalThis.fetch = vi.fn(async (input: RequestInfo | URL) => {
      const url = String(input);
      if (url.endsWith('/api/health')) {
        return jsonResponse(SAMPLE_HEALTH);
      }
      if (url.endsWith('/api/info')) {
        return jsonResponse(
          { error: { code: 'unauthorized', message: 'Invalid bearer token' } },
          401
        );
      }
      return jsonResponse({});
    }) as typeof fetch;

    render(<App />);

    await waitFor(() => {
      expect(screen.getByLabelText(/Pairing code, link, or access token/i)).toBeInTheDocument();
    });
    expect(getStoredToken()).toBeNull();
    expect(sessionStorage.getItem('gw_session_bearer_token')).toBeNull();
    expect(screen.getByRole('alert')).toHaveTextContent(/rejected|expired/i);
  });

  it('clears stored token on 403 bootstrap error and shows OnboardingScreen with 403 notice', async () => {
    storeToken('forbidden-token', true);

    globalThis.fetch = vi.fn(async (input: RequestInfo | URL) => {
      const url = String(input);
      if (url.endsWith('/api/health')) {
        return jsonResponse(SAMPLE_HEALTH);
      }
      if (url.endsWith('/api/info')) {
        return jsonResponse(
          { error: { code: 'forbidden', message: 'Token lacks scope' } },
          403
        );
      }
      return jsonResponse({});
    }) as typeof fetch;

    render(<App />);

    await waitFor(() => {
      expect(screen.getByLabelText(/Pairing code, link, or access token/i)).toBeInTheDocument();
    });
    expect(getStoredToken()).toBeNull();
    expect(screen.getByRole('alert')).toHaveTextContent(/403|permission/i);
  });

  it('publishes WebSocket error frames to the dismissible console alert banner with deduplication', async () => {
    storeToken('valid-token', true);

    globalThis.fetch = vi.fn(async (input: RequestInfo | URL) => {
      const url = String(input);
      if (url.endsWith('/api/health')) return jsonResponse(SAMPLE_HEALTH);
      if (url.endsWith('/api/info')) return jsonResponse(SAMPLE_INFO);
      if (url.includes('/api/sessions')) return jsonResponse({ items: [], total: 0 });
      if (url.includes('/api/ws-ticket')) return jsonResponse({ ticket: 'ws-tkt-2', expires_in: 60 });
      return jsonResponse({});
    }) as typeof fetch;

    render(<App />);

    await waitFor(() => {
      expect(MockWebSocket.instances.length).toBeGreaterThan(0);
    });

    const ws = MockWebSocket.instances[0];
    act(() => {
      ws.emitFrame({
        frame: 'error',
        code: 'stream_busy',
        message: 'Gateway temporarily unavailable while syncing session updates.',
      });
    });

    await waitFor(() => {
      expect(screen.getByRole('alert')).toHaveTextContent(
        'WebSocket stream error: Gateway temporarily unavailable while syncing session updates.'
      );
    });

    // Duplicate error frame increments counter instead of stacking banners
    act(() => {
      ws.emitFrame({
        frame: 'error',
        code: 'stream_busy',
        message: 'Gateway temporarily unavailable while syncing session updates.',
      });
    });

    expect(screen.getAllByRole('alert')).toHaveLength(1);
    expect(screen.getByRole('alert')).toHaveTextContent('(×2)');

    fireEvent.click(screen.getByRole('button', { name: 'Dismiss' }));
    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
  });

  it('keeps ConfirmDialog open with inline error when session rename fails and allows retry', async () => {
    storeToken('valid-token', true);
    let patchCalls = 0;

    globalThis.fetch = vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input);
      if (url.endsWith('/api/health')) return jsonResponse(SAMPLE_HEALTH);
      if (url.endsWith('/api/info')) return jsonResponse(SAMPLE_INFO);
      if (url.includes('/api/sessions/sess-1') && init?.method === 'PATCH') {
        patchCalls += 1;
        if (patchCalls === 1) {
          return jsonResponse(
            { error: { code: 'conflict', message: 'Session is locked by another process' } },
            409
          );
        }
        return jsonResponse({
          session_id: 'sess-1',
          title: 'Renamed Chat',
          cwd: '/home/operator/project',
          status: 'idle',
          is_live: true,
        });
      }
      if (url.includes('/api/sessions')) {
        return jsonResponse({
          items: [
            {
              session_id: 'sess-1',
              title: 'Original Chat',
              cwd: '/home/operator/project',
              status: 'idle',
              is_live: true,
              updated_at: '2026-12-28T20:00:00Z',
            },
          ],
          total: 1,
        });
      }
      if (url.includes('/api/ws-ticket')) return jsonResponse({ ticket: 'ws-tkt-3', expires_in: 60 });
      return jsonResponse({});
    }) as typeof fetch;

    render(<App />);

    await waitFor(() => {
      expect(screen.getAllByText('Original Chat').length).toBeGreaterThan(0);
    });

    fireEvent.click(screen.getByRole('button', { name: 'Session actions for Original Chat' }));
    fireEvent.click(screen.getByRole('menuitem', { name: 'Rename' }));

    const input = screen.getByPlaceholderText('Session title');
    fireEvent.change(input, { target: { value: 'Renamed Chat' } });
    fireEvent.click(screen.getByRole('button', { name: 'Save' }));

    await waitFor(() => {
      expect(screen.getByRole('alert')).toHaveTextContent('Session is locked by another process');
    });
    // Dialog remains open for immediate retry
    expect(screen.getByText('Rename Session')).toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: 'Save' }));

    await waitFor(() => {
      expect(screen.queryByText('Rename Session')).not.toBeInTheDocument();
    });
    expect(patchCalls).toBe(2);
  });
});

describe('ConfirmDialog async busy and inline error states', () => {
  it('disables submit while in flight and displays inline error on rejection', async () => {
    let rejectPromise!: (err: Error) => void;
    const onConfirm = vi.fn(
      () =>
        new Promise<void>((_, reject) => {
          rejectPromise = reject;
        })
    );
    const onCancel = vi.fn();

    render(
      <ConfirmDialog
        title="Delete Item"
        message="This cannot be undone."
        confirmLabel="Delete"
        destructive
        onConfirm={onConfirm}
        onCancel={onCancel}
      />
    );

    const submitBtn = screen.getByRole('button', { name: 'Delete' });
    fireEvent.click(submitBtn);

    expect(submitBtn).toBeDisabled();
    for (const cancelBtn of screen.getAllByRole('button', { name: 'Cancel' })) {
      expect(cancelBtn).toBeDisabled();
    }

    await act(async () => {
      rejectPromise(new GatewayApiError(500, 'server_error', 'Database busy'));
    });

    await waitFor(() => {
      expect(screen.getByRole('alert')).toHaveTextContent(/Database busy/i);
    });
    expect(submitBtn).not.toBeDisabled();
    expect(onCancel).not.toHaveBeenCalled();
  });
});

describe('ActionsView honest error states and Retry controls', () => {
  it('renders crimson error card instead of green all-clear when getActionIssues fails and retries cleanly', async () => {
    const client = new GatewayClient('tok');
    vi.spyOn(client, 'getActionSummary').mockResolvedValue({
      actions_enabled: true,
      unread_inbox: 0,
      attention_count: 0,
      awaiting_approval: 0,
      issues_count: 0,
      active_runs: 0,
      enabled_jobs: 1,
      total_jobs: 1,
      broken_jobs_count: 0,
      unread_errors_count: 0,
      latest_run_id: null,
      latest_run_at: null,
    });
    vi.spyOn(client, 'listActionRuns').mockResolvedValue({ items: [], total: 0, limit: 80, offset: 0 });
    vi.spyOn(client, 'listAgents').mockResolvedValue({ items: [] });
    vi.spyOn(client, 'listBundles').mockResolvedValue({ items: [], actions_enabled: true });

    const issuesSpy = vi
      .spyOn(client, 'getActionIssues')
      .mockRejectedValueOnce(new GatewayApiError(503, 'service_unavailable', 'Service Unavailable'))
      .mockResolvedValueOnce({ broken_jobs: [], failed_runs: [], total_issues: 0 });

    render(
      <ActionsView
        client={client}
        defaultCwd="/home/operator"
        refreshSignal={0}
        onContinueInChat={() => {}}
        onStartChatWithAgent={() => {}}
      />
    );

    fireEvent.click(screen.getByRole('tab', { name: /Issues/i }));

    await waitFor(() => {
      expect(screen.getByText('Unable to load action issues')).toBeInTheDocument();
    });
    expect(screen.queryByText(/All clear/i)).not.toBeInTheDocument();
    expect(screen.getByText(/503/i)).toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: /Retry Check/i }));

    await waitFor(() => {
      expect(screen.getByText(/All clear — no broken jobs or recent failed runs/i)).toBeInTheDocument();
    });
    expect(issuesSpy).toHaveBeenCalledTimes(2);
  });

  it('renders inline error cards with Retry for failed Inbox runs, Jobs, and Agents loads', async () => {
    const client = new GatewayClient('tok');
    vi.spyOn(client, 'getActionSummary').mockResolvedValue({
      actions_enabled: true,
      unread_inbox: 0,
      attention_count: 0,
      awaiting_approval: 0,
      issues_count: 0,
      active_runs: 0,
      enabled_jobs: 0,
      total_jobs: 0,
      broken_jobs_count: 0,
      unread_errors_count: 0,
      latest_run_id: null,
      latest_run_at: null,
    });
    vi.spyOn(client, 'listBundles').mockResolvedValue({ items: [], actions_enabled: true });
    vi.spyOn(client, 'listActionRuns').mockRejectedValue(
      new GatewayApiError(502, 'bad_gateway', 'Inbox unreachable')
    );
    vi.spyOn(client, 'listActionJobs').mockRejectedValue(
      new GatewayApiError(502, 'bad_gateway', 'Jobs unreachable')
    );
    vi.spyOn(client, 'listAgents').mockRejectedValue(
      new GatewayApiError(502, 'bad_gateway', 'Agents unreachable')
    );

    render(
      <ActionsView
        client={client}
        defaultCwd="/home/operator"
        refreshSignal={0}
        onContinueInChat={() => {}}
        onStartChatWithAgent={() => {}}
      />
    );

    await waitFor(() => {
      expect(screen.getByText('Unable to load action runs')).toBeInTheDocument();
    });
    expect(screen.queryByText(/No action runs/i)).not.toBeInTheDocument();

    fireEvent.click(screen.getByRole('tab', { name: /Jobs/i }));
    await waitFor(() => {
      expect(screen.getByText('Unable to load scheduled jobs')).toBeInTheDocument();
    });
    expect(screen.queryByText(/No scheduled Action jobs/i)).not.toBeInTheDocument();

    fireEvent.click(screen.getByRole('tab', { name: /Studio/i }));
    await waitFor(() => {
      expect(screen.getByText('Unable to load agents')).toBeInTheDocument();
    });
  });
});

describe('SessionsPanel error and pagination retry states', () => {
  it('shows error card with Retry instead of empty state when sessions fail to load', () => {
    const onRefresh = vi.fn();
    render(
      <SessionsPanel
        sessions={[]}
        loading={false}
        error="Gateway returned a temporary server error (502)."
        scope="all"
        searchQuery=""
        selectedCwd=""
        selectedSessionId={null}
        externalSessions={[]}
        onScopeChange={() => {}}
        onSearchChange={() => {}}
        onCwdChange={() => {}}
        onRefresh={onRefresh}
        onSelectSession={() => {}}
        onNewSession={() => {}}
        onRenameSession={() => {}}
        onTogglePin={() => {}}
        onToggleArchive={() => {}}
        onCloseSession={() => {}}
      />
    );

    expect(screen.getByText('Unable to load sessions')).toBeInTheDocument();
    expect(screen.queryByText('No matching sessions found.')).not.toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: 'Retry' }));
    expect(onRefresh).toHaveBeenCalledTimes(1);
  });

  it('shows inline pagination error with Retry when loadMoreError is set', () => {
    const onLoadMore = vi.fn();
    render(
      <SessionsPanel
        sessions={[
          {
            session_id: 's1',
            title: 'Session One',
            cwd: '/repo',
            status: 'idle',
            is_live: true,
            updated_at: '2026-12-28T20:00:00Z',
          },
        ]}
        loading={false}
        hasMore
        totalSessions={50}
        loadMoreError="Pagination timeout"
        scope="all"
        searchQuery=""
        selectedCwd=""
        selectedSessionId={null}
        externalSessions={[]}
        onScopeChange={() => {}}
        onSearchChange={() => {}}
        onCwdChange={() => {}}
        onRefresh={() => {}}
        onLoadMore={onLoadMore}
        onSelectSession={() => {}}
        onNewSession={() => {}}
        onRenameSession={() => {}}
        onTogglePin={() => {}}
        onToggleArchive={() => {}}
        onCloseSession={() => {}}
      />
    );

    expect(screen.getByText('Pagination timeout')).toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: 'Retry' }));
    expect(onLoadMore).toHaveBeenCalledTimes(1);
  });
});

describe('SessionToolsDrawer error states and Retry controls', () => {
  it('shows inline error with Retry instead of empty copy for subagents, artifacts, and search', async () => {
    const client = new GatewayClient('tok');
    vi.spyOn(client, 'listSubagents').mockRejectedValue(
      new GatewayApiError(500, 'err', 'Subagent index failed')
    );
    vi.spyOn(client, 'listArtifacts').mockRejectedValue(
      new GatewayApiError(500, 'err', 'Artifact store offline')
    );
    vi.spyOn(client, 'searchWorkspaceCode').mockRejectedValue(
      new GatewayApiError(500, 'err', 'Ripgrep failed')
    );

    render(
      <SessionToolsDrawer
        client={client}
        sessionId="sess-1"
        initialTab="subagents"
        onClose={() => {}}
      />
    );

    await waitFor(() => {
      expect(screen.getByText('Unable to load subagents')).toBeInTheDocument();
    });
    expect(screen.queryByText(/No child subagents/i)).not.toBeInTheDocument();

    fireEvent.click(screen.getByRole('tab', { name: /Artifacts/i }));
    await waitFor(() => {
      expect(screen.getByText('Unable to load artifacts')).toBeInTheDocument();
    });
    expect(screen.queryByText(/No brain\/ artifacts/i)).not.toBeInTheDocument();

    fireEvent.click(screen.getByRole('tab', { name: /Search/i }));
    const searchInput = screen.getByPlaceholderText(/ripgrep workspace code/i);
    fireEvent.change(searchInput, { target: { value: 'hello' } });
    fireEvent.submit(searchInput.closest('form')!);

    await waitFor(() => {
      expect(screen.getByText('Workspace search failed')).toBeInTheDocument();
    });
    expect(screen.queryByText(/No matches found/i)).not.toBeInTheDocument();
  });
});

describe('SettingsView Promise.allSettled rejection reporting', () => {
  it('reports failed sections with Retry when a Promise.allSettled branch rejects', async () => {
    const client = new GatewayClient('tok');
    vi.spyOn(client, 'getSettings').mockResolvedValue({
      settings: { general: {} },
      gateway_prefs: {},
      allowlist: [],
    });
    vi.spyOn(client, 'getCliSettings').mockRejectedValue(
      new GatewayApiError(503, 'cli_unavailable', 'CLI config unreachable')
    );
    const listModelsSpy = vi
      .spyOn(client, 'listModels')
      .mockRejectedValueOnce(new GatewayApiError(503, 'models_unavailable', 'Models offline'))
      .mockResolvedValueOnce({ items: [] });

    render(<SettingsView client={client} info={SAMPLE_INFO} onDisconnect={() => {}} />);

    await waitFor(() => {
      expect(screen.getByRole('alert')).toHaveTextContent(
        /Failed to load: CLI settings, Models catalog/i
      );
    });

    fireEvent.click(screen.getByRole('button', { name: 'Retry' }));
    await waitFor(() => {
      expect(listModelsSpy).toHaveBeenCalledTimes(2);
    });
  });
});

describe('ChatConsole control error handling', () => {
  it('surfaces errors when cancelTurn, sendQueueItemNow, deleteQueueItem, and revokePermissionRule fail', async () => {
    const client = new GatewayClient('tok');
    vi.spyOn(client, 'listModels').mockResolvedValue({ items: [] });
    vi.spyOn(client, 'cancelTurn').mockRejectedValue(
      new GatewayApiError(500, 'cancel_failed', 'Could not interrupt worker')
    );
    vi.spyOn(client, 'sendQueueItemNow').mockRejectedValue(
      new GatewayApiError(500, 'queue_failed', 'Queue dispatch rejected')
    );
    vi.spyOn(client, 'deleteQueueItem').mockRejectedValue(
      new GatewayApiError(500, 'delete_failed', 'Queue removal rejected')
    );
    vi.spyOn(client, 'listPermissionRules').mockResolvedValue({
      items: [
        {
          rule_id: 'r-1',
          workspace_root: '/home/operator/project',
          tool_kind: 'execute',
          command_prefix: 'npm test',
        },
      ],
    });
    vi.spyOn(client, 'revokePermissionRule').mockRejectedValue(
      new GatewayApiError(500, 'revoke_failed', 'Rule revocation failed')
    );

    const session: SessionSnapshot = {
      session_id: 'sess-chat-1',
      title: 'Active Chat',
      cwd: '/home/operator/project',
      status: 'running',
      is_live: true,
      queue_paused: true,
      queued_followups: [
        { item_id: 'q-1', text: 'Follow up question', position: 0 },
      ],
    };

    render(
      <ChatConsole
        client={client}
        session={session}
        events={[]}
        streamState="live"
        latestCursor={1}
        onBack={() => {}}
        onSessionUpdated={() => {}}
        onRefreshEvents={() => {}}
      />
    );

    // 1. cancelTurn failure
    fireEvent.click(screen.getByRole('button', { name: 'Stop response' }));
    await waitFor(() => {
      expect(screen.getByText(/Could not interrupt worker/i)).toBeInTheDocument();
    });

    // 2. sendQueueItemNow failure
    fireEvent.click(screen.getByRole('button', { name: /Send now/i }));
    await waitFor(() => {
      expect(screen.getByText(/Queue dispatch rejected/i)).toBeInTheDocument();
    });

    // 3. deleteQueueItem failure
    fireEvent.click(screen.getByRole('button', { name: 'Remove queued prompt' }));
    await waitFor(() => {
      expect(screen.getByText(/Queue removal rejected/i)).toBeInTheDocument();
    });

    // 4. revokePermissionRule failure
    fireEvent.click(screen.getByRole('button', { name: 'Console actions' }));
    fireEvent.click(screen.getByRole('menuitem', { name: /Project Rules/i }));
    await waitFor(() => {
      expect(screen.getByRole('button', { name: 'Revoke' })).toBeInTheDocument();
    });
    fireEvent.click(screen.getByRole('button', { name: 'Revoke' }));
    await waitFor(() => {
      expect(screen.getByRole('alert')).toHaveTextContent(/Rule revocation failed/i);
    });
  });
});
