import React from 'react';

export type IconButtonSize = 'compact' | 'sm' | 'md' | 'lg';

export interface IconButtonProps
  extends Omit<React.ButtonHTMLAttributes<HTMLButtonElement>, 'aria-label' | 'title'> {
  /** Optional ref forwarded to the underlying button element. */
  ref?: React.Ref<HTMLButtonElement>;
  /** Required programmatic accessible name exposed via aria-label. */
  label: string;
  /** Optional tooltip text for the HTML title attribute. Defaults to `label`; pass `false` to disable. */
  tooltip?: string | false;
  /** Minimum pointer target size variant: compact (24px), sm (28px), md (36px), lg (40px). */
  size?: IconButtonSize;
}

const SIZE_CLASSES: Record<IconButtonSize, string> = {
  compact: '',
  sm: 'min-h-7 min-w-7',
  md: 'min-h-9 min-w-9',
  lg: 'min-h-10 min-w-10',
};

function markDecorative(children: React.ReactNode): React.ReactNode {
  return React.Children.map(children, (child) => {
    if (React.isValidElement<Record<string, unknown>>(child)) {
      return React.cloneElement(child, { 'aria-hidden': 'true' });
    }
    return child;
  });
}

export function IconButton({
  ref,
  label,
  tooltip,
  size = 'compact',
  type = 'button',
  className = '',
  children,
  ...rest
}: IconButtonProps) {
  const titleAttr = tooltip === false ? undefined : (tooltip ?? label);
  const sizeClass = SIZE_CLASSES[size];
  const combinedClassName = [
    'min-h-6 min-w-6 inline-flex items-center justify-center',
    sizeClass,
    className,
  ]
    .filter(Boolean)
    .join(' ');

  return (
    <button
      ref={ref}
      type={type}
      aria-label={label}
      title={titleAttr}
      className={combinedClassName}
      {...rest}
    >
      {markDecorative(children)}
    </button>
  );
}
