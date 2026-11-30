import type { PendingPermission } from '../api/types';

export interface BrowserSpeechRecognition {
  lang: string;
  interimResults: boolean;
  continuous: boolean;
  onresult: ((ev: { results: ArrayLike<{ isFinal: boolean; 0: { transcript: string } }> }) => void) | null;
  onerror: ((ev: { error: string }) => void) | null;
  onend: (() => void) | null;
  start: () => void;
  stop: () => void;
  abort: () => void;
}

type SpeechCtor = new () => BrowserSpeechRecognition;

export const VOICE_SPEED_STEPS = [0.85, 1.0, 1.15, 1.35, 1.6, 2.0] as const;

export function getSpeechRecognitionCtor(): SpeechCtor | null {
  if (typeof window === 'undefined') return null;
  const w = window as unknown as {
    SpeechRecognition?: SpeechCtor;
    webkitSpeechRecognition?: SpeechCtor;
  };
  return w.SpeechRecognition || w.webkitSpeechRecognition || null;
}

export function isSpeechSynthesisSupported(): boolean {
  return typeof window !== 'undefined' && 'speechSynthesis' in window;
}

export function listSpeechVoices(): SpeechSynthesisVoice[] {
  if (!isSpeechSynthesisSupported()) return [];
  try {
    return window.speechSynthesis.getVoices().slice(0, 18);
  } catch {
    return [];
  }
}

/** Clean markdown for natural spoken TTS: strip link URLs, summarize code blocks, clip on sentence boundary. */
export function formatTextForSpeech(text: string, maxChars = 1200): string {
  const cleaned = text
    .replace(/```[\s\S]*?```/g, ' Code details are in the chat. ')
    .replace(/!\[([^\]]*)\]\([^)]+\)/g, '$1')
    .replace(/\[([^\]]+)\]\((?:https?:\/\/|mailto:|file:\/\/)[^)]+\)/g, '$1')
    .replace(/https?:\/\/\S+/g, '')
    .replace(/`([^`]+)`/g, '$1')
    .replace(/[#*_~>[\]]/g, ' ')
    .replace(/\s+/g, ' ')
    .trim();

  if (cleaned.length <= maxChars) return cleaned;
  const slice = cleaned.slice(0, maxChars);
  const lastBreak = Math.max(slice.lastIndexOf('. '), slice.lastIndexOf('! '), slice.lastIndexOf('? '));
  if (lastBreak > maxChars * 0.4) {
    return slice.slice(0, lastBreak + 1).trim();
  }
  const lastSpace = slice.lastIndexOf(' ');
  return (lastSpace > 0 ? slice.slice(0, lastSpace) : slice).trim();
}

export interface SpeakOptions {
  rate?: number;
  voiceURI?: string | null;
  onEnd?: () => void;
}

export function speakText(text: string, optsOrOnEnd?: SpeakOptions | (() => void)): void {
  const opts: SpeakOptions =
    typeof optsOrOnEnd === 'function' ? { onEnd: optsOrOnEnd } : optsOrOnEnd || {};

  if (!isSpeechSynthesisSupported()) {
    opts.onEnd?.();
    return;
  }
  const spoken = formatTextForSpeech(text);
  if (!spoken) {
    opts.onEnd?.();
    return;
  }
  window.speechSynthesis.cancel();
  const utt = new SpeechSynthesisUtterance(spoken);
  utt.rate = opts.rate ?? 1.05;
  if (opts.voiceURI) {
    const match = listSpeechVoices().find((v) => v.voiceURI === opts.voiceURI);
    if (match) utt.voice = match;
  }
  utt.onend = () => opts.onEnd?.();
  utt.onerror = () => opts.onEnd?.();
  window.speechSynthesis.speak(utt);
}

export function stopSpeaking(): void {
  if (isSpeechSynthesisSupported()) {
    window.speechSynthesis.cancel();
  }
}

export type VoiceCommandIntent =
  | { kind: 'end_call' }
  | { kind: 'cancel_turn' }
  | { kind: 'allow_once' }
  | { kind: 'allow_rule' }
  | { kind: 'deny' }
  | { kind: 'prompt'; text: string };

const DESTRUCTIVE_PATTERNS = [
  /\brm\s+-[^\s]*[rf]/i,
  /\brm\s+\//i,
  /\bsudo\b/i,
  /\bgit\s+push\s+(?:--force|-f)\b/i,
  /\bgit\s+reset\s+--hard\b/i,
  /\bdrop\s+(?:table|database|schema)\b/i,
  /\btruncate\s+table\b/i,
  /\bmkfs\b/i,
  /\bdd\s+if=/i,
  /\bchmod\s+777\b/i,
  />\s*\/dev\//i,
  /\bkill\s+-9\b/i,
];

export function isDestructivePermission(perm: PendingPermission): boolean {
  const raw = perm.tool_call?.rawInput ?? perm.tool_call?.raw_input;
  const serialized =
    (perm.tool_call?.title || '') +
    ' ' +
    (typeof raw === 'string' ? raw : raw != null ? JSON.stringify(raw) : '');
  return DESTRUCTIVE_PATTERNS.some((re) => re.test(serialized));
}

export function parseVoiceCommand(
  utterance: string,
  hasPendingPermission: boolean
): VoiceCommandIntent {
  const norm = utterance.trim().toLowerCase().replace(/[.!?,]+$/g, '').trim();
  if (!norm) return { kind: 'prompt', text: '' };

  if (
    /^(bye|goodbye|end call|hang up|stop voice mode|exit voice mode|close voice mode)$/.test(norm)
  ) {
    return { kind: 'end_call' };
  }

  if (/^(stop|cancel|abort|never mind|nevermind|stop generating)$/.test(norm)) {
    return { kind: 'cancel_turn' };
  }

  if (hasPendingPermission) {
    // Explicit negated-allow safeguard ("don't allow", "do not approve", etc.)
    if (/\b(don'?t|do not|never|not)\s+(allow|approve|permit|accept)\b/.test(norm)) {
      return { kind: 'deny' };
    }
    if (/^(deny|reject|no|decline|nope|block)$/.test(norm)) {
      return { kind: 'deny' };
    }
    if (/^(always allow|allow always|always allow in project|allow all)$/.test(norm)) {
      return { kind: 'allow_rule' };
    }
    if (/^(allow once|allow|approve|yes|go ahead|proceed|confirm)$/.test(norm)) {
      return { kind: 'allow_once' };
    }
  }

  return { kind: 'prompt', text: utterance.trim() };
}
