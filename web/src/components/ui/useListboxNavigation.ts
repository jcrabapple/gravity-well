import type React from 'react';
import { useCallback, useEffect, useId, useState } from 'react';

export interface UseListboxNavigationOptions {
  isOpen: boolean;
  itemCount: number;
  onSelect: (index: number) => void;
  onClose: () => void;
  idPrefix?: string;
  resetKey?: string;
}

export interface UseListboxNavigationResult {
  listboxId: string;
  activeIndex: number;
  setActiveIndex: React.Dispatch<React.SetStateAction<number>>;
  activeDescendantId: string | undefined;
  getOptionId: (index: number) => string;
  handleKeyDown: (e: React.KeyboardEvent) => boolean;
}

export function useListboxNavigation({
  isOpen,
  itemCount,
  onSelect,
  onClose,
  idPrefix,
  resetKey,
}: UseListboxNavigationOptions): UseListboxNavigationResult {
  const autoId = useId();
  const prefix = idPrefix ?? autoId;
  const listboxId = `${prefix}-listbox`;
  const [activeIndex, setActiveIndex] = useState(0);

  // Reset highlight to first item whenever the popup opens, query changes, or item count drops
  useEffect(() => {
    setActiveIndex(0);
  }, [isOpen, resetKey]);

  useEffect(() => {
    if (!isOpen || itemCount === 0) {
      setActiveIndex(0);
      return;
    }
    setActiveIndex((prev) => (prev >= itemCount ? 0 : prev));
  }, [isOpen, itemCount]);

  const getOptionId = useCallback(
    (index: number) => `${prefix}-option-${index}`,
    [prefix]
  );

  const clampedIndex = itemCount > 0 ? Math.max(0, Math.min(activeIndex, itemCount - 1)) : -1;
  const activeDescendantId =
    isOpen && clampedIndex >= 0 ? getOptionId(clampedIndex) : undefined;

  useEffect(() => {
    if (!activeDescendantId || typeof document === 'undefined') return;
    const el = document.getElementById(activeDescendantId);
    el?.scrollIntoView?.({ block: 'nearest' });
  }, [activeDescendantId]);

  const handleKeyDown = useCallback(
    (e: React.KeyboardEvent): boolean => {
      if (!isOpen || itemCount <= 0) {
        return false;
      }

      if (e.nativeEvent.isComposing || e.keyCode === 229) {
        return false;
      }

      if (e.key === 'ArrowDown') {
        e.preventDefault();
        setActiveIndex((prev) => (prev + 1) % itemCount);
        return true;
      }

      if (e.key === 'ArrowUp') {
        e.preventDefault();
        setActiveIndex((prev) => (prev - 1 + itemCount) % itemCount);
        return true;
      }

      if (e.key === 'Enter' && !e.shiftKey && !e.ctrlKey && !e.metaKey && !e.altKey) {
        e.preventDefault();
        onSelect(clampedIndex >= 0 ? clampedIndex : 0);
        return true;
      }

      if (e.key === 'Escape') {
        e.preventDefault();
        e.stopPropagation();
        onClose();
        return true;
      }

      if (e.key === 'Tab') {
        onClose();
        return false;
      }

      return false;
    },
    [isOpen, itemCount, clampedIndex, onSelect, onClose]
  );

  return {
    listboxId,
    activeIndex: clampedIndex >= 0 ? clampedIndex : 0,
    setActiveIndex,
    activeDescendantId,
    getOptionId,
    handleKeyDown,
  };
}
