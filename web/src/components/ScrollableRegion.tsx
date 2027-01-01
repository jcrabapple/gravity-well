import React from 'react';

export type ScrollableRegionElement = 'div' | 'pre';
export type ScrollableRegionRole = 'region' | 'group' | 'img';

export type ScrollableRegionProps<T extends ScrollableRegionElement = 'div'> = {
  /** Element tag to render (`'div'` or `'pre'`). Defaults to `'div'`. */
  as?: T;
  /** Required programmatic accessible name exposed via `aria-label`. */
  label: string;
  /**
   * ARIA role for the scrollable container.
   * Defaults to `'region'` for major inspection viewports; pass `'group'` for
   * repeated inline chat blocks or `'img'` for rendered diagram containers.
   */
  role?: ScrollableRegionRole;
  /**
   * Whether the container is keyboard focusable (`tabIndex={0}`).
   * Defaults to `true`; pass `false` when scrolling is disabled (e.g. wrapped code blocks).
   */
  focusable?: boolean;
} & Omit<React.ComponentPropsWithoutRef<T>, 'aria-label' | 'role' | 'tabIndex'>;

type ScrollableRegionComponent = <T extends ScrollableRegionElement = 'div'>(
  props: ScrollableRegionProps<T> & {
    ref?: React.Ref<T extends 'pre' ? HTMLPreElement : HTMLDivElement>;
  }
) => React.ReactElement | null;

const ScrollableRegionImpl = React.forwardRef<
  HTMLElement,
  ScrollableRegionProps<ScrollableRegionElement>
>(function ScrollableRegion(
  {
    as = 'div',
    label,
    role = 'region',
    focusable = true,
    className = '',
    children,
    ...rest
  },
  ref
) {
  const combinedClassName = [focusable ? 'gw-scroll-region' : '', className]
    .filter(Boolean)
    .join(' ');
  const elementProps: Record<string, unknown> = {
    ...rest,
    ref,
    role,
    'aria-label': label,
    tabIndex: focusable ? 0 : undefined,
    className: combinedClassName || undefined,
  };

  if (children === undefined) {
    return React.createElement(as, elementProps);
  }

  return React.createElement(as, elementProps, children);
});

export const ScrollableRegion = ScrollableRegionImpl as unknown as ScrollableRegionComponent;
