import { useEffect, useMemo, useState } from 'react';
import {
  CheckCircle2,
  ChevronDown,
  ChevronRight,
  Download,
  Loader2,
  Package,
  PackagePlus,
  RefreshCw,
  Search,
  Trash2,
  X,
} from 'lucide-react';
import type { GatewayClient } from '../../api/client';
import { FormField } from '../ui/FormField';
import type {
  ActionJob,
  AgentSummary,
  PluginItem,
  RuleItem,
  SkillItem,
  WorkflowBundle,
} from '../../api/types';
import {
  AGENT_COLOR_LIST,
  AGENT_ICON_LIST,
  getAgentColor,
  getAgentIcon,
} from '../../utils/agentVisuals';
import { describeCronExpression } from '../../utils/format';
import { IconButton } from '../IconButton';
import { ConfirmDialog } from '../ConfirmDialog';
import { AccessibleDialog } from '../ui/AccessibleDialog';

interface BundlesViewProps {
  client: GatewayClient;
  defaultCwd: string;
  onBundlesChanged?: () => void;
  onInstalledCountChange?: (count: number) => void;
}

const SLUG_RE = /^[a-z0-9][a-z0-9_-]{0,63}$/;

interface BundleApplyDraft {
  agents: string[];
  skills: string[];
  rules: string[];
  plugins: string[];
  actionJobs: string[];
  overwriteExisting: boolean;
}

function defaultApplyDraft(b: WorkflowBundle): BundleApplyDraft {
  return {
    agents: b.agents.map((a) => a.slug),
    skills: b.skills.map((s) => s.slug),
    rules: b.rules.map((r) => r.slug),
    plugins: b.plugins.map((p) => p.name),
    actionJobs: b.action_jobs.map((j) => j.id),
    overwriteExisting: false,
  };
}

