import { useCallback, useEffect, useId, useLayoutEffect, useMemo, useRef, useState } from 'react';
import { FormField } from './ui/FormField';
import { ScrollableRegion } from './ScrollableRegion';
import { useCopyFeedback } from './ui/useCopyFeedback';
import {
  Archive,
  ArrowDown,
  ArrowLeft,
  AudioLines,
  Bot,
  Brain,
  Check,
  CheckCircle2,
  ChevronDown,
  ChevronRight,
  ChevronUp,
  Circle,
  Copy,
  Download,
  Edit3,
  FileAudio,
  FileText,
  Film,
  GitBranch,
  GitFork,
  Image as ImageIcon,
  Loader2,
  Maximize2,
  Mic,
  MicOff,
  Minimize2,
  MoreVertical,
  Paperclip,
  Pin,
  Play,
  Quote,
  Search,
  Send,
  Shield,
  ShieldAlert,
  Slash,
  Sparkles,
  Square,
  Trash2,
  Wrench,
  X,
  Zap,
} from 'lucide-react';
import type { GatewayClient } from '../api/client';
import type {
  AttachmentUploadResponse,
  AutoReviewMetadata,
  ConfigOptionChoice,
  EcosystemModelItem,
  GatewayEvent,
  PermissionRuleItem,
  SessionSnapshot,
  SlashCommandInfo,
  StreamState,
  WorkspaceFileItem,
} from '../api/types';
import { formatUserError } from '../utils/errors';
import {
  formatBytes,
  formatModelFamilyLabel,
  formatTokenCount,
  statusColorClass,
  statusTextClass,
} from '../utils/format';
import { getSpeechRecognitionCtor, type BrowserSpeechRecognition } from '../utils/voice';
import { buildPromptSuggestions } from '../utils/promptSuggestions';
import { ConfirmDialog } from './ConfirmDialog';
import { countDiffLines, DiffView, extractToolDiff } from './DiffView';
import { DockedApprovals, formatAutoReview } from './DockedApprovals';
import { IconButton } from './IconButton';
import { ProgressBar } from './ui/ProgressBar';
import { useListboxNavigation } from './ui/useListboxNavigation';
import { MarkdownMessage } from './MarkdownMessage';
import {
  SessionToolsDrawer,
  type BtwEntry,
  type LiveDelegationInfo,
  type ToolTab,
} from './SessionToolsDrawer';
import { VoiceModeOverlay } from './VoiceModeOverlay';
import { AccessibleDialog } from './ui/AccessibleDialog';

export interface TimelineEntry {
  id: string;
  kind: 'user' | 'agent' | 'thought' | 'tool' | 'notice';
  text: string;
  ts?: string;
  attachments?: Array<{ attachment_id?: string; filename: string; mime_type?: string }>;
  toolCallId?: string;
  toolTitle?: string;
  toolKind?: string;
  toolStatus?: string;
  rawInput?: unknown;
  rawOutput?: unknown;
  diff?: string;
  autoReview?: AutoReviewMetadata;
  noticeLabel?: string;
  noticeCommand?: string;
  noticeTone?: 'info' | 'warning' | 'error';
}

export interface PlanStepItem {
  title: string;
  status: 'pending' | 'in_progress' | 'done' | 'skipped' | 'failed' | string;
}

const LEADING_SLASH_COMMAND_RE = /^\/([A-Za-z][A-Za-z0-9_-]{0,63})(?:\s|$)/;

export interface ContextRescueInfo {
  percent: number;
  usedTokens: number;
  contextSize: number;
  isCritical: boolean;
}

export const CONTEXT_RESCUE_WARNING_PCT = 80;
export const CONTEXT_RESCUE_CRITICAL_PCT = 90;
export const CONTEXT_RESCUE_REARM_STEP_PCT = 5;

export function evaluateContextRescue(
  usedTokens: number,
  contextSize: number,
  isRunning: boolean,
  dismissedAtPct: number | null
): ContextRescueInfo | null {
  if (contextSize <= 0 || usedTokens <= 0 || isRunning) return null;
  const percent = Math.min(100, Math.max(0, Math.round((usedTokens / contextSize) * 100)));
  if (percent < CONTEXT_RESCUE_WARNING_PCT) return null;
  if (dismissedAtPct != null) {
    const crossedCritical =
      dismissedAtPct < CONTEXT_RESCUE_CRITICAL_PCT && percent >= CONTEXT_RESCUE_CRITICAL_PCT;
    const climbedEnough = percent >= dismissedAtPct + CONTEXT_RESCUE_REARM_STEP_PCT;
    if (!crossedCritical && !climbedEnough) return null;
  }
  return {
    percent,
    usedTokens,
    contextSize,
    isCritical: percent >= CONTEXT_RESCUE_CRITICAL_PCT,
  };
}

export interface TurnOutlineItem {
  turnNumber: number;
  timelineIndex: number;
  id: string;
  preview: string;
  ts: string;
  toolCount: number;
}

export function extractTurnOutline(timeline: TimelineEntry[]): TurnOutlineItem[] {
  const turns: TurnOutlineItem[] = [];
  for (let i = 0; i < timeline.length; i++) {
    const entry = timeline[i];
    if (entry.kind !== 'user') continue;
    let toolCount = 0;
    for (let j = i + 1; j < timeline.length && timeline[j].kind !== 'user'; j++) {
      if (timeline[j].kind === 'tool') toolCount++;
    }
    const cleaned = entry.text.replace(/\s+/g, ' ').trim();
    const preview =
      cleaned ||
      (entry.attachments && entry.attachments.length > 0
        ? `[${entry.attachments.length} attachment${entry.attachments.length === 1 ? '' : 's'}]`
        : '(empty prompt)');
    turns.push({
      turnNumber: turns.length + 1,
      timelineIndex: i,
      id: entry.id,
      preview: preview.slice(0, 160),
      ts: entry.ts || '',
      toolCount,
    });
  }
  return turns;
}

export function buildExportFilename(title: string, sessionId: string): string {
  const slug = (title || 'gravity-well-chat')
    .toLowerCase()
    .replace(/[^a-z0-9]+/g, '-')
    .replace(/^-+|-+$/g, '')
    .slice(0, 48);
  const shortId = (sessionId || 'session').slice(0, 8);
  return `${slug || 'gravity-well-chat'}-${shortId}.md`;
}

export function exportSessionToMarkdown(
  session: SessionSnapshot,
  timeline: TimelineEntry[]
): string {
  const lines: string[] = [];
  const title = (session.title || 'Untitled Session').trim();
  const modelOpt = (session.config_options || []).find((c) => c.id === 'model');
  lines.push(`# ${title}`);
  lines.push('');
  lines.push(`- **Session ID:** \`${session.session_id}\``);
  if (session.cwd) lines.push(`- **Workspace:** \`${session.cwd}\``);
  if (modelOpt?.currentValue) lines.push(`- **Model:** \`${modelOpt.currentValue}\``);
  lines.push(`- **Exported:** ${new Date().toISOString()}`);
  lines.push('');
  lines.push('---');
  lines.push('');

  for (const entry of timeline) {
    if (entry.kind === 'user') {
      lines.push('## You');
      lines.push('');
      if (entry.attachments && entry.attachments.length > 0) {
        lines.push(
          `_Attachments: ${entry.attachments.map((a) => `\`${a.filename}\``).join(', ')}_`
        );
        lines.push('');
      }
      if (entry.text.trim()) {
        lines.push(entry.text.trim());
        lines.push('');
      }
    } else if (entry.kind === 'agent') {
      lines.push('## Antigravity');
      lines.push('');
      lines.push(entry.text.trim());
      lines.push('');
    } else if (entry.kind === 'thought' && entry.text.trim()) {
      lines.push('<details>');
      lines.push('<summary>Thinking</summary>');
      lines.push('');
      lines.push(entry.text.trim());
      lines.push('');
      lines.push('</details>');
      lines.push('');
    } else if (entry.kind === 'tool') {
      const label = entry.toolTitle || entry.toolKind || 'Tool call';
      const status = entry.toolStatus ? ` (${entry.toolStatus})` : '';
      lines.push('<details>');
      lines.push(`<summary>Tool: ${label}${status}</summary>`);
      lines.push('');
      if (entry.text.trim()) {
        lines.push('```text');
        lines.push(entry.text.trim());
        lines.push('```');
        lines.push('');
      }
      if (entry.diff) {
        lines.push('```diff');
        lines.push(entry.diff.trim());
        lines.push('```');
        lines.push('');
      }
      lines.push('</details>');
      lines.push('');
    } else if (entry.kind === 'notice' && entry.text.trim()) {
      const prefix = entry.noticeLabel ? `**[${entry.noticeLabel}]** ` : '';
      lines.push(`> ${prefix}${entry.text.trim()}`);
      lines.push('');
    }
  }
  return `${lines.join('\n').trimEnd()}\n`;
}

export interface ActiveStallAlert {
  key: string;
  message: string;
}

export function extractActiveStallAlert(
  events: GatewayEvent[],
  isRunning: boolean
): ActiveStallAlert | null {
  if (!isRunning) return null;
  for (let i = events.length - 1; i >= 0; i--) {
    const ev = events[i];
    if (ev.type === 'turn_stalled') {
      const msg = String(ev.payload.message || '').trim() ||
        'Turn has been quiet for a while — still running.';
      const turnId = String(ev.payload.turn_id || '');
      const eventToken = ev.seq || ev.cursor || ev.ts || String(i);
      return {
        key: `${turnId}:${eventToken}`,
        message: msg,
      };
    }
    if (
      ev.type === 'user_message_chunk' ||
      ev.type === 'agent_thought_chunk' ||
      ev.type === 'agent_message_chunk' ||
      ev.type === 'tool_call' ||
      ev.type === 'tool_call_update' ||
      ev.type === 'permission_requested' ||
      ev.type === 'question_requested' ||
      ev.type === 'system_notice' ||
      ev.type === 'turn_completed' ||
      ev.type === 'session_closed'
    ) {
      return null;
    }
  }
  return null;
}

export function extractActiveStallMessage(
  events: GatewayEvent[],
  isRunning: boolean
): string | null {
  return extractActiveStallAlert(events, isRunning)?.message ?? null;
}

export function parseLeadingSlashCommand(text: string): string | null {
  const trimmed = text.trim();
  if (!trimmed.startsWith('/')) return null;
  const match = LEADING_SLASH_COMMAND_RE.exec(trimmed);
  return match ? match[1].toLowerCase() : null;
}

export function reduceEventsToTimeline(events: GatewayEvent[]): TimelineEntry[] {
  const entries: TimelineEntry[] = [];
  const toolIndexById = new Map<string, number>();
  let breakNext = false;

  for (const ev of events) {
    const p = ev.payload || {};

    if (ev.type === 'system_notice') {
      const msg = String(p.message || p.text || '').trim();
      if (msg) {
        const rawTone = String(p.tone || 'info').toLowerCase();
        const noticeTone: TimelineEntry['noticeTone'] =
          rawTone === 'error' ? 'error' : rawTone === 'warning' ? 'warning' : 'info';
        entries.push({
          id: `sn-${ev.cursor}-${ev.seq}`,
          kind: 'notice',
          text: msg,
          ts: ev.ts,
          noticeLabel: typeof p.label === 'string' && p.label.trim() ? p.label.trim() : undefined,
          noticeCommand:
            typeof p.command === 'string' && p.command.trim() ? p.command.trim().toLowerCase() : undefined,
          noticeTone,
        });
      }
      breakNext = true;
      continue;
    }
    if (ev.type === 'turn_completed') {
      const last = entries[entries.length - 1];
      const slashCmd = last && last.kind === 'user' ? parseLeadingSlashCommand(last.text) : null;
      if (slashCmd) {
        const embedded =
          p.notice && typeof p.notice === 'object' ? (p.notice as Record<string, unknown>) : null;
        const stopReason = String(p.stop_reason || 'end_turn');
        const msg =
          (embedded && typeof embedded.message === 'string' && embedded.message.trim()) ||
          (stopReason === 'cancelled'
            ? slashCmd === 'compact'
              ? 'Compaction cancelled.'
              : `/${slashCmd} was cancelled.`
            : slashCmd === 'compact'
              ? 'Conversation compacted.'
              : `/${slashCmd} completed.`);
        const rawTone =
          (embedded && typeof embedded.tone === 'string' ? embedded.tone.toLowerCase() : null) ||
          (stopReason === 'end_turn' ? 'info' : 'warning');
        const noticeTone: TimelineEntry['noticeTone'] =
          rawTone === 'error' ? 'error' : rawTone === 'warning' ? 'warning' : 'info';
        const label =
          (embedded && typeof embedded.label === 'string' && embedded.label.trim()) ||
          (slashCmd === 'compact' ? 'COMPACT' : 'SLASH COMMAND');
        entries.push({
          id: `tc-notice-${ev.cursor}-${ev.seq}`,
          kind: 'notice',
          text: msg,
          ts: ev.ts,
          noticeLabel: label,
          noticeCommand: slashCmd,
          noticeTone,
        });
      }
      breakNext = true;
      continue;
    }
    if (ev.type === 'permission_auto_approved') {
      const title = String(p.title || p.tool_kind || 'tool action');
      entries.push({
        id: `n-${ev.cursor}-${ev.seq}`,
        kind: 'notice',
        text: `Auto-approved by project rule: ${title}`,
        ts: ev.ts,
        noticeTone: 'info',
      });
      continue;
    }
    if (ev.type === 'session_status') {
      const st = String(p.status || '');
      const reason = typeof p.reason === 'string' ? p.reason.trim() : '';
      if (st === 'error' && reason && reason.toLowerCase() !== 'cancelled') {
        entries.push({
          id: `err-${ev.cursor}-${ev.seq}`,
          kind: 'notice',
          text: `Session error: ${reason}`,
          ts: ev.ts,
          noticeTone: 'error',
        });
      }
      if (st === 'running' || st === 'idle' || st === 'error' || st === 'closed') {
        breakNext = true;
      }
      continue;
    }

    if (ev.type === 'user_message_chunk') {
      const text = String(p.text || '');
      const atts = Array.isArray(p.attachments)
        ? (p.attachments as Array<{ attachment_id?: string; filename: string; mime_type?: string }>)
        : undefined;
      if (!text && (!atts || atts.length === 0)) continue;
      const last = entries[entries.length - 1];
      if (!breakNext && !atts && !p.parts && last && last.kind === 'user' && !last.attachments) {
        last.text += text;
      } else {
        entries.push({
          id: `u-${ev.cursor}-${ev.seq}`,
          kind: 'user',
          text,
          ts: ev.ts,
          attachments: atts,
        });
      }
      breakNext = false;
    } else if (ev.type === 'agent_thought_chunk') {
      const text = String(p.text || '');
      if (!text) continue;
      const last = entries[entries.length - 1];
      if (!breakNext && last && last.kind === 'thought') {
        last.text += text;
      } else {
        entries.push({ id: `th-${ev.cursor}-${ev.seq}`, kind: 'thought', text, ts: ev.ts });
      }
      breakNext = false;
    } else if (ev.type === 'agent_message_chunk') {
      const text = String(p.text || '');
      if (!text) continue;
      const last = entries[entries.length - 1];
      if (!breakNext && last && last.kind === 'agent') {
        last.text += text;
      } else {
        entries.push({ id: `a-${ev.cursor}-${ev.seq}`, kind: 'agent', text, ts: ev.ts });
      }
      breakNext = false;
    } else if (ev.type === 'tool_call' || ev.type === 'tool_call_update') {
      breakNext = false;
      const toolCallId = String(p.tool_call_id || p.toolCallId || `tc-${ev.cursor}`);
      const existingIdx = toolIndexById.get(toolCallId);
      const rawInput = p.raw_input !== undefined ? p.raw_input : p.rawInput;
      const rawOutput = p.raw_output !== undefined ? p.raw_output : p.rawOutput;
      const diff = extractToolDiff(p, rawInput, rawOutput);
      const autoReview =
        p.auto_review && typeof p.auto_review === 'object'
          ? (p.auto_review as AutoReviewMetadata)
          : undefined;
      if (existingIdx !== undefined) {
        const prev = entries[existingIdx];
        const nextInput = rawInput !== undefined ? rawInput : prev.rawInput;
        const nextOutput = rawOutput !== undefined ? rawOutput : prev.rawOutput;
        entries[existingIdx] = {
          ...prev,
          toolTitle: (p.title as string) || prev.toolTitle,
          toolKind: (p.kind as string) || prev.toolKind,
          toolStatus: (p.status as string) || prev.toolStatus,
          rawInput: nextInput,
          rawOutput: nextOutput,
          diff: diff || prev.diff || extractToolDiff(undefined, nextInput, nextOutput),
          autoReview: autoReview ?? prev.autoReview,
        };
      } else {
        toolIndexById.set(toolCallId, entries.length);
        entries.push({
          id: `t-${toolCallId}`,
          kind: 'tool',
          text: '',
          ts: ev.ts,
          toolCallId,
          toolTitle: String(p.title || p.kind || 'Tool call'),
          toolKind: p.kind ? String(p.kind) : undefined,
          toolStatus: p.status ? String(p.status) : 'in_progress',
          rawInput,
          rawOutput,
          diff,
          autoReview,
        });
      }
    }
  }
  return entries;
}

