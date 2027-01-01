import React from 'react';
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

import { GatewayClient } from '../api/client';
import type { GatewayEvent, SessionSnapshot } from '../api/types';
import { ScrollableRegion } from '../components/ScrollableRegion';
import { DiffView } from '../components/DiffView';
import { StatusView } from '../components/StatusView';
import { MarkdownMessage, _resetMermaidCacheForTest } from '../components/MarkdownMessage';
import { ChatConsole } from '../components/ChatConsole';
import { DockedApprovals } from '../components/DockedApprovals';
import { SessionToolsDrawer } from '../components/SessionToolsDrawer';
import { ActionRunDetailModal } from '../components/actions/ActionRunDetailModal';
import { SettingsView } from '../components/settings/SettingsView';

async function loadIndexCss(): Promise<string> {
  const fsMod = (await import(/* @vite-ignore */ 'node:' + 'fs')) as {
    existsSync(path: string): boolean;
    readFileSync(path: string, encoding: string): string;
  };
  const cssPath = fsMod.existsSync('src/index.css') ? 'src/index.css' : 'web/src/index.css';
  return fsMod.readFileSync(cssPath, 'utf8');
}

describe('ScrollableRegion primitive', () => {
  it('defaults to a focusable div with role="region", aria-label, tabIndex=0, and gw-scroll-region class', () => {
    const ref = React.createRef<HTMLDivElement>();
    render(
      <ScrollableRegion ref={ref} label="Gateway logs" className="overflow-x-auto max-h-80">
        <div>log line 1</div>
      </ScrollableRegion>
    );

    const region = screen.getByRole('region', { name: 'Gateway logs' });
    expect(region.tagName).toBe('DIV');
    expect(ref.current).toBe(region);
    expect(region).toHaveAttribute('tabindex', '0');
    expect(region).toHaveAttribute('aria-label', 'Gateway logs');
    expect(region.className).toContain('gw-scroll-region');
    expect(region.className).toContain('overflow-x-auto');
  });

  it('supports polymorphic as="pre", custom role="group", ref forwarding, and focusable={false}', () => {
    const preRef = React.createRef<HTMLPreElement>();
    const { rerender } = render(
      <ScrollableRegion as="pre" ref={preRef} role="group" label="TypeScript code block" className="p-3">
        <code>const answer = 42;</code>
      </ScrollableRegion>
    );

    const pre = screen.getByRole('group', { name: 'TypeScript code block' });
    expect(pre.tagName).toBe('PRE');
    expect(preRef.current).toBe(pre);
    expect(pre).toHaveAttribute('tabindex', '0');
    expect(pre.className).toContain('gw-scroll-region');

    rerender(
      <ScrollableRegion
        as="pre"
        ref={preRef}
        role="group"
        label="TypeScript code block"
        focusable={false}
        className="p-3"
      >
        <code>const answer = 42;</code>
      </ScrollableRegion>
    );

    const wrappedPre = screen.getByRole('group', { name: 'TypeScript code block' });
    expect(wrappedPre).not.toHaveAttribute('tabindex');
    expect(wrappedPre.className).not.toContain('gw-scroll-region');
  });

  it('supports dangerouslySetInnerHTML without children', () => {
    render(
      <ScrollableRegion
        role="group"
        label="Rendered equation"
        dangerouslySetInnerHTML={{ __html: '<span>E = mc^2</span>' }}
      />
    );

    const region = screen.getByRole('group', { name: 'Rendered equation' });
    expect(region).toHaveAttribute('tabindex', '0');
    expect(region.innerHTML).toContain('E = mc^2');
  });

  it('enforces required label prop at compile time', () => {
    // @ts-expect-error label is required on ScrollableRegion
    const invalidElement = <ScrollableRegion>content</ScrollableRegion>;
    expect(invalidElement).toBeTruthy();
  });

  it('defines inset :focus-visible outline and forced-colors rules for .gw-scroll-region in index.css', async () => {
    const css = await loadIndexCss();
    expect(css).toMatch(
      /\.gw-scroll-region:focus-visible\s*\{\s*outline:\s*2px solid var\(--color-signal-cyan\);\s*outline-offset:\s*-2px;\s*\}/
    );
    expect(css).toMatch(
      /@media\s*\(forced-colors:\s*active\)\s*\{\s*\.gw-scroll-region:focus-visible\s*\{\s*outline:\s*2px solid Highlight;\s*outline-offset:\s*-2px;\s*\}\s*\}/
    );
  });
});

