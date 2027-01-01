import { useCallback, useEffect, useRef, useState } from 'react';
import {
  AlertCircle,
  CheckCircle2,
  ChevronDown,
  Eye,
  EyeOff,
  Loader2,
  Radio,
  X,
  XCircle,
} from 'lucide-react';
import { GatewayApiError, GatewayClient, storeToken } from '../api/client';
import type { GatewayCapabilities, HealthResponse, InfoResponse } from '../api/types';
import { verifyWsPreflight } from '../api/ws';
import { formatUserError } from '../utils/errors';
import { parseCredentialInput } from '../utils/pairing';
import { FormField } from './ui/FormField';
import { IconButton } from './IconButton';

type LegState = 'idle' | 'running' | 'verified' | 'failed';

interface LegStatus {
  state: LegState;
  detail?: string;
  error?: string;
  capabilities?: GatewayCapabilities;
}

interface OnboardingScreenProps {
  onConnected: (token: string, info: InfoResponse, health: HealthResponse) => void;
  authNotice?: string | null;
  onDismissAuthNotice?: () => void;
  initialPairingInput?: string | null;
}

const CAPABILITY_CHIPS: Array<{ key: keyof GatewayCapabilities; label: string; unavailable?: string }> = [
  { key: 'resume_session', label: 'Resume' },
  { key: 'load_session', label: 'History' },
  { key: 'elicitation', label: 'Questions' },
  { key: 'acp_rename', label: 'Rename' },
  { key: 'fork', label: 'Fork', unavailable: 'Fork unavailable' },
  { key: 'actions', label: 'Actions' },
];

function formatPairingRedeemError(err: unknown): string {
  if (err instanceof GatewayApiError) {
    if (err.status === 401) {
      return 'This pairing code is invalid, expired, or has already been used. Run python -m gravity_well_gateway.pairing on your host to generate a fresh link.';
    }
    if (err.status === 429) {
      return 'Too many failed pairing attempts. Wait a moment and try again with a fresh pairing code.';
    }
  }
  return formatUserError(
    err,
    'Could not redeem that pairing code. Check that the gateway is reachable and try again.'
  );
}

function formatTechnicalError(err: unknown, fallback: string): string {
  if (err instanceof GatewayApiError) {
    return `${err.status} ${err.code}: ${err.message}`;
  }
  if (err instanceof Error && err.message) {
    return err.message;
  }
  return fallback;
}

