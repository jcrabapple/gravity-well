import { forwardRef, type ButtonHTMLAttributes } from 'react';

export interface ToggleButtonProps
  extends Omit<ButtonHTMLAttributes<HTMLButtonElement>, 'aria-pressed'> {
  /** Required pressed state exposed via `aria-pressed`. */
  pressed: boolean;
  /** Optional classes applied only when `pressed` is `true`. */
  activeClassName?: string;
  /** Optional classes applied only when `pressed` is `false`. */
  inactiveClassName?: string;
}

export const ToggleButton = forwardRef<HTMLButtonElement, ToggleButtonProps>(function ToggleButton(
  {
    pressed,
    activeClassName,
    inactiveClassName,
    type = 'button',
    className,
    ...rest
  },
  ref
) {
  const combinedClassName = [
    className,
    pressed ? activeClassName : inactiveClassName,
  ]
    .filter(Boolean)
    .join(' ');

  return (
    <button
      ref={ref}
      type={type}
      aria-pressed={pressed}
      className={combinedClassName || undefined}
      {...rest}
    />
  );
});

export interface DisclosureButtonProps
  extends Omit<ButtonHTMLAttributes<HTMLButtonElement>, 'aria-expanded' | 'aria-controls'> {
  /** Required expanded state exposed via `aria-expanded`. */
  expanded: boolean;
  /** Optional ID of the controlled element; emitted as `aria-controls` only when defined. */
  controlsId?: string;
}

export const DisclosureButton = forwardRef<HTMLButtonElement, DisclosureButtonProps>(
  function DisclosureButton(
    {
      expanded,
      controlsId,
      type = 'button',
      ...rest
    },
    ref
  ) {
    return (
      <button
        ref={ref}
        type={type}
        aria-expanded={expanded}
        aria-controls={controlsId || undefined}
        {...rest}
      />
    );
  }
);
