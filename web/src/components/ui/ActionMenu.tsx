import React, { useCallback, useEffect, useId, useRef, useState } from 'react';

export interface ActionMenuItem {
  id: string;
  label: React.ReactNode;
  icon?: React.ReactNode;
  disabled?: boolean;
  className?: string;
  role?: 'menuitem' | 'menuitemradio';
  checked?: boolean;
  sectionLabel?: string;
  dividerBefore?: boolean;
  onSelect: () => void;
}

export interface ActionMenuTriggerProps {
  ref: React.RefObject<HTMLButtonElement | null>;
  'aria-haspopup': 'menu';
  'aria-expanded': boolean;
  'aria-controls': string | undefined;
  onClick: (e: React.MouseEvent<HTMLButtonElement>) => void;
  onKeyDown: (e: React.KeyboardEvent<HTMLButtonElement>) => void;
}

export interface ActionMenuProps {
  items: ReadonlyArray<ActionMenuItem>;
  menuLabel: string;
  renderTrigger: (props: ActionMenuTriggerProps) => React.ReactNode;
  menuHeader?: React.ReactNode;
  open?: boolean;
  onOpenChange?: (open: boolean) => void;
  stopPropagation?: boolean;
  containerClassName?: string;
  menuClassName?: string;
}

export function ActionMenu({
  items,
  menuLabel,
  renderTrigger,
  menuHeader,
  open: controlledOpen,
  onOpenChange,
  stopPropagation = false,
  containerClassName = '',
  menuClassName = 'absolute right-2 top-10 z-30 w-44 rounded-xl bg-stratum-raised border border-hairline-strong py-1 text-xs',
}: ActionMenuProps) {
  const [uncontrolledOpen, setUncontrolledOpen] = useState(false);
  const isControlled = controlledOpen !== undefined;
  const open = isControlled ? controlledOpen : uncontrolledOpen;

  const menuId = useId();
  const containerRef = useRef<HTMLDivElement | null>(null);
  const triggerRef = useRef<HTMLButtonElement | null>(null);
  const itemRefs = useRef<Array<HTMLButtonElement | null>>([]);
  const pendingFocusEdgeRef = useRef<'first' | 'last'>('first');
  const prevOpenRef = useRef(false);
  const itemsRef = useRef(items);
  itemsRef.current = items;

  const setOpen = useCallback(
    (next: boolean) => {
      if (!isControlled) {
        setUncontrolledOpen(next);
      }
      onOpenChange?.(next);
    },
    [isControlled, onOpenChange]
  );

  const findEdgeEnabled = useCallback(
    (fromEnd: boolean): number => {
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
    },
    [items]
  );

  const findNextEnabled = useCallback(
    (startIndex: number, step: 1 | -1): number => {
      const len = items.length;
      if (len === 0) return -1;
      for (let offset = 1; offset <= len; offset++) {
        const idx = (startIndex + offset * step + len) % len;
        if (!items[idx]?.disabled) return idx;
      }
      return -1;
    },
    [items]
  );

  // Move focus into the menu only on the false -> true open transition
  useEffect(() => {
    const wasOpen = prevOpenRef.current;
    prevOpenRef.current = open;
    if (!open || wasOpen) return;
    const currentItems = itemsRef.current;
    const fromEnd = pendingFocusEdgeRef.current === 'last';
    let targetIdx = -1;
    if (fromEnd) {
      for (let i = currentItems.length - 1; i >= 0; i--) {
        if (!currentItems[i]?.disabled) {
          targetIdx = i;
          break;
        }
      }
    } else {
      for (let i = 0; i < currentItems.length; i++) {
        if (!currentItems[i]?.disabled) {
          targetIdx = i;
          break;
        }
      }
    }
    if (targetIdx !== -1) {
      itemRefs.current[targetIdx]?.focus();
    }
  }, [open]);

  // Outside pointer-down dismissal and document-level Escape fallback
  useEffect(() => {
    if (!open) return;
    function handlePointerDown(e: PointerEvent) {
      if (containerRef.current && !containerRef.current.contains(e.target as Node)) {
        setOpen(false);
      }
    }
    function handleDocumentKeyDown(e: KeyboardEvent) {
      if (e.key === 'Escape') {
        e.preventDefault();
        setOpen(false);
        triggerRef.current?.focus();
      }
    }
    document.addEventListener('pointerdown', handlePointerDown);
    document.addEventListener('keydown', handleDocumentKeyDown);
    return () => {
      document.removeEventListener('pointerdown', handlePointerDown);
      document.removeEventListener('keydown', handleDocumentKeyDown);
    };
  }, [open, setOpen]);

  function handleTriggerClick(e: React.MouseEvent<HTMLButtonElement>) {
    if (stopPropagation) e.stopPropagation();
    pendingFocusEdgeRef.current = 'first';
    setOpen(!open);
  }

  function handleTriggerKeyDown(e: React.KeyboardEvent<HTMLButtonElement>) {
    if (e.key === 'ArrowDown') {
      e.preventDefault();
      if (stopPropagation) e.stopPropagation();
      pendingFocusEdgeRef.current = 'first';
      setOpen(true);
    } else if (e.key === 'ArrowUp') {
      e.preventDefault();
      if (stopPropagation) e.stopPropagation();
      pendingFocusEdgeRef.current = 'last';
      setOpen(true);
    } else if (e.key === 'Escape' && open) {
      e.preventDefault();
      e.stopPropagation();
      setOpen(false);
    }
  }

  function handleItemKeyDown(e: React.KeyboardEvent<HTMLButtonElement>, idx: number) {
    if (e.key === 'ArrowDown') {
      e.preventDefault();
      const next = findNextEnabled(idx, 1);
      if (next !== -1) itemRefs.current[next]?.focus();
    } else if (e.key === 'ArrowUp') {
      e.preventDefault();
      const prev = findNextEnabled(idx, -1);
      if (prev !== -1) itemRefs.current[prev]?.focus();
    } else if (e.key === 'Home') {
      e.preventDefault();
      const first = findEdgeEnabled(false);
      if (first !== -1) itemRefs.current[first]?.focus();
    } else if (e.key === 'End') {
      e.preventDefault();
      const last = findEdgeEnabled(true);
      if (last !== -1) itemRefs.current[last]?.focus();
    } else if (e.key === 'Escape') {
      e.preventDefault();
      e.stopPropagation();
      setOpen(false);
      triggerRef.current?.focus();
    } else if (e.key === 'Tab') {
      setOpen(false);
    }
  }

  return (
    <div ref={containerRef} className={containerClassName}>
      {renderTrigger({
        ref: triggerRef,
        'aria-haspopup': 'menu',
        'aria-expanded': open,
        'aria-controls': open ? menuId : undefined,
        onClick: handleTriggerClick,
        onKeyDown: handleTriggerKeyDown,
      })}

      {open && (
        <div id={menuId} role="menu" aria-label={menuLabel} className={menuClassName}>
          {menuHeader}
          {items.map((item, idx) => (
            <React.Fragment key={item.id}>
              {item.dividerBefore && (
                <div role="separator" className="my-1 border-t border-hairline" />
              )}
              {item.sectionLabel && (
                <div
                  aria-hidden="true"
                  className="px-4 py-1 text-[10px] font-mono uppercase tracking-wider text-ink-muted"
                >
                  {item.sectionLabel}
                </div>
              )}
              <button
                ref={(el) => {
                  itemRefs.current[idx] = el;
                }}
                type="button"
                role={item.role ?? 'menuitem'}
                aria-checked={item.role === 'menuitemradio' ? Boolean(item.checked) : undefined}
                tabIndex={-1}
                disabled={item.disabled}
                onClick={(e) => {
                  if (stopPropagation) e.stopPropagation();
                  if (item.disabled) return;
                  triggerRef.current?.focus();
                  setOpen(false);
                  item.onSelect();
                }}
                onKeyDown={(e) => handleItemKeyDown(e, idx)}
                className={
                  item.className ??
                  'w-full px-3 py-2 text-left text-ink-primary hover:bg-stratum-well flex items-center gap-2'
                }
              >
                {item.icon}
                {item.label}
              </button>
            </React.Fragment>
          ))}
        </div>
      )}
    </div>
  );
}
