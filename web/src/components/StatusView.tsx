import { useEffect, useMemo, useState } from 'react';
import { FormField } from './ui/FormField';
import {
  Activity,
  Coins,
  Cpu,
  Download,
  ExternalLink,
  FileWarning,
  HardDrive,
  Loader2,
  Maximize2,
  Play,
  Radar,
  RefreshCw,
  Square,
  Terminal,
  X,
} from 'lucide-react';
import type { GatewayClient } from '../api/client';
import { IconButton } from './IconButton';
import { ScrollableRegion } from './ScrollableRegion';
import { ProgressBar } from './ui/ProgressBar';
import type {
  ExternalSession,
  ObservatoryCreditsResponse,
  ObservatoryLogsResponse,
  ObservatoryStatusResponse,
  ObservatoryUsageResponse,
} from '../api/types';
import {
  formatRelativeTime,
  formatResetCountdown,
  quotaColorClass,
  quotaTextClass,
} from '../utils/format';
import { ConfirmDialog } from './ConfirmDialog';
import { AccessibleDialog } from './ui/AccessibleDialog';

interface StatusViewProps {
  client: GatewayClient;
  hostname: string;
  agyVersion: string;
  liveExternalSessions?: ExternalSession[];
  onResumeExternal?: (ext: ExternalSession) => void;
}

const TAIL_OPTIONS = [200, 500, 2000] as const;

function renderHighlightedLogLine(line: string, lineNumber: number) {
  const isError = /\b(ERROR|FATAL|CRITICAL|EXCEPTION|TRACEBACK)\b/i.test(line);
  const isWarn = !isError && /\b(WARN|WARNING)\b/i.test(line);
  const tone = isError
    ? 'text-signal-crimson'
    : isWarn
      ? 'text-signal-amber'
      : 'text-ink-secondary';

  const parts = line.split(/(\[REDACTED\])/g);

  return (
    <div key={lineNumber} className={`flex gap-3 px-3 py-0.5 hover:bg-stratum-raised/40 ${tone}`}>
      <span className="select-none text-ink-muted tnum shrink-0 w-10 text-right">
        {String(lineNumber).padStart(4, '0')}
      </span>
      <span className="whitespace-pre-wrap break-all flex-1">
        {parts.map((part, idx) =>
          part === '[REDACTED]' ? (
            <span
              key={idx}
              className="mx-0.5 px-1.5 py-0.2 rounded bg-signal-violet-dim text-signal-violet text-[10.5px]"
            >
              [REDACTED]
            </span>
          ) : (
            part
          )
        )}
      </span>
    </div>
  );
}

