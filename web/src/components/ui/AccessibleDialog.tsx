import React, { useEffect, useId, useRef } from 'react';
import { createPortal } from 'react-dom';

export type DialogVariant = 'modal' | 'drawer' | 'fullscreen';

const FOCUSABLE_SELECTOR = [
  'a[href]',
  'area[href]',
  'button:not([disabled])',
  'input:not([disabled]):not([type="hidden"])',
  'select:not([disabled])',
  'textarea:not([disabled])',
  'iframe',
  'object',
  'embed',
  '[contenteditable]:not([contenteditable="false"])',
  '[tabindex]:not([tabindex="-1"])',
].join(', ');

const IGNORED_BODY_TAGS = new Set([
  'SCRIPT',
  'STYLE',
  'LINK',
  'META',
  'NOSCRIPT',
  'TEMPLATE',
]);

interface DialogStackEntry {
  id: string;
  getPortalRoot: () => HTMLElement | null;
  getPanel: () => HTMLElement | null;
  onClose: () => void;
}

interface SavedInertState {
  prevAriaHidden: string | null;
  prevInertAttr: boolean;
  prevInertProp: boolean;
}

const dialogStack: DialogStackEntry[] = [];
const hiddenBackgroundElements = new Map<HTMLElement, SavedInertState>();

function isTopmostDialog(id: string): boolean {
  return dialogStack.length > 0 && dialogStack[dialogStack.length - 1].id === id;
}

function restoreElementInert(el: HTMLElement, saved: SavedInertState): void {
  if (saved.prevAriaHidden === null) {
    el.removeAttribute('aria-hidden');
  } else {
    el.setAttribute('aria-hidden', saved.prevAriaHidden);
  }
  if (!saved.prevInertAttr) {
    el.removeAttribute('inert');
  }
  try {
    (el as HTMLElement & { inert: boolean }).inert = saved.prevInertProp;
  } catch {
    // Ignore in environments where HTMLElement.inert setter is not supported
  }
}

function hideElementInert(el: HTMLElement): void {
  if (!hiddenBackgroundElements.has(el)) {
    hiddenBackgroundElements.set(el, {
      prevAriaHidden: el.getAttribute('aria-hidden'),
      prevInertAttr: el.hasAttribute('inert'),
      prevInertProp: Boolean((el as HTMLElement & { inert?: boolean }).inert),
    });
  }
  el.setAttribute('aria-hidden', 'true');
  el.setAttribute('inert', '');
  try {
    (el as HTMLElement & { inert: boolean }).inert = true;
  } catch {
    // Ignore in environments where HTMLElement.inert setter is not supported
  }
}

function syncBackgroundInert(): void {
  if (typeof document === 'undefined' || !document.body) return;

  if (dialogStack.length === 0) {
    for (const [el, saved] of hiddenBackgroundElements.entries()) {
      restoreElementInert(el, saved);
    }
    hiddenBackgroundElements.clear();
    return;
  }

  const activeEntry = dialogStack[dialogStack.length - 1];
  const activeRoot = activeEntry.getPortalRoot();
  const activePanel = activeEntry.getPanel();

  // Un-hide the newly active dialog root (for example when a nested dialog closes)
  if (activeRoot && hiddenBackgroundElements.has(activeRoot)) {
    const saved = hiddenBackgroundElements.get(activeRoot)!;
    restoreElementInert(activeRoot, saved);
    hiddenBackgroundElements.delete(activeRoot);
  }

  for (const child of Array.from(document.body.children)) {
    if (!(child instanceof HTMLElement)) continue;
    if (IGNORED_BODY_TAGS.has(child.tagName)) continue;
    if (activeRoot && child === activeRoot) continue;
    if (activePanel && child.contains(activePanel)) {
      if (hiddenBackgroundElements.has(child)) {
        const saved = hiddenBackgroundElements.get(child)!;
        restoreElementInert(child, saved);
        hiddenBackgroundElements.delete(child);
      }
      continue;
    }
    hideElementInert(child);
  }
}

export function getFocusableElements(container: HTMLElement): HTMLElement[] {
  const candidates = Array.from(container.querySelectorAll<HTMLElement>(FOCUSABLE_SELECTOR));
  return candidates.filter((el) => {
    if (el.hasAttribute('disabled') || el.matches(':disabled')) return false;
    if (el.getAttribute('aria-hidden') === 'true') return false;
    if (el.hidden || el.closest('[hidden], [inert]')) return false;
    let node: HTMLElement | null = el;
    while (node && node !== container.parentElement) {
      const style = window.getComputedStyle(node);
      if (style.display === 'none') return false;
      if (node === el && style.visibility === 'hidden') return false;
      node = node.parentElement;
    }
    return true;
  });
}

