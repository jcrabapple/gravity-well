import { useCallback, useEffect, useRef, useState } from 'react';
import { AlertCircle, Loader2, X } from 'lucide-react';
import { formatUserError } from '../utils/errors';
import { FormField } from './ui/FormField';
import { IconButton } from './IconButton';
import { AccessibleDialog } from './ui/AccessibleDialog';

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
  const promptInputRef = useRef<HTMLInputElement>(null);
  const submittingRef = useRef(false);
  const mountedRef = useRef(true);

  useEffect(() => {
    mountedRef.current = true;
    return () => {
      mountedRef.current = false;
    };
  }, []);

  async function handleSubmit(e: React.SyntheticEvent<HTMLFormElement>) {
    e.preventDefault();
    if (submittingRef.current) return;
    if (isPrompt && !val.trim()) return;
    submittingRef.current = true;
    setError(null);
    setSubmitting(true);
    try {
      await onConfirm(isPrompt ? val.trim() : undefined);
    } catch (err) {
      if (mountedRef.current) {
        setError(formatUserError(err, 'Action failed. Please try again.'));
      }
    } finally {
      submittingRef.current = false;
      if (mountedRef.current) {
        setSubmitting(false);
      }
    }
  }

  return (
    <AccessibleDialog
      onClose={() => {
        if (!submittingRef.current) onCancel();
      }}
      closeOnEscape={!submitting}
      closeOnBackdropClick={!submitting}
      variant="modal"
      role={destructive ? 'alertdialog' : 'dialog'}
      hasDescription={Boolean(message)}
      initialFocusRef={isPrompt ? promptInputRef : undefined}
      backdropClassName="fixed inset-0 z-50 bg-black/75 flex items-center justify-center p-4"
      panelClassName="w-full max-w-md rounded-2xl bg-stratum-base border border-hairline-strong p-5 space-y-4"
      as="form"
      onSubmit={(e) => void handleSubmit(e)}
    >
      {({ titleId, descriptionId }) => (
        <>
          <div className="flex items-start justify-between gap-3">
            <h3 id={titleId} className="text-[15px] font-semibold text-ink-primary">
              {title}
            </h3>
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

          {message && (
            <p id={descriptionId} className="text-xs text-ink-secondary leading-relaxed">
              {message}
            </p>
          )}

          {isPrompt && (
            <FormField label={inputPlaceholder || title} hideLabel>
              {(field) => (
                <input
                  {...field}
                  ref={promptInputRef}
                  type="text"
                  disabled={submitting}
                  value={val}
                  onChange={(e) => {
                    setVal(e.target.value);
                    if (error) setError(null);
                  }}
                  placeholder={inputPlaceholder}
                  className="w-full h-10 rounded-[10px] bg-stratum-well border border-control-border focus:border-signal-cyan px-3 text-sm text-ink-primary placeholder:text-ink-muted disabled:opacity-50"
                />
              )}
            </FormField>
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
        </>
      )}
    </AccessibleDialog>
  );
}

export interface ConfirmDialogOptions {
  title: string;
  message?: string;
  confirmLabel?: string;
  destructive?: boolean;
  inputDefaultValue?: string;
  inputPlaceholder?: string;
  onConfirm: (inputValue?: string) => Promise<void> | void;
}

export function useConfirmDialog() {
  const [state, setState] = useState<{ key: number; options: ConfirmDialogOptions } | null>(null);
  const nextKeyRef = useRef(1);

  const confirm = useCallback((next: ConfirmDialogOptions) => {
    setState({ key: nextKeyRef.current++, options: next });
  }, []);

  const handleCancel = useCallback(() => {
    setState(null);
  }, []);

  const dialog = state ? (
    <ConfirmDialog
      key={state.key}
      title={state.options.title}
      message={state.options.message}
      confirmLabel={state.options.confirmLabel}
      destructive={state.options.destructive}
      inputDefaultValue={state.options.inputDefaultValue}
      inputPlaceholder={state.options.inputPlaceholder}
      onConfirm={async (inputValue) => {
        await state.options.onConfirm(inputValue);
        setState((curr) => (curr?.key === state.key ? null : curr));
      }}
      onCancel={handleCancel}
    />
  ) : null;

  return { confirm, dialog };
}
