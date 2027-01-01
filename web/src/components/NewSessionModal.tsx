import { useEffect, useMemo, useState } from 'react';
import { ChevronDown, ChevronRight, FolderOpen, Loader2, Plus, X, Zap } from 'lucide-react';
import type { GatewayClient } from '../api/client';
import type {
  AgentSummary,
  ConfigOption,
  ConfigOptionChoice,
  EcosystemModelItem,
  GatewayCapabilities,
  SessionSnapshot,
} from '../api/types';
import { getAgentColor, getAgentIcon } from '../utils/agentVisuals';
import { formatModelFamilyLabel } from '../utils/format';
import { FolderPickerModal } from './FolderPickerModal';
import { IconButton } from './IconButton';
import type { QuickNote } from './QuickNotesDrawer';
import { AccessibleDialog } from './ui/AccessibleDialog';
import { FormField } from './ui/FormField';

export interface NewSessionCreatedMeta {
  initialPrompt?: string;
  sendImmediately?: boolean;
  consumedNoteId?: string;
}

interface NewSessionModalProps {
  client: GatewayClient;
  defaultCwd: string;
  defaultConfigOptions: ConfigOption[];
  recentWorkspaces: string[];
  capabilities?: GatewayCapabilities;
  initialAgent?: AgentSummary | null;
  initialNote?: QuickNote | null;
  onClose: () => void;
  onCreated: (snapshot: SessionSnapshot, meta?: NewSessionCreatedMeta) => void;
}

const FALLBACK_THOUGHT_CHOICES: ConfigOptionChoice[] = [
  { value: 'low', name: 'low' },
  { value: 'medium', name: 'medium' },
  { value: 'high', name: 'high' },
  { value: 'xhigh', name: 'xhigh' },
];

const FALLBACK_MODE_CHOICES: ConfigOptionChoice[] = [
  { value: 'default', name: 'default' },
  { value: 'accept-edits', name: 'accept-edits' },
  { value: 'auto', name: 'auto' },
  { value: 'plan', name: 'plan' },
];

