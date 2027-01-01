import { useId, type ReactNode } from 'react';

export interface FormFieldControlProps {
  id: string;
  'aria-invalid'?: true;
  'aria-describedby'?: string;
  'aria-required'?: true;
}

export interface FormFieldProps {
  label: ReactNode;
  required?: boolean;
  hideLabel?: boolean;
  hint?: ReactNode;
  error?: string | null;
  labelAction?: ReactNode;
  className?: string;
  labelClassName?: string;
  children: (controlProps: FormFieldControlProps) => ReactNode;
}

const DEFAULT_LABEL_CLASS =
  'block text-[11px] font-mono uppercase tracking-wider text-ink-secondary';

export function FormField({
  label,
  required = false,
  hideLabel = false,
  hint,
  error,
  labelAction,
  className,
  labelClassName = DEFAULT_LABEL_CLASS,
  children,
}: FormFieldProps) {
  const baseId = useId();
  const inputId = `${baseId}-input`;
  const hintId = `${baseId}-hint`;
  const errorId = `${baseId}-error`;

  const describedByParts: string[] = [];
  if (hint) describedByParts.push(hintId);
  if (error) describedByParts.push(errorId);

  const controlProps: FormFieldControlProps = {
    id: inputId,
    ...(error ? { 'aria-invalid': true as const } : {}),
    ...(describedByParts.length > 0 ? { 'aria-describedby': describedByParts.join(' ') } : {}),
    ...(required ? { 'aria-required': true as const } : {}),
  };

  if (hideLabel && !className && !labelAction && hint === undefined && error === undefined) {
    return (
      <>
        <label htmlFor={inputId} className="sr-only">
          {label}
        </label>
        {children(controlProps)}
      </>
    );
  }

  const labelEl = (
    <label htmlFor={inputId} className={hideLabel ? 'sr-only' : labelClassName}>
      {label}
      {required && !hideLabel && (
        <span aria-hidden="true" className="text-signal-amber ml-0.5">
          *
        </span>
      )}
    </label>
  );

  return (
    <div className={className ?? 'space-y-1.5'}>
      {labelAction ? (
        <div className="flex items-center justify-between gap-2 min-h-6 [&_button]:min-h-6 [&_button]:min-w-6 [&_button]:inline-flex [&_button]:items-center">
          {labelEl}
          {labelAction}
        </div>
      ) : (
        labelEl
      )}
      {hint && (
        <p id={hintId} className="text-[11px] text-ink-muted">
          {hint}
        </p>
      )}
      {children(controlProps)}
      {error && (
        <p id={errorId} role="alert" className="text-[11px] font-mono text-signal-crimson leading-snug">
          {error}
        </p>
      )}
    </div>
  );
}
