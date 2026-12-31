import { useEffect, useState } from 'react';
import { FormField } from './ui/FormField';
import {
  Bell,
  BellRing,
  Check,
  Clock,
  Copy,
  MessageSquare,
  Plus,
  Trash2,
  X,
  Zap,
} from 'lucide-react';
import { formatRelativeTime, formatReminderTarget } from '../utils/format';
import { IconButton } from './IconButton';
import { AccessibleDialog } from './ui/AccessibleDialog';

export interface QuickNote {
  id: string;
  text: string;
  createdAt: string;
  remindAt: string | null;
  notified?: boolean;
}

const STORAGE_KEY = 'gw_quick_notes_v1';

export function loadQuickNotes(): QuickNote[] {
  try {
    const raw = localStorage.getItem(STORAGE_KEY);
    if (!raw) return [];
    const parsed = JSON.parse(raw);
    return Array.isArray(parsed) ? parsed : [];
  } catch {
    return [];
  }
}

export function saveQuickNotes(notes: QuickNote[]): void {
  try {
    localStorage.setItem(STORAGE_KEY, JSON.stringify(notes));
  } catch {
    // ignore storage quota errors
  }
}

interface QuickNotesDrawerProps {
  notes: QuickNote[];
  highlightedNoteId?: string | null;
  onChange: (notes: QuickNote[]) => void;
  onStartChatFromNote: (text: string, note?: QuickNote) => void;
  onClose: () => void;
}

const REMINDER_PRESETS = [
  { label: 'No reminder', hours: 0 },
  { label: '1h', hours: 1 },
  { label: '2h', hours: 2 },
  { label: '4h', hours: 4 },
  { label: '8h', hours: 8 },
  { label: '12h', hours: 12 },
  { label: '24h', hours: 24 },
];