export function OnboardingScreen({
  onConnected,
  authNotice,
  onDismissAuthNotice,
  initialPairingInput,
}: OnboardingScreenProps) {
  const [credential, setCredential] = useState(() => initialPairingInput?.trim() || '');
  const [showToken, setShowToken] = useState(false);
  const [remember, setRemember] = useState(true);
  const [running, setRunning] = useState(false);
  const [statusMessage, setStatusMessage] = useState<string | null>(null);
  const [connectError, setConnectError] = useState<string | null>(null);
  const [detailsOpen, setDetailsOpen] = useState(false);

  const [pairingLeg, setPairingLeg] = useState<LegStatus>({ state: 'idle' });
  const [leg1, setLeg1] = useState<LegStatus>({ state: 'idle' });
  const [leg2, setLeg2] = useState<LegStatus>({ state: 'idle' });
  const [leg3, setLeg3] = useState<LegStatus>({ state: 'idle' });

  const autoConnectStartedRef = useRef<string | null>(null);
  const rememberRef = useRef(remember);
  rememberRef.current = remember;
  const onConnectedRef = useRef(onConnected);
  onConnectedRef.current = onConnected;

  const runConnect = useCallback(async (rawInput: string) => {
    const cleaned = rawInput.trim();
    if (!cleaned) return;

    setRunning(true);
    setConnectError(null);
    setStatusMessage('Checking credentials…');
    setPairingLeg({ state: 'idle' });
    setLeg1({ state: 'idle' });
    setLeg2({ state: 'idle' });
    setLeg3({ state: 'idle' });

    const parsed = parseCredentialInput(cleaned);
    if (parsed.kind === 'invalid_pairing') {
      setPairingLeg({ state: 'failed', error: parsed.error });
      setConnectError(parsed.error);
      setDetailsOpen(true);
      setStatusMessage(null);
      setRunning(false);
      return;
    }

    let resolvedToken: string;

    if (parsed.kind === 'pairing_code') {
      setStatusMessage('Redeeming one-time pairing code…');
      setPairingLeg({ state: 'running' });
      try {
        const t0 = performance.now();
        const unauthClient = new GatewayClient(null);
        const redeemed = await unauthClient.redeemPairingCode(parsed.code);
        const ms = Math.round(performance.now() - t0);
        const redeemedToken = (redeemed.token || '').trim();
        if (!redeemedToken) {
          throw new Error('Gateway returned an empty access token.');
        }
        resolvedToken = redeemedToken;
        setPairingLeg({
          state: 'verified',
          detail: `${redeemed.hostname || 'gateway'} · redeemed in ${ms} ms`,
        });
      } catch (err) {
        const friendly = formatPairingRedeemError(err);
        setPairingLeg({
          state: 'failed',
          error: formatTechnicalError(err, 'Pairing code redemption failed'),
        });
        setConnectError(friendly);
        setDetailsOpen(true);
        setStatusMessage(null);
        setRunning(false);
        return;
      }
    } else {
      resolvedToken = parsed.token;
    }

    const probeClient = new GatewayClient(resolvedToken);

    // Leg 1: Reachability, TLS & protocol validation
    setStatusMessage('Checking gateway reachability…');
    setLeg1({ state: 'running' });
    let health: HealthResponse;
    try {
      const t0 = performance.now();
      health = await probeClient.getHealth();
      const ms = Math.round(performance.now() - t0);
      if (health.status !== 'ok') {
        throw new Error(`Gateway health reported "${health.status}" (expected "ok").`);
      }
      if (health.protocol_version !== 1) {
        throw new Error(`Unsupported protocol version v${health.protocol_version} (expected v1).`);
      }
      setLeg1({
        state: 'verified',
        detail: `proto v${health.protocol_version} · agy ${health.agy_version} · ${ms} ms`,
      });
    } catch (err) {
      setLeg1({
        state: 'failed',
        error: formatTechnicalError(err, 'Gateway unreachable'),
      });
      setConnectError(
        formatUserError(
          err,
          'Unable to reach the Gravity Well gateway. Check that the service is running and reachable.'
        )
      );
      setDetailsOpen(true);
      setStatusMessage(null);
      setRunning(false);
      return;
    }

    // Leg 2: Auth & Capabilities
    setStatusMessage('Verifying authentication and capabilities…');
    setLeg2({ state: 'running' });
    let info: InfoResponse;
    try {
      const t0 = performance.now();
      info = await probeClient.getInfo();
      const ms = Math.round(performance.now() - t0);
      setLeg2({
        state: 'verified',
        detail: `${info.hostname} · ${info.default_cwd} · ${ms} ms`,
        capabilities: info.capabilities,
      });
    } catch (err) {
      setLeg2({
        state: 'failed',
        error: formatTechnicalError(err, 'Authentication failed'),
      });
      const friendly =
        err instanceof GatewayApiError && (err.status === 401 || err.status === 403)
          ? 'Your access token was rejected by the gateway. Check the token or generate a new one-time pairing link.'
          : formatUserError(err, 'Authentication with the gateway failed.');
      setConnectError(friendly);
      setDetailsOpen(true);
      setStatusMessage(null);
      setRunning(false);
      return;
    }

    // Leg 3: Single-use WS ticket & hello frame
    setStatusMessage('Verifying live WebSocket stream…');
    setLeg3({ state: 'running' });
    try {
      const { hello, latencyMs } = await verifyWsPreflight(probeClient);
      setLeg3({
        state: 'verified',
        detail: `ticket OK · cursor #${hello.latest_cursor} · ${latencyMs} ms`,
      });
      setStatusMessage(null);
      setRunning(false);
      storeToken(resolvedToken, rememberRef.current);
      onConnectedRef.current(resolvedToken, info, health);
    } catch (err) {
      setLeg3({
        state: 'failed',
        error: formatTechnicalError(err, 'WebSocket stream verification failed'),
      });
      setConnectError(
        'Connected to the gateway, but the live WebSocket stream failed to open. Check your reverse proxy WebSocket settings and try again.'
      );
      setDetailsOpen(true);
      setStatusMessage(null);
      setRunning(false);
    }
  }, []);

  useEffect(() => {
    const trimmed = initialPairingInput?.trim();
    if (!trimmed) return;
    if (autoConnectStartedRef.current === trimmed) return;
    autoConnectStartedRef.current = trimmed;
    setCredential(trimmed);
    void runConnect(trimmed);
  }, [initialPairingInput, runConnect]);

  function handleSubmit(e: React.SyntheticEvent<HTMLFormElement>) {
    e.preventDefault();
    if (!credential.trim() || running) return;
    void runConnect(credential);
  }

  const legs = [
    ...(pairingLeg.state !== 'idle'
      ? [{ num: '00', label: 'CODE REDEMPTION', sub: 'POST /api/pair/redeem', status: pairingLeg }]
      : []),
    { num: '01', label: 'REACHABILITY & TLS', sub: 'Checking gateway connection', status: leg1 },
    { num: '02', label: 'AUTH & CAPABILITIES', sub: 'Verifying access token', status: leg2 },
    { num: '03', label: 'LIVE STREAM TICKET', sub: 'Testing real-time updates', status: leg3 },
  ];

  return (
    <div className="min-h-full bg-chassis-void flex items-center justify-center p-4">
      <main className="w-full max-w-[440px]">
        <section
          aria-labelledby="brand-title"
          className="rounded-2xl bg-stratum-base border border-hairline p-6 shadow-2xl shadow-black/50"
        >
          <header className="flex items-center gap-3.5 mb-6">
            <div
              aria-hidden="true"
              className="w-10 h-10 rounded-xl bg-signal-cyan-dim border border-hairline flex items-center justify-center shrink-0"
            >
              <Radio className="w-5 h-5 text-signal-cyan" />
            </div>
            <div className="min-w-0">
              <h1
                id="brand-title"
                className="text-[17px] font-semibold tracking-tight text-ink-primary leading-tight"
              >
                Gravity Well
              </h1>
              <p className="font-mono text-xs text-ink-secondary mt-0.5 truncate">
                {window.location.origin} · Web Console
              </p>
            </div>
          </header>

          {authNotice && (
            <div
              role="alert"
              className="mb-5 rounded-xl bg-signal-crimson-dim border border-signal-crimson/40 px-3.5 py-2.5 flex items-start justify-between gap-2.5 text-xs text-signal-crimson"
            >
              <div className="flex items-start gap-2 min-w-0">
                <AlertCircle className="w-4 h-4 shrink-0 mt-0.5" />
                <p className="leading-relaxed">{authNotice}</p>
              </div>
              {onDismissAuthNotice && (
                <button
                  type="button"
                  onClick={onDismissAuthNotice}
                  aria-label="Dismiss notice"
                  className="shrink-0 p-0.5 rounded hover:bg-signal-crimson/15 text-signal-crimson"
                >
                  <X className="w-3.5 h-3.5" />
                </button>
              )}
            </div>
          )}

          <form onSubmit={handleSubmit} className="space-y-5">
            <div>
              <FormField
                label="Pairing code, link, or access token"
                labelClassName="block text-[11px] font-semibold uppercase tracking-wider text-ink-secondary mb-2"
                className="space-y-0"
              >
                {(field) => (
                  <div className="relative flex items-center">
                    <input
                      {...field}
                      type={showToken ? 'text' : 'password'}
                      value={credential}
                      onChange={(e) => {
                        setCredential(e.target.value);
                        setConnectError(null);
                        setPairingLeg({ state: 'idle' });
                        setLeg1({ state: 'idle' });
                        setLeg2({ state: 'idle' });
                        setLeg3({ state: 'idle' });
                      }}
                      placeholder="Paste pairing link, gwp_... code, or access token"
                      autoComplete="off"
                      spellCheck={false}
                      className="w-full h-11 rounded-xl bg-stratum-well border border-control-border focus:border-signal-cyan px-3.5 pr-11 font-mono text-[13px] text-ink-primary placeholder:text-ink-muted transition-colors"
                    />
                    <IconButton
                      size="md"
                      onClick={() => setShowToken((v) => !v)}
                      label={showToken ? 'Hide credential' : 'Show credential'}
                      aria-pressed={showToken}
                      className="absolute right-1.5 text-ink-secondary hover:text-ink-primary"
                    >
                      {showToken ? <EyeOff className="w-4 h-4" /> : <Eye className="w-4 h-4" />}
                    </IconButton>
                  </div>
                )}
              </FormField>
              <p className="mt-2 text-xs text-ink-secondary leading-relaxed">
                Run{' '}
                <code className="font-mono text-[11.5px] text-ink-primary bg-stratum-raised px-1.5 py-0.5 rounded">
                  python -m gravity_well_gateway.pairing
                </code>{' '}
                on your host for a one-time link.
              </p>
            </div>

            <label className="flex items-center gap-2.5 text-[13px] text-ink-secondary cursor-pointer select-none">
              <input
                type="checkbox"
                checked={remember}
                onChange={(e) => setRemember(e.target.checked)}
                className="w-4 h-4 accent-signal-cyan rounded cursor-pointer"
              />
              Remember token in this browser
            </label>

            {running && statusMessage && (
              <div
                role="status"
                aria-live="polite"
                className="flex items-center gap-2 text-xs text-ink-secondary"
              >
                <Loader2 className="w-3.5 h-3.5 animate-spin text-signal-cyan shrink-0" />
                <span>{statusMessage}</span>
              </div>
            )}

            {connectError && !running && (
              <div
                role="alert"
                className="rounded-xl bg-signal-crimson-dim border border-signal-crimson/40 px-3.5 py-2.5 flex items-start gap-2 text-xs text-signal-crimson"
              >
                <AlertCircle className="w-4 h-4 shrink-0 mt-0.5" />
                <p className="leading-relaxed">{connectError}</p>
              </div>
            )}

            <button
              type="submit"
              disabled={!credential.trim() || running}
              className="w-full py-2.5 px-5 rounded-full bg-signal-cyan hover:brightness-105 text-ink-inverse font-semibold text-sm tracking-tight transition-all disabled:opacity-45 flex items-center justify-center gap-2"
            >
              {running && <Loader2 className="w-4 h-4 animate-spin" />}
              {running ? 'Connecting…' : 'Connect'}
            </button>
          </form>

          <div className="mt-4 pt-3.5 border-t border-hairline">
            <button
              type="button"
              aria-expanded={detailsOpen}
              aria-controls="connection-details-panel"
              onClick={() => setDetailsOpen((v) => !v)}
              className="w-full flex items-center justify-between text-xs text-ink-secondary hover:text-ink-primary transition-colors py-0.5 rounded"
            >
              <span className="font-medium">Connection details</span>
              <ChevronDown
                className={`w-4 h-4 text-ink-muted transition-transform duration-200 ${
                  detailsOpen ? 'rotate-180' : ''
                }`}
              />
            </button>

            {detailsOpen && (
              <div id="connection-details-panel" className="mt-3 space-y-2">
                {legs.map((leg) => {
                  const borderColor =
                    leg.status.state === 'verified'
                      ? 'border-l-signal-emerald'
                      : leg.status.state === 'failed'
                        ? 'border-l-signal-crimson'
                        : leg.status.state === 'running'
                          ? 'border-l-signal-cyan'
                          : 'border-l-hairline-strong';

                  return (
                    <div
                      key={leg.num}
                      className={`rounded-[6px] bg-stratum-raised border border-hairline border-l-[3px] ${borderColor} px-3.5 py-2.5`}
                    >
                      <div className="flex items-center justify-between gap-2">
                        <div className="min-w-0">
                          <div className="text-[11px] font-mono uppercase tracking-wider text-ink-primary">
                            {leg.num === '00' ? `PAIRING · ${leg.label}` : `LEG ${leg.num} · ${leg.label}`}
                          </div>
                          <div className="text-[11px] font-mono text-ink-muted">{leg.sub}</div>
                        </div>
                        <div className="shrink-0">
                          {leg.status.state === 'running' && (
                            <Loader2 className="w-4 h-4 animate-spin text-signal-cyan" />
                          )}
                          {leg.status.state === 'verified' && (
                            <span className="inline-flex items-center gap-1 text-[11px] font-mono text-signal-emerald">
                              <CheckCircle2 className="w-3.5 h-3.5" /> VERIFIED
                            </span>
                          )}
                          {leg.status.state === 'failed' && (
                            <span className="inline-flex items-center gap-1 text-[11px] font-mono text-signal-crimson">
                              <XCircle className="w-3.5 h-3.5" /> FAILED
                            </span>
                          )}
                        </div>
                      </div>
                      {leg.status.detail && (
                        <div className="mt-1.5 text-[11px] font-mono text-ink-secondary tnum truncate">
                          {leg.status.detail}
                        </div>
                      )}
                      {leg.status.capabilities && (
                        <div className="mt-2 flex flex-wrap gap-1">
                          {CAPABILITY_CHIPS.map((chip) => {
                            const supported = Boolean(leg.status.capabilities?.[chip.key]);
                            return (
                              <span
                                key={String(chip.key)}
                                className={`px-2 py-0.5 rounded-full text-[10px] font-mono border ${
                                  supported
                                    ? 'bg-signal-emerald-dim/60 border-signal-emerald/30 text-signal-emerald'
                                    : 'bg-stratum-well border-hairline text-ink-muted'
                                }`}
                              >
                                {supported ? chip.label : chip.unavailable || `${chip.label} off`}
                              </span>
                            );
                          })}
                        </div>
                      )}
                      {leg.status.error && (
                        <div className="mt-2 rounded bg-signal-crimson-dim border border-signal-crimson/40 px-2.5 py-1.5 text-[11px] font-mono text-signal-crimson break-words">
                          {leg.status.error}
                        </div>
                      )}
                    </div>
                  );
                })}
              </div>
            )}
          </div>
        </section>
      </main>
    </div>
  );
}
