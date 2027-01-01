import { useMemo, useState } from 'react';
import { ScrollableRegion } from './ScrollableRegion';

interface DiffViewProps {
  diffText: string;
  compact?: boolean;
  filename?: string;
}

interface WordSpan {
  text: string;
  changed: boolean;
}

/** Token-level LCS word diff (works on multi-word changes cleanly). */
function diffWordsLcs(oldLine: string, newLine: string): { oldSpans: WordSpan[]; newSpans: WordSpan[] } {
  const a = oldLine.split(/(\s+|[.,()[\]{}:;'"=<>+-/*])/g).filter(Boolean);
  const b = newLine.split(/(\s+|[.,()[\]{}:;'"=<>+-/*])/g).filter(Boolean);

  // Guard against pathological ultra-long lines
  if (a.length * b.length > 40_000) {
    return {
      oldSpans: [{ text: oldLine, changed: true }],
      newSpans: [{ text: newLine, changed: true }],
    };
  }

  const m = a.length;
  const n = b.length;
  const dp: Uint16Array[] = Array.from({ length: m + 1 }, () => new Uint16Array(n + 1));

  for (let i = m - 1; i >= 0; i--) {
    for (let j = n - 1; j >= 0; j--) {
      if (a[i] === b[j]) {
        dp[i][j] = dp[i + 1][j + 1] + 1;
      } else {
        dp[i][j] = dp[i + 1][j] >= dp[i][j + 1] ? dp[i + 1][j] : dp[i][j + 1];
      }
    }
  }

  const oldSpans: WordSpan[] = [];
  const newSpans: WordSpan[] = [];
  const pushSpan = (arr: WordSpan[], text: string, changed: boolean) => {
    const last = arr[arr.length - 1];
    if (last && last.changed === changed) {
      last.text += text;
    } else {
      arr.push({ text, changed });
    }
  };

  let i = 0;
  let j = 0;
  while (i < m && j < n) {
    if (a[i] === b[j]) {
      pushSpan(oldSpans, a[i], false);
      pushSpan(newSpans, b[j], false);
      i++;
      j++;
    } else if (dp[i + 1][j] >= dp[i][j + 1]) {
      pushSpan(oldSpans, a[i], true);
      i++;
    } else {
      pushSpan(newSpans, b[j], true);
      j++;
    }
  }
  while (i < m) {
    pushSpan(oldSpans, a[i], true);
    i++;
  }
  while (j < n) {
    pushSpan(newSpans, b[j], true);
    j++;
  }

  return { oldSpans, newSpans };
}

/** Synthesize a unified diff string from old/new text blocks (e.g. edit tool calls). */
export function synthesizeUnifiedDiff(oldText: string, newText: string, filename?: string): string {
  const oldLines = oldText.split('\n');
  const newLines = newText.split('\n');
  const header = filename
    ? [`--- a/${filename}`, `+++ b/${filename}`]
    : [];
  const hunkHeader = `@@ -1,${oldLines.length} +1,${newLines.length} @@`;
  return [
    ...header,
    hunkHeader,
    ...oldLines.map((l) => `-${l}`),
    ...newLines.map((l) => `+${l}`),
  ].join('\n');
}

/** Extract or synthesize a diff string from a tool call payload/input/output. */
export function extractToolDiff(
  payload?: Record<string, unknown>,
  rawInput?: unknown,
  rawOutput?: unknown
): string | undefined {
  const checkObj = (obj: unknown): string | undefined => {
    if (!obj) return undefined;
    if (typeof obj === 'string') {
      if (obj.includes('\n@@ ') || obj.startsWith('@@ ') || obj.startsWith('diff --git ')) {
        return obj;
      }
      return undefined;
    }
    if (Array.isArray(obj)) {
      const parts = obj.map((item) => checkObj(item)).filter(Boolean) as string[];
      return parts.length > 0 ? parts.join('\n') : undefined;
    }
    if (typeof obj === 'object') {
      const rec = obj as Record<string, unknown>;
      for (const key of ['unified', 'patch', 'diff']) {
        const val = rec[key];
        if (typeof val === 'string' && val.trim()) return val;
        if (val && typeof val === 'object') {
          const nested = checkObj(val);
          if (nested) return nested;
        }
      }
      const pairs: Array<[string, string]> = [
        ['old_string', 'new_string'],
        ['oldText', 'newText'],
        ['old_text', 'new_text'],
        ['before', 'after'],
        ['Target', 'Replacement'],
      ];
      const fname =
        typeof rec.path === 'string'
          ? rec.path
          : typeof rec.Path === 'string'
            ? rec.Path
            : typeof rec.file_path === 'string'
              ? rec.file_path
              : undefined;
      for (const [oldKey, newKey] of pairs) {
        if (typeof rec[oldKey] === 'string' && typeof rec[newKey] === 'string') {
          return synthesizeUnifiedDiff(String(rec[oldKey]), String(rec[newKey]), fname);
        }
      }
    }
    return undefined;
  };

  return (
    checkObj(payload?.diff) ||
    checkObj(payload?.content) ||
    checkObj(rawOutput) ||
    checkObj(rawInput)
  );
}

/** Count added and removed lines in a unified diff string. */
export function countDiffLines(diffText?: string | null): { additions: number; deletions: number } {
  if (!diffText) return { additions: 0, deletions: 0 };
  let additions = 0;
  let deletions = 0;
  for (const line of diffText.split('\n')) {
    if (line.startsWith('+') && !line.startsWith('+++')) additions++;
    else if (line.startsWith('-') && !line.startsWith('---')) deletions++;
  }
  return { additions, deletions };
}

interface RenderedDiffRow {
  key: number;
  kind: 'add' | 'del' | 'hunk' | 'meta' | 'ctx';
  prefix: string;
  text: string;
  oldLine?: number | null;
  newLine?: number | null;
  spans?: WordSpan[];
}

export function DiffView({ diffText, compact = false, filename }: DiffViewProps) {
  const [wordDiff, setWordDiff] = useState(true);

  const parsed = useMemo(() => {
    const lines = diffText.split('\n');
    const rows: RenderedDiffRow[] = [];
    let detectedFile = filename || '';
    let oldLineNo: number | null = null;
    let newLineNo: number | null = null;
    let additions = 0;
    let deletions = 0;

    let i = 0;
    while (i < lines.length) {
      const line = lines[i];
      if (line.startsWith('@@')) {
        const m = /@@\s*-(\d+)(?:,\d+)?\s+\+(\d+)(?:,\d+)?\s*@@/.exec(line);
        if (m) {
          oldLineNo = Number(m[1]);
          newLineNo = Number(m[2]);
        }
        rows.push({ key: i, kind: 'hunk', prefix: '', text: line });
        i++;
      } else if (line.startsWith('+++ ') || line.startsWith('--- ') || line.startsWith('diff ')) {
        if (!detectedFile && line.startsWith('+++ ')) {
          detectedFile = line.slice(4).replace(/^b\//, '').trim();
        }
        rows.push({ key: i, kind: 'meta', prefix: '', text: line });
        i++;
      } else if (line.startsWith('-') && !line.startsWith('---')) {
        // Collect consecutive '-' block followed by consecutive '+' block for paired LCS word diff
        const delLines: Array<{ idx: number; text: string; oldNo: number | null }> = [];
        while (i < lines.length && lines[i].startsWith('-') && !lines[i].startsWith('---')) {
          delLines.push({ idx: i, text: lines[i].slice(1), oldNo: oldLineNo });
          if (oldLineNo != null) oldLineNo++;
          deletions++;
          i++;
        }
        const addLines: Array<{ idx: number; text: string; newNo: number | null }> = [];
        while (i < lines.length && lines[i].startsWith('+') && !lines[i].startsWith('+++')) {
          addLines.push({ idx: i, text: lines[i].slice(1), newNo: newLineNo });
          if (newLineNo != null) newLineNo++;
          additions++;
          i++;
        }

        const pairCount = wordDiff ? Math.min(delLines.length, addLines.length) : 0;
        const pairedOldSpans: Array<WordSpan[] | undefined> = [];
        const pairedNewSpans: Array<WordSpan[] | undefined> = [];
        for (let p = 0; p < pairCount; p++) {
          const { oldSpans, newSpans } = diffWordsLcs(delLines[p].text, addLines[p].text);
          pairedOldSpans.push(oldSpans);
          pairedNewSpans.push(newSpans);
        }

        delLines.forEach((d, idx) => {
          rows.push({
            key: d.idx,
            kind: 'del',
            prefix: '-',
            text: d.text,
            oldLine: d.oldNo,
            newLine: null,
            spans: pairedOldSpans[idx],
          });
        });
        addLines.forEach((a, idx) => {
          rows.push({
            key: a.idx,
            kind: 'add',
            prefix: '+',
            text: a.text,
            oldLine: null,
            newLine: a.newNo,
            spans: pairedNewSpans[idx],
          });
        });
      } else if (line.startsWith('+') && !line.startsWith('+++')) {
        rows.push({
          key: i,
          kind: 'add',
          prefix: '+',
          text: line.slice(1),
          oldLine: null,
          newLine: newLineNo,
        });
        if (newLineNo != null) newLineNo++;
        additions++;
        i++;
      } else {
        rows.push({
          key: i,
          kind: 'ctx',
          prefix: line.startsWith(' ') ? ' ' : '',
          text: line.startsWith(' ') ? line.slice(1) : line,
          oldLine: oldLineNo,
          newLine: newLineNo,
        });
        if (oldLineNo != null) oldLineNo++;
        if (newLineNo != null) newLineNo++;
        i++;
      }
    }

    return { rows, detectedFile, additions, deletions };
  }, [diffText, filename, wordDiff]);

  return (
    <div className="rounded-[10px] bg-stratum-well border border-hairline overflow-hidden">
      <div className="flex items-center justify-between gap-2 px-3 py-1.5 bg-stratum-base border-b border-hairline text-[10.5px] font-mono text-ink-muted">
        <div className="flex items-center gap-2 min-w-0">
          <span className="truncate text-ink-secondary">{parsed.detectedFile || 'DIFF'}</span>
          {(parsed.additions > 0 || parsed.deletions > 0) && (
            <span className="shrink-0 tnum">
              <span className="text-signal-emerald">+{parsed.additions}</span>{' '}
              <span className="text-signal-crimson">-{parsed.deletions}</span>
            </span>
          )}
        </div>
        <button
          type="button"
          onClick={() => setWordDiff((v) => !v)}
          className="px-2 py-0.5 rounded bg-stratum-raised border border-hairline text-ink-secondary hover:text-ink-primary shrink-0"
        >
          {wordDiff ? 'Word diff' : 'Unified'}
        </button>
      </div>
      <ScrollableRegion
        label={parsed.detectedFile ? `Diff for ${parsed.detectedFile}` : 'Code diff'}
        className={`overflow-x-auto font-mono text-[12px] leading-[18px] ${compact ? 'max-h-64' : 'max-h-96'}`}
      >
        {parsed.rows.map((row) => {
          if (row.kind === 'hunk') {
            return (
              <div key={row.key} className="px-3 py-0.5 bg-diff-hunk-bg text-signal-cyan whitespace-pre">
                {row.text}
              </div>
            );
          }
          if (row.kind === 'meta') {
            return (
              <div key={row.key} className="px-3 py-0.5 text-ink-muted whitespace-pre">
                {row.text}
              </div>
            );
          }

          const gutter = (
            <span className="inline-flex select-none shrink-0 text-[10.5px] text-ink-muted tnum mr-2 border-r border-hairline pr-2">
              <span className="w-8 text-right pr-1">{row.oldLine ?? ''}</span>
              <span className="w-8 text-right">{row.newLine ?? ''}</span>
            </span>
          );

          if (row.kind === 'add') {
            return (
              <div key={row.key} className="px-2 py-0.5 bg-diff-add-bg text-diff-add-ink whitespace-pre flex">
                {gutter}
                <span className="select-none mr-1.5 opacity-80">+</span>
                <span>
                  {row.spans
                    ? row.spans.map((sp, idx) => (
                        <span key={idx} className={sp.changed ? 'bg-diff-add-word rounded-[2px]' : ''}>
                          {sp.text}
                        </span>
                      ))
                    : row.text}
                </span>
              </div>
            );
          }
          if (row.kind === 'del') {
            return (
              <div key={row.key} className="px-2 py-0.5 bg-diff-del-bg text-diff-del-ink whitespace-pre flex">
                {gutter}
                <span className="select-none mr-1.5 opacity-80">-</span>
                <span>
                  {row.spans
                    ? row.spans.map((sp, idx) => (
                        <span key={idx} className={sp.changed ? 'bg-diff-del-word rounded-[2px]' : ''}>
                          {sp.text}
                        </span>
                      ))
                    : row.text}
                </span>
              </div>
            );
          }
          return (
            <div key={row.key} className="px-2 py-0.5 text-ink-secondary whitespace-pre flex">
              {gutter}
              <span className="select-none mr-1.5 opacity-40">{row.prefix || ' '}</span>
              <span>{row.text}</span>
            </div>
          );
        })}
      </ScrollableRegion>
    </div>
  );
}
