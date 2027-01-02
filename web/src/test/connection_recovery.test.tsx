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
import type { InfoResponse, SessionSnapshot, StreamState } from '../api/types';
import { GatewayWsManager } from '../api/ws';
import { ChatConsole } from '../components/ChatConsole';
import { ConnectionRecoveryBanner } from '../components/ConnectionRecoveryBanner';

const SAMPLE_INFO: InfoResponse = {
  gateway_version: '4.3.0',
  agy_version: '1.9.0',
  acp_protocol_version: 1,
  hostname: 'workstation-01',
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
  service: 'gravity-well-gateway',
  gateway_version: '4.3.0',
  agy_version: '1.9.0',
  protocol_version: 1,
  auth_required: true,
  uptime_seconds: 120,
};

const SAMPLE_SESSION: SessionSnapshot = {
  session_id: 'sess-1',
  title: 'Refactor WebSocket reconnect backoff',
  cwd: '/home/operator/project',
  is_live: true,
  status: 'idle',
  sandbox: true,
  config_options: [],
  pending_permissions: [],
  pending_questions: [],
  queued_followups: [],
  queue_paused: false,
  usage: { used: 42000, size: 100000 },
};

function jsonResponse(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json' },
  });
}

class ControlledWebSocket {
  static instances: ControlledWebSocket[] = [];
  static OPEN = 1;
  static CLOSED = 3;
  static autoOpen = false;

  readyState = ControlledWebSocket.OPEN;
  url: string;
  onopen: (() => void) | null = null;
  onmessage: ((ev: { data: string }) => void) | null = null;
  onerror: (() => void) | null = null;
  onclose: ((ev: { code: number; reason?: string }) => void) | null = null;

  constructor(url: string) {
    this.url = url;
    ControlledWebSocket.instances.push(this);
    if (ControlledWebSocket.autoOpen) {
      queueMicrotask(() => {
        this.onopen?.();
      });
    }
  }

  send = vi.fn();
  close = vi.fn(() => {
    this.readyState = ControlledWebSocket.CLOSED;
  });

  triggerOpen() {
    this.readyState = ControlledWebSocket.OPEN;
    this.onopen?.();
  }

  emitFrame(frame: Record<string, unknown>) {
    this.onmessage?.({ data: JSON.stringify(frame) });
  }

  triggerClose(code = 1006, reason = '') {
    this.readyState = ControlledWebSocket.CLOSED;
    this.onclose?.({ code, reason });
  }
}

async function flushMicrotasks(count = 6) {
  for (let i = 0; i < count; i += 1) {
    await Promise.resolve();
  }
}

