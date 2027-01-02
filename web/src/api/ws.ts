import { GatewayApiError, type GatewayClient } from './client';
import type { GatewayEvent, StreamState } from './types';

export interface WsHelloFrame {
  frame: 'hello';
  gateway_version: string;
  agy_version: string;
  server_time: string;
  latest_cursor: number;
  capabilities?: Record<string, boolean>;
}

export interface WsCallbacks {
  onStateChange?: (state: StreamState, reconnectAttempt: number) => void;
  onHello?: (hello: WsHelloFrame) => void;
  onEvent?: (event: GatewayEvent) => void;
  onResyncRequired?: (info: { after: number; min_cursor_retained: number; latest_cursor: number }) => void;
  onErrorFrame?: (info: { code?: string; message?: string }) => void;
}

export function buildWsUrl(path: string, params: Record<string, string | number | undefined>): string {
  const proto = window.location.protocol === 'https:' ? 'wss:' : 'ws:';
  const url = new URL(path, `${proto}//${window.location.host}`);
  for (const [k, v] of Object.entries(params)) {
    if (v !== undefined && v !== '') {
      url.searchParams.set(k, String(v));
    }
  }
  return url.toString();
}

export class GatewayWsManager {
  private client: GatewayClient;
  private callbacks: WsCallbacks;
  private ws: WebSocket | null = null;
  private closed = false;
  private generation = 0;
  private cursor = 0;
  private retryMs = 1000;
  private reconnectAttempt = 0;
  private lastNotifiedAttempt = 0;
  private reconnectTimer: number | null = null;
  private pingTimer: number | null = null;
  private state: StreamState = 'disconnected';
  private wakeListenersAttached = false;

  private readonly handleOnline = (): void => {
    if (this.closed) return;
    if (this.state === 'reconnecting' || this.state === 'disconnected') {
      this.reconnectNow();
    }
  };

  private readonly handleVisibilityChange = (): void => {
    if (this.closed) return;
    if (typeof document !== 'undefined' && document.visibilityState !== 'visible') return;
    if (this.state === 'reconnecting' || this.state === 'disconnected') {
      this.reconnectNow();
    }
  };

  constructor(client: GatewayClient, callbacks: WsCallbacks) {
    this.client = client;
    this.callbacks = callbacks;
  }

  getCursor(): number {
    return this.cursor;
  }

  getReconnectAttempt(): number {
    return this.reconnectAttempt;
  }

  setCursor(cursor: number): void {
    if (cursor > this.cursor) {
      this.cursor = cursor;
    }
  }

  resetCursor(cursor = 0): void {
    this.cursor = Math.max(0, cursor);
  }

  private setState(next: StreamState): void {
    if (this.state !== next || this.lastNotifiedAttempt !== this.reconnectAttempt) {
      this.state = next;
      this.lastNotifiedAttempt = this.reconnectAttempt;
      this.callbacks.onStateChange?.(next, this.reconnectAttempt);
    }
  }

  private attachWakeListeners(): void {
    if (this.wakeListenersAttached) return;
    if (typeof window !== 'undefined') {
      window.addEventListener('online', this.handleOnline);
    }
    if (typeof document !== 'undefined') {
      document.addEventListener('visibilitychange', this.handleVisibilityChange);
    }
    this.wakeListenersAttached = true;
  }

  private detachWakeListeners(): void {
    if (!this.wakeListenersAttached) return;
    if (typeof window !== 'undefined') {
      window.removeEventListener('online', this.handleOnline);
    }
    if (typeof document !== 'undefined') {
      document.removeEventListener('visibilitychange', this.handleVisibilityChange);
    }
    this.wakeListenersAttached = false;
  }

  private closeSocket(): void {
    if (this.ws) {
      this.ws.onclose = null;
      this.ws.onerror = null;
      this.ws.onmessage = null;
      this.ws.onopen = null;
      this.ws.close();
      this.ws = null;
    }
  }

  start(): void {
    this.closed = false;
    this.retryMs = 1000;
    this.reconnectAttempt = 0;
    this.generation += 1;
    this.attachWakeListeners();
    void this.connect(this.generation);
  }

  reconnectNow(): void {
    if (this.closed || this.state === 'auth_failed') return;
    this.clearTimers();
    this.closeSocket();
    this.retryMs = 1000;
    this.reconnectAttempt = Math.max(1, this.reconnectAttempt);
    this.generation += 1;
    void this.connect(this.generation);
  }

  stop(): void {
    this.closed = true;
    this.generation += 1;
    this.detachWakeListeners();
    this.clearTimers();
    this.closeSocket();
    this.reconnectAttempt = 0;
    this.setState('disconnected');
  }

  private clearTimers(): void {
    if (this.reconnectTimer !== null) {
      window.clearTimeout(this.reconnectTimer);
      this.reconnectTimer = null;
    }
    if (this.pingTimer !== null) {
      window.clearInterval(this.pingTimer);
      this.pingTimer = null;
    }
  }

  private scheduleReconnect(gen: number): void {
    if (this.closed || gen !== this.generation) return;
    this.reconnectAttempt += 1;
    this.setState('reconnecting');
    const jitter = Math.round(this.retryMs * Math.random() * 0.2);
    const delay = this.retryMs + jitter;
    this.retryMs = Math.min(this.retryMs * 2, 30000);
    this.reconnectTimer = window.setTimeout(() => {
      if (!this.closed && gen === this.generation) {
        void this.connect(gen);
      }
    }, delay);
  }

