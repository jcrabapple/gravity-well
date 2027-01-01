import { createRef } from 'react';
import { describe, it, expect } from 'vitest';
import { render, screen } from '@testing-library/react';
import { ConfirmDialog } from '../components/ConfirmDialog';
import { OnboardingScreen } from '../components/OnboardingScreen';
import { DiffView } from '../components/DiffView';
import { SelectInput, TextAreaInput, TextInput } from '../components/ui/FormControls';
import { FormField } from '../components/ui/FormField';

import confirmDialogSrc from '../components/ConfirmDialog.tsx?raw';
import newSessionModalSrc from '../components/NewSessionModal.tsx?raw';
import onboardingScreenSrc from '../components/OnboardingScreen.tsx?raw';
import sessionsPanelSrc from '../components/SessionsPanel.tsx?raw';
import quickNotesDrawerSrc from '../components/QuickNotesDrawer.tsx?raw';
import chatConsoleSrc from '../components/ChatConsole.tsx?raw';
import diffViewSrc from '../components/DiffView.tsx?raw';
import statusViewSrc from '../components/StatusView.tsx?raw';

async function loadIndexCss(): Promise<string> {
  const fsMod = (await import(/* @vite-ignore */ 'node:' + 'fs')) as {
    existsSync(path: string): boolean;
    readFileSync(path: string, encoding: string): string;
  };
  const cssPath = fsMod.existsSync('src/index.css') ? 'src/index.css' : 'web/src/index.css';
  return fsMod.readFileSync(cssPath, 'utf8');
}

async function listComponentTsxFiles(): Promise<Array<{ relPath: string; content: string }>> {
  const fsMod = (await import(/* @vite-ignore */ 'node:' + 'fs')) as {
    existsSync(path: string): boolean;
    readdirSync(path: string, opts: { withFileTypes: true }): Array<{
      name: string;
      isDirectory(): boolean;
    }>;
    readFileSync(path: string, encoding: string): string;
  };
  const pathMod = (await import(/* @vite-ignore */ 'node:' + 'path')) as {
    join(...parts: string[]): string;
    relative(from: string, to: string): string;
  };
  const rootDir = fsMod.existsSync('src/components') ? 'src/components' : 'web/src/components';
  const results: Array<{ relPath: string; content: string }> = [];

  function walk(dir: string) {
    for (const entry of fsMod.readdirSync(dir, { withFileTypes: true })) {
      const fullPath = pathMod.join(dir, entry.name);
      if (entry.isDirectory()) {
        walk(fullPath);
      } else if (entry.name.endsWith('.tsx')) {
        results.push({
          relPath: pathMod.relative(rootDir, fullPath).replace(/\\/g, '/'),
          content: fsMod.readFileSync(fullPath, 'utf8'),
        });
      }
    }
  }

  walk(rootDir);
  return results;
}

function findBorderHairlineFormControls(src: string): Array<{ line: number; tag: string }> {
  const violations: Array<{ line: number; tag: string }> = [];
  const tagRegex = /<(input|select|textarea|TextInput|SelectInput|TextAreaInput)(?=[\s/>])/g;
  let match: RegExpExecArray | null;
  while ((match = tagRegex.exec(src)) !== null) {
    const tag = match[1];
    let i = match.index + match[0].length;
    let braceDepth = 0;
    let inStr: string | null = null;
    while (i < src.length) {
      const ch = src[i];
      if (inStr) {
        if (ch === '\\' && i + 1 < src.length) {
          i += 2;
          continue;
        }
        if (ch === inStr) {
          inStr = null;
        }
      } else if (ch === '"' || ch === "'" || ch === '`') {
        inStr = ch;
      } else if (ch === '{') {
        braceDepth += 1;
      } else if (ch === '}') {
        if (braceDepth > 0) braceDepth -= 1;
      } else if (ch === '>' && braceDepth === 0) {
        break;
      }
      i += 1;
    }
    const attrs = src.slice(match.index + match[0].length, i);
    if (/\bborder-hairline\b/.test(attrs)) {
      const line = src.slice(0, match.index).split('\n').length;
      violations.push({ line, tag });
    }
  }
  return violations;
}

function relativeLuminance(hex: string): number {
  const clean = hex.replace('#', '');
  const [r, g, b] = [0, 2, 4].map((offset) => {
    const channel = parseInt(clean.slice(offset, offset + 2), 16) / 255;
    return channel <= 0.03928 ? channel / 12.92 : ((channel + 0.055) / 1.055) ** 2.4;
  });
  return 0.2126 * r + 0.7152 * g + 0.0722 * b;
}

function contrastRatio(hexA: string, hexB: string): number {
  const l1 = relativeLuminance(hexA);
  const l2 = relativeLuminance(hexB);
  const lighter = Math.max(l1, l2);
  const darker = Math.min(l1, l2);
  return (lighter + 0.05) / (darker + 0.05);
}

