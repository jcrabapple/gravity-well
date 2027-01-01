import { act, renderHook } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { useCopyFeedback } from '../components/ui/useCopyFeedback';

describe('useCopyFeedback', () => {
  const originalClipboard = navigator.clipboard;
  let writeText: ReturnType<typeof vi.fn>;

  beforeEach(() => {
    vi.useFakeTimers();
    writeText = vi.fn().mockResolvedValue(undefined);
    Object.defineProperty(navigator, 'clipboard', {
      configurable: true,
      value: { writeText },
    });
  });

  afterEach(() => {
    vi.useRealTimers();
    Object.defineProperty(navigator, 'clipboard', {
      configurable: true,
      value: originalClipboard,
    });
  });

  it('supports default single-item mode with 1500ms reset delay', async () => {
    const { result } = renderHook(() => useCopyFeedback());

    expect(result.current.copiedKey).toBeNull();
    expect(result.current.isCopied()).toBe(false);

    let ok = false;
    await act(async () => {
      ok = await result.current.copy('hello world');
    });

    expect(ok).toBe(true);
    expect(writeText).toHaveBeenCalledWith('hello world');
    expect(result.current.copiedKey).not.toBeNull();
    expect(result.current.isCopied()).toBe(true);
    expect(result.current.isCopied('other')).toBe(false);

    act(() => {
      vi.advanceTimersByTime(1499);
    });
    expect(result.current.isCopied()).toBe(true);

    act(() => {
      vi.advanceTimersByTime(1);
    });
    expect(result.current.isCopied()).toBe(false);
    expect(result.current.copiedKey).toBeNull();
  });

  it('respects custom reset delay', async () => {
    const { result } = renderHook(() => useCopyFeedback(1800));

    await act(async () => {
      await result.current.copy('const x = 1;');
    });

    expect(result.current.isCopied()).toBe(true);

    act(() => {
      vi.advanceTimersByTime(1500);
    });
    expect(result.current.isCopied()).toBe(true);

    act(() => {
      vi.advanceTimersByTime(300);
    });
    expect(result.current.isCopied()).toBe(false);
  });

  it('supports keyed multi-item mode and switches active key', async () => {
    const { result } = renderHook(() => useCopyFeedback());

    await act(async () => {
      await result.current.copy('note 1', 'note-1');
    });

    expect(result.current.copiedKey).toBe('note-1');
    expect(result.current.isCopied('note-1')).toBe(true);
    expect(result.current.isCopied('note-2')).toBe(false);
    expect(result.current.isCopied()).toBe(false);

    await act(async () => {
      await result.current.copy('note 2', 'note-2');
    });

    expect(result.current.copiedKey).toBe('note-2');
    expect(result.current.isCopied('note-1')).toBe(false);
    expect(result.current.isCopied('note-2')).toBe(true);

    act(() => {
      vi.advanceTimersByTime(1500);
    });

    expect(result.current.copiedKey).toBeNull();
    expect(result.current.isCopied('note-2')).toBe(false);
  });

  it('cancels the previous reset timer on repeat clicks', async () => {
    const { result } = renderHook(() => useCopyFeedback(1500));

    await act(async () => {
      await result.current.copy('first', 'item-1');
    });
    expect(result.current.isCopied('item-1')).toBe(true);

    // Advance 1000ms, then click again before the first timer fires
    act(() => {
      vi.advanceTimersByTime(1000);
    });
    expect(result.current.isCopied('item-1')).toBe(true);

    await act(async () => {
      await result.current.copy('second', 'item-2');
    });
    expect(result.current.isCopied('item-2')).toBe(true);

    // Advance 600ms (past original 1500ms mark): should still be copied
    act(() => {
      vi.advanceTimersByTime(600);
    });
    expect(result.current.isCopied('item-2')).toBe(true);

    // Advance remaining 900ms: should now reset
    act(() => {
      vi.advanceTimersByTime(900);
    });
    expect(result.current.isCopied('item-2')).toBe(false);
    expect(result.current.copiedKey).toBeNull();
  });

  it('clears pending reset timer on unmount', async () => {
    const clearTimeoutSpy = vi.spyOn(window, 'clearTimeout');
    const { result, unmount } = renderHook(() => useCopyFeedback(1500));

    await act(async () => {
      await result.current.copy('cleanup test', 'k1');
    });
    expect(result.current.isCopied('k1')).toBe(true);
    expect(vi.getTimerCount()).toBe(1);

    unmount();

    expect(clearTimeoutSpy).toHaveBeenCalled();
    expect(vi.getTimerCount()).toBe(0);
    clearTimeoutSpy.mockRestore();
  });

  it('does not update state or schedule a timer if unmounted before clipboard resolves', async () => {
    let resolveWrite!: () => void;
    writeText.mockImplementationOnce(
      () =>
        new Promise<void>((resolve) => {
          resolveWrite = resolve;
        })
    );

    const { result, unmount } = renderHook(() => useCopyFeedback(1500));

    let copyPromise!: Promise<boolean>;
    act(() => {
      copyPromise = result.current.copy('slow copy', 'k1');
    });

    unmount();

    let ok = true;
    await act(async () => {
      resolveWrite();
      ok = await copyPromise;
    });

    expect(ok).toBe(false);
    expect(vi.getTimerCount()).toBe(0);
  });

  it('suppresses clipboard write rejections without switching to copied state', async () => {
    writeText.mockRejectedValueOnce(new Error('Permission denied'));
    const { result } = renderHook(() => useCopyFeedback());

    let ok = true;
    await act(async () => {
      ok = await result.current.copy('secret', 'k1');
    });

    expect(ok).toBe(false);
    expect(result.current.copiedKey).toBeNull();
    expect(result.current.isCopied('k1')).toBe(false);
    expect(vi.getTimerCount()).toBe(0);
  });

  it('handles missing navigator.clipboard cleanly without throwing', async () => {
    Object.defineProperty(navigator, 'clipboard', {
      configurable: true,
      value: undefined,
    });

    const { result } = renderHook(() => useCopyFeedback());

    let ok = true;
    await act(async () => {
      ok = await result.current.copy('no clipboard', 'k1');
    });

    expect(ok).toBe(false);
    expect(result.current.copiedKey).toBeNull();
    expect(result.current.isCopied('k1')).toBe(false);
    expect(vi.getTimerCount()).toBe(0);
  });
});