function PackSetupModal({
  client,
  onClose,
  onPacked,
}: {
  client: GatewayClient;
  onClose: () => void;
  onPacked: () => void;
}) {
  const [name, setName] = useState('');
  const [id, setId] = useState('');
  const [idManuallyEdited, setIdManuallyEdited] = useState(false);
  const [tagline, setTagline] = useState('');
  const [description, setDescription] = useState('');
  const [icon, setIcon] = useState('sparkles');
  const [color, setColor] = useState('cyan');

  const [agents, setAgents] = useState<AgentSummary[]>([]);
  const [skills, setSkills] = useState<SkillItem[]>([]);
  const [rules, setRules] = useState<RuleItem[]>([]);
  const [plugins, setPlugins] = useState<PluginItem[]>([]);
  const [jobs, setJobs] = useState<ActionJob[]>([]);

  const [selAgents, setSelAgents] = useState<string[]>([]);
  const [selSkills, setSelSkills] = useState<string[]>([]);
  const [selRules, setSelRules] = useState<string[]>([]);
  const [selPlugins, setSelPlugins] = useState<string[]>([]);
  const [selJobs, setSelJobs] = useState<string[]>([]);

  const [loading, setLoading] = useState(true);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    Promise.allSettled([
      client.listAgents(),
      client.listSkills(),
      client.listRules(),
      client.listPlugins(),
      client.listActionJobs(),
    ])
      .then(([a, s, r, p, j]) => {
        if (a.status === 'fulfilled') {
          setAgents((a.value.items || []).filter((x) => x.editable !== false));
        }
        if (s.status === 'fulfilled') {
          setSkills((s.value.items || []).filter((x) => x.editable !== false));
        }
        if (r.status === 'fulfilled') {
          setRules(
            (r.value.items || []).filter((x) => x.editable !== false && x.slug !== 'gemini-global')
          );
        }
        if (p.status === 'fulfilled') {
          setPlugins((p.value.items || []).filter((x) => !x.builtin));
        }
        if (j.status === 'fulfilled') setJobs(j.value.items || []);
      })
      .finally(() => setLoading(false));
  }, [client]);

  function toggleItem(list: string[], setter: (v: string[]) => void, item: string) {
    setter(list.includes(item) ? list.filter((x) => x !== item) : [...list, item]);
  }

  function autoSlug(v: string) {
    return v
      .toLowerCase()
      .replace(/[^a-z0-9_-]+/g, '-')
      .replace(/^[^a-z0-9]+|-+$/g, '')
      .slice(0, 64);
  }

  const finalId = (id.trim() || autoSlug(name)).trim();
  const totalSelected =
    selAgents.length + selSkills.length + selRules.length + selPlugins.length + selJobs.length;
  const idValid = SLUG_RE.test(finalId);

  async function handleSubmit(e: React.SyntheticEvent<HTMLFormElement>) {
    e.preventDefault();
    if (!name.trim() || !idValid || totalSelected === 0 || saving) {
      if (!idValid) setError('Bundle ID must match ^[a-z0-9][a-z0-9_-]{0,63}$');
      else if (totalSelected === 0) setError('Select at least one component to include in this bundle.');
      return;
    }
    setSaving(true);
    setError(null);
    try {
      await client.packCustomBundle({
        id: finalId,
        name: name.trim(),
        tagline: tagline.trim(),
        description: description.trim(),
        category: 'custom',
        icon,
        color,
        agent_slugs: selAgents,
        skill_slugs: selSkills,
        rule_slugs: selRules,
        plugin_names: selPlugins,
        action_job_ids: selJobs,
      });
      onPacked();
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to pack bundle');
    } finally {
      setSaving(false);
    }
  }

  return (
    <AccessibleDialog
      onClose={onClose}
      variant="modal"
      backdropClassName="fixed inset-0 z-50 bg-black/75 flex items-end sm:items-center justify-center p-0 sm:p-4"
      panelClassName="w-full sm:max-w-2xl max-h-[90vh] flex flex-col rounded-t-2xl sm:rounded-2xl bg-stratum-base border border-hairline-strong overflow-hidden"
    >
      {({ titleId }) => (
        <>
          <div className="flex items-center justify-between px-5 py-3.5 border-b border-hairline">
            <h2 id={titleId} className="text-[15px] font-semibold text-ink-primary">
              Pack My Setup into Bundle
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

          <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
            <FormField label="Bundle Name" required className="space-y-1">
              {(field) => (
                <input
                  {...field}
                  type="text"
                  required
                  value={name}
                  onChange={(e) => {
                    const val = e.target.value;
                    setName(val);
                    if (!idManuallyEdited) setId(autoSlug(val));
                  }}
                  placeholder="My Full-Stack Pack"
                  className="w-full h-10 rounded-[10px] bg-stratum-well border border-hairline px-3 text-sm text-ink-primary"
                />
              )}
            </FormField>
            <FormField
              label="Bundle ID"
              required
              error={
                id && !idValid
                  ? 'Use lowercase letters, numbers, hyphens, or underscores.'
                  : null
              }
              className="space-y-1"
            >
              {(field) => (
                <input
                  {...field}
                  type="text"
                  required
                  value={id}
                  onChange={(e) => {
                    setId(e.target.value);
                    setIdManuallyEdited(true);
                  }}
                  placeholder="my-fullstack-pack"
                  className={`w-full h-10 rounded-[10px] bg-stratum-well border px-3 font-mono text-xs text-ink-primary ${
                    id && !idValid ? 'border-signal-crimson' : 'border-hairline'
                  }`}
                />
              )}
            </FormField>
          </div>

          <FormField label="Tagline (optional)" hideLabel>
            {(field) => (
              <input
                {...field}
                type="text"
                value={tagline}
                onChange={(e) => setTagline(e.target.value)}
                placeholder="One-line tagline (optional)"
                className="w-full h-10 rounded-[10px] bg-stratum-well border border-hairline px-3 text-sm text-ink-primary placeholder:text-ink-muted"
              />
            )}
          </FormField>

          <FormField label="Description (optional)" hideLabel>
            {(field) => (
              <textarea
                {...field}
                rows={2}
                value={description}
                onChange={(e) => setDescription(e.target.value)}
                placeholder="Description (optional)"
                className="w-full rounded-[10px] bg-stratum-well border border-hairline p-3 text-sm text-ink-primary placeholder:text-ink-muted"
              />
            )}
          </FormField>

          {/* All 12 Icons & 5 Colors */}
          <div className="space-y-2">
            <div className="flex flex-wrap gap-1.5">
              {AGENT_ICON_LIST.map((item) => {
                const Ic = item.icon;
                return (
                  <IconButton
                    key={item.id}
                    size="sm"
                    onClick={() => setIcon(item.id)}
                    label={`Choose ${item.label} icon`}
                    tooltip={item.label}
                    aria-pressed={icon === item.id}
                    className={`w-8 h-8 rounded-lg border ${
                      icon === item.id
                        ? 'bg-signal-cyan-dim border-signal-cyan text-signal-cyan'
                        : 'bg-stratum-raised border-hairline text-ink-secondary'
                    }`}
                  >
                    <Ic className="w-4 h-4" />
                  </IconButton>
                );
              })}
            </div>
            <div className="flex gap-1.5">
              {AGENT_COLOR_LIST.map((c) => (
                <button
                  key={c.id}
                  type="button"
                  onClick={() => setColor(c.id)}
                  title={c.label}
                  className={`w-6 h-6 rounded-full ${c.swatch} ${
                    color === c.id ? 'ring-2 ring-ink-primary ring-offset-2 ring-offset-stratum-base' : 'opacity-65'
                  }`}
                />
              ))}
            </div>
          </div>

          {loading ? (
            <div className="py-6 flex justify-center">
              <Loader2 className="w-5 h-5 animate-spin text-signal-cyan" />
            </div>
          ) : (
            <div className="space-y-3">
              {[
                {
                  title: 'Agents',
                  items: agents.map((a) => ({ key: a.slug || a.name, label: a.display_name || a.name })),
                  selected: selAgents,
                  setter: setSelAgents,
                },
                {
                  title: 'Skills',
                  items: skills.map((s) => ({ key: s.slug, label: s.name || s.slug })),
                  selected: selSkills,
                  setter: setSelSkills,
                },
                {
                  title: 'Rules',
                  items: rules.map((r) => ({ key: r.slug, label: r.filename || r.slug })),
                  selected: selRules,
                  setter: setSelRules,
                },
                {
                  title: 'Plugins',
                  items: plugins.map((p) => ({
                    key: p.name,
                    label: p.display_name || p.displayName || p.name,
                  })),
                  selected: selPlugins,
                  setter: setSelPlugins,
                },
                {
                  title: 'Action Jobs',
                  items: jobs.map((j) => ({ key: j.job_id, label: j.name })),
                  selected: selJobs,
                  setter: setSelJobs,
                },
              ].map((group) => (
                <div key={group.title} className="space-y-1.5">
                  <div className="text-[11px] font-mono uppercase text-ink-secondary">
                    {group.title} ({group.selected.length}/{group.items.length})
                  </div>
                  {group.items.length === 0 ? (
                    <div className="text-xs text-ink-muted">None available</div>
                  ) : (
                    <div className="flex flex-wrap gap-1.5">
                      {group.items.map((it) => {
                        const active = group.selected.includes(it.key);
                        return (
                          <button
                            key={it.key}
                            type="button"
                            onClick={() => toggleItem(group.selected, group.setter, it.key)}
                            className={`px-2.5 py-1 rounded-full text-xs font-mono border transition-colors ${
                              active
                                ? 'bg-signal-cyan-dim border-signal-cyan/50 text-signal-cyan'
                                : 'bg-stratum-raised border-hairline text-ink-secondary hover:text-ink-primary'
                            }`}
                          >
                            {it.label}
                          </button>
                        );
                      })}
                    </div>
                  )}
                </div>
              ))}
            </div>
          )}

          <div className="flex items-center justify-between gap-2 pt-3 border-t border-hairline">
            <span className="text-[11px] font-mono text-ink-muted">
              {totalSelected} item{totalSelected === 1 ? '' : 's'} selected
            </span>
            <div className="flex gap-2">
              <button
                type="button"
                onClick={onClose}
                className="h-10 px-4 rounded-full bg-stratum-raised border border-hairline text-xs text-ink-secondary"
              >
                Cancel
              </button>
              <button
                type="submit"
                disabled={saving || !name.trim() || !idValid || totalSelected === 0}
                className="h-10 px-5 rounded-full bg-signal-cyan text-ink-inverse text-xs font-semibold inline-flex items-center gap-1.5 disabled:opacity-45"
              >
                {saving && <Loader2 className="w-3.5 h-3.5 animate-spin" />}
                Save Custom Bundle
              </button>
            </div>
          </div>
        </form>
        </>
      )}
    </AccessibleDialog>
  );
}