export function StatusView({
  client,
  hostname,
  agyVersion,
  liveExternalSessions,
  onResumeExternal,
}: StatusViewProps) {
  const [usage, setUsage] = useState<ObservatoryUsageResponse | null>(null);
  const [credits, setCredits] = useState<ObservatoryCreditsResponse | null>(null);
  const [status, setStatus] = useState<ObservatoryStatusResponse | null>(null);
  const [logs, setLogs] = useState<ObservatoryLogsResponse | null>(null);
  const [logSource, setLogSource] = useState<'cli' | 'crashes'>('cli');
  const [logTail, setLogTail] = useState<number>(200);
  const [selectedCrashFile, setSelectedCrashFile] = useState<string>('');
  const [logQuery, setLogQuery] = useState('');
  const [logsLoading, setLogsLoading] = useState(false);
  const [expandedLogsOpen, setExpandedLogsOpen] = useState(false);

  const [loading, setLoading] = useState(true);
  const [refreshingUsage, setRefreshingUsage] = useState(false);
  const [errorBanner, setErrorBanner] = useState<string | null>(null);
  const [nowMs, setNowMs] = useState(() => Date.now());

  const [confirmUpdateOpen, setConfirmUpdateOpen] = useState(false);
  const [updatingAgy, setUpdatingAgy] = useState(false);
  const [togglingDaemon, setTogglingDaemon] = useState(false);
  const [rcName, setRcName] = useState('');
  const [rcSessionScoped, setRcSessionScoped] = useState(false);
  const [updateResult, setUpdateResult] = useState<{ summary: string; output?: string } | null>(
    null
  );

  // 1Hz live countdown timer for quota reset clocks
  useEffect(() => {
    const id = window.setInterval(() => setNowMs(Date.now()), 1000);
    return () => window.clearInterval(id);
  }, []);

  async function loadAll(forceUsageRefresh = false) {
    setLoading(true);
    setErrorBanner(null);
    if (forceUsageRefresh) setRefreshingUsage(true);
    try {
      const [uRes, cRes, sRes] = await Promise.allSettled([
        client.getUsage(forceUsageRefresh),
        client.getCredits(forceUsageRefresh),
        client.getObservatoryStatus(),
      ]);
      const errors: string[] = [];
      if (uRes.status === 'fulfilled') setUsage(uRes.value);
      else errors.push(`Usage: ${uRes.reason instanceof Error ? uRes.reason.message : 'failed'}`);
      if (cRes.status === 'fulfilled') setCredits(cRes.value);
      if (sRes.status === 'fulfilled') setStatus(sRes.value);
      else errors.push(`Status: ${sRes.reason instanceof Error ? sRes.reason.message : 'failed'}`);
      if (errors.length > 0) setErrorBanner(errors.join(' · '));
    } finally {
      setLoading(false);
      setRefreshingUsage(false);
    }
  }

  async function refreshUsageOnly() {
    setRefreshingUsage(true);
    setErrorBanner(null);
    try {
      const [uRes, cRes] = await Promise.allSettled([
        client.getUsage(true),
        client.getCredits(true),
      ]);
      if (uRes.status === 'fulfilled') setUsage(uRes.value);
      else setErrorBanner(uRes.reason instanceof Error ? uRes.reason.message : 'Usage refresh failed');
      if (cRes.status === 'fulfilled') setCredits(cRes.value);
    } finally {
      setRefreshingUsage(false);
    }
  }

  async function loadLogs(
    src = logSource,
    tail = logTail,
    q = logQuery,
    file = src === 'crashes' ? selectedCrashFile : ''
  ) {
    setLogsLoading(true);
    try {
      const res = await client.getObservatoryLogs(src, tail, q, file || undefined);
      setLogs(res);
    } catch (err) {
      setLogs(null);
      setErrorBanner(err instanceof Error ? err.message : 'Failed to fetch logs');
    } finally {
      setLogsLoading(false);
    }
  }

  useEffect(() => {
    void loadAll(false);
  }, [client]);

  // Single debounced log fetch (no duplicate fetch on mount)
  useEffect(() => {
    const timer = window.setTimeout(() => {
      void loadLogs(logSource, logTail, logQuery, selectedCrashFile);
    }, logQuery ? 200 : 0);
    return () => window.clearTimeout(timer);
  }, [client, logSource, logTail, selectedCrashFile, logQuery]);

  async function handleAgyUpdate() {
    setConfirmUpdateOpen(false);
    setUpdatingAgy(true);
    setUpdateResult(null);
    try {
      const res = await client.runAgyUpdate();
      setUpdateResult({
        summary: res.updated
          ? `Updated ${res.version_before || ''} → ${res.version_after || ''}`
          : `Already up to date (${res.version_after || agyVersion})`,
        output: res.output,
      });
      await loadAll(false);
    } catch (err) {
      setUpdateResult({
        summary: `Update failed: ${err instanceof Error ? err.message : 'error'}`,
      });
    } finally {
      setUpdatingAgy(false);
    }
  }

  async function handleToggleRemoteControl() {
    const isActive = Boolean(status?.remote_control?.active);
    setTogglingDaemon(true);
    setUpdateResult(null);
    try {
      if (isActive) {
        await client.stopRemoteControl();
        setUpdateResult({ summary: 'Stopped remote-control daemon.' });
      } else {
        await client.startRemoteControl(rcName.trim() || undefined, rcSessionScoped);
        setUpdateResult({ summary: 'Started remote-control daemon.' });
      }
      const fresh = await client.getObservatoryStatus();
      setStatus(fresh);
    } catch (err) {
      setUpdateResult({
        summary: `Remote-control error: ${err instanceof Error ? err.message : 'failed'}`,
      });
    } finally {
      setTogglingDaemon(false);
    }
  }

  const vitals = status?.host ?? status?.vitals;
  const externalSessions = useMemo(() => {
    if (liveExternalSessions && liveExternalSessions.length > 0) return liveExternalSessions;
    return status?.external_sessions || status?.presence?.external_sessions || [];
  }, [liveExternalSessions, status]);

  const safeUpgradeUri =
    credits?.upgrade_uri && /^https?:\/\//i.test(credits.upgrade_uri) ? credits.upgrade_uri : null;
  const crashFiles = logs?.files || [];
  const logLines = logs?.lines || [];

  return (
    <div className="h-full overflow-y-auto bg-chassis-void p-4 sm:p-6">
      <div className="max-w-6xl mx-auto space-y-5">
        {/* Header */}
        <div className="flex flex-wrap items-center justify-between gap-3">
          <div>
            <h1 className="text-lg font-semibold text-ink-primary">Status &amp; Observatory</h1>
            <p className="text-xs font-mono text-ink-secondary">
              {hostname} · agy {status?.updater?.agy_version || agyVersion}
              {status?.updater?.message ? ` · ${status.updater.message}` : ''}
              {status?.checked_at ? ` · checked ${formatRelativeTime(status.checked_at)}` : ''}
            </p>
          </div>
          <div className="flex flex-wrap items-center gap-2">
            <button
              type="button"
              disabled={updatingAgy}
              onClick={() => setConfirmUpdateOpen(true)}
              className="h-9 px-3.5 rounded-full bg-stratum-raised border border-hairline hover:border-hairline-strong text-xs font-mono text-ink-primary inline-flex items-center gap-1.5"
            >
              {updatingAgy ? (
                <Loader2 className="w-3.5 h-3.5 animate-spin text-signal-cyan" />
              ) : (
                <Download className="w-3.5 h-3.5 text-signal-cyan" />
              )}
              Update agy
            </button>
            <button
              type="button"
              onClick={() => void refreshUsageOnly()}
              className="h-9 px-3.5 rounded-full bg-signal-cyan-dim border border-signal-cyan/40 text-xs font-mono text-signal-cyan inline-flex items-center gap-1.5"
            >
              <RefreshCw className={`w-3.5 h-3.5 ${refreshingUsage ? 'animate-spin' : ''}`} />
              Refresh Quotas
            </button>
            <IconButton
              size="md"
              onClick={() => void loadAll(false)}
              label="Refresh host status"
              className="h-9 w-9 rounded-full bg-stratum-raised border border-hairline text-ink-secondary hover:text-ink-primary"
            >
              <RefreshCw className={`w-3.5 h-3.5 ${loading ? 'animate-spin text-signal-cyan' : ''}`} />
            </IconButton>
          </div>
        </div>

        {errorBanner && (
          <div className="rounded-xl bg-signal-crimson-dim border border-signal-crimson/40 px-4 py-2.5 text-xs font-mono text-signal-crimson flex items-center justify-between gap-2">
            <span>{errorBanner}</span>
            <IconButton
              size="compact"
              onClick={() => setErrorBanner(null)}
              label="Dismiss error banner"
              className="-mr-1 rounded-full hover:bg-signal-crimson/15"
            >
              <X className="w-3.5 h-3.5" />
            </IconButton>
          </div>
        )}

        {updateResult && (
          <div className="rounded-xl bg-stratum-base border border-hairline px-4 py-3 text-xs font-mono text-signal-cyan space-y-2">
            <div className="flex items-center justify-between gap-2">
              <span>{updateResult.summary}</span>
              <IconButton
                size="compact"
                onClick={() => setUpdateResult(null)}
                label="Dismiss update result"
                className="-mr-1 rounded-full text-ink-muted hover:text-ink-primary hover:bg-stratum-raised"
              >
                <X className="w-3.5 h-3.5" />
              </IconButton>
            </div>
            {updateResult.output && (
              <ScrollableRegion
                as="pre"
                label="CLI update output"
                className="rounded-lg bg-stratum-well border border-hairline p-2.5 text-[11px] text-ink-secondary overflow-x-auto max-h-40 whitespace-pre-wrap m-0"
              >
                {updateResult.output}
              </ScrollableRegion>
            )}
          </div>
        )}

        {/* AI Credits Strip */}
        {credits && (
          <div className="rounded-2xl bg-stratum-base border border-hairline px-4 py-3 flex flex-wrap items-center justify-between gap-3">
            <div className="flex items-center gap-2.5">
              <div className="w-9 h-9 rounded-xl bg-signal-violet-dim border border-hairline flex items-center justify-center">
                <Coins className="w-4 h-4 text-signal-violet" />
              </div>
              <div>
                <div className="text-[11px] font-mono uppercase tracking-wider text-ink-secondary">
                  AI Credits Remaining
                </div>
                <div className="text-xl font-mono font-semibold text-ink-primary tnum">
                  {credits.remaining_credits.toLocaleString()}
                </div>
              </div>
            </div>
            {safeUpgradeUri && (
              <a
                href={safeUpgradeUri}
                target="_blank"
                rel="noopener noreferrer"
                className="h-8 px-3 rounded-full bg-stratum-raised border border-hairline text-xs font-mono text-signal-cyan inline-flex items-center gap-1"
              >
                Manage Credits <ExternalLink className="w-3 h-3" />
              </a>
            )}
          </div>
        )}

        {/* Quota Freshness Meta */}
        {usage && (usage.stale || usage.cached_at) && (
          <div className="flex items-center gap-2 text-[11px] font-mono text-ink-muted">
            {usage.stale && (
              <span className="px-2 py-0.5 rounded-full bg-signal-amber-dim text-signal-amber uppercase">
                STALE CACHE
              </span>
            )}
            {usage.cached_at && <span>Quota snapshot {formatRelativeTime(usage.cached_at)}</span>}
          </div>
        )}

        {/* Quota Groups Grid (2 columns on >= 600px) */}
        <div className="grid grid-cols-1 md:grid-cols-2 gap-4">
          {(usage?.groups || []).map((group) => (
            <div
              key={group.name}
              className="rounded-2xl bg-stratum-base border border-hairline p-4 space-y-3.5"
            >
              <div>
                <h2 className="text-sm font-semibold text-ink-primary">{group.name}</h2>
                {group.description && (
                  <p className="text-xs text-ink-muted mt-0.5">{group.description}</p>
                )}
              </div>

              <div className="space-y-3">
                {group.buckets.map((b) => {
                  const pct = Math.max(
                    0,
                    Math.min(100, b.remaining_percent ?? b.remaining_fraction * 100)
                  );
                  return (
                    <div key={b.id || b.name} className="space-y-1.5">
                      <div className="flex items-baseline justify-between gap-2">
                        <div className="flex items-center gap-1.5 min-w-0">
                          <span className="text-xs text-ink-secondary truncate">{b.name}</span>
                          {b.window && (
                            <span className="px-1.5 py-0.2 rounded bg-stratum-raised border border-hairline text-[10px] font-mono text-ink-muted shrink-0">
                              {b.window}
                            </span>
                          )}
                        </div>
                        <div className="flex items-baseline gap-2 tnum shrink-0">
                          <span className={`font-mono text-lg font-semibold ${quotaTextClass(pct)}`}>
                            {pct.toFixed(1)}%
                          </span>
                          <span className="text-[11px] font-mono text-ink-muted">
                            {formatResetCountdown(b.reset_time, nowMs, true)}
                          </span>
                        </div>
                      </div>
                      <ProgressBar
                        value={Math.round(pct)}
                        min={0}
                        max={100}
                        label={`${b.name} quota remaining`}
                        valueText={`${pct.toFixed(1)}% remaining`}
                        className="relative h-2 rounded-full bg-stratum-well border border-hairline overflow-hidden"
                        barClassName={`h-full transition-all ${quotaColorClass(pct)}`}
                      >
                        {/* 25 / 50 / 75% calibration ticks */}
                        <span
                          aria-hidden="true"
                          className="pointer-events-none absolute inset-y-0 left-1/4 w-px bg-chassis-void/60"
                        />
                        <span
                          aria-hidden="true"
                          className="pointer-events-none absolute inset-y-0 left-1/2 w-px bg-chassis-void/60"
                        />
                        <span
                          aria-hidden="true"
                          className="pointer-events-none absolute inset-y-0 left-3/4 w-px bg-chassis-void/60"
                        />
                      </ProgressBar>
                    </div>
                  );
                })}
              </div>
            </div>
          ))}

          {!loading && (!usage?.groups || usage.groups.length === 0) && (
            <div className="md:col-span-2 rounded-2xl bg-stratum-base border border-hairline p-6 text-center text-xs text-ink-muted">
              No quota data available yet. Click Refresh Quotas to query <code>agy -p /usage</code>.
            </div>
          )}
        </div>

        {/* Host Vitals + External Radar (2 columns) */}
        <div className="grid grid-cols-1 md:grid-cols-2 gap-4">
          {/* Host Vitals */}
          <div className="rounded-2xl bg-stratum-base border border-hairline p-4 space-y-3">
            <div className="flex items-center gap-2 text-xs font-mono uppercase tracking-wider text-ink-secondary">
              <Activity className="w-4 h-4 text-signal-cyan" /> Host Vitals
            </div>
            {vitals ? (
              <div className="grid grid-cols-2 sm:grid-cols-4 gap-2.5 tnum">
                <div className="rounded-xl bg-stratum-raised border border-hairline p-3">
                  <div className="flex items-center gap-1 text-[10.5px] font-mono text-ink-muted">
                    <Cpu className="w-3 h-3" /> CPU
                  </div>
                  <div className="text-xl font-mono font-semibold text-ink-primary mt-1">
                    {vitals.cpu_percent != null ? `${vitals.cpu_percent.toFixed(0)}%` : '—'}
                  </div>
                  <div className="text-[10px] font-mono text-ink-muted mt-0.5">
                    {vitals.load_avg_1m?.toFixed(2) ?? '—'}
                    {vitals.load_avg_5m != null ? ` / ${vitals.load_avg_5m.toFixed(2)}` : ''}
                  </div>
                </div>
                <div className="rounded-xl bg-stratum-raised border border-hairline p-3">
                  <div className="text-[10.5px] font-mono text-ink-muted">RAM</div>
                  <div className="text-xl font-mono font-semibold text-ink-primary mt-1">
                    {vitals.ram_used_mb != null && vitals.ram_total_mb
                      ? `${Math.round((vitals.ram_used_mb / vitals.ram_total_mb) * 100)}%`
                      : '—'}
                  </div>
                  <div className="text-[10px] font-mono text-ink-muted mt-0.5">
                    {vitals.ram_used_mb ? `${(vitals.ram_used_mb / 1024).toFixed(1)}G` : '—'} /{' '}
                    {vitals.ram_total_mb ? `${(vitals.ram_total_mb / 1024).toFixed(0)}G` : '—'}
                  </div>
                </div>
                <div className="rounded-xl bg-stratum-raised border border-hairline p-3">
                  <div className="flex items-center gap-1 text-[10.5px] font-mono text-ink-muted">
                    <HardDrive className="w-3 h-3" /> DISK
                  </div>
                  <div className="text-xl font-mono font-semibold text-ink-primary mt-1">
                    {vitals.disk_used_gb != null && vitals.disk_total_gb
                      ? `${Math.round((vitals.disk_used_gb / vitals.disk_total_gb) * 100)}%`
                      : '—'}
                  </div>
                  <div className="text-[10px] font-mono text-ink-muted mt-0.5">
                    {vitals.disk_used_gb?.toFixed(0) ?? '—'}G /{' '}
                    {vitals.disk_total_gb?.toFixed(0) ?? '—'}G
                  </div>
                </div>
                <div className="rounded-xl bg-stratum-raised border border-hairline p-3">
                  <div className="text-[10.5px] font-mono text-ink-muted">SESSIONS</div>
                  <div className="text-xl font-mono font-semibold text-ink-primary mt-1">
                    {externalSessions.length}
                  </div>
                  <div className="text-[10px] font-mono text-ink-muted mt-0.5">
                    {status?.stale_lock_count
                      ? `${status.stale_lock_count} stale ignored`
                      : 'active host'}
                  </div>
                </div>
              </div>
            ) : (
              <div className="text-xs text-ink-muted">Loading host vitals…</div>
            )}

            {status?.remote_control && (
              <div className="pt-3 border-t border-hairline space-y-2.5 text-xs">
                <div className="flex items-center justify-between gap-2">
                  <div className="min-w-0">
                    <span className="text-ink-secondary font-mono">Remote Control Daemon</span>
                    {status.remote_control.instance_name && (
                      <span className="ml-2 text-[11px] font-mono text-ink-muted">
                        ({status.remote_control.instance_name})
                      </span>
                    )}
                  </div>
                  <div className="flex items-center gap-2 shrink-0">
                    <span
                      className={`px-2 py-0.5 rounded-full text-[10.5px] font-mono ${
                        status.remote_control.active
                          ? 'bg-signal-emerald-dim text-signal-emerald'
                          : 'bg-stratum-raised text-ink-muted'
                      }`}
                    >
                      {status.remote_control.active ? 'ACTIVE' : 'INACTIVE'}
                    </span>
                    <button
                      type="button"
                      disabled={togglingDaemon}
                      onClick={() => void handleToggleRemoteControl()}
                      className="h-7 px-2.5 rounded-full bg-stratum-raised border border-hairline text-[11px] font-mono text-ink-primary inline-flex items-center gap-1"
                    >
                      {togglingDaemon ? (
                        <Loader2 className="w-3 h-3 animate-spin" />
                      ) : status.remote_control.active ? (
                        <Square className="w-2.5 h-2.5 fill-current text-signal-crimson" />
                      ) : (
                        <Play className="w-2.5 h-2.5 text-signal-emerald" />
                      )}
                      {status.remote_control.active ? 'Stop' : 'Start'}
                    </button>
                  </div>
                </div>

                {status.remote_control.status_text && (
                  <div className="rounded-lg bg-stratum-well border border-hairline px-2.5 py-1.5 font-mono text-[11px] text-ink-secondary break-all">
                    {status.remote_control.status_text}
                  </div>
                )}

                {!status.remote_control.active && (
                  <div className="flex flex-wrap items-center gap-2">
                    <FormField label="Remote control instance name" hideLabel>
                      {(field) => (
                        <input
                          {...field}
                          type="text"
                          value={rcName}
                          onChange={(e) => setRcName(e.target.value)}
                          placeholder="Optional instance name…"
                          className="flex-1 min-w-[140px] h-8 rounded-[8px] bg-stratum-well border border-hairline px-2.5 font-mono text-xs text-ink-primary placeholder:text-ink-muted"
                        />
                      )}
                    </FormField>
                    <label className="inline-flex items-center gap-1.5 text-[11px] font-mono text-ink-secondary cursor-pointer">
                      <input
                        type="checkbox"
                        checked={rcSessionScoped}
                        onChange={(e) => setRcSessionScoped(e.target.checked)}
                        className="accent-signal-cyan"
                      />
                      Session-scoped (--session)
                    </label>
                  </div>
                )}
              </div>
            )}
          </div>

          {/* Active External Session Radar */}
          <div className="rounded-2xl bg-stratum-base border border-hairline p-4 space-y-3">
            <div className="flex items-center justify-between">
              <div className="flex items-center gap-2 text-xs font-mono uppercase tracking-wider text-ink-secondary">
                <Radar className="w-4 h-4 text-signal-cyan" /> Host Session Radar (FLOCK)
              </div>
              <span className="text-[11px] font-mono text-ink-muted tnum">
                {externalSessions.length} active
              </span>
            </div>
            {externalSessions.length === 0 ? (
              <p className="text-xs text-ink-muted py-4">
                No active external host sessions detected.
              </p>
            ) : (
              <div className="space-y-2 max-h-56 overflow-y-auto">
                {externalSessions.map((ext, idx) => (
                  <div
                    key={ext.session_id || ext.conversation_id || idx}
                    className="rounded-xl bg-stratum-raised border border-hairline px-3 py-2 text-xs space-y-1"
                  >
                    <div className="flex items-center justify-between gap-2">
                      <span className="font-medium text-ink-primary truncate">
                        {ext.title || ext.conversation_id || 'Active session'}
                      </span>
                      <span
                        className={`shrink-0 text-[10px] font-mono px-1.5 py-0.5 rounded ${
                          ext.supervised
                            ? 'bg-signal-emerald-dim text-signal-emerald'
                            : 'bg-signal-amber-dim text-signal-amber'
                        }`}
                      >
                        {ext.supervised ? 'SUPERVISED' : 'EXTERNAL'}
                      </span>
                    </div>
                    <div className="flex items-center justify-between gap-2">
                      <span className="text-[11px] font-mono text-ink-muted truncate">
                        {ext.cwd || 'Host process'}
                      </span>
                      {onResumeExternal && (ext.session_id || ext.conversation_id) && (
                        <button
                          type="button"
                          onClick={() => onResumeExternal(ext)}
                          className="shrink-0 h-6 px-2.5 rounded-full bg-signal-cyan-dim text-signal-cyan text-[10.5px] font-mono inline-flex items-center gap-1 hover:bg-signal-cyan hover:text-ink-inverse transition-colors"
                        >
                          <Play className="w-2.5 h-2.5" /> {ext.supervised ? 'Open' : 'Resume'}
                        </button>
                      )}
                    </div>
                  </div>
                ))}
              </div>
            )}
          </div>
        </div>

        {/* Redacted Log & Crash Viewer */}
        <div className="rounded-2xl bg-stratum-base border border-hairline overflow-hidden">
          <div className="px-4 py-3 border-b border-hairline space-y-2.5">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <div className="flex flex-wrap items-center gap-2">
                <div
                  role="group"
                  aria-label="Log source"
                  className="inline-flex rounded-[6px] bg-stratum-well border border-hairline p-0.5"
                >
                  <button
                    type="button"
                    aria-pressed={logSource === 'cli'}
                    onClick={() => setLogSource('cli')}
                    className={`px-2.5 py-1 rounded-[4px] text-[11px] font-mono inline-flex items-center gap-1 ${
                      logSource === 'cli'
                        ? 'bg-signal-cyan-dim text-signal-cyan'
                        : 'text-ink-muted hover:text-ink-primary'
                    }`}
                  >
                    <Terminal className="w-3 h-3" aria-hidden="true" /> CLI Log
                  </button>
                  <button
                    type="button"
                    aria-pressed={logSource === 'crashes'}
                    onClick={() => setLogSource('crashes')}
                    className={`px-2.5 py-1 rounded-[4px] text-[11px] font-mono inline-flex items-center gap-1 ${
                      logSource === 'crashes'
                        ? 'bg-signal-crimson-dim text-signal-crimson'
                        : 'text-ink-muted hover:text-ink-primary'
                    }`}
                  >
                    <FileWarning className="w-3 h-3" aria-hidden="true" /> Crashes
                  </button>
                </div>

                {/* Tail Selector */}
                <div
                  role="group"
                  aria-label="Log line count"
                  className="inline-flex rounded-[6px] bg-stratum-well border border-hairline p-0.5 text-[10.5px] font-mono tnum"
                >
                  {TAIL_OPTIONS.map((t) => (
                    <button
                      key={t}
                      type="button"
                      aria-pressed={logTail === t}
                      onClick={() => setLogTail(t)}
                      className={`px-2 py-0.5 rounded-[4px] ${
                        logTail === t
                          ? 'bg-stratum-raised text-signal-cyan'
                          : 'text-ink-muted hover:text-ink-primary'
                      }`}
                    >
                      {t}
                    </button>
                  ))}
                </div>

                <span className="text-[10.5px] font-mono px-2 py-0.5 rounded bg-signal-violet-dim text-signal-violet">
                  REDACTED
                </span>
              </div>

              <div className="flex items-center gap-1.5">
                <div className="relative">
                  <FormField label="Filter logs" hideLabel>
                    {(field) => (
                      <input
                        {...field}
                        type="text"
                        value={logQuery}
                        onChange={(e) => setLogQuery(e.target.value)}
                        placeholder="Filter logs…"
                        className="h-8 w-40 sm:w-48 rounded-[8px] bg-stratum-well border border-hairline px-2.5 pr-7 font-mono text-xs text-ink-primary placeholder:text-ink-muted"
                      />
                    )}
                  </FormField>
                  {logQuery && (
                    <IconButton
                      size="compact"
                      onClick={() => setLogQuery('')}
                      label="Clear log filter"
                      className="absolute right-1 top-1/2 -translate-y-1/2 rounded-full text-ink-muted hover:text-ink-primary"
                    >
                      <X className="w-3 h-3" />
                    </IconButton>
                  )}
                </div>
                <IconButton
                  size="sm"
                  onClick={() => void loadLogs(logSource, logTail, logQuery, selectedCrashFile)}
                  label="Refresh logs"
                  className="h-8 w-8 rounded-[8px] bg-stratum-raised border border-hairline text-ink-secondary hover:text-ink-primary"
                >
                  <RefreshCw className={`w-3.5 h-3.5 ${logsLoading ? 'animate-spin text-signal-cyan' : ''}`} />
                </IconButton>
                <IconButton
                  size="sm"
                  onClick={() => setExpandedLogsOpen(true)}
                  label="Expand log viewer"
                  className="h-8 w-8 rounded-[8px] bg-stratum-raised border border-hairline text-ink-secondary hover:text-ink-primary"
                >
                  <Maximize2 className="w-3.5 h-3.5" />
                </IconButton>
              </div>
            </div>

            {/* Crash File Picker */}
            {logSource === 'crashes' && crashFiles.length > 0 && (
              <div
                role="group"
                aria-label="Crash log files"
                className="flex gap-1.5 overflow-x-auto pb-0.5"
              >
                {crashFiles.map((f) => {
                  const active = (selectedCrashFile || logs?.file) === f;
                  return (
                    <button
                      key={f}
                      type="button"
                      aria-pressed={active}
                      onClick={() => setSelectedCrashFile(f)}
                      className={`shrink-0 px-2.5 py-1 rounded-full text-[10.5px] font-mono border ${
                        active
                          ? 'bg-signal-crimson-dim border-signal-crimson/50 text-signal-crimson'
                          : 'bg-stratum-raised border-hairline text-ink-secondary hover:text-ink-primary'
                      }`}
                    >
                      {f}
                    </button>
                  );
                })}
              </div>
            )}

            <div className="flex items-center justify-between text-[10.5px] font-mono text-ink-muted tnum">
              <span className="truncate">{logs?.file || logSource}</span>
              <span>
                {logs?.total_matched != null
                  ? `${logs.total_matched} matched · showing ${logLines.length}`
                  : `${logLines.length} lines`}
              </span>
            </div>
          </div>

          <ScrollableRegion
            label="Gateway logs"
            className="py-2 bg-stratum-well font-mono text-[11.5px] leading-[18px] overflow-x-auto max-h-80"
          >
            {logLines.length > 0 ? (
              logLines.map((line, i) => renderHighlightedLogLine(line, i + 1))
            ) : (
              <div className="px-4 py-4 text-ink-muted">No log lines returned.</div>
            )}
          </ScrollableRegion>
        </div>
      </div>

      {/* Expanded Full-Screen Log Viewer Modal */}
      {expandedLogsOpen && (
        <AccessibleDialog
          onClose={() => setExpandedLogsOpen(false)}
          variant="modal"
          backdropClassName="fixed inset-0 z-50 bg-black/80 flex items-center justify-center p-3 sm:p-6"
          panelClassName="w-full h-full max-w-6xl rounded-2xl bg-stratum-base border border-hairline-strong flex flex-col overflow-hidden"
        >
          {({ titleId }) => (
            <>
              <div className="px-4 py-3 border-b border-hairline flex items-center justify-between gap-2">
                <h2 id={titleId} className="text-xs font-mono text-ink-primary truncate">
                  {logs?.file || logSource} · {logLines.length} lines
                </h2>
                <IconButton
                  size="sm"
                  onClick={() => setExpandedLogsOpen(false)}
                  label="Close expanded log viewer"
                  className="w-8 h-8 rounded-full text-ink-secondary hover:text-ink-primary hover:bg-stratum-raised"
                >
                  <X className="w-4 h-4" />
                </IconButton>
              </div>
              <ScrollableRegion
                label="Expanded gateway logs"
                className="flex-1 overflow-auto py-2 bg-stratum-well font-mono text-[12px] leading-[18px]"
              >
                {logLines.length > 0 ? (
                  logLines.map((line, i) => renderHighlightedLogLine(line, i + 1))
                ) : (
                  <div className="px-4 py-6 text-ink-muted">No log lines returned.</div>
                )}
              </ScrollableRegion>
            </>
          )}
        </AccessibleDialog>
      )}

      {confirmUpdateOpen && (
        <ConfirmDialog
          title="Update Antigravity CLI"
          message={`Run \`agy update\` on host "${hostname}" now?`}
          confirmLabel="Run Update"
          onConfirm={() => void handleAgyUpdate()}
          onCancel={() => setConfirmUpdateOpen(false)}
        />
      )}
    </div>
  );
}
