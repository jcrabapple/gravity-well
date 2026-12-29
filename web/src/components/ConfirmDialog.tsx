import { useCallback, useEffect, useState } from 'react';
import { X } from 'lucide-react';
import { IconButton } from './IconButton';

interface ConfirmDialogProps {
  title: string;
  message?: string;
  confirmLabel?: string;
  destructive?: boolean;
  inputDefaultValue?: string;
  inputPlaceholder?: string;
  onConfirm: (inputValue?: string) => void;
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

  useEffect(() => {
    function onKey(e: KeyboardEvent) {
      if (e.key === 'Escape') onCancel();
    }
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, [onCancel]);

  return (
    <div className="fixed inset-0 z-50 bg-black/75 flex items-center justify-center p-4">
      <form
        onSubmit={(e) => {
          e.preventDefault();
          if (isPrompt && !val.trim()) return;
          onConfirm(isPrompt ? val.trim() : undefined);
        }}
        className="w-full max-w-md rounded-2xl bg-stratum-base border border-hairline-strong p-5 space-y-4"
      >
        <div className="flex items-start justify-between gap-3">
          <h3 className="text-[15px] font-semibold text-ink-primary">{title}</h3>
          <IconButton
            size="sm"
            onClick={onCancel}
            label="Cancel"
            className="w-8 h-8 rounded-full text-ink-muted hover:text-ink-primary hover:bg-stratum-raised"
          >
            <X className="w-4 h-4" />
          </IconButton>
        </div>

        {message && <p className="text-xs text-ink-secondary leading-relaxed">{message}</p>}

        {isPrompt && (
          <input
            type="text"
            autoFocus
            value={val}
            onChange={(e) => setVal(e.target.value)}
            placeholder={inputPlaceholder}
            className="w-full h-10 rounded-[10px] bg-stratum-well border border-hairline focus:border-hairline-strong focus:outline-none px-3 text-sm text-ink-primary placeholder:text-ink-muted"
          />
        )}

        <div className="flex justify-end gap-2 pt-1">
          <button
            type="button"
            onClick={onCancel}
            className="h-9 px-4 rounded-full bg-stratum-raised border border-hairline text-xs text-ink-secondary hover:text-ink-primary"
          >
            Cancel
          </button>
          <button
            type="submit"
            disabled={isPrompt && !val.trim()}
            className={`h-9 px-4 rounded-full text-xs font-semibold disabled:opacity-40 ${
              destructive
                ? 'bg-signal-crimson text-ink-inverse'
                : 'bg-signal-cyan text-ink-inverse'
            }`}
          >
            {confirmLabel}
          </button>
        </div>
      </form>
    </div>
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
  const [options, setOptions] = useState<ConfirmDialogOptions | null>(null);

  const confirm = useCallback((next: ConfirmDialogOptions) => {
    setOptions(next);
  }, []);

  const handleCancel = useCallback(() => {
    setOptions(null);
  }, []);

  const dialog = options ? (
    <ConfirmDialog
      title={options.title}
      message={options.message}
      confirmLabel={options.confirmLabel}
      destructive={options.destructive}
      inputDefaultValue={options.inputDefaultValue}
      inputPlaceholder={options.inputPlaceholder}
      onConfirm={(inputValue) => {
        const onConfirm = options.onConfirm;
        setOptions(null);
        void onConfirm(inputValue);
      }}
      onCancel={handleCancel}
    />
  ) : null;

  return { confirm, dialog };
}