export interface UseDialogA11yOptions {
  /** Whether the dialog is currently open. Defaults to true. */
  open?: boolean;
  /** Callback invoked when Escape is pressed on the topmost dialog. */
  onClose: () => void;
  /** Ref to the dialog panel element (must have tabIndex={-1} for fallback focus). */
  containerRef: React.RefObject<HTMLElement | null>;
  /** Optional ref to the portal backdrop root element directly under document.body. */
  backdropRef?: React.RefObject<HTMLElement | null>;
  /** Optional ref to an element that should receive initial focus on open. */
  initialFocusRef?: React.RefObject<HTMLElement | null>;
  /** Whether Escape closes the dialog. Defaults to true. */
  closeOnEscape?: boolean;
}

export function useDialogA11y({
  open = true,
  onClose,
  containerRef,
  backdropRef,
  initialFocusRef,
  closeOnEscape = true,
}: UseDialogA11yOptions): void {
  const dialogId = useId();
  const onCloseRef = useRef(onClose);
  onCloseRef.current = onClose;
  const closeOnEscapeRef = useRef(closeOnEscape);
  closeOnEscapeRef.current = closeOnEscape;
  const initialFocusRefRef = useRef(initialFocusRef);
  initialFocusRefRef.current = initialFocusRef;

  useEffect(() => {
    if (!open) return;

    const panel = containerRef.current;
    const activeEl = document.activeElement;
    const previousActive =
      activeEl instanceof HTMLElement &&
      activeEl !== document.body &&
      activeEl !== document.documentElement &&
      (!panel || !panel.contains(activeEl))
        ? activeEl
        : null;

    const entry: DialogStackEntry = {
      id: dialogId,
      getPortalRoot: () => backdropRef?.current ?? containerRef.current,
      getPanel: () => containerRef.current,
      onClose: () => onCloseRef.current(),
    };

    dialogStack.push(entry);
    syncBackgroundInert();

    if (panel) {
      const explicitTarget = initialFocusRefRef.current?.current;
      if (explicitTarget && panel.contains(explicitTarget)) {
        explicitTarget.focus();
      } else if (!document.activeElement || !panel.contains(document.activeElement)) {
        const focusables = getFocusableElements(panel);
        if (focusables.length > 0) {
          focusables[0].focus();
        } else {
          panel.focus();
        }
      }
    }

    function handleKeyDown(e: KeyboardEvent) {
      if (e.isComposing || e.defaultPrevented) return;
      if (!isTopmostDialog(dialogId)) return;

      if (e.key === 'Escape' && closeOnEscapeRef.current) {
        e.preventDefault();
        e.stopPropagation();
        onCloseRef.current();
        return;
      }

      if (e.key === 'Tab') {
        const currentPanel = containerRef.current;
        if (!currentPanel) return;

        const focusables = getFocusableElements(currentPanel);
        if (focusables.length === 0) {
          e.preventDefault();
          currentPanel.focus();
          return;
        }

        const first = focusables[0];
        const last = focusables[focusables.length - 1];
        const active = document.activeElement as HTMLElement | null;

        if (!active || !currentPanel.contains(active)) {
          e.preventDefault();
          (e.shiftKey ? last : first).focus();
          return;
        }

        if (e.shiftKey) {
          if (active === first || active === currentPanel) {
            e.preventDefault();
            last.focus();
          }
        } else if (active === last) {
          e.preventDefault();
          first.focus();
        }
      }
    }

    function handleFocusIn(e: FocusEvent) {
      if (!isTopmostDialog(dialogId)) return;
      const currentPanel = containerRef.current;
      if (!currentPanel) return;
      if (e.target instanceof Node && !currentPanel.contains(e.target)) {
        const focusables = getFocusableElements(currentPanel);
        if (focusables.length > 0) {
          focusables[0].focus();
        } else {
          currentPanel.focus();
        }
      }
    }

    window.addEventListener('keydown', handleKeyDown);
    document.addEventListener('focusin', handleFocusIn);

    return () => {
      window.removeEventListener('keydown', handleKeyDown);
      document.removeEventListener('focusin', handleFocusIn);

      const wasTopmost = isTopmostDialog(dialogId);
      const idx = dialogStack.findIndex((item) => item.id === dialogId);
      if (idx !== -1) {
        dialogStack.splice(idx, 1);
      }

      // Restore background/parent inert state BEFORE attempting to restore focus
      syncBackgroundInert();

      if (!wasTopmost) return;

      if (
        previousActive &&
        previousActive.isConnected &&
        !previousActive.closest('[inert]') &&
        typeof previousActive.focus === 'function'
      ) {
        previousActive.focus();
      } else if (dialogStack.length > 0) {
        const parentPanel = dialogStack[dialogStack.length - 1].getPanel();
        if (parentPanel && typeof parentPanel.focus === 'function') {
          parentPanel.focus();
        }
      }
    };
  }, [open, dialogId, containerRef, backdropRef]);
}

export interface AccessibleDialogRenderIds {
  titleId: string;
  descriptionId: string;
}

