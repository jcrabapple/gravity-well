import React, { useId, useRef } from 'react';

export interface TabBarItem<T extends string = string> {
  id: T;
  label: React.ReactNode;
  icon?: React.ReactNode;
  badge?: React.ReactNode;
  disabled?: boolean;
  className?: string;
}

export interface TabBarProps<T extends string = string> {
  items: ReadonlyArray<TabBarItem<T>>;
  activeId: T;
  onChange: (id: T) => void;
  ariaLabel?: string;
  ariaLabelledBy?: string;
  idPrefix?: string;
  className?: string;
  tabClassName?: string;
  activeTabClassName?: string;
  inactiveTabClassName?: string;
}

export function getTabId(idPrefix: string, id: string): string {
  return `${idPrefix}-tab-${id}`;
}

export function getTabPanelId(idPrefix: string, id: string): string {
  return `${idPrefix}-panel-${id}`;
}

export function TabBar<T extends string = string>({
  items,
  activeId,
  onChange,
  ariaLabel,
  ariaLabelledBy,
  idPrefix,
  className = 'flex flex-wrap items-center gap-0.5 max-w-full rounded-[8px] bg-stratum-well border border-hairline p-0.5',
  tabClassName = 'px-3 py-1.5 rounded-[6px] text-xs font-mono inline-flex items-center gap-1.5 transition-colors',
  activeTabClassName = 'bg-signal-cyan-dim text-signal-cyan',
  inactiveTabClassName = 'text-ink-muted hover:text-ink-primary',
}: TabBarProps<T>) {
  const autoId = useId();
  const prefix = idPrefix ?? autoId;
  const tabRefs = useRef<Array<HTMLButtonElement | null>>([]);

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
    if (e.altKey || e.ctrlKey || e.metaKey) return;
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

  return (
    <div
      role="tablist"
      aria-label={ariaLabel}
      aria-labelledby={ariaLabelledBy}
      className={className}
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
            id={getTabId(prefix, item.id)}
            type="button"
            role="tab"
            aria-selected={isSelected}
            aria-controls={isSelected ? getTabPanelId(prefix, item.id) : undefined}
            tabIndex={isFocusable && !item.disabled ? 0 : -1}
            disabled={item.disabled}
            onClick={() => {
              if (!item.disabled) onChange(item.id);
            }}
            onKeyDown={(e) => handleKeyDown(e, idx)}
            className={[
              tabClassName,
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
