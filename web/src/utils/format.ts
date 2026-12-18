import type { SessionStatus } from '../api/types';

export function formatRelativeTime(iso?: string | null): string {
  if (!iso) return '';
  const ts = Date.parse(iso);
  if (Number.isNaN(ts)) return '';
  const diffSec = Math.max(0, Math.floor((Date.now() - ts) / 1000));
  if (diffSec < 60) return 'just now';
  const diffMin = Math.floor(diffSec / 60);
  if (diffMin < 60) return `${diffMin}m ago`;
  const diffHr = Math.floor(diffMin / 60);
  if (diffHr < 24) return `${diffHr}h ago`;
  const diffDay = Math.floor(diffHr / 24);
  if (diffDay < 30) return `${diffDay}d ago`;
  return new Date(ts).toLocaleDateString();
}

export function formatResetCountdown(iso?: string | null, nowMs = Date.now(), withSeconds = false): string {
  if (!iso) return 'NO RESET WINDOW';
  const ts = Date.parse(iso);
  if (Number.isNaN(ts)) return 'NO RESET WINDOW';
  const diffSec = Math.floor((ts - nowMs) / 1000);
  if (diffSec <= 0) return 'resetting';
  const days = Math.floor(diffSec / 86400);
  const hours = Math.floor((diffSec % 86400) / 3600);
  const mins = Math.floor((diffSec % 3600) / 60);
  const secs = diffSec % 60;
  const pad = (n: number) => String(n).padStart(2, '0');
  if (withSeconds) {
    if (days > 0) return `T-${days}d ${pad(hours)}h ${pad(mins)}m`;
    return `T-${pad(hours)}h ${pad(mins)}m ${pad(secs)}s`;
  }
  if (days > 0) return `${days}d ${hours}h`;
  if (hours > 0) return `${hours}h ${mins}m`;
  return `${Math.max(1, mins)}m`;
}

export function formatLocalDateTime(iso?: string | null): string {
  if (!iso) return '';
  const ts = Date.parse(iso);
  if (Number.isNaN(ts)) return iso;
  return new Date(ts).toLocaleString(undefined, {
    month: 'short',
    day: 'numeric',
    hour: 'numeric',
    minute: '2-digit',
  });
}

export function formatReminderTarget(targetMs: number): string {
  const now = new Date();
  const target = new Date(targetMs);
  const sameDay =
    now.getFullYear() === target.getFullYear() &&
    now.getMonth() === target.getMonth() &&
    now.getDate() === target.getDate();
  const tomorrow = new Date(now);
  tomorrow.setDate(now.getDate() + 1);
  const isTomorrow =
    tomorrow.getFullYear() === target.getFullYear() &&
    tomorrow.getMonth() === target.getMonth() &&
    tomorrow.getDate() === target.getDate();
  const timeStr = target.toLocaleTimeString(undefined, { hour: 'numeric', minute: '2-digit' });
  if (sameDay) return `Today · ${timeStr}`;
  if (isTomorrow) return `Tomorrow · ${timeStr}`;
  return `${target.toLocaleDateString(undefined, { month: 'short', day: 'numeric' })} · ${timeStr}`;
}

