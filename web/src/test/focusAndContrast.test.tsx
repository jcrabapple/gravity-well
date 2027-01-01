import { describe, it, expect } from 'vitest';
import { render, screen } from '@testing-library/react';
import { ConfirmDialog } from '../components/ConfirmDialog';
import { OnboardingScreen } from '../components/OnboardingScreen';
import { DiffView } from '../components/DiffView';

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
