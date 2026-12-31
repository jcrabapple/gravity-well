import { useCallback, useEffect, useId, useState } from 'react';
import { FormField } from '../ui/FormField';
import {
  AlertTriangle,
  Bot,
  CalendarClock,
  Copy,
  Edit3,
  GitCompare,
  Inbox,
  Loader2,
  MessageSquare,
  Package,
  Pause,
  Play,
  Plus,
  RefreshCw,
  RotateCcw,
  Search,
  Sparkles,
  Star,
  Trash2,
} from 'lucide-react';
import type { GatewayClient } from '../../api/client';
import type {
  ActionIssuesResponse,
  ActionJob,
  ActionRun,
  ActionSummary,
  AgentSummary,
  SessionSnapshot,
} from '../../api/types';
import { getAgentColor, getAgentIcon } from '../../utils/agentVisuals';
import { formatUserError } from '../../utils/errors';
import {
  formatDurationMs,
  formatLocalDateTime,
  formatRelativeTime,
  pathBasename,
} from '../../utils/format';
import { useConfirmDialog } from '../ConfirmDialog';
import { IconButton } from '../IconButton';
import { getTabId, getTabPanelId, TabBar } from '../ui/TabBar';
import { AgentStudioModal } from '../studio/AgentStudioModal';
import { ActionJobEditorModal } from './ActionJobEditorModal';
import { ActionRunDetailModal } from './ActionRunDetailModal';
import { BundlesView } from './BundlesView';

type ActionsSubTab = 'inbox' | 'jobs' | 'bundles' | 'agents' | 'issues';
type InboxViewFilter = 'inbox' | 'attention' | 'reports' | 'errors' | 'starred' | 'quiet' | 'archive' | 'all';

interface ActionsViewProps {
  client: GatewayClient;
  defaultCwd: string;
  refreshSignal: number;
  onContinueInChat: (snapshot: SessionSnapshot) => void;
  onStartChatWithAgent: (agent: AgentSummary) => void;
  onSummaryChange?: (summary: ActionSummary) => void;
}

function runStatusDot(status: string, attention: string): string {
  if (status === 'running' || status === 'queued') return 'bg-signal-cyan animate-pulse';
  if (status === 'awaiting_approval' || status === 'skipped_quota' || attention === 'attention') {
    return 'bg-signal-amber';
  }
  if (status === 'failed' || status === 'timed_out' || status === 'approval_timed_out' || attention === 'error') {
    return 'bg-signal-crimson';
  }
  if (status === 'completed') return 'bg-signal-emerald';
  return 'bg-ink-muted';
}

function humanizeStatus(status: string): string {
  return status.replace(/_/g, ' ');
}

