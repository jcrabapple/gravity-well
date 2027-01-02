import React, { useId, useRef } from 'react';
import { getTabId, getTabPanelId } from './ui/TabBar';

export { getTabId, getTabPanelId };

export interface WrappingTabItem<T extends string = string> {
  id: T;
  label: React.ReactNode;
  icon?: React.ReactNode;
  badge?: React.ReactNode;
  disabled?: boolean;
  className?: string;
}

export interface WrappingTabStripProps<T extends string = string> {
  items: ReadonlyArray<WrappingTabItem<T>>;
  activeId: T;
  onChange: (id: T) => void;
  ariaLabel?: string;
  ariaLabelledBy?: string;
  idPrefix?: string;
  roleMode?: 'tablist' | 'group';
  fullWidthOnMobile?: boolean;
  equalWidthOnMobile?: boolean;
  className?: string;
  tabClassName?: string;
  activeTabClassName?: string;
  inactiveTabClassName?: string;
}

export function WrappingTabStrip<T extends string = string>({
  items,
  activeId,
  onChange,
  ariaLabel,
  ariaLabelledBy,
  idPrefix,
  roleMode = 'tablist',
  fullWidthOnMobile = true,
  equalWidthOnMobile = true,
  className,
  tabClassName,
  activeTabClassName = 'bg-signal-cyan-dim text-signal-cyan border border-signal-cyan/40',
  inactiveTabClassName = 'border border-transparent text-ink-muted hover:text-ink-primary',
}: WrappingTabStripProps<T>) {
  const autoId = useId();
  const prefix = idPrefix ?? autoId;
  const tabRefs = useRef<Array<HTMLButtonElement | null>>([]);
  const isTablist = roleMode === 'tablist';

  function focusAndSelect(index: number) {
    const target = items[index];
    if (!target || target.disabled) return;
    onChange(target.id);
    tabRefs.current[index]?.focus();
  }

  function findNextEnabled(startIndex: number, step: 1 | -1): number {
    const len = items.length;
    if (len === 0) return -1;
    for (let offset = 1; offset <= len; offset++) {
      const idx = (startIndex + offset * step + len) % len;
      if (!items[idx]?.disabled) return idx;
    }
    return -1;
  }

  function findEdgeEnabled(fromEnd: boolean): number {
    if (fromEnd) {
      for (let i = items.length - 1; i >= 0; i--) {
        if (!items[i]?.disabled) return i;
      }
      return -1;
    }
    for (let i = 0; i < items.length; i++) {
      if (!items[i]?.disabled) return i;
    }
    return -1;
  }

  function handleKeyDown(e: React.KeyboardEvent<HTMLButtonElement>, currentIndex: number) {
    if (!isTablist || e.altKey || e.ctrlKey || e.metaKey) return;
    let nextIndex = -1;
    if (e.key === 'ArrowRight') {
      nextIndex = findNextEnabled(currentIndex, 1);
    } else if (e.key === 'ArrowLeft') {
      nextIndex = findNextEnabled(currentIndex, -1);
    } else if (e.key === 'Home') {
      nextIndex = findEdgeEnabled(false);
    } else if (e.key === 'End') {
      nextIndex = findEdgeEnabled(true);
    } else {
      return;
    }

    if (nextIndex !== -1) {
      e.preventDefault();
      focusAndSelect(nextIndex);
    }
  }

  const hasActiveEnabled = items.some((item) => item.id === activeId && !item.disabled);
  const fallbackFocusIndex = hasActiveEnabled ? -1 : findEdgeEnabled(false);

  const containerClasses = [
    'flex flex-wrap items-center gap-1 max-w-full min-w-0 rounded-[10px] sm:rounded-[8px] bg-stratum-well border border-hairline p-1 sm:p-0.5',
    fullWidthOnMobile ? 'w-full sm:w-auto' : 'w-auto',
    className,
  ]
    .filter(Boolean)
    .join(' ');

  const defaultTabClasses = [
    'px-2 sm:px-3 py-1.5 rounded-[6px] text-[11px] sm:text-xs font-mono inline-flex items-center justify-center gap-1 sm:gap-1.5 whitespace-nowrap transition-colors',
    equalWidthOnMobile ? 'flex-1 sm:flex-initial' : '',
  ]
    .filter(Boolean)
    .join(' ');

  const baseTabClasses = tabClassName ?? defaultTabClasses;

  return (
    <div
      role={isTablist ? 'tablist' : 'group'}
      aria-label={ariaLabel}
      aria-labelledby={ariaLabelledBy}
      className={containerClasses}
    >
      {items.map((item, idx) => {
        const isSelected = item.id === activeId;
        const isFocusable = isSelected || idx === fallbackFocusIndex;
        return (
          <button
            key={item.id}
            ref={(el) => {
              tabRefs.current[idx] = el;
            }}
            id={isTablist ? getTabId(prefix, item.id) : undefined}
            type="button"
            role={isTablist ? 'tab' : undefined}
            aria-selected={isTablist ? isSelected : undefined}
            aria-controls={isTablist && isSelected ? getTabPanelId(prefix, item.id) : undefined}
            aria-pressed={!isTablist ? isSelected : undefined}
            tabIndex={isTablist ? (isFocusable && !item.disabled ? 0 : -1) : undefined}
            disabled={item.disabled}
            onClick={() => {
              if (!item.disabled) onChange(item.id);
            }}
            onKeyDown={(e) => handleKeyDown(e, idx)}
            className={[
              baseTabClasses,
              isSelected ? activeTabClassName : inactiveTabClassName,
              item.className,
            ]
              .filter(Boolean)
              .join(' ')}
          >
            {item.icon}
            {item.label}
            {item.badge}
          </button>
        );
      })}
    </div>
  );
}