  private async connect(gen: number): Promise<void> {
    if (this.closed || gen !== this.generation) return;
    this.setState(this.cursor > 0 || this.reconnectAttempt > 0 ? 'reconnecting' : 'connecting');

    try {
      const { ticket } = await this.client.mintWsTicket();
      if (this.closed || gen !== this.generation) return;

      const wsUrl = buildWsUrl('/api/ws', {
        ticket,
        after: this.cursor > 0 ? this.cursor : undefined,
      });

      const ws = new WebSocket(wsUrl);
      this.ws = ws;

      ws.onopen = () => {
        if (this.closed || gen !== this.generation) {
          ws.close();
          return;
        }
        this.retryMs = 1000;
        this.reconnectAttempt = 0;
        ws.send(JSON.stringify({ frame: 'hello', client: 'gravity-well-web', version: '4.3.0' }));
        this.pingTimer = window.setInterval(() => {
          if (gen === this.generation && ws.readyState === WebSocket.OPEN) {
            ws.send(JSON.stringify({ frame: 'ping' }));
          }
        }, 25000);
      };

      ws.onmessage = (ev) => {
        if (this.closed || gen !== this.generation) return;
        try {
          const msg = JSON.parse(String(ev.data)) as Record<string, unknown>;
          const frame = msg.frame;
          if (frame === 'hello') {
            const hello = msg as unknown as WsHelloFrame;
            const latest = typeof hello.latest_cursor === 'number' ? hello.latest_cursor : 0;
            if (this.cursor > 0 && latest < this.cursor) {
              // Gateway restarted with a lower cursor epoch: reset & trigger full resync
              const prev = this.cursor;
              this.cursor = latest;
              this.setState('resynced');
              this.callbacks.onHello?.(hello);
              this.callbacks.onResyncRequired?.({
                after: prev,
                min_cursor_retained: 0,
                latest_cursor: latest,
              });
              return;
            }
            if (this.cursor === 0 && latest > 0) {
              this.cursor = latest;
            }
            this.setState(this.cursor >= latest ? 'live' : 'replaying');
            this.callbacks.onHello?.(hello);
          } else if (frame === 'event') {
            const event = msg as unknown as GatewayEvent;
            if (typeof event.cursor === 'number' && event.cursor > this.cursor) {
              this.cursor = event.cursor;
            }
            this.callbacks.onEvent?.(event);
          } else if (frame === 'replay_complete') {
            const latest = typeof msg.latest_cursor === 'number' ? msg.latest_cursor : 0;
            const after = typeof msg.after === 'number' ? msg.after : 0;
            if (after > latest) {
              this.cursor = latest;
              this.setState('resynced');
              this.callbacks.onResyncRequired?.({
                after,
                min_cursor_retained: 0,
                latest_cursor: latest,
              });
              return;
            }
            if (latest > this.cursor) {
              this.cursor = latest;
            }
            this.setState('live');
          } else if (frame === 'resync_required') {
            if (typeof msg.latest_cursor === 'number') {
              this.cursor = msg.latest_cursor;
            }
            this.setState('resynced');
            this.callbacks.onResyncRequired?.({
              after: Number(msg.after || 0),
              min_cursor_retained: Number(msg.min_cursor_retained || 0),
              latest_cursor: Number(msg.latest_cursor || 0),
            });
          } else if (frame === 'error') {
            this.callbacks.onErrorFrame?.({
              code: typeof msg.code === 'string' ? msg.code : undefined,
              message: typeof msg.message === 'string' ? msg.message : undefined,
            });
          }
        } catch {
          // ignore malformed frame
        }
      };

      ws.onerror = () => {
        // onclose handles backoff reconnect
      };

      ws.onclose = (ev) => {
        if (gen !== this.generation) return;
        this.clearTimers();
        this.ws = null;
        if (this.closed) return;
        if (ev.code === 4401 || ev.code === 4403) {
          this.reconnectAttempt = 0;
          this.setState('auth_failed');
          return;
        }
        this.scheduleReconnect(gen);
      };
    } catch (err) {
      if (this.closed || gen !== this.generation) return;
      if (err instanceof GatewayApiError && (err.status === 401 || err.status === 403)) {
        this.reconnectAttempt = 0;
        this.setState('auth_failed');
        return;
      }
      this.scheduleReconnect(gen);
    }
  }
}

/** One-shot Leg 3 pre-flight verification: mints a ticket and waits for the `hello` frame. */
export async function verifyWsPreflight(client: GatewayClient): Promise<{
  hello: WsHelloFrame;
  latencyMs: number;
}> {
  const t0 = performance.now();
  const { ticket } = await client.mintWsTicket();
  const wsUrl = buildWsUrl('/api/ws', { ticket });

  return new Promise((resolve, reject) => {
    const ws = new WebSocket(wsUrl);
    const timeout = window.setTimeout(() => {
      ws.close();
      reject(new Error('WebSocket hello timed out after 8s.'));
    }, 8000);

    ws.onmessage = (ev) => {
      try {
        const msg = JSON.parse(String(ev.data)) as Record<string, unknown>;
        if (msg.frame === 'hello') {
          window.clearTimeout(timeout);
          const latencyMs = Math.round(performance.now() - t0);
          ws.close();
          resolve({ hello: msg as unknown as WsHelloFrame, latencyMs });
        }
      } catch {
        // wait for hello
      }
    };

    ws.onerror = () => {
      window.clearTimeout(timeout);
      reject(new Error('WebSocket upgrade failed.'));
    };

    ws.onclose = (ev) => {
      window.clearTimeout(timeout);
      if (ev.code !== 1000 && ev.code !== 1005) {
        reject(new Error(ev.reason || `WebSocket closed (${ev.code}).`));
      }
    };
  });
}
