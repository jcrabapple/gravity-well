import { lazy, Suspense, useCallback, useEffect, useMemo, useRef, useState } from 'react';
import {
  Activity,
  AlertCircle,
  Loader2,
  LogOut,
  MessageSquare,
  Palette,
  Radio,
  RefreshCw,
  Settings,
  Zap,
} from 'lucide-react';
import {
  clearStoredToken,
  GatewayApiError,
  GatewayClient,
  getStoredToken,
} from './api/client';
import type {
  ActionSummary,
  AgentSummary,
  ConfigOption,
  ExternalSession,
  GatewayEvent,
  HealthResponse,
  InfoResponse,
  PendingPermission,
  PendingQuestion,
  QueueItem,
  SessionListItem,
  SessionSnapshot,
  SessionStatus,
  SlashCommandInfo,
  StreamState,
  UsageInfo,
} from './api/types';
import { GatewayWsManager } from './api/ws';
import { ChatConsole } from './components/ChatConsole';
import { ConnectionRecoveryBanner } from './components/ConnectionRecoveryBanner';
import { useConfirmDialog } from './components/ConfirmDialog';
import { IconButton } from './components/IconButton';
import { NewSessionModal, type NewSessionCreatedMeta } from './components/NewSessionModal';
import { OnboardingScreen } from './components/OnboardingScreen';
import {
  loadQuickNotes,
  QuickNotesDrawer,
  saveQuickNotes,
  type QuickNote,
} from './components/QuickNotesDrawer';
import { SessionsPanel, type SessionScope } from './components/SessionsPanel';
import { formatUserError, isAuthGatewayError } from './utils/errors';
import { pathBasename, statusColorClass } from './utils/format';
import { extractAndScrubBootstrapPairing } from './utils/pairing';
import {
  applyTheme,
  getAppThemeOption,
  getNextAppTheme,
  loadStoredTheme,
  type AppThemeId,
} from './utils/theme';

const ActionsView = lazy(() =>
  import('./components/actions/ActionsView').then((m) => ({ default: m.ActionsView }))
);
const StatusView = lazy(() =>
  import('./components/StatusView').then((m) => ({ default: m.StatusView }))
);
const SettingsView = lazy(() =>
  import('./components/settings/SettingsView').then((m) => ({ default: m.SettingsView }))
);

type PrimaryTab = 'chats' | 'actions' | 'status' | 'settings';
const DENSITY_KEY = 'gw_chat_density_v1';
const PAGE_SIZE = 100;

function readInitialUrlState(): {
  tab: PrimaryTab;
  sessionId: string | null;
  pairingInput: string | null;
} {
  try {
    const pairingInput = extractAndScrubBootstrapPairing();
    const sp = new URLSearchParams(window.location.search);
    const rawTab = sp.get('tab');
    const tab: PrimaryTab =
      rawTab === 'actions' || rawTab === 'status' || rawTab === 'settings' ? rawTab : 'chats';
    const sessionId = sp.get('session') || null;
    return { tab, sessionId, pairingInput };
  } catch {
    return { tab: 'chats', sessionId: null, pairingInput: null };
  }
}

function loadCompactDensity(): boolean {
  try {
    return localStorage.getItem(DENSITY_KEY) === 'compact';
  } catch {
    return false;
  }
}