describe('GatewayWsManager recovery, wake listeners, and auth_failed guards', () => {
  const originalWebSocket = globalThis.WebSocket;
  const originalVisibilityDescriptor = Object.getOwnPropertyDescriptor(document, 'visibilityState');

  function setVisibilityState(state: DocumentVisibilityState) {
    Object.defineProperty(document, 'visibilityState', {
      configurable: true,
      get: () => state,
    });
  }

  beforeEach(() => {
    vi.useFakeTimers();
    ControlledWebSocket.instances = [];
    ControlledWebSocket.autoOpen = false;
    globalThis.WebSocket = ControlledWebSocket as unknown as typeof WebSocket;
    setVisibilityState('visible');
  });

  afterEach(() => {
    vi.useRealTimers();
    globalThis.WebSocket = originalWebSocket;
    if (originalVisibilityDescriptor) {
      Object.defineProperty(document, 'visibilityState', originalVisibilityDescriptor);
    }
    vi.restoreAllMocks();
  });

  it('tracks reconnectAttempt, cancels backoff timer on reconnectNow(), resets backoff to 1000ms, and resets attempt on open', async () => {
    vi.spyOn(Math, 'random').mockReturnValue(0);
    const mintWsTicket = vi.fn().mockResolvedValue({ ticket: 'tkt-1', ttl_seconds: 60, expires_at: '' });
    const client = { mintWsTicket } as unknown as GatewayClient;
    const states: Array<{ state: StreamState; attempt: number }> = [];

    const mgr = new GatewayWsManager(client, {
      onStateChange: (state, attempt) => states.push({ state, attempt }),
    });

    mgr.start();
    await flushMicrotasks();
    expect(ControlledWebSocket.instances).toHaveLength(1);
    expect(states.at(-1)).toEqual({ state: 'connecting', attempt: 0 });

    // Open and go live
    ControlledWebSocket.instances[0].triggerOpen();
    ControlledWebSocket.instances[0].emitFrame({
      frame: 'hello',
      gateway_version: '4.3.0',
      agy_version: '1.9.0',
      server_time: '2027-01-01T00:00:00Z',
      latest_cursor: 10,
    });
    expect(states.at(-1)).toEqual({ state: 'live', attempt: 0 });

    // Drop #1 -> schedules 1000ms backoff (attempt 1)
    ControlledWebSocket.instances[0].triggerClose(1006);
    expect(states.at(-1)).toEqual({ state: 'reconnecting', attempt: 1 });
    expect(mgr.getReconnectAttempt()).toBe(1);

    // Advance 1000ms -> attempt 1 connects
    await vi.advanceTimersByTimeAsync(1000);
    await flushMicrotasks();
    expect(ControlledWebSocket.instances).toHaveLength(2);

    // Drop #2 -> schedules 2000ms backoff (attempt 2)
    ControlledWebSocket.instances[1].triggerClose(1006);
    expect(states.at(-1)).toEqual({ state: 'reconnecting', attempt: 2 });

    // Advance 2000ms -> attempt 2 connects
    await vi.advanceTimersByTimeAsync(2000);
    await flushMicrotasks();
    expect(ControlledWebSocket.instances).toHaveLength(3);

    // Drop #3 -> schedules 4000ms backoff (attempt 3)
    ControlledWebSocket.instances[2].triggerClose(1006);
    expect(states.at(-1)).toEqual({ state: 'reconnecting', attempt: 3 });

    // Call reconnectNow() immediately without waiting 4000ms
    mgr.reconnectNow();
    await flushMicrotasks();
    expect(ControlledWebSocket.instances).toHaveLength(4);

    // Advancing past the old 4000ms timer should NOT open a duplicate socket
    await vi.advanceTimersByTimeAsync(4000);
    await flushMicrotasks();
    expect(ControlledWebSocket.instances).toHaveLength(4);

    // If this socket fails, backoff should have been reset to 1000ms (not 8000ms)
    ControlledWebSocket.instances[3].triggerClose(1006);
    expect(states.at(-1)).toEqual({ state: 'reconnecting', attempt: 4 });
    await vi.advanceTimersByTimeAsync(999);
    await flushMicrotasks();
    expect(ControlledWebSocket.instances).toHaveLength(4);
    await vi.advanceTimersByTimeAsync(1);
    await flushMicrotasks();
    expect(ControlledWebSocket.instances).toHaveLength(5);

    // Successful open + hello resets attempt to 0 and enters live
    ControlledWebSocket.instances[4].triggerOpen();
    ControlledWebSocket.instances[4].emitFrame({
      frame: 'hello',
      gateway_version: '4.3.0',
      agy_version: '1.9.0',
      server_time: '2027-01-01T00:00:05Z',
      latest_cursor: 10,
    });
    expect(mgr.getReconnectAttempt()).toBe(0);
    expect(states.at(-1)).toEqual({ state: 'live', attempt: 0 });

    mgr.stop();
  });

  it('reconnects immediately on window online and document visibilitychange (visible) from reconnecting, and cleans up listeners on stop()', async () => {
    vi.spyOn(Math, 'random').mockReturnValue(0);
    const mintWsTicket = vi.fn().mockResolvedValue({ ticket: 'tkt-wake', ttl_seconds: 60, expires_at: '' });
    const client = { mintWsTicket } as unknown as GatewayClient;

    const mgr = new GatewayWsManager(client, {});
    mgr.start();
    await flushMicrotasks();
    expect(ControlledWebSocket.instances).toHaveLength(1);

    // Fail once -> waiting on backoff timer
    ControlledWebSocket.instances[0].triggerClose(1006);

    // Firing online reconnects immediately without advancing timers
    window.dispatchEvent(new Event('online'));
    await flushMicrotasks();
    expect(ControlledWebSocket.instances).toHaveLength(2);

    // Fail again -> waiting on backoff timer
    ControlledWebSocket.instances[1].triggerClose(1006);

    // visibilitychange to hidden should NOT reconnect
    setVisibilityState('hidden');
    document.dispatchEvent(new Event('visibilitychange'));
    await flushMicrotasks();
    expect(ControlledWebSocket.instances).toHaveLength(2);

    // visibilitychange to visible SHOULD reconnect immediately
    setVisibilityState('visible');
    document.dispatchEvent(new Event('visibilitychange'));
    await flushMicrotasks();
    expect(ControlledWebSocket.instances).toHaveLength(3);

    // Open and go live: wake events while live should NOT create duplicate sockets
    ControlledWebSocket.instances[2].triggerOpen();
    ControlledWebSocket.instances[2].emitFrame({
      frame: 'hello',
      gateway_version: '4.3.0',
      agy_version: '1.9.0',
      server_time: '2027-01-01T00:00:00Z',
      latest_cursor: 5,
    });
    window.dispatchEvent(new Event('online'));
    document.dispatchEvent(new Event('visibilitychange'));
    await flushMicrotasks();
    expect(ControlledWebSocket.instances).toHaveLength(3);

    // stop() detaches listeners: subsequent online/visibilitychange do nothing
    mgr.stop();
    window.dispatchEvent(new Event('online'));
    document.dispatchEvent(new Event('visibilitychange'));
    await flushMicrotasks();
    expect(ControlledWebSocket.instances).toHaveLength(3);
  });

  it('never retries from auth_failed on WS 4401/4403 or HTTP 403 even on wake events or reconnectNow()', async () => {
    const states: Array<{ state: StreamState; attempt: number }> = [];
    const mintWsTicket = vi.fn().mockResolvedValue({ ticket: 'tkt-auth', ttl_seconds: 60, expires_at: '' });
    const client = { mintWsTicket } as unknown as GatewayClient;

    const mgr = new GatewayWsManager(client, {
      onStateChange: (state, attempt) => states.push({ state, attempt }),
    });
    mgr.start();
    await flushMicrotasks();
    expect(ControlledWebSocket.instances).toHaveLength(1);

    // WS 4401 triggers auth_failed
    ControlledWebSocket.instances[0].triggerClose(4401, 'Unauthorized');
    expect(states.at(-1)).toEqual({ state: 'auth_failed', attempt: 0 });

    // Wake events, timers, and reconnectNow() must NOT open another socket
    window.dispatchEvent(new Event('online'));
    document.dispatchEvent(new Event('visibilitychange'));
    mgr.reconnectNow();
    await vi.advanceTimersByTimeAsync(60000);
    await flushMicrotasks();
    expect(ControlledWebSocket.instances).toHaveLength(1);
    mgr.stop();

    // HTTP 403 from mintWsTicket also triggers auth_failed with no retry
    const forbiddenClient = {
      mintWsTicket: vi.fn().mockRejectedValue(new GatewayApiError(403, 'forbidden', 'Forbidden')),
    } as unknown as GatewayClient;
    const states403: StreamState[] = [];
    const mgr403 = new GatewayWsManager(forbiddenClient, {
      onStateChange: (s) => states403.push(s),
    });
    mgr403.start();
    await flushMicrotasks();
    expect(states403.at(-1)).toBe('auth_failed');

    window.dispatchEvent(new Event('online'));
    document.dispatchEvent(new Event('visibilitychange'));
    mgr403.reconnectNow();
    await vi.advanceTimersByTimeAsync(60000);
    await flushMicrotasks();
    expect(forbiddenClient.mintWsTicket).toHaveBeenCalledTimes(1);
    mgr403.stop();
  });
});

