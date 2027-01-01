import { useState } from 'react';
import { AlertCircle, CheckCircle2, Eye, EyeOff, Loader2, Radio, ShieldCheck, X, XCircle } from 'lucide-react';
import { GatewayApiError, GatewayClient, storeToken } from '../api/client';
import type { GatewayCapabilities, HealthResponse, InfoResponse } from '../api/types';
import { verifyWsPreflight, type WsHelloFrame } from '../api/ws';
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
}

const CAPABILITY_CHIPS: Array<{ key: keyof GatewayCapabilities; label: string; unavailable?: string }> = [
  { key: 'resume_session', label: 'Resume' },
  { key: 'load_session', label: 'History' },
  { key: 'elicitation', label: 'Questions' },
  { key: 'acp_rename', label: 'Rename' },
  { key: 'fork', label: 'Fork', unavailable: 'Fork unavailable' },
  { key: 'actions', label: 'Actions' },
];

export function OnboardingScreen({ onConnected, authNotice, onDismissAuthNotice }: OnboardingScreenProps) {
  const [token, setToken] = useState('');
  const [showToken, setShowToken] = useState(false);
  const [remember, setRemember] = useState(true);
  const [running, setRunning] = useState(false);

  const [leg1, setLeg1] = useState<LegStatus>({ state: 'idle' });
  const [leg2, setLeg2] = useState<LegStatus>({ state: 'idle' });
  const [leg3, setLeg3] = useState<LegStatus>({ state: 'idle' });

  const [verifiedData, setVerifiedData] = useState<{
    token: string;
    health: HealthResponse;
    info: InfoResponse;
    hello: WsHelloFrame;
  } | null>(null);

  async function runPreflight(e: React.SyntheticEvent<HTMLFormElement>) {
    e.preventDefault();
    const cleaned = token.trim();
    if (!cleaned || running) return;

    setRunning(true);
    setVerifiedData(null);
    setLeg1({ state: 'running' });
    setLeg2({ state: 'idle' });
    setLeg3({ state: 'idle' });

    const probeClient = new GatewayClient(cleaned);

    // Leg 1: Reachability, TLS & protocol validation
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
      const msg =
        err instanceof GatewayApiError
          ? `${err.status} ${err.code}: ${err.message}`
          : err instanceof Error
            ? err.message
            : 'Gateway unreachable';
      setLeg1({ state: 'failed', error: msg });
      setRunning(false);
      return;
    }

    // Leg 2: Auth & Capabilities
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
      const msg =
        err instanceof GatewayApiError
          ? `${err.status} ${err.code}: ${err.message}`
          : err instanceof Error
            ? err.message
            : 'Authentication failed';
      setLeg2({ state: 'failed', error: msg });
      setRunning(false);
      return;
    }

    // Leg 3: Single-use WS ticket & hello frame
    setLeg3({ state: 'running' });
    try {
      const { hello, latencyMs } = await verifyWsPreflight(probeClient);
      setLeg3({
        state: 'verified',
        detail: `ticket OK · cursor #${hello.latest_cursor} · ${latencyMs} ms`,
      });
      setVerifiedData({ token: cleaned, health, info, hello });
    } catch (err) {
      const msg =
        err instanceof GatewayApiError
          ? `${err.status} ${err.code}: ${err.message}`
          : err instanceof Error
            ? err.message
            : 'WebSocket stream verification failed';
      setLeg3({ state: 'failed', error: msg });
    } finally {
      setRunning(false);
    }
  }

  function handleEnter() {
    if (!verifiedData) return;
    storeToken(verifiedData.token, remember);
    onConnected(verifiedData.token, verifiedData.info, verifiedData.health);
  }

  const legs = [
    { num: '01', label: 'REACHABILITY & TLS', sub: 'Checking gateway connection', status: leg1 },
    { num: '02', label: 'AUTH & CAPABILITIES', sub: 'Verifying access token', status: leg2 },
    { num: '03', label: 'LIVE STREAM TICKET', sub: 'Testing real-time updates', status: leg3 },
  ];

  return (
    <div className="min-h-full bg-chassis-void flex items-center justify-center p-4">
      <div className="w-full max-w-lg rounded-2xl bg-stratum-base border border-hairline p-6 space-y-6">
        <div className="flex items-center gap-3">
          <div className="w-10 h-10 rounded-xl bg-signal-cyan-dim border border-hairline flex items-center justify-center">
            <Radio className="w-5 h-5 text-signal-cyan" />
          </div>
          <div>
            <h1 className="text-lg font-semibold text-ink-primary tracking-tight">Gravity Well</h1>
            <p className="text-xs font-mono text-ink-secondary">
              {window.location.origin} · Web Console
            </p>
          </div>
        </div>

        {authNotice && (
          <div
            role="alert"
            className="rounded-xl bg-signal-crimson-dim border border-signal-crimson/40 px-3.5 py-2.5 flex items-start justify-between gap-2.5 text-xs text-signal-crimson"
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

        <form onSubmit={runPreflight} className="space-y-4">
          <FormField
            label="Gateway Access Token"
            labelClassName="block text-xs font-mono uppercase tracking-wider text-ink-secondary"
          >
            {(field) => (
              <div className="relative">
                <input
                  {...field}
                  type={showToken ? 'text' : 'password'}
                  value={token}
                  onChange={(e) => {
                    setToken(e.target.value);
                    setVerifiedData(null);
                    setLeg1({ state: 'idle' });
                    setLeg2({ state: 'idle' });
                    setLeg3({ state: 'idle' });
                  }}
                  placeholder="Paste GRAVITY_WELL_TOKEN from ~/.config/gravity-well/gateway.env"
                  autoComplete="off"
                  spellCheck={false}
                  className="w-full h-12 rounded-[10px] bg-stratum-well border border-control-border focus:border-signal-cyan px-3.5 pr-12 font-mono text-sm text-ink-primary placeholder:text-ink-muted"
                />
                <IconButton
                  size="lg"
                  onClick={() => setShowToken((v) => !v)}
                  label={showToken ? 'Hide token' : 'Show token'}
                  aria-pressed={showToken}
                  className="absolute right-1 top-1 h-10 w-10 text-ink-secondary hover:text-ink-primary"
                >
                  {showToken ? <EyeOff className="w-4 h-4" /> : <Eye className="w-4 h-4" />}
                </IconButton>
              </div>
            )}
          </FormField>

          <label className="flex items-center gap-2.5 text-sm text-ink-secondary cursor-pointer select-none">
            <input
              type="checkbox"
              checked={remember}
              onChange={(e) => setRemember(e.target.checked)}
              className="w-4 h-4 accent-signal-cyan rounded"
            />
            Remember token in this browser
          </label>

          <button
            type="submit"
            disabled={!token.trim() || running}
            className="w-full h-12 rounded-full bg-stratum-raised hover:border-hairline-strong border border-hairline text-ink-primary text-sm font-medium disabled:opacity-45 transition-colors flex items-center justify-center gap-2"
          >
            {running ? <Loader2 className="w-4 h-4 animate-spin text-signal-cyan" /> : <ShieldCheck className="w-4 h-4 text-signal-cyan" />}
            Run Pre-Flight Check
          </button>
        </form>

        {/* 3-Leg Diagnostic Sequencer */}
        <div className="space-y-2">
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
                      LEG {leg.num} · {leg.label}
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
                  <div className="mt-2 rounded bg-signal-crimson-dim border border-signal-crimson/40 px-2.5 py-1.5 text-[11px] font-mono text-signal-crimson break-all">
                    {leg.status.error}
                  </div>
                )}
              </div>
            );
          })}
        </div>

        <button
          type="button"
          disabled={!verifiedData}
          onClick={handleEnter}
          className="w-full h-12 rounded-full bg-signal-cyan text-ink-inverse font-semibold text-sm disabled:opacity-35 transition-opacity"
        >
          Save &amp; Connect
        </button>
      </div>
    </div>
  );
}
