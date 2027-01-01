import { useCallback, useEffect, useRef, useState } from 'react';

const DEFAULT_COPY_KEY = '__default__';

export interface UseCopyFeedbackResult {
  copiedKey: string | null;
  isCopied: (key?: string) => boolean;
  copy: (text: string, key?: string) => Promise<boolean>;
}

export function useCopyFeedback(resetDelayMs = 1500): UseCopyFeedbackResult {
  const [copiedKey, setCopiedKey] = useState<string | null>(null);
  const timerRef = useRef<number | null>(null);
  const isMountedRef = useRef(true);

  useEffect(() => {
    isMountedRef.current = true;
    return () => {
      isMountedRef.current = false;
      if (timerRef.current !== null) {
        window.clearTimeout(timerRef.current);
        timerRef.current = null;
      }
    };
  }, []);

  const isCopied = useCallback(
    (key?: string) => copiedKey === (key ?? DEFAULT_COPY_KEY),
    [copiedKey]
  );

  const copy = useCallback(
    async (text: string, key?: string): Promise<boolean> => {
      if (typeof navigator === 'undefined' || typeof navigator.clipboard?.writeText !== 'function') {
        return false;
      }

      try {
        await navigator.clipboard.writeText(text);
      } catch {
        return false;
      }

      if (!isMountedRef.current) {
        return false;
      }

      const targetKey = key ?? DEFAULT_COPY_KEY;
      setCopiedKey(targetKey);

      if (timerRef.current !== null) {
        window.clearTimeout(timerRef.current);
      }

      timerRef.current = window.setTimeout(() => {
        timerRef.current = null;
        if (isMountedRef.current) {
          setCopiedKey(null);
        }
      }, resetDelayMs);

      return true;
    },
    [resetDelayMs]
  );

  return {
    copiedKey,
    isCopied,
    copy,
  };
}
