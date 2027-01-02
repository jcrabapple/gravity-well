import { AlertTriangle, RefreshCwOff } from 'lucide-react';
import type { StreamState } from '../api/types';

export interface ConnectionRecoveryBannerProps {
  streamState: StreamState;
  reconnectAttempt: number;
  hostname?: string;
  onReconnectNow: () => void;
  onSignInAgain: () => void;
}

export function ConnectionRecoveryBanner({
  streamState,
  reconnectAttempt,
  hostname,
  onReconnectNow,
  onSignInAgain,
}: ConnectionRecoveryBannerProps) {
  const showBanner =
    streamState === 'reconnecting' ||
    streamState === 'disconnected' ||
    streamState === 'auth_failed';

  if (!showBanner) return null;

  const isAuthFailed = streamState === 'auth_failed';
  const hostLabel = hostname?.trim() || '';

  const headline = isAuthFailed
    ? hostLabel
      ? `Session expired for ${hostLabel}`
      : 'Host session expired'
    : streamState === 'reconnecting'
      ? hostLabel
        ? `Reconnecting to ${hostLabel}...`
        : 'Reconnecting...'
      : hostLabel
        ? `Disconnected from ${hostLabel}`
        : 'Disconnected from gateway';

  const body = isAuthFailed
    ? 'Your gateway access token expired or lost permission. Sign in again to resume live updates.'
    : streamState === 'reconnecting'
      ? reconnectAttempt > 0
        ? `Live updates are paused (attempt ${reconnectAttempt}). Cached chats stay readable.`
        : 'Live updates are paused. Cached chats stay readable.'
      : 'Live updates are paused. Cached chats stay readable.';

  return (
    <div className="shrink-0 px-3 sm:px-4 pt-2.5 pb-2 bg-chassis-void border-b border-hairline">
      <div
        role={isAuthFailed ? 'alert' : 'status'}
        aria-live={isAuthFailed ? undefined : 'polite'}
        className={`w-full rounded-xl px-3.5 sm:px-4 py-2 flex flex-col sm:flex-row sm:items-center justify-between gap-2.5 sm:gap-4 border ${
          isAuthFailed
            ? 'bg-signal-crimson-dim border-signal-crimson/40'
            : 'bg-signal-amber-dim border-signal-amber/35'
        }`}
      >
        <div className="flex items-start sm:items-center gap-2.5 min-w-0">
          {isAuthFailed ? (
            <AlertTriangle
              className="w-4 h-4 text-signal-crimson shrink-0 mt-0.5 sm:mt-0"
              aria-hidden="true"
            />
          ) : (
            <RefreshCwOff
              className="w-4 h-4 text-signal-amber shrink-0 mt-0.5 sm:mt-0"
              aria-hidden="true"
            />
          )}
          <div className="flex flex-col sm:flex-row sm:items-baseline gap-0.5 sm:gap-2 min-w-0 flex-wrap">
            <span className="text-[13px] font-semibold text-ink-primary leading-snug">
              {headline}
            </span>
            <span className="text-xs text-ink-secondary leading-snug">{body}</span>
          </div>
        </div>

        <div className="shrink-0 flex items-center justify-end sm:justify-start">
          {isAuthFailed ? (
            <button
              type="button"
              onClick={onSignInAgain}
              className="min-h-8 pointer-coarse:min-h-11 px-3.5 py-1 rounded-full bg-signal-crimson text-ink-inverse text-xs font-semibold inline-flex items-center justify-center hover:brightness-110 active:scale-95 transition-all cursor-pointer"
            >
              Sign in again
            </button>
          ) : (
            <button
              type="button"
              onClick={onReconnectNow}
              className="min-h-8 pointer-coarse:min-h-11 px-3.5 py-1 rounded-full bg-signal-amber text-ink-inverse text-xs font-semibold inline-flex items-center justify-center hover:brightness-110 active:scale-95 transition-all cursor-pointer"
            >
              Reconnect now
            </button>
          )}
        </div>
      </div>
    </div>
  );
}