export function ActionsView({
  client,
  defaultCwd,
  refreshSignal,
  onContinueInChat,
  onStartChatWithAgent,
  onSummaryChange,
}: ActionsViewProps) {
  const [subTab, setSubTab] = useState<ActionsSubTab>('inbox');
  const [summary, setSummary] = useState<ActionSummary | null>(null);
  const [installedBundlesCount, setInstalledBundlesCount] = useState(0);

  // Inbox state
  const [inboxFilter, setInboxFilter] = useState<InboxViewFilter>('inbox');
  const [inboxQuery, setInboxQuery] = useState('');
  const [runs, setRuns] = useState<ActionRun[]>([]);
  const [runsLoading, setRunsLoading] = useState(false);
  const [runsError, setRunsError] = useState<string | null>(null);
  const [selectedRunId, setSelectedRunId] = useState<string | null>(null);

  // Jobs state
  const [jobs, setJobs] = useState<ActionJob[]>([]);
  const [jobsLoading, setJobsLoading] = useState(false);
  const [jobsError, setJobsError] = useState<string | null>(null);
  const [jobEditorOpen, setJobEditorOpen] = useState(false);
  const [editingJob, setEditingJob] = useState<ActionJob | null>(null);
  const [triggeringJobId, setTriggeringJobId] = useState<string | null>(null);

  // Agents / Studio state
  const [agents, setAgents] = useState<AgentSummary[]>([]);
  const [agentsLoading, setAgentsLoading] = useState(false);
  const [agentsError, setAgentsError] = useState<string | null>(null);
  const [studioOpen, setStudioOpen] = useState(false);
  const [editingAgent, setEditingAgent] = useState<AgentSummary | null>(null);
  const [duplicatingAgent, setDuplicatingAgent] = useState(false);

  // Issues state
  const [issues, setIssues] = useState<ActionIssuesResponse | null>(null);
  const [issuesLoading, setIssuesLoading] = useState(false);
  const [issuesError, setIssuesError] = useState<string | null>(null);
  const [retryingRunId, setRetryingRunId] = useState<string | null>(null);

  const [banner, setBanner] = useState<string | null>(null);
  const { confirm, dialog: confirmDialog } = useConfirmDialog();

  const loadSummary = useCallback(async () => {
    try {
      const s = await client.getActionSummary();
      setSummary(s);
      onSummaryChange?.(s);
    } catch {
      // non-fatal
    }
  }, [client, onSummaryChange]);

  const loadRuns = useCallback(async () => {
    setRunsLoading(true);
    setRunsError(null);
    try {
      const res = await client.listActionRuns({
        view: inboxFilter,
        q: inboxQuery.trim() || undefined,
        limit: 80,
      });
      setRuns(res.items || []);
    } catch (err) {
      setRunsError(formatUserError(err, 'Unable to load action runs from the gateway.'));
    } finally {
      setRunsLoading(false);
    }
  }, [client, inboxFilter, inboxQuery]);

  const loadJobs = useCallback(async () => {
    setJobsLoading(true);
    setJobsError(null);
    try {
      const res = await client.listActionJobs();
      setJobs(res.items || []);
    } catch (err) {
      setJobsError(formatUserError(err, 'Unable to load scheduled jobs from the gateway.'));
    } finally {
      setJobsLoading(false);
    }
  }, [client]);

  const loadAgents = useCallback(
    async (workspace?: string) => {
      setAgentsLoading(true);
      setAgentsError(null);
      try {
        const res = await client.listAgents(workspace || defaultCwd || undefined);
        setAgents(res.items || []);
      } catch (err) {
        setAgentsError(formatUserError(err, 'Unable to load agents from the gateway.'));
      } finally {
        setAgentsLoading(false);
      }
    },
    [client, defaultCwd]
  );

  const loadIssues = useCallback(async () => {
    setIssuesLoading(true);
    setIssuesError(null);
    try {
      const res = await client.getActionIssues();
      setIssues(res);
    } catch (err) {
      setIssues(null);
      setIssuesError(formatUserError(err, 'Unable to load action issues from the gateway.'));
    } finally {
      setIssuesLoading(false);
    }
  }, [client]);

  useEffect(() => {
    void loadSummary();
    void loadAgents();
    client
      .listBundles()
      .then((res) => {
        setInstalledBundlesCount(
          (res.items || []).filter((b) => b.status === 'installed' || b.status === 'partial').length
        );
      })
      .catch(() => {});
  }, [client, loadSummary, loadAgents, refreshSignal]);

  useEffect(() => {
    if (subTab === 'inbox') {
      const timer = window.setTimeout(() => void loadRuns(), inboxQuery ? 200 : 0);
      return () => window.clearTimeout(timer);
    }
    if (subTab === 'jobs') void loadJobs();
    if (subTab === 'issues') void loadIssues();
  }, [subTab, loadRuns, loadJobs, loadIssues, inboxQuery, refreshSignal]);

  async function handleToggleJobEnabled(job: ActionJob) {
    try {
      await client.updateActionJob(job.job_id, { enabled: !job.enabled });
      await Promise.all([loadJobs(), loadSummary(), loadIssues()]);
    } catch (err) {
      setBanner(err instanceof Error ? err.message : 'Failed to toggle job');
    }
  }

  async function handleTriggerJob(job: ActionJob) {
    setTriggeringJobId(job.job_id);
    setBanner(null);
    try {
      // Bypass Tier-0 pre-flight gate on explicit manual Run Now
      await client.triggerActionJob(job.job_id, { bypass_gate: true });
      setBanner(`Triggered "${job.name}" — check Inbox for live status.`);
      await Promise.all([loadJobs(), loadSummary(), loadIssues()]);
    } catch (err) {
      setBanner(err instanceof Error ? err.message : 'Failed to trigger job');
    } finally {
      setTriggeringJobId(null);
    }
  }

  async function handleRetryFailedRun(run: ActionRun) {
    setRetryingRunId(run.run_id);
    setBanner(null);
    try {
      await client.retryActionRun(run.run_id);
      setBanner(`Retried "${run.job_name}" — check Inbox for live status.`);
      await Promise.all([loadIssues(), loadSummary()]);
    } catch (err) {
      setBanner(err instanceof Error ? err.message : 'Retry failed');
    } finally {
      setRetryingRunId(null);
    }
  }

  function handleDeleteJob(job: ActionJob) {
    confirm({
      title: 'Delete Action Job',
      message: `Delete job "${job.name}" and its run history?`,
      confirmLabel: 'Delete',
      destructive: true,
      onConfirm: async () => {
        try {
          await client.deleteActionJob(job.job_id);
          await Promise.all([loadJobs(), loadSummary()]);
        } catch (err) {
          setBanner(err instanceof Error ? err.message : 'Delete failed');
        }
      },
    });
  }

  function handleDeleteAgent(agent: AgentSummary) {
    confirm({
      title: 'Delete Custom Agent',
      message: `Delete custom agent "${agent.display_name || agent.name}"?`,
      confirmLabel: 'Delete',
      destructive: true,
      onConfirm: async () => {
        try {
          await client.deleteAgent(
            agent.slug || agent.name,
            agent.scope === 'team' ? 'team' : 'personal',
            agent.project_path || undefined
          );
          await loadAgents();
        } catch (err) {
          setBanner(err instanceof Error ? err.message : 'Delete agent failed');
        }
      },
    });
  }

  const actionsDisabled = summary !== null && !summary.actions_enabled;
  const tabIdPrefix = useId();

  return (
    <div className="h-full flex flex-col bg-chassis-void overflow-hidden">
      {/* Top Bar */}
      <div className="shrink-0 px-4 sm:px-6 py-3 bg-stratum-base border-b border-hairline flex flex-wrap items-center justify-between gap-3">
        <div className="flex items-center gap-2 overflow-x-auto">
          <TabBar
            idPrefix={tabIdPrefix}
            ariaLabel="Actions sections"
            activeId={subTab}
            onChange={setSubTab}
            items={(
              [
                ['inbox', 'Inbox', Inbox, summary?.unread_inbox || 0],
                ['jobs', 'Jobs', CalendarClock, summary?.enabled_jobs || 0],
                ['bundles', 'Bundles', Package, installedBundlesCount],
                ['agents', 'Studio', Bot, agents.length],
                ['issues', 'Issues', AlertTriangle, summary?.issues_count || 0],
              ] as const
            ).map(([id, label, Icon, count]) => ({
              id,
              label,
              icon: <Icon className="w-3.5 h-3.5" aria-hidden="true" />,
              badge:
                count > 0 ? (
                  <span
                    className={`px-1.5 py-0.2 rounded-full text-[10px] tnum ${
                      id === 'issues'
                        ? 'bg-signal-crimson-dim text-signal-crimson'
                        : subTab === id
                          ? 'bg-signal-cyan/20 text-signal-cyan'
                          : 'bg-stratum-raised text-ink-secondary'
                    }`}
                  >
                    {count}
                  </span>
                ) : undefined,
            }))}
          />
        </div>

        <div className="flex items-center gap-2">
          <button
            type="button"
            onClick={() => {
              setEditingAgent(null);
              setDuplicatingAgent(false);
              setStudioOpen(true);
            }}
            className="h-9 px-3.5 rounded-full bg-signal-violet-dim border border-signal-violet/40 text-signal-violet text-xs font-semibold inline-flex items-center gap-1.5"
          >
            <Sparkles className="w-3.5 h-3.5" /> Agent Studio
          </button>
          <button
            type="button"
            disabled={actionsDisabled}
            onClick={() => {
              setEditingJob(null);
              setJobEditorOpen(true);
            }}
            className="h-9 px-3.5 rounded-full bg-signal-cyan text-ink-inverse text-xs font-semibold inline-flex items-center gap-1 disabled:opacity-40"
          >
            <Plus className="w-3.5 h-3.5" /> New Job
          </button>
        </div>
      </div>

      {/* Content */}
      <div className="flex-1 overflow-y-auto p-4 sm:p-6">
        <div className="max-w-6xl mx-auto space-y-4">
          {actionsDisabled && (subTab === 'inbox' || subTab === 'jobs' || subTab === 'issues') && (
            <div className="rounded-2xl bg-signal-amber-dim/50 border border-signal-amber/40 p-4 text-xs text-signal-amber flex flex-wrap items-start justify-between gap-3">
              <div className="space-y-1 flex-1 min-w-[240px]">
                <div className="font-mono uppercase font-semibold">
                  Proactive Actions Scheduler Disabled on Host
                </div>
                <p className="text-ink-secondary">
                  Set <code className="font-mono text-ink-primary">GRAVITY_WELL_ACTIONS_ENABLED=1</code> in{' '}
                  <code className="font-mono text-ink-primary">~/.config/gravity-well/gateway.env</code> (or run{' '}
                  <code className="font-mono text-ink-primary">./gateway/scripts/init_assistant.sh</code>) and restart the gateway to schedule and run proactive jobs. Workflow Bundles and Agent Studio remain fully usable now.
                </p>
              </div>
              <button
                type="button"
                onClick={() => void loadSummary()}
                className="h-8 px-3 rounded-full bg-stratum-base border border-signal-amber/50 text-signal-amber font-mono text-[11px] inline-flex items-center gap-1 shrink-0"
              >
                <RefreshCw className="w-3 h-3" /> Check Again
              </button>
            </div>
          )}

          {banner && (
            <div className="rounded-xl bg-stratum-base border border-signal-cyan/40 px-4 py-2.5 text-xs font-mono text-signal-cyan flex items-center justify-between">
              <span>{banner}</span>
              <button type="button" onClick={() => setBanner(null)} className="text-ink-muted hover:text-ink-primary">
                Dismiss
              </button>
            </div>
          )}

          {/* ── INBOX ──────────────────────────────────────────────────── */}
          {subTab === 'inbox' && (
            <div
              role="tabpanel"
              id={getTabPanelId(tabIdPrefix, 'inbox')}
              aria-labelledby={getTabId(tabIdPrefix, 'inbox')}
              className="space-y-3"
            >
              <div className="flex flex-wrap items-center justify-between gap-2">
                <div role="group" aria-label="Inbox filter" className="flex flex-wrap gap-1.5">
                  {(
                    [
                      ['inbox', 'Inbox'],
                      ['attention', 'Attention'],
                      ['reports', 'Reports'],
                      ['errors', 'Errors'],
                      ['starred', 'Starred'],
                      ['quiet', 'Quiet / [SILENT]'],
                      ['archive', 'Archive'],
                      ['all', 'All'],
                    ] as const
                  ).map(([val, label]) => (
                    <button
                      key={val}
                      type="button"
                      aria-pressed={inboxFilter === val}
                      onClick={() => setInboxFilter(val)}
                      className={`px-2.5 py-1 rounded-full text-[11px] font-mono border ${
                        inboxFilter === val
                          ? 'bg-signal-cyan-dim border-signal-cyan/50 text-signal-cyan'
                          : 'bg-stratum-raised border-hairline text-ink-secondary hover:text-ink-primary'
                      }`}
                    >
                      {label}
                    </button>
                  ))}
                </div>

                <div className="flex items-center gap-2">
                  <div className="relative">
                    <Search className="w-3.5 h-3.5 text-ink-muted absolute left-2.5 top-1/2 -translate-y-1/2" />
                    <FormField label="Search runs" hideLabel>
                      {(field) => (
                        <input
                          {...field}
                          type="search"
                          value={inboxQuery}
                          onChange={(e) => setInboxQuery(e.target.value)}
                          placeholder="Search runs (FTS5)…"
                          className="h-9 w-48 sm:w-60 rounded-[10px] bg-stratum-well border border-hairline pl-8 pr-3 text-xs text-ink-primary placeholder:text-ink-muted"
                        />
                      )}
                    </FormField>
                  </div>
                  <IconButton
                    size="md"
                    onClick={() => void loadRuns()}
                    label="Refresh runs"
                    className="h-9 w-9 rounded-full bg-stratum-raised border border-hairline text-ink-secondary hover:text-ink-primary"
                  >
                    <RefreshCw className={`w-4 h-4 ${runsLoading ? 'animate-spin text-signal-cyan' : ''}`} />
                  </IconButton>
                </div>
              </div>

              {runsLoading && runs.length === 0 ? (
                <div className="py-12 flex justify-center">
                  <Loader2 className="w-5 h-5 animate-spin text-signal-cyan" />
                </div>
              ) : runsError && runs.length === 0 ? (
                <div
                  role="alert"
                  className="rounded-2xl bg-stratum-base border border-signal-crimson/40 p-8 text-center space-y-3"
                >
                  <div className="w-11 h-11 mx-auto rounded-full bg-signal-crimson-dim border border-signal-crimson/35 flex items-center justify-center">
                    <AlertTriangle className="w-5 h-5 text-signal-crimson" />
                  </div>
                  <div className="space-y-1">
                    <p className="text-sm font-semibold text-ink-primary">Unable to load action runs</p>
                    <p className="text-xs text-ink-secondary">{runsError}</p>
                  </div>
                  <button
                    type="button"
                    disabled={runsLoading}
                    onClick={() => void loadRuns()}
                    className="h-9 px-4 rounded-full bg-signal-cyan text-ink-inverse text-xs font-semibold inline-flex items-center gap-1.5 disabled:opacity-50"
                  >
                    <RefreshCw className={`w-3.5 h-3.5 ${runsLoading ? 'animate-spin' : ''}`} />
                    Retry
                  </button>
                </div>
              ) : runs.length === 0 ? (
                <div className="rounded-2xl bg-stratum-base border border-hairline p-10 text-center space-y-2">
                  <p className="text-sm text-ink-secondary">No action runs in "{inboxFilter}".</p>
                  <p className="text-xs text-ink-muted">
                    Create a scheduled job under Jobs or install a starter pack in Bundles.
                  </p>
                </div>
              ) : (
                <div className="space-y-2">
                  {runsError && (
                    <div
                      role="alert"
                      className="rounded-xl bg-signal-crimson-dim/80 border border-signal-crimson/40 px-4 py-2.5 flex items-center justify-between gap-3 text-xs text-signal-crimson"
                    >
                      <span className="truncate">{runsError}</span>
                      <button
                        type="button"
                        disabled={runsLoading}
                        onClick={() => void loadRuns()}
                        className="shrink-0 px-3 py-1 rounded-full bg-stratum-base border border-signal-crimson/40 font-mono text-[11px] hover:bg-signal-crimson/15"
                      >
                        Retry
                      </button>
                    </div>
                  )}
                  {runs.map((run) => (
                    <button
                      key={run.run_id}
                      type="button"
                      onClick={() => setSelectedRunId(run.run_id)}
                      className="block w-full text-left cursor-pointer rounded-2xl bg-stratum-base hover:bg-stratum-raised/70 border border-hairline p-4 transition-colors space-y-1.5 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-signal-cyan focus-visible:ring-offset-2 focus-visible:ring-offset-chassis-void"
                    >
                      <span className="flex items-center justify-between gap-2">
                        <span className="flex items-center gap-2 min-w-0">
                          <span
                            aria-hidden="true"
                            className={`w-2.5 h-2.5 rounded-full shrink-0 ${runStatusDot(
                              run.status,
                              run.attention_level
                            )}`}
                          />
                          <span
                            className={`text-sm truncate ${
                              run.is_read ? 'font-medium text-ink-secondary' : 'font-semibold text-ink-primary'
                            }`}
                          >
                            {run.job_name}
                          </span>
                          {!run.is_read && (
                            <span
                              aria-hidden="true"
                              className="w-2 h-2 rounded-full bg-signal-cyan shrink-0"
                              title="Unread"
                            />
                          )}
                          {run.has_diff && (
                            <span className="px-1.5 py-0.5 rounded bg-signal-violet-dim text-signal-violet text-[10px] font-mono inline-flex items-center gap-0.5">
                              <GitCompare aria-hidden="true" className="w-2.5 h-2.5" /> DIFF
                            </span>
                          )}
                          <span className="px-1.5 py-0.5 rounded bg-stratum-raised text-[10px] font-mono uppercase text-ink-muted">
                            {humanizeStatus(run.status)}
                          </span>
                        </span>
                        <span className="flex items-center gap-2 shrink-0">
                          {run.is_starred && (
                            <Star aria-hidden="true" className="w-3.5 h-3.5 text-signal-amber fill-current" />
                          )}
                          {run.duration_ms > 0 && (
                            <span className="text-[10.5px] font-mono text-ink-muted tnum">
                              {formatDurationMs(run.duration_ms)}
                            </span>
                          )}
                          <span className="text-[11px] font-mono text-ink-muted tnum">
                            {formatRelativeTime(run.started_at)}
                          </span>
                        </span>
                      </span>
                      <span className="text-xs text-ink-secondary line-clamp-2">
                        {run.error_message || run.summary || 'No summary captured.'}
                      </span>
                    </button>
                  ))}
                </div>
              )}
            </div>
          )}

          {/* ── JOBS ───────────────────────────────────────────────────── */}
          {subTab === 'jobs' && (
            <div
              role="tabpanel"
              id={getTabPanelId(tabIdPrefix, 'jobs')}
              aria-labelledby={getTabId(tabIdPrefix, 'jobs')}
              className="space-y-3"
            >
              {jobsLoading && jobs.length === 0 ? (
                <div className="py-12 flex justify-center">
                  <Loader2 className="w-5 h-5 animate-spin text-signal-cyan" />
                </div>
              ) : jobsError && jobs.length === 0 ? (
                <div
                  role="alert"
                  className="rounded-2xl bg-stratum-base border border-signal-crimson/40 p-8 text-center space-y-3"
                >
                  <div className="w-11 h-11 mx-auto rounded-full bg-signal-crimson-dim border border-signal-crimson/35 flex items-center justify-center">
                    <AlertTriangle className="w-5 h-5 text-signal-crimson" />
                  </div>
                  <div className="space-y-1">
                    <p className="text-sm font-semibold text-ink-primary">Unable to load scheduled jobs</p>
                    <p className="text-xs text-ink-secondary">{jobsError}</p>
                  </div>
                  <button
                    type="button"
                    disabled={jobsLoading}
                    onClick={() => void loadJobs()}
                    className="h-9 px-4 rounded-full bg-signal-cyan text-ink-inverse text-xs font-semibold inline-flex items-center gap-1.5 disabled:opacity-50"
                  >
                    <RefreshCw className={`w-3.5 h-3.5 ${jobsLoading ? 'animate-spin' : ''}`} />
                    Retry
                  </button>
                </div>
              ) : jobs.length === 0 ? (
                <div className="rounded-2xl bg-stratum-base border border-hairline p-10 text-center space-y-3">
                  <p className="text-sm text-ink-secondary">No scheduled Action jobs configured yet.</p>
                  {!actionsDisabled && (
                    <button
                      type="button"
                      onClick={() => {
                        setEditingJob(null);
                        setJobEditorOpen(true);
                      }}
                      className="h-9 px-4 rounded-full bg-signal-cyan text-ink-inverse text-xs font-semibold"
                    >
                      Create First Job
                    </button>
                  )}
                </div>
              ) : (
                <>
                  {jobsError && (
                    <div
                      role="alert"
                      className="rounded-xl bg-signal-crimson-dim/80 border border-signal-crimson/40 px-4 py-2.5 flex items-center justify-between gap-3 text-xs text-signal-crimson"
                    >
                      <span className="truncate">{jobsError}</span>
                      <button
                        type="button"
                        disabled={jobsLoading}
                        onClick={() => void loadJobs()}
                        className="shrink-0 px-3 py-1 rounded-full bg-stratum-base border border-signal-crimson/40 font-mono text-[11px] hover:bg-signal-crimson/15"
                      >
                        Retry
                      </button>
                    </div>
                  )}
                  <div className="grid grid-cols-1 lg:grid-cols-2 gap-4">
                  {jobs.map((job) => (
                    <div
                      key={job.job_id}
                      className="rounded-2xl bg-stratum-base border border-hairline p-4 flex flex-col justify-between space-y-3"
                    >
                      <div className="space-y-2">
                        <div className="flex items-start justify-between gap-2">
                          <div className="min-w-0">
                            <div className="flex items-center gap-2">
                              <span
                                className={`w-2.5 h-2.5 rounded-full shrink-0 ${
                                  job.auto_paused_reason || job.failure_streak >= 2
                                    ? 'bg-signal-crimson'
                                    : job.enabled
                                      ? 'bg-signal-emerald'
                                      : 'bg-ink-muted'
                                }`}
                              />
                              <h3 className="text-sm font-semibold text-ink-primary truncate">{job.name}</h3>
                            </div>
                            {job.description && (
                              <p className="text-xs text-ink-secondary mt-0.5">{job.description}</p>
                            )}
                          </div>
                          <span className="shrink-0 px-2 py-0.5 rounded-full bg-stratum-raised border border-hairline text-[10.5px] font-mono text-signal-cyan">
                            {job.trigger_type === 'cron'
                              ? `${job.cron_expr}${job.timezone ? ` (${job.timezone})` : ''}`
                              : job.trigger_type === 'once' && job.run_at
                                ? `once · ${formatLocalDateTime(job.run_at)}`
                                : job.trigger_type}
                          </span>
                        </div>

                        <div className="flex flex-wrap gap-1.5 text-[10.5px] font-mono text-ink-muted tnum">
                          <span className="px-2 py-0.5 rounded bg-stratum-well border border-hairline">
                            {job.model} · {job.thought_level}
                          </span>
                          <span className="px-2 py-0.5 rounded bg-stratum-well border border-hairline">
                            {job.permission_policy}
                          </span>
                          {job.session_mode && (
                            <span className="px-2 py-0.5 rounded bg-stratum-well border border-hairline">
                              {job.session_mode}
                            </span>
                          )}
                          {job.quota_min_5h_percent > 0 && (
                            <span className="px-2 py-0.5 rounded bg-stratum-well border border-hairline">
                              floor {job.quota_min_5h_percent}%/5h
                            </span>
                          )}
                          {job.gate_command.length > 0 && (
                            <span className="px-2 py-0.5 rounded bg-signal-emerald-dim text-signal-emerald">
                              0-tok gate
                            </span>
                          )}
                        </div>

                        {job.auto_paused_reason && (
                          <div className="text-xs font-mono text-signal-crimson bg-signal-crimson-dim/60 rounded-lg px-2.5 py-1.5">
                            Auto-paused: {job.auto_paused_reason}
                          </div>
                        )}

                        <div className="text-[11px] font-mono text-ink-muted tnum">
                          {job.enabled && job.next_run_at && (
                            <span>Next: {formatLocalDateTime(job.next_run_at)} · </span>
                          )}
                          {job.last_run_at
                            ? `Last: ${formatRelativeTime(job.last_run_at)} (${job.last_run_status || 'ok'})`
                            : 'Never run'}
                        </div>
                      </div>

                      <div className="flex items-center justify-between gap-2 pt-2 border-t border-hairline">
                        <div className="flex items-center gap-1.5">
                          <button
                            type="button"
                            disabled={actionsDisabled || triggeringJobId === job.job_id}
                            onClick={() => void handleTriggerJob(job)}
                            className="h-8 px-3 rounded-full bg-signal-cyan text-ink-inverse text-xs font-semibold inline-flex items-center gap-1 disabled:opacity-40"
                          >
                            {triggeringJobId === job.job_id ? (
                              <Loader2 className="w-3 h-3 animate-spin" />
                            ) : (
                              <Play className="w-3 h-3" />
                            )}
                            Run now
                          </button>
                          <button
                            type="button"
                            disabled={actionsDisabled}
                            onClick={() => void handleToggleJobEnabled(job)}
                            className="h-8 px-3 rounded-full bg-stratum-raised border border-hairline text-xs text-ink-primary inline-flex items-center gap-1 disabled:opacity-40"
                          >
                            {job.enabled ? (
                              <>
                                <Pause className="w-3 h-3" /> Pause
                              </>
                            ) : (
                              <>
                                <Play className="w-3 h-3" /> Enable
                              </>
                            )}
                          </button>
                        </div>
                        <div className="flex items-center gap-1">
                          <IconButton
                            size="sm"
                            onClick={() => {
                              setEditingJob(job);
                              setJobEditorOpen(true);
                            }}
                            className="w-8 h-8 rounded-full text-ink-secondary hover:text-ink-primary hover:bg-stratum-raised"
                            label={`Edit job ${job.name}`}
                            tooltip="Edit job"
                          >
                            <Edit3 className="w-3.5 h-3.5" />
                          </IconButton>
                          <IconButton
                            size="sm"
                            onClick={() => void handleDeleteJob(job)}
                            className="w-8 h-8 rounded-full text-ink-muted hover:text-signal-crimson"
                            label={`Delete job ${job.name}`}
                            tooltip="Delete job"
                          >
                            <Trash2 className="w-3.5 h-3.5" />
                          </IconButton>
                        </div>
                      </div>
                    </div>
                  ))}
                  </div>
                </>
              )}
            </div>
          )}

          {/* ── BUNDLES ────────────────────────────────────────────────── */}
          {subTab === 'bundles' && (
            <div
              role="tabpanel"
              id={getTabPanelId(tabIdPrefix, 'bundles')}
              aria-labelledby={getTabId(tabIdPrefix, 'bundles')}
            >
              <BundlesView
                client={client}
                defaultCwd={defaultCwd}
                onInstalledCountChange={setInstalledBundlesCount}
                onBundlesChanged={() => {
                  void loadAgents();
                  void loadJobs();
                  void loadSummary();
                }}
              />
            </div>
          )}

          {/* ── AGENT STUDIO / AGENTS CATALOG ──────────────────────────── */}
          {subTab === 'agents' && (
            <div
              role="tabpanel"
              id={getTabPanelId(tabIdPrefix, 'agents')}
              aria-labelledby={getTabId(tabIdPrefix, 'agents')}
              className="space-y-4"
            >
              <div className="flex items-center justify-between">
                <div>
                  <h2 className="text-sm font-semibold text-ink-primary">Custom &amp; Team Agents</h2>
                  <p className="text-xs text-ink-secondary">
                    Build specialized personal or repository-scoped agents in Agent Studio.
                  </p>
                </div>
                <button
                  type="button"
                  onClick={() => {
                    setEditingAgent(null);
                    setDuplicatingAgent(false);
                    setStudioOpen(true);
                  }}
                  className="h-9 px-4 rounded-full bg-signal-cyan text-ink-inverse text-xs font-semibold inline-flex items-center gap-1.5"
                >
                  <Plus className="w-3.5 h-3.5" /> Create Agent
                </button>
              </div>

              {agentsLoading && agents.length === 0 ? (
                <div className="py-12 flex justify-center">
                  <Loader2 className="w-5 h-5 animate-spin text-signal-cyan" />
                </div>
              ) : agentsError && agents.length === 0 ? (
                <div
                  role="alert"
                  className="rounded-2xl bg-stratum-base border border-signal-crimson/40 p-8 text-center space-y-3"
                >
                  <div className="w-11 h-11 mx-auto rounded-full bg-signal-crimson-dim border border-signal-crimson/35 flex items-center justify-center">
                    <AlertTriangle className="w-5 h-5 text-signal-crimson" />
                  </div>
                  <div className="space-y-1">
                    <p className="text-sm font-semibold text-ink-primary">Unable to load agents</p>
                    <p className="text-xs text-ink-secondary">{agentsError}</p>
                  </div>
                  <button
                    type="button"
                    disabled={agentsLoading}
                    onClick={() => void loadAgents()}
                    className="h-9 px-4 rounded-full bg-signal-cyan text-ink-inverse text-xs font-semibold inline-flex items-center gap-1.5 disabled:opacity-50"
                  >
                    <RefreshCw className={`w-3.5 h-3.5 ${agentsLoading ? 'animate-spin' : ''}`} />
                    Retry
                  </button>
                </div>
              ) : (
                <>
                  {agentsError && (
                    <div
                      role="alert"
                      className="rounded-xl bg-signal-crimson-dim/80 border border-signal-crimson/40 px-4 py-2.5 flex items-center justify-between gap-3 text-xs text-signal-crimson"
                    >
                      <span className="truncate">{agentsError}</span>
                      <button
                        type="button"
                        disabled={agentsLoading}
                        onClick={() => void loadAgents()}
                        className="shrink-0 px-3 py-1 rounded-full bg-stratum-base border border-signal-crimson/40 font-mono text-[11px] hover:bg-signal-crimson/15"
                      >
                        Retry
                      </button>
                    </div>
                  )}
                  <div className="grid grid-cols-1 md:grid-cols-2 lg:grid-cols-3 gap-4">
                  {agents.map((ag) => {
                    const Ic = getAgentIcon(ag.icon);
                    const col = getAgentColor(ag.color);
                    const slug = ag.slug || ag.name;
                    return (
                      <div
                        key={`${ag.scope || 'personal'}-${ag.project_path || ''}-${slug}`}
                        className="rounded-2xl bg-stratum-base border border-hairline p-4 flex flex-col justify-between space-y-3"
                      >
                        <div className="space-y-2">
                          <div className="flex items-start gap-3">
                            <div
                              className={`w-10 h-10 rounded-xl ${col.bgDim} border border-hairline flex items-center justify-center shrink-0`}
                            >
                              <Ic className={`w-5 h-5 ${col.text}`} />
                            </div>
                            <div className="min-w-0 flex-1">
                              <div className="flex items-center gap-1.5 flex-wrap">
                                <h3 className="text-sm font-semibold text-ink-primary truncate">
                                  {ag.display_name || ag.name}
                                </h3>
                                <span className="text-[10px] font-mono px-1.5 py-0.5 rounded bg-stratum-raised text-ink-muted uppercase">
                                  {ag.scope === 'team' ? 'TEAM' : ag.source || 'PERSONAL'}
                                </span>
                              </div>
                              <div className="text-[11px] font-mono text-ink-muted truncate">@{slug}</div>
                            </div>
                          </div>
                          {ag.description && (
                            <p className="text-xs text-ink-secondary line-clamp-2">{ag.description}</p>
                          )}

                          {/* Capability summary chips */}
                          <div className="flex flex-wrap gap-1 text-[10px] font-mono text-ink-muted">
                            {ag.workspace && (
                              <span className="px-1.5 py-0.5 rounded bg-stratum-well border border-hairline text-ink-secondary">
                                {pathBasename(ag.workspace)}
                              </span>
                            )}
                            {ag.default_model && (
                              <span className="px-1.5 py-0.5 rounded bg-stratum-well border border-hairline text-signal-cyan">
                                {ag.default_model}
                              </span>
                            )}
                            {ag.skills && ag.skills.length > 0 && (
                              <span className="px-1.5 py-0.5 rounded bg-stratum-well border border-hairline">
                                {ag.skills.length} skill{ag.skills.length > 1 ? 's' : ''}
                              </span>
                            )}
                            {ag.rules && ag.rules.length > 0 && (
                              <span className="px-1.5 py-0.5 rounded bg-stratum-well border border-hairline">
                                {ag.rules.length} rule{ag.rules.length > 1 ? 's' : ''}
                              </span>
                            )}
                            {ag.mcp_servers && ag.mcp_servers.length > 0 && (
                              <span className="px-1.5 py-0.5 rounded bg-stratum-well border border-hairline">
                                {ag.mcp_servers.length} MCP
                              </span>
                            )}
                            {ag.default_sandbox && (
                              <span className="px-1.5 py-0.5 rounded bg-signal-emerald-dim text-signal-emerald">
                                Sandbox
                              </span>
                            )}
                          </div>
                        </div>

                        <div className="flex items-center justify-between gap-2 pt-2 border-t border-hairline">
                          <button
                            type="button"
                            onClick={() => onStartChatWithAgent(ag)}
                            className="h-8 px-3 rounded-full bg-signal-cyan-dim text-signal-cyan text-xs font-mono inline-flex items-center gap-1.5"
                          >
                            <MessageSquare className="w-3.5 h-3.5" /> Start Chat
                          </button>

                          <div className="flex items-center gap-1">
                            <IconButton
                              size="sm"
                              onClick={() => {
                                setEditingAgent(ag);
                                setDuplicatingAgent(true);
                                setStudioOpen(true);
                              }}
                              className="w-8 h-8 rounded-full text-ink-secondary hover:text-ink-primary hover:bg-stratum-raised"
                              label={`Duplicate agent ${ag.name}`}
                              tooltip="Duplicate agent"
                            >
                              <Copy className="w-3.5 h-3.5" />
                            </IconButton>
                            {ag.editable && (
                              <>
                                <IconButton
                                  size="sm"
                                  onClick={() => {
                                    setEditingAgent(ag);
                                    setDuplicatingAgent(false);
                                    setStudioOpen(true);
                                  }}
                                  className="w-8 h-8 rounded-full text-ink-secondary hover:text-ink-primary hover:bg-stratum-raised"
                                  label={`Edit agent ${ag.name} in Agent Studio`}
                                  tooltip="Edit in Agent Studio"
                                >
                                  <Edit3 className="w-3.5 h-3.5" />
                                </IconButton>
                                <IconButton
                                  size="sm"
                                  onClick={() => void handleDeleteAgent(ag)}
                                  className="w-8 h-8 rounded-full text-ink-muted hover:text-signal-crimson"
                                  label={`Delete agent ${ag.name}`}
                                  tooltip="Delete agent"
                                >
                                  <Trash2 className="w-3.5 h-3.5" />
                                </IconButton>
                              </>
                            )}
                          </div>
                        </div>
                      </div>
                    );
                  })}
                  </div>
                </>
              )}
            </div>
          )}

          {/* ── ISSUES ─────────────────────────────────────────────────── */}
          {subTab === 'issues' && (
            <div
              role="tabpanel"
              id={getTabPanelId(tabIdPrefix, 'issues')}
              aria-labelledby={getTabId(tabIdPrefix, 'issues')}
              className="space-y-4"
            >
              {issuesLoading && !issues && !issuesError ? (
                <div className="py-12 flex justify-center">
                  <Loader2 className="w-5 h-5 animate-spin text-signal-cyan" />
                </div>
              ) : issuesError ? (
                <div className="py-10 flex items-center justify-center">
                  <div
                    role="alert"
                    className="w-full max-w-md rounded-2xl bg-stratum-base border border-signal-crimson/40 p-8 flex flex-col items-center text-center"
                  >
                    <div className="w-12 h-12 rounded-full bg-signal-crimson-dim border border-signal-crimson/35 flex items-center justify-center mb-5">
                      <AlertTriangle className="w-6 h-6 text-signal-crimson" />
                    </div>
                    <h2 className="text-base font-semibold text-ink-primary mb-2">
                      Unable to load action issues
                    </h2>
                    <p className="text-xs sm:text-sm text-ink-secondary mb-6 leading-relaxed">
                      {/[.!?]$/.test(issuesError) ? issuesError : `${issuesError}.`} Job health cannot be verified right now.
                    </p>
                    <button
                      type="button"
                      disabled={issuesLoading}
                      onClick={() => void loadIssues()}
                      className="inline-flex items-center justify-center gap-2 rounded-full bg-signal-cyan text-ink-inverse px-5 py-2.5 text-xs font-semibold transition-opacity hover:opacity-90 disabled:opacity-50 mb-4"
                    >
                      <RefreshCw className={`w-4 h-4 ${issuesLoading ? 'animate-spin' : ''}`} />
                      <span>{issuesLoading ? 'Checking…' : 'Retry Check'}</span>
                    </button>
                    <p className="text-[11px] font-mono text-ink-muted">
                      Last attempt failed just now
                    </p>
                  </div>
                </div>
              ) : issues && issues.broken_jobs.length === 0 && issues.failed_runs.length === 0 ? (
                <div className="rounded-2xl bg-stratum-base border border-hairline p-10 text-center text-xs text-signal-emerald font-mono">
                  All clear — no broken jobs or recent failed runs.
                </div>
              ) : issues ? (
                <>
                  {issues.broken_jobs.length > 0 && (
                    <div className="space-y-2">
                      <h3 className="text-xs font-mono uppercase tracking-wider text-signal-crimson">
                        Broken / Overdue Jobs ({issues.broken_jobs.length})
                      </h3>
                      {issues.broken_jobs.map((job) => (
                        <div
                          key={job.job_id}
                          className="rounded-2xl bg-stratum-base border border-signal-crimson/40 p-4 flex flex-wrap items-center justify-between gap-3"
                        >
                          <div>
                            <div className="text-sm font-semibold text-ink-primary">{job.name}</div>
                            <div className="text-xs font-mono text-signal-crimson mt-0.5">
                              {(job.issue_reasons || []).join(' · ') || 'Needs attention'}
                            </div>
                          </div>
                          <div className="flex flex-wrap gap-2">
                            {!job.enabled && (
                              <button
                                type="button"
                                onClick={() => void handleToggleJobEnabled(job)}
                                className="h-8 px-3 rounded-full bg-signal-cyan text-ink-inverse text-xs font-semibold"
                              >
                                Re-enable &amp; Reset Streak
                              </button>
                            )}
                            <button
                              type="button"
                              disabled={actionsDisabled || triggeringJobId === job.job_id}
                              onClick={() => void handleTriggerJob(job)}
                              className="h-8 px-3 rounded-full bg-stratum-raised border border-hairline text-xs text-signal-cyan inline-flex items-center gap-1 disabled:opacity-40"
                            >
                              <RotateCcw className="w-3 h-3" /> Retry now
                            </button>
                            <button
                              type="button"
                              onClick={() => {
                                setEditingJob(job);
                                setJobEditorOpen(true);
                              }}
                              className="h-8 px-3 rounded-full bg-stratum-raised border border-hairline text-xs text-ink-primary"
                            >
                              Edit
                            </button>
                          </div>
                        </div>
                      ))}
                    </div>
                  )}

                  {issues.failed_runs.length > 0 && (
                    <div className="space-y-2">
                      <h3 className="text-xs font-mono uppercase tracking-wider text-signal-amber">
                        Recent Failed / Skipped Runs ({issues.failed_runs.length})
                      </h3>
                      {issues.failed_runs.map((run) => {
                        const isQuota = run.status === 'skipped_quota';
                        return (
                          <div
                            key={run.run_id}
                            className="rounded-2xl bg-stratum-base hover:bg-stratum-raised/70 border border-hairline p-3.5 flex items-center justify-between gap-3 transition-colors"
                          >
                            <button
                              type="button"
                              onClick={() => setSelectedRunId(run.run_id)}
                              className="min-w-0 flex-1 text-left cursor-pointer rounded-xl focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-signal-cyan focus-visible:ring-offset-2 focus-visible:ring-offset-stratum-base"
                            >
                              <span className="flex items-center gap-2">
                                <span className="text-sm font-medium text-ink-primary truncate">
                                  {run.job_name}
                                </span>
                                <span
                                  className={`px-1.5 py-0.5 rounded text-[10px] font-mono uppercase ${
                                    isQuota
                                      ? 'bg-signal-amber-dim text-signal-amber'
                                      : 'bg-signal-crimson-dim text-signal-crimson'
                                  }`}
                                >
                                  {humanizeStatus(run.status)}
                                </span>
                              </span>
                              <span className="block text-xs text-ink-secondary truncate mt-0.5">
                                {run.error_message || run.summary}
                              </span>
                            </button>
                            <div className="flex items-center gap-2 shrink-0">
                              <button
                                type="button"
                                aria-label={`Retry ${run.job_name}`}
                                disabled={retryingRunId === run.run_id}
                                onClick={() => void handleRetryFailedRun(run)}
                                className="h-7 px-2.5 rounded-full bg-stratum-raised border border-hairline text-[11px] font-mono text-signal-cyan inline-flex items-center gap-1 disabled:opacity-40 cursor-pointer focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-signal-cyan focus-visible:ring-offset-2 focus-visible:ring-offset-stratum-base"
                              >
                                <RotateCcw aria-hidden="true" className="w-3 h-3" /> Retry
                              </button>
                              <span className="text-[11px] font-mono text-ink-muted tnum">
                                {formatRelativeTime(run.started_at)}
                              </span>
                            </div>
                          </div>
                        );
                      })}
                    </div>
                  )}
                </>
              ) : null}
            </div>
          )}
        </div>
      </div>

      {/* Modals */}
      {selectedRunId && (
        <ActionRunDetailModal
          client={client}
          runId={selectedRunId}
          refreshSignal={refreshSignal}
          onClose={() => setSelectedRunId(null)}
          onUpdated={() => {
            void loadRuns();
            void loadSummary();
            void loadIssues();
          }}
          onContinueInChat={(snap) => {
            setSelectedRunId(null);
            onContinueInChat(snap);
          }}
        />
      )}

      {jobEditorOpen && (
        <ActionJobEditorModal
          client={client}
          defaultCwd={defaultCwd}
          existingJob={editingJob}
          agents={agents}
          onClose={() => {
            setJobEditorOpen(false);
            setEditingJob(null);
          }}
          onSaved={() => {
            setJobEditorOpen(false);
            setEditingJob(null);
            void loadJobs();
            void loadSummary();
          }}
        />
      )}

      {studioOpen && (
        <AgentStudioModal
          client={client}
          defaultCwd={defaultCwd}
          existingAgent={editingAgent}
          isDuplicate={duplicatingAgent}
          onClose={() => {
            setStudioOpen(false);
            setEditingAgent(null);
            setDuplicatingAgent(false);
          }}
          onSaved={(saved) => {
            setStudioOpen(false);
            setEditingAgent(null);
            setDuplicatingAgent(false);
            setBanner(`Saved agent "${saved.display_name || saved.name}".`);
            void loadAgents(saved.scope === 'team' ? saved.project_path || undefined : undefined);
          }}
        />
      )}

      {confirmDialog}
    </div>
  );
}
