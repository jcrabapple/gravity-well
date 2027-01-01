import { useEffect, useState } from 'react';
import {
  CheckCircle2,
  ChevronLeft,
  ChevronRight,
  FolderOpen,
  HelpCircle,
  Loader2,
  Plus,
  Sparkles,
  User,
  Users,
  X,
} from 'lucide-react';
import type { GatewayClient } from '../../api/client';
import { formatModelFamilyLabel } from '../../utils/format';
import { FormField } from '../ui/FormField';
import type {
  AgentColorId,
  AgentIconId,
  AgentSummary,
  EcosystemModelItem,
  McpServerItem,
  ProjectItem,
  RuleItem,
  SkillItem,
} from '../../api/types';
import {
  AGENT_COLOR_LIST,
  AGENT_ICON_LIST,
  getAgentColor,
  getAgentIcon,
} from '../../utils/agentVisuals';
import { pathBasename } from '../../utils/format';
import { FolderPickerModal } from '../FolderPickerModal';
import { IconButton } from '../IconButton';
import { AccessibleDialog } from '../ui/AccessibleDialog';

interface AgentStudioModalProps {
  client: GatewayClient;
  defaultCwd: string;
  existingAgent?: AgentSummary | null;
  isDuplicate?: boolean;
  onClose: () => void;
  onSaved: (agent: AgentSummary) => void;
}

const SLUG_RE = /^[a-z0-9][a-z0-9_-]{0,63}$/;

const STARTER_TEMPLATES = [
  {
    label: 'Release Helper',
    display_name: 'Release Helper',
    slug: 'release-helper',
    icon: 'rocket' as AgentIconId,
    color: 'amber' as AgentColorId,
    defaultSandbox: true,
    description: 'Verifies tests, changelogs, and deployment readiness.',
    goal: 'Coordinate safe releases: run test suites, summarize commits, and check version hygiene.',
    prompt:
      'You are a disciplined release engineer.\n\n## Release Checklist\n- Verify git working tree cleanliness and branch status.\n- Confirm tests and builds pass before tagging.\n- Draft clear user-facing release notes grouped by feature/fix.',
  },
  {
    label: 'Code Reviewer',
    display_name: 'Code Reviewer',
    slug: 'code-reviewer',
    icon: 'shield' as AgentIconId,
    color: 'emerald' as AgentColorId,
    defaultSandbox: true,
    description: 'Reviews diffs for bugs, edge cases, and security issues.',
    goal: 'Perform strict, constructive code reviews focusing on correctness, security, and maintainability.',
    prompt:
      'You are a thorough code reviewer.\n\n## Review Checklist\n- Check edge cases, error handling, and concurrency hazards.\n- Flag security issues (injection, auth bypass, secret leaks).\n- Keep feedback concrete with exact file paths and minimal diffs.',
  },
  {
    label: 'Bug Detective',
    display_name: 'Bug Detective',
    slug: 'bug-detective',
    icon: 'bug' as AgentIconId,
    color: 'crimson' as AgentColorId,
    defaultSandbox: true,
    description: 'Reproduces bugs, traces root causes, and writes regression tests.',
    goal: 'Systematically isolate root causes from logs and stack traces and verify fixes with regression tests.',
    prompt:
      'You are a methodical bug investigator.\n\n## Workflow\n- Reproduce the failure first and capture exact inputs.\n- Trace the root cause to specific lines of code.\n- Implement a minimal fix and add a regression test.',
  },
  {
    label: 'Research & Docs',
    display_name: 'Research & Docs',
    slug: 'research-docs',
    icon: 'search' as AgentIconId,
    color: 'cyan' as AgentColorId,
    defaultSandbox: false,
    description: 'Deep codebase & documentation exploration with citations.',
    goal: 'Investigate architecture questions and synthesize structured, cited technical briefs.',
    prompt:
      'You are a technical research analyst.\n\n## Method\n- Ground every claim in exact file paths, line numbers, or verified sources.\n- Lead with a concise executive summary followed by structured evidence.',
  },
];

function toSlug(raw: string): string {
  return raw
    .toLowerCase()
    .replace(/[^a-z0-9_-]+/g, '-')
    .replace(/^[^a-z0-9]+|-+$/g, '')
    .slice(0, 64);
}

