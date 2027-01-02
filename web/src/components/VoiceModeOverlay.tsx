import { useEffect, useId, useRef, useState } from 'react';
import {
  ChevronDown,
  ChevronUp,
  Gauge,
  Mic,
  MicOff,
  PhoneOff,
  Volume2,
  VolumeX,
} from 'lucide-react';
import type { PendingPermission } from '../api/types';
import { formatUserError } from '../utils/errors';
import { IconButton } from './IconButton';
import { DisclosureButton, ToggleButton } from './ui/StatefulButtons';
import {
  getSpeechRecognitionCtor,
  isDestructivePermission,
  isSpeechSynthesisSupported,
  listSpeechVoices,
  parseVoiceCommand,
  speakText,
  stopSpeaking,
  VOICE_SPEED_STEPS,
  type BrowserSpeechRecognition,
} from '../utils/voice';

interface VoiceModeOverlayProps {
  sessionTitle: string;
  isAgentRunning: boolean;
  latestAgentText: string;
  pendingPermissions?: PendingPermission[];
  onSendVoicePrompt: (text: string) => Promise<void>;
  onCancelTurn?: () => Promise<void> | void;
  onResolvePermission?: (
    requestId: string,
    decision: 'allow_once' | 'allow_rule' | 'deny',
    optionId?: string | null
  ) => Promise<void>;
  onClose: () => void;
}

type VoiceState = 'idle' | 'listening' | 'thinking' | 'speaking' | 'unsupported';

