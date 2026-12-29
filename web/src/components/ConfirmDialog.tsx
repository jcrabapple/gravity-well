import { useEffect, useRef, useState } from 'react';
import { AlertCircle, Loader2, X } from 'lucide-react';
import { formatUserError } from '../utils/errors';
import { IconButton } from './IconButton';

interface ConfirmDialogProps {
  title: string;
  message?: string;
  confirmLabel?: string;
  destructive?: boolean;
  inputDefaultValue?: string;
  inputPlaceholder?: string;
  onConfirm: (inputValue?: string) => Promise<void> | void;
  onCancel: () => void;
}

export function ConfirmDialog({
  title,
  message,
  confirmLabel = 'Confirm',
  destructive = false,
  inputDefaultValue,
  inputPlaceholder,
  onConfirm,
  onCancel,
}: ConfirmDialogProps) {
  const isPrompt = inputDefaultValue !== undefined;
  const [val, setVal] = useState(inputDefaultValue ?? '');
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const mountedRef = useRef(true);

  useEffect(() => {
    mountedRef.current = true;
    return () => {
      mountedRef.current = false;
    };
  }, []);

  useEffect(() => {
    function onKey(e: KeyboardEvent) {
      if (e.key === 'Escape' && !submitting) onCancel();
    }
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, [onCancel, submitting]);

  async function handleSubmit(e: React.SyntheticEvent<HTMLFormElement>) {
    e.preventDefault();
    if (submitting) return;
    if (isPrompt && !val.trim()) return;
    setError(null);
    setSubmitting(true);
    try {
      await onConfirm(isPrompt ? val.trim() : undefined);
    } catch (err) {
      if (mountedRef.current) {
        setError(formatUserError(err, 'Action failed. Please try again.'));
      }
    } finally {
      if (mountedRef.current) {
        setSubmitting(false);
      }
    }
  }

  return (
    <div className="fixed inset-0 z-50 bg-black/75 flex items-center justify-center p-4">
      <form
        onSubmit={(e) => void handleSubmit(e)}
        className="w-full max-w-md rounded-2xl bg-stratum-base border border-hairline-strong p-5 space-y-4"
      >
        <div className="flex items-start justify-between gap-3">
          <h3 className="text-[15px] font-semibold text-ink-primary">{title}</h3>
          <IconButton
            size="sm"
            disabled={submitting}
            onClick={onCancel}
            label="Cancel"
            className="w-8 h-8 rounded-full text-ink-muted hover:text-ink-primary hover:bg-stratum-raised disabled:opacity-40"
          >
            <X className="w-4 h-4" />
          </IconButton>
        </div>

        {message && <p className="text-xs text-ink-secondary leading-relaxed">{message}</p>}

        {isPrompt && (
          <input
            type="text"
            autoFocus
            disabled={submitting}
            value={val}
            onChange={(e) => {
              setVal(e.target.value);
              if (error) setError(null);
            }}
            placeholder={inputPlaceholder}
            className="w-full h-10 rounded-[10px] bg-stratum-well border border-hairline focus:border-hairline-strong focus:outline-none px-3 text-sm text-ink-primary placeholder:text-ink-muted disabled:opacity-50"
          />
        )}

        {error && (
          <div
            role="alert"
            className="rounded-xl bg-signal-crimson-dim border border-signal-crimson/40 px-3 py-2 flex items-start gap-2 text-xs text-signal-crimson"
          >
            <AlertCircle className="w-4 h-4 shrink-0 mt-0.5" />
            <span className="leading-relaxed break-words">{error}</span>
          </div>
        )}

        <div className="flex justify-end gap-2 pt-1">
          <button
            type="button"
            disabled={submitting}
            onClick={onCancel}
            className="h-9 px-4 rounded-full bg-stratum-raised border border-hairline text-xs text-ink-secondary hover:text-ink-primary disabled:opacity-40"
          >
            Cancel
          </button>
          <button
            type="submit"
            disabled={submitting || (isPrompt && !val.trim())}
            className={`h-9 px-4 rounded-full text-xs font-semibold disabled:opacity-40 inline-flex items-center justify-center gap-1.5 ${
              destructive
                ? 'bg-signal-crimson text-ink-inverse'
                : 'bg-signal-cyan text-ink-inverse'
            }`}
          >
            {submitting && <Loader2 className="w-3.5 h-3.5 animate-spin" />}
            {confirmLabel}
          </button>
        </div>
      </form>
    </div>
  );
}