export function QuickNotesDrawer({
  notes,
  highlightedNoteId = null,
  onChange,
  onStartChatFromNote,
  onClose,
}: QuickNotesDrawerProps) {
  const [text, setText] = useState('');
  const [reminderHours, setReminderHours] = useState(4);
  const [copiedId, setCopiedId] = useState<string | null>(null);
  const [notifPerm, setNotifPerm] = useState<string>(() =>
    typeof Notification !== 'undefined' ? Notification.permission : 'unsupported'
  );

  useEffect(() => {
    saveQuickNotes(notes);
  }, [notes]);

  async function requestNotifications() {
    if (typeof Notification === 'undefined') return;
    const res = await Notification.requestPermission();
    setNotifPerm(res);
  }

  function handleAdd(e: React.SyntheticEvent<HTMLFormElement>) {
    e.preventDefault();
    const cleaned = text.trim();
    if (!cleaned) return;
    const now = Date.now();
    const note: QuickNote = {
      id: `note_${now}_${Math.random().toString(36).slice(2, 6)}`,
      text: cleaned,
      createdAt: new Date(now).toISOString(),
      remindAt: reminderHours > 0 ? new Date(now + reminderHours * 3600_000).toISOString() : null,
      notified: false,
    };
    onChange([note, ...notes]);
    setText('');
  }

  function handleSnooze(id: string) {
    const nextIso = new Date(Date.now() + 3600_000).toISOString();
    onChange(
      notes.map((n) => (n.id === id ? { ...n, remindAt: nextIso, notified: false } : n))
    );
  }

  async function handleCopy(note: QuickNote) {
    try {
      await navigator.clipboard.writeText(note.text);
      setCopiedId(note.id);
      window.setTimeout(() => setCopiedId(null), 1500);
    } catch {
      // ignore
    }
  }

  const nowMs = Date.now();
  const targetPreview =
    reminderHours > 0 ? formatReminderTarget(nowMs + reminderHours * 3600_000) : null;

  const highlightedNote = highlightedNoteId
    ? notes.find((n) => n.id === highlightedNoteId) || null
    : null;
  const remainingNotes = highlightedNote
    ? notes.filter((n) => n.id !== highlightedNote.id)
    : notes;

  return (
    <AccessibleDialog
      onClose={onClose}
      variant="drawer"
      backdropClassName="fixed inset-0 z-50 bg-black/65 flex justify-end"
      panelClassName="w-full max-w-md h-full bg-stratum-base border-l border-hairline flex flex-col"
    >
      {({ titleId }) => (
        <>
          <div className="px-4 py-3.5 border-b border-hairline flex items-center justify-between">
            <div className="flex items-center gap-2">
              <Zap className="w-4 h-4 text-signal-amber" />
              <h2 id={titleId} className="text-sm font-semibold text-ink-primary">
                Quick Notes &amp; Reminders
              </h2>
            </div>
          <IconButton
            size="md"
            onClick={onClose}
            label="Close Quick Notes"
            className="w-9 h-9 rounded-full text-ink-secondary hover:text-ink-primary hover:bg-stratum-raised"
          >
            <X className="w-4 h-4" />
          </IconButton>
        </div>

        <form onSubmit={handleAdd} className="p-4 border-b border-hairline space-y-2.5 bg-chassis-void">
          <FormField label="Quick note or reminder" hideLabel>
            {(field) => (
              <textarea
                {...field}
                rows={3}
                value={text}
                onChange={(e) => setText(e.target.value)}
                placeholder="Capture a quick thought, bug idea, or reminder…"
                className="w-full rounded-[10px] bg-stratum-well border border-hairline focus:border-hairline-strong focus:outline-none p-3 text-sm text-ink-primary placeholder:text-ink-muted"
              />
            )}
          </FormField>
          <div className="flex flex-wrap items-center justify-between gap-2">
            <div className="flex flex-wrap gap-1">
              {REMINDER_PRESETS.map((p) => (
                <button
                  key={p.hours}
                  type="button"
                  onClick={() => setReminderHours(p.hours)}
                  className={`px-2 py-1 rounded-full text-[10.5px] font-mono border ${
                    reminderHours === p.hours
                      ? 'bg-signal-amber-dim border-signal-amber/60 text-signal-amber'
                      : 'bg-stratum-raised border-hairline text-ink-secondary'
                  }`}
                >
                  {p.label}
                </button>
              ))}
            </div>
            <button
              type="submit"
              disabled={!text.trim()}
              className="h-8 px-3.5 rounded-full bg-signal-amber text-ink-inverse text-xs font-semibold inline-flex items-center gap-1 disabled:opacity-40"
            >
              <Plus className="w-3.5 h-3.5" /> Save
            </button>
          </div>

          {targetPreview && (
            <div className="text-[11px] font-mono text-signal-amber inline-flex items-center gap-1.5">
              <Clock className="w-3 h-3" /> Reminds {targetPreview}
            </div>
          )}

          {notifPerm === 'default' && (
            <button
              type="button"
              onClick={() => void requestNotifications()}
              className="w-full py-1.5 rounded-lg bg-stratum-raised border border-hairline text-[11px] font-mono text-ink-secondary hover:text-signal-amber inline-flex items-center justify-center gap-1.5"
            >
              <Bell className="w-3.5 h-3.5" /> Enable browser reminder notifications
            </button>
          )}
        </form>

        <div className="flex-1 overflow-y-auto p-4 space-y-2.5">
          {highlightedNote && (
            <div className="rounded-2xl bg-signal-amber-dim/40 border border-signal-amber p-3.5 space-y-2.5">
              <div className="flex items-center justify-between text-[10.5px] font-mono uppercase tracking-wider text-signal-amber">
                <span className="inline-flex items-center gap-1 font-semibold">
                  <BellRing className="w-3.5 h-3.5" /> REMINDER
                </span>
                <span>{formatRelativeTime(highlightedNote.createdAt)}</span>
              </div>
              <p className="text-sm text-ink-primary whitespace-pre-wrap">{highlightedNote.text}</p>
              <div className="flex items-center justify-between gap-2 pt-2 border-t border-signal-amber/30">
                <button
                  type="button"
                  onClick={() => onStartChatFromNote(highlightedNote.text, highlightedNote)}
                  className="h-8 px-3 rounded-full bg-signal-cyan text-ink-inverse text-xs font-semibold inline-flex items-center gap-1"
                >
                  <MessageSquare className="w-3.5 h-3.5" /> Start Chat
                </button>
                <div className="flex items-center gap-1.5">
                  <button
                    type="button"
                    onClick={() => handleSnooze(highlightedNote.id)}
                    className="h-8 px-2.5 rounded-full bg-stratum-base border border-hairline text-[11px] font-mono text-ink-primary"
                  >
                    Snooze 1h
                  </button>
                  <button
                    type="button"
                    onClick={() => void handleCopy(highlightedNote)}
                    className="h-8 px-2.5 rounded-full bg-stratum-base border border-hairline text-[11px] font-mono text-ink-secondary hover:text-ink-primary"
                  >
                    {copiedId === highlightedNote.id ? 'Copied' : 'Copy'}
                  </button>
                  <IconButton
                    size="sm"
                    onClick={() => onChange(notes.filter((n) => n.id !== highlightedNote.id))}
                    className="w-8 h-8 rounded-full text-ink-secondary hover:text-signal-crimson"
                    label="Dismiss reminder"
                  >
                    <Trash2 className="w-3.5 h-3.5" />
                  </IconButton>
                </div>
              </div>
            </div>
          )}

          {remainingNotes.length === 0 && !highlightedNote ? (
            <p className="text-xs text-ink-muted text-center py-8">
              No quick notes yet. Save a thought above or launch a chat from any note.
            </p>
          ) : (
            remainingNotes.map((note) => {
              const due = note.remindAt ? Date.parse(note.remindAt) <= nowMs : false;
              return (
                <div
                  key={note.id}
                  className={`rounded-2xl bg-chassis-void border p-3.5 space-y-2.5 ${
                    due ? 'border-signal-amber' : 'border-hairline'
                  }`}
                >
                  <p className="text-sm text-ink-primary whitespace-pre-wrap">{note.text}</p>
                  <div className="flex flex-wrap items-center justify-between gap-2 text-[10.5px] font-mono text-ink-muted">
                    <span>{formatRelativeTime(note.createdAt)}</span>
                    {note.remindAt && (
                      <span
                        className={`inline-flex items-center gap-1 ${
                          due ? 'text-signal-amber font-semibold' : 'text-ink-secondary'
                        }`}
                      >
                        {due ? <BellRing className="w-3 h-3" /> : <Clock className="w-3 h-3" />}
                        {due
                          ? 'Reminder due'
                          : formatReminderTarget(Date.parse(note.remindAt))}
                      </span>
                    )}
                  </div>
                  <div className="flex items-center justify-between gap-2 pt-2 border-t border-hairline">
                    <button
                      type="button"
                      onClick={() => onStartChatFromNote(note.text, note)}
                      className="h-7 px-2.5 rounded-full bg-signal-cyan-dim text-signal-cyan text-[11px] font-mono inline-flex items-center gap-1"
                    >
                      <MessageSquare className="w-3 h-3" /> Start Chat
                    </button>
                    <div className="flex items-center gap-1">
                      <button
                        type="button"
                        onClick={() => handleSnooze(note.id)}
                        className="h-7 px-2 rounded-full bg-stratum-raised text-[10.5px] font-mono text-ink-secondary hover:text-ink-primary"
                        title="Snooze 1 hour"
                      >
                        +1h
                      </button>
                      <IconButton
                        size="sm"
                        onClick={() => void handleCopy(note)}
                        className="w-7 h-7 rounded-full text-ink-secondary hover:text-ink-primary"
                        label="Copy note"
                        tooltip="Copy"
                      >
                        {copiedId === note.id ? (
                          <Check className="w-3.5 h-3.5 text-signal-emerald" />
                        ) : (
                          <Copy className="w-3.5 h-3.5" />
                        )}
                      </IconButton>
                      <IconButton
                        size="sm"
                        onClick={() => onChange(notes.filter((n) => n.id !== note.id))}
                        className="w-7 h-7 rounded-full text-ink-muted hover:text-signal-crimson"
                        label="Delete note"
                      >
                        <Trash2 className="w-3.5 h-3.5" />
                      </IconButton>
                    </div>
                  </div>
                </div>
              );
            })
          )}
        </div>
        </>
      )}
    </AccessibleDialog>
  );
}