export interface AccessibleDialogProps {
  /** Whether the dialog is open. Defaults to true for conditional mounting. */
  open?: boolean;
  /** Called when the user presses Escape or clicks the backdrop (if enabled). */
  onClose: () => void;
  /** Layout variant controlling default backdrop presentation. */
  variant?: DialogVariant;
  /** ARIA dialog role: 'dialog' by default or 'alertdialog' for destructive alerts. */
  role?: 'dialog' | 'alertdialog';
  /** Direct accessible name when no visible title heading is linked via aria-labelledby. */
  ariaLabel?: string;
  /** Optional explicit title ID (overrides auto-generated titleId). */
  titleId?: string;
  /** Optional explicit description ID for aria-describedby. */
  descriptionId?: string;
  /** Set true when rendering a description element using the generated descriptionId. */
  hasDescription?: boolean;
  /** Optional ref to focus when the dialog opens. */
  initialFocusRef?: React.RefObject<HTMLElement | null>;
  /** Whether Escape closes the dialog. Defaults to true. */
  closeOnEscape?: boolean;
  /** Whether clicking the backdrop outside the panel calls onClose. Defaults to true for modal and drawer variants, false for fullscreen. */
  closeOnBackdropClick?: boolean;
  /** Override classes for the fixed backdrop wrapper. */
  backdropClassName?: string;
  /** Classes for the dialog panel element. */
  panelClassName?: string;
  /** Element type for the dialog panel ('div' or 'form'). Defaults to 'div'. */
  as?: 'div' | 'form';
  /** Form submit handler when as="form". */
  onSubmit?: (e: React.SyntheticEvent<HTMLFormElement>) => void;
  /** Children or render function receiving { titleId, descriptionId }. */
  children: React.ReactNode | ((ids: AccessibleDialogRenderIds) => React.ReactNode);
}

const DEFAULT_BACKDROP_CLASSES: Record<DialogVariant, string> = {
  modal: 'fixed inset-0 z-50 bg-black/75 flex items-end sm:items-center justify-center p-0 sm:p-4',
  drawer: 'fixed inset-0 z-50 bg-black/65 flex justify-end',
  fullscreen: 'fixed inset-0 z-50 bg-chassis-void flex flex-col',
};

export function AccessibleDialog({
  open = true,
  onClose,
  variant = 'modal',
  role = 'dialog',
  ariaLabel,
  titleId: explicitTitleId,
  descriptionId: explicitDescriptionId,
  hasDescription = false,
  initialFocusRef,
  closeOnEscape = true,
  closeOnBackdropClick,
  backdropClassName,
  panelClassName = '',
  as = 'div',
  onSubmit,
  children,
}: AccessibleDialogProps) {
  const generatedTitleId = useId();
  const generatedDescriptionId = useId();
  const backdropRef = useRef<HTMLDivElement>(null);
  const panelRef = useRef<HTMLElement>(null);

  const effectiveTitleId = explicitTitleId ?? generatedTitleId;
  const effectiveDescriptionId = explicitDescriptionId ?? generatedDescriptionId;

  useDialogA11y({
    open,
    onClose,
    containerRef: panelRef,
    backdropRef,
    initialFocusRef,
    closeOnEscape,
  });

  if (!open) return null;

  const resolvedBackdropClass = backdropClassName ?? DEFAULT_BACKDROP_CLASSES[variant];
  const resolvedPanelClass = [panelClassName, 'focus:outline-none'].filter(Boolean).join(' ');

  const ariaProps: React.AriaAttributes & { role: 'dialog' | 'alertdialog' } = {
    role,
    'aria-modal': 'true',
    ...(ariaLabel && !explicitTitleId
      ? { 'aria-label': ariaLabel }
      : { 'aria-labelledby': effectiveTitleId }),
    ...(explicitDescriptionId || hasDescription
      ? { 'aria-describedby': effectiveDescriptionId }
      : {}),
  };

  const renderedChildren =
    typeof children === 'function'
      ? children({ titleId: effectiveTitleId, descriptionId: effectiveDescriptionId })
      : children;

  const panel =
    as === 'form' ? (
      <form
        ref={panelRef as React.RefObject<HTMLFormElement>}
        tabIndex={-1}
        onSubmit={onSubmit}
        className={resolvedPanelClass}
        {...ariaProps}
      >
        {renderedChildren}
      </form>
    ) : (
      <div
        ref={panelRef as React.RefObject<HTMLDivElement>}
        tabIndex={-1}
        className={resolvedPanelClass}
        {...ariaProps}
      >
        {renderedChildren}
      </div>
    );

  const effectiveCloseOnBackdropClick = closeOnBackdropClick ?? variant !== 'fullscreen';

  const content = (
    <div
      ref={backdropRef}
      data-accessible-dialog-backdrop={variant}
      className={resolvedBackdropClass}
      onClick={
        effectiveCloseOnBackdropClick
          ? (e) => {
              if (e.target === e.currentTarget) {
                onClose();
              }
            }
          : undefined
      }
    >
      {panel}
    </div>
  );

  if (typeof document === 'undefined' || !document.body) {
    return content;
  }

  return createPortal(content, document.body);
}
