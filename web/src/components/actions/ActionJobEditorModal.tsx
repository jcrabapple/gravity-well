import { useEffect, useMemo, useState } from 'react';
import { CalendarClock, FolderOpen, Loader2, Shield, Webhook, X } from 'lucide-react';
import type { GatewayClient } from '../../api/client';
import type { ActionJob, AgentSummary, EcosystemModelItem } from '../../api/types';
import {
  describeCronExpression,
  formatLocalDateTime,
  formatModelFamilyLabel,
} from '../../utils/format';
import { FolderPickerModal } from '../FolderPickerModal';
import { FormField } from '../ui/FormField';
import { IconButton } from '../IconButton';
import { AccessibleDialog } from '../ui/AccessibleDialog';

interface ActionJobEditorModalProps {
  client: GatewayClient;
  defaultCwd: string;
  existingJob?: ActionJob | null;
  agents: AgentSummary[];
  onClose: () => void;
  onSaved: (job: ActionJob) => void;
}

const CRON_PRESETS = [
  { label: 'Hourly', expr: '@hourly' },
  { label: 'Daily 7:00 AM', expr: '0 7 * * *' },
  { label: 'Weekdays 8:30 AM', expr: '30 8 * * 1-5' },
  { label: 'Every 4 hours', expr: '0 */4 * * *' },
  { label: 'Sunday 9:00 AM', expr: '0 9 * * 0' },
];

const PERMISSION_POLICIES = [
  { value: 'auto_sandbox', label: 'auto_sandbox (recommended)' },
  { value: 'read_only', label: 'read_only (no writes or shell)' },
  { value: 'ask_with_timeout', label: 'ask_with_timeout (prompt user)' },
  { value: 'allowlist_only', label: 'allowlist_only (allowed commands only)' },
  { value: 'unrestricted', label: 'unrestricted (high risk — full host access)' },
];

function nextTopOfHourLocalInput(): string {
  const d = new Date();
  d.setMinutes(0, 0, 0);
  d.setHours(d.getHours() + 1);
  const pad = (n: number) => String(n).padStart(2, '0');
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}T${pad(d.getHours())}:${pad(d.getMinutes())}`;
}

function isoToLocalInput(iso?: string | null): string {
  if (!iso) return nextTopOfHourLocalInput();
  const ts = Date.parse(iso);
  if (Number.isNaN(ts)) return nextTopOfHourLocalInput();
  const d = new Date(ts);
  const pad = (n: number) => String(n).padStart(2, '0');
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}T${pad(d.getHours())}:${pad(d.getMinutes())}`;
}

function localInputToUtcIso(localStr: string): string | null {
  if (!localStr.trim()) return null;
  const ts = Date.parse(localStr);
  if (Number.isNaN(ts)) return null;
  return new Date(ts).toISOString();
}

function validateRunAtLocal(localStr: string): string | null {
  const trimmed = localStr.trim();
  if (!trimmed) return 'Run date and time is required.';
  if (Number.isNaN(Date.parse(trimmed))) return 'Enter a valid date and time.';
  return null;
}