function extractLatestPlanSteps(timeline: TimelineEntry[]): PlanStepItem[] {
  for (let i = timeline.length - 1; i >= 0; i--) {
    const entry = timeline[i];
    if (entry.kind !== 'tool') continue;
    const title = (entry.toolTitle || '').toLowerCase();
    if (!title.includes('update_steps')) continue;
    const input = entry.rawInput as Record<string, unknown> | undefined;
    if (input && Array.isArray(input.steps)) {
      return input.steps
        .filter((s): s is Record<string, unknown> => Boolean(s && typeof s === 'object'))
        .map((s) => ({
          title: String(s.title || ''),
          status: String(s.status || 'pending'),
        }))
        .filter((s) => Boolean(s.title));
    }
  }
  return [];
}

function extractLiveDelegations(timeline: TimelineEntry[]): LiveDelegationInfo[] {
  const out: LiveDelegationInfo[] = [];
  for (const entry of timeline) {
    if (entry.kind !== 'tool') continue;
    const title = (entry.toolTitle || '').toLowerCase();
    if (!title.includes('subagent') && !title.includes('swarm')) continue;
    const input = (entry.rawInput as Record<string, unknown> | undefined) || {};
    const name = String(input.Role || input.name || input.TypeName || entry.toolTitle || 'worker');
    out.push({
      id: entry.id,
      name,
      status: entry.toolStatus || 'in_progress',
      toolCallId: entry.toolCallId,
    });
  }
  return out;
}

const FALLBACK_THOUGHTS: ConfigOptionChoice[] = [
  { value: 'low', name: 'low' },
  { value: 'medium', name: 'medium' },
  { value: 'high', name: 'high' },
  { value: 'xhigh', name: 'xhigh' },
];

const FALLBACK_MODES: ConfigOptionChoice[] = [
  { value: 'default', name: 'Ask', description: 'Ask before running mutating tools' },
  { value: 'accept-edits', name: 'Accept edits', description: 'Auto-approve file edits' },
  { value: 'auto', name: 'Auto', description: 'Auto-approve all tool calls (higher risk)' },
  { value: 'plan', name: 'Plan', description: 'Read-only planning mode' },
];

const LOCAL_SLASH_COMMANDS: SlashCommandInfo[] = [
  { name: 'btw', description: 'Ask a non-blocking side question' },
  { name: 'diff', description: 'Open Git working-tree & branch diff' },
  { name: 'codesearch', description: 'Search workspace code' },
  { name: 'context', description: 'Open Chat Settings & context breakdown' },
  { name: 'swarm', description: 'Open Subagents & Swarm Board' },
  { name: 'plan', description: 'Switch to plan mode or draft a plan' },
  { name: 'compact', description: 'Compact conversation context window' },
  { name: 'clear', description: 'Clear current conversation context' },
];

const MAX_ATTACHMENT_BYTES = 10 * 1024 * 1024; // 10 MiB

interface PendingAttachmentItem {
  localId: string;
  filename: string;
  sizeBytes: number;
  mimeType: string;
  previewUrl?: string;
  status: 'uploading' | 'uploaded' | 'failed';
  uploaded?: AttachmentUploadResponse;
  error?: string;
}

interface ChatConsoleProps {
  client: GatewayClient;
  session: SessionSnapshot;
  events: GatewayEvent[];
  streamState: StreamState;
  latestCursor: number;
  initialDraft?: string;
  onInitialDraftConsumed?: () => void;
  onBack?: () => void;
  onSessionUpdated: (snapshot: SessionSnapshot) => void;
  onRefreshEvents: (sessionId: string) => void;
  onRenameSession?: () => void;
  onTogglePin?: () => void;
  onToggleArchive?: () => void;
  onForkSession?: () => void;
  onCloseSession?: () => void;
  onDeletePermanent?: () => void;
}

function draftStorageKey(sessionId: string): string {
  return `gw_draft_${sessionId}`;
}

function CollapsibleThought({ text, streaming }: { text: string; streaming?: boolean }) {
  const [open, setOpen] = useState(false);
  const [elapsedSec, setElapsedSec] = useState(0);
  const contentId = useId();

  useEffect(() => {
    if (!streaming) return;
    const t = window.setInterval(() => setElapsedSec((s) => s + 1), 1000);
    return () => window.clearInterval(t);
  }, [streaming]);

  const tailPreview = useMemo(() => {
    const lines = text.trim().split('\n').filter(Boolean);
    return lines.slice(-2).join(' · ');
  }, [text]);

  return (
    <div className="rounded-[10px] bg-signal-violet-dim/45 border border-signal-violet/30 overflow-hidden">
      <button
        type="button"
        aria-expanded={open}
        aria-controls={contentId}
        onClick={() => setOpen((v) => !v)}
        className="w-full px-3 py-2 flex items-center justify-between gap-2 text-xs font-mono text-signal-violet"
      >
        <span className="inline-flex items-center gap-1.5 min-w-0">
          <Brain className={`w-3.5 h-3.5 shrink-0 ${streaming ? 'animate-pulse' : ''}`} />
          <span className="shrink-0">
            THINKING · {text.length} chars{streaming && elapsedSec > 0 ? ` · ${elapsedSec}s` : ''}
          </span>
        </span>
        {open ? <ChevronDown className="w-3.5 h-3.5 shrink-0" /> : <ChevronRight className="w-3.5 h-3.5 shrink-0" />}
      </button>
      {!open && streaming && tailPreview && (
        <div className="px-3 pb-2 text-[11px] text-ink-muted line-clamp-2 italic">
          {tailPreview}
        </div>
      )}
      {open && (
        <div
          id={contentId}
          className="px-3 pb-3 text-xs text-ink-secondary whitespace-pre-wrap border-t border-signal-violet/20 pt-2"
        >
          {text}
        </div>
      )}
    </div>
  );
}

function CollapsibleToolCard({
  entry,
  forceOpen,
}: {
  entry: TimelineEntry;
  forceOpen?: boolean;
}) {
  const [open, setOpen] = useState(Boolean(entry.diff));
  const contentId = useId();
  const done = entry.toolStatus === 'completed' || entry.toolStatus === 'done';
  const failed = entry.toolStatus === 'failed' || entry.toolStatus === 'error';
  const running = !done && !failed;
  const [elapsedSec, setElapsedSec] = useState(0);

  useEffect(() => {
    if (forceOpen) setOpen(true);
  }, [forceOpen]);

  useEffect(() => {
    if (!running) return;
    const t = window.setInterval(() => setElapsedSec((s) => s + 1), 1000);
    return () => window.clearInterval(t);
  }, [running]);

  const diffCounts = useMemo(() => countDiffLines(entry.diff), [entry.diff]);

  const inputStr =
    entry.rawInput !== undefined
      ? typeof entry.rawInput === 'string'
        ? entry.rawInput
        : JSON.stringify(entry.rawInput, null, 2)
      : '';
  const outputStr =
    entry.rawOutput !== undefined
      ? typeof entry.rawOutput === 'string'
        ? entry.rawOutput
        : JSON.stringify(entry.rawOutput, null, 2)
      : '';

  return (
    <div
      id={entry.toolCallId ? `tool-${entry.toolCallId}` : undefined}
      className="rounded-[10px] bg-stratum-base border border-hairline overflow-hidden"
    >
      <button
        type="button"
        aria-expanded={open}
        aria-controls={contentId}
        onClick={() => setOpen((v) => !v)}
        className="w-full px-3 py-2 flex items-center justify-between gap-2 text-xs"
      >
        <span className="inline-flex items-center gap-2 min-w-0">
          {done ? (
            <CheckCircle2 className="w-3.5 h-3.5 text-signal-emerald shrink-0" />
          ) : failed ? (
            <X className="w-3.5 h-3.5 text-signal-crimson shrink-0" />
          ) : (
            <Wrench className="w-3.5 h-3.5 text-signal-cyan animate-pulse shrink-0" />
          )}
          <span className="font-mono text-ink-primary truncate">{entry.toolTitle}</span>
          {entry.toolKind && (
            <span className="px-1.5 py-0.5 rounded bg-stratum-raised text-[10px] font-mono text-ink-muted shrink-0">
              {entry.toolKind}
            </span>
          )}
          {(() => {
            const arInfo = formatAutoReview(entry.autoReview);
            if (!arInfo) return null;
            return (
              <span
                title={arInfo.detail ? `Auto Review: ${arInfo.detail}` : arInfo.badge}
                className={`px-1.5 py-0.5 rounded text-[10px] font-mono shrink-0 ${
                  arInfo.escalated
                    ? 'bg-signal-amber-dim border border-signal-amber/40 text-signal-amber'
                    : 'bg-signal-cyan-dim border border-signal-cyan/40 text-signal-cyan'
                }`}
              >
                {arInfo.badge}
              </span>
            );
          })()}
          {(diffCounts.additions > 0 || diffCounts.deletions > 0) && (
            <span className="px-1.5 py-0.5 rounded bg-stratum-well text-[10px] font-mono tnum shrink-0">
              <span className="text-signal-emerald">+{diffCounts.additions}</span>{' '}
              <span className="text-signal-crimson">-{diffCounts.deletions}</span>
            </span>
          )}
        </span>
        <span className="inline-flex items-center gap-1.5 shrink-0 text-[10.5px] font-mono text-ink-muted tnum">
          {entry.toolStatus}
          {running && elapsedSec > 0 ? ` · ${elapsedSec}s` : ''}
          {open ? <ChevronDown className="w-3.5 h-3.5" /> : <ChevronRight className="w-3.5 h-3.5" />}
        </span>
      </button>

      {open && (
        <div id={contentId} className="px-3 pb-3 pt-2 border-t border-hairline space-y-2">
          {entry.diff && <DiffView diffText={entry.diff} compact />}
          {inputStr && inputStr !== '{}' && (
            <div>
              <div className="text-[10px] font-mono uppercase text-ink-muted mb-1">Input</div>
              <ScrollableRegion
                as="pre"
                role="group"
                label={entry.toolTitle ? `${entry.toolTitle} input` : 'Tool input'}
                className="rounded-[8px] bg-stratum-well border border-hairline p-2.5 text-[11.5px] font-mono text-ink-secondary overflow-x-auto max-h-40 m-0"
              >
                {inputStr}
              </ScrollableRegion>
            </div>
          )}
          {outputStr && outputStr !== '{}' && (
            <div>
              <div className="text-[10px] font-mono uppercase text-ink-muted mb-1">Output</div>
              <ScrollableRegion
                as="pre"
                role="group"
                label={entry.toolTitle ? `${entry.toolTitle} output` : 'Tool output'}
                className="rounded-[8px] bg-stratum-well border border-hairline p-2.5 text-[11.5px] font-mono text-ink-primary overflow-x-auto max-h-48 m-0"
              >
                {outputStr}
              </ScrollableRegion>
            </div>
          )}
        </div>
      )}
    </div>
  );
}