describe('ConnectionRecoveryBanner component', () => {
  it.each<StreamState>(['live', 'connecting', 'replaying', 'resynced'])(
    'stays hidden during %s state',
    (state) => {
      const { container } = render(
        <ConnectionRecoveryBanner
          streamState={state}
          reconnectAttempt={0}
          hostname="workstation-01"
          onReconnectNow={vi.fn()}
          onSignInAgain={vi.fn()}
        />
      );
      expect(container.firstChild).toBeNull();
    }
  );

  it('renders amber status banner with attempt count, Reconnect now button, and 44px coarse touch target on reconnecting', () => {
    const onReconnectNow = vi.fn();
    render(
      <ConnectionRecoveryBanner
        streamState="reconnecting"
        reconnectAttempt={3}
        hostname="workstation-01"
        onReconnectNow={onReconnectNow}
        onSignInAgain={vi.fn()}
      />
    );

    const banner = screen.getByRole('status');
    expect(banner.className).toContain('bg-signal-amber-dim');
    expect(screen.getByText('Reconnecting to workstation-01...')).toBeInTheDocument();
    expect(
      screen.getByText('Live updates are paused (attempt 3). Cached chats stay readable.')
    ).toBeInTheDocument();

    const btn = screen.getByRole('button', { name: 'Reconnect now' });
    expect(btn.className).toContain('pointer-coarse:min-h-11');
    fireEvent.click(btn);
    expect(onReconnectNow).toHaveBeenCalledTimes(1);
  });

  it('renders amber status banner on disconnected', () => {
    const onReconnectNow = vi.fn();
    render(
      <ConnectionRecoveryBanner
        streamState="disconnected"
        reconnectAttempt={0}
        hostname="workstation-01"
        onReconnectNow={onReconnectNow}
        onSignInAgain={vi.fn()}
      />
    );

    expect(screen.getByRole('status')).toBeInTheDocument();
    expect(screen.getByText('Disconnected from workstation-01')).toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: 'Reconnect now' }));
    expect(onReconnectNow).toHaveBeenCalledTimes(1);
  });

  it('renders crimson alert banner with Sign in again button on auth_failed', () => {
    const onSignInAgain = vi.fn();
    render(
      <ConnectionRecoveryBanner
        streamState="auth_failed"
        reconnectAttempt={0}
        hostname="workstation-01"
        onReconnectNow={vi.fn()}
        onSignInAgain={onSignInAgain}
      />
    );

    const banner = screen.getByRole('alert');
    expect(banner.className).toContain('bg-signal-crimson-dim');
    expect(screen.getByText('Session expired for workstation-01')).toBeInTheDocument();

    const btn = screen.getByRole('button', { name: 'Sign in again' });
    expect(btn.className).toContain('pointer-coarse:min-h-11');
    fireEvent.click(btn);
    expect(onSignInAgain).toHaveBeenCalledTimes(1);
  });
});