export function App() {
  const initialUrl = useMemo(() => readInitialUrlState(), []);
  const [pendingPairing, setPendingPairing] = useState<string | null>(initialUrl.pairingInput);
  const [token, setToken] = useState<string | null>(() => getStoredToken());
  const [info, setInfo] = useState<InfoResponse | null>(null);
  const [health, setHealth] = useState<HealthResponse | null>(null);
  const [bootstrapping, setBootstrapping] = useState(
    Boolean(token) && !initialUrl.pairingInput
  );
  const [bootstrapError, setBootstrapError] = useState<string | null>(null);
  const [bootstrapRetryNonce, setBootstrapRetryNonce] = useState(0);
  const [authNotice, setAuthNotice] = useState<string | null>(null);
  const [consoleAlert, setConsoleAlert] = useState<{ message: string; count: number } | null>(null);

  const [tab, setTab] = useState<PrimaryTab>(initialUrl.tab);
  const [streamState, setStreamState] = useState<StreamState>('connecting');
  const [reconnectAttempt, setReconnectAttempt] = useState(0);
  const [latestCursor, setLatestCursor] = useState(0);
  const wsManagerRef = useRef<GatewayWsManager | null>(null);
  const [compactDensity, setCompactDensity] = useState<boolean>(() => loadCompactDensity());
  const [appTheme, setAppThemeState] = useState<AppThemeId>(() => loadStoredTheme());

  const selectAppTheme = useCallback((next: AppThemeId) => {
    setAppThemeState(applyTheme(next, true));
  }, []);

  const cycleAppTheme = useCallback(() => {
    setAppThemeState((prev) => applyTheme(getNextAppTheme(prev), true));
  }, []);

  useEffect(() => {
    applyTheme(appTheme, false);
  }, [appTheme]);

  // Sessions browser state
  const [sessions, setSessions] = useState<SessionListItem[]>([]);
  const [sessionsTotal, setSessionsTotal] = useState(0);
  const [sessionsLoading, setSessionsLoading] = useState(false);
  const [sessionsError, setSessionsError] = useState<string | null>(null);
  const [loadingMore, setLoadingMore] = useState(false);
  const [loadMoreError, setLoadMoreError] = useState<string | null>(null);
  const [scope, setScope] = useState<SessionScope>('all');
  const [searchQuery, setSearchQuery] = useState('');
  const [selectedCwd, setSelectedCwd] = useState('');
  const [knownWorkspaces, setKnownWorkspaces] = useState<string[]>([]);
  const [externalSessions, setExternalSessions] = useState<ExternalSession[]>([]);

  // Active console state
  const [activeSession, setActiveSession] = useState<SessionSnapshot | null>(null);
  const [eventsBySession, setEventsBySession] = useState<Record<string, GatewayEvent[]>>({});
  const [initialDraftBySession, setInitialDraftBySession] = useState<Record<string, string>>({});
  const [newSessionOpen, setNewSessionOpen] = useState(false);
  const [newSessionAgent, setNewSessionAgent] = useState<AgentSummary | null>(null);
  const [newSessionCwd, setNewSessionCwd] = useState<string | null>(null);
  const [newSessionNote, setNewSessionNote] = useState<QuickNote | null>(null);
  const [actionsRefreshSignal, setActionsRefreshSignal] = useState(0);
  const [actionSummary, setActionSummary] = useState<ActionSummary | null>(null);
  const { confirm, dialog } = useConfirmDialog();

  // Quick Notes & Reminders
  const [quickNotes, setQuickNotes] = useState<QuickNote[]>(() => loadQuickNotes());
  const [quickNotesOpen, setQuickNotesOpen] = useState(false);
  const [highlightedNoteId, setHighlightedNoteId] = useState<string | null>(null);
  const searchInputRef = useRef<HTMLInputElement | null>(null);
  const restoredDeepLinkRef = useRef(false);

  const activeSessionIdRef = useRef<string | null>(null);
  activeSessionIdRef.current = activeSession?.session_id ?? null;

  const toggleCompactDensity = useCallback(() => {
    setCompactDensity((prev) => {
      const next = !prev;
      try {
        localStorage.setItem(DENSITY_KEY, next ? 'compact' : 'comfortable');
      } catch {
        // ignore
      }
      return next;
    });
  }, []);

  const reportConsoleError = useCallback((message: string) => {
    const clean = message.trim();
    if (!clean) return;
    setConsoleAlert((prev) =>
      prev && prev.message === clean
        ? { message: clean, count: prev.count + 1 }
        : { message: clean, count: 1 }
    );
  }, []);

  const resetSessionState = useCallback(() => {
    clearStoredToken();
    setToken(null);
    setInfo(null);
    setHealth(null);
    setBootstrapError(null);
    setConsoleAlert(null);
    setSessionsError(null);
    setLoadMoreError(null);
    setActiveSession(null);
    setSessions([]);
    setEventsBySession({});
    setStreamState('connecting');
    setReconnectAttempt(0);
  }, []);

  const handleDisconnect = useCallback(() => {
    resetSessionState();
    setAuthNotice(null);
  }, [resetSessionState]);

  const handleAuthFailure = useCallback(
    (notice?: string) => {
      resetSessionState();
      setAuthNotice(
        notice || 'Your gateway access token was rejected or expired. Enter a valid token to reconnect.'
      );
    },
    [resetSessionState]
  );

  const handleReconnectNow = useCallback(() => {
    wsManagerRef.current?.reconnectNow();
  }, []);

  const handleSignInAgain = useCallback(() => {
    const hostLabel = info?.hostname?.trim();
    handleAuthFailure(
      hostLabel
        ? `Your session for ${hostLabel} expired or no longer has permission. Sign in again with a valid access token or pairing link.`
        : 'Your gateway session expired or no longer has permission. Sign in again with a valid access token or pairing link.'
    );
  }, [handleAuthFailure, info?.hostname]);

  const client = useMemo(
    () => new GatewayClient(token, () => handleAuthFailure()),
    [token, handleAuthFailure]
  );

  // Sync URL query params for tab & selected session so reloads preserve location
  useEffect(() => {
    if (!token || !info) return;
    try {
      const url = new URL(window.location.href);
      url.searchParams.set('tab', tab);
      if (activeSession?.session_id) {
        url.searchParams.set('session', activeSession.session_id);
      } else {
        url.searchParams.delete('session');
      }
      window.history.replaceState(null, '', url.toString());
    } catch {
      // ignore in restricted environments
    }
  }, [token, info, tab, activeSession?.session_id]);

  // Bootstrap when a stored token exists
  useEffect(() => {
    if (pendingPairing) {
      setBootstrapping(false);
      setBootstrapError(null);
      return;
    }
    if (!token) {
      setBootstrapping(false);
      setBootstrapError(null);
      return;
    }
    if (info) {
      setBootstrapping(false);
      setBootstrapError(null);
      return;
    }
    let cancelled = false;
    setBootstrapping(true);
    Promise.all([
      client.getHealth().then(
        (val) => ({ ok: true as const, val }),
        (err) => ({ ok: false as const, err })
      ),
      client.getInfo().then(
        (val) => ({ ok: true as const, val }),
        (err) => ({ ok: false as const, err })
      ),
    ])
      .then(([healthRes, infoRes]) => {
        if (cancelled) return;
        if (!infoRes.ok) {
          if (isAuthGatewayError(infoRes.err)) {
            const status = infoRes.err instanceof GatewayApiError ? infoRes.err.status : 401;
            handleAuthFailure(
              status === 403
                ? 'Your stored access token does not have permission (403). Enter a valid token to reconnect.'
                : 'Your stored access token was rejected (401). Enter a valid token to reconnect.'
            );
            return;
          }
          setBootstrapError(
            formatUserError(
              infoRes.err,
              'Unable to reach the Gravity Well gateway. Please try again.'
            )
          );
          return;
        }
        if (!healthRes.ok) {
          setBootstrapError(
            formatUserError(
              healthRes.err,
              'Unable to reach the Gravity Well gateway. Please try again.'
            )
          );
          return;
        }
        const h = healthRes.val;
        const i = infoRes.val;
        setBootstrapError(null);
        setAuthNotice(null);
        setHealth(h);
        setInfo(i);
        if (i.default_cwd) {
          setKnownWorkspaces((prev) =>
            prev.includes(i.default_cwd) ? prev : [...prev, i.default_cwd]
          );
        }
      })
      .finally(() => {
        if (!cancelled) setBootstrapping(false);
      });
    return () => {
      cancelled = true;
    };
  }, [token, info, client, handleAuthFailure, bootstrapRetryNonce, pendingPairing]);

  const loadSessionEvents = useCallback(
    async (sessionId: string) => {
      try {
        const res = await client.getEvents(sessionId, 0, 2000);
        setEventsBySession((prev) => ({ ...prev, [sessionId]: res.events || [] }));
        setLatestCursor((prev) => Math.max(prev, res.latest_cursor || 0));
      } catch {
        // archived sessions may have no live ring buffer
      }
    },
    [client]
  );

  // Restore deep-linked session from URL once authenticated
  useEffect(() => {
    if (!token || !info || restoredDeepLinkRef.current) return;
    restoredDeepLinkRef.current = true;
    if (initialUrl.sessionId) {
      client
        .getSession(initialUrl.sessionId)
        .then((snap) => {
          setActiveSession(snap);
          void loadSessionEvents(snap.session_id);
        })
        .catch((err) => {
          if (isAuthGatewayError(err)) return;
          reportConsoleError(
            `Unable to restore linked session: ${formatUserError(err, 'Session could not be loaded.')}`
          );
        });
    }
  }, [token, info, client, initialUrl.sessionId, loadSessionEvents, reportConsoleError]);

  // Fetch sessions list (page 1)
  const fetchSessions = useCallback(async () => {
    if (!token || !info) return;
    setSessionsLoading(true);
    setSessionsError(null);
    setLoadMoreError(null);
    try {
      const res = await client.listSessions({
        status: scope,
        q: searchQuery.trim() || undefined,
        cwd: selectedCwd || undefined,
        limit: PAGE_SIZE,
        offset: 0,
      });
      const items = res.items || [];
      setSessions(items);
      setSessionsTotal(typeof res.total === 'number' ? res.total : items.length);
      setKnownWorkspaces((prev) => {
        const next = new Set(prev);
        if (info.default_cwd) next.add(info.default_cwd);
        for (const s of items) {
          if (s.cwd) next.add(s.cwd);
        }
        return Array.from(next);
      });
    } catch (err) {
      setSessionsError(formatUserError(err, 'Unable to load sessions from the gateway.'));
    } finally {
      setSessionsLoading(false);
    }
  }, [token, info, client, scope, searchQuery, selectedCwd]);

  const handleLoadMoreSessions = useCallback(async () => {
    if (!token || !info || loadingMore) return;
    setLoadingMore(true);
    setLoadMoreError(null);
    try {
      const res = await client.listSessions({
        status: scope,
        q: searchQuery.trim() || undefined,
        cwd: selectedCwd || undefined,
        limit: PAGE_SIZE,
        offset: sessions.length,
      });
      const nextItems = res.items || [];
      setSessionsTotal(typeof res.total === 'number' ? res.total : sessions.length + nextItems.length);
      setSessions((prev) => {
        const seen = new Set(prev.map((s) => s.session_id));
        return [...prev, ...nextItems.filter((s) => !seen.has(s.session_id))];
      });
    } catch (err) {
      setLoadMoreError(formatUserError(err, 'Unable to load additional sessions.'));
    } finally {
      setLoadingMore(false);
    }
  }, [token, info, client, scope, searchQuery, selectedCwd, sessions.length, loadingMore]);

  useEffect(() => {
    const timer = window.setTimeout(() => {
      void fetchSessions();
    }, searchQuery ? 200 : 0);
    return () => window.clearTimeout(timer);
  }, [fetchSessions, searchQuery]);

  // Fetch initial external session radar & action summary badge
  useEffect(() => {
    if (!token || !info) return;
    client
      .getObservatoryStatus()
      .then((res) => {
        setExternalSessions(res.external_sessions || res.presence?.external_sessions || []);
      })
      .catch(() => {});
    client
      .getActionSummary()
      .then(setActionSummary)
      .catch(() => {});
  }, [token, info, client]);

  const notifyBackground = useCallback((title: string, body: string, onClick?: () => void) => {
    if (typeof document === 'undefined' || !document.hidden) return;
    if (typeof Notification === 'undefined' || Notification.permission !== 'granted') return;
    try {
      const n = new Notification(title, { body });
      if (onClick) {
        n.onclick = () => {
          window.focus();
          onClick();
          n.close();
        };
      }
    } catch {
      // ignore notification errors
    }
  }, []);

  // Apply live WS events
  const handleWsEvent = useCallback(
    (ev: GatewayEvent) => {
      if (typeof ev.cursor === 'number') {
        setLatestCursor((prev) => Math.max(prev, ev.cursor));
      }

      if (ev.type === 'presence_update') {
        const exts = (ev.payload?.external_sessions as ExternalSession[]) || [];
        setExternalSessions(exts);
        return;
      }

      if (
        ev.type === 'action_run_started' ||
        ev.type === 'action_run_updated' ||
        ev.type === 'action_job_updated'
      ) {
        setActionsRefreshSignal((n) => n + 1);
        // Keep rail & mobile badges fresh even when Actions tab is not mounted
        client
          .getActionSummary()
          .then(setActionSummary)
          .catch(() => {});
        if (ev.type === 'action_run_updated' && ev.payload?.should_notify) {
          const jobName = String(ev.payload?.job_name || 'Action run');
          const status = String(ev.payload?.status || 'updated');
          notifyBackground(`Gravity Well · ${jobName}`, `Action run ${status}`, () => setTab('actions'));
        }
        return;
      }

      const sid = ev.session_id;
      if (!sid) return;

      // Append timeline, turn-boundary & system-notice events
      if (
        ev.type === 'user_message_chunk' ||
        ev.type === 'agent_thought_chunk' ||
        ev.type === 'agent_message_chunk' ||
        ev.type === 'tool_call' ||
        ev.type === 'tool_call_update' ||
        ev.type === 'turn_completed' ||
        ev.type === 'session_status' ||
        ev.type === 'permission_auto_approved' ||
        ev.type === 'system_notice' ||
        ev.type === 'turn_stalled'
      ) {
        setEventsBySession((prev) => {
          const list = prev[sid] || [];
          if (list.some((x) => x.cursor === ev.cursor && x.seq === ev.seq)) return prev;
          return { ...prev, [sid]: [...list, ev] };
        });
      }

      if (ev.type === 'turn_completed') {
        const usage = ev.payload?.usage as UsageInfo | undefined;
        if (usage && typeof usage.used === 'number' && typeof usage.size === 'number') {
          setActiveSession((prev) =>
            prev && prev.session_id === sid ? { ...prev, usage } : prev
          );
        }
      }

      // Update session list & active console state live
      if (ev.type === 'session_status') {
        const nextStatus = String(ev.payload?.status || 'idle') as SessionStatus;
        setSessions((prev) =>
          prev.map((s) =>
            s.session_id === sid
              ? { ...s, status: nextStatus, is_live: nextStatus !== 'closed' && nextStatus !== 'archived' }
              : s
          )
        );
        setActiveSession((prev) =>
          prev && prev.session_id === sid
            ? { ...prev, status: nextStatus, is_live: nextStatus !== 'closed' && nextStatus !== 'archived' }
            : prev
        );
      } else if (ev.type === 'session_info_update') {
        const title = ev.payload?.title as string | undefined;
        const titleSource = ev.payload?.title_source as string | undefined;
        const hasPinned = typeof ev.payload?.pinned === 'boolean';
        const pinned = ev.payload?.pinned as boolean | undefined;
        const pinnedAt = ev.payload?.pinned_at as string | null | undefined;
        const hasArchived = typeof ev.payload?.archived === 'boolean';
        const archived = ev.payload?.archived as boolean | undefined;
        setSessions((prev) =>
          prev.map((s) =>
            s.session_id === sid
              ? {
                  ...s,
                  title: title ?? s.title,
                  title_source: titleSource ?? s.title_source,
                  pinned: hasPinned ? pinned : s.pinned,
                  pinned_at: pinnedAt !== undefined ? pinnedAt : s.pinned_at,
                  archived: hasArchived ? archived : s.archived,
                }
              : s
          )
        );
        setActiveSession((prev) =>
          prev && prev.session_id === sid
            ? {
                ...prev,
                title: title ?? prev.title,
                title_source: titleSource ?? prev.title_source,
                pinned: hasPinned ? pinned : prev.pinned,
                archived: hasArchived ? archived : prev.archived,
              }
            : prev
        );
      } else if (ev.type === 'usage_update') {
        const used = Number(ev.payload?.used || 0);
        const size = Number(ev.payload?.size || 0);
        setActiveSession((prev) =>
          prev && prev.session_id === sid ? { ...prev, usage: { used, size } } : prev
        );
      } else if (ev.type === 'config_option_update') {
        const configOptions = (ev.payload?.config_options as ConfigOption[]) || [];
        setActiveSession((prev) =>
          prev && prev.session_id === sid ? { ...prev, config_options: configOptions } : prev
        );
      } else if (ev.type === 'available_commands_update') {
        const commands = (ev.payload?.commands as SlashCommandInfo[]) || [];
        setActiveSession((prev) =>
          prev && prev.session_id === sid ? { ...prev, available_commands: commands } : prev
        );
      } else if (ev.type === 'permission_requested') {
        const perm = ev.payload as unknown as PendingPermission;
        setActiveSession((prev) => {
          if (!prev || prev.session_id !== sid) return prev;
          const existing = prev.pending_permissions || [];
          if (existing.some((p) => p.request_id === perm.request_id)) return prev;
          return { ...prev, status: 'awaiting_approval', pending_permissions: [...existing, perm] };
        });
        notifyBackground(
          'Permission Required',
          perm.tool_call?.title || perm.tool_call?.kind || 'Tool approval needed',
          () => setTab('chats')
        );
      } else if (ev.type === 'permission_resolved') {
        const reqId = String(ev.payload?.request_id || '');
        setActiveSession((prev) => {
          if (!prev || prev.session_id !== sid) return prev;
          return {
            ...prev,
            pending_permissions: (prev.pending_permissions || []).filter((p) => p.request_id !== reqId),
          };
        });
      } else if (ev.type === 'question_requested') {
        const q = ev.payload as unknown as PendingQuestion;
        setActiveSession((prev) => {
          if (!prev || prev.session_id !== sid) return prev;
          const existing = prev.pending_questions || [];
          if (existing.some((x) => x.request_id === q.request_id)) return prev;
          return { ...prev, status: 'awaiting_question', pending_questions: [...existing, q] };
        });
        notifyBackground('Agent Question', q.message || 'Input requested', () => setTab('chats'));
      } else if (ev.type === 'question_resolved') {
        const reqId = String(ev.payload?.request_id || '');
        setActiveSession((prev) => {
          if (!prev || prev.session_id !== sid) return prev;
          return {
            ...prev,
            pending_questions: (prev.pending_questions || []).filter((x) => x.request_id !== reqId),
          };
        });
      } else if (ev.type === 'queue_updated') {
        const items = (ev.payload?.items as QueueItem[]) || [];
        const paused = Boolean(ev.payload?.paused);
        setActiveSession((prev) =>
          prev && prev.session_id === sid
            ? { ...prev, queued_followups: items, queue_paused: paused }
            : prev
        );
      } else if (ev.type === 'session_started') {
        void fetchSessions();
      } else if (ev.type === 'session_closed') {
        setSessions((prev) =>
          prev.map((s) =>
            s.session_id === sid ? { ...s, is_live: false, status: 'closed' } : s
          )
        );
        setActiveSession((prev) =>
          prev && prev.session_id === sid
            ? {
                ...prev,
                is_live: false,
                status: 'closed',
                pending_permissions: [],
                pending_questions: [],
              }
            : prev
        );
      } else if (ev.type === 'session_deleted') {
        setSessions((prev) => prev.filter((s) => s.session_id !== sid));
        setActiveSession((prev) => (prev && prev.session_id === sid ? null : prev));
      }
    },
    [fetchSessions, client, notifyBackground]
  );

  // Keep latest callbacks in a ref so the WebSocket connection never tears down on state/filter updates
  const wsHandlersRef = useRef({ handleWsEvent, fetchSessions, loadSessionEvents, reportConsoleError });
  wsHandlersRef.current = { handleWsEvent, fetchSessions, loadSessionEvents, reportConsoleError };

  const hasInfo = Boolean(info);
  useEffect(() => {
    if (!token || !hasInfo) return;
    const mgr = new GatewayWsManager(client, {
      onStateChange: (nextState, attempt) => {
        setStreamState(nextState);
        setReconnectAttempt(attempt);
      },
      onHello: (h) => setLatestCursor(h.latest_cursor || 0),
      onEvent: (ev) => wsHandlersRef.current.handleWsEvent(ev),
      onErrorFrame: (errFrame) => {
        const detail =
          errFrame.message?.trim() ||
          (errFrame.code
            ? `Gateway reported stream error (${errFrame.code}).`
            : 'Gateway temporarily unavailable while syncing session updates.');
        wsHandlersRef.current.reportConsoleError(
          detail.toLowerCase().startsWith('websocket') ? detail : `WebSocket stream error: ${detail}`
        );
      },
      onResyncRequired: () => {
        void wsHandlersRef.current.fetchSessions();
        const sid = activeSessionIdRef.current;
        if (sid) {
          client.getSession(sid).then(setActiveSession).catch(() => {});
          void wsHandlersRef.current.loadSessionEvents(sid);
        }
      },
    });
    wsManagerRef.current = mgr;
    mgr.start();
    return () => {
      if (wsManagerRef.current === mgr) {
        wsManagerRef.current = null;
      }
      mgr.stop();
    };
  }, [token, hasInfo, client]);

  // Quick Notes due-reminder checker
  useEffect(() => {
    const timer = window.setInterval(() => {
      const now = Date.now();
      let changed = false;
      const next = quickNotes.map((n) => {
        if (n.remindAt && !n.notified && Date.parse(n.remindAt) <= now) {
          changed = true;
          if (typeof Notification !== 'undefined' && Notification.permission === 'granted') {
            try {
              const notif = new Notification('Gravity Well Reminder', { body: n.text });
              notif.onclick = () => {
                window.focus();
                setHighlightedNoteId(n.id);
                setQuickNotesOpen(true);
                notif.close();
              };
            } catch {
              // ignore
            }
          }
          return { ...n, notified: true };
        }
        return n;
      });
      if (changed) {
        saveQuickNotes(next);
        setQuickNotes(next);
      }
    }, 30_000);
    return () => window.clearInterval(timer);
  }, [quickNotes]);

  // Global keyboard shortcuts (Cmd/Ctrl+K, Cmd/Ctrl+N, Cmd/Ctrl+J)
  useEffect(() => {
    if (!token || !info) return;
    function onKeyDown(e: KeyboardEvent) {
      const mod = e.metaKey || e.ctrlKey;
      if (mod && e.key.toLowerCase() === 'k') {
        e.preventDefault();
        setTab('chats');
        window.setTimeout(() => searchInputRef.current?.focus(), 0);
      } else if (mod && e.key.toLowerCase() === 'n') {
        e.preventDefault();
        setNewSessionOpen(true);
      } else if (mod && e.key.toLowerCase() === 'j') {
        e.preventDefault();
        setQuickNotesOpen((v) => !v);
      }
    }
    window.addEventListener('keydown', onKeyDown);
    return () => window.removeEventListener('keydown', onKeyDown);
  }, [token, info]);

  function handleLaunchNoteInNewChat(noteText: string, noteObj?: QuickNote) {
    setQuickNotesOpen(false);
    setHighlightedNoteId(null);
    setNewSessionNote(
      noteObj || {
        id: '',
        text: noteText,
        createdAt: new Date().toISOString(),
        remindAt: null,
      }
    );
    setNewSessionOpen(true);
  }

  async function handleSelectSession(item: SessionListItem) {
    try {
      const snap = await client.getSession(item.session_id);
      setActiveSession(snap);
      void loadSessionEvents(item.session_id);
    } catch {
      setActiveSession({
        session_id: item.session_id,
        title: item.title,
        cwd: item.cwd,
        status: item.status,
        is_live: item.is_live,
      });
    }
  }

  async function handleResumeExternal(ext: ExternalSession) {
    const id = ext.session_id || ext.conversation_id;
    if (!id) return;
    try {
      const snap = ext.supervised
        ? await client.getSession(id)
        : await client.resumeSession(id, { cwd: ext.cwd, load_history: true });
      setActiveSession(snap);
      setTab('chats');
      void loadSessionEvents(snap.session_id);
      void fetchSessions();
    } catch (err) {
      if (isAuthGatewayError(err)) return;
      reportConsoleError(
        `Failed to resume session: ${formatUserError(err, 'Could not resume host session.')}`
      );
    }
  }

  async function handleForkSession(item: { session_id: string; cwd?: string; title?: string }) {
    try {
      const forked = await client.forkSession(item.session_id, { cwd: item.cwd });
      setActiveSession(forked);
      setTab('chats');
      void loadSessionEvents(forked.session_id);
      void fetchSessions();
    } catch (err) {
      if (isAuthGatewayError(err)) return;
      reportConsoleError(
        `Failed to fork session: ${formatUserError(err, 'Could not fork chat session.')}`
      );
    }
  }

  function handleRenameSession(item: { session_id: string; title?: string }) {
    confirm({
      title: 'Rename Session',
      inputDefaultValue: item.title || '',
      inputPlaceholder: 'Session title',
      confirmLabel: 'Save',
      onConfirm: async (next) => {
        if (!next || next === item.title) return;
        const updated = await client.updateSessionMeta(item.session_id, { title: next });
        setActiveSession((prev) => (prev?.session_id === item.session_id ? updated : prev));
        void fetchSessions();
      },
    });
  }

  async function handleTogglePin(item: { session_id: string; pinned?: boolean }) {
    try {
      const updated = await client.updateSessionMeta(item.session_id, { pinned: !item.pinned });
      setActiveSession((prev) => (prev?.session_id === item.session_id ? updated : prev));
      await fetchSessions();
    } catch (err) {
      if (isAuthGatewayError(err)) return;
      reportConsoleError(
        `Failed to ${item.pinned ? 'unpin' : 'pin'} session: ${formatUserError(err, 'Request failed.')}`
      );
    }
  }

  async function handleToggleArchive(item: { session_id: string; archived?: boolean }) {
    try {
      const updated = await client.updateSessionMeta(item.session_id, { archived: !item.archived });
      setActiveSession((prev) => (prev?.session_id === item.session_id ? updated : prev));
      await fetchSessions();
    } catch (err) {
      if (isAuthGatewayError(err)) return;
      reportConsoleError(
        `Failed to ${item.archived ? 'unarchive' : 'archive'} session: ${formatUserError(err, 'Request failed.')}`
      );
    }
  }

  function handleCloseSession(item: { session_id: string; title?: string }) {
    confirm({
      title: 'Close Live Session',
      message: `End the active session for "${item.title || item.session_id}"? Conversation history stays archived on disk.`,
      confirmLabel: 'Close Session',
      destructive: true,
      onConfirm: async () => {
        await client.closeSession(item.session_id);
        void fetchSessions();
      },
    });
  }

  function handleDeletePermanent(item: { session_id: string; title?: string }) {
    confirm({
      title: 'Delete Session Permanently',
      message: `Permanently hide and remove gateway uploads/metadata for "${item.title || item.session_id}"?`,
      confirmLabel: 'Delete Permanently',
      destructive: true,
      onConfirm: async () => {
        await client.deleteSessionPermanent(item.session_id);
        setActiveSession((prev) => (prev?.session_id === item.session_id ? null : prev));
        void fetchSessions();
      },
    });
  }

  async function handleSessionCreated(snap: SessionSnapshot, meta?: NewSessionCreatedMeta) {
    setNewSessionOpen(false);
    setNewSessionAgent(null);
    setNewSessionCwd(null);
    setNewSessionNote(null);
    if (meta?.consumedNoteId) {
      setQuickNotes((prev) => {
        const next = prev.filter((n) => n.id !== meta.consumedNoteId);
        saveQuickNotes(next);
        return next;
      });
    }
    setActiveSession(snap);
    setTab('chats');
    if (meta?.initialPrompt) {
      if (meta.sendImmediately) {
        try {
          await client.submitPrompt(snap.session_id, {
            text: meta.initialPrompt,
            enqueue_if_busy: true,
          });
        } catch {
          setInitialDraftBySession((prev) => ({
            ...prev,
            [snap.session_id]: meta.initialPrompt!,
          }));
        }
      } else {
        setInitialDraftBySession((prev) => ({
          ...prev,
          [snap.session_id]: meta.initialPrompt!,
        }));
      }
    }
    void fetchSessions();
  }

  if (bootstrapping && !bootstrapError) {
    return (
      <div className="h-full bg-chassis-void flex items-center justify-center text-xs font-mono text-ink-secondary">
        Connecting to Gravity Well gateway…
      </div>
    );
  }

  if (token && !info && bootstrapError) {
    return (
      <div className="min-h-full bg-chassis-void flex items-center justify-center p-4">
        <div
          role="alert"
          className="w-full max-w-md rounded-2xl bg-stratum-base border border-signal-crimson/40 p-7 flex flex-col items-center text-center space-y-5"
        >
          <div className="w-12 h-12 rounded-full bg-signal-crimson-dim border border-signal-crimson/35 flex items-center justify-center">
            <AlertCircle className="w-6 h-6 text-signal-crimson" />
          </div>
          <div className="space-y-2">
            <h1 className="text-base font-semibold text-ink-primary tracking-tight">
              Gateway unreachable
            </h1>
            <p className="text-xs text-ink-secondary leading-relaxed">{bootstrapError}</p>
            <p className="text-[11px] font-mono text-ink-muted">
              Your saved access token has been preserved.
            </p>
          </div>
          <div className="w-full flex flex-col gap-2.5 pt-1">
            <button
              type="button"
              disabled={bootstrapping}
              onClick={() => setBootstrapRetryNonce((n) => n + 1)}
              className="w-full h-11 rounded-full bg-signal-cyan text-ink-inverse text-xs font-semibold inline-flex items-center justify-center gap-2 disabled:opacity-50"
            >
              <RefreshCw className={`w-4 h-4 ${bootstrapping ? 'animate-spin' : ''}`} />
              {bootstrapping ? 'Retrying connection…' : 'Retry connection'}
            </button>
            <button
              type="button"
              disabled={bootstrapping}
              onClick={handleDisconnect}
              className="w-full h-10 rounded-full bg-stratum-raised border border-hairline text-xs text-ink-secondary hover:text-ink-primary hover:border-hairline-strong disabled:opacity-40"
            >
              Disconnect and switch token
            </button>
          </div>
        </div>
      </div>
    );
  }

  if (pendingPairing || !token || !info) {
    return (
      <OnboardingScreen
        authNotice={authNotice}
        onDismissAuthNotice={() => setAuthNotice(null)}
        initialPairingInput={pendingPairing}
        onConnected={(tok, inf, hlth) => {
          setPendingPairing(null);
          setAuthNotice(null);
          setBootstrapError(null);
          setConsoleAlert(null);
          setSessionsError(null);
          setLoadMoreError(null);
          setToken(tok);
          setInfo(inf);
          setHealth(hlth);
        }}
      />
    );
  }

  const navItems: Array<{ id: PrimaryTab; label: string; icon: typeof MessageSquare }> = [
    { id: 'chats', label: 'Chats', icon: MessageSquare },
    { id: 'actions', label: 'Actions', icon: Zap },
    { id: 'status', label: 'Status', icon: Activity },
    { id: 'settings', label: 'Settings', icon: Settings },
  ];

  const recentWorkspaces = Array.from(
    new Set([...knownWorkspaces, ...sessions.map((s) => s.cwd).filter(Boolean)])
  );
  const hideMobileNav = tab === 'chats' && Boolean(activeSession);

  const actionsErrorCount =
    (actionSummary?.issues_count || 0) + (actionSummary?.awaiting_approval || 0);
  const actionsUnreadCount = actionSummary?.unread_inbox || 0;
  const actionsBadgeColor =
    actionsErrorCount > 0
      ? 'bg-signal-crimson'
      : actionsUnreadCount > 0
        ? 'bg-signal-cyan'
        : null;

  const wsDotClass =
    streamState === 'live'
      ? 'bg-signal-emerald'
      : streamState === 'connecting' || streamState === 'replaying'
        ? 'bg-signal-cyan animate-pulse'
        : streamState === 'reconnecting' || streamState === 'resynced'
          ? 'bg-signal-amber animate-pulse'
          : streamState === 'auth_failed'
            ? 'bg-signal-crimson'
            : 'bg-ink-muted';

  const liveQuickAttachSessions = sessions.filter((s) => s.is_live).slice(0, 5);

  const lazyFallback = (
    <div className="h-full flex items-center justify-center bg-chassis-void">
      <Loader2 className="w-5 h-5 animate-spin text-signal-cyan" />
    </div>
  );

  return (
    <div className="h-full flex flex-col md:flex-row bg-chassis-void text-ink-primary overflow-hidden">
      {/* Desktop / Tablet Persistent NavigationRail (>= 768px) */}
      <aside className="hidden md:flex flex-col items-center w-[72px] shrink-0 bg-stratum-base border-r border-hairline py-3 justify-between">
        <div className="flex flex-col items-center gap-4 w-full">
          <div
            title={`${info.hostname} · agy ${info.agy_version} · WS ${streamState}`}
            className="w-10 h-10 rounded-xl bg-signal-cyan-dim border border-hairline flex items-center justify-center relative"
          >
            <Radio className="w-5 h-5 text-signal-cyan" />
            <span
              className={`w-2.5 h-2.5 rounded-full border-2 border-stratum-base absolute -top-0.5 -right-0.5 ${wsDotClass}`}
            />
          </div>

          <nav className="flex flex-col gap-1 w-full px-1.5">
            {navItems.map(({ id, label, icon: Icon }) => {
              const active = tab === id;
              const badgeColor = id === 'actions' ? actionsBadgeColor : null;
              return (
                <button
                  key={id}
                  type="button"
                  onClick={() => setTab(id)}
                  className={`relative w-full py-2.5 rounded-xl flex flex-col items-center gap-1 transition-colors ${
                    active
                      ? 'bg-signal-cyan-dim text-signal-cyan'
                      : 'text-ink-muted hover:text-ink-primary hover:bg-stratum-raised'
                  }`}
                >
                  <Icon className="w-5 h-5" />
                  <span className="text-[10px] font-mono uppercase tracking-wider">{label}</span>
                  {badgeColor && (
                    <span className={`absolute top-1.5 right-2.5 w-2 h-2 rounded-full ${badgeColor}`} />
                  )}
                </button>
              );
            })}
          </nav>
        </div>

        <div className="flex flex-col items-center gap-2">
          <IconButton
            size="lg"
            onClick={cycleAppTheme}
            label={`Switch theme (current: ${getAppThemeOption(appTheme).label})`}
            tooltip={`Theme: ${getAppThemeOption(appTheme).label} (click to switch)`}
            className="w-10 h-10 rounded-xl text-ink-secondary hover:text-signal-cyan hover:bg-stratum-raised"
          >
            <Palette className="w-4 h-4" />
          </IconButton>
          <IconButton
            size="lg"
            onClick={() => setQuickNotesOpen(true)}
            label="Quick Notes & Reminders"
            tooltip="Quick Notes & Reminders (Ctrl+J)"
            className="relative w-10 h-10 rounded-xl text-signal-amber hover:bg-stratum-raised"
          >
            <Zap className="w-4 h-4" />
            {quickNotes.length > 0 && (
              <span className="absolute top-1.5 right-1.5 w-2 h-2 rounded-full bg-signal-amber" />
            )}
          </IconButton>
          <IconButton
            size="lg"
            onClick={handleDisconnect}
            label="Disconnect & clear token"
            className="w-10 h-10 rounded-xl text-ink-muted hover:text-signal-crimson hover:bg-signal-crimson-dim/50"
          >
            <LogOut className="w-4 h-4" />
          </IconButton>
        </div>
      </aside>

      {/* Main Content Area */}
      <main className="flex-1 min-w-0 min-h-0 flex flex-col overflow-hidden">
        <ConnectionRecoveryBanner
          streamState={streamState}
          reconnectAttempt={reconnectAttempt}
          hostname={info.hostname}
          onReconnectNow={handleReconnectNow}
          onSignInAgain={handleSignInAgain}
        />

        {consoleAlert && (
          <div className="shrink-0 px-4 pt-3 pb-1 bg-chassis-void">
            <div
              role="alert"
              className="w-full max-w-6xl mx-auto rounded-xl bg-signal-crimson-dim/90 border border-signal-crimson/40 px-4 py-2.5 flex items-center justify-between gap-4"
            >
              <div className="flex items-center gap-2 min-w-0">
                <AlertCircle className="w-4 h-4 text-signal-crimson shrink-0" />
                <p className="text-xs sm:text-[13px] text-ink-primary truncate">
                  {consoleAlert.message}
                </p>
                {consoleAlert.count > 1 && (
                  <span className="shrink-0 font-mono text-[11px] text-signal-crimson">
                    (×{consoleAlert.count})
                  </span>
                )}
              </div>
              <button
                type="button"
                onClick={() => setConsoleAlert(null)}
                className="shrink-0 font-mono text-xs text-signal-crimson hover:bg-signal-crimson/15 px-2.5 py-1 rounded-lg transition-colors"
              >
                Dismiss
              </button>
            </div>
          </div>
        )}

        {tab === 'chats' && (
          <div className="flex-1 min-h-0 flex overflow-hidden">
            <div
              className={`${
                activeSession ? 'hidden md:block' : 'block'
              } w-full md:w-[360px] shrink-0 h-full`}
            >
              <SessionsPanel
                sessions={sessions}
                loading={sessionsLoading}
                error={sessionsError}
                loadMoreError={loadMoreError}
                scope={scope}
                searchQuery={searchQuery}
                selectedCwd={selectedCwd}
                selectedSessionId={activeSession?.session_id ?? null}
                externalSessions={externalSessions}
                availableWorkspaces={recentWorkspaces}
                totalSessions={sessionsTotal}
                hasMore={sessions.length < sessionsTotal}
                loadingMore={loadingMore}
                compact={compactDensity}
                onToggleCompact={toggleCompactDensity}
                quickNotes={quickNotes}
                quickNotesCount={quickNotes.length}
                searchInputRef={searchInputRef}
                onOpenQuickNotes={() => setQuickNotesOpen(true)}
                onStartChatFromNote={(note) => handleLaunchNoteInNewChat(note.text, note)}
                onDismissQuickNote={(id) => {
                  setQuickNotes((prev) => {
                    const next = prev.filter((n) => n.id !== id);
                    saveQuickNotes(next);
                    return next;
                  });
                }}
                onScopeChange={setScope}
                onSearchChange={setSearchQuery}
                onCwdChange={setSelectedCwd}
                onRefresh={() => void fetchSessions()}
                onLoadMore={() => void handleLoadMoreSessions()}
                onSelectSession={(item) => void handleSelectSession(item)}
                onNewSession={() => setNewSessionOpen(true)}
                onRenameSession={handleRenameSession}
                onForkSession={(item) => void handleForkSession(item)}
                onTogglePin={(item) => void handleTogglePin(item)}
                onToggleArchive={(item) => void handleToggleArchive(item)}
                onCloseSession={handleCloseSession}
                onDeletePermanent={handleDeletePermanent}
                onResumeExternal={(ext) => void handleResumeExternal(ext)}
              />
            </div>

            <div
              className={`${
                activeSession ? 'flex' : 'hidden md:flex'
              } flex-1 min-w-0 flex-col h-full`}
            >
              {activeSession ? (
                <ChatConsole
                  key={activeSession.session_id}
                  client={client}
                  session={activeSession}
                  events={eventsBySession[activeSession.session_id] || []}
                  streamState={streamState}
                  latestCursor={latestCursor}
                  onReconnectNow={handleReconnectNow}
                  onSignInAgain={handleSignInAgain}
                  initialDraft={initialDraftBySession[activeSession.session_id]}
                  onInitialDraftConsumed={() => {
                    const sid = activeSession.session_id;
                    setInitialDraftBySession((prev) => {
                      if (!(sid in prev)) return prev;
                      const next = { ...prev };
                      delete next[sid];
                      return next;
                    });
                  }}
                  onBack={() => setActiveSession(null)}
                  onSessionUpdated={setActiveSession}
                  onRefreshEvents={(sid) => void loadSessionEvents(sid)}
                  onRenameSession={() => handleRenameSession(activeSession)}
                  onTogglePin={() => void handleTogglePin(activeSession)}
                  onToggleArchive={() => void handleToggleArchive(activeSession)}
                  onForkSession={() => void handleForkSession(activeSession)}
                  onCloseSession={() => handleCloseSession(activeSession)}
                  onDeletePermanent={() => handleDeletePermanent(activeSession)}
                />
              ) : (
                <div className="flex-1 flex flex-col items-center justify-center p-8 text-center space-y-5 bg-chassis-void overflow-y-auto">
                  <div className="w-12 h-12 rounded-2xl bg-stratum-base border border-hairline flex items-center justify-center">
                    <MessageSquare className="w-5 h-5 text-signal-cyan" />
                  </div>
                  <div className="space-y-1">
                    <h2 className="text-base font-semibold text-ink-primary">
                      {info.hostname} · Gravity Well
                    </h2>
                    <p className="text-xs font-mono text-ink-secondary">
                      agy {info.agy_version} · gateway {health?.gateway_version || info.gateway_version}
                    </p>
                  </div>
                  <p className="text-xs text-ink-muted max-w-sm">
                    Select a session from the left column or start a new Antigravity chat.
                  </p>
                  <button
                    type="button"
                    onClick={() => setNewSessionOpen(true)}
                    className="h-10 px-5 rounded-full bg-signal-cyan text-ink-inverse text-xs font-semibold"
                  >
                    New Chat Session
                  </button>

                  {/* Quick-Attach Live Sessions Bay */}
                  {liveQuickAttachSessions.length > 0 && (
                    <div className="w-full max-w-md pt-3 border-t border-hairline space-y-2 text-left">
                      <div className="text-[10.5px] font-mono uppercase tracking-wider text-ink-muted">
                        Quick-Attach Live Sessions
                      </div>
                      <div className="space-y-1.5">
                        {liveQuickAttachSessions.map((s) => {
                          const needsGate =
                            s.status === 'awaiting_approval' || s.status === 'awaiting_question';
                          return (
                            <button
                              key={s.session_id}
                              type="button"
                              onClick={() => void handleSelectSession(s)}
                              className="w-full rounded-xl bg-stratum-base border border-hairline hover:border-hairline-strong px-3 py-2.5 flex items-center justify-between gap-2 text-left transition-colors"
                            >
                              <div className="flex items-center gap-2 min-w-0">
                                <span
                                  className={`w-2 h-2 rounded-full shrink-0 ${statusColorClass(s.status)}`}
                                />
                                <div className="min-w-0">
                                  <div className="text-xs font-medium text-ink-primary truncate">
                                    {s.title || 'Untitled session'}
                                  </div>
                                  <div className="text-[10.5px] font-mono text-ink-muted truncate">
                                    {pathBasename(s.cwd)}
                                  </div>
                                </div>
                              </div>
                              <span
                                className={`shrink-0 px-2 py-0.5 rounded-full text-[10px] font-mono ${
                                  needsGate
                                    ? 'bg-signal-amber-dim text-signal-amber'
                                    : 'bg-signal-emerald-dim text-signal-emerald'
                                }`}
                              >
                                {needsGate ? 'Needs approval' : 'Active'}
                              </span>
                            </button>
                          );
                        })}
                      </div>
                    </div>
                  )}
                </div>
              )}
            </div>
          </div>
        )}

        {tab === 'status' && (
          <Suspense fallback={lazyFallback}>
            <StatusView
              client={client}
              hostname={info.hostname}
              agyVersion={info.agy_version}
              liveExternalSessions={externalSessions}
              onResumeExternal={(ext) => void handleResumeExternal(ext)}
            />
          </Suspense>
        )}

        {tab === 'actions' && (
          <Suspense fallback={lazyFallback}>
            <ActionsView
              client={client}
              defaultCwd={info.default_cwd}
              refreshSignal={actionsRefreshSignal}
              onSummaryChange={setActionSummary}
              onContinueInChat={(snap) => {
                setActiveSession(snap);
                setTab('chats');
                void loadSessionEvents(snap.session_id);
                void fetchSessions();
              }}
              onStartChatWithAgent={(ag) => {
                setNewSessionAgent(ag);
                setNewSessionOpen(true);
              }}
            />
          </Suspense>
        )}

        {tab === 'settings' && (
          <Suspense fallback={lazyFallback}>
            <SettingsView
              client={client}
              info={info}
              appTheme={appTheme}
              onSelectTheme={selectAppTheme}
              compactDensity={compactDensity}
              onToggleCompactDensity={toggleCompactDensity}
              onDisconnect={handleDisconnect}
              onStartChatInProject={(path) => {
                setNewSessionCwd(path);
                setNewSessionOpen(true);
              }}
            />
          </Suspense>
        )}
      </main>

      {/* Mobile Bottom Navigation Bar (< 768px, hidden inside active Console) */}
      {!hideMobileNav && (
        <nav className="md:hidden h-[60px] shrink-0 bg-stratum-base border-t border-hairline grid grid-cols-4">
          {navItems.map(({ id, label, icon: Icon }) => {
            const active = tab === id;
            const badgeColor = id === 'actions' ? actionsBadgeColor : null;
            return (
              <button
                key={id}
                type="button"
                onClick={() => setTab(id)}
                className="relative flex flex-col items-center justify-center gap-1"
              >
                {active && <span className="absolute top-0 inset-x-4 h-[3px] bg-signal-cyan" />}
                <div className="relative">
                  <Icon className={`w-5 h-5 ${active ? 'text-ink-primary' : 'text-ink-muted'}`} />
                  {badgeColor && (
                    <span
                      className={`absolute -top-0.5 -right-1.5 w-2 h-2 rounded-full ${badgeColor}`}
                    />
                  )}
                </div>
                <span
                  className={`text-[10px] font-mono uppercase tracking-wider ${
                    active ? 'text-ink-primary' : 'text-ink-muted'
                  }`}
                >
                  {label}
                </span>
              </button>
            );
          })}
        </nav>
      )}

      {newSessionOpen && (
        <NewSessionModal
          client={client}
          defaultCwd={newSessionCwd || info.default_cwd}
          defaultConfigOptions={info.default_config_options || []}
          recentWorkspaces={recentWorkspaces}
          capabilities={info.capabilities}
          initialAgent={newSessionAgent}
          initialNote={newSessionNote}
          onClose={() => {
            setNewSessionOpen(false);
            setNewSessionAgent(null);
            setNewSessionCwd(null);
            setNewSessionNote(null);
          }}
          onCreated={(snap, meta) => void handleSessionCreated(snap, meta)}
        />
      )}

      {quickNotesOpen && (
        <QuickNotesDrawer
          notes={quickNotes}
          highlightedNoteId={highlightedNoteId}
          onChange={setQuickNotes}
          onStartChatFromNote={(txt, note) => handleLaunchNoteInNewChat(txt, note)}
          onClose={() => {
            setQuickNotesOpen(false);
            setHighlightedNoteId(null);
          }}
        />
      )}

      {dialog}
    </div>
  );
}
export default App;