export function describeCronExpression(expr: string): string {
  const trimmed = expr.trim();
  if (!trimmed) return '';
  if (trimmed === '@hourly') return 'Every hour on the hour';
  if (trimmed === '@daily') return 'Every day at 12:00 AM';
  if (trimmed === '@weekly') return 'Every Sunday at 12:00 AM';
  if (trimmed === '@monthly') return 'First day of every month at 12:00 AM';
  const parts = trimmed.split(/\s+/);
  if (parts.length !== 5) return 'Custom 5-field cron schedule';
  const [min, hr, dom, mon, dow] = parts;
  const formatTime = (h: number, m: number) => {
    const suffix = h >= 12 ? 'PM' : 'AM';
    const h12 = h % 12 === 0 ? 12 : h % 12;
    return `${h12}:${String(m).padStart(2, '0')} ${suffix}`;
  };
  if (min.startsWith('*/') && hr === '*' && dom === '*' && mon === '*' && dow === '*') {
    return `Every ${min.slice(2)} minutes`;
  }
  if (min === '0' && hr.startsWith('*/') && dom === '*' && mon === '*' && dow === '*') {
    return `Every ${hr.slice(2)} hours`;
  }
  const mNum = Number(min);
  const hNum = Number(hr);
  if (!Number.isNaN(mNum) && !Number.isNaN(hNum) && dom === '*' && mon === '*') {
    const timeLabel = formatTime(hNum, mNum);
    if (dow === '*') return `Every day at ${timeLabel}`;
    if (dow === '1-5') return `Weekdays (Mon–Fri) at ${timeLabel}`;
    if (dow === '0,6' || dow === '6,0') return `Weekends (Sat–Sun) at ${timeLabel}`;
    const dayNames: Record<string, string> = {
      '0': 'Sundays',
      '7': 'Sundays',
      '1': 'Mondays',
      '2': 'Tuesdays',
      '3': 'Wednesdays',
      '4': 'Thursdays',
      '5': 'Fridays',
      '6': 'Saturdays',
    };
    if (dayNames[dow]) return `${dayNames[dow]} at ${timeLabel}`;
    return `Cron ${dow} at ${timeLabel}`;
  }
  return `Cron: ${trimmed}`;
}

export function formatTokenCount(n: number): string {
  if (n >= 1_000_000) return `${(n / 1_000_000).toFixed(1)}M`;
  if (n >= 1_000) return `${(n / 1_000).toFixed(1)}k`;
  return String(n);
}

export function formatBytes(bytes: number): string {
  if (bytes < 1024) return `${bytes} B`;
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`;
  return `${(bytes / (1024 * 1024)).toFixed(1)} MB`;
}

export function formatDurationMs(ms?: number | null): string {
  if (!ms || ms <= 0) return '0s';
  if (ms < 1000) return `${ms}ms`;
  const sec = Math.round(ms / 1000);
  if (sec < 60) return `${sec}s`;
  const min = Math.floor(sec / 60);
  const rem = sec % 60;
  return `${min}m ${rem}s`;
}

export function pathBasename(p?: string | null): string {
  if (!p) return '~';
  const trimmed = p.replace(/\/+$/, '');
  if (!trimmed) return '/';
  const idx = trimmed.lastIndexOf('/');
  return idx >= 0 ? trimmed.slice(idx + 1) : trimmed;
}

export function statusColorClass(status: SessionStatus): string {
  switch (status) {
    case 'running':
    case 'starting':
      return 'bg-signal-cyan';
    case 'awaiting_approval':
    case 'awaiting_question':
      return 'bg-signal-amber';
    case 'idle':
      return 'bg-signal-emerald';
    case 'error':
      return 'bg-signal-crimson';
    default:
      return 'bg-ink-muted';
  }
}

export function statusTextClass(status: SessionStatus): string {
  switch (status) {
    case 'running':
    case 'starting':
      return 'text-signal-cyan';
    case 'awaiting_approval':
    case 'awaiting_question':
      return 'text-signal-amber';
    case 'idle':
      return 'text-signal-emerald';
    case 'error':
      return 'text-signal-crimson';
    default:
      return 'text-ink-muted';
  }
}

export function quotaColorClass(percent: number): string {
  if (percent < 10) return 'bg-signal-crimson';
  if (percent < 30) return 'bg-signal-amber';
  return 'bg-signal-emerald';
}

export function quotaTextClass(percent: number): string {
  if (percent < 10) return 'text-signal-crimson';
  if (percent < 30) return 'text-signal-amber';
  return 'text-signal-emerald';
}

const THOUGHT_SUFFIX_RE = /\s*\((?:low|medium|high|xhigh)\)\s*$/i;

export function formatModelFamilyLabel(
  displayName?: string | null,
  fallback?: string | null
): string {
  const raw = (displayName || '').trim();
  if (raw) {
    const cleaned = raw.replace(THOUGHT_SUFFIX_RE, '').trim();
    if (cleaned) return cleaned;
  }
  return (fallback || '').trim();
}
