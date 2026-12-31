import { useMemo, useState } from 'react';
import { FormField } from './ui/FormField';
import {
  AlertTriangle,
  Archive,
  ChevronDown,
  ChevronRight,
  Edit3,
  GitFork,
  LayoutList,
  Loader2,
  MessageSquare,
  MoreVertical,
  Pin,
  Play,
  Plus,
  Radar,
  RefreshCw,
  Search,
  StretchHorizontal,
  Trash2,
  X,
  Zap,
} from 'lucide-react';
import type { ExternalSession, SessionListItem } from '../api/types';
import { formatRelativeTime, formatReminderTarget, pathBasename, statusColorClass } from '../utils/format';
import { IconButton } from './IconButton';
import type { QuickNote } from './QuickNotesDrawer';

export type SessionScope = 'all' | 'live' | 'archived';

interface SessionsPanelProps {
  sessions: SessionListItem[];
  loading: boolean;
  error?: string | null;
  loadMoreError?: string | null;
  scope: SessionScope;
  searchQuery: string;
  selectedCwd: string;
  selectedSessionId: string | null;
  externalSessions: ExternalSession[];
  availableWorkspaces?: string[];
  totalSessions?: number;
  hasMore?: boolean;
  loadingMore?: boolean;
  compact?: boolean;
  onToggleCompact?: () => void;
  quickNotes?: QuickNote[];
  quickNotesCount?: number;
  searchInputRef?: React.RefObject<HTMLInputElement | null>;
  onOpenQuickNotes?: () => void;
  onStartChatFromNote?: (note: QuickNote) => void;
  onDismissQuickNote?: (id: string) => void;
  onScopeChange: (scope: SessionScope) => void;
  onSearchChange: (q: string) => void;
  onCwdChange: (cwd: string) => void;
  onRefresh: () => void;
  onLoadMore?: () => void;
  onSelectSession: (item: SessionListItem) => void;
  onNewSession: () => void;
  onRenameSession: (item: SessionListItem) => void;
  onForkSession?: (item: SessionListItem) => void;
  onTogglePin: (item: SessionListItem) => void;
  onToggleArchive: (item: SessionListItem) => void;
  onCloseSession: (item: SessionListItem) => void;
  onDeletePermanent?: (item: SessionListItem) => void;
  onResumeExternal?: (ext: ExternalSession) => void;
}