export function BundlesView({
  client,
  defaultCwd,
  onBundlesChanged,
  onInstalledCountChange,
}: BundlesViewProps) {
  const [bundles, setBundles] = useState<WorkflowBundle[]>([]);
  const [actionsEnabled, setActionsEnabled] = useState(false);
  const [loading, setLoading] = useState(true);
  const [category, setCategory] = useState('all');
  const [searchQ, setSearchQ] = useState('');
  const [expandedId, setExpandedId] = useState<string | null>(null);
  const [draftsById, setDraftsById] = useState<Record<string, BundleApplyDraft>>({});
  const [busyId, setBusyId] = useState<string | null>(null);
  const [toast, setToast] = useState<{ text: string; isError?: boolean } | null>(null);
  const [packOpen, setPackOpen] = useState(false);
  const [confirmState, setConfirmState] = useState<{
    title: string;
    message: string;
    confirmLabel: string;
    run: () => Promise<void>;
  } | null>(null);

  async function loadBundles() {
    setLoading(true);
    try {
      const res = await client.listBundles();
      const items = res.items || [];
      setBundles(items);
      setActionsEnabled(Boolean(res.actions_enabled));
      onInstalledCountChange?.(
        items.filter((b) => b.status === 'installed' || b.status === 'partial').length
      );
    } catch (err) {
      setToast({
        text: err instanceof Error ? err.message : 'Failed to load bundles',
        isError: true,
      });
    } finally {
      setLoading(false);
    }
  }

  useEffect(() => {
    void loadBundles();
  }, [client]);

  function getDraft(b: WorkflowBundle): BundleApplyDraft {
    return draftsById[b.id] || defaultApplyDraft(b);
  }

  function updateDraft(b: WorkflowBundle, updater: (prev: BundleApplyDraft) => BundleApplyDraft) {
    setDraftsById((prev) => ({
      ...prev,
      [b.id]: updater(prev[b.id] || defaultApplyDraft(b)),
    }));
  }

  function toggleDraftKey(
    b: WorkflowBundle,
    field: 'agents' | 'skills' | 'rules' | 'plugins' | 'actionJobs',
    key: string
  ) {
    updateDraft(b, (prev) => {
      const cur = prev[field];
      const next = cur.includes(key) ? cur.filter((x) => x !== key) : [...cur, key];
      return { ...prev, [field]: next };
    });
  }

  async function handleApply(bundle: WorkflowBundle, enableJobs = false) {
    setBusyId(bundle.id);
    setToast(null);
    const draft = draftsById[bundle.id];
    try {
      const res = await client.applyBundle(bundle.id, {
        include_agents: draft ? draft.agents : undefined,
        include_skills: draft ? draft.skills : undefined,
        include_rules: draft ? draft.rules : undefined,
        include_plugins: draft ? draft.plugins : undefined,
        include_action_jobs: draft ? draft.actionJobs : undefined,
        enable_action_jobs: enableJobs,
        overwrite_existing: draft ? draft.overwriteExisting : false,
        workspace: defaultCwd,
      });
      const appliedCount = res.applied?.length ?? 0;
      const skippedCount = res.skipped?.length ?? 0;
      const errCount = res.errors?.length ?? 0;
      if (errCount > 0) {
        setToast({
          text: `Applied ${appliedCount}, skipped ${skippedCount}, ${errCount} error(s): ${res.errors![0]}`,
          isError: true,
        });
      } else {
        setToast({
          text: `Installed "${bundle.name}" (${appliedCount} applied${skippedCount ? `, ${skippedCount} skipped` : ''}).`,
        });
      }
      await loadBundles();
      onBundlesChanged?.();
    } catch (err) {
      setToast({
        text: `Install failed: ${err instanceof Error ? err.message : 'error'}`,
        isError: true,
      });
    } finally {
      setBusyId(null);
    }
  }

  function handleRemove(bundle: WorkflowBundle) {
    setConfirmState({
      title: 'Remove Bundle Items',
      message: `Remove installed items belonging to "${bundle.name}"?`,
      confirmLabel: 'Remove',
      run: async () => {
        setConfirmState(null);
        setBusyId(bundle.id);
        setToast(null);
        try {
          const res = await client.removeBundle(bundle.id);
          const removedCount = res.removed?.length ?? 0;
          const errCount = res.errors?.length ?? 0;
          if (errCount > 0) {
            setToast({
              text: `Removed ${removedCount}, ${errCount} error(s): ${res.errors![0]}`,
              isError: true,
            });
          } else {
            setToast({
              text: `Removed ${removedCount} item(s) from "${bundle.name}".`,
            });
          }
          await loadBundles();
          onBundlesChanged?.();
        } catch (err) {
          setToast({
            text: `Remove failed: ${err instanceof Error ? err.message : 'error'}`,
            isError: true,
          });
        } finally {
          setBusyId(null);
        }
      },
    });
  }

  function handleDeleteCustom(bundle: WorkflowBundle) {
    setConfirmState({
      title: 'Delete Custom Bundle',
      message: `Delete custom bundle definition "${bundle.name}"?`,
      confirmLabel: 'Delete',
      run: async () => {
        setConfirmState(null);
        setBusyId(bundle.id);
        try {
          await client.deleteCustomBundle(bundle.id);
          setToast({ text: `Deleted custom bundle "${bundle.name}".` });
          await loadBundles();
        } catch (err) {
          setToast({
            text: `Delete failed: ${err instanceof Error ? err.message : 'error'}`,
            isError: true,
          });
        } finally {
          setBusyId(null);
        }
      },
    });
  }

  async function handleExportPlugin(bundle: WorkflowBundle) {
    setBusyId(bundle.id);
    setToast(null);
    try {
      const res = await client.exportBundlePlugin(bundle.id);
      setToast({ text: `Exported plugin to ${res.plugin_path} (${res.files.length} files).` });
    } catch (err) {
      setToast({
        text: `Export failed: ${err instanceof Error ? err.message : 'error'}`,
        isError: true,
      });
    } finally {
      setBusyId(null);
    }
  }

  const filterChips = useMemo(() => {
    const dynCats = Array.from(
      new Set(bundles.map((b) => b.category).filter((c) => c && c !== 'custom'))
    );
    return ['all', 'installed', ...dynCats, 'custom'];
  }, [bundles]);

  const filtered = useMemo(() => {
    const q = searchQ.trim().toLowerCase();
    return bundles.filter((b) => {
      if (category === 'installed') {
        if (b.status !== 'installed' && b.status !== 'partial') return false;
      } else if (category === 'custom') {
        if (b.builtin && b.category !== 'custom') return false;
      } else if (category !== 'all' && b.category !== category) {
        return false;
      }
      if (!q) return true;
      return (
        b.name.toLowerCase().includes(q) ||
        b.tagline.toLowerCase().includes(q) ||
        b.description.toLowerCase().includes(q) ||
        b.category.toLowerCase().includes(q)
      );
    });
  }, [bundles, category, searchQ]);

  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <div className="flex flex-wrap gap-1.5">
          {filterChips.map((cat) => (
            <button
              key={cat}
              type="button"
              onClick={() => setCategory(cat)}
              className={`px-3 py-1 rounded-full text-[11px] font-mono uppercase border ${
                category === cat
                  ? 'bg-signal-cyan-dim border-signal-cyan/50 text-signal-cyan'
                  : 'bg-stratum-raised border-hairline text-ink-secondary hover:text-ink-primary'
              }`}
            >
              {cat}
            </button>
          ))}
        </div>

        <div className="flex flex-wrap items-center gap-2">
          <div className="relative">
            <Search className="w-3.5 h-3.5 text-ink-muted absolute left-2.5 top-1/2 -translate-y-1/2" />
            <FormField label="Search bundles" hideLabel>
              {(field) => (
                <input
                  {...field}
                  type="search"
                  value={searchQ}
                  onChange={(e) => setSearchQ(e.target.value)}
                  placeholder="Search bundles…"
                  className="h-9 w-44 sm:w-52 rounded-[10px] bg-stratum-well border border-hairline pl-8 pr-7 text-xs text-ink-primary placeholder:text-ink-muted"
                />
              )}
            </FormField>
            {searchQ && (
              <IconButton
                size="compact"
                onClick={() => setSearchQ('')}
                label="Clear bundle search"
                className="absolute right-1 top-1/2 -translate-y-1/2 rounded-full text-ink-muted hover:text-ink-primary"
              >
                <X className="w-3 h-3" />
              </IconButton>
            )}
          </div>
          <IconButton
            size="md"
            onClick={() => void loadBundles()}
            className="h-9 w-9 rounded-full bg-stratum-raised border border-hairline text-ink-secondary hover:text-ink-primary"
            label="Refresh bundles"
          >
            <RefreshCw className={`w-4 h-4 ${loading ? 'animate-spin text-signal-cyan' : ''}`} />
          </IconButton>
          <button
            type="button"
            onClick={() => setPackOpen(true)}
            className="h-9 px-3.5 rounded-full bg-signal-cyan text-ink-inverse text-xs font-semibold inline-flex items-center gap-1.5"
          >
            <PackagePlus className="w-3.5 h-3.5" /> Pack My Setup
          </button>
        </div>
      </div>

      {toast && (
        <div
          className={`rounded-xl bg-stratum-base border px-3.5 py-2 text-xs font-mono flex items-center justify-between gap-2 ${
            toast.isError
              ? 'border-signal-crimson/50 text-signal-crimson'
              : 'border-signal-cyan/40 text-signal-cyan'
          }`}
        >
          <span>{toast.text}</span>
          <IconButton
            size="compact"
            onClick={() => setToast(null)}
            label="Dismiss notification"
            className="-mr-1 rounded-full hover:bg-stratum-raised"
          >
            <X className="w-3.5 h-3.5" />
          </IconButton>
        </div>
      )}

      {loading && bundles.length === 0 ? (
        <div className="py-12 flex justify-center">
          <Loader2 className="w-5 h-5 animate-spin text-signal-cyan" />
        </div>
      ) : filtered.length === 0 ? (
        <div className="rounded-2xl bg-stratum-base border border-hairline p-10 text-center space-y-2">
          <p className="text-sm text-ink-secondary">
            {category === 'custom'
              ? 'No custom bundles yet.'
              : 'No bundles match this filter.'}
          </p>
          {category === 'custom' && (
            <p className="text-xs text-ink-muted">
              Click &ldquo;Pack My Setup&rdquo; above to snapshot your agents, skills, rules, plugins, and jobs into a reusable bundle.
            </p>
          )}
        </div>
      ) : (
        <div className="grid grid-cols-1 lg:grid-cols-2 gap-4">
          {filtered.map((b) => {
            const Icon = getAgentIcon(b.icon);
            const col = getAgentColor(b.color);
            const expanded = expandedId === b.id;
            const isBusy = busyId === b.id;
            const draft = getDraft(b);

            return (
              <div
                key={b.id}
                className="rounded-2xl bg-stratum-base border border-hairline p-4 flex flex-col justify-between space-y-3"
              >
                <div className="space-y-2.5">
                  <div className="flex items-start justify-between gap-3">
                    <div className="flex items-start gap-3 min-w-0">
                      <div
                        className={`w-10 h-10 rounded-xl ${col.bgDim} border border-hairline flex items-center justify-center shrink-0`}
                      >
                        <Icon className={`w-5 h-5 ${col.text}`} />
                      </div>
                      <div className="min-w-0">
                        <div className="flex items-center gap-2 flex-wrap">
                          <h3 className="text-sm font-semibold text-ink-primary">{b.name}</h3>
                          {!b.builtin && (
                            <span className="text-[10px] font-mono px-1.5 py-0.5 rounded bg-signal-violet-dim text-signal-violet uppercase">
                              CUSTOM
                            </span>
                          )}
                        </div>
                        <p className="text-xs text-ink-secondary mt-0.5">{b.tagline}</p>
                      </div>
                    </div>

                    <span
                      className={`shrink-0 px-2 py-0.5 rounded-full text-[10.5px] font-mono uppercase tnum ${
                        b.status === 'installed'
                          ? 'bg-signal-emerald-dim text-signal-emerald'
                          : b.status === 'partial'
                            ? 'bg-signal-amber-dim text-signal-amber'
                            : 'bg-stratum-raised text-ink-muted'
                      }`}
                    >
                      {b.status} ({b.installed_count}/{b.total_count})
                    </span>
                  </div>

                  {b.description && <p className="text-xs text-ink-muted leading-relaxed">{b.description}</p>}

                  {/* Summary Pills */}
                  <div className="flex flex-wrap gap-1.5 text-[10.5px] font-mono text-ink-secondary">
                    {b.agents.length > 0 && (
                      <span className="px-2 py-0.5 rounded bg-stratum-raised border border-hairline">
                        {b.agents.length} agent{b.agents.length > 1 ? 's' : ''}
                      </span>
                    )}
                    {b.skills.length > 0 && (
                      <span className="px-2 py-0.5 rounded bg-stratum-raised border border-hairline">
                        {b.skills.length} skill{b.skills.length > 1 ? 's' : ''}
                      </span>
                    )}
                    {b.rules.length > 0 && (
                      <span className="px-2 py-0.5 rounded bg-stratum-raised border border-hairline">
                        {b.rules.length} rule{b.rules.length > 1 ? 's' : ''}
                      </span>
                    )}
                    {b.plugins.length > 0 && (
                      <span className="px-2 py-0.5 rounded bg-stratum-raised border border-hairline">
                        {b.plugins.length} plugin{b.plugins.length > 1 ? 's' : ''}
                      </span>
                    )}
                    {b.action_jobs.length > 0 && (
                      <span className="px-2 py-0.5 rounded bg-stratum-raised border border-hairline">
                        {b.action_jobs.length} starter job{b.action_jobs.length > 1 ? 's' : ''}
                      </span>
                    )}
                  </div>

                  <button
                    type="button"
                    onClick={() => setExpandedId(expanded ? null : b.id)}
                    className="inline-flex items-center gap-1 text-[11px] font-mono text-ink-secondary hover:text-ink-primary"
                  >
                    {expanded ? <ChevronDown className="w-3.5 h-3.5" /> : <ChevronRight className="w-3.5 h-3.5" />}
                    Inspect &amp; select components
                  </button>

                  {expanded && (
                    <div className="rounded-xl bg-chassis-void border border-hairline p-3 space-y-2 text-xs">
                      {b.agents.map((a) => (
                        <label
                          key={`ag-${a.slug}`}
                          className="flex items-start justify-between gap-2 cursor-pointer"
                        >
                          <div className="flex items-start gap-2 min-w-0">
                            <input
                              type="checkbox"
                              checked={draft.agents.includes(a.slug)}
                              onChange={() => toggleDraftKey(b, 'agents', a.slug)}
                              className="mt-0.5 accent-signal-cyan"
                            />
                            <div className="min-w-0">
                              <div className="font-mono text-ink-primary">
                                agent/{a.display_name || a.slug}
                              </div>
                              {a.description && (
                                <div className="text-[11px] text-ink-muted">{a.description}</div>
                              )}
                            </div>
                          </div>
                          {a.installed && <CheckCircle2 className="w-3.5 h-3.5 text-signal-emerald shrink-0" />}
                        </label>
                      ))}
                      {b.skills.map((s) => (
                        <label
                          key={`sk-${s.slug}`}
                          className="flex items-start justify-between gap-2 cursor-pointer"
                        >
                          <div className="flex items-start gap-2 min-w-0">
                            <input
                              type="checkbox"
                              checked={draft.skills.includes(s.slug)}
                              onChange={() => toggleDraftKey(b, 'skills', s.slug)}
                              className="mt-0.5 accent-signal-cyan"
                            />
                            <div className="min-w-0">
                              <div className="font-mono text-ink-secondary">skill/{s.slug}</div>
                              {s.description && (
                                <div className="text-[11px] text-ink-muted">{s.description}</div>
                              )}
                            </div>
                          </div>
                          {s.installed && <CheckCircle2 className="w-3.5 h-3.5 text-signal-emerald shrink-0" />}
                        </label>
                      ))}
                      {b.rules.map((r) => (
                        <label
                          key={`rl-${r.slug}`}
                          className="flex items-center justify-between gap-2 cursor-pointer"
                        >
                          <div className="flex items-center gap-2 min-w-0">
                            <input
                              type="checkbox"
                              checked={draft.rules.includes(r.slug)}
                              onChange={() => toggleDraftKey(b, 'rules', r.slug)}
                              className="accent-signal-cyan"
                            />
                            <span className="font-mono text-ink-secondary">rule/{r.slug}</span>
                          </div>
                          {r.installed && <CheckCircle2 className="w-3.5 h-3.5 text-signal-emerald shrink-0" />}
                        </label>
                      ))}
                      {b.plugins.map((p) => (
                        <label
                          key={`pl-${p.name}`}
                          className="flex items-start justify-between gap-2 cursor-pointer"
                        >
                          <div className="flex items-start gap-2 min-w-0">
                            <input
                              type="checkbox"
                              checked={draft.plugins.includes(p.name)}
                              onChange={() => toggleDraftKey(b, 'plugins', p.name)}
                              className="mt-0.5 accent-signal-cyan"
                            />
                            <div className="min-w-0">
                              <div className="font-mono text-signal-violet">plugin/{p.name}</div>
                              {p.description && (
                                <div className="text-[11px] text-ink-muted">{p.description}</div>
                              )}
                            </div>
                          </div>
                          {p.installed && <CheckCircle2 className="w-3.5 h-3.5 text-signal-emerald shrink-0" />}
                        </label>
                      ))}
                      {b.action_jobs.map((j) => (
                        <label
                          key={`jb-${j.id}`}
                          className="flex items-start justify-between gap-2 cursor-pointer"
                        >
                          <div className="flex items-start gap-2 min-w-0">
                            <input
                              type="checkbox"
                              checked={draft.actionJobs.includes(j.id)}
                              onChange={() => toggleDraftKey(b, 'actionJobs', j.id)}
                              className="mt-0.5 accent-signal-cyan"
                            />
                            <div className="min-w-0">
                              <div className="font-mono text-signal-amber">
                                job/{j.name}
                                {j.cron_expr ? ` · ${describeCronExpression(j.cron_expr)}` : ''}
                              </div>
                              {j.description && (
                                <div className="text-[11px] text-ink-muted">{j.description}</div>
                              )}
                            </div>
                          </div>
                          {j.installed && <CheckCircle2 className="w-3.5 h-3.5 text-signal-emerald shrink-0" />}
                        </label>
                      ))}

                      {!actionsEnabled && b.action_jobs.length > 0 && (
                        <div className="text-[11px] font-mono text-signal-amber pt-1 border-t border-hairline">
                          Actions scheduler is disabled on host — starter jobs will be created paused.
                        </div>
                      )}

                      <label className="flex items-center gap-2 pt-2 border-t border-hairline text-[11px] font-mono text-ink-secondary cursor-pointer">
                        <input
                          type="checkbox"
                          checked={draft.overwriteExisting}
                          onChange={(e) =>
                            updateDraft(b, (prev) => ({
                              ...prev,
                              overwriteExisting: e.target.checked,
                            }))
                          }
                          className="accent-signal-amber"
                        />
                        Overwrite existing files on apply
                      </label>
                    </div>
                  )}
                </div>

                {/* Actions Footer */}
                <div className="flex flex-wrap items-center justify-between gap-2 pt-2 border-t border-hairline">
                  <div className="flex flex-wrap gap-1.5">
                    <button
                      type="button"
                      disabled={isBusy}
                      onClick={() => void handleApply(b, false)}
                      className="h-9 px-3.5 rounded-full bg-signal-cyan text-ink-inverse text-xs font-semibold inline-flex items-center gap-1.5 disabled:opacity-45"
                    >
                      {isBusy ? (
                        <Loader2 className="w-3.5 h-3.5 animate-spin" />
                      ) : (
                        <Package className="w-3.5 h-3.5" />
                      )}
                      {b.status === 'installed' ? 'Re-apply' : 'Install Bundle'}
                    </button>
                    {actionsEnabled && b.action_jobs.length > 0 && (
                      <button
                        type="button"
                        disabled={isBusy}
                        onClick={() => void handleApply(b, true)}
                        className="h-9 px-3 rounded-full bg-stratum-raised border border-hairline text-xs text-ink-primary hover:border-hairline-strong"
                      >
                        Install + Enable Jobs
                      </button>
                    )}
                    {b.status !== 'available' && (
                      <button
                        type="button"
                        disabled={isBusy}
                        onClick={() => handleRemove(b)}
                        className="h-9 px-3 rounded-full bg-signal-crimson-dim border border-signal-crimson/40 text-signal-crimson text-xs"
                      >
                        Remove
                      </button>
                    )}
                  </div>

                  <div className="flex items-center gap-1">
                    <button
                      type="button"
                      disabled={isBusy}
                      onClick={() => void handleExportPlugin(b)}
                      title="Export as agy plugin (plugin.json)"
                      className="h-8 px-2.5 rounded-full bg-stratum-raised border border-hairline text-[11px] font-mono text-ink-secondary hover:text-ink-primary inline-flex items-center gap-1"
                    >
                      <Download className="w-3 h-3" /> Export plugin
                    </button>
                    {!b.builtin && (
                      <IconButton
                        size="sm"
                        disabled={isBusy}
                        onClick={() => handleDeleteCustom(b)}
                        label={`Delete custom bundle ${b.name}`}
                        tooltip="Delete custom bundle"
                        className="w-8 h-8 rounded-full text-ink-muted hover:text-signal-crimson"
                      >
                        <Trash2 className="w-3.5 h-3.5" />
                      </IconButton>
                    )}
                  </div>
                </div>
              </div>
            );
          })}
        </div>
      )}

      {packOpen && (
        <PackSetupModal
          client={client}
          onClose={() => setPackOpen(false)}
          onPacked={() => {
            setPackOpen(false);
            setToast({ text: 'Saved custom bundle.' });
            void loadBundles();
          }}
        />
      )}

      {confirmState && (
        <ConfirmDialog
          title={confirmState.title}
          message={confirmState.message}
          confirmLabel={confirmState.confirmLabel}
          destructive
          onConfirm={() => void confirmState.run()}
          onCancel={() => setConfirmState(null)}
        />
      )}
    </div>
  );
}
