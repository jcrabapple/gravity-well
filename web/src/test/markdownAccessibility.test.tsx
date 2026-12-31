import { beforeEach, describe, expect, it, vi } from 'vitest';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';

const { mermaidInitMock, mermaidRenderMock } = vi.hoisted(() => ({
  mermaidInitMock: vi.fn(),
  mermaidRenderMock: vi.fn(async (_id: string, code: string) => ({
    svg: `<svg data-testid="rendered-mermaid"><text>${code.split('\n')[0]}</text></svg>`,
  })),
}));

vi.mock('mermaid', () => ({
  default: {
    initialize: mermaidInitMock,
    render: mermaidRenderMock,
  },
}));

import {
  MarkdownMessage,
  _resetMermaidCacheForTest,
  getMermaidAccessibleLabel,
} from '../components/MarkdownMessage';

describe('MarkdownMessage accessibility', () => {
  beforeEach(() => {
    _resetMermaidCacheForTest();
    mermaidInitMock.mockClear();
    mermaidRenderMock.mockClear();
    mermaidRenderMock.mockImplementation(async (_id: string, code: string) => ({
      svg: `<svg data-testid="rendered-mermaid"><text>${code.split('\n')[0]}</text></svg>`,
    }));
  });

  describe('Mermaid accessible naming (WCAG SC 1.1.1)', () => {
    it('extracts labels from accTitle, SVG title, diagram type, and fallback', () => {
      expect(
        getMermaidAccessibleLabel('flowchart TD\n  accTitle: Request Pipeline\n  A --> B'),
      ).toBe('Request Pipeline');

      expect(
        getMermaidAccessibleLabel(
          'flowchart TD\n  A --> B',
          '<svg><title>Gateway &amp; Client</title></svg>',
        ),
      ).toBe('Gateway & Client');

      expect(
        getMermaidAccessibleLabel('---\ntitle: Ignored FM\n---\n%% comment\nsequenceDiagram\n  A->>B: Hi'),
      ).toBe('Mermaid sequence diagram');

      expect(getMermaidAccessibleLabel('erDiagram\n  USER ||--o{ ORDER : places')).toBe(
        'Mermaid entity relationship diagram',
      );

      expect(getMermaidAccessibleLabel('unknownCustomSyntax\n  A --> B')).toBe('Mermaid diagram');
    });

    it('renders Mermaid diagram container with role="img" and aria-label from accTitle', async () => {
      const md = '```mermaid\nflowchart TD\n  accTitle: Auth Flow\n  A[Start] --> B[Done]\n```';
      render(<MarkdownMessage content={md} />);

      const diagram = await screen.findByRole('img', { name: 'Auth Flow' });
      expect(diagram).toBeInTheDocument();
      expect(diagram.querySelector('[data-testid="rendered-mermaid"]')).not.toBeNull();
    });

    it('preserves existing SVG <title> text without duplicating labels', async () => {
      mermaidRenderMock.mockResolvedValueOnce({
        svg: '<svg data-testid="rendered-mermaid"><title>Existing SVG Title</title><g /></svg>',
      });

      render(<MarkdownMessage content={'```mermaid\nflowchart LR\n  A --> B\n```'} />);

      const diagram = await screen.findByRole('img', { name: 'Existing SVG Title' });
      expect(diagram).toBeInTheDocument();
      expect(diagram.querySelectorAll('title')).toHaveLength(1);
    });

    it('falls back to Mermaid diagram type and generic label when untitled', async () => {
      const { rerender } = render(
        <MarkdownMessage content={'```mermaid\nsequenceDiagram\n  A->>B: Hello\n```'} />,
      );
      expect(await screen.findByRole('img', { name: 'Mermaid sequence diagram' })).toBeInTheDocument();

      rerender(<MarkdownMessage content={'```mermaid\ncustomBlock\n  A --> B\n```'} />);
      expect(await screen.findByRole('img', { name: 'Mermaid diagram' })).toBeInTheDocument();
    });
  });

  describe('GFM table accessibility (WCAG SC 1.3.1)', () => {
    it('adds scope="col" to column headers and wraps tables in a keyboard-scrollable region', () => {
      const tableMd = [
        '| Name | Status | Latency |',
        '| --- | --- | --- |',
        '| Gateway | Healthy | 12ms |',
        '| Worker | Idle | 4ms |',
      ].join('\n');

      const { container } = render(<MarkdownMessage content={tableMd} />);

      const region = screen.getByRole('region', { name: 'Table' });
      expect(region).toHaveAttribute('tabindex', '0');
      expect(region.className).toContain('overflow-x-auto');

      const table = region.querySelector('table');
      expect(table).not.toBeNull();

      const headers = container.querySelectorAll('th');
      expect(headers).toHaveLength(3);
      for (const th of headers) {
        expect(th).toHaveAttribute('scope', 'col');
      }
    });
  });

  describe('Toggle buttons aria-pressed and decorative icons (WCAG SC 4.1.2)', () => {
    it('exposes aria-pressed, stable label, active styling, and aria-hidden icons across Mermaid, Code, and KaTeX blocks', async () => {
      const combinedMd = [
        '```mermaid',
        'flowchart TD',
        '  A --> B',
        '```',
        '',
        '```ts',
        'const x = 1;',
        '```',
        '',
        '```latex',
        'E = mc^2',
        '```',
      ].join('\n');

      const { container, rerender } = render(<MarkdownMessage content={combinedMd} />);

      await waitFor(() => {
        expect(screen.getByRole('img', { name: 'Mermaid flowchart diagram' })).toBeInTheDocument();
      });

      // Mermaid & KaTeX Source toggles
      const sourceButtons = screen.getAllByRole('button', { name: 'Source' });
      expect(sourceButtons).toHaveLength(2);
      for (const btn of sourceButtons) {
        expect(btn).toHaveAttribute('aria-pressed', 'false');
        expect(btn.className).not.toContain('text-signal-cyan');
        expect(btn.querySelector('svg')).toHaveAttribute('aria-hidden', 'true');

        fireEvent.click(btn);
        expect(btn).toHaveAttribute('aria-pressed', 'true');
        expect(btn.className).toContain('text-signal-cyan');
      }

      // CodeBlock Wrap toggle
      const wrapBtn = screen.getByRole('button', { name: 'Wrap' });
      expect(wrapBtn).toHaveAttribute('aria-pressed', 'false');
      expect(wrapBtn.querySelector('svg')).toHaveAttribute('aria-hidden', 'true');
      fireEvent.click(wrapBtn);
      expect(wrapBtn).toHaveAttribute('aria-pressed', 'true');
      expect(wrapBtn.className).toContain('text-signal-cyan');

      // State stays synchronized across parent re-renders
      rerender(<MarkdownMessage content={combinedMd} streaming={false} />);
      for (const btn of screen.getAllByRole('button', { name: 'Source' })) {
        expect(btn).toHaveAttribute('aria-pressed', 'true');
        expect(btn.className).toContain('text-signal-cyan');
      }
      expect(screen.getByRole('button', { name: 'Wrap' })).toHaveAttribute('aria-pressed', 'true');

      // Toggle back off
      for (const btn of screen.getAllByRole('button', { name: 'Source' })) {
        fireEvent.click(btn);
        expect(btn).toHaveAttribute('aria-pressed', 'false');
      }
      fireEvent.click(screen.getByRole('button', { name: 'Wrap' }));
      expect(screen.getByRole('button', { name: 'Wrap' })).toHaveAttribute('aria-pressed', 'false');

      // Decorative icons on Copy buttons are hidden from assistive technology
      const copyButtons = container.querySelectorAll('button');
      const copyBtns = Array.from(copyButtons).filter((b) => b.textContent?.trim() === 'Copy');
      expect(copyBtns).toHaveLength(3);
      for (const btn of copyBtns) {
        expect(btn.querySelector('svg')).toHaveAttribute('aria-hidden', 'true');
      }
    });
  });
});