function parseThemeBlock(css: string, selectorRegex: RegExp): Record<string, string> {
  const match = css.match(selectorRegex);
  expect(match, `Expected CSS block matching ${selectorRegex}`).not.toBeNull();
  const block = match![1];
  const tokens: Record<string, string> = {};
  for (const [, name, value] of block.matchAll(/(--color-[a-z-]+):\s*(#[0-9A-Fa-f]{6})\s*;/g)) {
    tokens[name] = value;
  }
  return tokens;
}

describe('Global :focus-visible and semantic contrast tokens', async () => {
  const indexCss = await loadIndexCss();
  const themes: Record<string, Record<string, string>> = {
    obsidian: parseThemeBlock(indexCss, /@theme\s*\{([\s\S]*?)\n\}/),
    'gravity-well': parseThemeBlock(indexCss, /:root\[data-theme="gravity-well"\]\s*\{([\s\S]*?)\n\}/),
    'antigravity-dark': parseThemeBlock(indexCss, /:root\[data-theme="antigravity-dark"\]\s*\{([\s\S]*?)\n\}/),
    'antigravity-light': parseThemeBlock(indexCss, /:root\[data-theme="antigravity-light"\]\s*\{([\s\S]*?)\n\}/),
  };

  it('defines global :focus-visible outline and forced-colors fallback in index.css', () => {
    expect(indexCss).toMatch(
      /:focus-visible\s*\{\s*outline:\s*2px solid var\(--color-signal-cyan\);\s*outline-offset:\s*2px;\s*\}/
    );
    expect(indexCss).toMatch(
      /@media\s*\(forced-colors:\s*active\)\s*\{\s*:focus-visible\s*\{\s*outline:\s*2px solid Highlight;/
    );
  });

  it.each(Object.entries(themes))(
    '%s theme --color-control-border reaches >= 3.0:1 against all stratum surfaces',
    (_themeName, tokens) => {
      const border = tokens['--color-control-border'];
      expect(border).toBeDefined();
      for (const surface of [
        '--color-stratum-well',
        '--color-stratum-base',
        '--color-stratum-raised',
        '--color-stratum-elevated',
      ]) {
        expect(contrastRatio(border, tokens[surface])).toBeGreaterThanOrEqual(3.0);
      }
    }
  );

  it.each(Object.entries(themes))(
    '%s theme --color-ink-muted reaches >= 4.5:1 against elevated and diff surfaces',
    (_themeName, tokens) => {
      const muted = tokens['--color-ink-muted'];
      expect(muted).toBeDefined();
      for (const surface of [
        '--color-stratum-well',
        '--color-stratum-base',
        '--color-stratum-raised',
        '--color-stratum-elevated',
        '--color-diff-add-bg',
        '--color-diff-del-bg',
      ]) {
        expect(contrastRatio(muted, tokens[surface])).toBeGreaterThanOrEqual(4.5);
      }
    }
  );

  it('antigravity-light --color-signal-amber reaches >= 4.5:1 against paired surfaces', () => {
    const tokens = themes['antigravity-light'];
    const amber = tokens['--color-signal-amber'];
    expect(amber.toUpperCase()).toBe('#8F4E00');
    for (const surface of [
      '--color-stratum-base',
      '--color-stratum-raised',
      '--color-stratum-elevated',
      '--color-signal-amber-dim',
      '--color-ink-inverse',
    ]) {
      expect(contrastRatio(amber, tokens[surface])).toBeGreaterThanOrEqual(4.5);
    }
  });

  it.each(Object.entries(themes))(
    '%s theme diff ink tokens reach >= 4.5:1 against both row (-bg) and word (-word) surfaces',
    (_themeName, tokens) => {
      const addInk = tokens['--color-diff-add-ink'];
      const delInk = tokens['--color-diff-del-ink'];
      expect(addInk).toBeDefined();
      expect(delInk).toBeDefined();

      expect(contrastRatio(addInk, tokens['--color-diff-add-bg'])).toBeGreaterThanOrEqual(4.5);
      expect(contrastRatio(addInk, tokens['--color-diff-add-word'])).toBeGreaterThanOrEqual(4.5);
      expect(contrastRatio(delInk, tokens['--color-diff-del-bg'])).toBeGreaterThanOrEqual(4.5);
      expect(contrastRatio(delInk, tokens['--color-diff-del-word'])).toBeGreaterThanOrEqual(4.5);
    }
  );

  it('uses updated high-contrast --color-diff-del-ink values in gravity-well and antigravity-light', () => {
    expect(themes['gravity-well']['--color-diff-del-ink'].toUpperCase()).toBe('#FCA5A5');
    expect(themes['antigravity-light']['--color-diff-del-ink'].toUpperCase()).toBe('#B31412');
  });

  it('ensures no form control in web/src/components/ uses border-hairline', async () => {
    const componentFiles = await listComponentTsxFiles();
    expect(componentFiles.length).toBeGreaterThan(0);

    const violations: string[] = [];
    for (const { relPath, content } of componentFiles) {
      for (const hit of findBorderHairlineFormControls(content)) {
        violations.push(`${relPath}:${hit.line} <${hit.tag}> uses border-hairline`);
      }
    }
    expect(violations).toEqual([]);
  });

  it('shared FormControls primitives default to border-control-border, forward refs/ARIA, and support error states', () => {
    const inputRef = createRef<HTMLInputElement>();
    const selectRef = createRef<HTMLSelectElement>();
    const textareaRef = createRef<HTMLTextAreaElement>();

    const { unmount } = render(
      <div>
        <FormField label="Agent Slug" required error="Invalid slug" hint="Lowercase only">
          {(field) => (
            <TextInput
              ref={inputRef}
              {...field}
              readOnly
              placeholder="agent-slug"
              className="w-full h-10"
            />
          )}
        </FormField>
        <FormField label="Transport">
          {(field) => (
            <SelectInput ref={selectRef} {...field} disabled className="w-full h-9">
              <option value="http">http</option>
            </SelectInput>
          )}
        </FormField>
        <FormField label="Instructions">
          {(field) => <TextAreaInput ref={textareaRef} {...field} rows={3} className="w-full p-2" />}
        </FormField>
      </div>
    );

    const inputEl = screen.getByLabelText(/Agent Slug/i);
    expect(inputRef.current).toBe(inputEl);
    expect(inputEl).toHaveAttribute('aria-invalid', 'true');
    expect(inputEl).toHaveAttribute('aria-required', 'true');
    expect(inputEl).toHaveAttribute('aria-describedby');
    expect(inputEl).toHaveAttribute('readonly');
    expect(inputEl.className).toContain('border-signal-crimson');
    expect(inputEl.className).not.toContain('border-control-border');
    expect(inputEl.className).not.toContain('focus:outline-none');

    const selectEl = screen.getByLabelText(/Transport/i);
    expect(selectRef.current).toBe(selectEl);
    expect(selectEl).toBeDisabled();
    expect(selectEl.className).toContain('border-control-border');
    expect(selectEl.className).not.toContain('appearance-none');
    expect(selectEl.className).not.toContain('focus:outline-none');

    const textareaEl = screen.getByLabelText(/Instructions/i);
    expect(textareaRef.current).toBe(textareaEl);
    expect(textareaEl.className).toContain('border-control-border');
    expect(textareaEl.className).not.toContain('focus:outline-none');

    unmount();
  });

  it('removes focus:outline-none from all six affected components and low-opacity line numbers', () => {
    const affectedFiles: Array<[string, string]> = [
      ['ConfirmDialog.tsx', confirmDialogSrc],
      ['NewSessionModal.tsx', newSessionModalSrc],
      ['OnboardingScreen.tsx', onboardingScreenSrc],
      ['SessionsPanel.tsx', sessionsPanelSrc],
      ['QuickNotesDrawer.tsx', quickNotesDrawerSrc],
      ['ChatConsole.tsx', chatConsoleSrc],
    ];
    for (const [name, content] of affectedFiles) {
      expect(content, `${name} should not contain focus:outline-none`).not.toContain(
        'focus:outline-none'
      );
      expect(content, `${name} should use border-control-border`).toContain(
        'border-control-border'
      );
    }

    expect(diffViewSrc).not.toContain('text-ink-muted/70');
    expect(statusViewSrc).not.toContain('text-ink-muted/60');
  });

  it('renders OnboardingScreen, ConfirmDialog, and DiffView with accessible focus and contrast classes', () => {
    const { unmount } = render(<OnboardingScreen onConnected={() => {}} />);
    const tokenInput = screen.getByLabelText(/Pairing code, link, or access token/i);
    expect(tokenInput.className).toContain('border-control-border');
    expect(tokenInput.className).not.toContain('focus:outline-none');
    unmount();

    const { unmount: unmountDialog } = render(
      <ConfirmDialog
        title="Rename Session"
        inputDefaultValue="My Session"
        inputPlaceholder="Enter name"
        onConfirm={() => {}}
        onCancel={() => {}}
      />
    );
    const dialogInput = screen.getByPlaceholderText('Enter name');
    expect(dialogInput.className).toContain('border-control-border');
    expect(dialogInput.className).not.toContain('focus:outline-none');
    unmountDialog();

    const { container } = render(
      <DiffView diffText={`@@ -1,2 +1,2 @@\n-old line\n+new line`} />
    );
    expect(container.innerHTML).toContain('text-ink-muted');
    expect(container.innerHTML).not.toContain('text-ink-muted/70');
  });
});