export function ActionJobEditorModal({
  client,
  defaultCwd,
  existingJob,
  agents,
  onClose,
  onSaved,
}: ActionJobEditorModalProps) {
  const [name, setName] = useState(existingJob?.name || '');
  const [description, setDescription] = useState(existingJob?.description || '');
  const [enabled, setEnabled] = useState(existingJob ? existingJob.enabled : true);
  const [triggerType, setTriggerType] = useState(existingJob?.trigger_type || 'cron');
  const [cronExpr, setCronExpr] = useState(existingJob?.cron_expr || '0 7 * * *');
  const [timezone, setTimezone] = useState(
    existingJob?.timezone || Intl.DateTimeFormat().resolvedOptions().timeZone || 'America/New_York'
  );
  const [runAtLocal, setRunAtLocal] = useState(() => isoToLocalInput(existingJob?.run_at));
  const [sessionMode, setSessionMode] = useState<'ephemeral' | 'rolling'>(
    existingJob?.session_mode === 'rolling' ? 'rolling' : 'ephemeral'
  );
  const [cwd, setCwd] = useState(existingJob?.cwd || defaultCwd);
  const [folderPickerOpen, setFolderPickerOpen] = useState(false);
  const [prompt, setPrompt] = useState(existingJob?.prompt || '');
  const [agent, setAgent] = useState(existingJob?.agent || '');
  const [model, setModel] = useState(existingJob?.model || '');
  const [ecoModels, setEcoModels] = useState<EcosystemModelItem[]>([]);
  const [hostDefaultModel, setHostDefaultModel] = useState<string | null>(null);
  const [modelsLoading, setModelsLoading] = useState(true);
  const [modelsLoadFailed, setModelsLoadFailed] = useState(false);
  const [useCustomModel, setUseCustomModel] = useState(false);
  const [thoughtLevel, setThoughtLevel] = useState(existingJob?.thought_level || 'low');
  const [permissionPolicy, setPermissionPolicy] = useState(() => {
    const raw = existingJob?.permission_policy || 'auto_sandbox';
    return PERMISSION_POLICIES.some((p) => p.value === raw) ? raw : 'auto_sandbox';
  });
  const [quotaMin5h, setQuotaMin5h] = useState(existingJob?.quota_min_5h_percent ?? 20);
  const [quotaMinWeekly, setQuotaMinWeekly] = useState(existingJob?.quota_min_weekly_percent ?? 15);
  const [maxDurationSec, setMaxDurationSec] = useState(
    Math.min(1800, existingJob?.max_duration_seconds ?? 300)
  );
  const [maxToolCalls, setMaxToolCalls] = useState(existingJob?.max_tool_calls ?? 40);
  const [gateCmdText, setGateCmdText] = useState((existingJob?.gate_command || []).join(' '));
  const [notifyOn, setNotifyOn] = useState(() => {
    const raw = existingJob?.notify_on || 'attention_and_errors';
    return raw === 'always' || raw === 'never' || raw === 'attention_and_errors'
      ? raw
      : 'attention_and_errors';
  });

  const [cronPreview, setCronPreview] = useState<string[]>([]);
  const [cronError, setCronError] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    let cancelled = false;
    setModelsLoading(true);
    setModelsLoadFailed(false);
    client
      .listModels()
      .then((res) => {
        if (cancelled) return;
        setEcoModels(res.items || []);
        setHostDefaultModel(res.gateway_default_model || res.default_model_id || null);
        setModelsLoading(false);
      })
      .catch(() => {
        if (cancelled) return;
        setEcoModels([]);
        setHostDefaultModel(null);
        setModelsLoadFailed(true);
        setModelsLoading(false);
      });
    return () => {
      cancelled = true;
    };
  }, [client]);

  const modelChoices = useMemo(() => {
    const seen = new Set<string>();
    const out: { value: string; label: string }[] = [];
    for (const m of ecoModels) {
      const id = (m.family || m.model_id || '').trim();
      if (id && !seen.has(id)) {
        seen.add(id);
        out.push({ value: id, label: formatModelFamilyLabel(m.display_name, id) });
      }
    }
    const savedModel = (existingJob?.model || '').trim();
    if (savedModel && !seen.has(savedModel)) {
      seen.add(savedModel);
      out.unshift({ value: savedModel, label: `${savedModel} (saved)` });
    }
    const currentModel = model.trim();
    if (currentModel && !seen.has(currentModel)) {
      seen.add(currentModel);
      out.unshift({ value: currentModel, label: currentModel });
    }
    return out;
  }, [ecoModels, existingJob?.model, model]);

  const hostDefaultLabel = useMemo(() => {
    if (!hostDefaultModel) return 'Host default';
    const match = ecoModels.find(
      (m) => m.family === hostDefaultModel || m.model_id === hostDefaultModel
    );
    const display = formatModelFamilyLabel(match?.display_name, hostDefaultModel);
    return `Host default (${display})`;
  }, [ecoModels, hostDefaultModel]);

  const showCustomModelInput =
    useCustomModel || modelsLoadFailed || (!modelsLoading && modelChoices.length === 0 && !hostDefaultModel);

  const effectiveCronError =
    triggerType === 'cron'
      ? !cronExpr.trim()
        ? 'Cron expression is required.'
        : cronError
      : null;

  const effectiveOnceError = triggerType === 'once' ? validateRunAtLocal(runAtLocal) : null;

  const canSubmit =
    !submitting &&
    Boolean(name.trim()) &&
    Boolean(prompt.trim()) &&
    !effectiveCronError &&
    !effectiveOnceError;

  useEffect(() => {
    if (triggerType !== 'cron' || !cronExpr.trim()) {
      setCronPreview([]);
      setCronError(null);
      return;
    }
    const timer = window.setTimeout(() => {
      client
        .previewCron(cronExpr.trim(), timezone.trim() || 'UTC', 3)
        .then((res) => {
          setCronPreview(res.next_runs || []);
          setCronError(null);
        })
        .catch((err) => {
          setCronPreview([]);
          setCronError(err instanceof Error ? err.message : 'Invalid cron expression');
        });
    }, 300);
    return () => window.clearTimeout(timer);
  }, [client, triggerType, cronExpr, timezone]);

  async function handleSubmit(e: React.SyntheticEvent<HTMLFormElement>) {
    e.preventDefault();
    if (!canSubmit) return;
    setSubmitting(true);
    setError(null);

    const gateCommand = gateCmdText
      .trim()
      .split(/\s+/)
      .filter(Boolean);

    const effectiveModel = model.trim() || hostDefaultModel || undefined;

    const payload: Record<string, unknown> = {
      name: name.trim(),
      description: description.trim(),
      enabled,
      trigger_type: triggerType,
      cron_expr: triggerType === 'cron' ? cronExpr.trim() : null,
      timezone: timezone.trim() || 'America/New_York',
      run_at: triggerType === 'once' ? localInputToUtcIso(runAtLocal) : null,
      session_mode: sessionMode,
      cwd: cwd.trim() || defaultCwd,
      prompt: prompt.trim(),
      agent: agent || null,
      ...(effectiveModel ? { model: effectiveModel } : {}),
      thought_level: thoughtLevel,
      permission_policy: permissionPolicy,
      quota_min_5h_percent: Number(quotaMin5h) || 0,
      quota_min_weekly_percent: Number(quotaMinWeekly) || 0,
      max_duration_seconds: Math.max(30, Math.min(1800, Number(maxDurationSec) || 300)),
      max_tool_calls: Number(maxToolCalls) || 40,
      gate_command: gateCommand,
      notify_on: notifyOn,
    };

    try {
      const saved = existingJob
        ? await client.updateActionJob(existingJob.job_id, payload)
        : await client.createActionJob(payload);
      onSaved(saved);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to save job');
    } finally {
      setSubmitting(false);
    }
  }

  const cronSummary = triggerType === 'cron' ? describeCronExpression(cronExpr) : '';
  const onceUtcIso = triggerType === 'once' ? localInputToUtcIso(runAtLocal) : null;

  return (
    <>
      <AccessibleDialog
        onClose={onClose}
        variant="modal"
        backdropClassName="fixed inset-0 z-50 bg-black/75 flex items-end sm:items-center justify-center p-0 sm:p-4"
        panelClassName="w-full sm:max-w-2xl max-h-[92vh] flex flex-col rounded-t-2xl sm:rounded-2xl bg-stratum-base border border-hairline-strong overflow-hidden"
      >
        {({ titleId }) => (
          <>
            <div className="flex items-center justify-between px-5 py-3.5 border-b border-hairline">
              <h2 id={titleId} className="text-[15px] font-semibold text-ink-primary">
                {existingJob ? 'Edit Action Job' : 'New Action Job'}
              </h2>
          <IconButton
            size="md"
            onClick={onClose}
            label="Close"
            className="w-9 h-9 rounded-full text-ink-secondary hover:text-ink-primary hover:bg-stratum-raised"
          >
            <X className="w-4 h-4" />
          </IconButton>
        </div>

        <form onSubmit={handleSubmit} className="overflow-y-auto p-5 space-y-4">
          {error && (
            <div className="rounded-[10px] bg-signal-crimson-dim border border-signal-crimson/40 px-3 py-2 text-xs font-mono text-signal-crimson">
              {error}
            </div>
          )}

          {/* Basics */}
          <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
            <FormField label="Job Name" required className="space-y-1">
              {(field) => (
                <input
                  {...field}
                  type="text"
                  required
                  value={name}
                  onChange={(e) => setName(e.target.value)}
                  placeholder="Morning Briefing"
                  className="w-full h-10 rounded-[10px] bg-stratum-well border border-hairline px-3 text-sm text-ink-primary"
                />
              )}
            </FormField>
            <FormField label="Description" className="space-y-1">
              {(field) => (
                <input
                  {...field}
                  type="text"
                  value={description}
                  onChange={(e) => setDescription(e.target.value)}
                  placeholder="Short summary of what this job monitors"
                  className="w-full h-10 rounded-[10px] bg-stratum-well border border-hairline px-3 text-sm text-ink-primary"
                />
              )}
            </FormField>
          </div>

          {/* Schedule */}
          <div className="rounded-xl bg-chassis-void border border-hairline p-3.5 space-y-3">
            <div className="flex items-center justify-between">
              <span className="inline-flex items-center gap-1.5 text-[11px] font-mono uppercase tracking-wider text-signal-cyan">
                <CalendarClock className="w-3.5 h-3.5" /> Schedule &amp; Trigger
              </span>
              <label className="inline-flex items-center gap-2 text-xs text-ink-secondary cursor-pointer">
                <input
                  type="checkbox"
                  checked={enabled}
                  onChange={(e) => setEnabled(e.target.checked)}
                  className="accent-signal-cyan"
                />
                Enabled
              </label>
            </div>

            <div className="grid grid-cols-2 sm:grid-cols-4 gap-1.5">
              {(['cron', 'once', 'manual', 'webhook'] as const).map((tt) => (
                <button
                  key={tt}
                  type="button"
                  onClick={() => setTriggerType(tt)}
                  className={`h-9 rounded-[8px] text-xs font-mono uppercase border ${
                    triggerType === tt
                      ? 'bg-signal-cyan-dim border-signal-cyan/50 text-signal-cyan'
                      : 'bg-stratum-raised border-hairline text-ink-secondary hover:text-ink-primary'
                  }`}
                >
                  {tt}
                </button>
              ))}
            </div>

            {triggerType === 'cron' && (
              <div className="space-y-2">
                <div className="grid grid-cols-1 sm:grid-cols-2 gap-2.5">
                  <FormField
                    label="5-Field Cron"
                    error={effectiveCronError}
                    className="space-y-1"
                    labelClassName="block text-[10.5px] font-mono text-ink-muted"
                  >
                    {(field) => (
                      <input
                        {...field}
                        type="text"
                        value={cronExpr}
                        onChange={(e) => setCronExpr(e.target.value)}
                        placeholder="0 7 * * *"
                        className={`w-full h-9 rounded-[8px] bg-stratum-well border px-2.5 font-mono text-xs text-ink-primary ${
                          effectiveCronError ? 'border-signal-crimson' : 'border-hairline'
                        }`}
                      />
                    )}
                  </FormField>
                  <FormField
                    label="Timezone"
                    className="space-y-1"
                    labelClassName="block text-[10.5px] font-mono text-ink-muted"
                  >
                    {(field) => (
                      <input
                        {...field}
                        type="text"
                        value={timezone}
                        onChange={(e) => setTimezone(e.target.value)}
                        placeholder="America/New_York"
                        className="w-full h-9 rounded-[8px] bg-stratum-well border border-hairline px-2.5 font-mono text-xs text-ink-primary"
                      />
                    )}
                  </FormField>
                </div>
                <div className="flex flex-wrap gap-1.5">
                  {CRON_PRESETS.map((p) => (
                    <button
                      key={p.expr}
                      type="button"
                      onClick={() => setCronExpr(p.expr)}
                      className={`px-2.5 py-1 rounded-full border text-[11px] font-mono ${
                        cronExpr.trim() === p.expr
                          ? 'bg-signal-cyan-dim border-signal-cyan/50 text-signal-cyan'
                          : 'bg-stratum-raised border-hairline text-ink-secondary hover:text-ink-primary'
                      }`}
                    >
                      {p.label}
                    </button>
                  ))}
                </div>
                {!effectiveCronError && cronSummary && (
                  <div className="text-xs text-signal-cyan font-medium">{cronSummary}</div>
                )}
                {!effectiveCronError && cronPreview.length > 0 && (
                  <div className="text-[11px] font-mono text-ink-secondary tnum">
                    Next runs: {cronPreview.map((iso) => formatLocalDateTime(iso)).join(' · ')}
                  </div>
                )}
              </div>
            )}

            {triggerType === 'once' && (
              <FormField
                label="Run At (Local Date & Time)"
                error={effectiveOnceError}
                labelClassName="block text-[10.5px] font-mono text-ink-muted"
              >
                {(field) => (
                  <>
                    <input
                      {...field}
                      type="datetime-local"
                      value={runAtLocal}
                      onChange={(e) => setRunAtLocal(e.target.value)}
                      className={`w-full h-9 rounded-[8px] bg-stratum-well border px-2.5 font-mono text-xs text-ink-primary ${
                        effectiveOnceError ? 'border-signal-crimson' : 'border-hairline'
                      }`}
                    />
                    {!effectiveOnceError && onceUtcIso && (
                      <div className="text-[10.5px] font-mono text-ink-muted tnum">
                        UTC ISO: {onceUtcIso}
                      </div>
                    )}
                  </>
                )}
              </FormField>
            )}

            {triggerType === 'webhook' && (
              <div className="rounded-xl bg-stratum-base border border-signal-cyan/35 p-3 space-y-1.5 text-[11px] font-mono">
                <div className="inline-flex items-center gap-1.5 text-signal-cyan uppercase tracking-wider font-semibold">
                  <Webhook className="w-3.5 h-3.5" /> Authenticated Webhook Endpoint
                </div>
                <div className="text-ink-primary break-all">
                  POST {window.location.origin}/api/actions/jobs/
                  {existingJob?.job_id || '<job_id>'}/run
                </div>
                <div className="text-ink-secondary">
                  Header: Authorization: Bearer &lt;GRAVITY_WELL_TOKEN&gt;
                </div>
                <div className="text-ink-muted">
                  Body: {'{"trigger_source": "webhook", "payload": "..."}'}
                </div>
              </div>
            )}
          </div>

          {/* Prompt & Execution */}
          <FormField label="Prompt Instructions" required>
            {(field) => (
              <textarea
                {...field}
                required
                rows={4}
                value={prompt}
                onChange={(e) => setPrompt(e.target.value)}
                placeholder="What should Antigravity check or summarize? Tip: instruct it to reply [SILENT] if nothing needs attention."
                className="w-full rounded-[10px] bg-stratum-well border border-hairline p-3 text-sm text-ink-primary placeholder:text-ink-muted"
              />
            )}
          </FormField>

          {/* Session Mode */}
          <fieldset className="space-y-1.5 border-0 p-0 m-0 min-w-0">
            <legend className="text-[11px] font-mono uppercase text-ink-secondary">Session Mode</legend>
            <div className="grid grid-cols-2 gap-2">
              {(
                [
                  ['ephemeral', 'Ephemeral', 'Fresh isolated session on every run'],
                  ['rolling', 'Rolling', 'Continues a persistent session across runs'],
                ] as const
              ).map(([val, label, desc]) => (
                <button
                  key={val}
                  type="button"
                  onClick={() => setSessionMode(val)}
                  className={`p-2.5 rounded-xl border text-left ${
                    sessionMode === val
                      ? 'bg-signal-cyan-dim border-signal-cyan/50 text-ink-primary'
                      : 'bg-stratum-raised border-hairline text-ink-secondary'
                  }`}
                >
                  <div className="text-xs font-mono font-semibold">{label}</div>
                  <div className="text-[10.5px] text-ink-muted mt-0.5">{desc}</div>
                </button>
              ))}
            </div>
          </fieldset>

          <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
            <FormField
              label="Workspace (cwd)"
              className="space-y-1"
              labelAction={
                <button
                  type="button"
                  onClick={() => setFolderPickerOpen(true)}
                  className="text-[11px] font-mono text-signal-cyan hover:underline inline-flex items-center gap-1"
                >
                  <FolderOpen className="w-3 h-3" /> Browse
                </button>
              }
            >
              {(field) => (
                <input
                  {...field}
                  type="text"
                  value={cwd}
                  onChange={(e) => setCwd(e.target.value)}
                  className="w-full h-10 rounded-[10px] bg-stratum-well border border-hairline px-3 font-mono text-xs text-ink-primary"
                />
              )}
            </FormField>
            <FormField label="Agent" className="space-y-1">
              {(field) => (
                <select
                  {...field}
                  value={agent}
                  onChange={(e) => setAgent(e.target.value)}
                  className="w-full h-10 rounded-[10px] bg-stratum-well border border-hairline px-2.5 font-mono text-xs text-ink-primary"
                >
                  <option value="">Default agent</option>
                  {agent && !agents.some((a) => (a.slug || a.name) === agent) && (
                    <option value={agent}>{agent} (saved)</option>
                  )}
                  {agents.map((a) => (
                    <option key={a.slug || a.name} value={a.slug || a.name}>
                      {a.display_name || a.name}
                    </option>
                  ))}
                </select>
              )}
            </FormField>
            <FormField
              label="Model"
              className="space-y-1"
              hint={
                modelsLoadFailed
                  ? 'Model catalog unavailable — enter a model ID manually or leave blank for host default.'
                  : undefined
              }
              labelAction={
                !modelsLoadFailed && (modelChoices.length > 0 || Boolean(hostDefaultModel)) ? (
                  <button
                    type="button"
                    onClick={() => setUseCustomModel((prev) => !prev)}
                    className="text-[11px] font-mono text-signal-cyan hover:underline"
                  >
                    {useCustomModel ? 'Use catalog' : 'Custom ID'}
                  </button>
                ) : undefined
              }
            >
              {(field) =>
                showCustomModelInput ? (
                  <input
                    {...field}
                    type="text"
                    value={model}
                    onChange={(e) => setModel(e.target.value)}
                    placeholder={hostDefaultModel || 'Host default'}
                    className="w-full h-10 rounded-[10px] bg-stratum-well border border-hairline px-3 font-mono text-xs text-ink-primary placeholder:text-ink-muted"
                  />
                ) : (
                  <select
                    {...field}
                    value={model}
                    onChange={(e) => setModel(e.target.value)}
                    className="w-full h-10 rounded-[10px] bg-stratum-well border border-hairline px-2.5 font-mono text-xs text-ink-primary"
                  >
                    <option value="">{hostDefaultLabel}</option>
                    {modelChoices.map((o) => (
                      <option key={o.value} value={o.value}>
                        {o.label}
                      </option>
                    ))}
                  </select>
                )
              }
            </FormField>
            <FormField label="Thought Level" className="space-y-1">
              {(field) => (
                <select
                  {...field}
                  value={thoughtLevel}
                  onChange={(e) => setThoughtLevel(e.target.value)}
                  className="w-full h-10 rounded-[10px] bg-stratum-well border border-hairline px-2.5 font-mono text-xs text-ink-primary"
                >
                  <option value="low">low</option>
                  <option value="medium">medium</option>
                  <option value="high">high</option>
                  <option value="xhigh">xhigh</option>
                </select>
              )}
            </FormField>
          </div>

          {/* Guardrails & Pre-Flight Gate */}
          <div className="rounded-xl bg-chassis-void border border-hairline p-3.5 space-y-3">
            <div className="inline-flex items-center gap-1.5 text-[11px] font-mono uppercase tracking-wider text-signal-emerald">
              <Shield className="w-3.5 h-3.5" /> Guardrails &amp; Zero-Token Gate
            </div>

            <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
              <FormField
                label="Permission Policy"
                className="space-y-1"
                labelClassName="block text-[10.5px] font-mono text-ink-muted"
              >
                {(field) => (
                  <select
                    {...field}
                    value={permissionPolicy}
                    onChange={(e) => setPermissionPolicy(e.target.value)}
                    className={`w-full h-9 rounded-[8px] bg-stratum-well border px-2.5 font-mono text-xs ${
                      permissionPolicy === 'unrestricted'
                        ? 'border-signal-crimson text-signal-crimson'
                        : 'border-hairline text-ink-primary'
                    }`}
                  >
                    {PERMISSION_POLICIES.map((p) => (
                      <option key={p.value} value={p.value}>
                        {p.label}
                      </option>
                    ))}
                  </select>
                )}
              </FormField>
              <FormField
                label="Notify On"
                className="space-y-1"
                labelClassName="block text-[10.5px] font-mono text-ink-muted"
              >
                {(field) => (
                  <select
                    {...field}
                    value={notifyOn}
                    onChange={(e) => setNotifyOn(e.target.value)}
                    className="w-full h-9 rounded-[8px] bg-stratum-well border border-hairline px-2.5 font-mono text-xs text-ink-primary"
                  >
                    <option value="attention_and_errors">attention_and_errors</option>
                    <option value="always">always</option>
                    <option value="never">never</option>
                  </select>
                )}
              </FormField>
            </div>

            <div className="grid grid-cols-2 sm:grid-cols-4 gap-2.5 tnum">
              <FormField
                label="Min 5h Quota %"
                className="space-y-1"
                labelClassName="block text-[10px] font-mono text-ink-muted"
              >
                {(field) => (
                  <input
                    {...field}
                    type="number"
                    min={0}
                    max={100}
                    value={quotaMin5h}
                    onChange={(e) => setQuotaMin5h(Number(e.target.value))}
                    className="w-full h-9 rounded-[8px] bg-stratum-well border border-hairline px-2.5 font-mono text-xs text-ink-primary"
                  />
                )}
              </FormField>
              <FormField
                label="Min Weekly %"
                className="space-y-1"
                labelClassName="block text-[10px] font-mono text-ink-muted"
              >
                {(field) => (
                  <input
                    {...field}
                    type="number"
                    min={0}
                    max={100}
                    value={quotaMinWeekly}
                    onChange={(e) => setQuotaMinWeekly(Number(e.target.value))}
                    className="w-full h-9 rounded-[8px] bg-stratum-well border border-hairline px-2.5 font-mono text-xs text-ink-primary"
                  />
                )}
              </FormField>
              <FormField
                label="Max Secs (30–1800)"
                className="space-y-1"
                labelClassName="block text-[10px] font-mono text-ink-muted"
              >
                {(field) => (
                  <input
                    {...field}
                    type="number"
                    min={30}
                    max={1800}
                    value={maxDurationSec}
                    onChange={(e) => setMaxDurationSec(Number(e.target.value))}
                    className="w-full h-9 rounded-[8px] bg-stratum-well border border-hairline px-2.5 font-mono text-xs text-ink-primary"
                  />
                )}
              </FormField>
              <FormField
                label="Max Tool Calls"
                className="space-y-1"
                labelClassName="block text-[10px] font-mono text-ink-muted"
              >
                {(field) => (
                  <input
                    {...field}
                    type="number"
                    min={1}
                    max={200}
                    value={maxToolCalls}
                    onChange={(e) => setMaxToolCalls(Number(e.target.value))}
                    className="w-full h-9 rounded-[8px] bg-stratum-well border border-hairline px-2.5 font-mono text-xs text-ink-primary"
                  />
                )}
              </FormField>
            </div>

            <FormField
              label="Optional Pre-Flight Gate Command (argv space-separated; exit 0 runs agent, non-zero skips)"
              className="space-y-1"
              labelClassName="block text-[10.5px] font-mono text-ink-muted"
            >
              {(field) => (
                <input
                  {...field}
                  type="text"
                  value={gateCmdText}
                  onChange={(e) => setGateCmdText(e.target.value)}
                  placeholder="e.g. git status --porcelain"
                  className="w-full h-9 rounded-[8px] bg-stratum-well border border-hairline px-2.5 font-mono text-xs text-ink-primary placeholder:text-ink-muted"
                />
              )}
            </FormField>
          </div>

          <div className="flex justify-end gap-2 pt-2 border-t border-hairline">
            <button
              type="button"
              onClick={onClose}
              className="h-10 px-4 rounded-full bg-stratum-raised border border-hairline text-xs text-ink-secondary hover:text-ink-primary"
            >
              Cancel
            </button>
            <button
              type="submit"
              disabled={!canSubmit}
              className="h-10 px-5 rounded-full bg-signal-cyan text-ink-inverse text-xs font-semibold inline-flex items-center gap-1.5 disabled:opacity-45 disabled:cursor-not-allowed"
            >
              {submitting && <Loader2 className="w-3.5 h-3.5 animate-spin" />}
              {existingJob ? 'Save Changes' : 'Create Job'}
            </button>
          </div>
        </form>
          </>
        )}
      </AccessibleDialog>

      {folderPickerOpen && (
        <FolderPickerModal
          client={client}
          initialPath={cwd || defaultCwd}
          title="Select Job Workspace"
          onSelect={setCwd}
          onClose={() => setFolderPickerOpen(false)}
        />
      )}
    </>
  );
}