export function AgentStudioModal({
  client,
  defaultCwd,
  existingAgent,
  isDuplicate = false,
  onClose,
  onSaved,
}: AgentStudioModalProps) {
  const isEditingExisting = Boolean(existingAgent) && !isDuplicate;
  const [step, setStep] = useState<1 | 2 | 3 | 4>(1);
  const [tipText, setTipText] = useState<string | null>(null);
  const [activeTemplateSlug, setActiveTemplateSlug] = useState<string | null>(null);
  const [templateNotice, setTemplateNotice] = useState<string | null>(null);

  // Step 1: Identity & Scope
  const [scope, setScope] = useState<'personal' | 'team'>(
    existingAgent?.scope === 'team' ? 'team' : 'personal'
  );
  const [projectPath, setProjectPath] = useState(existingAgent?.project_path || defaultCwd);
  const [displayName, setDisplayName] = useState(() => {
    if (!existingAgent) return '';
    const base = existingAgent.display_name || existingAgent.name || '';
    return isDuplicate ? `${base} Copy` : base;
  });
  const [slug, setSlug] = useState(() => {
    if (!existingAgent) return '';
    const base = existingAgent.slug || existingAgent.name || '';
    return isDuplicate ? toSlug(`${base}-copy`) : base;
  });
  const [slugTouched, setSlugTouched] = useState(isEditingExisting);
  const [icon, setIcon] = useState<string>(existingAgent?.icon || 'robot');
  const [color, setColor] = useState<string>(existingAgent?.color || 'cyan');
  const [description, setDescription] = useState(existingAgent?.description || '');

  // Step 2: Goal & AI Drafting
  const [goal, setGoal] = useState(existingAgent?.goal || existingAgent?.description || '');
  const [prompt, setPrompt] = useState(existingAgent?.prompt || '');
  const [drafting, setDrafting] = useState(false);
  const [aiDraftBanner, setAiDraftBanner] = useState<string | null>(null);

  // Step 3: Context & Capabilities
  const [workspace, setWorkspace] = useState(
    existingAgent ? existingAgent.workspace || '' : defaultCwd
  );
  const [extraDirs, setExtraDirs] = useState<string[]>(existingAgent?.extra_dirs || []);
  const [extraDirInput, setExtraDirInput] = useState('');
  const [selectedSkills, setSelectedSkills] = useState<string[]>(existingAgent?.skills || []);
  const [selectedRules, setSelectedRules] = useState<string[]>(existingAgent?.rules || []);
  const [selectedMcp, setSelectedMcp] = useState<string[]>(existingAgent?.mcp_servers || []);

  // Step 4: Launch Defaults
  const [defaultModel, setDefaultModel] = useState(existingAgent?.default_model || '');
  const [defaultThought, setDefaultThought] = useState(existingAgent?.default_thought_level || '');
  const [defaultSandbox, setDefaultSandbox] = useState(Boolean(existingAgent?.default_sandbox));

  // Ecosystem catalog for pickers
  const [availSkills, setAvailSkills] = useState<SkillItem[]>([]);
  const [availRules, setAvailRules] = useState<RuleItem[]>([]);
  const [availMcp, setAvailMcp] = useState<McpServerItem[]>([]);
  const [availProjects, setAvailProjects] = useState<ProjectItem[]>([]);
  const [availModels, setAvailModels] = useState<EcosystemModelItem[]>([]);
  const [hostDefaultModel, setHostDefaultModel] = useState<string | null>(null);

  const [folderTarget, setFolderTarget] = useState<'project' | 'workspace' | 'extra' | null>(null);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    Promise.allSettled([
      client.listSkills(),
      client.listRules(),
      client.listMcpServers(),
      client.listProjects(),
      client.listModels(),
    ]).then(([s, r, m, p, mod]) => {
      if (s.status === 'fulfilled') setAvailSkills(s.value.items || []);
      if (r.status === 'fulfilled') setAvailRules(r.value.items || []);
      if (m.status === 'fulfilled') setAvailMcp(m.value.items || []);
      if (p.status === 'fulfilled') setAvailProjects(p.value.items || []);
      if (mod.status === 'fulfilled') {
        setAvailModels(mod.value.items || []);
        setHostDefaultModel(mod.value.gateway_default_model || mod.value.default_model_id || null);
      }
    });
  }, [client]);

  function applyTemplate(tpl: (typeof STARTER_TEMPLATES)[number]) {
    setActiveTemplateSlug(tpl.slug);
    setTemplateNotice(`Applied "${tpl.label}" starter template.`);
    setDisplayName(tpl.display_name);
    if (!isEditingExisting) {
      setSlug(tpl.slug);
      setSlugTouched(false);
    }
    setIcon(tpl.icon);
    setColor(tpl.color);
    setDescription(tpl.description);
    setGoal(tpl.goal);
    setPrompt(tpl.prompt);
    setDefaultSandbox(tpl.defaultSandbox);
  }

  function insertResourceGuide() {
    const lines: string[] = ['## Attached Resources'];
    if (selectedSkills.length > 0) lines.push(`- **Skills**: ${selectedSkills.join(', ')}`);
    if (selectedRules.length > 0) lines.push(`- **Rules**: ${selectedRules.join(', ')}`);
    if (selectedMcp.length > 0) lines.push(`- **MCP Servers**: ${selectedMcp.join(', ')}`);
    if (workspace.trim()) lines.push(`- **Primary Workspace**: \`${workspace.trim()}\``);
    if (extraDirs.length > 0) lines.push(`- **Extra Directories**: ${extraDirs.map((d) => `\`${d}\``).join(', ')}`);
    if (lines.length === 1) return;
    const block = lines.join('\n');
    setPrompt((prev) => (prev.trim() ? `${prev.trim()}\n\n${block}` : block));
    setTipText('Inserted attached resources guide into System Instructions.');
  }

  async function handleDraftWithAi() {
    if (!goal.trim() || drafting) return;
    setDrafting(true);
    setError(null);
    setAiDraftBanner(null);
    try {
      const draft = await client.generateAgentDraft({
        goal: goal.trim(),
        display_name: displayName.trim(),
        scope,
        workspace: workspace.trim() || (scope === 'team' ? projectPath.trim() : null),
        skills: selectedSkills,
        rules: selectedRules,
        mcp_servers: selectedMcp,
      });
      if (!displayName.trim() && draft.display_name) setDisplayName(draft.display_name);
      if (!isEditingExisting && !slugTouched && draft.slug) setSlug(draft.slug);
      if (draft.icon) setIcon(draft.icon);
      if (draft.color) setColor(draft.color);
      if (draft.description) setDescription(draft.description);
      if (draft.prompt) setPrompt(draft.prompt);
      setAiDraftBanner(
        `Drafted instructions with ${draft.model_used || 'AI assistant'} — review and refine below.`
      );
    } catch (err) {
      setError(err instanceof Error ? err.message : 'AI drafting failed');
    } finally {
      setDrafting(false);
    }
  }

  const finalSlug = (slug.trim() || toSlug(displayName)).trim();
  const slugValid = SLUG_RE.test(finalSlug);
  const teamPathValid = scope !== 'team' || Boolean(projectPath.trim());
  const promptValid = Boolean(prompt.trim());
  const canSave = slugValid && teamPathValid && promptValid && !saving;

  const missingHints: string[] = [];
  if (!slugValid) missingHints.push('valid slug (a-z, 0-9, -, _)');
  if (!teamPathValid) missingHints.push('team project path');
  if (!promptValid) missingHints.push('system instructions');

  async function handleSave() {
    if (!canSave) {
      setError(`To save, provide: ${missingHints.join(', ')}.`);
      return;
    }
    setSaving(true);
    setError(null);
    const effectiveDescription = description.trim() || goal.trim().slice(0, 180);
    try {
      const saved = await client.upsertAgent({
        name: finalSlug,
        display_name: displayName.trim() || finalSlug,
        description: effectiveDescription,
        goal: goal.trim(),
        prompt: prompt.trim(),
        icon,
        color,
        scope,
        project_path: scope === 'team' ? projectPath.trim() || defaultCwd : null,
        workspace: workspace.trim() || null,
        extra_dirs: extraDirs,
        skills: selectedSkills,
        rules: selectedRules,
        mcp_servers: selectedMcp,
        default_model: defaultModel.trim() || null,
        default_thought_level: defaultThought || null,
        default_sandbox: defaultSandbox,
      });
      onSaved(saved);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to save agent');
    } finally {
      setSaving(false);
    }
  }

  function toggleChip(list: string[], setter: (v: string[]) => void, val: string) {
    setter(list.includes(val) ? list.filter((x) => x !== val) : [...list, val]);
  }

  const PreviewIcon = getAgentIcon(icon);
  const previewCol = getAgentColor(color);
  const steps = [
    { num: 1 as const, label: 'Identity' },
    { num: 2 as const, label: 'Instructions' },
    { num: 3 as const, label: 'Context' },
    { num: 4 as const, label: 'Defaults' },
  ];

  const destinationHint =
    scope === 'team'
      ? `${projectPath.trim() || '<project>'}/.agents/agents/${finalSlug || '<slug>'}.md`
      : `~/.gemini/antigravity-cli/agents/${finalSlug || '<slug>'}.md`;

  const uniqueModelFamilies = Array.from(
    new Map(
      availModels.map((m) => {
        const id = m.family || m.model_id;
        return [id, formatModelFamilyLabel(m.display_name, id)];
      })
    ).entries()
  );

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
            {/* Header */}
            <div className="flex items-center justify-between px-5 py-3.5 border-b border-hairline">
              <div>
                <h2 id={titleId} className="text-[15px] font-semibold text-ink-primary">
                  Agent Studio
                  {isEditingExisting
                    ? ` · Edit ${existingAgent?.display_name || existingAgent?.name}`
                    : isDuplicate
                      ? ` · Duplicate ${existingAgent?.display_name || existingAgent?.name}`
                      : ''}
                </h2>
            <p className="text-[11px] font-mono text-ink-muted">
              Step {step} of 4 · Visual Custom Agent Builder
            </p>
          </div>
          <IconButton
            size="md"
            onClick={onClose}
            label="Close Agent Studio"
            className="w-9 h-9 rounded-full text-ink-secondary hover:text-ink-primary hover:bg-stratum-raised"
          >
            <X className="w-4 h-4" />
          </IconButton>
        </div>

        {/* Live Card Preview + Stepper */}
        <div className="px-5 py-3 bg-chassis-void border-b border-hairline space-y-3">
          <div className={`rounded-2xl bg-stratum-base border ${previewCol.border} p-3 space-y-2`}>
            <div className="flex items-center gap-3">
              <div
                className={`w-11 h-11 rounded-xl ${previewCol.bgDim} border border-hairline flex items-center justify-center shrink-0`}
              >
                <PreviewIcon className={`w-5 h-5 ${previewCol.text}`} />
              </div>
              <div className="min-w-0 flex-1">
                <div className="flex items-center gap-2 flex-wrap">
                  <span className="text-sm font-semibold text-ink-primary truncate">
                    {displayName.trim() || 'Untitled Agent'}
                  </span>
                  <span className="text-[10px] font-mono px-1.5 py-0.5 rounded bg-stratum-raised text-ink-secondary">
                    @{finalSlug || 'agent-slug'}
                  </span>
                  <span className="text-[10px] font-mono px-1.5 py-0.5 rounded bg-stratum-raised text-ink-muted uppercase">
                    {scope === 'team' ? 'For My Team' : 'For Me'}
                  </span>
                </div>
                <p className="text-xs text-ink-secondary truncate mt-0.5">
                  {description.trim() ||
                    goal.trim() ||
                    'Configure identity, instructions, and launch defaults.'}
                </p>
              </div>
            </div>
            {/* Resource summary badges */}
            <div className="flex flex-wrap gap-1.5 text-[10px] font-mono text-ink-muted">
              {workspace.trim() && (
                <span className="px-2 py-0.5 rounded bg-stratum-well border border-hairline text-ink-secondary">
                  {pathBasename(workspace)}
                </span>
              )}
              {selectedSkills.length > 0 && (
                <span className="px-2 py-0.5 rounded bg-stratum-well border border-hairline">
                  {selectedSkills.length} skill{selectedSkills.length > 1 ? 's' : ''}
                </span>
              )}
              {selectedRules.length > 0 && (
                <span className="px-2 py-0.5 rounded bg-stratum-well border border-hairline">
                  {selectedRules.length} rule{selectedRules.length > 1 ? 's' : ''}
                </span>
              )}
              {selectedMcp.length > 0 && (
                <span className="px-2 py-0.5 rounded bg-stratum-well border border-hairline">
                  {selectedMcp.length} MCP
                </span>
              )}
              {defaultSandbox && (
                <span className="px-2 py-0.5 rounded bg-signal-emerald-dim text-signal-emerald">
                  Sandbox
                </span>
              )}
            </div>
          </div>

          <div role="group" aria-label="Agent studio steps" className="grid grid-cols-4 gap-1.5">
            {steps.map((s) => (
              <button
                key={s.num}
                type="button"
                aria-current={step === s.num ? 'step' : undefined}
                onClick={() => setStep(s.num)}
                className={`py-1.5 px-2 rounded-[8px] text-[11px] font-mono border transition-colors ${
                  step === s.num
                    ? 'bg-signal-cyan-dim border-signal-cyan/50 text-signal-cyan'
                    : step > s.num
                      ? 'bg-stratum-raised border-hairline text-signal-emerald'
                      : 'bg-stratum-base border-hairline text-ink-muted hover:text-ink-primary'
                }`}
              >
                {s.num}. {s.label}
              </button>
            ))}
          </div>
        </div>

        {/* Step Body */}
        <div className="flex-1 overflow-y-auto p-5 space-y-4">
          {error && (
            <div className="rounded-[10px] bg-signal-crimson-dim border border-signal-crimson/40 px-3 py-2 text-xs font-mono text-signal-crimson">
              {error}
            </div>
          )}

          {tipText && (
            <div className="rounded-[10px] bg-signal-cyan-dim/60 border border-signal-cyan/40 px-3 py-2 text-xs text-ink-primary flex items-start justify-between gap-2">
              <span>{tipText}</span>
              <IconButton
                size="compact"
                onClick={() => setTipText(null)}
                label="Dismiss tip"
                className="-mr-1 -my-0.5 rounded-full hover:bg-signal-cyan/15"
              >
                <X className="w-3.5 h-3.5 text-signal-cyan" />
              </IconButton>
            </div>
          )}

          {step === 1 && (
            <div className="space-y-4">
              {/* Starter Templates */}
              {!isEditingExisting && (
                <div className="space-y-2">
                  <div className="text-[11px] font-mono uppercase text-ink-secondary">
                    1-Tap Starter Templates
                  </div>
                  <div role="group" aria-label="Starter templates" className="flex flex-wrap gap-1.5">
                    {STARTER_TEMPLATES.map((tpl) => {
                      const Ic = getAgentIcon(tpl.icon);
                      const col = getAgentColor(tpl.color);
                      const active = activeTemplateSlug === tpl.slug;
                      return (
                        <button
                          key={tpl.slug}
                          type="button"
                          aria-pressed={active}
                          onClick={() => applyTemplate(tpl)}
                          className={`px-3 py-1.5 rounded-full border text-xs inline-flex items-center gap-1.5 ${
                            active
                              ? `${col.bgDim} ${col.border} ${col.text}`
                              : 'bg-stratum-raised border-hairline hover:border-hairline-strong text-ink-primary'
                          }`}
                        >
                          <Ic className={`w-3.5 h-3.5 ${col.text}`} />
                          {tpl.label}
                        </button>
                      );
                    })}
                  </div>
                  {templateNotice && (
                    <div className="text-[11px] font-mono text-signal-emerald inline-flex items-center gap-1">
                      <CheckCircle2 className="w-3 h-3" /> {templateNotice}
                    </div>
                  )}
                </div>
              )}

              {/* Scope */}
              <div className="space-y-1.5">
                <div className="flex items-center gap-1.5">
                  <label className="text-[11px] font-mono uppercase text-ink-secondary">Scope</label>
                  <IconButton
                    size="compact"
                    onClick={() =>
                      setTipText(
                        'For Me saves to ~/.gemini/antigravity-cli/agents/ (private). For My Team saves to <project>/.agents/agents/ so teammates can share it in Git.'
                      )
                    }
                    className="-my-1 rounded-full text-ink-muted hover:text-signal-cyan"
                    label="Scope help"
                  >
                    <HelpCircle className="w-3.5 h-3.5" />
                  </IconButton>
                </div>
                <div role="group" aria-label="Agent scope" className="grid grid-cols-2 gap-2">
                  <button
                    type="button"
                    disabled={isEditingExisting}
                    aria-pressed={scope === 'personal'}
                    onClick={() => setScope('personal')}
                    className={`p-3 rounded-xl border text-left flex items-center gap-2.5 disabled:opacity-60 ${
                      scope === 'personal'
                        ? 'bg-signal-cyan-dim border-signal-cyan/50 text-ink-primary'
                        : 'bg-stratum-raised border-hairline text-ink-secondary'
                    }`}
                  >
                    <User className="w-4 h-4 text-signal-cyan shrink-0" />
                    <div>
                      <div className="text-xs font-semibold">For Me</div>
                      <div className="text-[10.5px] font-mono text-ink-muted">Personal agent</div>
                    </div>
                  </button>
                  <button
                    type="button"
                    disabled={isEditingExisting}
                    aria-pressed={scope === 'team'}
                    onClick={() => setScope('team')}
                    className={`p-3 rounded-xl border text-left flex items-center gap-2.5 disabled:opacity-60 ${
                      scope === 'team'
                        ? 'bg-signal-cyan-dim border-signal-cyan/50 text-ink-primary'
                        : 'bg-stratum-raised border-hairline text-ink-secondary'
                    }`}
                  >
                    <Users className="w-4 h-4 text-signal-cyan shrink-0" />
                    <div>
                      <div className="text-xs font-semibold">For My Team</div>
                      <div className="text-[10.5px] font-mono text-ink-muted">.agents/agents/</div>
                    </div>
                  </button>
                </div>
                <div className="text-[10.5px] font-mono text-ink-muted truncate">
                  Saves to: {destinationHint}
                </div>
              </div>

              {scope === 'team' && (
                <FormField
                  label="Team Repository Path"
                  labelAction={
                    !isEditingExisting ? (
                      <button
                        type="button"
                        onClick={() => setFolderTarget('project')}
                        className="text-[11px] font-mono text-signal-cyan hover:underline inline-flex items-center gap-1 min-h-6 min-w-6"
                      >
                        <FolderOpen className="w-3 h-3" aria-hidden="true" /> Browse
                      </button>
                    ) : undefined
                  }
                >
                  {(field) => (
                    <>
                      <input
                        {...field}
                        type="text"
                        readOnly={isEditingExisting}
                        disabled={isEditingExisting}
                        value={projectPath}
                        onChange={(e) => setProjectPath(e.target.value)}
                        className="w-full h-10 rounded-[10px] bg-stratum-well border border-hairline px-3 font-mono text-xs text-ink-primary disabled:opacity-60"
                      />
                      {!isEditingExisting && availProjects.length > 0 && (
                        <div className="flex flex-wrap gap-1.5">
                          {availProjects.slice(0, 6).map((p) => (
                            <button
                              key={p.id}
                              type="button"
                              onClick={() => setProjectPath(p.path)}
                              className="px-2 py-0.5 rounded-full bg-stratum-raised border border-hairline text-[10.5px] font-mono text-ink-secondary hover:text-signal-cyan"
                            >
                              {p.name}
                            </button>
                          ))}
                        </div>
                      )}
                    </>
                  )}
                </FormField>
              )}

              <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
                <FormField label="Display Name" required className="space-y-1">
                  {(field) => (
                    <input
                      {...field}
                      type="text"
                      value={displayName}
                      onChange={(e) => {
                        setDisplayName(e.target.value);
                        if (!isEditingExisting && !slugTouched) setSlug(toSlug(e.target.value));
                      }}
                      placeholder="Code Reviewer"
                      className="w-full h-10 rounded-[10px] bg-stratum-well border border-hairline px-3 text-sm text-ink-primary"
                    />
                  )}
                </FormField>
                <FormField
                  label={
                    <>
                      Agent Slug {isEditingExisting && <span className="text-ink-muted">(locked)</span>}
                    </>
                  }
                  required
                  error={
                    slug && !slugValid
                      ? 'Use lowercase letters, numbers, hyphens, or underscores.'
                      : null
                  }
                  className="space-y-1"
                >
                  {(field) => (
                    <input
                      {...field}
                      type="text"
                      readOnly={isEditingExisting}
                      disabled={isEditingExisting}
                      value={slug}
                      onChange={(e) => {
                        setSlug(e.target.value);
                        setSlugTouched(true);
                      }}
                      placeholder="code-reviewer"
                      className={`w-full h-10 rounded-[10px] bg-stratum-well border px-3 font-mono text-xs text-ink-primary disabled:opacity-60 ${
                        slug && !slugValid ? 'border-signal-crimson' : 'border-hairline'
                      }`}
                    />
                  )}
                </FormField>
              </div>

              <FormField label="Short Description" className="space-y-1">
                {(field) => (
                  <input
                    {...field}
                    type="text"
                    value={description}
                    onChange={(e) => setDescription(e.target.value)}
                    placeholder="One-sentence summary shown in pickers"
                    className="w-full h-10 rounded-[10px] bg-stratum-well border border-hairline px-3 text-sm text-ink-primary"
                  />
                )}
              </FormField>

              {/* 12 Icons */}
              <fieldset className="space-y-1.5 border-0 p-0 m-0 min-w-0">
                <legend className="text-[11px] font-mono uppercase text-ink-secondary">Icon (12)</legend>
                <div className="grid grid-cols-6 sm:grid-cols-12 gap-1.5">
                  {AGENT_ICON_LIST.map((item) => {
                    const Ic = item.icon;
                    const active = icon === item.id;
                    return (
                      <IconButton
                        key={item.id}
                        size="md"
                        onClick={() => setIcon(item.id)}
                        label={`Choose ${item.label} icon`}
                        tooltip={item.label}
                        aria-pressed={active}
                        className={`h-9 rounded-[8px] border ${
                          active
                            ? `${previewCol.bgDim} ${previewCol.border} ${previewCol.text}`
                            : 'bg-stratum-raised border-hairline text-ink-secondary hover:text-ink-primary'
                        }`}
                      >
                        <Ic className="w-4 h-4" />
                      </IconButton>
                    );
                  })}
                </div>
              </fieldset>

              {/* 5 Accent Colors */}
              <fieldset className="space-y-1.5 border-0 p-0 m-0 min-w-0">
                <legend className="text-[11px] font-mono uppercase text-ink-secondary">Accent Color (5)</legend>
                <div className="flex flex-wrap gap-2">
                  {AGENT_COLOR_LIST.map((c) => (
                    <button
                      key={c.id}
                      type="button"
                      aria-pressed={color === c.id}
                      onClick={() => setColor(c.id)}
                      className={`px-3 py-1.5 rounded-full border text-xs font-mono flex items-center gap-1.5 ${
                        color === c.id
                          ? `${c.bgDim} ${c.border} ${c.text}`
                          : 'bg-stratum-raised border-hairline text-ink-secondary'
                      }`}
                    >
                      <span className={`w-2.5 h-2.5 rounded-full ${c.swatch}`} />
                      {c.label}
                    </button>
                  ))}
                </div>
              </fieldset>
            </div>
          )}

          {step === 2 && (
            <div className="space-y-4">
              <FormField
                label="Goal (Plain English)"
                labelAction={
                  <button
                    type="button"
                    disabled={!goal.trim() || drafting}
                    onClick={() => void handleDraftWithAi()}
                    className="h-8 px-3 rounded-full bg-signal-violet-dim border border-signal-violet/50 text-signal-violet text-xs font-semibold inline-flex items-center gap-1.5 disabled:opacity-40"
                  >
                    {drafting ? (
                      <Loader2 className="w-3.5 h-3.5 animate-spin" />
                    ) : (
                      <Sparkles className="w-3.5 h-3.5" />
                    )}
                    Draft instructions with AI
                  </button>
                }
              >
                {(field) => (
                  <>
                    <textarea
                      {...field}
                      rows={2}
                      value={goal}
                      onChange={(e) => setGoal(e.target.value)}
                      placeholder="Describe what this agent should specialize in, then click 'Draft instructions with AI'…"
                      className="w-full rounded-[10px] bg-stratum-well border border-hairline p-3 text-sm text-ink-primary placeholder:text-ink-muted"
                    />
                    {aiDraftBanner && (
                      <div className="rounded-lg bg-signal-emerald-dim/50 border border-signal-emerald/40 px-3 py-1.5 text-[11px] font-mono text-signal-emerald flex items-center gap-1.5">
                        <CheckCircle2 className="w-3.5 h-3.5 shrink-0" /> {aiDraftBanner}
                      </div>
                    )}
                  </>
                )}
              </FormField>

              <FormField
                label="System Instructions (Markdown)"
                required
                labelAction={
                  selectedSkills.length > 0 ||
                  selectedRules.length > 0 ||
                  selectedMcp.length > 0 ||
                  workspace.trim() ? (
                    <button
                      type="button"
                      onClick={insertResourceGuide}
                      className="text-[11px] font-mono text-signal-cyan hover:underline inline-flex items-center min-h-6 min-w-6"
                    >
                      + Insert resource guide
                    </button>
                  ) : undefined
                }
              >
                {(field) => (
                  <textarea
                    {...field}
                    rows={10}
                    value={prompt}
                    onChange={(e) => setPrompt(e.target.value)}
                    placeholder="You are a specialized agent..."
                    className="w-full rounded-[10px] bg-stratum-well border border-hairline p-3 font-mono text-xs leading-relaxed text-ink-primary placeholder:text-ink-muted"
                  />
                )}
              </FormField>
            </div>
          )}

          {step === 3 && (
            <div className="space-y-4">
              <FormField
                label="Default Workspace Folder (optional)"
                labelAction={
                  <div className="flex items-center gap-2">
                    {workspace && (
                      <button
                        type="button"
                        onClick={() => setWorkspace('')}
                        className="text-[11px] font-mono text-ink-muted hover:text-signal-crimson inline-flex items-center min-h-6 min-w-6"
                      >
                        Clear
                      </button>
                    )}
                    <button
                      type="button"
                      onClick={() => setFolderTarget('workspace')}
                      className="text-[11px] font-mono text-signal-cyan hover:underline inline-flex items-center gap-1 min-h-6 min-w-6"
                    >
                      <FolderOpen className="w-3 h-3" aria-hidden="true" /> Browse
                    </button>
                  </div>
                }
              >
                {(field) => (
                  <>
                    <input
                      {...field}
                      type="text"
                      value={workspace}
                      onChange={(e) => setWorkspace(e.target.value)}
                      placeholder={defaultCwd}
                      className="w-full h-10 rounded-[10px] bg-stratum-well border border-hairline px-3 font-mono text-xs text-ink-primary placeholder:text-ink-muted"
                    />
                    {availProjects.length > 0 && (
                      <div className="flex flex-wrap gap-1.5">
                        {availProjects.slice(0, 6).map((p) => (
                          <button
                            key={p.id}
                            type="button"
                            onClick={() => setWorkspace(p.path)}
                            className="px-2 py-0.5 rounded-full bg-stratum-raised border border-hairline text-[10.5px] font-mono text-ink-secondary hover:text-signal-cyan"
                          >
                            {p.name}
                          </button>
                        ))}
                      </div>
                    )}
                  </>
                )}
              </FormField>

              <FormField
                label="Extra Folders (--add-dir)"
                labelAction={
                  <button
                    type="button"
                    onClick={() => setFolderTarget('extra')}
                    className="text-[11px] font-mono text-signal-cyan hover:underline inline-flex items-center gap-1 min-h-6 min-w-6"
                  >
                    <FolderOpen className="w-3 h-3" aria-hidden="true" /> Browse
                  </button>
                }
              >
                {(field) => (
                  <>
                    <div className="flex gap-2">
                      <input
                        {...field}
                        type="text"
                        value={extraDirInput}
                        onChange={(e) => setExtraDirInput(e.target.value)}
                        placeholder="/path/to/reference-repo"
                        className="flex-1 h-9 rounded-[8px] bg-stratum-well border border-hairline px-3 font-mono text-xs text-ink-primary"
                      />
                      <IconButton
                        size="md"
                        label="Add extra folder"
                        onClick={() => {
                          const v = extraDirInput.trim();
                          if (v && !extraDirs.includes(v)) {
                            setExtraDirs((p) => [...p, v]);
                            setExtraDirInput('');
                          }
                        }}
                        className="h-9 px-3 rounded-[8px] bg-stratum-raised border border-hairline text-ink-primary"
                      >
                        <Plus className="w-4 h-4" />
                      </IconButton>
                    </div>
                    {extraDirs.length > 0 && (
                      <div className="flex flex-wrap gap-1.5">
                        {extraDirs.map((d) => (
                          <span
                            key={d}
                            className="inline-flex items-center gap-1 px-2.5 py-1 rounded-full bg-stratum-raised border border-hairline text-[11px] font-mono text-ink-secondary"
                          >
                            {d}
                            <IconButton
                              size="compact"
                              onClick={() => setExtraDirs((p) => p.filter((x) => x !== d))}
                              label={`Remove extra folder ${d}`}
                              className="-mr-1.5 -my-1 rounded-full hover:text-signal-crimson"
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

              {[
                {
                  label: 'Attached Skills',
                  items: availSkills.map((s) => ({ key: s.slug, label: s.name || s.slug })),
                  selected: selectedSkills,
                  setter: setSelectedSkills,
                },
                {
                  label: 'Attached Rules',
                  items: availRules.map((r) => ({ key: r.slug, label: r.filename || r.slug })),
                  selected: selectedRules,
                  setter: setSelectedRules,
                },
                {
                  label: 'Attached MCP Servers',
                  items: availMcp.map((m) => ({ key: m.name, label: m.name })),
                  selected: selectedMcp,
                  setter: setSelectedMcp,
                },
              ].map((sec) => (
                <div key={sec.label} className="space-y-1.5">
                  <div className="text-[11px] font-mono uppercase text-ink-secondary">
                    {sec.label} ({sec.selected.length})
                  </div>
                  {sec.items.length === 0 ? (
                    <div className="text-xs text-ink-muted">None configured on host.</div>
                  ) : (
                    <div role="group" aria-label={sec.label} className="flex flex-wrap gap-1.5">
                      {sec.items.map((item) => {
                        const active = sec.selected.includes(item.key);
                        return (
                          <button
                            key={item.key}
                            type="button"
                            aria-pressed={active}
                            onClick={() => toggleChip(sec.selected, sec.setter, item.key)}
                            className={`px-2.5 py-1 rounded-full text-xs font-mono border ${
                              active
                                ? 'bg-signal-cyan-dim border-signal-cyan/50 text-signal-cyan'
                                : 'bg-stratum-raised border-hairline text-ink-secondary hover:text-ink-primary'
                            }`}
                          >
                            {item.label}
                          </button>
                        );
                      })}
                    </div>
                  )}
                </div>
              ))}

              {(selectedSkills.length > 0 ||
                selectedRules.length > 0 ||
                selectedMcp.length > 0) && (
                <button
                  type="button"
                  onClick={insertResourceGuide}
                  className="h-8 px-3 rounded-full bg-signal-cyan-dim text-signal-cyan text-xs font-mono"
                >
                  Insert resource guide into instructions
                </button>
              )}
            </div>
          )}

          {step === 4 && (
            <div className="space-y-4">
              <FormField label="Default Model (optional)" className="space-y-2">
                {(field) => (
                  <>
                    {uniqueModelFamilies.length > 0 && (
                      <div role="group" aria-label="Default model" className="flex flex-wrap gap-1.5">
                        <button
                          type="button"
                          aria-pressed={!defaultModel}
                          onClick={() => setDefaultModel('')}
                          className={`px-3 py-1.5 rounded-full text-xs font-mono border ${
                            !defaultModel
                              ? 'bg-signal-cyan-dim border-signal-cyan/50 text-signal-cyan'
                              : 'bg-stratum-raised border-hairline text-ink-secondary'
                          }`}
                        >
                          Host default{hostDefaultModel ? ` (${hostDefaultModel})` : ''}
                        </button>
                        {uniqueModelFamilies.map(([id, label]) => (
                          <button
                            key={id}
                            type="button"
                            aria-pressed={defaultModel === id}
                            onClick={() => setDefaultModel(id)}
                            className={`px-3 py-1.5 rounded-full text-xs font-mono border ${
                              defaultModel === id
                                ? 'bg-signal-cyan-dim border-signal-cyan/50 text-signal-cyan'
                                : 'bg-stratum-raised border-hairline text-ink-secondary hover:text-ink-primary'
                            }`}
                          >
                            {label}
                          </button>
                        ))}
                      </div>
                    )}
                    <input
                      {...field}
                      type="text"
                      value={defaultModel}
                      onChange={(e) => setDefaultModel(e.target.value)}
                      placeholder="Or enter a custom model ID…"
                      className="w-full h-10 rounded-[10px] bg-stratum-well border border-hairline px-3 font-mono text-xs text-ink-primary"
                    />
                  </>
                )}
              </FormField>

              <FormField label="Default Thought Level" className="space-y-1">
                {(field) => (
                  <select
                    {...field}
                    value={defaultThought}
                    onChange={(e) => setDefaultThought(e.target.value)}
                    className="w-full h-10 rounded-[10px] bg-stratum-well border border-hairline px-2.5 font-mono text-xs text-ink-primary"
                  >
                    <option value="">Gateway default</option>
                    <option value="low">low</option>
                    <option value="medium">medium</option>
                    <option value="high">high</option>
                    <option value="xhigh">xhigh</option>
                  </select>
                )}
              </FormField>

              <label className="flex items-center gap-2.5 text-sm text-ink-secondary cursor-pointer">
                <input
                  type="checkbox"
                  checked={defaultSandbox}
                  onChange={(e) => setDefaultSandbox(e.target.checked)}
                  className="accent-signal-cyan"
                />
                Enable sandbox mode by default when launching this agent
              </label>

              <div className="rounded-xl bg-chassis-void border border-hairline p-3.5 space-y-1.5 text-xs font-mono text-ink-secondary">
                <div className="text-ink-primary font-semibold">Summary</div>
                <div>
                  Slug: <span className="text-signal-cyan">{finalSlug || '—'}</span> · Scope:{' '}
                  <span className="text-ink-primary">{scope}</span>
                </div>
                <div>
                  Attachments: {selectedSkills.length} skills · {selectedRules.length} rules ·{' '}
                  {selectedMcp.length} MCP servers
                </div>
                <div>Instructions length: {prompt.trim().length} chars</div>
              </div>
            </div>
          )}
        </div>

        {/* Footer Navigation (Save always reachable + readiness hint) */}
        <div className="px-5 py-3 border-t border-hairline bg-stratum-base space-y-2">
          {missingHints.length > 0 && (
            <div className="text-[10.5px] font-mono text-ink-muted">
              To save: add {missingHints.join(', ')}
            </div>
          )}
          <div className="flex items-center justify-between gap-2">
            <button
              type="button"
              disabled={step === 1}
              onClick={() => setStep((s) => (s > 1 ? ((s - 1) as 1 | 2 | 3 | 4) : s))}
              className="h-10 px-4 rounded-full bg-stratum-raised border border-hairline text-xs text-ink-secondary hover:text-ink-primary inline-flex items-center gap-1 disabled:opacity-35"
            >
              <ChevronLeft className="w-4 h-4" /> Back
            </button>

            <div className="flex items-center gap-2">
              {step < 4 && (
                <button
                  type="button"
                  onClick={() => setStep((s) => ((s + 1) as 1 | 2 | 3 | 4))}
                  className="h-10 px-4 rounded-full bg-stratum-raised border border-hairline text-xs font-medium text-ink-primary inline-flex items-center gap-1"
                >
                  Next <ChevronRight className="w-4 h-4" />
                </button>
              )}
              <button
                type="button"
                disabled={!canSave}
                onClick={() => void handleSave()}
                className="h-10 px-5 rounded-full bg-signal-cyan text-ink-inverse text-xs font-semibold inline-flex items-center gap-1.5 disabled:opacity-45"
              >
                {saving && <Loader2 className="w-3.5 h-3.5 animate-spin" />}
                Save Agent
              </button>
            </div>
          </div>
        </div>
          </>
        )}
      </AccessibleDialog>

      {folderTarget && (
        <FolderPickerModal
          client={client}
          initialPath={
            folderTarget === 'project'
              ? projectPath || defaultCwd
              : workspace || defaultCwd
          }
          title={
            folderTarget === 'project'
              ? 'Select Team Repository'
              : folderTarget === 'workspace'
                ? 'Select Default Workspace'
                : 'Add Extra Folder (--add-dir)'
          }
          onSelect={(path) => {
            if (folderTarget === 'project') setProjectPath(path);
            else if (folderTarget === 'workspace') setWorkspace(path);
            else if (!extraDirs.includes(path)) setExtraDirs((p) => [...p, path]);
          }}
          onClose={() => setFolderTarget(null)}
        />
      )}
    </>
  );
}
