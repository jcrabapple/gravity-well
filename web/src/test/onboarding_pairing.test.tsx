import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { App } from '../App';
import { clearStoredToken, GatewayClient, getStoredToken } from '../api/client';
import type { HealthResponse, InfoResponse } from '../api/types';
import { OnboardingScreen } from '../components/OnboardingScreen';
import { extractAndScrubBootstrapPairing, parseCredentialInput } from '../utils/pairing';

const SAMPLE_HEALTH: HealthResponse = {
  status: 'ok',
  service: 'gravity-well-gateway',
  gateway_version: '4.2.0',
  agy_version: '1.0.0',
  protocol_version: 1,
  auth_required: true,
  uptime_seconds: 120,
};

const SAMPLE_INFO: InfoResponse = {
  gateway_version: '4.2.0',
  agy_version: '1.0.0',
  acp_protocol_version: 1,
  hostname: 'aurora',
  default_cwd: '/workspace',
  capabilities: {
    load_session: true,
    resume_session: true,
    fork: true,
    acp_rename: true,
    elicitation: true,
    actions: true,
  },
  default_config_options: [],
};

function jsonResponse(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json' },
  });
}

class MockWebSocket {
  static CONNECTING = 0;
  static OPEN = 1;
  static CLOSING = 2;
  static CLOSED = 3;

  readyState = MockWebSocket.CONNECTING;
  url: string;
  onopen: ((ev: unknown) => void) | null = null;
  onmessage: ((ev: unknown) => void) | null = null;
  onerror: ((ev: unknown) => void) | null = null;
  onclose: ((ev: unknown) => void) | null = null;
  private listeners: Record<string, Array<(ev: unknown) => void>> = {};

  constructor(url: string) {
    this.url = url;
    setTimeout(() => {
      this.readyState = MockWebSocket.OPEN;
      this.emit('open', {});
      this.emit('message', {
        data: JSON.stringify({
          frame: 'hello',
          gateway_version: '4.2.0',
          agy_version: '1.0.0',
          latest_cursor: 7,
          server_time: '2026-12-31T00:00:00Z',
        }),
      });
    }, 0);
  }

  addEventListener(type: string, fn: (ev: unknown) => void) {
    (this.listeners[type] ||= []).push(fn);
  }

  removeEventListener(type: string, fn: (ev: unknown) => void) {
    this.listeners[type] = (this.listeners[type] || []).filter((f) => f !== fn);
  }

  send() {
    // no-op
  }

  close() {
    this.readyState = MockWebSocket.CLOSED;
  }

  private emit(type: string, ev: unknown) {
    if (type === 'open') this.onopen?.(ev);
    if (type === 'message') this.onmessage?.(ev);
    if (type === 'error') this.onerror?.(ev);
    if (type === 'close') this.onclose?.(ev);
    for (const fn of this.listeners[type] || []) {
      fn(ev);
    }
  }
}

describe('Pairing credential parser & URL scrubbing', () => {
  const originalHref = window.location.href;

  afterEach(() => {
    window.history.replaceState(null, '', originalHref);
  });

  it('parses gravitywell://pair URIs, web pairing links, bare gwp_ codes, and raw tokens', () => {
    expect(
      parseCredentialInput(
        'gravitywell://pair?url=https%3A%2F%2Faurora.ts.net&code=gwp_abc123&name=aurora'
      )
    ).toEqual({ kind: 'pairing_code', code: 'gwp_abc123' });

    expect(parseCredentialInput('https://aurora.ts.net/?pair=gwp_web456')).toEqual({
      kind: 'pairing_code',
      code: 'gwp_web456',
    });

    expect(parseCredentialInput('https://aurora.ts.net/#pair=gwp_hash789')).toEqual({
      kind: 'pairing_code',
      code: 'gwp_hash789',
    });

    expect(parseCredentialInput('gwp_bare_code_xyz')).toEqual({
      kind: 'pairing_code',
      code: 'gwp_bare_code_xyz',
    });

    expect(parseCredentialInput('raw-bearer-token-999')).toEqual({
      kind: 'bearer_token',
      token: 'raw-bearer-token-999',
    });

    const missingCode = parseCredentialInput('gravitywell://pair?url=https%3A%2F%2Faurora.ts.net');
    expect(missingCode.kind).toBe('invalid_pairing');

    const barePrefix = parseCredentialInput('gwp_');
    expect(barePrefix.kind).toBe('invalid_pairing');
  });

  it('scrubs ?pair= and #pair= from window.location while preserving other params', () => {
    window.history.replaceState(null, '', '/?tab=status&pair=gwp_secret_code');
    const extracted = extractAndScrubBootstrapPairing();
    expect(extracted).toBe('gwp_secret_code');
    expect(window.location.search).toBe('?tab=status');
    expect(window.location.href).not.toContain('gwp_secret_code');

    window.history.replaceState(null, '', '/#pair=gwp_hash_secret');
    const extractedHash = extractAndScrubBootstrapPairing();
    expect(extractedHash).toBe('gwp_hash_secret');
    expect(window.location.hash).toBe('');
    expect(window.location.href).not.toContain('gwp_hash_secret');
  });
});