export function NewSessionModal({
  client,
  defaultCwd,
  defaultConfigOptions,
  recentWorkspaces,
  capabilities,
  initialAgent,
  initialNote,
  onClose,
  onCreated,
}: NewSessionModalProps) {
  const [cwd, setCwd] = useState(initialAgent?.workspace || defaultCwd || '/');
  const [title, setTitle] = useState(initialNote ? initialNote.text.slice(0, 60) : '');
  const [notePrompt, setNotePrompt] = useState(initialNote?.text || '');
  const [sendImmediately, setSendImmediately] = useState(true);
  const [addDirs, setAddDirs] = useState<string[]>(initialAgent?.extra_dirs || []);
  const [addDirInput, setAddDirInput] = useState('');
  const [sandbox, setSandbox] = useState(Boolean(initialAgent?.default_sandbox));
  const [createWorktree, setCreateWorktree] = useState(false);
  const [worktreeBranch, setWorktreeBranch] = useState('');

  const modelOpt = defaultConfigOptions.find((o) => o.id === 'model' || o.category === 'model');
  const thoughtOpt = defaultConfigOptions.find(
    (o) => o.id === 'thought_level' || o.category === 'thought_level'
  );
  const modeOpt = defaultConfigOptions.find((o) => o.id === 'mode' || o.category === 'mode');

  const [model, setModel] = useState(initialAgent?.default_model || '');
  const [modelOverride, setModelOverride] = useState('');
  const [thoughtLevel, setThoughtLevel] = useState(
    initialAgent?.default_thought_level || thoughtOpt?.currentValue || ''
  );
  const [mode, setMode] = useState(modeOpt?.currentValue || 'default');
  const [agent, setAgent] = useState(initialAgent ? initialAgent.slug || initialAgent.name : '');
  const [customAgentSlug, setCustomAgentSlug] = useState('');
  const [showAdvanced, setShowAdvanced] = useState(false);
  const [agents, setAgents] = useState<AgentSummary[]>([]);
  const [ecoModels, setEcoModels] = useState<EcosystemModelItem[]>([]);
  const [hostDefaultModel, setHostDefaultModel] = useState<string | null>(null);

  const [folderPickerTarget, setFolderPickerTarget] = useState<'cwd' | 'add_dir' | null>(null);

  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    client
      .listAgents()
      .then((res) => setAgents(res.items || []))
      .catch(() => {});
    client
      .listModels()
      .then((res) => {
        setEcoModels(res.items || []);
        setHostDefaultModel(res.gateway_default_model || res.default_model_id || null);
      })
      .catch(() => {});
  }, [client]);

  const modelChoices: ConfigOptionChoice[] = useMemo(() => {
    if (modelOpt && modelOpt.options.length > 0) return modelOpt.options;
    const seen = new Set<string>();
    const out: ConfigOptionChoice[] = [];
    if (model) {
      seen.add(model);
      out.push({ value: model, name: model });
    }
    for (const m of ecoModels) {
      const id = m.family || m.model_id;
      if (id && !seen.has(id)) {
        seen.add(id);
        out.push({ value: id, name: formatModelFamilyLabel(m.display_name, id) });
      }
    }
    return out;
  }, [modelOpt, ecoModels, model]);

  const thoughtChoices =
    thoughtOpt && thoughtOpt.options.length > 0 ? thoughtOpt.options : FALLBACK_THOUGHT_CHOICES;
  const modeChoices =
    modeOpt && modeOpt.options.length > 0 ? modeOpt.options : FALLBACK_MODE_CHOICES;

  const selectedAgentObj = useMemo(
    () => agents.find((a) => (a.slug || a.name) === agent) || (initialAgent && (initialAgent.slug || initialAgent.name) === agent ? initialAgent : null),
    [agents, agent, initialAgent]
  );

  const allowAddDir = capabilities?.spawn_add_dir !== false;

  function handleAddDir(pathValue?: string) {
    const cleaned = (pathValue ?? addDirInput).trim();
    if (!cleaned || addDirs.includes(cleaned)) return;
    setAddDirs((prev) => [...prev, cleaned]);
    if (!pathValue) setAddDirInput('');
  }

  async function handleSubmit(e: React.SyntheticEvent<HTMLFormElement>) {
    e.preventDefault();
    if (submitting) return;
    setSubmitting(true);
    setError(null);
    const effectiveModel = modelOverride.trim() || model || undefined;
    const effectiveAgent = customAgentSlug.trim() || agent || null;
    try {
      const snap = await client.createSession({
        cwd: cwd.trim() || defaultCwd,
        add_dirs: allowAddDir ? addDirs : [],
        title: title.trim() || undefined,
        model: effectiveModel,
        thought_level: thoughtLevel || undefined,
        mode: mode || undefined,
        agent: effectiveAgent,
        sandbox,
        create_worktree: createWorktree,
        worktree_branch: createWorktree && worktreeBranch.trim() ? worktreeBranch.trim() : undefined,
      });
      onCreated(
        snap,
        initialNote
          ? {
              initialPrompt: notePrompt.trim() || initialNote.text,
              sendImmediately,
              consumedNoteId: initialNote.id,
            }
          : undefined
      );
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to create session');
    } finally {
      setSubmitting(false);
    }
  }

  return (
    <>
      <AccessibleDialog
        onClose={onClose}
        variant="modal"
        backdropClassName="fixed inset-0 z-50 bg-black/75 flex items-end sm:items-center justify-center p-0 sm:p-4"
        panelClassName="w-full sm:max-w-lg max-h-[90vh] flex flex-col rounded-t-2xl sm:rounded-2xl bg-stratum-base border border-hairline-strong overflow-hidden"
      >
        {({ titleId }) => (
          <>
            <div className="flex items-center justify-between px-5 py-3.5 border-b border-hairline">
              <h2 id={titleId} className="text-[15px] font-semibold text-ink-primary">
                New Chat Session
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

          {/* Quick Note Prefill Card */}
          {initialNote && (
            <div className="rounded-xl bg-signal-amber-dim/40 border border-signal-amber/40 p-3 space-y-2">
              <div className="flex items-center justify-between">
                <span className="inline-flex items-center gap-1.5 text-[11px] font-mono uppercase tracking-wider text-signal-amber">
                  <Zap className="w-3.5 h-3.5" /> Starting from Quick Note
                </span>
                <label className="inline-flex items-center gap-1.5 text-[11px] font-mono text-ink-primary cursor-pointer">
                  <input
                    type="checkbox"
                    checked={sendImmediately}
                    onChange={(e) => setSendImmediately(e.target.checked)}
                    className="accent-signal-amber"
                  />
                  Send immediately
                </label>
              </div>
              <FormField label="Quick Note prompt" hideLabel>
                {(field) => (
                  <textarea
                    {...field}
                    rows={3}
                    value={notePrompt}
                    onChange={(e) => setNotePrompt(e.target.value)}
                    className="w-full rounded-[8px] bg-stratum-well border border-control-border px-2.5 py-2 text-xs text-ink-primary"
                  />
                )}
              </FormField>
            </div>
          )}

          {/* Workspace CWD */}
          <FormField
            label="Workspace Directory (cwd)"
            labelAction={
              <button
                type="button"
                onClick={() => setFolderPickerTarget('cwd')}
                className="text-xs font-mono text-signal-cyan hover:underline inline-flex items-center gap-1 min-h-6 min-w-6"
              >
                <FolderOpen className="w-3.5 h-3.5" aria-hidden="true" /> Browse host
              </button>
            }
          >
            {(field) => (
              <>
                <input
                  {...field}
                  type="text"
                  value={cwd}
                  onChange={(e) => setCwd(e.target.value)}
                  className="w-full h-11 rounded-[10px] bg-stratum-well border border-control-border focus:border-signal-cyan px-3 font-mono text-xs text-ink-primary"
                />
                {recentWorkspaces.length > 0 && (
                  <div className="flex flex-wrap gap-1.5 pt-1">
                    {recentWorkspaces.slice(0, 5).map((ws) => (
                      <button
                        key={ws}
                        type="button"
                        onClick={() => setCwd(ws)}
                        className={`px-2.5 py-1 rounded-full text-[11px] font-mono border transition-colors ${
                          cwd === ws
                            ? 'bg-signal-cyan-dim border-signal-cyan/50 text-signal-cyan'
                            : 'bg-stratum-raised border-hairline text-ink-secondary hover:text-ink-primary'
                        }`}
                      >
                        {ws.split('/').filter(Boolean).pop() || ws}
                      </button>
                    ))}
                  </div>
                )}
              </>
            )}
          </FormField>

          {/* Optional Title */}
          <FormField label="Title (optional)">
            {(field) => (
              <input
                {...field}
                type="text"
                value={title}
                onChange={(e) => setTitle(e.target.value)}
                placeholder="e.g. Refactor auth middleware"
                className="w-full h-11 rounded-[10px] bg-stratum-well border border-control-border focus:border-signal-cyan px-3 text-sm text-ink-primary placeholder:text-ink-muted"
              />
            )}
          </FormField>

          {/* Model / Thought / Mode / Agent grid */}
          <div className="grid grid-cols-1 sm:grid-cols-3 gap-3">
            <FormField label="Model" className="space-y-1">
              {(field) => (
                <select
                  {...field}
                  value={model}
                  onChange={(e) => setModel(e.target.value)}
                  className="w-full h-10 rounded-[10px] bg-stratum-well border border-control-border px-2.5 text-xs font-mono text-ink-primary"
                >
                  <option value="">
                    {hostDefaultModel ? `Host default (${hostDefaultModel})` : 'Host default'}
                  </option>
                  {modelChoices.map((o) => (
                    <option key={o.value} value={o.value}>
                      {o.name || o.label || o.value}
                    </option>
                  ))}
                </select>
              )}
            </FormField>

            <FormField label="Thought Level" className="space-y-1">
              {(field) => (
                <select
                  {...field}
                  value={thoughtLevel}
                  onChange={(e) => setThoughtLevel(e.target.value)}
                  className="w-full h-10 rounded-[10px] bg-stratum-well border border-control-border px-2.5 text-xs font-mono text-ink-primary"
                >
                  <option value="">Default</option>
                  {thoughtChoices.map((o) => (
                    <option key={o.value} value={o.value}>
                      {o.name || o.label || o.value}
                    </option>
                  ))}
                </select>
              )}
            </FormField>

            <FormField label="Mode" className="space-y-1">
              {(field) => (
                <select
                  {...field}
                  value={mode}
                  onChange={(e) => setMode(e.target.value)}
                  className="w-full h-10 rounded-[10px] bg-stratum-well border border-control-border px-2.5 text-xs font-mono text-ink-primary"
                >
                  {modeChoices.map((o) => (
                    <option key={o.value} value={o.value}>
                      {o.name || o.label || o.value}
                    </option>
                  ))}
                </select>
              )}
            </FormField>

            {agents.length > 0 && (
              <fieldset className="sm:col-span-3 space-y-2 border-0 p-0 m-0 min-w-0">
                <legend className="text-[11px] font-mono uppercase tracking-wider text-ink-secondary">
                  Agent Picker
                </legend>
                <div className="flex flex-wrap gap-1.5">
                  <button
                    type="button"
                    onClick={() => setAgent('')}
                    className={`px-3 py-1.5 rounded-full text-xs font-mono border ${
                      !agent
                        ? 'bg-signal-cyan-dim border-signal-cyan/50 text-signal-cyan'
                        : 'bg-stratum-raised border-hairline text-ink-secondary hover:text-ink-primary'
                    }`}
                  >
                    Default
                  </button>
                  {agents.map((a) => {
                    const slug = a.slug || a.name;
                    const Ic = getAgentIcon(a.icon);
                    const col = getAgentColor(a.color);
                    const active = agent === slug;
                    return (
                      <button
                        key={`${a.scope || 'p'}-${slug}`}
                        type="button"
                        onClick={() => {
                          setAgent(slug);
                          if (a.workspace) setCwd(a.workspace);
                          if (a.extra_dirs && a.extra_dirs.length > 0) setAddDirs(a.extra_dirs);
                          if (a.default_model) setModel(a.default_model);
                          if (a.default_thought_level) setThoughtLevel(a.default_thought_level);
                          if (a.default_sandbox) setSandbox(true);
                        }}
                        className={`px-3 py-1.5 rounded-full text-xs font-mono border inline-flex items-center gap-1.5 ${
                          active
                            ? `${col.bgDim} ${col.border} ${col.text}`
                            : 'bg-stratum-raised border-hairline text-ink-secondary hover:text-ink-primary'
                        }`}
                      >
                        <Ic className="w-3.5 h-3.5" />
                        {a.display_name || a.name}
                      </button>
                    );
                  })}
                </div>

                {/* Selected Agent Summary Card */}
                {selectedAgentObj && (() => {
                  const Ic = getAgentIcon(selectedAgentObj.icon);
                  const col = getAgentColor(selectedAgentObj.color);
                  return (
                    <div
                      className={`rounded-xl border p-2.5 flex items-start gap-2.5 ${col.bgDim} ${col.border}`}
                    >
                      <div className="w-8 h-8 rounded-lg bg-stratum-base/80 border border-hairline flex items-center justify-center shrink-0">
                        <Ic className={`w-4 h-4 ${col.text}`} />
                      </div>
                      <div className="min-w-0">
                        <div className="text-xs font-semibold text-ink-primary">
                          {selectedAgentObj.display_name || selectedAgentObj.name}
                        </div>
                        {(selectedAgentObj.goal || selectedAgentObj.description) && (
                          <p className="text-[11px] text-ink-secondary line-clamp-2 mt-0.5">
                            {selectedAgentObj.goal || selectedAgentObj.description}
                          </p>
                        )}
                      </div>
                    </div>
                  );
                })()}
              </fieldset>
            )}
          </div>

          {/* Additional Directories */}
          {allowAddDir && (
            <FormField
              label="Additional Directories (--add-dir)"
              labelAction={
                <button
                  type="button"
                  onClick={() => setFolderPickerTarget('add_dir')}
                  className="text-xs font-mono text-signal-cyan hover:underline inline-flex items-center gap-1 min-h-6 min-w-6"
                >
                  <FolderOpen className="w-3.5 h-3.5" aria-hidden="true" /> Browse
                </button>
              }
            >
              {(field) => (
                <>
                  <div className="flex gap-2">
                    <input
                      {...field}
                      type="text"
                      value={addDirInput}
                      onChange={(e) => setAddDirInput(e.target.value)}
                      onKeyDown={(e) => {
                        if (e.key === 'Enter') {
                          e.preventDefault();
                          handleAddDir();
                        }
                      }}
                      placeholder="/path/to/extra-dir"
                      className="flex-1 h-10 rounded-[10px] bg-stratum-well border border-control-border px-3 font-mono text-xs text-ink-primary placeholder:text-ink-muted"
                    />
                    <IconButton
                      size="lg"
                      onClick={() => handleAddDir()}
                      label="Add extra directory"
                      className="h-10 px-3 rounded-[10px] bg-stratum-raised border border-hairline text-ink-primary hover:border-hairline-strong"
                    >
                      <Plus className="w-4 h-4" />
                    </IconButton>
                  </div>
                  {addDirs.length > 0 && (
                    <div className="flex flex-wrap gap-1.5 pt-1">
                      {addDirs.map((d) => (
                        <span
                          key={d}
                          className="inline-flex items-center gap-1.5 px-2.5 py-1 rounded-full bg-stratum-raised border border-hairline text-[11px] font-mono text-ink-secondary"
                        >
                          {d}
                          <IconButton
                            size="compact"
                            onClick={() => setAddDirs((prev) => prev.filter((x) => x !== d))}
                            label={`Remove directory ${d}`}
                            className="-mr-1.5 -my-1 rounded-full text-ink-muted hover:text-signal-crimson"
                          >
                            <X className="w-3 h-3" />
                          </IconButton>
                        </span>
                      ))}
                    </div>
                  )}
                </>
              )}
            </FormField>
          )}

          {/* Toggles */}
          <div className="flex flex-wrap gap-4 pt-1">
            <label className="flex items-center gap-2 text-xs text-ink-secondary cursor-pointer">
              <input
                type="checkbox"
                checked={sandbox}
                onChange={(e) => setSandbox(e.target.checked)}
                className="accent-signal-cyan"
              />
              Sandbox mode
            </label>
            <label className="flex items-center gap-2 text-xs text-ink-secondary cursor-pointer">
              <input
                type="checkbox"
                checked={createWorktree}
                onChange={(e) => setCreateWorktree(e.target.checked)}
                className="accent-signal-cyan"
              />
              Create git worktree
            </label>
          </div>

          {createWorktree && (
            <FormField label="Git worktree branch name" hideLabel>
              {(field) => (
                <input
                  {...field}
                  type="text"
                  value={worktreeBranch}
                  onChange={(e) => setWorktreeBranch(e.target.value)}
                  placeholder="Optional branch name (e.g. feat/web-port)"
                  className="w-full h-10 rounded-[10px] bg-stratum-well border border-control-border px-3 font-mono text-xs text-ink-primary placeholder:text-ink-muted"
                />
              )}
            </FormField>
          )}

          {/* Advanced Overrides */}
          <div className="rounded-xl bg-chassis-void border border-hairline overflow-hidden">
            <button
              type="button"
              onClick={() => setShowAdvanced((v) => !v)}
              className="w-full px-3 py-2 flex items-center justify-between text-[11px] font-mono uppercase tracking-wider text-ink-secondary hover:text-ink-primary"
            >
              <span>Advanced Overrides</span>
              {showAdvanced ? (
                <ChevronDown className="w-3.5 h-3.5" />
              ) : (
                <ChevronRight className="w-3.5 h-3.5" />
              )}
            </button>
            {showAdvanced && (
              <div className="p-3 pt-0 grid grid-cols-1 sm:grid-cols-2 gap-2.5 border-t border-hairline">
                <FormField
                  label="Model ID Override"
                  className="space-y-1 pt-2.5"
                  labelClassName="block text-[10.5px] font-mono text-ink-muted"
                >
                  {(field) => (
                    <input
                      {...field}
                      type="text"
                      value={modelOverride}
                      onChange={(e) => setModelOverride(e.target.value)}
                      placeholder="e.g. gemini-4-neon"
                      className="w-full h-9 rounded-[8px] bg-stratum-well border border-control-border px-2.5 font-mono text-xs text-ink-primary placeholder:text-ink-muted"
                    />
                  )}
                </FormField>
                <FormField
                  label="Custom Agent Slug"
                  className="space-y-1 pt-2.5"
                  labelClassName="block text-[10.5px] font-mono text-ink-muted"
                >
                  {(field) => (
                    <input
                      {...field}
                      type="text"
                      value={customAgentSlug}
                      onChange={(e) => setCustomAgentSlug(e.target.value)}
                      placeholder="e.g. code-reviewer"
                      className="w-full h-9 rounded-[8px] bg-stratum-well border border-control-border px-2.5 font-mono text-xs text-ink-primary placeholder:text-ink-muted"
                    />
                  )}
                </FormField>
              </div>
            )}
          </div>

          <div className="flex justify-end gap-2 pt-2 border-t border-hairline">
            <button
              type="button"
              onClick={onClose}
              className="h-11 px-4 rounded-full bg-stratum-raised border border-hairline text-xs font-medium text-ink-secondary hover:text-ink-primary"
            >
              Cancel
            </button>
            <button
              type="submit"
              disabled={submitting}
              className="h-11 px-5 rounded-full bg-signal-cyan text-ink-inverse text-xs font-semibold flex items-center gap-2 disabled:opacity-50"
            >
              {submitting && <Loader2 className="w-3.5 h-3.5 animate-spin" />}
              Start Session
            </button>
          </div>
        </form>
          </>
        )}
      </AccessibleDialog>

      {folderPickerTarget && (
        <FolderPickerModal
          client={client}
          initialPath={cwd || defaultCwd}
          title={
            folderPickerTarget === 'cwd'
              ? 'Select Workspace Directory'
              : 'Add Extra Directory (--add-dir)'
          }
          onSelect={(path) => {
            if (folderPickerTarget === 'cwd') {
              setCwd(path);
            } else {
              handleAddDir(path);
            }
          }}
          onClose={() => setFolderPickerTarget(null)}
        />
      )}
    </>
  );
}