export function VoiceModeOverlay({
  sessionTitle,
  isAgentRunning,
  latestAgentText,
  pendingPermissions = [],
  onSendVoicePrompt,
  onCancelTurn,
  onResolvePermission,
  onClose,
}: VoiceModeOverlayProps) {
  const [voiceState, setVoiceState] = useState<VoiceState>(() =>
    getSpeechRecognitionCtor() ? 'idle' : 'unsupported'
  );
  const [minimized, setMinimized] = useState(false);
  const [transcript, setTranscript] = useState('');
  const [statusNote, setStatusNote] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [micMuted, setMicMuted] = useState(false);
  const [agentMuted, setAgentMuted] = useState(!isSpeechSynthesisSupported());
  const [speedIdx, setSpeedIdx] = useState(1); // 1.0x
  const [voices, setVoices] = useState<SpeechSynthesisVoice[]>(() => listSpeechVoices());
  const [selectedVoiceUri, setSelectedVoiceUri] = useState<string>('');
  const [voicePickerOpen, setVoicePickerOpen] = useState(false);
  const voicePickerId = useId();
  const [elapsedSec, setElapsedSec] = useState(0);

  const recRef = useRef<BrowserSpeechRecognition | null>(null);
  const closedRef = useRef(false);
  const micMutedRef = useRef(micMuted);
  micMutedRef.current = micMuted;
  const agentMutedRef = useRef(agentMuted);
  agentMutedRef.current = agentMuted;
  const speedRef = useRef<number>(VOICE_SPEED_STEPS[speedIdx]);
  speedRef.current = VOICE_SPEED_STEPS[speedIdx];
  const selectedVoiceRef = useRef(selectedVoiceUri);
  selectedVoiceRef.current = selectedVoiceUri;
  const pendingPermsRef = useRef(pendingPermissions);
  pendingPermsRef.current = pendingPermissions;
  const isRunningRef = useRef(isAgentRunning);
  isRunningRef.current = isAgentRunning;

  const lastSpokenRef = useRef(latestAgentText);
  const wasRunningRef = useRef(isAgentRunning);
  const spokenPermIdsRef = useRef<Set<string>>(new Set());

  // Load voices list dynamically when speechSynthesis populates it
  useEffect(() => {
    if (!isSpeechSynthesisSupported()) return;
    const refreshVoices = () => setVoices(listSpeechVoices());
    refreshVoices();
    window.speechSynthesis.addEventListener?.('voiceschanged', refreshVoices);
    return () => {
      window.speechSynthesis.removeEventListener?.('voiceschanged', refreshVoices);
    };
  }, []);

  // Call duration timer (M:SS)
  useEffect(() => {
    const id = window.setInterval(() => setElapsedSec((s) => s + 1), 1000);
    return () => window.clearInterval(id);
  }, []);

  function stopListening() {
    if (recRef.current) {
      recRef.current.onend = null;
      recRef.current.onerror = null;
      recRef.current.onresult = null;
      try {
        recRef.current.stop();
      } catch {
        // ignore
      }
      recRef.current = null;
    }
  }

  function speakThenResume(text: string, preserveError = false) {
    if (agentMutedRef.current || !isSpeechSynthesisSupported()) {
      if (!closedRef.current && !micMutedRef.current && !isRunningRef.current) {
        startListening(preserveError);
      } else {
        setVoiceState('idle');
      }
      return;
    }
    setVoiceState('speaking');
    speakText(text, {
      rate: speedRef.current,
      voiceURI: selectedVoiceRef.current || null,
      onEnd: () => {
        if (closedRef.current) return;
        if (!micMutedRef.current && !isRunningRef.current) {
          startListening(preserveError);
        } else {
          setVoiceState('idle');
        }
      },
    });
  }

  function startListening(preserveError = false) {
    if (closedRef.current || micMutedRef.current) return;
    const Ctor = getSpeechRecognitionCtor();
    if (!Ctor) {
      setVoiceState('unsupported');
      return;
    }
    stopSpeaking();
    stopListening();
    if (!preserveError) {
      setError(null);
    }
    setTranscript('');

    const rec = new Ctor();
    rec.lang = navigator.language || 'en-US';
    rec.interimResults = true;
    rec.continuous = false;
    recRef.current = rec;

    let finalText = '';
    let hadNoSpeech = false;

    rec.onresult = (ev) => {
      let combined = '';
      for (let i = 0; i < ev.results.length; i++) {
        combined += ev.results[i][0].transcript;
        if (ev.results[i].isFinal) {
          finalText = combined.trim();
        }
      }
      setTranscript(combined.trim());
    };

    rec.onerror = (ev) => {
      if (ev.error === 'no-speech') {
        hadNoSpeech = true;
        return;
      }
      if (ev.error !== 'aborted') {
        setError(`Speech error: ${ev.error}`);
      }
      setVoiceState('idle');
    };

    rec.onend = () => {
      recRef.current = null;
      if (closedRef.current) return;
      const spoken = finalText.trim();
      if (!spoken) {
        // Auto-recover from NO_MATCH / silence in continuous hands-free mode
        if (hadNoSpeech && !micMutedRef.current && !isRunningRef.current) {
          window.setTimeout(() => {
            if (!closedRef.current && !micMutedRef.current && !isRunningRef.current) {
              startListening();
            }
          }, 300);
        } else {
          setVoiceState('idle');
        }
        return;
      }

      const activePerms = pendingPermsRef.current;
      const intent = parseVoiceCommand(spoken, activePerms.length > 0);

      if (intent.kind === 'end_call') {
        closedRef.current = true;
        stopListening();
        stopSpeaking();
        onClose();
        return;
      }

      if (intent.kind === 'cancel_turn') {
        setStatusNote('Cancelling active turn…');
        void Promise.resolve(onCancelTurn?.()).finally(() => {
          speakThenResume('Cancelled.');
        });
        return;
      }

      if (
        (intent.kind === 'allow_once' || intent.kind === 'allow_rule' || intent.kind === 'deny') &&
        activePerms.length > 0 &&
        onResolvePermission
      ) {
        const perm = activePerms[0];
        if (intent.kind !== 'deny' && isDestructivePermission(perm)) {
          setStatusNote('Destructive command blocked from voice approval — tap on screen.');
          speakThenResume(
            'That command looks destructive. Please review and tap on screen to approve.'
          );
          return;
        }
        const opt = perm.options?.find((o) =>
          intent.kind === 'deny'
            ? o.kind === 'reject_once' || o.kind === 'reject_always'
            : intent.kind === 'allow_rule'
              ? o.kind === 'allow_always'
              : o.kind === 'allow_once'
        );
        const successNote =
          intent.kind === 'deny'
            ? 'Denied permission via voice.'
            : intent.kind === 'allow_rule'
              ? 'Allowed in project via voice.'
              : 'Allowed once via voice.';
        setError(null);
        setStatusNote('Sending permission decision…');
        void onResolvePermission(perm.request_id, intent.kind, opt?.optionId ?? null)
          .then(() => {
            if (closedRef.current) return;
            setError(null);
            setStatusNote(successNote);
            if (!micMutedRef.current && !isRunningRef.current) {
              startListening();
            }
          })
          .catch((err) => {
            if (closedRef.current) return;
            setStatusNote(null);
            setError(formatUserError(err, 'Failed to resolve permission.'));
            speakThenResume('Could not update permission. Please try again.', true);
          });
        return;
      }

      if (intent.kind === 'prompt' && intent.text) {
        setError(null);
        setStatusNote(null);
        setVoiceState('thinking');
        void onSendVoicePrompt(intent.text).catch((err) => {
          setError(formatUserError(err, 'Failed to send voice prompt'));
          setVoiceState('idle');
        });
      }
    };

    try {
      rec.start();
      setVoiceState('listening');
    } catch {
      setVoiceState('idle');
    }
  }

  // Start listening immediately when Voice Mode opens
  useEffect(() => {
    closedRef.current = false;
    if (getSpeechRecognitionCtor() && !micMutedRef.current && !isRunningRef.current) {
      startListening();
    }
    return () => {
      closedRef.current = true;
      stopListening();
      stopSpeaking();
    };
  }, []);

  // Speak incoming permission prompts aloud
  useEffect(() => {
    if (pendingPermissions.length === 0) return;
    const perm = pendingPermissions[0];
    if (spokenPermIdsRef.current.has(perm.request_id)) return;
    spokenPermIdsRef.current.add(perm.request_id);
    stopListening();
    const label = perm.tool_call?.title || perm.tool_call?.kind || 'a tool action';
    const warning = isDestructivePermission(perm)
      ? 'Warning: this looks destructive and requires tapping on screen.'
      : 'Say allow once, always allow, or deny.';
    setStatusNote(`Permission: ${label}`);
    speakThenResume(`Approval needed for ${label}. ${warning}`);
  }, [pendingPermissions]);

  // Speak response when agent transitions from running -> idle with new text
  useEffect(() => {
    const finished = wasRunningRef.current && !isAgentRunning;
    wasRunningRef.current = isAgentRunning;
    if (isAgentRunning) {
      setVoiceState((prev) => (prev === 'listening' ? prev : 'thinking'));
      return;
    }
    if (finished && latestAgentText && latestAgentText !== lastSpokenRef.current) {
      lastSpokenRef.current = latestAgentText;
      speakThenResume(latestAgentText);
    }
  }, [isAgentRunning, latestAgentText]);

  function handleOrbTap() {
    if (voiceState === 'speaking') {
      stopSpeaking();
      setMicMuted(false);
      micMutedRef.current = false;
      startListening();
    } else if (voiceState === 'listening') {
      stopListening();
      setVoiceState('idle');
    } else if (voiceState !== 'unsupported') {
      setMicMuted(false);
      micMutedRef.current = false;
      startListening();
    }
  }

  function handleToggleMicMute() {
    const next = !micMuted;
    setMicMuted(next);
    micMutedRef.current = next;
    if (next) {
      stopListening();
      if (voiceState === 'listening') setVoiceState('idle');
    } else if (voiceState === 'idle') {
      startListening();
    }
  }

  function handleToggleAgentMute() {
    const next = !agentMuted;
    setAgentMuted(next);
    agentMutedRef.current = next;
    if (next) {
      stopSpeaking();
      if (voiceState === 'speaking') setVoiceState('idle');
    }
  }

  function handleCycleSpeed() {
    const nextIdx = (speedIdx + 1) % VOICE_SPEED_STEPS.length;
    setSpeedIdx(nextIdx);
  }

  const mm = Math.floor(elapsedSec / 60);
  const ss = String(elapsedSec % 60).padStart(2, '0');
  const speed = VOICE_SPEED_STEPS[speedIdx];

  return (
    <div className="shrink-0 mx-3 mb-2 rounded-2xl bg-stratum-base border border-signal-cyan/50 overflow-hidden">
      {/* Compact Header Strip (always visible; non-blocking so user can read chat & approvals) */}
      <div className="px-3.5 py-2.5 flex items-center justify-between gap-2 bg-stratum-raised/70 border-b border-hairline">
        <div className="flex items-center gap-2.5 min-w-0">
          <IconButton
            size="sm"
            onClick={handleOrbTap}
            disabled={voiceState === 'unsupported'}
            label="Tap to speak or interrupt"
            className={`w-8 h-8 rounded-full border shrink-0 transition-all ${
              voiceState === 'listening'
                ? 'bg-signal-cyan-dim border-signal-cyan text-signal-cyan animate-pulse'
                : voiceState === 'speaking'
                  ? 'bg-signal-emerald-dim border-signal-emerald text-signal-emerald'
                  : voiceState === 'thinking'
                    ? 'bg-signal-violet-dim border-signal-violet text-signal-violet animate-pulse'
                    : 'bg-stratum-base border-hairline text-ink-secondary'
            }`}
          >
            {voiceState === 'speaking' ? (
              <Volume2 className="w-4 h-4" />
            ) : micMuted || voiceState === 'unsupported' ? (
              <MicOff className="w-4 h-4" />
            ) : (
              <Mic className="w-4 h-4" />
            )}
          </IconButton>

          <div className="min-w-0">
            <div className="flex items-center gap-2">
              <span className="text-[11px] font-mono uppercase tracking-wider text-signal-cyan">
                Voice Call · {mm}:{ss}
              </span>
              {/* 5-bar reactive waveform */}
              <div className="flex items-end gap-0.5 h-3" aria-hidden="true">
                {[0.5, 0.9, 0.65, 1.0, 0.55].map((h, i) => (
                  <span
                    key={i}
                    className={`w-0.5 rounded-full transition-all ${
                      voiceState === 'listening'
                        ? 'bg-signal-cyan animate-pulse'
                        : voiceState === 'speaking'
                          ? 'bg-signal-emerald animate-pulse'
                          : 'bg-ink-muted/40'
                    }`}
                    style={{
                      height:
                        voiceState === 'listening' || voiceState === 'speaking'
                          ? `${Math.round(h * 12)}px`
                          : '4px',
                      animationDelay: `${i * 110}ms`,
                    }}
                  />
                ))}
              </div>
            </div>
            <div className="text-[11px] text-ink-secondary truncate">
              {voiceState === 'unsupported' && 'Web Speech API unavailable'}
              {voiceState === 'idle' && (micMuted ? 'Mic muted · tap mic to resume' : 'Tap to speak')}
              {voiceState === 'listening' && (transcript ? `“${transcript}”` : 'Listening…')}
              {voiceState === 'thinking' && 'Agent responding…'}
              {voiceState === 'speaking' && 'Speaking… tap to barge in'}
            </div>
          </div>
        </div>

        <div className="flex items-center gap-1 shrink-0">
          <IconButton
            size="sm"
            onClick={handleToggleMicMute}
            label={micMuted ? 'Unmute microphone' : 'Mute microphone'}
            aria-pressed={micMuted}
            className={`w-8 h-8 rounded-full border ${
              micMuted
                ? 'bg-signal-amber-dim border-signal-amber/50 text-signal-amber'
                : 'bg-stratum-base border-hairline text-ink-secondary hover:text-ink-primary'
            }`}
          >
            {micMuted ? <MicOff className="w-3.5 h-3.5" /> : <Mic className="w-3.5 h-3.5" />}
          </IconButton>

          {isSpeechSynthesisSupported() && (
            <IconButton
              size="sm"
              onClick={handleToggleAgentMute}
              label={agentMuted ? 'Unmute agent voice' : 'Mute agent voice'}
              aria-pressed={agentMuted}
              className={`w-8 h-8 rounded-full border ${
                agentMuted
                  ? 'bg-signal-amber-dim border-signal-amber/50 text-signal-amber'
                  : 'bg-stratum-base border-hairline text-ink-secondary hover:text-ink-primary'
              }`}
            >
              {agentMuted ? <VolumeX className="w-3.5 h-3.5" /> : <Volume2 className="w-3.5 h-3.5" />}
            </IconButton>
          )}

          <IconButton
            size="sm"
            onClick={() => setMinimized((m) => !m)}
            label={minimized ? 'Expand voice panel' : 'Minimize voice panel'}
            aria-expanded={!minimized}
            className="w-8 h-8 rounded-full bg-stratum-base border border-hairline text-ink-secondary hover:text-ink-primary"
          >
            {minimized ? <ChevronUp className="w-4 h-4" /> : <ChevronDown className="w-4 h-4" />}
          </IconButton>

          <button
            type="button"
            onClick={() => {
              closedRef.current = true;
              stopListening();
              stopSpeaking();
              onClose();
            }}
            aria-label="Exit Voice Mode"
            className="h-8 px-2.5 rounded-full bg-signal-crimson-dim border border-signal-crimson/40 text-signal-crimson text-[11px] font-mono inline-flex items-center gap-1"
          >
            <PhoneOff className="w-3.5 h-3.5" /> End
          </button>
        </div>
      </div>

      {!minimized && (
        <div className="px-3.5 py-2.5 space-y-2 bg-chassis-void/70">
          <div className="flex flex-wrap items-center justify-between gap-2 text-[11px] font-mono">
            <span className="text-ink-muted truncate">{sessionTitle}</span>
            <div className="flex items-center gap-1.5">
              {isSpeechSynthesisSupported() && (
                <>
                  <button
                    type="button"
                    onClick={handleCycleSpeed}
                    className="h-7 px-2 rounded-full bg-stratum-raised border border-hairline text-ink-secondary hover:text-signal-cyan inline-flex items-center gap-1 tnum"
                    title="Cycle speech speed"
                  >
                    <Gauge className="w-3 h-3" /> {speed.toFixed(2).replace(/\.00$/, '.0')}x
                  </button>
                  {voices.length > 0 && (
                    <DisclosureButton
                      expanded={voicePickerOpen}
                      controlsId={voicePickerOpen ? voicePickerId : undefined}
                      onClick={() => setVoicePickerOpen((v) => !v)}
                      className="h-7 px-2.5 rounded-full bg-stratum-raised border border-hairline text-ink-secondary hover:text-ink-primary"
                    >
                      Voice
                    </DisclosureButton>
                  )}
                </>
              )}
            </div>
          </div>

          {voicePickerOpen && voices.length > 0 && (
            <div
              id={voicePickerId}
              className="rounded-xl bg-stratum-base border border-hairline p-2 max-h-36 overflow-y-auto space-y-1"
            >
              <ToggleButton
                pressed={!selectedVoiceUri}
                onClick={() => {
                  setSelectedVoiceUri('');
                  setVoicePickerOpen(false);
                }}
                className="w-full text-left px-2 py-1 rounded text-[11px] font-mono"
                activeClassName="bg-signal-cyan-dim text-signal-cyan"
                inactiveClassName="text-ink-secondary hover:bg-stratum-raised"
              >
                System Default
              </ToggleButton>
              {voices.map((v) => (
                <ToggleButton
                  key={v.voiceURI}
                  pressed={selectedVoiceUri === v.voiceURI}
                  onClick={() => {
                    setSelectedVoiceUri(v.voiceURI);
                    setVoicePickerOpen(false);
                    speakText('Gravity Well voice preview.', {
                      rate: speed,
                      voiceURI: v.voiceURI,
                    });
                  }}
                  className="w-full text-left px-2 py-1 rounded text-[11px] font-mono flex items-center justify-between gap-2"
                  activeClassName="bg-signal-cyan-dim text-signal-cyan"
                  inactiveClassName="text-ink-secondary hover:bg-stratum-raised"
                >
                  <span className="truncate">{v.name}</span>
                  <span className="text-[10px] text-ink-muted shrink-0">{v.lang}</span>
                </ToggleButton>
              ))}
            </div>
          )}

          {statusNote && (
            <div className="text-[11px] font-mono text-signal-amber">{statusNote}</div>
          )}
          {error && (
            <div role="alert" className="text-[11px] font-mono text-signal-crimson">
              {error}
            </div>
          )}

          <div className="text-[10.5px] font-mono text-ink-muted">
            Voice commands: &ldquo;stop&rdquo;, &ldquo;bye&rdquo; · Permissions: &ldquo;allow once&rdquo;, &ldquo;always allow&rdquo;, &ldquo;deny&rdquo;
          </div>
        </div>
      )}
    </div>
  );
}
