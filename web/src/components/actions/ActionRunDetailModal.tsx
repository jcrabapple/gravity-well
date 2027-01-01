import { useEffect, useId, useMemo, useState } from 'react';
import {
  AlertTriangle,
  Archive,
  CheckCheck,
  GitCompare,
  Loader2,
  MessageSquare,
  RotateCcw,
  Square,
  Star,
  Terminal,
  X,
} from 'lucide-react';
import type { GatewayClient } from '../../api/client';
import type { ActionRun, SessionSnapshot } from '../../api/types';
import { formatDurationMs, formatRelativeTime, formatTokenCount } from '../../utils/format';
import { countDiffLines, DiffView } from '../DiffView';
import { IconButton } from '../IconButton';
import { ScrollableRegion } from '../ScrollableRegion';
import { MarkdownMessage } from '../MarkdownMessage';
import { AccessibleDialog } from '../ui/AccessibleDialog';
import { getTabId, getTabPanelId, TabBar } from '../ui/TabBar';

interface ActionRunDetailModalProps {
  client: GatewayClient;
  runId: string;
  refreshSignal?: number;
  onClose: () => void;
  onUpdated: (run: ActionRun) => void;
  onContinueInChat: (snapshot: SessionSnapshot) => void;
}

export function ActionRunDetailModal({
  client,
  runId,
  refreshSignal = 0,
  onClose,
  onUpdated,
  onContinueInChat,
}: ActionRunDetailModalProps) {
  const [run, setRun] = useState<ActionRun | null>(null);
  const [loading, setLoading] = useState(true);
  const [tab, setTab] = useState<'report' | 'diff'>('report');
  const [busyAction, setBusyAction] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    let cancelled = false;
    if (!run) setLoading(true);
    client
      .getActionRun(runId)
      .then(async (detail) => {
        if (cancelled) return;
        setRun(detail);
        if (!detail.is_read) {
          try {
            const marked = await client.updateActionRun(runId, { is_read: true });
            if (!cancelled) {
              setRun(marked);
              onUpdated(marked);
            }
          } catch {
            // non-fatal
          }
        }
      })
      .catch((err) => {
        if (!cancelled) setError(err instanceof Error ? err.message : 'Failed to load run');
      })
      .finally(() => {
        if (!cancelled) setLoading(false);
      });
    return () => {
      cancelled = true;
    };
  }, [client, runId, refreshSignal]);

  async function patchRun(patch: { is_read?: boolean; is_starred?: boolean; is_archived?: boolean }) {
    if (!run) return;
    setBusyAction('patch');
    try {
      const updated = await client.updateActionRun(run.run_id, patch);
      setRun(updated);
      onUpdated(updated);
      if (patch.is_archived === true) {
        onClose();
      }
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Update failed');
    } finally {
      setBusyAction(null);
    }
  }

  async function handleContinue() {
    if (!run) return;
    setBusyAction('continue');
    setError(null);
    try {
      const snap = await client.continueRunInChat(run.run_id);
      onContinueInChat(snap);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Unable to continue run in chat');
    } finally {
      setBusyAction(null);
    }
  }

  async function handleRetry() {
    if (!run) return;
    setBusyAction('retry');
    try {
      const next = await client.retryActionRun(run.run_id);
      onUpdated(next);
      onClose();
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Retry failed');
    } finally {
      setBusyAction(null);
    }
  }

  async function handleCancel() {
    if (!run) return;
    setBusyAction('cancel');
    try {
      const updated = await client.cancelActionRun(run.run_id);
      setRun(updated);
      onUpdated(updated);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Cancel failed');
    } finally {
      setBusyAction(null);
    }
  }

  const isRunning =
    run?.status === 'queued' || run?.status === 'running' || run?.status === 'awaiting_approval';
  const diffCounts = useMemo(() => countDiffLines(run?.diff_vs_previous), [run?.diff_vs_previous]);
  const tabIdPrefix = useId();

  return (
    <AccessibleDialog
      onClose={onClose}
      variant="modal"
      backdropClassName="fixed inset-0 z-50 bg-black/75 flex items-end sm:items-center justify-center p-0 sm:p-4"
      panelClassName="w-full sm:max-w-3xl max-h-[90vh] flex flex-col rounded-t-2xl sm:rounded-2xl bg-stratum-base border border-hairline-strong overflow-hidden"
    >
      {({ titleId }) => (
        <>
          {/* Header */}
          <div className="flex items-center justify-between gap-2 px-5 py-3.5 border-b border-hairline">
            <div className="min-w-0">
              <h2 id={titleId} className="text-[15px] font-semibold text-ink-primary truncate">
                {run?.job_name || 'Action Run'}
              </h2>
            {run && (
              <div className="flex flex-wrap items-center gap-2 text-[11px] font-mono text-ink-muted mt-0.5 tnum">
                <span className="uppercase text-signal-cyan">{run.status.replace(/_/g, ' ')}</span>
                {run.model && (
                  <>
                    <span>·</span>
                    <span className="text-ink-secondary">{run.model}</span>
                  </>
                )}
                <span>·</span>
                <span>{run.trigger_source}</span>
                <span>·</span>
                <span>{formatRelativeTime(run.started_at)}</span>
                {run.duration_ms > 0 && (
                  <>
                    <span>·</span>
                    <span>{formatDurationMs(run.duration_ms)}</span>
                  </>
                )}
                {run.tokens_used > 0 && (
                  <>
                    <span>·</span>
                    <span>{formatTokenCount(run.tokens_used)} tok</span>
                  </>
                )}
              </div>
            )}
          </div>
          <IconButton
            size="md"
            onClick={onClose}
            label="Close"
            className="w-9 h-9 rounded-full text-ink-secondary hover:text-ink-primary hover:bg-stratum-raised shrink-0"
          >
            <X className="w-4 h-4" />
          </IconButton>
        </div>

        {/* Toolbar */}
        {run && (
          <div className="px-5 py-2.5 bg-stratum-raised/60 border-b border-hairline flex flex-wrap items-center justify-between gap-2">
            <TabBar
              idPrefix={tabIdPrefix}
              ariaLabel="Run details"
              activeId={tab}
              onChange={setTab}
              className="inline-flex rounded-[6px] bg-stratum-well border border-hairline p-0.5"
              tabClassName="px-3 py-1 rounded-[4px] text-[11px] font-mono inline-flex items-center gap-1 disabled:opacity-40 tnum"
              items={[
                { id: 'report', label: 'Report' },
                {
                  id: 'diff',
                  label: 'Diff vs Prev',
                  icon: <GitCompare className="w-3 h-3" aria-hidden="true" />,
                  disabled: !run.diff_vs_previous,
                  badge:
                    diffCounts.additions > 0 || diffCounts.deletions > 0 ? (
                      <span>
                        (<span className="text-signal-emerald">+{diffCounts.additions}</span>{' '}
                        <span className="text-signal-crimson">-{diffCounts.deletions}</span>)
                      </span>
                    ) : undefined,
                },
              ]}
            />

            <div className="flex flex-wrap items-center gap-1.5">
              <IconButton
                size="sm"
                onClick={() => void patchRun({ is_starred: !run.is_starred })}
                label={run.is_starred ? 'Unstar run' : 'Star run'}
                tooltip={run.is_starred ? 'Unstar' : 'Star'}
                aria-pressed={Boolean(run.is_starred)}
                className={`h-8 px-2.5 rounded-full border text-xs gap-1 ${
                  run.is_starred
                    ? 'bg-signal-amber-dim border-signal-amber/50 text-signal-amber'
                    : 'bg-stratum-raised border-hairline text-ink-secondary hover:text-ink-primary'
                }`}
              >
                <Star className={`w-3.5 h-3.5 ${run.is_starred ? 'fill-current' : ''}`} />
              </IconButton>
              <button
                type="button"
                onClick={() => void patchRun({ is_read: !run.is_read })}
                title={run.is_read ? 'Mark unread' : 'Mark read'}
                className="h-8 px-2.5 rounded-full bg-stratum-raised border border-hairline text-xs text-ink-secondary hover:text-ink-primary inline-flex items-center gap-1"
              >
                <CheckCheck className="w-3.5 h-3.5" />
                {run.is_read ? 'Unread' : 'Read'}
              </button>
              <button
                type="button"
                onClick={() => void patchRun({ is_archived: !run.is_archived })}
                title={run.is_archived ? 'Unarchive' : 'Archive'}
                className="h-8 px-2.5 rounded-full bg-stratum-raised border border-hairline text-xs text-ink-secondary hover:text-ink-primary inline-flex items-center gap-1"
              >
                <Archive className="w-3.5 h-3.5" />
                {run.is_archived ? 'Unarchive' : 'Archive'}
              </button>
              {isRunning && (
                <button
                  type="button"
                  disabled={busyAction === 'cancel'}
                  onClick={() => void handleCancel()}
                  className="h-8 px-3 rounded-full bg-signal-crimson-dim border border-signal-crimson/40 text-signal-crimson text-xs font-mono inline-flex items-center gap-1"
                >
                  <Square className="w-3 h-3 fill-current" /> Cancel
                </button>
              )}
              <button
                type="button"
                disabled={busyAction === 'retry'}
                onClick={() => void handleRetry()}
                className="h-8 px-3 rounded-full bg-stratum-raised border border-hairline text-ink-primary text-xs font-mono inline-flex items-center gap-1"
              >
                <RotateCcw className="w-3 h-3" /> Retry
              </button>
              {run.session_id && (
                <button
                  type="button"
                  disabled={busyAction === 'continue'}
                  onClick={() => void handleContinue()}
                  className="h-8 px-3.5 rounded-full bg-signal-cyan text-ink-inverse text-xs font-semibold inline-flex items-center gap-1.5"
                >
                  {busyAction === 'continue' ? (
                    <Loader2 className="w-3.5 h-3.5 animate-spin" />
                  ) : (
                    <MessageSquare className="w-3.5 h-3.5" />
                  )}
                  Continue in Chat
                </button>
              )}
            </div>
          </div>
        )}

        {/* Body */}
        <div className="flex-1 overflow-y-auto p-5 space-y-4">
          {error && (
            <div className="rounded-[10px] bg-signal-crimson-dim border border-signal-crimson/40 px-3 py-2 text-xs font-mono text-signal-crimson">
              {error}
            </div>
          )}

          {loading ? (
            <div className="py-12 flex justify-center">
              <Loader2 className="w-5 h-5 animate-spin text-signal-cyan" />
            </div>
          ) : !run ? (
            <p className="text-xs text-ink-muted text-center py-8">Run not found.</p>
          ) : (
            <>
              {run.attention_reason && (
                <div className="rounded-xl bg-signal-amber-dim/60 border border-signal-amber/40 px-3.5 py-2.5 flex items-start gap-2 text-xs text-signal-amber">
                  <AlertTriangle className="w-4 h-4 shrink-0 mt-0.5" />
                  <span>{run.attention_reason}</span>
                </div>
              )}

              {run.error_message && (
                <div className="rounded-xl bg-signal-crimson-dim border border-signal-crimson/40 px-3.5 py-2.5 space-y-1">
                  <div className="text-[11px] font-mono uppercase text-signal-crimson">
                    Error{run.error_code ? ` · ${run.error_code}` : ''}
                  </div>
                  <p className="text-xs font-mono text-signal-crimson/90 whitespace-pre-wrap">
                    {run.error_message}
                  </p>
                </div>
              )}

              {tab === 'report' ? (
                <div
                  role="tabpanel"
                  id={getTabPanelId(tabIdPrefix, 'report')}
                  aria-labelledby={getTabId(tabIdPrefix, 'report')}
                  className="rounded-xl bg-chassis-void border border-hairline p-4"
                >
                  {run.report_markdown ? (
                    <MarkdownMessage content={run.report_markdown} />
                  ) : run.summary ? (
                    <p className="text-sm text-ink-secondary">{run.summary}</p>
                  ) : (
                    <p className="text-xs text-ink-muted font-mono">No report body captured yet.</p>
                  )}
                </div>
              ) : run.diff_vs_previous ? (
                <div
                  role="tabpanel"
                  id={getTabPanelId(tabIdPrefix, 'diff')}
                  aria-labelledby={getTabId(tabIdPrefix, 'diff')}
                >
                  <DiffView diffText={run.diff_vs_previous} />
                </div>
              ) : null}

              {run.gate_output_excerpt && (
                <div className="rounded-xl bg-chassis-void border border-hairline p-3.5 space-y-1.5">
                  <div className="inline-flex items-center gap-1.5 text-[10.5px] font-mono uppercase text-ink-muted">
                    <Terminal className="w-3.5 h-3.5" /> Pre-Flight Gate Output (exit{' '}
                    {run.gate_exit_code ?? '—'})
                  </div>
                  <ScrollableRegion
                    as="pre"
                    label="Pre-flight gate output"
                    className="text-[11.5px] font-mono text-ink-secondary whitespace-pre-wrap overflow-x-auto m-0"
                  >
                    {run.gate_output_excerpt}
                  </ScrollableRegion>
                </div>
              )}
            </>
          )}
        </div>
        </>
      )}
    </AccessibleDialog>
  );
}