export function SessionsPanel({
  sessions,
  loading,
  error = null,
  loadMoreError = null,
  scope,
  searchQuery,
  selectedCwd,
  selectedSessionId,
  externalSessions,
  availableWorkspaces,
  totalSessions,
  hasMore = false,
  loadingMore = false,
  compact: compactProp,
  onToggleCompact,
  quickNotes = [],
  quickNotesCount = 0,
  searchInputRef,
  onOpenQuickNotes,
  onStartChatFromNote,
  onDismissQuickNote,
  onScopeChange,
  onSearchChange,
  onCwdChange,
  onRefresh,
  onLoadMore,
  onSelectSession,
  onNewSession,
  onRenameSession,
  onForkSession,
  onTogglePin,
  onToggleArchive,
  onCloseSession,
  onDeletePermanent,
  onResumeExternal,
}: SessionsPanelProps) {
  const [localCompact, setLocalCompact] = useState(false);
  const compact = compactProp ?? localCompact;
  const toggleCompact = onToggleCompact ?? (() => setLocalCompact((v) => !v));

  const [radarOpen, setRadarOpen] = useState(false);
  const [notesStripOpen, setNotesStripOpen] = useState(false);
  const [menuSessionId, setMenuSessionId] = useState<string | null>(null);

  const workspaces = useMemo(() => {
    const set = new Set<string>(availableWorkspaces || []);
    for (const s of sessions) {
      if (s.cwd) set.add(s.cwd);
    }
    if (selectedCwd) set.add(selectedCwd);
    return Array.from(set).sort((a, b) => pathBasename(a).localeCompare(pathBasename(b)));
  }, [availableWorkspaces, sessions, selectedCwd]);

  const sortedSessions = useMemo(() => {
    return [...sessions].sort((a, b) => {
      if (Boolean(a.pinned) !== Boolean(b.pinned)) return a.pinned ? -1 : 1;
      if (a.pinned && b.pinned && a.pinned_at !== b.pinned_at) {
        return (b.pinned_at || '').localeCompare(a.pinned_at || '');
      }
      if (a.is_live !== b.is_live) return a.is_live ? -1 : 1;
      return (b.updated_at || '').localeCompare(a.updated_at || '');
    });
  }, [sessions]);

  const activeExternalCount = externalSessions.length;
  const effectiveNotesCount = quickNotes.length || quickNotesCount;

  const nextReminderNote = useMemo(() => {
    const withRem = quickNotes
      .filter((n) => n.remindAt)
      .sort((a, b) => Date.parse(a.remindAt || '') - Date.parse(b.remindAt || ''));
    return withRem[0] || quickNotes[0] || null;
  }, [quickNotes]);

  return (
    <div className="flex flex-col h-full bg-chassis-void border-r border-hairline">
      {/* Header Controls */}
      <div className="p-3 space-y-2.5 bg-stratum-base border-b border-hairline">
        <div className="flex items-center justify-between gap-2">
          {/* Scope Segmented Strip */}
          <div className="inline-flex rounded-[6px] bg-stratum-well border border-hairline p-0.5">
            {(['all', 'live', 'archived'] as SessionScope[]).map((sc) => (
              <button
                key={sc}
                type="button"
                onClick={() => onScopeChange(sc)}
                className={`px-2.5 py-1 rounded-[4px] text-[11px] font-mono uppercase tracking-wider transition-colors ${
                  scope === sc
                    ? 'bg-signal-cyan-dim text-signal-cyan'
                    : 'text-ink-muted hover:text-ink-primary'
                }`}
              >
                {sc}
              </button>
            ))}
          </div>

          <div className="flex items-center gap-1 shrink-0">
            {onOpenQuickNotes && (
              <IconButton
                size="sm"
                onClick={onOpenQuickNotes}
                tooltip="Quick Notes & Reminders (Ctrl+J)"
                label="Quick Notes & Reminders"
                className="relative w-8 h-8 rounded-full text-signal-amber hover:bg-stratum-raised"
              >
                <Zap className="w-4 h-4" />
                {effectiveNotesCount > 0 && (
                  <span className="absolute top-1 right-1 w-2 h-2 rounded-full bg-signal-amber" />
                )}
              </IconButton>
            )}
            <IconButton
              size="sm"
              onClick={toggleCompact}
              label={compact ? 'Comfortable density' : 'Compact density'}
              aria-pressed={compact}
              className="w-8 h-8 rounded-full text-ink-secondary hover:text-ink-primary hover:bg-stratum-raised"
            >
              {compact ? (
                <StretchHorizontal className="w-4 h-4" />
              ) : (
                <LayoutList className="w-4 h-4" />
              )}
            </IconButton>
            <IconButton
              size="sm"
              onClick={onRefresh}
              label="Refresh sessions"
              className="w-8 h-8 rounded-full text-ink-secondary hover:text-ink-primary hover:bg-stratum-raised"
            >
              <RefreshCw className={`w-4 h-4 ${loading ? 'animate-spin text-signal-cyan' : ''}`} />
            </IconButton>
            <IconButton
              size="sm"
              onClick={onNewSession}
              tooltip="New chat session (Ctrl+N)"
              label="New chat session"
              className="w-8 h-8 rounded-full bg-signal-cyan text-ink-inverse shrink-0 hover:opacity-90 transition-opacity"
            >
              <Plus className="w-4 h-4 stroke-[2.5]" />
            </IconButton>
          </div>
        </div>

        {/* FTS5 Search Input */}
        <div className="relative">
          <Search className="w-3.5 h-3.5 text-ink-muted absolute left-3 top-1/2 -translate-y-1/2" />
          <FormField label="Search chats and archived history" hideLabel>
            {(field) => (
              <input
                {...field}
                ref={searchInputRef}
                type="search"
                value={searchQuery}
                onChange={(e) => onSearchChange(e.target.value)}
                placeholder="Search chats & archived history… (⌘K)"
                className="w-full h-9 rounded-[10px] bg-stratum-well border border-hairline focus:border-hairline-strong focus:outline-none pl-8 pr-3 text-xs text-ink-primary placeholder:text-ink-muted"
              />
            )}
          </FormField>
        </div>

        {/* Workspace Filter Chips */}
        {workspaces.length > 0 && (
          <div className="flex gap-1.5 overflow-x-auto pb-0.5">
            <button
              type="button"
              onClick={() => onCwdChange('')}
              className={`shrink-0 px-2.5 py-1 rounded-full text-[11px] font-mono border ${
                !selectedCwd
                  ? 'bg-signal-cyan-dim border-signal-cyan/40 text-signal-cyan'
                  : 'bg-stratum-raised border-hairline text-ink-secondary hover:text-ink-primary'
              }`}
            >
              All Workspaces
            </button>
            {workspaces.map((ws) => (
              <button
                key={ws}
                type="button"
                onClick={() => onCwdChange(selectedCwd === ws ? '' : ws)}
                className={`shrink-0 px-2.5 py-1 rounded-full text-[11px] font-mono border ${
                  selectedCwd === ws
                    ? 'bg-signal-cyan-dim border-signal-cyan/40 text-signal-cyan'
                    : 'bg-stratum-raised border-hairline text-ink-secondary hover:text-ink-primary'
                }`}
              >
                {pathBasename(ws)}
              </button>
            ))}
          </div>
        )}
      </div>

      {/* Inline Active Quick Notes Strip */}
      {quickNotes.length > 0 && (
        <div className="bg-signal-amber-dim/40 border-b border-hairline">
          <button
            type="button"
            onClick={() => setNotesStripOpen((v) => !v)}
            className="w-full px-3 py-2 flex items-center justify-between gap-2 text-[11px] font-mono text-signal-amber"
          >
            <span className="inline-flex items-center gap-1.5 min-w-0">
              <Zap className="w-3.5 h-3.5 shrink-0" />
              <span className="truncate">
                {quickNotes.length} QUICK {quickNotes.length === 1 ? 'NOTE' : 'NOTES'}
                {nextReminderNote?.remindAt
                  ? ` · ${formatReminderTarget(Date.parse(nextReminderNote.remindAt))}`
                  : ''}
              </span>
            </span>
            {notesStripOpen ? (
              <ChevronDown className="w-3.5 h-3.5 shrink-0" />
            ) : (
              <ChevronRight className="w-3.5 h-3.5 shrink-0" />
            )}
          </button>
          {notesStripOpen && (
            <div className="px-3 pb-2.5 space-y-1.5">
              {quickNotes.slice(0, 4).map((note) => (
                <div
                  key={note.id}
                  className="rounded-[8px] bg-stratum-base border border-hairline px-2.5 py-2 space-y-1.5"
                >
                  <p className="text-xs text-ink-primary line-clamp-2">{note.text}</p>
                  <div className="flex items-center justify-between gap-2">
                    <span className="text-[10px] font-mono text-ink-muted">
                      {note.remindAt
                        ? formatReminderTarget(Date.parse(note.remindAt))
                        : formatRelativeTime(note.createdAt)}
                    </span>
                    <div className="flex items-center gap-1">
                      {onStartChatFromNote && (
                        <button
                          type="button"
                          onClick={() => onStartChatFromNote(note)}
                          className="h-6 px-2 rounded-full bg-signal-cyan-dim text-signal-cyan text-[10px] font-mono inline-flex items-center gap-1"
                        >
                          <MessageSquare className="w-2.5 h-2.5" /> Start chat
                        </button>
                      )}
                      {onDismissQuickNote && (
                        <IconButton
                          size="compact"
                          onClick={() => onDismissQuickNote(note.id)}
                          label="Dismiss quick note"
                          className="w-6 h-6 rounded-full text-ink-muted hover:text-signal-crimson"
                        >
                          <X className="w-3 h-3" />
                        </IconButton>
                      )}
                    </div>
                  </div>
                </div>
              ))}
              {onOpenQuickNotes && quickNotes.length > 4 && (
                <button
                  type="button"
                  onClick={onOpenQuickNotes}
                  className="text-[10.5px] font-mono text-signal-amber hover:underline"
                >
                  View all {quickNotes.length} notes →
                </button>
              )}
            </div>
          )}
        </div>
      )}

      {/* External Session Radar Strip */}
      {activeExternalCount > 0 && (
        <div className="bg-signal-cyan-dim/60 border-b border-hairline">
          <button
            type="button"
            onClick={() => setRadarOpen((v) => !v)}
            className="w-full px-3 py-2 flex items-center justify-between text-[11px] font-mono text-signal-cyan"
          >
            <span className="inline-flex items-center gap-1.5">
              <Radar className="w-3.5 h-3.5" />
              EXTERNAL RADAR · {activeExternalCount} ACTIVE HOST{' '}
              {activeExternalCount === 1 ? 'SESSION' : 'SESSIONS'}
            </span>
            {radarOpen ? <ChevronDown className="w-3.5 h-3.5" /> : <ChevronRight className="w-3.5 h-3.5" />}
          </button>
          {radarOpen && (
            <div className="px-3 pb-2.5 space-y-1.5">
              {externalSessions.map((ext, idx) => (
                <div
                  key={ext.session_id || ext.conversation_id || idx}
                  className="rounded-[8px] bg-stratum-base border border-hairline px-2.5 py-2 text-xs space-y-1.5"
                >
                  <div className="flex items-center justify-between gap-2">
                    <span className="text-ink-primary font-medium truncate">
                      {ext.title || ext.conversation_id || 'Host session'}
                    </span>
                    <span
                      className={`shrink-0 text-[10px] font-mono px-1.5 py-0.5 rounded ${
                        ext.supervised
                          ? 'bg-signal-emerald-dim text-signal-emerald'
                          : 'bg-signal-amber-dim text-signal-amber'
                      }`}
                    >
                      {ext.supervised ? 'SUPERVISED' : 'HOST EXTERNAL'}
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
      )}

      {/* Session List */}
      <div className="flex-1 overflow-y-auto divide-y divide-hairline">
        {loading && sortedSessions.length === 0 ? (
          <div className="divide-y divide-hairline">
            {Array.from({ length: 6 }).map((_, i) => (
              <div
                key={i}
                className={`px-3.5 ${compact ? 'py-2.5' : 'py-3.5'} space-y-2 animate-pulse bg-stratum-base`}
              >
                <div className="flex items-center justify-between gap-3">
                  <div className="h-3.5 w-2/3 rounded bg-stratum-raised" />
                  <div className="h-3 w-12 rounded bg-stratum-raised" />
                </div>
                <div className="h-3 w-1/2 rounded bg-stratum-well" />
                {!compact && <div className="h-3 w-4/5 rounded bg-stratum-well" />}
              </div>
            ))}
          </div>
        ) : error && sortedSessions.length === 0 ? (
          <div className="p-4">
            <div
              role="alert"
              className="rounded-2xl bg-stratum-base border border-signal-crimson/40 p-5 text-center space-y-3"
            >
              <div className="w-10 h-10 mx-auto rounded-full bg-signal-crimson-dim border border-signal-crimson/30 flex items-center justify-center">
                <AlertTriangle className="w-5 h-5 text-signal-crimson" />
              </div>
              <div className="space-y-1">
                <p className="text-sm font-medium text-ink-primary">Unable to load sessions</p>
                <p className="text-xs text-ink-secondary leading-relaxed">{error}</p>
              </div>
              <button
                type="button"
                onClick={onRefresh}
                className="h-8 px-4 rounded-full bg-signal-cyan text-ink-inverse text-xs font-semibold inline-flex items-center gap-1.5"
              >
                <RefreshCw className="w-3.5 h-3.5" /> Retry
              </button>
            </div>
          </div>
        ) : sortedSessions.length === 0 ? (
          <div className="p-8 text-center space-y-2">
            <p className="text-sm text-ink-secondary">No matching sessions found.</p>
            <button
              type="button"
              onClick={onNewSession}
              className="px-4 py-2 rounded-full bg-stratum-raised border border-hairline text-xs font-medium text-signal-cyan"
            >
              Start a new chat
            </button>
          </div>
        ) : (
          <>
            {error && (
              <div
                role="alert"
                className="px-3 py-2.5 bg-signal-crimson-dim/80 border-b border-signal-crimson/40 flex items-center justify-between gap-2 text-xs text-signal-crimson"
              >
                <span className="truncate">{error}</span>
                <button
                  type="button"
                  onClick={onRefresh}
                  className="shrink-0 px-2.5 py-1 rounded-full bg-stratum-base border border-signal-crimson/40 text-[11px] font-mono text-signal-crimson hover:bg-signal-crimson/15"
                >
                  Retry
                </button>
              </div>
            )}
            {sortedSessions.map((item) => {
              const selected = item.session_id === selectedSessionId;
              const railClass = statusColorClass(item.status);
              const isGate = item.status === 'awaiting_approval' || item.status === 'awaiting_question';
              const menuOpen = menuSessionId === item.session_id;

              return (
                <div
                  key={item.session_id}
                  className={`relative group flex items-stretch transition-colors ${
                    selected ? 'bg-stratum-raised' : 'bg-stratum-base hover:bg-stratum-raised/60'
                  }`}
                >
                  {/* 3px Left Status Rail */}
                  <div
                    className={`w-[3px] shrink-0 ${railClass} ${
                      item.status === 'running' || item.status === 'starting' ? 'animate-pulse' : ''
                    }`}
                  />

                  <button
                    type="button"
                    onClick={() => onSelectSession(item)}
                    className={`flex-1 min-w-0 text-left px-3 ${compact ? 'py-2' : 'py-3'} space-y-1`}
                  >
                    <div className="flex items-center justify-between gap-2">
                      <div className="flex items-center gap-1.5 min-w-0">
                        {item.pinned && <Pin className="w-3 h-3 text-signal-amber shrink-0" />}
                        <span className="text-[14px] font-medium text-ink-primary truncate">
                          {item.title || 'Untitled session'}
                        </span>
                        {isGate && (
                          <span className="shrink-0 px-1.5 py-0.5 rounded bg-signal-amber-dim text-signal-amber text-[10px] font-mono uppercase">
                            GATE
                          </span>
                        )}
                        {item.title_source === 'gateway' && (
                          <span className="shrink-0 px-1.5 py-0.5 rounded bg-signal-violet-dim text-signal-violet text-[10px] font-mono uppercase">
                            GW
                          </span>
                        )}
                      </div>
                      <span className="shrink-0 text-[10.5px] font-mono text-ink-muted tnum">
                        {item.step_count ? `${item.step_count} · ` : ''}
                        {formatRelativeTime(item.updated_at)}
                      </span>
                    </div>

                    <div className="text-[11px] font-mono text-ink-secondary truncate">
                      {pathBasename(item.cwd)}{' '}
                      <span className="text-ink-muted">{item.cwd}</span>
                    </div>

                    {!compact && (item.is_live || item.preview) && (
                      <div className="space-y-0.5">
                        {item.is_live && (item.model_id || item.thought_level || item.mode_id) && (
                          <div className="text-[10.5px] font-mono uppercase tracking-wider text-signal-cyan/90 truncate">
                            {[item.model_id, item.thought_level, item.mode_id].filter(Boolean).join(' · ')}
                          </div>
                        )}
                        {item.preview && (
                          <p className="text-xs text-ink-muted line-clamp-1">{item.preview}</p>
                        )}
                      </div>
                    )}
                  </button>

                  {/* Overflow Menu Trigger */}
                  <div className="flex items-start pt-2 pr-1">
                    <IconButton
                      size="sm"
                      label={`Session actions for ${item.title || item.session_id}`}
                      tooltip="Session actions"
                      aria-expanded={menuOpen}
                      onClick={(e) => {
                        e.stopPropagation();
                        setMenuSessionId(menuOpen ? null : item.session_id);
                      }}
                      className="w-8 h-8 rounded-full text-ink-muted hover:text-ink-primary hover:bg-stratum-well"
                    >
                      <MoreVertical className="w-4 h-4" />
                    </IconButton>
                  </div>

                  {menuOpen && (
                    <div
                      onMouseLeave={() => setMenuSessionId(null)}
                      className="absolute right-2 top-10 z-30 w-44 rounded-xl bg-stratum-raised border border-hairline-strong py-1 text-xs"
                    >
                      <button
                        type="button"
                        onClick={() => {
                          setMenuSessionId(null);
                          onRenameSession(item);
                        }}
                        className="w-full px-3 py-2 text-left text-ink-primary hover:bg-stratum-well flex items-center gap-2"
                      >
                        <Edit3 className="w-3.5 h-3.5 text-ink-secondary" /> Rename
                      </button>
                      {onForkSession && (
                        <button
                          type="button"
                          onClick={() => {
                            setMenuSessionId(null);
                            onForkSession(item);
                          }}
                          className="w-full px-3 py-2 text-left text-ink-primary hover:bg-stratum-well flex items-center gap-2"
                        >
                          <GitFork className="w-3.5 h-3.5 text-ink-secondary" /> Fork Chat
                        </button>
                      )}
                      <button
                        type="button"
                        onClick={() => {
                          setMenuSessionId(null);
                          onTogglePin(item);
                        }}
                        className="w-full px-3 py-2 text-left text-ink-primary hover:bg-stratum-well flex items-center gap-2"
                      >
                        <Pin className="w-3.5 h-3.5 text-ink-secondary" /> {item.pinned ? 'Unpin' : 'Pin'}
                      </button>
                      <button
                        type="button"
                        onClick={() => {
                          setMenuSessionId(null);
                          onToggleArchive(item);
                        }}
                        className="w-full px-3 py-2 text-left text-ink-primary hover:bg-stratum-well flex items-center gap-2"
                      >
                        <Archive className="w-3.5 h-3.5 text-ink-secondary" />{' '}
                        {item.archived ? 'Unarchive' : 'Archive'}
                      </button>
                      {item.is_live && (
                        <button
                          type="button"
                          onClick={() => {
                            setMenuSessionId(null);
                            onCloseSession(item);
                          }}
                          className="w-full px-3 py-2 text-left text-signal-amber hover:bg-signal-amber-dim/60 flex items-center gap-2"
                        >
                          <Trash2 className="w-3.5 h-3.5" /> Close Live Session
                        </button>
                      )}
                      {onDeletePermanent && (
                        <button
                          type="button"
                          onClick={() => {
                            setMenuSessionId(null);
                            onDeletePermanent(item);
                          }}
                          className="w-full px-3 py-2 text-left text-signal-crimson hover:bg-signal-crimson-dim/60 flex items-center gap-2"
                        >
                          <Trash2 className="w-3.5 h-3.5" /> Delete Permanently
                        </button>
                      )}
                    </div>
                  )}
                </div>
              );
            })}

            {hasMore && onLoadMore && (
              <div className="p-3 bg-chassis-void space-y-2">
                {loadMoreError && (
                  <div
                    role="alert"
                    className="rounded-lg bg-signal-crimson-dim/80 border border-signal-crimson/40 px-3 py-2 flex items-center justify-between gap-2 text-xs text-signal-crimson"
                  >
                    <span className="truncate">{loadMoreError}</span>
                    <button
                      type="button"
                      disabled={loadingMore}
                      onClick={onLoadMore}
                      className="shrink-0 font-mono text-[11px] underline disabled:opacity-50"
                    >
                      Retry
                    </button>
                  </div>
                )}
                <button
                  type="button"
                  disabled={loadingMore}
                  onClick={onLoadMore}
                  className="w-full h-9 rounded-lg bg-stratum-base border border-hairline hover:border-hairline-strong text-xs font-mono text-signal-cyan inline-flex items-center justify-center gap-1.5 disabled:opacity-50"
                >
                  {loadingMore && <Loader2 className="w-3.5 h-3.5 animate-spin" />}
                  Load more ({sessions.length}
                  {totalSessions ? ` of ${totalSessions}` : ''})
                </button>
              </div>
            )}
          </>
        )}
      </div>
    </div>
  );
}