describe('Migrated scrollable regions across views', () => {
  beforeEach(() => {
    _resetMermaidCacheForTest();
    mermaidInitMock.mockClear();
    mermaidRenderMock.mockClear();
  });

  it('DiffView exposes focusable region with filename-specific and fallback labels', () => {
    const { rerender } = render(
      <DiffView
        diffText={`--- a/src/app.ts\n+++ b/src/app.ts\n@@ -1,2 +1,2 @@\n-old\n+new`}
      />
    );

    const namedRegion = screen.getByRole('region', { name: 'Diff for src/app.ts' });
    expect(namedRegion).toHaveAttribute('tabindex', '0');
    expect(namedRegion.className).toContain('gw-scroll-region');

    rerender(<DiffView diffText={`@@ -1,1 +1,1 @@\n-old\n+new`} />);
    const fallbackRegion = screen.getByRole('region', { name: 'Code diff' });
    expect(fallbackRegion).toHaveAttribute('tabindex', '0');
    expect(fallbackRegion.className).toContain('gw-scroll-region');
  });

  it('StatusView exposes focusable regions for inline logs, expanded log modal, and CLI update output', async () => {
    const client = new GatewayClient('tok');
    vi.spyOn(client, 'getObservatoryStatus').mockResolvedValue({
      checked_at: '2026-12-28T00:00:00Z',
      host: { cpu_percent: 4, ram_used_mb: 256, ram_total_mb: 1024 },
      external_sessions: [],
    });
    vi.spyOn(client, 'getUsage').mockResolvedValue({ status: 'ok', groups: [] });
    vi.spyOn(client, 'getCredits').mockResolvedValue({ status: 'ok', remaining_credits: 50 });
    vi.spyOn(client, 'getObservatoryLogs').mockResolvedValue({
      source: 'cli',
      file: '/var/log/gateway.log',
      lines: ['INFO ready', 'WARN retrying'],
    });
    vi.spyOn(client, 'runAgyUpdate').mockResolvedValue({
      updated: true,
      version_before: '1.5.15',
      version_after: '1.6.0',
      output: 'Updated agy to 1.6.0',
    });

    render(<StatusView client={client} hostname="aurora" agyVersion="1.5.15" />);

    const inlineLogs = await screen.findByRole('region', { name: 'Gateway logs' });
    expect(inlineLogs).toHaveAttribute('tabindex', '0');
    expect(inlineLogs.className).toContain('gw-scroll-region');

    fireEvent.click(screen.getByRole('button', { name: 'Expand log viewer' }));
    const expandedLogs = await screen.findByRole('region', { name: 'Expanded gateway logs' });
    expect(expandedLogs).toHaveAttribute('tabindex', '0');
    expect(expandedLogs.className).toContain('gw-scroll-region');
    fireEvent.click(screen.getByRole('button', { name: 'Close expanded log viewer' }));

    fireEvent.click(screen.getByRole('button', { name: /Update agy/i }));
    fireEvent.click(await screen.findByRole('button', { name: 'Run Update' }));
    const updateOutput = await screen.findByRole('region', { name: 'CLI update output' });
    expect(updateOutput.tagName).toBe('PRE');
    expect(updateOutput).toHaveAttribute('tabindex', '0');
    expect(updateOutput.className).toContain('gw-scroll-region');
  });

  it('MarkdownMessage makes code blocks, Mermaid, KaTeX blocks, tables, and rehype-katex display math focusable', async () => {
    const md = [
      '```mermaid',
      'flowchart TD',
      '  accTitle: Request Pipeline',
      '  A --> B',
      '```',
      '',
      '```ts',
      'const longLine = "a".repeat(200);',
      '```',
      '',
      '```latex',
      'E = mc^2',
      '```',
      '',
      '$$',
      '\\sum_{i=1}^{n} x_i',
      '$$',
      '',
      '| Key | Value |',
      '| --- | --- |',
      '| A | 1 |',
    ].join('\n');

    const { container } = render(<MarkdownMessage content={md} />);

    // Rendered Mermaid SVG container preserves role="img" and gains tabIndex=0
    const mermaidImg = await screen.findByRole('img', { name: 'Request Pipeline' });
    expect(mermaidImg).toHaveAttribute('tabindex', '0');
    expect(mermaidImg.className).toContain('gw-scroll-region');

    // Code block toggles tabIndex when Wrap is toggled
    const codeBlock = screen.getByRole('group', { name: 'ts code block' });
    expect(codeBlock.tagName).toBe('PRE');
    expect(codeBlock).toHaveAttribute('tabindex', '0');
    expect(codeBlock.className).toContain('gw-scroll-region');

    const wrapBtn = screen.getByRole('button', { name: 'Wrap' });
    fireEvent.click(wrapBtn);
    expect(codeBlock).not.toHaveAttribute('tabindex');
    expect(codeBlock.className).not.toContain('gw-scroll-region');
    fireEvent.click(wrapBtn);
    expect(codeBlock).toHaveAttribute('tabindex', '0');

    // Rendered KaTeX fenced block + rehype-katex .katex-display
    const mathGroups = screen.getAllByRole('group', { name: 'Math equation' });
    expect(mathGroups).toHaveLength(2);
    for (const group of mathGroups) {
      expect(group).toHaveAttribute('tabindex', '0');
      expect(group.className).toContain('gw-scroll-region');
    }
    const rehypeKatexDisplay = container.querySelector('.katex-display.gw-scroll-region');
    expect(rehypeKatexDisplay).not.toBeNull();
    expect(rehypeKatexDisplay).toHaveAttribute('tabindex', '0');
    expect(rehypeKatexDisplay).toHaveAttribute('role', 'group');
    expect(rehypeKatexDisplay).toHaveAttribute('aria-label', 'Math equation');

    // Toggle Source on Mermaid & KaTeX fenced blocks
    const sourceBtns = screen.getAllByRole('button', { name: 'Source' });
    expect(sourceBtns).toHaveLength(2);
    fireEvent.click(sourceBtns[0]);
    fireEvent.click(sourceBtns[1]);

    const mermaidSource = screen.getByRole('group', { name: 'Mermaid diagram source' });
    expect(mermaidSource.tagName).toBe('PRE');
    expect(mermaidSource).toHaveAttribute('tabindex', '0');
    expect(mermaidSource.className).toContain('gw-scroll-region');

    const mathSource = screen.getByRole('group', { name: 'Math equation source' });
    expect(mathSource.tagName).toBe('PRE');
    expect(mathSource).toHaveAttribute('tabindex', '0');
    expect(mathSource.className).toContain('gw-scroll-region');

    // Table wrapper uses ScrollableRegion
    const tableRegion = screen.getByRole('region', { name: 'Table' });
    expect(tableRegion).toHaveAttribute('tabindex', '0');
    expect(tableRegion.className).toContain('gw-scroll-region');
  });

  it('ChatConsole exposes focusable tool call input and output pre blocks', () => {
    const client = {
      submitPrompt: vi.fn().mockResolvedValue({}),
      searchFiles: vi.fn().mockResolvedValue({ items: [] }),
      listAgents: vi.fn().mockResolvedValue({ items: [] }),
      listModels: vi.fn().mockResolvedValue({ items: [] }),
      listPermissionRules: vi.fn().mockResolvedValue({ items: [] }),
      listWorkflows: vi.fn().mockResolvedValue({ items: [] }),
    } as unknown as GatewayClient;

    const session: SessionSnapshot = {
      session_id: 's-tool',
      title: 'Tool Session',
      cwd: '/tmp/repo',
      status: 'idle',
      is_live: true,
      pinned: false,
      archived: false,
      sandbox: false,
      updated_at: new Date().toISOString(),
      usage: { used: 100, size: 1000 },
      available_commands: [],
      pending_permissions: [],
      pending_questions: [],
      queued_followups: [],
      config_options: [],
    };

    const events: GatewayEvent[] = [
      {
        cursor: 1,
        seq: 1,
        type: 'tool_call',
        session_id: 's-tool',
        ts: new Date().toISOString(),
        payload: {
          toolCallId: 'tc-1',
          title: 'run_tests',
          kind: 'execute',
          status: 'completed',
          rawInput: { cmd: 'npm test' },
          rawOutput: { passed: true, total: 42 },
        },
      },
    ];

    render(
      <ChatConsole
        client={client}
        session={session}
        events={events}
        streamState="live"
        latestCursor={1}
        onBack={() => {}}
        onSessionUpdated={() => {}}
        onRefreshEvents={() => {}}
        onRenameSession={async () => {}}
        onTogglePin={async () => {}}
        onToggleArchive={async () => {}}
        onForkSession={async () => {}}
        onCloseSession={async () => {}}
      />
    );

    const toolToggle = screen.getByRole('button', { name: /run_tests/i });
    fireEvent.click(toolToggle);

    const inputPre = screen.getByRole('group', { name: 'run_tests input' });
    const outputPre = screen.getByRole('group', { name: 'run_tests output' });
    expect(inputPre.tagName).toBe('PRE');
    expect(outputPre.tagName).toBe('PRE');
    expect(inputPre).toHaveAttribute('tabindex', '0');
    expect(outputPre).toHaveAttribute('tabindex', '0');
    expect(inputPre.className).toContain('gw-scroll-region');
    expect(outputPre.className).toContain('gw-scroll-region');
  });

  it('DockedApprovals exposes focusable region for pending approval payload', () => {
    render(
      <DockedApprovals
        permissions={[
          {
            request_id: 'perm-1',
            tool_call: {
              title: 'Run shell command',
              kind: 'execute',
              rawInput: { command: 'git status --porcelain' },
            },
            options: [],
          },
        ]}
        questions={[]}
        onResolvePermission={async () => {}}
        onResolveQuestion={async () => {}}
      />
    );

    const payload = screen.getByRole('region', { name: 'Approval payload for Run shell command' });
    expect(payload.tagName).toBe('PRE');
    expect(payload).toHaveAttribute('tabindex', '0');
    expect(payload.className).toContain('gw-scroll-region');
  });

  it('SessionToolsDrawer exposes focusable regions for artifact image and text previews', async () => {
    const origRevoke = URL.revokeObjectURL;
    if (!URL.revokeObjectURL) {
      URL.revokeObjectURL = vi.fn();
    }
    const toolsClient = {
      getGitChanges: vi.fn().mockResolvedValue({ is_git_repo: true, branch: 'main', files: [] }),
      searchWorkspaceCode: vi.fn().mockResolvedValue({ items: [], matches: [] }),
      listSubagents: vi.fn().mockResolvedValue({ items: [] }),
      listArtifacts: vi.fn().mockResolvedValue({
        items: [
          { path: 'screenshot.png', kind: 'image', size_bytes: 1024, modified_at: '2026-12-28T00:00:00Z' },
          { path: 'report.log', kind: 'text', size_bytes: 256, modified_at: '2026-12-28T00:00:00Z' },
        ],
      }),
      getArtifactPreview: vi.fn().mockImplementation(async (_sid: string, path: string) => {
        if (path === 'screenshot.png') {
          return { kind: 'image', content: 'data:image/png;base64,AAAA', redacted: false };
        }
        return { kind: 'text', content: 'line 1\nline 2', redacted: false };
      }),
    } as unknown as GatewayClient;

    render(
      <SessionToolsDrawer
        client={toolsClient}
        sessionId="sess-1"
        initialTab="artifacts"
        onClose={() => {}}
      />
    );

    const imageBtn = await screen.findByRole('button', { name: /screenshot\.png/i });
    fireEvent.click(imageBtn);
    const imageRegion = await screen.findByRole('region', {
      name: 'Artifact image preview: screenshot.png',
    });
    expect(imageRegion).toHaveAttribute('tabindex', '0');
    expect(imageRegion.className).toContain('gw-scroll-region');

    fireEvent.click(screen.getByRole('button', { name: 'Back to list' }));
    const textBtn = await screen.findByRole('button', { name: /report\.log/i });
    fireEvent.click(textBtn);
    const textRegion = await screen.findByRole('region', {
      name: 'Artifact content: report.log',
    });
    expect(textRegion.tagName).toBe('PRE');
    expect(textRegion).toHaveAttribute('tabindex', '0');
    expect(textRegion.className).toContain('gw-scroll-region');
    URL.revokeObjectURL = origRevoke;
  });

  it('ActionRunDetailModal exposes focusable region for pre-flight gate output', async () => {
    const client = new GatewayClient('tok');
    vi.spyOn(client, 'getActionRun').mockResolvedValue({
      run_id: 'run-2',
      job_id: 'job-1',
      job_name: 'Nightly Checks',
      trigger_source: 'manual',
      status: 'completed',
      attention_level: 'normal',
      attention_reason: null,
      session_id: null,
      model: null,
      thought_level: null,
      gate_exit_code: 0,
      gate_output_excerpt: 'gate check passed: 12 files verified',
      summary: 'All clear',
      changed_from_previous: false,
      has_diff: false,
      error_code: null,
      error_message: null,
      tokens_used: 120,
      tool_call_count: 1,
      duration_ms: 5000,
      is_starred: false,
      is_read: false,
      is_archived: false,
      snoozed_until: null,
      started_at: '2026-12-28T00:00:00Z',
      finished_at: '2026-12-28T00:00:05Z',
      report_markdown: '# Report',
    });

    render(
      <ActionRunDetailModal
        client={client}
        runId="run-2"
        onClose={() => {}}
        onUpdated={() => {}}
        onContinueInChat={() => {}}
      />
    );

    const gateOutput = await screen.findByRole('region', { name: 'Pre-flight gate output' });
    expect(gateOutput.tagName).toBe('PRE');
    expect(gateOutput).toHaveAttribute('tabindex', '0');
    expect(gateOutput.className).toContain('gw-scroll-region');
  });

  it('SettingsView exposes focusable region for plugin validation output', async () => {
    const client = new GatewayClient('tok');
    vi.spyOn(client, 'getSettings').mockResolvedValue({
      settings: { general: { previewFeatures: false, enablePromptCompletion: false } },
      gateway_prefs: {},
      allowlist: [],
    });
    vi.spyOn(client, 'getCliSettings').mockResolvedValue({
      settings: {
        agentMode: '',
        toolPermission: 'request-review',
        artifactReviewPolicy: 'asks-for-review',
        queuedMessages: 'queue',
        verbosity: 'medium',
        enableTerminalSandbox: false,
        allowNonWorkspaceAccess: false,
        useG1Credits: false,
        notifications: false,
        showTips: true,
        hideActiveItems: false,
      },
      allowlist: [],
    });
    vi.spyOn(client, 'listPlugins').mockResolvedValue({ items: [] });
    vi.spyOn(client, 'validatePlugin').mockResolvedValue({
      valid: true,
      errors: [],
      output: 'manifest.json: OK',
    });

    render(
      <SettingsView
        client={client}
        info={{
          gateway_version: '4.2.0',
          agy_version: '1.5.15',
          acp_protocol_version: 1,
          hostname: 'aurora',
          default_cwd: '/home/jason',
          capabilities: {},
          default_config_options: [],
        }}
        onDisconnect={() => {}}
      />
    );

    fireEvent.click(screen.getByRole('tab', { name: 'Plugins' }));
    const pathInput = await screen.findByLabelText(/Plugin path, URL, or marketplace name/i);
    fireEvent.change(pathInput, { target: { value: '/tmp/my-plugin' } });
    fireEvent.click(screen.getByRole('button', { name: /^Validate$/i }));

    await waitFor(() => {
      const validationOutput = screen.getByRole('region', { name: 'Plugin validation output' });
      expect(validationOutput.tagName).toBe('PRE');
      expect(validationOutput).toHaveAttribute('tabindex', '0');
      expect(validationOutput.className).toContain('gw-scroll-region');
    });
  });
});