describe('GatewayClient.redeemPairingCode', () => {
  const originalFetch = globalThis.fetch;

  afterEach(() => {
    globalThis.fetch = originalFetch;
    vi.restoreAllMocks();
  });

  it('calls POST /api/pair/redeem without Authorization header and without firing onUnauthorized', async () => {
    const onUnauthorized = vi.fn();
    let capturedAuth: string | null = 'sentinel';
    let capturedBody = '';

    globalThis.fetch = vi.fn(async (_input: RequestInfo | URL, init?: RequestInit) => {
      const headers = new Headers(init?.headers);
      capturedAuth = headers.get('Authorization');
      capturedBody = String(init?.body || '');
      return jsonResponse({
        token: 'minted-bearer-token',
        hostname: 'aurora',
        gateway_version: '4.2.0',
        default_cwd: '/workspace',
      });
    }) as typeof fetch;

    const client = new GatewayClient('stale-token', onUnauthorized);
    const res = await client.redeemPairingCode('  gwp_12345  ');
    expect(res.token).toBe('minted-bearer-token');
    expect(capturedAuth).toBeNull();
    expect(JSON.parse(capturedBody)).toEqual({ code: 'gwp_12345' });
    expect(onUnauthorized).not.toHaveBeenCalled();
  });
});

describe('Unified OnboardingScreen & App ?pair= bootstrap', () => {
  const originalFetch = globalThis.fetch;
  const originalWebSocket = globalThis.WebSocket;
  const originalHref = window.location.href;

  beforeEach(() => {
    clearStoredToken();
    localStorage.clear();
    sessionStorage.clear();
    (globalThis as unknown as { WebSocket: typeof WebSocket }).WebSocket =
      MockWebSocket as unknown as typeof WebSocket;
  });

  afterEach(() => {
    globalThis.fetch = originalFetch;
    globalThis.WebSocket = originalWebSocket;
    window.history.replaceState(null, '', originalHref);
    clearStoredToken();
    vi.restoreAllMocks();
  });

  it('hides LEG 01-03 diagnostics by default and toggles them via Connection details', () => {
    render(<OnboardingScreen onConnected={vi.fn()} />);

    expect(screen.queryByText(/LEG 01/i)).not.toBeInTheDocument();
    expect(screen.queryByText(/Run Pre-Flight Check/i)).not.toBeInTheDocument();
    expect(screen.queryByText(/Save & Connect/i)).not.toBeInTheDocument();

    const toggle = screen.getByRole('button', { name: /Connection details/i });
    expect(toggle).toHaveAttribute('aria-expanded', 'false');

    fireEvent.click(toggle);
    expect(toggle).toHaveAttribute('aria-expanded', 'true');
    expect(screen.getByText(/LEG 01 · REACHABILITY & TLS/i)).toBeInTheDocument();
    expect(screen.getByText(/LEG 02 · AUTH & CAPABILITIES/i)).toBeInTheDocument();
    expect(screen.getByText(/LEG 03 · LIVE STREAM TICKET/i)).toBeInTheDocument();
  });

  it('redeems a gravitywell://pair URI, verifies all 3 legs, stores token, and connects in one click', async () => {
    const onConnected = vi.fn();
    const fetchCalls: Array<{ url: string; auth: string | null }> = [];

    globalThis.fetch = vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input);
      const auth = new Headers(init?.headers).get('Authorization');
      fetchCalls.push({ url, auth });

      if (url.endsWith('/api/pair/redeem')) {
        return jsonResponse({
          token: 'redeemed-token-123',
          hostname: 'aurora',
          gateway_version: '4.2.0',
          default_cwd: '/workspace',
        });
      }
      if (url.endsWith('/api/health')) return jsonResponse(SAMPLE_HEALTH);
      if (url.endsWith('/api/info')) return jsonResponse(SAMPLE_INFO);
      if (url.endsWith('/api/ws-ticket')) {
        return jsonResponse({ ticket: 'gwt_123', ttl_seconds: 30, expires_at: '2026-12-31T00:00:30Z' }, 201);
      }
      return jsonResponse({});
    }) as typeof fetch;

    render(<OnboardingScreen onConnected={onConnected} />);

    const input = screen.getByLabelText(/Pairing code, link, or access token/i);
    fireEvent.change(input, {
      target: {
        value: 'gravitywell://pair?url=https%3A%2F%2Faurora.ts.net&code=gwp_one_click_code&name=aurora',
      },
    });
    fireEvent.click(screen.getByRole('button', { name: /^Connect$/i }));

    await waitFor(() => {
      expect(onConnected).toHaveBeenCalledWith('redeemed-token-123', SAMPLE_INFO, SAMPLE_HEALTH);
    });

    expect(getStoredToken()).toBe('redeemed-token-123');
    expect(fetchCalls.map((c) => c.url)).toEqual([
      '/api/pair/redeem',
      '/api/health',
      '/api/info',
      '/api/ws-ticket',
    ]);
    expect(fetchCalls[0].auth).toBeNull();
    expect(fetchCalls[2].auth).toBe('Bearer redeemed-token-123');
  });

  it('connects in one click with a raw bearer token and respects Remember token checkbox', async () => {
    const onConnected = vi.fn();

    globalThis.fetch = vi.fn(async (input: RequestInfo | URL) => {
      const url = String(input);
      if (url.endsWith('/api/health')) return jsonResponse(SAMPLE_HEALTH);
      if (url.endsWith('/api/info')) return jsonResponse(SAMPLE_INFO);
      if (url.endsWith('/api/ws-ticket')) {
        return jsonResponse({ ticket: 'gwt_raw', ttl_seconds: 30, expires_at: '2026-12-31T00:00:30Z' }, 201);
      }
      return jsonResponse({});
    }) as typeof fetch;

    render(<OnboardingScreen onConnected={onConnected} />);

    fireEvent.change(screen.getByLabelText(/Pairing code, link, or access token/i), {
      target: { value: 'raw-gateway-token-abc' },
    });
    fireEvent.click(screen.getByLabelText(/Remember token in this browser/i));
    fireEvent.click(screen.getByRole('button', { name: /^Connect$/i }));

    await waitFor(() => {
      expect(onConnected).toHaveBeenCalledWith('raw-gateway-token-abc', SAMPLE_INFO, SAMPLE_HEALTH);
    });

    expect(sessionStorage.getItem('gw_session_bearer_token')).toBe('raw-gateway-token-abc');
    expect(localStorage.getItem('gw_bearer_token')).toBeNull();
  });

  it('shows expired/already-used hint and auto-expands Connection details on 401 pairing failure', async () => {
    const onConnected = vi.fn();

    globalThis.fetch = vi.fn(async (input: RequestInfo | URL) => {
      const url = String(input);
      if (url.endsWith('/api/pair/redeem')) {
        return jsonResponse(
          { error: { code: 'unauthorized', message: 'Invalid, expired, or already-used pairing code.' } },
          401
        );
      }
      return jsonResponse({});
    }) as typeof fetch;

    render(<OnboardingScreen onConnected={onConnected} />);

    fireEvent.change(screen.getByLabelText(/Pairing code, link, or access token/i), {
      target: { value: 'gwp_expired_code' },
    });
    fireEvent.click(screen.getByRole('button', { name: /^Connect$/i }));

    await waitFor(() => {
      expect(screen.getByRole('alert')).toHaveTextContent(/expired, or has already been used/i);
    });

    const toggle = screen.getByRole('button', { name: /Connection details/i });
    expect(toggle).toHaveAttribute('aria-expanded', 'true');
    expect(screen.getByText(/PAIRING · CODE REDEMPTION/i)).toBeInTheDocument();
    expect(screen.getByText(/LEG 01 · REACHABILITY & TLS/i)).toBeInTheDocument();
    expect(onConnected).not.toHaveBeenCalled();
  });

  it('App bootstraps /?pair=<code> by scrubbing URL immediately, redeeming, verifying, and opening the console', async () => {
    window.history.replaceState(null, '', '/?pair=gwp_bootstrap_live');
    let locationDuringRedeem = '';

    globalThis.fetch = vi.fn(async (input: RequestInfo | URL) => {
      const url = String(input);
      if (url.endsWith('/api/pair/redeem')) {
        locationDuringRedeem = window.location.href;
        return jsonResponse({
          token: 'bootstrapped-token-777',
          hostname: 'aurora',
          gateway_version: '4.2.0',
          default_cwd: '/workspace',
        });
      }
      if (url.endsWith('/api/health')) return jsonResponse(SAMPLE_HEALTH);
      if (url.endsWith('/api/info')) return jsonResponse(SAMPLE_INFO);
      if (url.endsWith('/api/ws-ticket')) {
        return jsonResponse({ ticket: 'gwt_boot', ttl_seconds: 30, expires_at: '2026-12-31T00:00:30Z' }, 201);
      }
      if (url.includes('/api/sessions')) return jsonResponse({ items: [], total: 0 });
      if (url.includes('/api/actions/summary')) {
        return jsonResponse({ unread_inbox: 0, issues_count: 0, awaiting_approval: 0 });
      }
      if (url.includes('/api/external-sessions')) return jsonResponse({ items: [] });
      return jsonResponse({});
    }) as typeof fetch;

    render(<App />);

    await waitFor(() => {
      expect(getStoredToken()).toBe('bootstrapped-token-777');
    });

    // URL was scrubbed before the network request even completed
    expect(locationDuringRedeem).not.toContain('pair=');
    expect(window.location.search).not.toContain('pair=');

    // Main console is now rendered (OnboardingScreen is gone)
    await waitFor(() => {
      expect(screen.queryByLabelText(/Pairing code, link, or access token/i)).not.toBeInTheDocument();
    });
  });
});