export function ChatConsole({
  client,
  session,
  events,
  streamState,
  latestCursor,
  initialDraft,
  onInitialDraftConsumed,
  onBack,
  onSessionUpdated,
  onRefreshEvents,
  onRenameSession,
  onTogglePin,
  onToggleArchive,
  onForkSession,
  onCloseSession,
  onDeletePermanent,
}: ChatConsoleProps) {
  const [draft, setDraft] = useState<string>(() => {
    if (initialDraft) return initialDraft;
    try {
      return localStorage.getItem(draftStorageKey(session.session_id)) || '';
    } catch {
      return '';
    }
  });
  const [cursorPos, setCursorPos] = useState(0);
  const [sending, setSending] = useState(false);
  const [pendingAttachments, setPendingAttachments] = useState<PendingAttachmentItem[]>([]);
  const [errorBanner, setErrorBanner] = useState<string | null>(null);
  const { isCopied, copy } = useCopyFeedback();

  const [configOpen, setConfigOpen] = useState(false);
  const [modeMenuOpen, setModeMenuOpen] = useState(false);
  const [headerMenuOpen, setHeaderMenuOpen] = useState(false);
  const [rulesModalOpen, setRulesModalOpen] = useState(false);
  const [projectRules, setProjectRules] = useState<PermissionRuleItem[]>([]);
  const [rulesLoading, setRulesLoading] = useState(false);
  const [rulesError, setRulesError] = useState<string | null>(null);
  const [ecoModels, setEcoModels] = useState<EcosystemModelItem[]>([]);

  const [toolsOpen, setToolsOpen] = useState(false);
  const [toolsInitialTab, setToolsInitialTab] = useState<ToolTab>('git');
  const [toolsInitialSearch, setToolsInitialSearch] = useState('');
  const [toolsInitialBtw, setToolsInitialBtw] = useState('');
  const [btwHistory, setBtwHistory] = useState<BtwEntry[]>([]);
  const [forcedOpenToolId, setForcedOpenToolId] = useState<string | null>(null);

  const [voiceModeOpen, setVoiceModeOpen] = useState(false);
  const [renameDialogOpen, setRenameDialogOpen] = useState(false);
  const [editingQueueId, setEditingQueueId] = useState<string | null>(null);
  const [editingQueueText, setEditingQueueText] = useState('');
  const [stepsExpanded, setStepsExpanded] = useState(false);
  const [showJumpBottom, setShowJumpBottom] = useState(false);
  const [turnOutlineOpen, setTurnOutlineOpen] = useState(false);
  const [turnOutlineFilter, setTurnOutlineFilter] = useState('');
  const [activeTurnIdx, setActiveTurnIdx] = useState(0);
  const [fullscreenComposerOpen, setFullscreenComposerOpen] = useState(false);
  const [dismissedRescueAtPct, setDismissedRescueAtPct] = useState<number | null>(null);
  const [dismissedStallKey, setDismissedStallKey] = useState<string | null>(null);
  const [dismissedSuggestionTurnId, setDismissedSuggestionTurnId] = useState<string | null>(null);
  const suggestionHoldTimerRef = useRef<number | null>(null);
  const suggestionHoldFiredRef = useRef(false);

  const [dictating, setDictating] = useState(false);
  const dictationRef = useRef<BrowserSpeechRecognition | null>(null);
  const dictationBaseRef = useRef('');
  const [resuming, setResuming] = useState(false);

  // @file / @agent & /command autocomplete
  const [fileMatches, setFileMatches] = useState<WorkspaceFileItem[]>([]);
  const [activeMention, setActiveMention] = useState<{
    kind: '@' | '/';
    query: string;
    start: number;
    end: number;
  } | null>(null);

  const scrollRef = useRef<HTMLDivElement | null>(null);
  const stickToBottomRef = useRef(true);
  const modeMenuRef = useRef<HTMLDivElement | null>(null);
  const headerMenuRef = useRef<HTMLDivElement | null>(null);
  const configTriggerRef = useRef<HTMLButtonElement | null>(null);
  const configPopoverRef = useRef<HTMLDivElement | null>(null);

  useEffect(() => {
    if (!configOpen) return;
    const onMouseDown = (e: MouseEvent) => {
      const target = e.target as Node;
      if (
        configPopoverRef.current &&
        !configPopoverRef.current.contains(target) &&
        configTriggerRef.current &&
        !configTriggerRef.current.contains(target)
      ) {
        setConfigOpen(false);
      }
    };
    const onKeyDown = (e: KeyboardEvent) => {
      if (e.key === 'Escape') {
        setConfigOpen(false);
        configTriggerRef.current?.focus();
      }
    };
    document.addEventListener('mousedown', onMouseDown);
    document.addEventListener('keydown', onKeyDown);
    return () => {
      document.removeEventListener('mousedown', onMouseDown);
      document.removeEventListener('keydown', onKeyDown);
    };
  }, [configOpen]);

  useEffect(() => {
    if (!modeMenuOpen) return;
    const onMouseDown = (e: MouseEvent) => {
      if (modeMenuRef.current && !modeMenuRef.current.contains(e.target as Node)) {
        setModeMenuOpen(false);
      }
    };
    const onKeyDown = (e: KeyboardEvent) => {
      if (e.key === 'Escape') setModeMenuOpen(false);
    };
    document.addEventListener('mousedown', onMouseDown);
    document.addEventListener('keydown', onKeyDown);
    return () => {
      document.removeEventListener('mousedown', onMouseDown);
      document.removeEventListener('keydown', onKeyDown);
    };
  }, [modeMenuOpen]);

  useEffect(() => {
    if (!headerMenuOpen) return;
    const onMouseDown = (e: MouseEvent) => {
      if (headerMenuRef.current && !headerMenuRef.current.contains(e.target as Node)) {
        setHeaderMenuOpen(false);
      }
    };
    const onKeyDown = (e: KeyboardEvent) => {
      if (e.key === 'Escape') setHeaderMenuOpen(false);
    };
    document.addEventListener('mousedown', onMouseDown);
    document.addEventListener('keydown', onKeyDown);
    return () => {
      document.removeEventListener('mousedown', onMouseDown);
      document.removeEventListener('keydown', onKeyDown);
    };
  }, [headerMenuOpen]);
  const fileInputRef = useRef<HTMLInputElement | null>(null);
  const fullscreenFileInputRef = useRef<HTMLInputElement | null>(null);
  const textareaRef = useRef<HTMLTextAreaElement | null>(null);
  const fullscreenTextareaRef = useRef<HTMLTextAreaElement | null>(null);
  const pendingSelectionRef = useRef<{ target: 'inline' | 'fullscreen'; pos: number } | null>(null);
  const userTurnRefs = useRef<Map<string, HTMLDivElement>>(new Map());

  const timeline = useMemo(() => reduceEventsToTimeline(events), [events]);
  const userTurns = useMemo(() => extractTurnOutline(timeline), [timeline]);
  const planSteps = useMemo(() => extractLatestPlanSteps(timeline), [timeline]);
  const liveDelegations = useMemo(() => extractLiveDelegations(timeline), [timeline]);

  // Consume initialDraft if provided
  useEffect(() => {
    if (initialDraft) {
      setDraft(initialDraft);
      onInitialDraftConsumed?.();
    }
  }, [initialDraft, onInitialDraftConsumed]);

  // Persist draft per session in localStorage
  useEffect(() => {
    try {
      if (draft) {
        localStorage.setItem(draftStorageKey(session.session_id), draft);
      } else {
        localStorage.removeItem(draftStorageKey(session.session_id));
      }
    } catch {
      // ignore storage errors
    }
  }, [draft, session.session_id]);

  // Cleanup image preview object URLs on unmount
  useEffect(() => {
    return () => {
      for (const att of pendingAttachments) {
        if (att.previewUrl) URL.revokeObjectURL(att.previewUrl);
      }
    };
  }, []);

  // Load host model catalog when config opens
  useEffect(() => {
    if (!configOpen) return;
    client
      .listModels()
      .then((res) => setEcoModels(res.items || []))
      .catch(() => {});
  }, [configOpen, client]);

  // Load project permission rules when modal opens
  useEffect(() => {
    if (!rulesModalOpen) {
      setRulesError(null);
      return;
    }
    let cancelled = false;
    setRulesLoading(true);
    setRulesError(null);
    client
      .listPermissionRules(session.cwd)
      .then((res) => {
        if (!cancelled) setProjectRules(res.items || []);
      })
      .catch((err) => {
        if (!cancelled) {
          setProjectRules([]);
          setRulesError(formatUserError(err, 'Failed to load permission rules.'));
        }
      })
      .finally(() => {
        if (!cancelled) setRulesLoading(false);
      });
    return () => {
      cancelled = true;
    };
  }, [rulesModalOpen, session.cwd, client]);

  // Abort active speech dictation on unmount or session switch
  useEffect(() => {
    return () => {
      if (dictationRef.current) {
        dictationRef.current.onend = null;
        dictationRef.current.onerror = null;
        dictationRef.current.onresult = null;
        try {
          dictationRef.current.abort();
        } catch {
          // ignore
        }
        dictationRef.current = null;
      }
      setDictating(false);
    };
  }, [session.session_id]);

  // Smart auto-scroll
  useEffect(() => {
    const el = scrollRef.current;
    if (!el) return;
    if (stickToBottomRef.current) {
      el.scrollTop = el.scrollHeight;
    }
  }, [timeline.length, events.length, session.session_id]);

  // Reset per-session ergonomic UI states
  useEffect(() => {
    setDismissedRescueAtPct(null);
    setDismissedStallKey(null);
    setDismissedSuggestionTurnId(null);
    setTurnOutlineOpen(false);
    setTurnOutlineFilter('');
    setFullscreenComposerOpen(false);
    return () => {
      if (suggestionHoldTimerRef.current !== null) {
        window.clearTimeout(suggestionHoldTimerRef.current);
        suggestionHoldTimerRef.current = null;
      }
    };
  }, [session.session_id]);

  // Keep active turn synced to latest when pinned to bottom
  useEffect(() => {
    if (userTurns.length === 0) {
      setActiveTurnIdx(0);
    } else if (stickToBottomRef.current) {
      setActiveTurnIdx(userTurns.length - 1);
    } else {
      setActiveTurnIdx((prev) => Math.min(prev, userTurns.length - 1));
    }
  }, [userTurns.length]);

  function handleScroll() {
    const el = scrollRef.current;
    if (!el) return;
    const distance = el.scrollHeight - el.scrollTop - el.clientHeight;
    const nearBottom = distance < 80;
    stickToBottomRef.current = nearBottom;
    setShowJumpBottom(!nearBottom && el.scrollHeight > el.clientHeight + 160);

    if (userTurns.length >= 2) {
      const containerTop = el.getBoundingClientRect().top + 24;
      let currentIdx = 0;
      for (let i = 0; i < userTurns.length; i++) {
        const node = userTurnRefs.current.get(userTurns[i].id);
        if (node && node.getBoundingClientRect().top <= containerTop) {
          currentIdx = i;
        }
      }
      setActiveTurnIdx(currentIdx);
    }
  }

  function jumpToTurn(turnIdx: number) {
    if (turnIdx < 0 || turnIdx >= userTurns.length) return;
    const target = userTurns[turnIdx];
    const node = userTurnRefs.current.get(target.id);
    stickToBottomRef.current = false;
    setActiveTurnIdx(turnIdx);
    if (node && typeof node.scrollIntoView === 'function') {
      node.scrollIntoView({ behavior: 'smooth', block: 'start' });
    }
  }

  function jumpToLatest() {
    const el = scrollRef.current;
    if (!el) return;
    stickToBottomRef.current = true;
    if (typeof el.scrollTo === 'function') {
      el.scrollTo({ top: el.scrollHeight, behavior: 'smooth' });
    } else {
      el.scrollTop = el.scrollHeight;
    }
    setShowJumpBottom(false);
    if (userTurns.length > 0) {
      setActiveTurnIdx(userTurns.length - 1);
    }
  }

  // Detect mid-text @mention or leading /slash autocomplete triggers
  useEffect(() => {
    const pos = Math.min(cursorPos || draft.length, draft.length);
    const beforeCursor = draft.slice(0, pos);

    const slashMatch = /^\/([a-zA-Z0-9_-]*)$/.exec(beforeCursor);
    if (slashMatch) {
      setActiveMention({ kind: '/', query: slashMatch[1], start: 0, end: pos });
      return;
    }

    const atMatch = /(^|\s)@([^\s]*)$/.exec(beforeCursor);
    if (atMatch && session.is_live) {
      const q = atMatch[2];
      const start = pos - q.length - 1;
      setActiveMention({ kind: '@', query: q, start, end: pos });
      const timer = window.setTimeout(() => {
        client
          .searchFiles(session.session_id, q, 12)
          .then((res) => setFileMatches(res.items || []))
          .catch(() => setFileMatches([]));
      }, 150);
      return () => window.clearTimeout(timer);
    }
    setActiveMention(null);
  }, [draft, cursorPos, session.session_id, session.is_live, client]);

  const matchingCommands = useMemo(() => {
    if (activeMention?.kind !== '/') return [];
    const seen = new Set<string>();
    const merged: SlashCommandInfo[] = [];
    for (const c of [...LOCAL_SLASH_COMMANDS, ...(session.available_commands || [])]) {
      const key = c.name.toLowerCase();
      if (!seen.has(key)) {
        seen.add(key);
        merged.push(c);
      }
    }
    const q = activeMention.query.toLowerCase();
    return merged.filter((c) => c.name.toLowerCase().includes(q)).slice(0, 12);
  }, [activeMention, session.available_commands]);

  const matchingAgents = useMemo(() => {
    if (activeMention?.kind !== '@') return [];
    const q = activeMention.query.toLowerCase();
    const names = Array.from(
      new Set([
        ...liveDelegations.map((d) => d.name),
        ...(session.agent ? [session.agent] : []),
      ])
    );
    return names.filter((n) => n.toLowerCase().includes(q)).slice(0, 6);
  }, [activeMention, liveDelegations, session.agent]);

  const configPanelId = useId();
  const planStepsPanelId = useId();

  const slashPopupOpen = activeMention?.kind === '/' && matchingCommands.length > 0;
  const mentionPopupOpen =
    activeMention?.kind === '@' && (matchingAgents.length > 0 || fileMatches.length > 0);
  const autocompleteOpen = slashPopupOpen || mentionPopupOpen;
  const autocompleteItemCount = slashPopupOpen
    ? matchingCommands.length
    : mentionPopupOpen
      ? matchingAgents.length + fileMatches.length
      : 0;

  useLayoutEffect(() => {
    const pending = pendingSelectionRef.current;
    if (!pending) return;
    const el =
      pending.target === 'fullscreen' ? fullscreenTextareaRef.current : textareaRef.current;
    if (!el) return;
    const clamped = Math.max(0, Math.min(pending.pos, el.value.length));
    el.setSelectionRange(clamped, clamped);
    pendingSelectionRef.current = null;
  }, [draft, cursorPos, fullscreenComposerOpen]);

  const selectAutocompleteItem = useCallback(
    (index: number) => {
      const targetComposer = fullscreenComposerOpen ? 'fullscreen' : 'inline';
      const activeTextarea = fullscreenComposerOpen
        ? fullscreenTextareaRef.current
        : textareaRef.current;
      if (slashPopupOpen) {
        const cmd = matchingCommands[index];
        if (!cmd) return;
        const after = activeMention ? draft.slice(activeMention.end) : '';
        const nextDraft = after
          ? after.startsWith(' ')
            ? `/${cmd.name}${after}`
            : `/${cmd.name} ${after}`
          : `/${cmd.name} `;
        const nextCursor = cmd.name.length + 2;
        pendingSelectionRef.current = { target: targetComposer, pos: nextCursor };
        setDraft(nextDraft);
        setCursorPos(nextCursor);
        setActiveMention(null);
        activeTextarea?.focus();
        return;
      }
      if (mentionPopupOpen && activeMention) {
        const before = draft.slice(0, activeMention.start);
        const after = draft.slice(activeMention.end);
        if (index < matchingAgents.length) {
          const agentName = matchingAgents[index];
          if (!agentName) return;
          const nextCursor = before.length + agentName.length + 2;
          pendingSelectionRef.current = { target: targetComposer, pos: nextCursor };
          setDraft(`${before}@${agentName} ${after}`);
          setCursorPos(nextCursor);
        } else {
          const fileItem = fileMatches[index - matchingAgents.length];
          if (!fileItem) return;
          const nextCursor = before.length + fileItem.path.length + 2;
          pendingSelectionRef.current = { target: targetComposer, pos: nextCursor };
          setDraft(`${before}@${fileItem.path} ${after}`);
          setCursorPos(nextCursor);
        }
        setActiveMention(null);
        activeTextarea?.focus();
      }
    },
    [
      fullscreenComposerOpen,
      slashPopupOpen,
      mentionPopupOpen,
      activeMention,
      matchingCommands,
      matchingAgents,
      fileMatches,
      draft,
    ]
  );

  const renderAutocompleteListbox = (positionClassName: string) => (
    <>
      {slashPopupOpen && (
        <div
          id={autocompleteListboxId}
          role="listbox"
          aria-label="Slash commands"
          className={`${positionClassName} rounded-xl bg-stratum-raised border border-hairline-strong max-h-56 overflow-y-auto divide-y divide-hairline z-20`}
        >
          {matchingCommands.map((cmd, idx) => {
            const selected = idx === activeAutocompleteIndex;
            return (
              <button
                key={cmd.name}
                id={getAutocompleteOptionId(idx)}
                type="button"
                role="option"
                aria-selected={selected}
                tabIndex={-1}
                onMouseDown={(e) => e.preventDefault()}
                onMouseEnter={() => setActiveAutocompleteIndex(idx)}
                onClick={() => selectAutocompleteItem(idx)}
                className={`w-full px-3 py-2 text-left hover:bg-stratum-well flex items-center justify-between gap-2 text-xs ${
                  selected ? 'bg-stratum-well' : ''
                }`}
              >
                <span className="font-mono text-signal-cyan">/{cmd.name}</span>
                {cmd.description && (
                  <span className="text-ink-muted truncate">{cmd.description}</span>
                )}
              </button>
            );
          })}
        </div>
      )}

      {mentionPopupOpen && (
        <div
          id={autocompleteListboxId}
          role="listbox"
          aria-label="Mentions"
          className={`${positionClassName} rounded-xl bg-stratum-raised border border-hairline-strong max-h-56 overflow-y-auto divide-y divide-hairline z-20`}
        >
          {matchingAgents.map((agentName, idx) => {
            const selected = idx === activeAutocompleteIndex;
            return (
              <button
                key={`ag-${agentName}`}
                id={getAutocompleteOptionId(idx)}
                type="button"
                role="option"
                aria-selected={selected}
                tabIndex={-1}
                onMouseDown={(e) => e.preventDefault()}
                onMouseEnter={() => setActiveAutocompleteIndex(idx)}
                onClick={() => selectAutocompleteItem(idx)}
                className={`w-full px-3 py-2 text-left hover:bg-stratum-well flex items-center justify-between gap-2 font-mono text-xs ${
                  selected ? 'bg-stratum-well' : ''
                }`}
              >
                <span className="text-signal-violet truncate">@{agentName}</span>
                <span className="text-[10px] text-ink-muted uppercase">AGENT</span>
              </button>
            );
          })}
          {fileMatches.map((f, fIdx) => {
            const idx = matchingAgents.length + fIdx;
            const selected = idx === activeAutocompleteIndex;
            return (
              <button
                key={f.path}
                id={getAutocompleteOptionId(idx)}
                type="button"
                role="option"
                aria-selected={selected}
                tabIndex={-1}
                onMouseDown={(e) => e.preventDefault()}
                onMouseEnter={() => setActiveAutocompleteIndex(idx)}
                onClick={() => selectAutocompleteItem(idx)}
                className={`w-full px-3 py-2 text-left hover:bg-stratum-well flex items-center justify-between gap-2 font-mono text-xs text-ink-primary ${
                  selected ? 'bg-stratum-well' : ''
                }`}
              >
                <span className="truncate">@{f.path}</span>
                {f.size_bytes != null && (
                  <span className="text-[10px] text-ink-muted tnum shrink-0">
                    {formatBytes(f.size_bytes)}
                  </span>
                )}
              </button>
            );
          })}
        </div>
      )}
    </>
  );

  const dismissAutocomplete = useCallback(() => {
    setActiveMention(null);
  }, []);

  const {
    listboxId: autocompleteListboxId,
    activeIndex: activeAutocompleteIndex,
    setActiveIndex: setActiveAutocompleteIndex,
    getOptionId: getAutocompleteOptionId,
    handleKeyDown: handleAutocompleteKeyDown,
  } = useListboxNavigation({
    isOpen: autocompleteOpen,
    itemCount: autocompleteItemCount,
    onSelect: selectAutocompleteItem,
    onClose: dismissAutocomplete,
    resetKey: activeMention ? `${activeMention.kind}:${activeMention.query}` : '',
  });

  const activeAutocompleteAnnouncement = useMemo(() => {
    if (!autocompleteOpen) return '';
    if (slashPopupOpen) {
      const cmd = matchingCommands[activeAutocompleteIndex];
      if (!cmd) return '';
      return `/${cmd.name}${cmd.description ? ` — ${cmd.description}` : ''} (${activeAutocompleteIndex + 1} of ${matchingCommands.length})`;
    }
    if (mentionPopupOpen) {
      if (activeAutocompleteIndex < matchingAgents.length) {
        const name = matchingAgents[activeAutocompleteIndex];
        return name
          ? `@${name} agent (${activeAutocompleteIndex + 1} of ${autocompleteItemCount})`
          : '';
      }
      const fileItem = fileMatches[activeAutocompleteIndex - matchingAgents.length];
      return fileItem
        ? `@${fileItem.path} (${activeAutocompleteIndex + 1} of ${autocompleteItemCount})`
        : '';
    }
    return '';
  }, [
    autocompleteOpen,
    slashPopupOpen,
    mentionPopupOpen,
    matchingCommands,
    matchingAgents,
    fileMatches,
    activeAutocompleteIndex,
    autocompleteItemCount,
  ]);

  function openToolsTab(t: ToolTab, opts: { search?: string; btw?: string } = {}) {
    setToolsInitialTab(t);
    setToolsInitialSearch(opts.search || '');
    setToolsInitialBtw(opts.btw || '');
    setToolsOpen(true);
  }

  function insertToComposer(snippet: string) {
    setDraft((prev) => (prev ? `${prev}\n${snippet}` : snippet));
    window.setTimeout(() => textareaRef.current?.focus(), 0);
  }

  async function sendTextPrompt(text: string, attIds: string[] = []) {
    await client.submitPrompt(session.session_id, {
      text: text || undefined,
      attachment_ids: attIds,
      enqueue_if_busy: true,
      auto_resume: !session.is_live,
      cwd: session.cwd,
    });
  }

  async function handleSend() {
    const text = draft.trim();
    const uploadedIds = pendingAttachments
      .filter((a) => a.status === 'uploaded' && a.uploaded)
      .map((a) => a.uploaded!.attachment_id);
    if ((!text && uploadedIds.length === 0) || sending) return;

    // Client-accelerated local slash commands (work even while streaming!)
    if (uploadedIds.length === 0 && text.startsWith('/')) {
      const [cmd, ...restParts] = text.slice(1).split(/\s+/);
      const arg = restParts.join(' ').trim();
      const lower = cmd.toLowerCase();
      if (lower === 'diff') {
        setDraft('');
        openToolsTab('git');
        return;
      }
      if (lower === 'codesearch' || lower === 'cs' || lower === 'search') {
        setDraft('');
        openToolsTab('search', { search: arg });
        return;
      }
      if (lower === 'btw') {
        setDraft('');
        openToolsTab('btw', { btw: arg });
        return;
      }
      if (lower === 'context') {
        setDraft('');
        setConfigOpen(true);
        return;
      }
      if (lower === 'swarm') {
        setDraft('');
        openToolsTab('subagents');
        return;
      }
    }

    setSending(true);
    setErrorBanner(null);
    try {
      await sendTextPrompt(text, uploadedIds);
      setDraft('');
      try {
        localStorage.removeItem(draftStorageKey(session.session_id));
      } catch {
        // ignore
      }
      for (const att of pendingAttachments) {
        if (att.previewUrl) URL.revokeObjectURL(att.previewUrl);
      }
      setPendingAttachments([]);
      stickToBottomRef.current = true;
    } catch (err) {
      setErrorBanner(err instanceof Error ? err.message : 'Failed to send prompt');
    } finally {
      setSending(false);
    }
  }

  async function handleFileSelect(files: FileList | null) {
    if (!files || files.length === 0) return;
    setErrorBanner(null);
    for (const file of Array.from(files)) {
      const localId = `att_${Date.now()}_${Math.random().toString(36).slice(2, 6)}`;
      const previewUrl = file.type.startsWith('image/') ? URL.createObjectURL(file) : undefined;
      if (file.size > MAX_ATTACHMENT_BYTES) {
        setPendingAttachments((prev) => [
          ...prev,
          {
            localId,
            filename: file.name,
            sizeBytes: file.size,
            mimeType: file.type,
            previewUrl,
            status: 'failed',
            error: 'Exceeds 10 MiB limit',
          },
        ]);
        continue;
      }
      setPendingAttachments((prev) => [
        ...prev,
        {
          localId,
          filename: file.name,
          sizeBytes: file.size,
          mimeType: file.type,
          previewUrl,
          status: 'uploading',
        },
      ]);
      try {
        const uploaded = await client.uploadAttachment(session.session_id, file);
        setPendingAttachments((prev) =>
          prev.map((a) => (a.localId === localId ? { ...a, status: 'uploaded', uploaded } : a))
        );
      } catch (err) {
        setPendingAttachments((prev) =>
          prev.map((a) =>
            a.localId === localId
              ? {
                  ...a,
                  status: 'failed',
                  error: err instanceof Error ? err.message : 'Upload failed',
                }
              : a
          )
        );
      }
    }
    if (fileInputRef.current) fileInputRef.current.value = '';
    if (fullscreenFileInputRef.current) fullscreenFileInputRef.current.value = '';
  }

  async function handleResume(loadHistory: boolean) {
    setResuming(true);
    setErrorBanner(null);
    try {
      const snap = await client.resumeSession(session.session_id, {
        cwd: session.cwd,
        load_history: loadHistory,
      });
      onSessionUpdated(snap);
      onRefreshEvents(session.session_id);
    } catch (err) {
      setErrorBanner(err instanceof Error ? err.message : 'Failed to resume session');
    } finally {
      setResuming(false);
    }
  }

  async function handleConfigUpdate(patch: { model?: string; thought_level?: string; mode?: string }) {
    try {
      const updated = await client.updateSessionConfig(session.session_id, patch);
      onSessionUpdated(updated);
    } catch (err) {
      setErrorBanner(err instanceof Error ? err.message : 'Config update failed');
    }
  }

  async function handleSaveQueueEdit(itemId: string) {
    const cleaned = editingQueueText.trim();
    if (!cleaned) return;
    try {
      await client.editQueueItem(session.session_id, itemId, cleaned);
      setEditingQueueId(null);
      setEditingQueueText('');
    } catch (err) {
      setErrorBanner(formatUserError(err, 'Failed to edit queued item'));
    }
  }

  async function handleCancelTurn() {
    setErrorBanner(null);
    try {
      await client.cancelTurn(session.session_id);
    } catch (err) {
      setErrorBanner(formatUserError(err, 'Failed to stop the active response'));
    }
  }

  async function handleSendQueueItemNow(itemId: string, interrupt: boolean) {
    setErrorBanner(null);
    try {
      await client.sendQueueItemNow(session.session_id, itemId, interrupt);
    } catch (err) {
      setErrorBanner(
        formatUserError(
          err,
          interrupt ? 'Failed to send queued follow-up now' : 'Failed to resume follow-up queue'
        )
      );
    }
  }

  async function handleDeleteQueueItem(itemId: string) {
    setErrorBanner(null);
    try {
      await client.deleteQueueItem(session.session_id, itemId);
    } catch (err) {
      setErrorBanner(formatUserError(err, 'Failed to remove queued follow-up'));
    }
  }

  function closeRulesModal() {
    setRulesModalOpen(false);
    setRulesError(null);
  }

  async function handleRevokePermissionRule(ruleId: string) {
    setRulesError(null);
    try {
      await client.revokePermissionRule(ruleId);
      setProjectRules((prev) => prev.filter((r) => r.rule_id !== ruleId));
    } catch (err) {
      setRulesError(formatUserError(err, 'Failed to revoke permission rule'));
    }
  }

  function toggleDictation() {
    if (dictating && dictationRef.current) {
      dictationRef.current.stop();
      dictationRef.current = null;
      setDictating(false);
      return;
    }
    const Ctor = getSpeechRecognitionCtor();
    if (!Ctor) {
      setErrorBanner('Speech dictation is not supported in this browser.');
      return;
    }
    const rec = new Ctor();
    rec.lang = navigator.language || 'en-US';
    rec.interimResults = true;
    rec.continuous = false;
    dictationRef.current = rec;
    dictationBaseRef.current = draft;

    rec.onresult = (ev) => {
      let spoken = '';
      for (let i = 0; i < ev.results.length; i++) {
        spoken += ev.results[i][0].transcript;
      }
      const cleaned = spoken.trim();
      if (cleaned) {
        const base = dictationBaseRef.current;
        setDraft(base ? `${base} ${cleaned}` : cleaned);
      }
    };
    rec.onerror = () => setDictating(false);
    rec.onend = () => {
      dictationRef.current = null;
      setDictating(false);
    };
    try {
      rec.start();
      setDictating(true);
    } catch {
      setDictating(false);
    }
  }

  function handleQuoteEntry(text: string) {
    const quoted = text
      .trim()
      .split('\n')
      .slice(0, 8)
      .map((l) => `> ${l}`)
      .join('\n');
    insertToComposer(`${quoted}\n\n`);
  }

  const latestAgentText = useMemo(() => {
    for (let i = timeline.length - 1; i >= 0; i--) {
      if (timeline[i].kind === 'agent') return timeline[i].text;
    }
    return '';
  }, [timeline]);

  const modelOpt = session.config_options?.find((o) => o.id === 'model' || o.category === 'model');
  const thoughtOpt = session.config_options?.find(
    (o) => o.id === 'thought_level' || o.category === 'thought_level'
  );
  const modeOpt = session.config_options?.find((o) => o.id === 'mode' || o.category === 'mode');

  const modelChoices: ConfigOptionChoice[] = useMemo(() => {
    const seen = new Set<string>();
    const out: ConfigOptionChoice[] = [];
    const add = (value: string, name?: string) => {
      if (!value || seen.has(value)) return;
      seen.add(value);
      out.push({ value, name: name || value });
    };
    if (modelOpt?.currentValue) add(modelOpt.currentValue, modelOpt.currentValue);
    for (const ch of modelOpt?.options || []) add(ch.value, ch.name || ch.label || ch.value);
    for (const m of session.available_models || []) {
      add(m.model_id, m.display_name || m.name || m.model_id);
    }
    for (const m of ecoModels) {
      const id = m.family || m.model_id;
      add(id, formatModelFamilyLabel(m.display_name, id));
    }
    return out;
  }, [modelOpt, session.available_models, ecoModels]);

  const thoughtChoices =
    thoughtOpt && thoughtOpt.options.length > 0 ? thoughtOpt.options : FALLBACK_THOUGHTS;
  const modeChoices =
    modeOpt && modeOpt.options.length > 0 ? modeOpt.options : FALLBACK_MODES;
  const currentMode = modeOpt?.currentValue || 'default';

  const usageUsed = session.usage?.used ?? 0;
  const usageSize = session.usage?.size ?? 0;
  const usagePct = usageSize > 0 ? Math.min(100, (usageUsed / usageSize) * 100) : 0;
  const contextBarColor =
    usagePct >= 90
      ? 'bg-signal-crimson'
      : usagePct >= 75
        ? 'bg-signal-amber'
        : 'bg-signal-cyan';

  const isRunning = session.status === 'running' || session.status === 'starting';

  useEffect(() => {
    if (usageSize > 0 && usagePct < CONTEXT_RESCUE_WARNING_PCT) {
      setDismissedRescueAtPct(null);
    }
  }, [usageSize, usagePct]);

  const contextRescue = useMemo(
    () => evaluateContextRescue(usageUsed, usageSize, isRunning, dismissedRescueAtPct),
    [usageUsed, usageSize, isRunning, dismissedRescueAtPct]
  );

  const activeStallAlert = useMemo(
    () => extractActiveStallAlert(events, isRunning),
    [events, isRunning]
  );

  const latestTurnInfo = useMemo(() => {
    let lastAgentEntryId: string | null = null;
    let lastAgentText = '';
    const lastTurnTools: Array<{
      kind?: string;
      title?: string;
      status?: string;
      hasDiff?: boolean;
    }> = [];
    for (let i = timeline.length - 1; i >= 0; i--) {
      const entry = timeline[i];
      if (entry.kind === 'user') break;
      if (entry.kind === 'agent' && !lastAgentEntryId) {
        lastAgentEntryId = entry.id;
        lastAgentText = entry.text;
      } else if (entry.kind === 'tool') {
        lastTurnTools.push({
          kind: entry.toolKind,
          title: entry.toolTitle,
          status: entry.toolStatus,
          hasDiff: Boolean(entry.diff),
        });
      }
    }
    return { lastAgentEntryId, lastAgentText, lastTurnTools };
  }, [timeline]);

  const hasPendingGates =
    (session.pending_permissions?.length ?? 0) > 0 ||
    (session.pending_questions?.length ?? 0) > 0;

  const promptSuggestions = useMemo(() => {
    if (
      latestTurnInfo.lastAgentEntryId &&
      dismissedSuggestionTurnId === latestTurnInfo.lastAgentEntryId
    ) {
      return [];
    }
    return buildPromptSuggestions({
      isRunning: isRunning || sending,
      hasPendingGates,
      hasDraft: draft.trim().length > 0 || pendingAttachments.length > 0,
      mode: currentMode,
      hasPlanSteps: planSteps.length > 0,
      lastTurnTools: latestTurnInfo.lastTurnTools,
      lastAgentText: latestTurnInfo.lastAgentText,
      lastAgentEntryId: latestTurnInfo.lastAgentEntryId,
    });
  }, [
    latestTurnInfo,
    dismissedSuggestionTurnId,
    isRunning,
    sending,
    hasPendingGates,
    draft,
    pendingAttachments.length,
    currentMode,
    planSteps.length,
  ]);

  useEffect(() => {
    if (!isRunning) {
      setDismissedStallKey(null);
    }
  }, [isRunning]);

  const filteredOutlineTurns = useMemo(() => {
    const q = turnOutlineFilter.trim().toLowerCase();
    if (!q) return userTurns;
    return userTurns.filter(
      (t) => t.preview.toLowerCase().includes(q) || `#${t.turnNumber}`.includes(q)
    );
  }, [userTurns, turnOutlineFilter]);
  const uploadingAny = pendingAttachments.some((a) => a.status === 'uploading');
  const readyAttachmentCount = pendingAttachments.filter((a) => a.status === 'uploaded').length;

  const timelineStats = useMemo(() => {
    let users = 0;
    let replies = 0;
    let tools = 0;
    let thoughts = 0;
    for (const t of timeline) {
      if (t.kind === 'user') users++;
      else if (t.kind === 'agent') replies++;
      else if (t.kind === 'tool') tools++;
      else if (t.kind === 'thought') thoughts++;
    }
    return { users, replies, tools, thoughts };
  }, [timeline]);

  const modePillTone = (modeVal: string) => {
    switch (modeVal) {
      case 'auto':
        return {
          pill: 'bg-signal-amber-dim border-signal-amber/50 text-signal-amber hover:border-signal-amber',
          dot: 'bg-signal-amber',
        };
      case 'plan':
        return {
          pill: 'bg-signal-violet-dim border-signal-violet/50 text-signal-violet hover:border-signal-violet',
          dot: 'bg-signal-violet',
        };
      case 'accept-edits':
        return {
          pill: 'bg-signal-cyan-dim border-signal-cyan/50 text-signal-cyan hover:border-signal-cyan',
          dot: 'bg-signal-cyan',
        };
      default:
        return {
          pill: 'bg-stratum-raised border-hairline text-ink-secondary hover:border-hairline-strong hover:text-ink-primary',
          dot: 'bg-ink-muted',
        };
    }
  };
  const currentModeTone = modePillTone(currentMode);
  const currentModeLabel =
    modeChoices.find((m) => m.value === currentMode)?.name || currentMode;
  const modelChipLabel = modelOpt?.currentValue || 'Model';
  const contextPctTextColor =
    usagePct >= 90
      ? 'text-signal-crimson'
      : usagePct >= 75
        ? 'text-signal-amber'
        : 'text-ink-secondary';
  const hasActivity = planSteps.length > 0 || liveDelegations.length > 0;
  const activeBanner: 'error' | 'stall' | 'context' | 'archived' | null = errorBanner
    ? 'error'
    : activeStallAlert && activeStallAlert.key !== dismissedStallKey
      ? 'stall'
      : contextRescue
        ? 'context'
        : !session.is_live
          ? 'archived'
          : null;

  return (
    <div className="flex flex-col h-full bg-chassis-void relative">
      {/* Consolidated Top Bar (52px) */}
      <div className="h-[52px] shrink-0 px-2.5 sm:px-4 bg-stratum-base border-b border-hairline flex items-center justify-between gap-1.5 sm:gap-2 relative z-20">
        <div className="flex items-center gap-1.5 sm:gap-2 min-w-0 flex-1">
          {onBack && (
            <IconButton
              size="md"
              onClick={onBack}
              label="Back to chats"
              className="w-8 h-8 sm:w-9 sm:h-9 shrink-0 rounded-full text-ink-secondary hover:text-ink-primary hover:bg-stratum-raised md:hidden"
            >
              <ArrowLeft className="w-4 h-4" />
            </IconButton>
          )}
          <span className={`w-2.5 h-2.5 rounded-full shrink-0 ${statusColorClass(session.status)}`} />
          <button
            type="button"
            onClick={() => (onRenameSession ? onRenameSession() : setRenameDialogOpen(true))}
            title="Click to rename session"
            className="text-[14px] sm:text-[15px] font-medium text-ink-primary truncate hover:text-signal-cyan transition-colors text-left"
          >
            {session.title || 'Untitled session'}
          </button>
          <span
            className={`hidden lg:inline-block text-[10.5px] font-mono uppercase tracking-wider px-2 py-0.5 rounded-full bg-stratum-raised border border-hairline ${statusTextClass(
              session.status
            )}`}
          >
            {session.status}
          </span>
        </div>

        <div className="flex items-center gap-1 sm:gap-1.5 shrink-0">
          {isRunning && (
            <button
              type="button"
              onClick={() => void handleCancelTurn()}
              title="Stop response"
              aria-label="Stop response"
              className="h-8 px-2.5 sm:px-3 rounded-full border border-signal-crimson/60 text-signal-crimson bg-signal-crimson-dim hover:bg-signal-crimson/20 hover:border-signal-crimson text-xs font-mono inline-flex items-center gap-1.5 transition-colors cursor-pointer"
            >
              <Square className="w-3 h-3 fill-current shrink-0" />
              <span>Stop</span>
            </button>
          )}

          {/* Mode Quick-Switcher Pill */}
          {session.is_live && (
            <div ref={modeMenuRef} className="relative">
              <button
                type="button"
                onClick={() => {
                  setConfigOpen(false);
                  setHeaderMenuOpen(false);
                  setModeMenuOpen((v) => !v);
                }}
                aria-haspopup="menu"
                aria-expanded={modeMenuOpen}
                aria-label={`Approval mode: ${currentModeLabel}`}
                title="Approval mode"
                className={`h-8 px-2 sm:px-2.5 rounded-full border text-xs font-mono inline-flex items-center gap-1 sm:gap-1.5 transition-colors cursor-pointer ${currentModeTone.pill}`}
              >
                <span className={`w-1.5 h-1.5 rounded-full shrink-0 ${currentModeTone.dot}`} />
                <span className="truncate max-w-[56px] sm:max-w-[104px]">{currentModeLabel}</span>
                <ChevronDown
                  className={`w-3.5 h-3.5 shrink-0 transition-transform duration-150 ${
                    modeMenuOpen ? 'rotate-180' : ''
                  }`}
                />
              </button>
              {modeMenuOpen && (
                <div
                  role="menu"
                  aria-label="Approval modes"
                  className="absolute right-0 top-9 z-30 w-60 rounded-xl bg-stratum-raised border border-hairline-strong shadow-lg py-1.5 text-xs"
                >
                  <div className="px-3 py-1 text-[10px] font-mono uppercase tracking-wider text-ink-muted">
                    Approval mode
                  </div>
                  {modeChoices.map((ch) => {
                    const isSelected = ch.value === currentMode;
                    const tone = modePillTone(ch.value);
                    return (
                      <button
                        key={ch.value}
                        type="button"
                        role="menuitemradio"
                        aria-checked={isSelected}
                        onClick={() => {
                          setModeMenuOpen(false);
                          void handleConfigUpdate({ mode: ch.value });
                        }}
                        className={`w-full px-3 py-2 text-left hover:bg-stratum-well flex items-start gap-2 transition-colors ${
                          isSelected ? 'bg-stratum-well/60 text-ink-primary' : 'text-ink-primary'
                        }`}
                      >
                        <span className={`w-2 h-2 rounded-full shrink-0 mt-1 ${tone.dot}`} />
                        <span className="flex-1 min-w-0 flex flex-col gap-0.5">
                          <span
                            className={`font-mono flex items-center justify-between gap-2 ${
                              isSelected ? 'text-signal-cyan font-medium' : 'text-ink-primary'
                            }`}
                          >
                            <span>{ch.name || ch.label || ch.value}</span>
                            {isSelected && <Check className="w-3.5 h-3.5 text-signal-cyan shrink-0" />}
                          </span>
                          {ch.description && (
                            <span className="text-[11px] text-ink-muted leading-snug">
                              {ch.description}
                            </span>
                          )}
                        </span>
                      </button>
                    );
                  })}
                </div>
              )}
            </div>
          )}

          {/* Compact Model & Context Trigger Chip */}
          <button
            ref={configTriggerRef}
            type="button"
            aria-expanded={configOpen}
            aria-controls={configPanelId}
            onClick={() => {
              setModeMenuOpen(false);
              setHeaderMenuOpen(false);
              setConfigOpen((v) => !v);
            }}
            title="Model and context settings"
            className={`h-8 px-2 sm:px-3 rounded-full border text-xs font-mono tnum inline-flex items-center gap-1 sm:gap-1.5 transition-colors cursor-pointer ${
              configOpen
                ? 'bg-signal-cyan-dim border-signal-cyan text-ink-primary'
                : 'bg-stratum-raised border-hairline hover:border-hairline-strong text-ink-secondary hover:text-ink-primary'
            }`}
          >
            <span className="text-signal-cyan truncate max-w-[68px] sm:max-w-[150px]">
              {modelChipLabel}
            </span>
            {usageSize > 0 && (
              <>
                <span className="text-ink-muted" aria-hidden="true">·</span>
                <span className={contextPctTextColor}>{Math.round(usagePct)}%</span>
              </>
            )}
          </button>

          <button
            type="button"
            onClick={() => setVoiceModeOpen((v) => !v)}
            title="Hands-free Voice Mode"
            className={`h-8 px-2 sm:px-2.5 rounded-full border text-xs font-mono inline-flex items-center gap-1.5 ${
              voiceModeOpen
                ? 'bg-signal-cyan-dim border-signal-cyan text-signal-cyan'
                : 'bg-stratum-raised border-hairline hover:border-hairline-strong text-ink-secondary hover:text-ink-primary'
            }`}
          >
            <AudioLines className="w-3.5 h-3.5 text-signal-cyan" />
            <span className="hidden sm:inline">Voice</span>
          </button>

          <button
            type="button"
            onClick={() => openToolsTab('git')}
            title="Git, Search, /btw, Subagents & Artifacts"
            className="h-8 px-2 sm:px-2.5 rounded-full bg-stratum-raised border border-hairline hover:border-hairline-strong text-xs font-mono text-ink-secondary hover:text-ink-primary inline-flex items-center gap-1.5"
          >
            <GitBranch className="w-3.5 h-3.5 text-signal-cyan" />
            <span className="hidden sm:inline">Tools</span>
          </button>

          {/* Header Overflow Menu */}
          <div ref={headerMenuRef} className="relative">
            <IconButton
              size="sm"
              onClick={() => {
                setModeMenuOpen(false);
                setConfigOpen(false);
                setHeaderMenuOpen((v) => !v);
              }}
              label="Console actions"
              aria-haspopup="menu"
              aria-expanded={headerMenuOpen}
              className="w-8 h-8 rounded-full text-ink-secondary hover:text-ink-primary hover:bg-stratum-raised transition-colors cursor-pointer"
            >
              <MoreVertical className="w-4 h-4" />
            </IconButton>
            {headerMenuOpen && (
              <div
                role="menu"
                aria-label="Chat options"
                className="absolute right-0 top-10 z-30 w-64 rounded-xl bg-stratum-raised border border-hairline-strong shadow-lg py-1.5 text-[13.5px]"
              >
                <div className="px-4 py-1 text-[10px] font-mono uppercase tracking-wider text-ink-muted">
                  Chat
                </div>
                <button
                  type="button"
                  role="menuitem"
                  onClick={() => {
                    setHeaderMenuOpen(false);
                    if (onRenameSession) onRenameSession();
                    else setRenameDialogOpen(true);
                  }}
                  className="w-full px-4 py-2.5 text-left text-ink-primary hover:bg-stratum-well flex items-center gap-3 transition-colors"
                >
                  <Edit3 className="w-4 h-4 text-signal-cyan shrink-0" /> Rename
                </button>
                {onForkSession && (
                  <button
                    type="button"
                    role="menuitem"
                    onClick={() => {
                      setHeaderMenuOpen(false);
                      onForkSession();
                    }}
                    className="w-full px-4 py-2.5 text-left text-ink-primary hover:bg-stratum-well flex items-center gap-3 transition-colors"
                  >
                    <GitFork className="w-4 h-4 text-signal-emerald shrink-0" /> Fork Chat
                  </button>
                )}
                {onTogglePin && (
                  <button
                    type="button"
                    role="menuitem"
                    onClick={() => {
                      setHeaderMenuOpen(false);
                      onTogglePin();
                    }}
                    className="w-full px-4 py-2.5 text-left text-ink-primary hover:bg-stratum-well flex items-center gap-3 transition-colors"
                  >
                    <Pin className="w-4 h-4 text-signal-amber shrink-0" />{' '}
                    {session.pinned ? 'Unpin' : 'Pin'}
                  </button>
                )}
                {onToggleArchive && (
                  <button
                    type="button"
                    role="menuitem"
                    onClick={() => {
                      setHeaderMenuOpen(false);
                      onToggleArchive();
                    }}
                    className="w-full px-4 py-2.5 text-left text-ink-primary hover:bg-stratum-well flex items-center gap-3 transition-colors"
                  >
                    <Archive className="w-4 h-4 text-ink-secondary shrink-0" />{' '}
                    {session.archived ? 'Unarchive' : 'Archive'}
                  </button>
                )}
                <div className="my-1 border-t border-hairline" />
                <div className="px-4 py-1 text-[10px] font-mono uppercase tracking-wider text-ink-muted">
                  Workspace
                </div>
                <button
                  type="button"
                  role="menuitem"
                  onClick={() => {
                    setHeaderMenuOpen(false);
                    setRulesModalOpen(true);
                  }}
                  className="w-full px-4 py-2.5 text-left text-ink-primary hover:bg-stratum-well flex items-center gap-3 transition-colors"
                >
                  <Shield className="w-4 h-4 text-signal-violet shrink-0" /> Project Rules
                </button>
                <button
                  type="button"
                  role="menuitem"
                  onClick={() => {
                    setHeaderMenuOpen(false);
                    const md = exportSessionToMarkdown(session, timeline);
                    const filename = buildExportFilename(session.title, session.session_id);
                    try {
                      const blob = new Blob([md], { type: 'text/markdown;charset=utf-8' });
                      const url = URL.createObjectURL(blob);
                      const a = document.createElement('a');
                      a.href = url;
                      a.download = filename;
                      document.body.appendChild(a);
                      a.click();
                      a.remove();
                      window.setTimeout(() => URL.revokeObjectURL(url), 1000);
                    } catch {
                      void navigator.clipboard?.writeText(md);
                    }
                  }}
                  className="w-full px-4 py-2.5 text-left text-ink-primary hover:bg-stratum-well flex items-center gap-3 transition-colors"
                >
                  <Download className="w-4 h-4 text-signal-cyan shrink-0" /> Export Markdown
                </button>
                {(session.is_live && onCloseSession) || onDeletePermanent ? (
                  <div className="my-1 border-t border-hairline" />
                ) : null}
                {session.is_live && onCloseSession && (
                  <button
                    type="button"
                    role="menuitem"
                    onClick={() => {
                      setHeaderMenuOpen(false);
                      onCloseSession();
                    }}
                    className="w-full px-4 py-2.5 text-left text-signal-amber hover:bg-signal-amber-dim/60 flex items-center gap-3 transition-colors"
                  >
                    <X className="w-4 h-4 shrink-0" /> Close Session
                  </button>
                )}
                {onDeletePermanent && (
                  <button
                    type="button"
                    role="menuitem"
                    onClick={() => {
                      setHeaderMenuOpen(false);
                      onDeletePermanent();
                    }}
                    className="w-full px-4 py-2.5 text-left text-signal-crimson hover:bg-signal-crimson-dim/60 flex items-center gap-3 transition-colors"
                  >
                    <Trash2 className="w-4 h-4 shrink-0" /> Delete Chat
                  </button>
                )}
              </div>
            )}
          </div>
        </div>

        {/* Anchored Model & Context Settings Popover */}
        {configOpen && (
          <div
            ref={configPopoverRef}
            id={configPanelId}
            className="absolute right-3 sm:right-4 top-[56px] z-30 w-[min(360px,calc(100vw-1.5rem))] rounded-2xl bg-stratum-base border border-hairline-strong shadow-2xl p-4 space-y-3.5"
          >
            {/* Context Window Card */}
            <div className="space-y-2">
              <div className="flex items-center justify-between gap-2">
                <span className="text-xs font-medium text-ink-primary">Context Window</span>
                <button
                  type="button"
                  disabled={!session.is_live || sending}
                  onClick={() => {
                    setConfigOpen(false);
                    setErrorBanner(null);
                    stickToBottomRef.current = true;
                    void sendTextPrompt('/compact').catch((err) => {
                      setErrorBanner(err instanceof Error ? err.message : 'Failed to run /compact');
                    });
                  }}
                  className="min-h-8 pointer-coarse:min-h-11 px-3 rounded-full bg-signal-cyan-dim text-signal-cyan hover:bg-signal-cyan hover:text-ink-inverse text-[11px] font-mono inline-flex items-center transition-colors disabled:opacity-40"
                >
                  /compact context
                </button>
              </div>
              {usageSize > 0 && (
                <div className="space-y-1.5 text-[11px] font-mono">
                  <ProgressBar
                    value={Math.round(usagePct)}
                    min={0}
                    max={100}
                    label="Context window usage"
                    valueText={`${Math.round(usagePct)}% (${formatTokenCount(usageUsed)} of ${formatTokenCount(usageSize)} tokens)`}
                    className="h-1.5 rounded-full bg-stratum-well overflow-hidden"
                    barClassName={`h-full ${contextBarColor}`}
                  />
                  <div className="text-ink-secondary tnum">
                    {Math.round(usagePct)}% used · {formatTokenCount(usageUsed)} /{' '}
                    {formatTokenCount(usageSize)} tokens ·{' '}
                    {formatTokenCount(Math.max(0, usageSize - usageUsed))} free
                  </div>
                  <div className="text-[10.5px] text-ink-muted tnum">
                    {timelineStats.users} user · {timelineStats.replies} replies · {timelineStats.tools}{' '}
                    tools · {timelineStats.thoughts} thoughts
                  </div>
                </div>
              )}
            </div>

            {/* Sandbox + Workspace + Stream Cursor */}
            <div className="flex items-center justify-between gap-2 px-2.5 py-2 rounded-lg bg-stratum-raised border border-hairline text-[11px] font-mono">
              <div className="flex items-center gap-2 min-w-0">
                <span
                  className={`inline-flex items-center gap-1 px-1.5 py-0.5 rounded shrink-0 ${
                    session.sandbox
                      ? 'bg-signal-emerald-dim text-signal-emerald'
                      : 'bg-stratum-well text-ink-muted'
                  }`}
                >
                  <span
                    className={`w-1.5 h-1.5 rounded-full ${
                      session.sandbox ? 'bg-signal-emerald' : 'bg-ink-muted'
                    }`}
                  />
                  Sandbox {session.sandbox ? 'ON' : 'OFF'}
                </span>
                <span className="text-ink-muted truncate" title={session.cwd}>
                  {session.cwd}
                </span>
              </div>
              <div className="shrink-0 tnum">
                {streamState === 'live' && (
                  <span className="text-signal-emerald">LIVE #{latestCursor}</span>
                )}
                {streamState === 'replaying' && <span className="text-signal-cyan">REPLAYING</span>}
                {streamState === 'reconnecting' && (
                  <span className="text-signal-amber">RECONNECTING</span>
                )}
                {streamState === 'resynced' && <span className="text-signal-violet">RESYNCED</span>}
                {streamState === 'auth_failed' && (
                  <span className="text-signal-crimson">AUTH FAILED</span>
                )}
                {(streamState === 'connecting' || streamState === 'disconnected') && (
                  <span className="text-ink-muted">{streamState.toUpperCase()}</span>
                )}
              </div>
            </div>

            {isRunning && (
              <div className="text-[11px] font-mono text-signal-amber">
                Turn in progress — model changes take effect on the next turn.
              </div>
            )}

            {/* Model & Thought Level Controls */}
            <div className="grid grid-cols-1 sm:grid-cols-2 gap-2.5">
              <FormField
                label="Model"
                className="space-y-1"
                labelClassName="block text-[10px] font-mono uppercase text-ink-muted"
              >
                {(field) =>
                  modelChoices.length > 0 ? (
                    <select
                      {...field}
                      value={modelOpt?.currentValue || ''}
                      onChange={(e) => void handleConfigUpdate({ model: e.target.value })}
                      className="w-full h-9 rounded-[8px] bg-stratum-well border border-control-border px-2 text-xs font-mono text-ink-primary"
                    >
                      {modelChoices.map((ch) => (
                        <option key={ch.value} value={ch.value}>
                          {ch.name || ch.label || ch.value}
                        </option>
                      ))}
                    </select>
                  ) : (
                    <input
                      {...field}
                      type="text"
                      defaultValue={modelOpt?.currentValue || ''}
                      onBlur={(e) => {
                        const v = e.target.value.trim();
                        if (v && v !== modelOpt?.currentValue) void handleConfigUpdate({ model: v });
                      }}
                      className="w-full h-9 rounded-[8px] bg-stratum-well border border-control-border px-2.5 text-xs font-mono text-ink-primary"
                    />
                  )
                }
              </FormField>

              <FormField
                label="Thought Level"
                className="space-y-1"
                labelClassName="block text-[10px] font-mono uppercase text-ink-muted"
              >
                {(field) => (
                  <select
                    {...field}
                    value={thoughtOpt?.currentValue || 'high'}
                    onChange={(e) => void handleConfigUpdate({ thought_level: e.target.value })}
                    className="w-full h-9 rounded-[8px] bg-stratum-well border border-control-border px-2 text-xs font-mono text-ink-primary"
                  >
                    {thoughtChoices.map((ch) => (
                      <option key={ch.value} value={ch.value}>
                        {ch.name || ch.label || ch.value}
                      </option>
                    ))}
                  </select>
                )}
              </FormField>
            </div>
          </div>
        )}
      </div>

      {/* Combined Collapsible Activity Strip (plan steps + live delegations) */}
      {hasActivity && (
        <div className="shrink-0 bg-stratum-base border-b border-hairline">
          <button
            type="button"
            aria-expanded={stepsExpanded}
            aria-controls={planStepsPanelId}
            onClick={() => setStepsExpanded((v) => !v)}
            className="w-full min-h-8 pointer-coarse:min-h-11 px-3 sm:px-4 py-1.5 flex items-center justify-between gap-2 text-[11px] font-mono tnum text-ink-secondary hover:text-ink-primary transition-colors"
          >
            <span className="inline-flex items-center gap-2 min-w-0 truncate">
              <span
                className={`w-1.5 h-1.5 rounded-full shrink-0 ${
                  planSteps.length > 0 ? 'bg-signal-cyan' : 'bg-signal-violet'
                }`}
              />
              <span className="truncate">
                {[
                  planSteps.length > 0
                    ? `PLAN · ${planSteps.filter((s) => s.status === 'done').length}/${planSteps.length} steps`
                    : null,
                  liveDelegations.length > 0
                    ? `${liveDelegations.length} ${liveDelegations.length === 1 ? 'agent' : 'agents'} active`
                    : null,
                ]
                  .filter(Boolean)
                  .join(' · ')}
              </span>
            </span>
            {stepsExpanded ? (
              <ChevronDown className="w-3.5 h-3.5 shrink-0" />
            ) : (
              <ChevronRight className="w-3.5 h-3.5 shrink-0" />
            )}
          </button>
          {stepsExpanded && (
            <div id={planStepsPanelId} className="px-3 sm:px-4 pb-2.5 space-y-2">
              {planSteps.length > 0 && (
                <div className="space-y-1">
                  {planSteps.slice(0, 7).map((st, idx) => (
                    <div key={idx} className="flex items-center gap-2 text-xs">
                      {st.status === 'done' ? (
                        <CheckCircle2 className="w-3.5 h-3.5 text-signal-emerald shrink-0" />
                      ) : st.status === 'in_progress' ? (
                        <Loader2 className="w-3.5 h-3.5 text-signal-cyan animate-spin shrink-0" />
                      ) : st.status === 'failed' ? (
                        <X className="w-3.5 h-3.5 text-signal-crimson shrink-0" />
                      ) : (
                        <Circle className="w-3.5 h-3.5 text-ink-muted shrink-0" />
                      )}
                      <span
                        className={
                          st.status === 'done'
                            ? 'text-ink-muted line-through'
                            : st.status === 'in_progress'
                              ? 'text-ink-primary font-medium'
                              : 'text-ink-secondary'
                        }
                      >
                        {st.title}
                      </span>
                    </div>
                  ))}
                </div>
              )}
              {liveDelegations.length > 0 && (
                <div className="flex items-center gap-1.5 flex-wrap text-[11px] font-mono">
                  <Bot className="w-3.5 h-3.5 text-signal-violet shrink-0" />
                  <button
                    type="button"
                    onClick={() => openToolsTab('subagents')}
                    className="min-h-8 pointer-coarse:min-h-11 px-2.5 rounded-full bg-stratum-raised border border-hairline text-ink-primary hover:border-signal-violet/60 inline-flex items-center"
                  >
                    Board
                  </button>
                  {liveDelegations.slice(-5).map((w) => (
                    <button
                      key={w.id}
                      type="button"
                      onClick={() => {
                        if (!w.toolCallId) return;
                        setForcedOpenToolId(w.toolCallId);
                        document
                          .getElementById(`tool-${w.toolCallId}`)
                          ?.scrollIntoView({ behavior: 'smooth', block: 'center' });
                      }}
                      className="shrink-0 min-h-8 pointer-coarse:min-h-11 px-2.5 rounded-full bg-stratum-raised border border-hairline text-ink-secondary hover:text-signal-cyan inline-flex items-center"
                    >
                      {w.name}
                    </button>
                  ))}
                </div>
              )}
            </div>
          )}
        </div>
      )}

      {/* Chat Timeline */}
      <div className="flex-1 min-h-0 relative">
        <div
          ref={scrollRef}
          onScroll={handleScroll}
          className="h-full overflow-y-auto px-4 py-4 space-y-4"
        >
          {timeline.length === 0 ? (
            <div className="h-full flex flex-col items-center justify-center text-center max-w-md mx-auto space-y-2 py-12">
              <div className="text-xs font-mono uppercase tracking-wider text-ink-muted">
                {session.cwd}
              </div>
              <p className="text-sm text-ink-secondary">
                {session.is_live
                  ? 'Session is live. Send a prompt, reference files with @, or run a / slash command.'
                  : 'Resume with history to replay past messages, or send a prompt to auto-resume.'}
              </p>
            </div>
          ) : (
            timeline.map((entry, idx) => {
              const isLast = idx === timeline.length - 1;
              if (entry.kind === 'notice') {
                const isCommandNotice = Boolean(entry.noticeCommand || entry.noticeLabel);
                const toneClass =
                  entry.noticeTone === 'error'
                    ? 'bg-signal-crimson-dim/50 border-signal-crimson/40 text-signal-crimson'
                    : entry.noticeTone === 'warning'
                      ? 'bg-signal-amber-dim/40 border-signal-amber/40 text-signal-amber'
                      : isCommandNotice
                        ? 'bg-signal-emerald-dim/40 border-signal-emerald/35 text-ink-primary'
                        : 'bg-stratum-base border-hairline text-ink-secondary';
                return (
                  <div
                    key={entry.id}
                    className={`rounded-lg px-3 py-1.5 text-[11.5px] font-mono border inline-flex items-center gap-2 ${toneClass}`}
                  >
                    {entry.noticeTone === 'error' || entry.noticeTone === 'warning' || !isCommandNotice ? (
                      <ShieldAlert className="w-3.5 h-3.5 shrink-0" />
                    ) : (
                      <CheckCircle2 className="w-3.5 h-3.5 shrink-0 text-signal-emerald" />
                    )}
                    {entry.noticeLabel && (
                      <span
                        className={`text-[10px] uppercase tracking-wider font-semibold ${
                          entry.noticeTone === 'error'
                            ? 'text-signal-crimson'
                            : entry.noticeTone === 'warning'
                              ? 'text-signal-amber'
                              : 'text-signal-emerald'
                        }`}
                      >
                        {entry.noticeLabel}
                      </span>
                    )}
                    <span>{entry.text}</span>
                  </div>
                );
              }
              if (entry.kind === 'user') {
                return (
                  <div
                    key={entry.id}
                    ref={(el) => {
                      if (el) userTurnRefs.current.set(entry.id, el);
                      else userTurnRefs.current.delete(entry.id);
                    }}
                    data-user-turn-id={entry.id}
                    className="flex justify-end group"
                  >
                    <div className="max-w-[85%] sm:max-w-[75%] space-y-1">
                      <div className="rounded-[20px] rounded-br-[6px] bg-stratum-user border border-hairline px-4 py-2.5 text-[15px] leading-[22px] text-ink-primary whitespace-pre-wrap space-y-1.5">
                        {entry.attachments && entry.attachments.length > 0 && (
                          <div className="flex flex-wrap gap-1">
                            {entry.attachments.map((att, aIdx) => {
                              const mime = (att.mime_type || '').toLowerCase();
                              return (
                                <span
                                  key={att.attachment_id || aIdx}
                                  className="inline-flex items-center gap-1 px-2 py-0.5 rounded-full bg-chassis-void/60 border border-hairline text-[11px] font-mono text-ink-secondary"
                                >
                                  {mime.startsWith('image/') ? (
                                    <ImageIcon className="w-3 h-3 text-signal-cyan" />
                                  ) : mime.startsWith('audio/') ? (
                                    <FileAudio className="w-3 h-3 text-signal-amber" />
                                  ) : mime.startsWith('video/') ? (
                                    <Film className="w-3 h-3 text-signal-violet" />
                                  ) : mime === 'application/pdf' ? (
                                    <FileText className="w-3 h-3 text-signal-crimson" />
                                  ) : (
                                    <Paperclip className="w-3 h-3 text-signal-cyan" />
                                  )}
                                  {att.filename}
                                </span>
                              );
                            })}
                          </div>
                        )}
                        {entry.text && <div>{entry.text}</div>}
                      </div>
                      {entry.text && (
                        <div className="flex justify-end opacity-0 group-hover:opacity-100 focus-within:opacity-100 pointer-coarse:opacity-100 transition-opacity">
                          <button
                            type="button"
                            onClick={() => handleQuoteEntry(entry.text)}
                            className="min-h-8 pointer-coarse:min-h-11 px-2.5 rounded-lg bg-stratum-base border border-hairline text-xs font-mono text-ink-secondary hover:text-signal-cyan hover:border-hairline-strong inline-flex items-center gap-1.5 transition-colors"
                          >
                            <Quote className="w-3.5 h-3.5" /> Quote
                          </button>
                        </div>
                      )}
                    </div>
                  </div>
                );
              }
              if (entry.kind === 'thought') {
                return (
                  <CollapsibleThought
                    key={entry.id}
                    text={entry.text}
                    streaming={isRunning && isLast}
                  />
                );
              }
              if (entry.kind === 'tool') {
                return (
                  <CollapsibleToolCard
                    key={entry.id}
                    entry={entry}
                    forceOpen={Boolean(entry.toolCallId && entry.toolCallId === forcedOpenToolId)}
                  />
                );
              }
              return (
                <div key={entry.id} className="w-full py-1 group space-y-1">
                  <MarkdownMessage content={entry.text} streaming={isRunning && isLast} />
                  <div className="flex items-center gap-2 opacity-0 group-hover:opacity-100 focus-within:opacity-100 pointer-coarse:opacity-100 transition-opacity">
                    <button
                      type="button"
                      onClick={() => void copy(entry.text, entry.id)}
                      className="min-h-8 pointer-coarse:min-h-11 px-2.5 rounded-lg bg-stratum-base border border-hairline text-xs font-mono text-ink-secondary hover:text-ink-primary hover:border-hairline-strong inline-flex items-center gap-1.5 transition-colors"
                    >
                      {isCopied(entry.id) ? (
                        <>
                          <Check className="w-3.5 h-3.5 text-signal-emerald" /> Copied
                        </>
                      ) : (
                        <>
                          <Copy className="w-3.5 h-3.5" /> Copy
                        </>
                      )}
                    </button>
                    <button
                      type="button"
                      onClick={() => handleQuoteEntry(entry.text)}
                      className="min-h-8 pointer-coarse:min-h-11 px-2.5 rounded-lg bg-stratum-base border border-hairline text-xs font-mono text-ink-secondary hover:text-signal-cyan hover:border-hairline-strong inline-flex items-center gap-1.5 transition-colors"
                    >
                      <Quote className="w-3.5 h-3.5" /> Quote
                    </button>
                  </div>
                </div>
              );
            })
          )}

          {isRunning && (() => {
            const lastEntry = timeline[timeline.length - 1];
            const activeCmd =
              lastEntry && lastEntry.kind === 'user'
                ? parseLeadingSlashCommand(lastEntry.text)
                : null;
            const statusText =
              activeCmd === 'compact'
                ? 'Compacting conversation…'
                : activeCmd
                  ? `Running /${activeCmd}…`
                  : 'Streaming response…';
            return (
              <div className="inline-flex items-center gap-2 text-xs font-mono text-signal-cyan">
                <Loader2 className="w-3.5 h-3.5 animate-spin" />
                {statusText}
              </div>
            );
          })()}
        </div>

        {/* Floating Prompt Jump Stepper (shown when conversation has 2+ user turns) */}
        {userTurns.length >= 2 && (
          <div className="absolute top-3 right-4 z-10 inline-flex items-center rounded-full bg-stratum-raised/95 border border-hairline-strong p-0.5 backdrop-blur-sm">
            <IconButton
              size="sm"
              disabled={activeTurnIdx <= 0}
              onClick={() => jumpToTurn(activeTurnIdx - 1)}
              label="Previous prompt"
              className="w-7 h-7 rounded-full text-ink-primary hover:bg-stratum-base disabled:opacity-35"
            >
              <ChevronUp className="w-3.5 h-3.5" />
            </IconButton>
            <button
              type="button"
              onClick={() => setTurnOutlineOpen(true)}
              aria-label="Open turn outline"
              title="Open turn outline"
              className="px-2 h-7 rounded-full text-[11px] font-mono tnum text-signal-cyan hover:bg-stratum-base"
            >
              {Math.min(activeTurnIdx + 1, userTurns.length)}/{userTurns.length}
            </button>
            <IconButton
              size="sm"
              disabled={activeTurnIdx >= userTurns.length - 1}
              onClick={() => jumpToTurn(activeTurnIdx + 1)}
              label="Next prompt"
              className="w-7 h-7 rounded-full text-ink-primary hover:bg-stratum-base disabled:opacity-35"
            >
              <ChevronDown className="w-3.5 h-3.5" />
            </IconButton>
          </div>
        )}

        {/* Floating Jump-to-Latest Button */}
        {showJumpBottom && (
          <button
            type="button"
            onClick={jumpToLatest}
            aria-label="Jump to latest"
            className="absolute bottom-3 right-4 h-9 px-3 rounded-full bg-stratum-raised border border-hairline-strong text-xs font-mono text-signal-cyan inline-flex items-center gap-1.5 hover:bg-stratum-base"
          >
            <ArrowDown className="w-3.5 h-3.5" /> Latest
          </button>
        )}
      </div>

      {/* Follow-up Queue Strip */}
      {session.queued_followups && session.queued_followups.length > 0 && (
        <div className="px-3 sm:px-4 py-2 bg-stratum-base border-t border-hairline space-y-1.5">
          <div className="flex items-center justify-between text-[10.5px] font-mono uppercase text-ink-muted">
            <span>
              Queued Follow-Ups ({session.queued_followups.length})
              {session.queue_paused && <span className="ml-2 text-signal-amber">PAUSED</span>}
            </span>
            {session.queue_paused && session.queued_followups[0] && (
              <button
                type="button"
                onClick={() =>
                  void handleSendQueueItemNow(session.queued_followups![0].item_id, false)
                }
                className="px-2.5 py-0.5 rounded-full bg-signal-amber-dim text-signal-amber hover:bg-signal-amber hover:text-ink-inverse inline-flex items-center gap-1"
              >
                <Play className="w-2.5 h-2.5" /> Resume Queue
              </button>
            )}
          </div>
          {session.queued_followups.map((item, idx) => {
            const isEditing = editingQueueId === item.item_id;
            return (
              <div
                key={item.item_id}
                className="flex items-center justify-between gap-2 rounded-[8px] bg-stratum-raised border border-hairline px-2.5 py-1.5 text-xs"
              >
                <span className="text-[10.5px] font-mono text-ink-muted tnum shrink-0">
                  #{idx + 1}
                </span>
                {isEditing ? (
                  <FormField label={`Edit queued prompt #${idx + 1}`} hideLabel>
                    {(field) => (
                      <input
                        {...field}
                        type="text"
                        autoFocus
                        value={editingQueueText}
                        onChange={(e) => setEditingQueueText(e.target.value)}
                        onKeyDown={(e) => {
                          if (e.key === 'Enter') void handleSaveQueueEdit(item.item_id);
                          if (e.key === 'Escape') setEditingQueueId(null);
                        }}
                        className="flex-1 h-7 rounded bg-stratum-well border border-control-border px-2 text-xs text-ink-primary"
                      />
                    )}
                  </FormField>
                ) : (
                  <span className="flex-1 text-ink-primary truncate">
                    {item.text}
                    {item.attachment_ids && item.attachment_ids.length > 0 && (
                      <span className="ml-1.5 text-[10px] font-mono text-signal-cyan">
                        [{item.attachment_ids.length} file{item.attachment_ids.length > 1 ? 's' : ''}]
                      </span>
                    )}
                  </span>
                )}
                <div className="flex items-center gap-1 shrink-0">
                  {isEditing ? (
                    <>
                      <IconButton
                        size="compact"
                        onClick={() => void handleSaveQueueEdit(item.item_id)}
                        label="Save queued prompt"
                        className="rounded-md text-signal-emerald hover:bg-stratum-raised"
                      >
                        <Check className="w-3.5 h-3.5" />
                      </IconButton>
                      <IconButton
                        size="compact"
                        onClick={() => setEditingQueueId(null)}
                        label="Cancel queue edit"
                        className="rounded-md text-ink-muted hover:text-ink-primary hover:bg-stratum-raised"
                      >
                        <X className="w-3.5 h-3.5" />
                      </IconButton>
                    </>
                  ) : (
                    <>
                      <button
                        type="button"
                        onClick={() => void handleSendQueueItemNow(item.item_id, true)}
                        className="px-2 py-1 rounded-full bg-signal-cyan-dim text-signal-cyan text-[10.5px] font-mono inline-flex items-center gap-1"
                      >
                        <Zap className="w-3 h-3" /> Send now
                      </button>
                      <IconButton
                        size="compact"
                        onClick={() => {
                          setEditingQueueId(item.item_id);
                          setEditingQueueText(item.text);
                        }}
                        label="Edit queued prompt"
                        className="rounded-md text-ink-secondary hover:text-ink-primary hover:bg-stratum-raised"
                      >
                        <Edit3 className="w-3.5 h-3.5" />
                      </IconButton>
                    </>
                  )}
                  <IconButton
                    size="compact"
                    onClick={() => void handleDeleteQueueItem(item.item_id)}
                    label="Remove queued prompt"
                    className="rounded-md text-ink-muted hover:text-signal-crimson hover:bg-stratum-raised"
                  >
                    <Trash2 className="w-3.5 h-3.5" />
                  </IconButton>
                </div>
              </div>
            );
          })}
        </div>
      )}

      {/* Non-blocking Docked Approvals & Questions */}
      <DockedApprovals
        permissions={session.pending_permissions || []}
        questions={session.pending_questions || []}
        workspace={session.cwd}
        onResolvePermission={async (reqId, dec, optId) => {
          await client.resolvePermission(session.session_id, reqId, dec, optId);
        }}
        onResolveQuestion={async (reqId, act, ans) => {
          await client.resolveQuestion(session.session_id, reqId, act, ans);
        }}
      />

      {/* Non-blocking Docked Voice Mode Panel */}
      {voiceModeOpen && (
        <VoiceModeOverlay
          sessionTitle={session.title || 'Gravity Well Chat'}
          isAgentRunning={isRunning}
          latestAgentText={latestAgentText}
          pendingPermissions={session.pending_permissions || []}
          onSendVoicePrompt={async (spoken) => {
            await sendTextPrompt(spoken);
          }}
          onCancelTurn={async () => {
            await client.cancelTurn(session.session_id);
          }}
          onResolvePermission={async (reqId, dec, optId) => {
            await client.resolvePermission(session.session_id, reqId, dec, optId);
          }}
          onClose={() => setVoiceModeOpen(false)}
        />
      )}

      {/* Priority-Ranked Single Banner Slot (error > stall > context > archived) */}
      {activeBanner === 'error' && errorBanner && (
        <div
          role="alert"
          data-priority-banner="error"
          className="shrink-0 px-3 sm:px-4 py-2 bg-signal-crimson-dim border-t border-signal-crimson/40 flex items-center justify-between gap-2 text-xs font-mono text-signal-crimson"
        >
          <span className="truncate">{errorBanner}</span>
          <IconButton
            size="compact"
            onClick={() => setErrorBanner(null)}
            label="Dismiss error banner"
            className="-mr-1 rounded-full hover:bg-signal-crimson/15"
          >
            <X className="w-3.5 h-3.5" />
          </IconButton>
        </div>
      )}

      {activeBanner === 'stall' && activeStallAlert && (
        <div
          data-priority-banner="stall"
          className="shrink-0 px-3 sm:px-4 py-2 border-t bg-signal-amber-dim/50 border-signal-amber/40 flex items-center justify-between gap-2"
        >
          <div className="flex items-center gap-2 min-w-0">
            <ShieldAlert className="w-4 h-4 text-signal-amber shrink-0" />
            <span className="text-xs font-mono text-ink-primary truncate">{activeStallAlert.message}</span>
          </div>
          <div className="flex items-center gap-1.5 shrink-0">
            <button
              type="button"
              onClick={() => {
                setDismissedStallKey(activeStallAlert.key);
                void client.cancelTurn(session.session_id).catch((err) => {
                  setErrorBanner(err instanceof Error ? err.message : 'Failed to cancel stalled turn');
                });
              }}
              aria-label="Cancel stalled turn"
              className="min-h-8 pointer-coarse:min-h-11 px-3 rounded-full bg-signal-crimson text-ink-inverse text-[11px] font-mono font-semibold inline-flex items-center"
            >
              Cancel turn
            </button>
            <IconButton
              size="compact"
              onClick={() => setDismissedStallKey(activeStallAlert.key)}
              label="Dismiss stall alert"
              className="rounded-full text-ink-secondary hover:text-ink-primary hover:bg-stratum-raised"
            >
              <X className="w-3.5 h-3.5" />
            </IconButton>
          </div>
        </div>
      )}

      {activeBanner === 'context' && contextRescue && (
        <div
          data-priority-banner="context"
          className={`shrink-0 px-3 sm:px-4 py-2 border-t flex items-center justify-between gap-2 ${
            contextRescue.isCritical
              ? 'bg-signal-crimson-dim/60 border-signal-crimson/50'
              : 'bg-signal-amber-dim/50 border-signal-amber/40'
          }`}
        >
          <div className="min-w-0">
            <div
              className={`text-xs font-mono font-medium ${
                contextRescue.isCritical ? 'text-signal-crimson' : 'text-signal-amber'
              }`}
            >
              {contextRescue.isCritical
                ? `Context nearly full · ${contextRescue.percent}%`
                : `Context ${contextRescue.percent}% full`}
            </div>
            <div className="text-[11px] font-mono text-ink-secondary tnum">
              {formatTokenCount(contextRescue.usedTokens)} / {formatTokenCount(contextRescue.contextSize)} tokens
            </div>
          </div>
          <div className="flex items-center gap-1.5 shrink-0">
            <button
              type="button"
              onClick={() => {
                setDismissedRescueAtPct(contextRescue.percent);
                void sendTextPrompt('/compact').catch((err) => {
                  setErrorBanner(err instanceof Error ? err.message : 'Failed to run /compact');
                });
                jumpToLatest();
              }}
              className={`min-h-8 pointer-coarse:min-h-11 px-3 rounded-full text-[11px] font-mono font-semibold text-ink-inverse inline-flex items-center ${
                contextRescue.isCritical ? 'bg-signal-crimson' : 'bg-signal-amber'
              }`}
            >
              /compact
            </button>
            <IconButton
              size="compact"
              onClick={() => setDismissedRescueAtPct(contextRescue.percent)}
              label="Dismiss context warning"
              className="rounded-full text-ink-secondary hover:text-ink-primary hover:bg-stratum-raised"
            >
              <X className="w-3.5 h-3.5" />
            </IconButton>
          </div>
        </div>
      )}

      {activeBanner === 'archived' && (
        <div
          data-priority-banner="archived"
          className="shrink-0 px-3 sm:px-4 py-2.5 bg-signal-amber-dim/60 border-t border-signal-amber/40 flex flex-wrap items-center justify-between gap-2 text-xs"
        >
          <span className="text-signal-amber font-mono">
            ARCHIVED SESSION · Resume to reconnect this session
          </span>
          <div className="flex gap-2">
            <button
              type="button"
              disabled={resuming}
              onClick={() => void handleResume(false)}
              className="min-h-8 pointer-coarse:min-h-11 px-3 rounded-full bg-stratum-raised border border-hairline text-ink-primary text-xs font-medium inline-flex items-center gap-1"
            >
              {resuming ? <Loader2 className="w-3 h-3 animate-spin" /> : <Play className="w-3 h-3" />}
              Quick Resume
            </button>
            <button
              type="button"
              disabled={resuming}
              onClick={() => void handleResume(true)}
              className="min-h-8 pointer-coarse:min-h-11 px-3 rounded-full bg-signal-amber text-ink-inverse text-xs font-semibold inline-flex items-center"
            >
              Resume + Load History
            </button>
          </div>
        </div>
      )}

      {/* Next-Prompt Suggestion Chips */}
      {promptSuggestions.length > 0 && (
        <div
          className="shrink-0 px-3 py-1.5 bg-stratum-base/90 border-t border-hairline flex items-center gap-1.5 overflow-x-auto"
          role="region"
          aria-label="Suggested follow-up prompts"
        >
          <Sparkles className="w-3.5 h-3.5 text-signal-cyan shrink-0" aria-hidden="true" />
          <div className="flex items-center gap-1.5 flex-1 min-w-0 overflow-x-auto">
            {promptSuggestions.map((item) => (
              <button
                key={item.id}
                type="button"
                title="Click to fill composer · Hold or Shift+Click to send immediately"
                onPointerDown={() => {
                  suggestionHoldFiredRef.current = false;
                  if (suggestionHoldTimerRef.current !== null) {
                    window.clearTimeout(suggestionHoldTimerRef.current);
                  }
                  suggestionHoldTimerRef.current = window.setTimeout(() => {
                    suggestionHoldFiredRef.current = true;
                    suggestionHoldTimerRef.current = null;
                    void sendTextPrompt(item.prompt).catch((err) => {
                      setErrorBanner(err instanceof Error ? err.message : 'Failed to send suggestion');
                    });
                  }, 550);
                }}
                onPointerUp={() => {
                  if (suggestionHoldTimerRef.current !== null) {
                    window.clearTimeout(suggestionHoldTimerRef.current);
                    suggestionHoldTimerRef.current = null;
                  }
                }}
                onPointerLeave={() => {
                  if (suggestionHoldTimerRef.current !== null) {
                    window.clearTimeout(suggestionHoldTimerRef.current);
                    suggestionHoldTimerRef.current = null;
                  }
                }}
                onPointerCancel={() => {
                  if (suggestionHoldTimerRef.current !== null) {
                    window.clearTimeout(suggestionHoldTimerRef.current);
                    suggestionHoldTimerRef.current = null;
                  }
                }}
                onClick={(e) => {
                  if (suggestionHoldFiredRef.current) {
                    suggestionHoldFiredRef.current = false;
                    return;
                  }
                  if (e.shiftKey) {
                    void sendTextPrompt(item.prompt).catch((err) => {
                      setErrorBanner(err instanceof Error ? err.message : 'Failed to send suggestion');
                    });
                    return;
                  }
                  setDraft(item.prompt);
                  setCursorPos(item.prompt.length);
                  window.setTimeout(() => textareaRef.current?.focus(), 0);
                }}
                className="shrink-0 min-h-8 pointer-coarse:min-h-11 px-3 rounded-full bg-stratum-raised border border-hairline hover:border-hairline-strong hover:bg-stratum-well text-xs font-mono text-ink-secondary hover:text-ink-primary inline-flex items-center transition-colors cursor-pointer"
              >
                {item.label}
              </button>
            ))}
          </div>
          <IconButton
            size="compact"
            onClick={() => setDismissedSuggestionTurnId(latestTurnInfo.lastAgentEntryId)}
            label="Dismiss suggestions"
            className="rounded-full text-ink-muted hover:text-ink-primary hover:bg-stratum-raised shrink-0"
          >
            <X className="w-3.5 h-3.5" />
          </IconButton>
        </div>
      )}

      {/* Composer */}
      <div
        className="shrink-0 p-3 bg-stratum-base border-t border-hairline relative"
        onDragOver={(e) => e.preventDefault()}
        onDrop={(e) => {
          e.preventDefault();
          void handleFileSelect(e.dataTransfer.files);
        }}
      >
        {/* Autocomplete Popup (@agent/@file or /slash) */}
        {!fullscreenComposerOpen &&
          renderAutocompleteListbox('absolute bottom-full left-3 right-3 mb-1')}

        {/* Attachment Chips with Image Thumbnails & Per-Chip Status */}
        {pendingAttachments.length > 0 && (
          <div className="flex flex-wrap gap-1.5 mb-2">
            {pendingAttachments.map((att) => (
              <span
                key={att.localId}
                className={`inline-flex items-center gap-1.5 px-2.5 py-1 rounded-full border text-[11px] font-mono ${
                  att.status === 'failed'
                    ? 'bg-signal-crimson-dim border-signal-crimson/50 text-signal-crimson'
                    : 'bg-stratum-raised border-hairline text-ink-secondary'
                }`}
              >
                {att.previewUrl ? (
                  <img
                    src={att.previewUrl}
                    alt={att.filename}
                    className="w-4 h-4 rounded object-cover"
                  />
                ) : att.mimeType.startsWith('audio/') ? (
                  <FileAudio className="w-3.5 h-3.5 text-signal-amber shrink-0" />
                ) : att.mimeType.startsWith('video/') ? (
                  <Film className="w-3.5 h-3.5 text-signal-violet shrink-0" />
                ) : att.mimeType === 'application/pdf' ? (
                  <FileText className="w-3.5 h-3.5 text-signal-crimson shrink-0" />
                ) : null}
                {att.status === 'uploading' && (
                  <Loader2 className="w-3 h-3 animate-spin text-signal-cyan" />
                )}
                <span className="truncate max-w-[160px]">{att.filename}</span>
                <span className="text-ink-muted">
                  ({att.status === 'failed' ? att.error || 'FAILED' : formatBytes(att.sizeBytes)})
                </span>
                <IconButton
                  size="compact"
                  onClick={() => {
                    if (att.previewUrl) URL.revokeObjectURL(att.previewUrl);
                    setPendingAttachments((prev) => prev.filter((a) => a.localId !== att.localId));
                  }}
                  label={`Remove attachment ${att.filename}`}
                  className="-mr-1.5 -my-1 rounded-full text-ink-muted hover:text-signal-crimson"
                >
                  <X className="w-3 h-3" />
                </IconButton>
              </span>
            ))}
          </div>
        )}

        <div className="flex items-end gap-1.5 sm:gap-2">
          <input
            ref={fileInputRef}
            type="file"
            multiple
            className="hidden"
            onChange={(e) => void handleFileSelect(e.target.files)}
          />
          <IconButton
            size="lg"
            disabled={!session.is_live || uploadingAny}
            onClick={() => fileInputRef.current?.click()}
            label="Attach file"
            tooltip="Attach file (<= 10 MiB)"
            className="w-10 h-10 sm:w-11 sm:h-11 rounded-full bg-stratum-raised border border-hairline hover:border-hairline-strong text-ink-secondary hover:text-ink-primary shrink-0 disabled:opacity-40"
          >
            {uploadingAny ? (
              <Loader2 className="w-4 h-4 animate-spin text-signal-cyan" />
            ) : (
              <Paperclip className="w-4 h-4" />
            )}
          </IconButton>

          <IconButton
            size="lg"
            onClick={() => {
              if (draft.startsWith('/')) {
                setDraft('');
                setCursorPos(0);
              } else {
                setDraft('/');
                setCursorPos(1);
                textareaRef.current?.focus();
              }
            }}
            label="Slash commands"
            tooltip="Slash commands (/btw, /diff, /codesearch, /compact)"
            aria-pressed={activeMention?.kind === '/'}
            className={`w-10 h-10 sm:w-11 sm:h-11 rounded-full border shrink-0 ${
              activeMention?.kind === '/'
                ? 'bg-signal-cyan-dim border-signal-cyan text-signal-cyan'
                : 'bg-stratum-raised border-hairline hover:border-hairline-strong text-ink-secondary hover:text-ink-primary'
            }`}
          >
            <Slash className="w-4 h-4" />
          </IconButton>

          <IconButton
            size="lg"
            onClick={() => setFullscreenComposerOpen(true)}
            label="Expand fullscreen composer"
            className="w-10 h-10 sm:w-11 sm:h-11 rounded-full bg-stratum-raised border border-hairline hover:border-hairline-strong text-ink-secondary hover:text-ink-primary shrink-0"
          >
            <Maximize2 className="w-4 h-4" />
          </IconButton>

          {!fullscreenComposerOpen && (
            <span role="status" aria-live="polite" className="sr-only">
              {activeAutocompleteAnnouncement}
            </span>
          )}
          <FormField label={isRunning ? 'Queue a follow-up prompt' : 'Message Antigravity'} hideLabel>
            {(field) => (
              <textarea
                {...field}
                ref={textareaRef}
                rows={2}
                value={draft}
                aria-autocomplete="list"
                aria-controls={!fullscreenComposerOpen && autocompleteOpen ? autocompleteListboxId : undefined}
                onChange={(e) => {
                  setDraft(e.target.value);
                  setCursorPos(e.target.selectionStart ?? e.target.value.length);
                }}
                onClick={(e) =>
                  setCursorPos(e.currentTarget.selectionStart ?? e.currentTarget.value.length)
                }
                onKeyUp={(e) =>
                  setCursorPos(e.currentTarget.selectionStart ?? e.currentTarget.value.length)
                }
                onKeyDown={(e) => {
                  if (handleAutocompleteKeyDown(e)) {
                    return;
                  }
                  if (e.key === 'Enter' && !e.shiftKey) {
                    e.preventDefault();
                    void handleSend();
                  }
                }}
                placeholder={
                  isRunning
                    ? 'Queue a follow-up prompt… (Enter to queue)'
                    : 'Message Antigravity… (@file, /command, Shift+Enter for newline)'
                }
                className="flex-1 min-h-[64px] max-h-48 rounded-2xl bg-stratum-well border border-control-border focus:border-signal-cyan px-3.5 py-2.5 text-sm leading-5 text-ink-primary placeholder:text-ink-muted resize-y"
              />
            )}
          </FormField>

          <IconButton
            size="lg"
            onClick={toggleDictation}
            label={dictating ? 'Stop dictation' : 'Dictate prompt'}
            aria-pressed={dictating}
            className={`w-10 h-10 sm:w-11 sm:h-11 rounded-full border shrink-0 transition-colors ${
              dictating
                ? 'bg-signal-crimson-dim border-signal-crimson text-signal-crimson animate-pulse'
                : 'bg-stratum-raised border-hairline hover:border-hairline-strong text-ink-secondary hover:text-ink-primary'
            }`}
          >
            {dictating ? <MicOff className="w-4 h-4" /> : <Mic className="w-4 h-4" />}
          </IconButton>

          <IconButton
            size="lg"
            disabled={sending || uploadingAny || (!draft.trim() && readyAttachmentCount === 0)}
            onClick={() => void handleSend()}
            label="Send prompt"
            className="w-10 h-10 sm:w-11 sm:h-11 rounded-full bg-signal-cyan text-ink-inverse shrink-0 disabled:opacity-35"
          >
            {sending ? <Loader2 className="w-4 h-4 animate-spin" /> : <Send className="w-4 h-4" />}
          </IconButton>
        </div>
      </div>

      {toolsOpen && (
        <SessionToolsDrawer
          client={client}
          sessionId={session.session_id}
          initialTab={toolsInitialTab}
          initialSearchQuery={toolsInitialSearch}
          initialBtwQuestion={toolsInitialBtw}
          currentModel={modelOpt?.currentValue || null}
          btwHistory={btwHistory}
          onAddBtwEntry={(entry) => setBtwHistory((prev) => [...prev, entry])}
          liveDelegations={liveDelegations}
          onJumpToTool={(tcId) => {
            setForcedOpenToolId(tcId);
            document
              .getElementById(`tool-${tcId}`)
              ?.scrollIntoView({ behavior: 'smooth', block: 'center' });
          }}
          onInsertToComposer={insertToComposer}
          onSendPrompt={(prompt) => void sendTextPrompt(prompt)}
          onClose={() => setToolsOpen(false)}
        />
      )}

      {/* Project Permission Rules Modal */}
      {rulesModalOpen && (
        <AccessibleDialog
          onClose={closeRulesModal}
          variant="modal"
          backdropClassName="fixed inset-0 z-50 bg-black/70 flex items-center justify-center p-4"
          panelClassName="w-full max-w-md max-h-[80vh] flex flex-col rounded-2xl bg-stratum-base border border-hairline-strong overflow-hidden"
        >
          {({ titleId }) => (
            <>
              <div className="px-4 py-3 border-b border-hairline flex items-center justify-between">
                <div className="min-w-0">
                  <h3 id={titleId} className="text-sm font-semibold text-ink-primary">
                    Project Permission Rules
                  </h3>
                  <p className="text-[11px] font-mono text-ink-muted truncate">{session.cwd}</p>
                </div>
                <IconButton
                  size="sm"
                  onClick={closeRulesModal}
                  label="Close permission rules"
                  className="p-1.5 rounded-lg text-ink-muted hover:text-ink-primary hover:bg-stratum-raised"
                >
                  <X className="w-4 h-4" />
                </IconButton>
              </div>
              <div className="flex-1 overflow-y-auto p-4 space-y-2">
                {rulesError && (
                  <div
                    role="alert"
                    className="rounded-xl bg-signal-crimson-dim border border-signal-crimson/40 px-3 py-2 text-xs text-signal-crimson flex items-center justify-between gap-2"
                  >
                    <span className="break-words">{rulesError}</span>
                    <button
                      type="button"
                      onClick={() => setRulesError(null)}
                      aria-label="Dismiss error"
                      className="shrink-0 p-0.5 text-signal-crimson hover:bg-signal-crimson/15 rounded"
                    >
                      <X className="w-3.5 h-3.5" />
                    </button>
                  </div>
                )}
                {rulesLoading ? (
                  <div className="py-6 flex justify-center">
                    <Loader2 className="w-4 h-4 animate-spin text-signal-cyan" />
                  </div>
                ) : projectRules.length === 0 ? (
                  <p className="text-xs text-ink-muted text-center py-6">
                    No &ldquo;Always allow&rdquo; rules stored for this workspace.
                  </p>
                ) : (
                  projectRules.map((rule) => (
                    <div
                      key={rule.rule_id}
                      className="rounded-xl bg-chassis-void border border-hairline px-3 py-2.5 flex items-center justify-between gap-2"
                    >
                      <div className="min-w-0">
                        <div className="text-xs font-mono text-ink-primary truncate">
                          {rule.tool_kind}
                          {rule.command_prefix ? ` · ${rule.command_prefix}` : ''}
                        </div>
                        <div className="text-[10.5px] font-mono text-ink-muted truncate">
                          {rule.workspace_root}
                        </div>
                      </div>
                      <button
                        type="button"
                        onClick={() => void handleRevokePermissionRule(rule.rule_id)}
                        className="h-7 px-2.5 rounded-full bg-signal-crimson-dim text-signal-crimson text-[11px] font-mono shrink-0"
                      >
                        Revoke
                      </button>
                    </div>
                  ))
                )}
              </div>
            </>
          )}
        </AccessibleDialog>
      )}

      {/* Turn Outline Modal */}
      {turnOutlineOpen && userTurns.length > 0 && (
        <AccessibleDialog
          onClose={() => setTurnOutlineOpen(false)}
          variant="modal"
          closeOnBackdropClick
          backdropClassName="fixed inset-0 z-50 bg-black/70 flex items-end sm:items-center justify-center p-0 sm:p-4"
          panelClassName="w-full sm:max-w-lg max-h-[80vh] rounded-t-2xl sm:rounded-2xl bg-stratum-base border border-hairline-strong flex flex-col overflow-hidden"
        >
          {({ titleId }) => (
            <>
              <div className="px-4 py-3 border-b border-hairline flex items-center justify-between gap-2">
                <div>
                  <h3 id={titleId} className="text-sm font-semibold text-ink-primary">
                    Turn Outline
                  </h3>
                  <p className="text-[11px] font-mono text-ink-muted">
                    {userTurns.length} {userTurns.length === 1 ? 'prompt' : 'prompts'} in this chat
                  </p>
                </div>
                <IconButton
                  size="sm"
                  onClick={() => setTurnOutlineOpen(false)}
                  label="Close turn outline"
                  className="p-1.5 rounded-lg text-ink-muted hover:text-ink-primary hover:bg-stratum-raised"
                >
                  <X className="w-4 h-4" />
                </IconButton>
              </div>
              {userTurns.length >= 6 && (
                <div className="px-4 pt-3">
                  <div className="relative">
                    <Search className="w-3.5 h-3.5 text-ink-muted absolute left-3 top-1/2 -translate-y-1/2" />
                    <FormField label="Filter prompts" hideLabel>
                      {(field) => (
                        <input
                          {...field}
                          type="text"
                          value={turnOutlineFilter}
                          onChange={(e) => setTurnOutlineFilter(e.target.value)}
                          placeholder="Filter prompts…"
                          className="w-full h-9 pl-8 pr-3 rounded-lg bg-stratum-well border border-control-border focus:border-signal-cyan text-xs text-ink-primary placeholder:text-ink-muted"
                        />
                      )}
                    </FormField>
                  </div>
                </div>
              )}
              <div className="flex-1 overflow-y-auto p-4 space-y-2">
                {filteredOutlineTurns.length === 0 ? (
                  <p className="text-xs text-ink-muted text-center py-6">No matching prompts.</p>
                ) : (
                  filteredOutlineTurns.map((turn) => {
                    const idx = turn.turnNumber - 1;
                    const isActive = idx === activeTurnIdx;
                    return (
                      <button
                        key={turn.id}
                        type="button"
                        onClick={() => {
                          setTurnOutlineOpen(false);
                          jumpToTurn(idx);
                        }}
                        className={`w-full text-left rounded-xl px-3 py-2.5 border flex items-start gap-2.5 transition-colors ${
                          isActive
                            ? 'bg-signal-cyan-dim/40 border-signal-cyan/60'
                            : 'bg-chassis-void border-hairline hover:border-hairline-strong'
                        }`}
                      >
                        <span
                          className={`px-2 py-0.5 rounded-full text-[10.5px] font-mono shrink-0 ${
                            isActive
                              ? 'bg-signal-cyan text-ink-inverse font-semibold'
                              : 'bg-stratum-raised text-ink-secondary'
                          }`}
                        >
                          #{turn.turnNumber}
                        </span>
                        <div className="min-w-0 flex-1 space-y-1">
                          <div className="text-xs text-ink-primary line-clamp-2">{turn.preview}</div>
                          <div className="flex items-center gap-2 text-[10.5px] font-mono text-ink-muted">
                            {turn.ts && <span>{new Date(turn.ts).toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' })}</span>}
                            {turn.toolCount > 0 && (
                              <span className="text-signal-cyan">
                                {turn.toolCount} {turn.toolCount === 1 ? 'tool' : 'tools'}
                              </span>
                            )}
                          </div>
                        </div>
                      </button>
                    );
                  })
                )}
              </div>
            </>
          )}
        </AccessibleDialog>
      )}

      {/* Fullscreen Composer Modal */}
      {fullscreenComposerOpen && (
        <AccessibleDialog
          onClose={() => setFullscreenComposerOpen(false)}
          variant="fullscreen"
          initialFocusRef={fullscreenTextareaRef}
          backdropClassName="fixed inset-0 z-50 bg-chassis-void flex flex-col"
          panelClassName="w-full h-full flex flex-col"
        >
          {({ titleId }) => (
            <>
              <div className="shrink-0 px-3 sm:px-4 py-2.5 bg-stratum-base border-b border-hairline flex items-center justify-between gap-2">
                <div className="flex items-center gap-2.5">
                  <IconButton
                    size="md"
                    onClick={() => setFullscreenComposerOpen(false)}
                    label="Collapse fullscreen composer"
                    tooltip="Collapse fullscreen composer (Esc)"
                    className="p-2 rounded-lg text-ink-secondary hover:text-ink-primary hover:bg-stratum-raised"
                  >
                    <Minimize2 className="w-4 h-4" />
                  </IconButton>
                  <div>
                    <h3 id={titleId} className="text-sm font-semibold text-ink-primary">
                      {isRunning ? 'Compose follow-up' : 'Compose message'}
                    </h3>
                    <p className="text-[11px] font-mono text-ink-muted tnum">
                      {draft.length} chars · {draft ? draft.split('\n').length : 0}{' '}
                      {(draft ? draft.split('\n').length : 0) === 1 ? 'line' : 'lines'} · Ctrl+Enter to send
                    </p>
                  </div>
                </div>
                <button
                  type="button"
                  disabled={sending || uploadingAny || (!draft.trim() && readyAttachmentCount === 0)}
                  onClick={() => {
                    setFullscreenComposerOpen(false);
                    void handleSend();
                  }}
                  className="h-9 px-4 rounded-full bg-signal-cyan text-ink-inverse text-xs font-mono font-semibold inline-flex items-center gap-1.5 disabled:opacity-35"
                >
                  {sending ? <Loader2 className="w-3.5 h-3.5 animate-spin" /> : <Send className="w-3.5 h-3.5" />}
                  {isRunning ? 'Queue' : 'Send'}
                </button>
              </div>

              <div className="flex-1 min-h-0 p-4 flex flex-col relative">
                {fullscreenComposerOpen &&
                  renderAutocompleteListbox('absolute bottom-4 left-4 right-4 shadow-lg')}
                <span role="status" aria-live="polite" className="sr-only">
                  {activeAutocompleteAnnouncement}
                </span>
                <FormField label={isRunning ? 'Compose follow-up' : 'Compose message'} hideLabel>
                  {(field) => (
                    <textarea
                      {...field}
                      ref={fullscreenTextareaRef}
                      value={draft}
                      aria-autocomplete="list"
                      aria-controls={autocompleteOpen ? autocompleteListboxId : undefined}
                      onChange={(e) => {
                        setDraft(e.target.value);
                        setCursorPos(e.target.selectionStart ?? e.target.value.length);
                      }}
                      onClick={(e) =>
                        setCursorPos(e.currentTarget.selectionStart ?? e.currentTarget.value.length)
                      }
                      onKeyUp={(e) =>
                        setCursorPos(e.currentTarget.selectionStart ?? e.currentTarget.value.length)
                      }
                      onKeyDown={(e) => {
                        if (handleAutocompleteKeyDown(e)) {
                          e.stopPropagation();
                          if (e.key === 'Escape') {
                            e.nativeEvent.stopPropagation();
                          }
                          return;
                        }
                        if ((e.metaKey || e.ctrlKey) && e.key === 'Enter') {
                          e.preventDefault();
                          setFullscreenComposerOpen(false);
                          void handleSend();
                        }
                      }}
                      placeholder="Write a detailed prompt, paste logs, use @file or /command…"
                      className="flex-1 w-full rounded-2xl bg-stratum-well border border-control-border focus:border-signal-cyan p-4 text-sm leading-relaxed text-ink-primary placeholder:text-ink-muted resize-none font-sans"
                    />
                  )}
                </FormField>
              </div>

              <div className="shrink-0 px-4 py-2.5 bg-stratum-base border-t border-hairline flex items-center justify-between gap-2">
                <div className="flex items-center gap-2">
                  <input
                    ref={fullscreenFileInputRef}
                    type="file"
                    multiple
                    className="hidden"
                    onChange={(e) => void handleFileSelect(e.target.files)}
                  />
                  <IconButton
                    size="md"
                    disabled={!session.is_live || uploadingAny}
                    onClick={() => fullscreenFileInputRef.current?.click()}
                    label="Attach file"
                    tooltip="Attach file (<= 10 MiB)"
                    className="w-9 h-9 rounded-full bg-stratum-raised border border-hairline hover:border-hairline-strong text-ink-secondary hover:text-ink-primary disabled:opacity-40"
                  >
                    <Paperclip className="w-4 h-4" />
                  </IconButton>
                  <IconButton
                    size="md"
                    onClick={() => {
                      const nextDraft = !draft
                        ? '/'
                        : draft.startsWith('/')
                          ? draft
                          : draft.startsWith(' ')
                            ? `/${draft}`
                            : `/ ${draft}`;
                      pendingSelectionRef.current = { target: 'fullscreen', pos: 1 };
                      setDraft(nextDraft);
                      setCursorPos(1);
                      const el = fullscreenTextareaRef.current;
                      if (el) {
                        el.focus();
                        if (nextDraft === draft) {
                          el.setSelectionRange(1, 1);
                        }
                      }
                    }}
                    label="Insert slash command"
                    tooltip="Insert / slash command"
                    className="w-9 h-9 rounded-full bg-stratum-raised border border-hairline hover:border-hairline-strong text-ink-secondary hover:text-ink-primary"
                  >
                    <Slash className="w-4 h-4" />
                  </IconButton>
                  {pendingAttachments.length > 0 && (
                    <span className="text-[11px] font-mono text-ink-muted">
                      {pendingAttachments.length} attached
                    </span>
                  )}
                </div>
                <IconButton
                  size="md"
                  onClick={toggleDictation}
                  label={dictating ? 'Stop dictation' : 'Dictate prompt'}
                  aria-pressed={dictating}
                  className={`w-9 h-9 rounded-full border ${
                    dictating
                      ? 'bg-signal-crimson-dim border-signal-crimson text-signal-crimson animate-pulse'
                      : 'bg-stratum-raised border-hairline text-ink-secondary hover:text-ink-primary'
                  }`}
                >
                  {dictating ? <MicOff className="w-4 h-4" /> : <Mic className="w-4 h-4" />}
                </IconButton>
              </div>
            </>
          )}
        </AccessibleDialog>
      )}

      {renameDialogOpen && (
        <ConfirmDialog
          title="Rename Session"
          inputDefaultValue={session.title || ''}
          inputPlaceholder="Session title"
          confirmLabel="Save"
          onConfirm={async (next) => {
            if (!next || next === session.title) {
              setRenameDialogOpen(false);
              return;
            }
            const updated = await client.updateSessionMeta(session.session_id, { title: next });
            onSessionUpdated({ ...session, ...updated });
            setRenameDialogOpen(false);
          }}
          onCancel={() => setRenameDialogOpen(false)}
        />
      )}
    </div>
  );
}
