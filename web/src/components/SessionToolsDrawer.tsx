import { useEffect, useId, useMemo, useRef, useState } from 'react';
import { FormField } from './ui/FormField';
import {
  AlertTriangle,
  AtSign,
  Bot,
  Check,
  CheckCircle2,
  ChevronDown,
  ChevronRight,
  Copy,
  FileCode2,
  GitBranch,
  Loader2,
  MessageSquarePlus,
  Quote,
  RefreshCw,
  Search,
  Send,
  Shield,
  X,
  ZoomIn,
  ZoomOut,
} from 'lucide-react';
import type { GatewayClient } from '../api/client';
import type {
  ArtifactItem,
  ArtifactPreviewResult,
  GitChangesResponse,
  SubagentItem,
  SubagentTranscriptResponse,
  WorkspaceSearchHit,
} from '../api/types';
import { formatUserError } from '../utils/errors';
import { formatBytes, formatRelativeTime } from '../utils/format';
import { useConfirmDialog } from './ConfirmDialog';
import { countDiffLines, DiffView } from './DiffView';
import { IconButton } from './IconButton';
import { ScrollableRegion } from './ScrollableRegion';
import { AccessibleDialog } from './ui/AccessibleDialog';
import { getTabId, getTabPanelId, TabBar } from './ui/TabBar';
import { MarkdownMessage } from './MarkdownMessage';

export type ToolTab = 'git' | 'search' | 'btw' | 'subagents' | 'artifacts';

export interface BtwEntry {
  q: string;
  a: string;
  ts?: string;
}

export interface LiveDelegationInfo {
  id: string;
  name: string;
  status: string;
  toolCallId?: string;
}

interface SessionToolsDrawerProps {
  client: GatewayClient;
  sessionId: string;
  initialTab?: ToolTab;
  initialSearchQuery?: string;
  initialBtwQuestion?: string;
  currentModel?: string | null;
  btwHistory?: BtwEntry[];
  onAddBtwEntry?: (entry: BtwEntry) => void;
  liveDelegations?: LiveDelegationInfo[];
  onJumpToTool?: (toolCallId: string) => void;
  onInsertToComposer?: (text: string) => void;
  onSendPrompt?: (text: string) => void;
  onClose: () => void;
}

