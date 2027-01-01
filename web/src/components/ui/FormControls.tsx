import {
  forwardRef,
  type InputHTMLAttributes,
  type SelectHTMLAttributes,
  type TextareaHTMLAttributes,
} from 'react';

type AriaInvalidValue = boolean | 'false' | 'true' | 'grammar' | 'spelling' | undefined;

function buildControlClassName(
  className: string | undefined,
  invalid: boolean | undefined,
  ariaInvalid: AriaInvalidValue
): string {
  const isInvalid = Boolean(invalid) || ariaInvalid === true || ariaInvalid === 'true';
  const hasExplicitBorderColor =
    typeof className === 'string' && /\bborder-signal-[a-z-]+\b/.test(className);
  const hasExplicitTextColor =
    typeof className === 'string' && /\btext-(?:signal|ink)-[a-z-]+\b/.test(className);

  const borderClass = hasExplicitBorderColor
    ? ''
    : isInvalid
      ? 'border-signal-crimson'
      : 'border-control-border';
  const textClass = hasExplicitTextColor ? '' : 'text-ink-primary';

  return [
    'bg-stratum-well border',
    borderClass,
    'focus:border-signal-cyan',
    textClass,
    'placeholder:text-ink-muted',
    className,
  ]
    .filter(Boolean)
    .join(' ');
}

export interface TextInputProps extends InputHTMLAttributes<HTMLInputElement> {
  invalid?: boolean;
}

export const TextInput = forwardRef<HTMLInputElement, TextInputProps>(function TextInput(
  { className, invalid, ...props },
  ref
) {
  return (
    <input
      ref={ref}
      {...props}
      className={buildControlClassName(className, invalid, props['aria-invalid'])}
    />
  );
});

export interface SelectInputProps extends SelectHTMLAttributes<HTMLSelectElement> {
  invalid?: boolean;
}

export const SelectInput = forwardRef<HTMLSelectElement, SelectInputProps>(function SelectInput(
  { className, invalid, ...props },
  ref
) {
  return (
    <select
      ref={ref}
      {...props}
      className={buildControlClassName(className, invalid, props['aria-invalid'])}
    />
  );
});

export interface TextAreaInputProps extends TextareaHTMLAttributes<HTMLTextAreaElement> {
  invalid?: boolean;
}

export const TextAreaInput = forwardRef<HTMLTextAreaElement, TextAreaInputProps>(
  function TextAreaInput({ className, invalid, ...props }, ref) {
    return (
      <textarea
        ref={ref}
        {...props}
        className={buildControlClassName(className, invalid, props['aria-invalid'])}
      />
    );
  }
);