describe('App shell recovery banner and ChatConsole popover actions', () => {
  const originalFetch = globalThis.fetch;
  const originalWebSocket = globalThis.WebSocket;

  beforeEach(() => {
    clearStoredToken();
    ControlledWebSocket.instances = [];
    ControlledWebSocket.autoOpen = true;
    window.history.replaceState(null, '', '/');
    globalThis.WebSocket = ControlledWebSocket as unknown as typeof WebSocket;
  });

  afterEach(() => {
    clearStoredToken();
    globalThis.fetch = originalFetch;
    globalThis.WebSocket = originalWebSocket;
    vi.restoreAllMocks();
  });

  it('shows amber banner on WS disconnect across App shell and reconnects immediately on Reconnect now', async () => {
    storeToken('valid-token', true);
    let ticketCalls = 0;

    globalThis.fetch = vi.fn(async (input: RequestInfo | URL) => {
      const url = String(input);
      if (url.endsWith('/api/health')) return jsonResponse(SAMPLE_HEALTH);
      if (url.endsWith('/api/info')) return jsonResponse(SAMPLE_INFO);
      if (url.includes('/api/sessions')) return jsonResponse({ items: [], total: 0 });
      if (url.includes('/api/ws-ticket')) {
        ticketCalls += 1;
        return jsonResponse({ ticket: `tkt-${ticketCalls}`, ttl_seconds: 60, expires_at: '' });
      }
      return jsonResponse({});
    }) as typeof fetch;

    render(<App />);

    await waitFor(() => {
      expect(ControlledWebSocket.instances.length).toBeGreaterThanOrEqual(1);
    });

    // Initially connecting -> banner hidden
    expect(screen.queryByRole('status')).not.toBeInTheDocument();

    // Go live -> banner still hidden
    act(() => {
      ControlledWebSocket.instances[0].emitFrame({
        frame: 'hello',
        gateway_version: '4.3.0',
        agy_version: '1.9.0',
        server_time: '2027-01-01T00:00:00Z',
        latest_cursor: 4,
      });
    });
    expect(screen.queryByRole('status')).not.toBeInTheDocument();

    // Disconnect -> amber banner appears with attempt 1
    act(() => {
      ControlledWebSocket.instances[0].triggerClose(1006);
    });

    await waitFor(() => {
      expect(screen.getByText('Reconnecting to workstation-01...')).toBeInTheDocument();
    });
    expect(
      screen.getByText('Live updates are paused (attempt 1). Cached chats stay readable.')
    ).toBeInTheDocument();

    // Banner remains visible across all four primary tabs (Chats, Actions, Status, Settings)
    for (const tabLabel of ['Actions', 'Status', 'Settings', 'Chats']) {
      const tabButtons = screen.getAllByRole('button', { name: tabLabel });
      fireEvent.click(tabButtons[0]);
      expect(screen.getByText('Reconnecting to workstation-01...')).toBeInTheDocument();
    }

    // Click Reconnect now -> mints a new ticket and opens a new WebSocket immediately
    fireEvent.click(screen.getByRole('button', { name: 'Reconnect now' }));

    await waitFor(() => {
      expect(ControlledWebSocket.instances.length).toBeGreaterThanOrEqual(2);
    });
  });

  it('shows crimson banner on WS 4403 and opens OnboardingScreen with expiration notice on Sign in again', async () => {
    storeToken('expiring-token', true);

    globalThis.fetch = vi.fn(async (input: RequestInfo | URL) => {
      const url = String(input);
      if (url.endsWith('/api/health')) return jsonResponse(SAMPLE_HEALTH);
      if (url.endsWith('/api/info')) return jsonResponse(SAMPLE_INFO);
      if (url.includes('/api/sessions')) return jsonResponse({ items: [], total: 0 });
      if (url.includes('/api/ws-ticket')) {
        return jsonResponse({ ticket: 'tkt-1', ttl_seconds: 60, expires_at: '' });
      }
      return jsonResponse({});
    }) as typeof fetch;

    render(<App />);

    await waitFor(() => {
      expect(ControlledWebSocket.instances.length).toBeGreaterThanOrEqual(1);
    });

    act(() => {
      ControlledWebSocket.instances[0].triggerClose(4403, 'Forbidden');
    });

    await waitFor(() => {
      expect(screen.getByText('Session expired for workstation-01')).toBeInTheDocument();
    });

    fireEvent.click(screen.getByRole('button', { name: 'Sign in again' }));

    await waitFor(() => {
      expect(screen.getByLabelText(/Pairing code, link, or access token/i)).toBeInTheDocument();
    });
    expect(getStoredToken()).toBeNull();
    expect(
      screen.getByText(/Your session for workstation-01 expired or no longer has permission/i)
    ).toBeInTheDocument();
  });

  it('shows crimson banner on HTTP 403 from /api/ws-ticket and opens OnboardingScreen on Sign in again', async () => {
    storeToken('forbidden-token', true);

    globalThis.fetch = vi.fn(async (input: RequestInfo | URL) => {
      const url = String(input);
      if (url.endsWith('/api/health')) return jsonResponse(SAMPLE_HEALTH);
      if (url.endsWith('/api/info')) return jsonResponse(SAMPLE_INFO);
      if (url.includes('/api/sessions')) return jsonResponse({ items: [], total: 0 });
      if (url.includes('/api/ws-ticket')) {
        return jsonResponse({ error: { code: 'forbidden', message: 'Token revoked' } }, 403);
      }
      return jsonResponse({});
    }) as typeof fetch;

    render(<App />);

    await waitFor(() => {
      expect(screen.getByText('Session expired for workstation-01')).toBeInTheDocument();
    });

    fireEvent.click(screen.getByRole('button', { name: 'Sign in again' }));

    await waitFor(() => {
      expect(screen.getByLabelText(/Pairing code, link, or access token/i)).toBeInTheDocument();
    });
    expect(getStoredToken()).toBeNull();
  });

  it('renders Reconnect now and Sign in again next to stream status inside ChatConsole settings popover', async () => {
    const client = {
      listModels: vi.fn().mockResolvedValue({ items: [] }),
      listSlashCommands: vi.fn().mockResolvedValue({ items: [] }),
      listRules: vi.fn().mockResolvedValue({ items: [] }),
    } as unknown as GatewayClient;

    const onReconnectNow = vi.fn();
    const onSignInAgain = vi.fn();

    const { rerender } = render(
      <ChatConsole
        client={client}
        session={SAMPLE_SESSION}
        events={[]}
        streamState="reconnecting"
        latestCursor={12}
        onReconnectNow={onReconnectNow}
        onSignInAgain={onSignInAgain}
        onSessionUpdated={vi.fn()}
        onRefreshEvents={vi.fn()}
      />
    );

    // Open the Model & Context Settings popover
    const settingsToggle = screen.getByTitle('Model and context settings');
    fireEvent.click(settingsToggle);

    expect(screen.getByText('RECONNECTING')).toBeInTheDocument();
    const reconnectBtn = screen.getByRole('button', { name: 'Reconnect now' });
    expect(reconnectBtn.className).toContain('pointer-coarse:min-h-11');
    fireEvent.click(reconnectBtn);
    expect(onReconnectNow).toHaveBeenCalledTimes(1);

    // Switch to auth_failed -> shows AUTH FAILED + Sign in again
    rerender(
      <ChatConsole
        client={client}
        session={SAMPLE_SESSION}
        events={[]}
        streamState="auth_failed"
        latestCursor={12}
        onReconnectNow={onReconnectNow}
        onSignInAgain={onSignInAgain}
        onSessionUpdated={vi.fn()}
        onRefreshEvents={vi.fn()}
      />
    );

    expect(screen.getByText('AUTH FAILED')).toBeInTheDocument();
    const signInBtn = screen.getByRole('button', { name: 'Sign in again' });
    expect(signInBtn.className).toContain('pointer-coarse:min-h-11');
    fireEvent.click(signInBtn);
    expect(onSignInAgain).toHaveBeenCalledTimes(1);
  });
});