export function SessionToolsDrawer({
  client,
  sessionId,
  initialTab = 'git',
  initialSearchQuery = '',
  initialBtwQuestion = '',
  currentModel,
  btwHistory: btwHistoryProp,
  onAddBtwEntry,
  liveDelegations = [],
  onJumpToTool,
  onInsertToComposer,
  onSendPrompt,
  onClose,
}: SessionToolsDrawerProps) {
  const [tab, setTab] = useState<ToolTab>(initialTab);

  // Git state
  const [gitScope, setGitScope] = useState<'uncommitted' | 'branch'>('uncommitted');
  const [git, setGit] = useState<GitChangesResponse | null>(null);
  const [gitLoading, setGitLoading] = useState(false);
  const [commitMsg, setCommitMsg] = useState('');
  const [commitAmend, setCommitAmend] = useState(false);
  const [gitStatusMsg, setGitStatusMsg] = useState<string | null>(null);
  const [expandedGitFiles, setExpandedGitFiles] = useState<Record<string, boolean>>({});
  const { confirm: confirmGit, dialog: gitConfirmDialog } = useConfirmDialog();

  // Search state
  const [searchQ, setSearchQ] = useState(initialSearchQuery);
  const [searchHits, setSearchHits] = useState<WorkspaceSearchHit[]>([]);
  const [searchTruncated, setSearchTruncated] = useState(false);
  const [searchLoading, setSearchLoading] = useState(false);
  const [searchError, setSearchError] = useState<string | null>(null);
  const searchSeqRef = useRef(0);

  // /btw state
  const [btwInput, setBtwInput] = useState(initialBtwQuestion);
  const [localBtwHistory, setLocalBtwHistory] = useState<BtwEntry[]>([]);
  const btwHistory = btwHistoryProp ?? localBtwHistory;
  const [btwLoading, setBtwLoading] = useState(false);
  const [copiedIdx, setCopiedIdx] = useState<string | null>(null);

  // Subagents state
  const [subagents, setSubagents] = useState<SubagentItem[]>([]);
  const [subagentsLoading, setSubagentsLoading] = useState(false);
  const [subagentsError, setSubagentsError] = useState<string | null>(null);
  const [selectedSubagent, setSelectedSubagent] = useState<SubagentTranscriptResponse | null>(null);

  // Artifacts state
  const [artifacts, setArtifacts] = useState<ArtifactItem[]>([]);
  const [artifactsLoading, setArtifactsLoading] = useState(false);
  const [artifactsError, setArtifactsError] = useState<string | null>(null);
  const [imageZoomed, setImageZoomed] = useState(false);
  const [selectedArtifact, setSelectedArtifact] = useState<{
    path: string;
    preview: ArtifactPreviewResult;
  } | null>(null);

  // Revoke any Blob image URL when switching or unmounting
  useEffect(() => {
    return () => {
      if (selectedArtifact?.preview.kind === 'image') {
        URL.revokeObjectURL(selectedArtifact.preview.content);
      }
    };
  }, [selectedArtifact]);

  async function loadGit(scope = gitScope) {
    setGitLoading(true);
    setGitStatusMsg(null);
    try {
      const res = await client.getGitChanges(sessionId, scope);
      setGit(res);
    } catch (err) {
      setGitStatusMsg(err instanceof Error ? err.message : 'Failed to load git status');
    } finally {
      setGitLoading(false);
    }
  }

  async function loadSubagents() {
    setSubagentsLoading(true);
    setSubagentsError(null);
    try {
      const res = await client.listSubagents(sessionId);
      setSubagents(res.items || []);
    } catch (err) {
      setSubagents([]);
      setSubagentsError(formatUserError(err, 'Unable to load subagents for this session.'));
    } finally {
      setSubagentsLoading(false);
    }
  }

  async function loadArtifacts() {
    setArtifactsLoading(true);
    setArtifactsError(null);
    try {
      const res = await client.listArtifacts(sessionId);
      setArtifacts(res.items || []);
    } catch (err) {
      setArtifacts([]);
      setArtifactsError(formatUserError(err, 'Unable to load session artifacts.'));
    } finally {
      setArtifactsLoading(false);
    }
  }

  useEffect(() => {
    if (tab === 'git') void loadGit(gitScope);
    if (tab === 'subagents') void loadSubagents();
    if (tab === 'artifacts') void loadArtifacts();
  }, [tab, sessionId, gitScope]);

  // Debounced live workspace search
  useEffect(() => {
    if (tab !== 'search') return;
    const q = searchQ.trim();
    if (!q) {
      searchSeqRef.current += 1;
      setSearchHits([]);
      setSearchTruncated(false);
      setSearchError(null);
      setSearchLoading(false);
      return;
    }
    const timer = window.setTimeout(() => {
      void runSearch(q);
    }, 250);
    return () => window.clearTimeout(timer);
  }, [tab, searchQ, sessionId]);

  async function runSearch(q: string) {
    const seq = ++searchSeqRef.current;
    setSearchLoading(true);
    setSearchError(null);
    try {
      const res = await client.searchWorkspaceCode(sessionId, q, 100);
      if (seq !== searchSeqRef.current) return;
      setSearchHits(res.items || res.matches || []);
      setSearchTruncated(Boolean(res.truncated));
    } catch (err) {
      if (seq !== searchSeqRef.current) return;
      setSearchHits([]);
      setSearchTruncated(false);
      setSearchError(formatUserError(err, 'Workspace search failed.'));
    } finally {
      if (seq === searchSeqRef.current) {
        setSearchLoading(false);
      }
    }
  }

  async function handleGitAction(fn: () => Promise<unknown>, okMsg: string) {
    setGitStatusMsg(null);
    try {
      await fn();
      setGitStatusMsg(okMsg);
      await loadGit(gitScope);
    } catch (err) {
      setGitStatusMsg(err instanceof Error ? err.message : 'Git action failed');
    }
  }

  async function handleSearch(e: React.SyntheticEvent<HTMLFormElement>) {
    e.preventDefault();
    if (!searchQ.trim()) return;
    await runSearch(searchQ.trim());
  }

  async function submitBtwQuestion(question: string) {
    const q = question.trim();
    if (!q || btwLoading) return;
    setBtwLoading(true);
    setBtwInput('');
    try {
      const res = await client.askBtw(sessionId, q, currentModel || undefined);
      const ans = res.answer || res.text || res.output || '(no response)';
      const entry: BtwEntry = { q, a: ans, ts: new Date().toISOString() };
      if (onAddBtwEntry) onAddBtwEntry(entry);
      else setLocalBtwHistory((prev) => [...prev, entry]);
    } catch (err) {
      const entry: BtwEntry = {
        q,
        a: `Error: ${err instanceof Error ? err.message : 'Request failed'}`,
        ts: new Date().toISOString(),
      };
      if (onAddBtwEntry) onAddBtwEntry(entry);
      else setLocalBtwHistory((prev) => [...prev, entry]);
    } finally {
      setBtwLoading(false);
    }
  }

  async function handleBtw(e: React.SyntheticEvent<HTMLFormElement>) {
    e.preventDefault();
    await submitBtwQuestion(btwInput);
  }

  async function openArtifact(art: ArtifactItem) {
    const isImage =
      art.mime_type?.startsWith('image/') ||
      /\.(png|jpe?g|gif|webp|svg|bmp)$/i.test(art.path);
    setImageZoomed(false);
    try {
      const preview = await client.getArtifactPreview(sessionId, art.path, { raw: isImage });
      setSelectedArtifact({ path: art.path, preview });
    } catch (err) {
      setSelectedArtifact({
        path: art.path,
        preview: {
          kind: 'text',
          content: `Failed to load artifact: ${err instanceof Error ? err.message : 'error'}`,
          mimeType: 'text/plain',
          sizeBytes: 0,
        },
      });
    }
  }

  async function openSubagent(childId: string) {
    try {
      const tr = await client.getSubagentTranscript(sessionId, childId, 100);
      setSelectedSubagent(tr);
    } catch {
      setSelectedSubagent(null);
    }
  }

  async function copyText(key: string, text: string) {
    try {
      await navigator.clipboard.writeText(text);
      setCopiedIdx(key);
      window.setTimeout(() => setCopiedIdx(null), 1500);
    } catch {
      // ignore
    }
  }

  const allFiles = git?.files || [
    ...(git?.staged || []).map((f) => ({ ...f, staged: true })),
    ...(git?.unstaged || []).map((f) => ({ ...f, unstaged: true })),
    ...(git?.untracked || []).map((f) => ({ ...f, status: 'untracked', unstaged: true })),
  ];

  // Group artifacts by parent directory
  const groupedArtifacts = useMemo(() => {
    const groups = new Map<string, ArtifactItem[]>();
    for (const art of artifacts) {
      const idx = art.path.lastIndexOf('/');
      const dir = idx >= 0 ? art.path.slice(0, idx) : 'Root';
      const arr = groups.get(dir) || [];
      arr.push(art);
      groups.set(dir, arr);
    }
    return Array.from(groups.entries());
  }, [artifacts]);

  const tabIdPrefix = useId();

  return (
    <>
      <AccessibleDialog
        onClose={onClose}
        variant="drawer"
        ariaLabel="Session Tools"
        backdropClassName="fixed inset-0 z-40 bg-black/60 flex justify-end"
        panelClassName="w-full max-w-xl h-full bg-stratum-base border-l border-hairline flex flex-col"
      >
        {/* Header */}
        <div className="flex items-center justify-between gap-2 px-3 sm:px-4 py-3 border-b border-hairline">
          <TabBar
            idPrefix={tabIdPrefix}
            ariaLabel="Session tools"
            activeId={tab}
            onChange={setTab}
            className="inline-flex rounded-[6px] bg-stratum-well border border-hairline p-0.5 overflow-x-auto"
            tabClassName="px-2 py-1.5 rounded-[4px] text-[11px] font-mono inline-flex items-center gap-1 shrink-0"
            items={(
              [
                ['git', 'Git', GitBranch],
                ['search', 'Search', Search],
                ['btw', '/btw', MessageSquarePlus],
                ['subagents', 'Subagents', Bot],
                ['artifacts', 'Artifacts', FileCode2],
              ] as const
            ).map(([id, label, Icon]) => ({
              id,
              label,
              icon: <Icon className="w-3.5 h-3.5" aria-hidden="true" />,
            }))}
          />

          <IconButton
            size="md"
            onClick={onClose}
            label="Close drawer"
            className="w-9 h-9 rounded-full text-ink-secondary hover:text-ink-primary hover:bg-stratum-raised shrink-0"
          >
            <X className="w-4 h-4" />
          </IconButton>
        </div>

        {/* Body */}
        <div className="flex-1 overflow-y-auto p-4 space-y-4">
          {tab === 'git' && (
            <div
              role="tabpanel"
              id={getTabPanelId(tabIdPrefix, 'git')}
              aria-labelledby={getTabId(tabIdPrefix, 'git')}
              className="space-y-4"
            >
              <div className="flex flex-wrap items-center justify-between gap-2">
                <div className="flex flex-wrap items-center gap-2">
                  <div
                    role="group"
                    aria-label="Git diff scope"
                    className="inline-flex rounded-[6px] bg-stratum-well border border-hairline p-0.5 text-[10.5px] font-mono"
                  >
                    <button
                      type="button"
                      aria-pressed={gitScope === 'uncommitted'}
                      onClick={() => setGitScope('uncommitted')}
                      className={`px-2 py-1 rounded-[4px] ${
                        gitScope === 'uncommitted'
                          ? 'bg-signal-cyan-dim text-signal-cyan'
                          : 'text-ink-muted hover:text-ink-primary'
                      }`}
                    >
                      Working Tree
                    </button>
                    <button
                      type="button"
                      aria-pressed={gitScope === 'branch'}
                      onClick={() => setGitScope('branch')}
                      className={`px-2 py-1 rounded-[4px] ${
                        gitScope === 'branch'
                          ? 'bg-signal-cyan-dim text-signal-cyan'
                          : 'text-ink-muted hover:text-ink-primary'
                      }`}
                    >
                      Branch Diff
                    </button>
                  </div>
                  {git?.branch && (
                    <span className="text-xs font-mono text-signal-cyan inline-flex items-center gap-1.5">
                      {git.branch}
                      {((git.ahead || 0) > 0 || (git.behind || 0) > 0) && (
                        <span className="text-[10.5px] text-ink-secondary tnum">
                          ↑{git.ahead || 0} · ↓{git.behind || 0}
                        </span>
                      )}
                    </span>
                  )}
                  {gitScope === 'branch' && git?.base_ref && (
                    <span className="text-[10.5px] font-mono text-ink-muted">
                      vs {git.base_ref}
                    </span>
                  )}
                </div>
                <button
                  type="button"
                  onClick={() => void loadGit(gitScope)}
                  className="inline-flex items-center gap-1 text-xs font-mono text-ink-secondary hover:text-ink-primary"
                >
                  <RefreshCw className={`w-3.5 h-3.5 ${gitLoading ? 'animate-spin' : ''}`} /> Refresh
                </button>
              </div>

              {gitScope === 'uncommitted' && git?.is_git_repo !== false && allFiles.length > 0 && (
                <div className="flex flex-wrap gap-1.5">
                  <button
                    type="button"
                    onClick={() =>
                      void handleGitAction(
                        () => client.stageGitPath(sessionId, '.'),
                        'Staged all changes'
                      )
                    }
                    className="h-7 px-2.5 rounded-full bg-signal-cyan-dim text-signal-cyan text-[11px] font-mono"
                  >
                    Stage all
                  </button>
                  <button
                    type="button"
                    onClick={() =>
                      void handleGitAction(
                        () => client.unstageGitPath(sessionId, '.'),
                        'Unstaged all changes'
                      )
                    }
                    className="h-7 px-2.5 rounded-full bg-stratum-raised border border-hairline text-ink-secondary hover:text-ink-primary text-[11px] font-mono"
                  >
                    Unstage all
                  </button>
                </div>
              )}

              {gitStatusMsg && (
                <div className="rounded-[10px] bg-stratum-raised border border-hairline px-3 py-2 text-xs font-mono text-ink-secondary">
                  {gitStatusMsg}
                </div>
              )}

              {git?.is_git_repo === false ? (
                <div className="rounded-xl bg-chassis-void border border-hairline p-5 text-center text-xs text-ink-muted">
                  This workspace is not a Git repository.
                </div>
              ) : allFiles.length === 0 ? (
                <div className="text-xs text-ink-muted py-6 text-center">
                  {gitLoading ? 'Inspecting repository…' : 'No changes in selected scope.'}
                </div>
              ) : (
                <div className="space-y-2.5">
                  {allFiles.map((f, idx) => {
                    const key = `${f.path}-${idx}`;
                    const counts =
                      f.additions != null || f.deletions != null
                        ? { additions: f.additions || 0, deletions: f.deletions || 0 }
                        : countDiffLines(f.diff);
                    const canStage = !f.staged || Boolean(f.unstaged);
                    const canUnstage = Boolean(f.staged);
                    const diffOpen = expandedGitFiles[key] !== false;

                    return (
                      <div
                        key={key}
                        className="rounded-xl bg-chassis-void border border-hairline p-3 space-y-2"
                      >
                        <div className="flex flex-wrap items-center justify-between gap-2">
                          <button
                            type="button"
                            onClick={() =>
                              setExpandedGitFiles((prev) => ({
                                ...prev,
                                [key]: !diffOpen,
                              }))
                            }
                            className="flex items-center gap-1.5 min-w-0 text-left"
                          >
                            {f.diff ? (
                              diffOpen ? (
                                <ChevronDown className="w-3.5 h-3.5 text-ink-muted shrink-0" />
                              ) : (
                                <ChevronRight className="w-3.5 h-3.5 text-ink-muted shrink-0" />
                              )
                            ) : null}
                            <span className="text-xs font-mono text-ink-primary truncate">
                              {f.path}
                            </span>
                            {(counts.additions > 0 || counts.deletions > 0) && (
                              <span className="text-[10.5px] font-mono tnum shrink-0">
                                <span className="text-signal-emerald">+{counts.additions}</span>{' '}
                                <span className="text-signal-crimson">-{counts.deletions}</span>
                              </span>
                            )}
                          </button>

                          <div className="flex flex-wrap items-center gap-1.5 shrink-0">
                            {f.staged && (
                              <span className="text-[9.5px] font-mono px-1.5 py-0.5 rounded bg-signal-emerald-dim text-signal-emerald uppercase">
                                STAGED
                              </span>
                            )}
                            <span className="text-[10px] font-mono px-1.5 py-0.5 rounded bg-stratum-raised text-ink-secondary uppercase">
                              {f.status}
                            </span>
                            {onInsertToComposer && (
                              <button
                                type="button"
                                onClick={() => {
                                  const snippet = f.diff
                                    ? `Regarding \`${f.path}\`:\n\`\`\`diff\n${f.diff.slice(0, 1500)}\n\`\`\`\n`
                                    : `Regarding \`${f.path}\`: `;
                                  onInsertToComposer(snippet);
                                  onClose();
                                }}
                                className="text-[11px] font-mono px-2 py-0.5 rounded bg-stratum-raised border border-hairline text-ink-secondary hover:text-signal-cyan inline-flex items-center gap-1"
                              >
                                <Quote className="w-3 h-3" /> Comment
                              </button>
                            )}
                            {gitScope === 'uncommitted' && (
                              <>
                                {canStage && (
                                  <button
                                    type="button"
                                    onClick={() =>
                                      void handleGitAction(
                                        () => client.stageGitPath(sessionId, f.path),
                                        `Staged ${f.path}`
                                      )
                                    }
                                    className="text-[11px] font-mono px-2 py-0.5 rounded bg-signal-cyan-dim text-signal-cyan"
                                  >
                                    Stage
                                  </button>
                                )}
                                {canUnstage && (
                                  <button
                                    type="button"
                                    onClick={() =>
                                      void handleGitAction(
                                        () => client.unstageGitPath(sessionId, f.path),
                                        `Unstaged ${f.path}`
                                      )
                                    }
                                    className="text-[11px] font-mono px-2 py-0.5 rounded bg-stratum-raised text-ink-primary hover:border-hairline-strong border border-hairline"
                                  >
                                    Unstage
                                  </button>
                                )}
                                <button
                                  type="button"
                                  onClick={() =>
                                    confirmGit({
                                      title: `Discard changes in ${f.path}?`,
                                      message:
                                        'This will permanently revert local modifications to this file.',
                                      confirmLabel: 'Discard',
                                      destructive: true,
                                      onConfirm: () =>
                                        void handleGitAction(
                                          () => client.discardGitPath(sessionId, f.path),
                                          `Discarded ${f.path}`
                                        ),
                                    })
                                  }
                                  className="text-[11px] font-mono px-2 py-0.5 rounded bg-signal-crimson-dim text-signal-crimson"
                                >
                                  Discard
                                </button>
                              </>
                            )}
                          </div>
                        </div>
                        {f.diff && diffOpen && <DiffView diffText={f.diff} filename={f.path} compact />}
                      </div>
                    );
                  })}
                </div>
              )}

              {git?.diff && <DiffView diffText={git.diff} />}

              {gitScope === 'uncommitted' && git?.is_git_repo !== false && (
                <div className="pt-3 border-t border-hairline space-y-2">
                  <FormField label="Commit message" hideLabel>
                    {(field) => (
                      <input
                        {...field}
                        type="text"
                        value={commitMsg}
                        onChange={(e) => setCommitMsg(e.target.value)}
                        placeholder="Commit message…"
                        className="w-full h-10 rounded-[10px] bg-stratum-well border border-hairline px-3 text-xs text-ink-primary placeholder:text-ink-muted"
                      />
                    )}
                  </FormField>
                  <div className="flex flex-wrap items-center justify-between gap-2">
                    <div className="flex gap-2">
                      <button
                        type="button"
                        disabled={!commitMsg.trim()}
                        onClick={() =>
                          void handleGitAction(async () => {
                            await client.commitGitChanges(sessionId, commitMsg.trim(), commitAmend);
                            setCommitMsg('');
                            setCommitAmend(false);
                          }, 'Committed changes')
                        }
                        className="h-9 px-4 rounded-full bg-signal-cyan text-ink-inverse text-xs font-semibold disabled:opacity-40"
                      >
                        Commit
                      </button>
                      <button
                        type="button"
                        onClick={() =>
                          confirmGit({
                            title: 'Push commits to remote?',
                            message: `Push branch "${git?.branch || 'current'}" to its configured remote?`,
                            confirmLabel: 'Push',
                            onConfirm: () =>
                              void handleGitAction(
                                () => client.pushGitChanges(sessionId),
                                'Pushed to remote'
                              ),
                          })
                        }
                        className="h-9 px-4 rounded-full bg-stratum-raised border border-hairline text-xs text-ink-primary"
                      >
                        Push
                      </button>
                    </div>
                    <label className="flex items-center gap-1.5 text-xs font-mono text-ink-secondary cursor-pointer">
                      <input
                        type="checkbox"
                        checked={commitAmend}
                        onChange={(e) => setCommitAmend(e.target.checked)}
                        className="accent-signal-cyan"
                      />
                      --amend
                    </label>
                  </div>
                </div>
              )}
            </div>
          )}

          {tab === 'search' && (
            <div
              role="tabpanel"
              id={getTabPanelId(tabIdPrefix, 'search')}
              aria-labelledby={getTabId(tabIdPrefix, 'search')}
              className="space-y-3"
            >
              <form onSubmit={handleSearch} className="flex gap-2">
                <FormField label="Search workspace code" hideLabel>
                  {(field) => (
                    <input
                      {...field}
                      type="text"
                      value={searchQ}
                      onChange={(e) => setSearchQ(e.target.value)}
                      placeholder="ripgrep workspace code…"
                      className="flex-1 h-10 rounded-[10px] bg-stratum-well border border-hairline px-3 font-mono text-xs text-ink-primary placeholder:text-ink-muted"
                    />
                  )}
                </FormField>
                <button
                  type="submit"
                  disabled={searchLoading || !searchQ.trim()}
                  className="h-10 px-4 rounded-full bg-signal-cyan text-ink-inverse text-xs font-semibold"
                >
                  {searchLoading ? <Loader2 className="w-4 h-4 animate-spin" /> : 'Search'}
                </button>
              </form>
              {searchQ.trim() && !searchLoading && !searchError && (
                <div className="text-[11px] font-mono text-ink-muted tnum">
                  {searchHits.length} {searchHits.length === 1 ? 'match' : 'matches'}
                  {searchTruncated ? ' (truncated)' : ''}
                  {onInsertToComposer && searchHits.length > 0 ? ' · Click a match to quote' : ''}
                </div>
              )}
              {searchQ.trim() && searchError && !searchLoading ? (
                <div
                  role="alert"
                  className="rounded-xl bg-stratum-base border border-signal-crimson/40 p-5 text-center space-y-3"
                >
                  <div className="w-9 h-9 mx-auto rounded-full bg-signal-crimson-dim border border-signal-crimson/35 flex items-center justify-center">
                    <AlertTriangle className="w-4 h-4 text-signal-crimson" />
                  </div>
                  <div className="space-y-1">
                    <p className="text-xs font-semibold text-ink-primary">Workspace search failed</p>
                    <p className="text-xs text-ink-secondary">{searchError}</p>
                  </div>
                  <button
                    type="button"
                    onClick={() => void runSearch(searchQ.trim())}
                    className="h-8 px-4 rounded-full bg-signal-cyan text-ink-inverse text-xs font-semibold inline-flex items-center gap-1.5"
                  >
                    <RefreshCw className="w-3.5 h-3.5" /> Retry
                  </button>
                </div>
              ) : (
                <div className="space-y-1.5">
                  {searchHits.map((hit, idx) => (
                    <button
                      key={`${hit.path}:${hit.line}:${idx}`}
                      type="button"
                      onClick={() => {
                        if (!onInsertToComposer) return;
                        onInsertToComposer(`@${hit.path}:${hit.line}\n> ${hit.text.trim()}\n`);
                        onClose();
                      }}
                      className="w-full text-left rounded-[10px] bg-stratum-well border border-hairline hover:border-signal-cyan/50 px-3 py-2 font-mono text-xs transition-colors"
                    >
                      <div className="text-signal-cyan text-[11px] tnum">
                        {hit.path}:{hit.line}
                      </div>
                      <div className="text-ink-secondary truncate mt-0.5">{hit.text}</div>
                    </button>
                  ))}
                  {!searchLoading && searchQ.trim() && searchHits.length === 0 && (
                    <p className="text-xs text-ink-muted text-center py-6">No matches found.</p>
                  )}
                </div>
              )}
            </div>
          )}

          {tab === 'btw' && (
            <div
              role="tabpanel"
              id={getTabPanelId(tabIdPrefix, 'btw')}
              aria-labelledby={getTabId(tabIdPrefix, 'btw')}
              className="flex flex-col h-full space-y-3"
            >
              <p className="text-xs text-ink-secondary">
                Ask a non-blocking side question about this workspace without interrupting the main chat turn.
              </p>
              <form onSubmit={handleBtw} className="flex gap-2">
                <FormField label="Quick side question" hideLabel>
                  {(field) => (
                    <input
                      {...field}
                      type="text"
                      value={btwInput}
                      onChange={(e) => setBtwInput(e.target.value)}
                      placeholder="Quick side question…"
                      className="flex-1 h-10 rounded-[10px] bg-stratum-well border border-hairline px-3 text-xs text-ink-primary placeholder:text-ink-muted"
                    />
                  )}
                </FormField>
                <button
                  type="submit"
                  disabled={btwLoading || !btwInput.trim()}
                  className="h-10 px-4 rounded-full bg-signal-cyan text-ink-inverse text-xs font-semibold inline-flex items-center gap-1"
                >
                  {btwLoading ? (
                    <Loader2 className="w-3.5 h-3.5 animate-spin" />
                  ) : (
                    <Send className="w-3.5 h-3.5" />
                  )}
                </button>
              </form>
              <div className="space-y-3">
                {btwHistory.map((item, idx) => (
                  <div
                    key={idx}
                    className="rounded-xl bg-chassis-void border border-hairline p-3 space-y-2"
                  >
                    <div className="flex items-center justify-between gap-2">
                      <div className="text-xs font-medium text-signal-cyan">{item.q}</div>
                      <div className="flex items-center gap-1.5 shrink-0">
                        <button
                          type="button"
                          onClick={() => void copyText(`btw-${idx}`, item.a)}
                          className="text-[10.5px] font-mono text-ink-secondary hover:text-ink-primary inline-flex items-center gap-1"
                        >
                          {copiedIdx === `btw-${idx}` ? (
                            <Check className="w-3 h-3 text-signal-emerald" />
                          ) : (
                            <Copy className="w-3 h-3" />
                          )}
                          Copy
                        </button>
                        {onInsertToComposer && (
                          <button
                            type="button"
                            onClick={() => {
                              onInsertToComposer(`> **Side Q:** ${item.q}\n> ${item.a}\n\n`);
                              onClose();
                            }}
                            className="text-[10.5px] font-mono text-signal-cyan hover:underline inline-flex items-center gap-1"
                          >
                            <Quote className="w-3 h-3" /> Quote
                          </button>
                        )}
                      </div>
                    </div>
                    <MarkdownMessage content={item.a} />
                  </div>
                ))}
              </div>
            </div>
          )}

          {tab === 'subagents' && (
            <div
              role="tabpanel"
              id={getTabPanelId(tabIdPrefix, 'subagents')}
              aria-labelledby={getTabId(tabIdPrefix, 'subagents')}
              className="space-y-3"
            >
              <div className="flex items-center justify-between">
                <span className="text-[11px] font-mono uppercase tracking-wider text-ink-muted">
                  Swarm &amp; Subagents
                </span>
                <button
                  type="button"
                  onClick={() => void loadSubagents()}
                  className="inline-flex items-center gap-1 text-xs font-mono text-ink-secondary hover:text-ink-primary"
                >
                  <RefreshCw className={`w-3.5 h-3.5 ${subagentsLoading ? 'animate-spin' : ''}`} /> Refresh
                </button>
              </div>

              {liveDelegations.length > 0 && !selectedSubagent && (
                <div className="space-y-1.5">
                  <div className="text-[10px] font-mono uppercase tracking-wider text-signal-violet">
                    Live Delegations
                  </div>
                  {liveDelegations.map((w) => (
                    <div
                      key={w.id}
                      className="rounded-xl bg-chassis-void border border-signal-violet/40 px-3 py-2 flex items-center justify-between gap-2"
                    >
                      <button
                        type="button"
                        onClick={() => {
                          if (w.toolCallId && onJumpToTool) {
                            onJumpToTool(w.toolCallId);
                            onClose();
                          }
                        }}
                        className="min-w-0 text-left flex-1"
                      >
                        <div className="text-xs font-medium text-ink-primary truncate">{w.name}</div>
                        <div className="text-[10px] font-mono text-signal-violet uppercase">
                          {w.status}
                        </div>
                      </button>
                      {onInsertToComposer && (
                        <button
                          type="button"
                          onClick={() => {
                            onInsertToComposer(`@${w.name} `);
                            onClose();
                          }}
                          className="px-2 py-1 rounded-full bg-stratum-raised border border-hairline text-[10.5px] font-mono text-signal-cyan inline-flex items-center gap-1 shrink-0"
                        >
                          <AtSign className="w-3 h-3" /> Mention
                        </button>
                      )}
                    </div>
                  ))}
                </div>
              )}

              {selectedSubagent ? (
                <div className="space-y-2.5">
                  <div className="flex items-center justify-between gap-2">
                    <div className="min-w-0">
                      <div className="text-xs font-semibold text-ink-primary truncate">
                        {selectedSubagent.title}
                      </div>
                      <div className="text-[10.5px] font-mono text-signal-cyan">
                        {selectedSubagent.agent_name} · {selectedSubagent.status}
                      </div>
                    </div>
                    <div className="flex items-center gap-2 shrink-0">
                      {onInsertToComposer && (
                        <button
                          type="button"
                          onClick={() => {
                            onInsertToComposer(`@${selectedSubagent.agent_name} `);
                            onClose();
                          }}
                          className="px-2.5 py-1 rounded-full bg-signal-cyan-dim text-signal-cyan text-[10.5px] font-mono"
                        >
                          @{selectedSubagent.agent_name}
                        </button>
                      )}
                      <button
                        type="button"
                        onClick={() => setSelectedSubagent(null)}
                        className="text-xs font-mono text-ink-secondary hover:text-ink-primary"
                      >
                        Back to list
                      </button>
                    </div>
                  </div>
                  <div className="space-y-2 max-h-[70vh] overflow-y-auto">
                    {selectedSubagent.entries.length === 0 ? (
                      <p className="text-xs text-ink-muted py-4 text-center">
                        No transcript entries recorded yet.
                      </p>
                    ) : (
                      selectedSubagent.entries.map((ent) => (
                        <div
                          key={ent.index}
                          className="rounded-xl bg-chassis-void border border-hairline p-3 space-y-1"
                        >
                          <div className="flex items-center justify-between gap-2 text-[10px] font-mono">
                            <span className="uppercase text-signal-violet">{ent.role}</span>
                            {ent.ts && (
                              <span className="text-ink-muted">{formatRelativeTime(ent.ts)}</span>
                            )}
                          </div>
                          <div className="text-xs text-ink-primary whitespace-pre-wrap break-words">
                            {ent.text}
                          </div>
                        </div>
                      ))
                    )}
                  </div>
                </div>
              ) : subagentsLoading ? (
                <div className="py-8 flex justify-center">
                  <Loader2 className="w-5 h-5 animate-spin text-signal-cyan" />
                </div>
              ) : subagentsError ? (
                <div
                  role="alert"
                  className="rounded-xl bg-stratum-base border border-signal-crimson/40 p-5 text-center space-y-3"
                >
                  <div className="w-9 h-9 mx-auto rounded-full bg-signal-crimson-dim border border-signal-crimson/35 flex items-center justify-center">
                    <AlertTriangle className="w-4 h-4 text-signal-crimson" />
                  </div>
                  <div className="space-y-1">
                    <p className="text-xs font-semibold text-ink-primary">Unable to load subagents</p>
                    <p className="text-xs text-ink-secondary">{subagentsError}</p>
                  </div>
                  <button
                    type="button"
                    onClick={() => void loadSubagents()}
                    className="h-8 px-4 rounded-full bg-signal-cyan text-ink-inverse text-xs font-semibold inline-flex items-center gap-1.5"
                  >
                    <RefreshCw className="w-3.5 h-3.5" /> Retry
                  </button>
                </div>
              ) : subagents.length === 0 ? (
                <p className="text-xs text-ink-muted text-center py-6">
                  No child subagents or swarm workers spawned in this session.
                </p>
              ) : (
                <div className="space-y-2">
                  {subagents.map((sub) => (
                    <div
                      key={sub.conversation_id}
                      className="rounded-xl bg-chassis-void border border-hairline hover:border-hairline-strong p-3 space-y-1.5"
                    >
                      <button
                        type="button"
                        onClick={() => void openSubagent(sub.conversation_id)}
                        className="w-full text-left space-y-1"
                      >
                        <div className="flex items-center justify-between gap-2">
                          <span className="text-xs font-semibold text-ink-primary truncate">
                            {sub.title}
                          </span>
                          <span className="text-[10px] font-mono uppercase px-1.5 py-0.5 rounded bg-stratum-raised text-signal-cyan shrink-0">
                            {sub.status}
                          </span>
                        </div>
                        <p className="text-xs text-ink-secondary line-clamp-2">{sub.preview}</p>
                      </button>
                      <div className="flex items-center justify-between gap-2 pt-1 border-t border-hairline">
                        <span className="text-[10.5px] font-mono text-ink-muted tnum">
                          {sub.step_count} steps · {formatRelativeTime(sub.last_modified_time)}
                        </span>
                        {onInsertToComposer && (
                          <button
                            type="button"
                            onClick={() => {
                              onInsertToComposer(`@${sub.agent_name} `);
                              onClose();
                            }}
                            className="text-[10.5px] font-mono text-signal-cyan hover:underline inline-flex items-center gap-1"
                          >
                            <AtSign className="w-3 h-3" /> Mention
                          </button>
                        )}
                      </div>
                    </div>
                  ))}
                </div>
              )}
            </div>
          )}

          {tab === 'artifacts' && (
            <div
              role="tabpanel"
              id={getTabPanelId(tabIdPrefix, 'artifacts')}
              aria-labelledby={getTabId(tabIdPrefix, 'artifacts')}
              className="space-y-3"
            >
              {selectedArtifact ? (
                <div className="space-y-2.5">
                  <div className="flex flex-wrap items-center justify-between gap-2">
                    <div className="flex items-center gap-2 min-w-0">
                      <span className="text-xs font-mono text-signal-cyan truncate">
                        {selectedArtifact.path}
                      </span>
                      {selectedArtifact.preview.redacted && (
                        <span className="shrink-0 inline-flex items-center gap-1 px-2 py-0.5 rounded-full bg-signal-violet-dim text-signal-violet text-[10px] font-mono">
                          <Shield className="w-3 h-3" /> Redacted
                        </span>
                      )}
                    </div>
                    <button
                      type="button"
                      onClick={() => setSelectedArtifact(null)}
                      className="text-xs font-mono text-ink-secondary hover:text-ink-primary shrink-0"
                    >
                      Back to list
                    </button>
                  </div>

                  {selectedArtifact.preview.kind === 'image' ? (
                    <div className="space-y-2">
                      <div className="flex justify-end">
                        <button
                          type="button"
                          onClick={() => setImageZoomed((z) => !z)}
                          className="h-7 px-2.5 rounded-full bg-stratum-raised border border-hairline text-[11px] font-mono text-ink-secondary hover:text-ink-primary inline-flex items-center gap-1"
                        >
                          {imageZoomed ? (
                            <>
                              <ZoomOut className="w-3.5 h-3.5" /> Fit
                            </>
                          ) : (
                            <>
                              <ZoomIn className="w-3.5 h-3.5" /> Zoom 2x
                            </>
                          )}
                        </button>
                      </div>
                      <ScrollableRegion
                        label={`Artifact image preview: ${selectedArtifact.path}`}
                        className="rounded-[10px] bg-stratum-well border border-hairline p-3 overflow-auto max-h-[65vh] flex justify-center"
                      >
                        <img
                          src={selectedArtifact.preview.content}
                          alt={selectedArtifact.path}
                          className={
                            imageZoomed
                              ? 'max-w-none w-[200%] rounded'
                              : 'max-h-[60vh] rounded object-contain'
                          }
                        />
                      </ScrollableRegion>
                    </div>
                  ) : (
                    <>
                      <div className="flex flex-wrap gap-1.5">
                        <button
                          type="button"
                          onClick={() =>
                            void copyText('artifact', selectedArtifact.preview.content)
                          }
                          className="h-7 px-2.5 rounded-full bg-stratum-raised border border-hairline text-[11px] font-mono text-ink-secondary hover:text-ink-primary inline-flex items-center gap-1"
                        >
                          {copiedIdx === 'artifact' ? (
                            <Check className="w-3 h-3 text-signal-emerald" />
                          ) : (
                            <Copy className="w-3 h-3" />
                          )}
                          Copy
                        </button>
                        {onInsertToComposer && (
                          <button
                            type="button"
                            onClick={() => {
                              const excerpt = selectedArtifact.preview.content.slice(0, 600);
                              onInsertToComposer(
                                `Feedback on artifact \`${selectedArtifact.path}\`:\n> ${excerpt
                                  .split('\n')
                                  .slice(0, 6)
                                  .join('\n> ')}\n\n`
                              );
                              onClose();
                            }}
                            className="h-7 px-2.5 rounded-full bg-stratum-raised border border-hairline text-[11px] font-mono text-signal-cyan inline-flex items-center gap-1"
                          >
                            <Quote className="w-3 h-3" /> Feedback
                          </button>
                        )}
                        {onSendPrompt && (
                          <button
                            type="button"
                            onClick={() => {
                              onSendPrompt(
                                `I approve the artifact \`${selectedArtifact.path}\`. Please proceed.`
                              );
                              onClose();
                            }}
                            className="h-7 px-2.5 rounded-full bg-signal-emerald-dim text-signal-emerald text-[11px] font-mono inline-flex items-center gap-1"
                          >
                            <CheckCircle2 className="w-3 h-3" /> Send approval
                          </button>
                        )}
                      </div>
                      <ScrollableRegion
                        as="pre"
                        label={`Artifact content: ${selectedArtifact.path}`}
                        className="rounded-[10px] bg-stratum-well border border-hairline p-3 font-mono text-xs text-ink-primary overflow-x-auto max-h-[65vh] whitespace-pre-wrap"
                      >
                        {selectedArtifact.preview.content}
                      </ScrollableRegion>
                    </>
                  )}
                </div>
              ) : artifactsLoading ? (
                <div className="py-8 flex justify-center">
                  <Loader2 className="w-5 h-5 animate-spin text-signal-cyan" />
                </div>
              ) : artifactsError ? (
                <div
                  role="alert"
                  className="rounded-xl bg-stratum-base border border-signal-crimson/40 p-5 text-center space-y-3"
                >
                  <div className="w-9 h-9 mx-auto rounded-full bg-signal-crimson-dim border border-signal-crimson/35 flex items-center justify-center">
                    <AlertTriangle className="w-4 h-4 text-signal-crimson" />
                  </div>
                  <div className="space-y-1">
                    <p className="text-xs font-semibold text-ink-primary">Unable to load artifacts</p>
                    <p className="text-xs text-ink-secondary">{artifactsError}</p>
                  </div>
                  <button
                    type="button"
                    onClick={() => void loadArtifacts()}
                    className="h-8 px-4 rounded-full bg-signal-cyan text-ink-inverse text-xs font-semibold inline-flex items-center gap-1.5"
                  >
                    <RefreshCw className="w-3.5 h-3.5" /> Retry
                  </button>
                </div>
              ) : artifacts.length === 0 ? (
                <p className="text-xs text-ink-muted text-center py-6">
                  No brain/ artifacts found for this session.
                </p>
              ) : (
                <div className="space-y-3">
                  {groupedArtifacts.map(([dir, items]) => (
                    <div key={dir} className="space-y-1.5">
                      <div className="text-[10.5px] font-mono uppercase tracking-wider text-ink-muted">
                        {dir}
                      </div>
                      {items.map((art) => (
                        <button
                          key={art.path}
                          type="button"
                          onClick={() => void openArtifact(art)}
                          className="w-full text-left rounded-[10px] bg-chassis-void border border-hairline hover:border-hairline-strong px-3 py-2.5 flex items-center justify-between gap-2"
                        >
                          <div className="min-w-0">
                            <div className="text-xs font-mono text-ink-primary truncate">
                              {art.path}
                            </div>
                            {art.mime_type && (
                              <div className="text-[10px] font-mono text-ink-muted">
                                {art.mime_type}
                              </div>
                            )}
                          </div>
                          <span className="text-[11px] font-mono text-ink-muted tnum shrink-0">
                            {formatBytes(art.size_bytes)}
                          </span>
                        </button>
                      ))}
                    </div>
                  ))}
                </div>
              )}
            </div>
          )}
        </div>
      </AccessibleDialog>

      {gitConfirmDialog}
    </>
  );
}
