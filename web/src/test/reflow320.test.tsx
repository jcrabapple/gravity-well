import { useState } from 'react';
import { describe, expect, it, vi } from 'vitest';
import { fireEvent, render, screen } from '@testing-library/react';
import type { GatewayClient } from '../api/client';
import type { InfoResponse } from '../api/types';
import { WrappingTabStrip, getTabId, getTabPanelId } from '../components/WrappingTabStrip';
import { SessionsPanel } from '../components/SessionsPanel';
import { ActionsView } from '../components/actions/ActionsView';
import { SettingsView } from '../components/settings/SettingsView';
import { SessionToolsDrawer } from '../components/SessionToolsDrawer';

function WrappingTabStripHarness() {
  const [active, setActive] = useState<'alpha' | 'beta' | 'gamma'>('alpha');
  return (
    <div>
      <WrappingTabStrip
        idPrefix="wrap-demo"
        ariaLabel="Demo wrapping tabs"
        activeId={active}
        onChange={setActive}
        items={[
          {
            id: 'alpha',
            label: 'Alpha',
            icon: <span data-testid="icon-alpha">*</span>,
            badge: <span data-testid="badge-alpha">3</span>,
          },
          { id: 'beta', label: 'Beta', disabled: true },
          { id: 'gamma', label: 'Gamma' },
        ]}
      />
      <div
        role="tabpanel"
        id={getTabPanelId('wrap-demo', active)}
        aria-labelledby={getTabId('wrap-demo', active)}
      >
        Content {active}
      </div>
    </div>
  );
}

describe('WrappingTabStrip primitive', () => {
  it('applies flex-wrap reflow classes, renders icons and badges, and supports WAI-ARIA tablist keyboard navigation', () => {
    render(<WrappingTabStripHarness />);

    const tablist = screen.getByRole('tablist', { name: 'Demo wrapping tabs' });
    expect(tablist.className).toContain('flex-wrap');
    expect(tablist.className).toContain('max-w-full');
    expect(tablist.className).not.toContain('overflow-x-auto');

    const alpha = screen.getByRole('tab', { name: /Alpha/i });
    const beta = screen.getByRole('tab', { name: 'Beta' });
    const gamma = screen.getByRole('tab', { name: 'Gamma' });

    expect(screen.getByTestId('icon-alpha')).toBeInTheDocument();
    expect(screen.getByTestId('badge-alpha')).toHaveTextContent('3');
    expect(alpha).toHaveAttribute('aria-selected', 'true');
    expect(alpha).toHaveAttribute('tabindex', '0');
    expect(beta).toBeDisabled();
    expect(gamma).toHaveAttribute('aria-selected', 'false');
    expect(gamma).toHaveAttribute('tabindex', '-1');

    const panel = screen.getByRole('tabpanel', { name: /Alpha/i });
    expect(panel).toHaveAttribute('id', alpha.getAttribute('aria-controls'));

    alpha.focus();
    fireEvent.keyDown(alpha, { key: 'ArrowRight' });
    expect(gamma).toHaveAttribute('aria-selected', 'true');
    expect(document.activeElement).toBe(gamma);

    fireEvent.keyDown(gamma, { key: 'Home' });
    expect(alpha).toHaveAttribute('aria-selected', 'true');
    expect(document.activeElement).toBe(alpha);
  });

  it('supports roleMode="group" with aria-pressed for filter toggle strips', () => {
    const onChange = vi.fn();
    render(
      <WrappingTabStrip
        roleMode="group"
        ariaLabel="Filter mode"
        activeId="live"
        onChange={onChange}
        items={[
          { id: 'all', label: 'all' },
          { id: 'live', label: 'live' },
          { id: 'archived', label: 'archived' },
        ]}
      />
    );

    const group = screen.getByRole('group', { name: 'Filter mode' });
    expect(group.className).toContain('flex-wrap');
    expect(screen.getByRole('button', { name: 'live' })).toHaveAttribute('aria-pressed', 'true');
    expect(screen.getByRole('button', { name: 'all' })).toHaveAttribute('aria-pressed', 'false');

    fireEvent.click(screen.getByRole('button', { name: 'archived' }));
    expect(onChange).toHaveBeenCalledWith('archived');
  });
});

describe('320px reflow regression checks across primary views', () => {
  it('SessionsPanel wraps its header controls and scope strip without clipping action buttons', () => {
    render(
      <SessionsPanel
        sessions={[]}
        loading={false}
        scope="all"
        searchQuery=""
        selectedCwd=""
        selectedSessionId={null}
        externalSessions={[]}
        onOpenQuickNotes={() => {}}
        onScopeChange={() => {}}
        onSearchChange={() => {}}
        onCwdChange={() => {}}
        onRefresh={() => {}}
        onSelectSession={() => {}}
        onNewSession={() => {}}
        onRenameSession={() => {}}
        onTogglePin={() => {}}
        onToggleArchive={() => {}}
        onCloseSession={() => {}}
      />
    );

    const scopeStrip = screen.getByRole('group', { name: 'Session scope' });
    expect(scopeStrip.className).toContain('flex-wrap');
    expect(scopeStrip.className).toContain('max-w-full');
    expect(scopeStrip.className).not.toContain('overflow-x-auto');

    const headerRow = scopeStrip.parentElement!;
    expect(headerRow.className).toContain('flex-wrap');

    expect(screen.getByRole('button', { name: 'Quick Notes & Reminders' })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Compact density' })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Refresh sessions' })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'New chat session' })).toBeInTheDocument();
  });

  it('ActionsView renders all five sub-tabs in a wrapping tab strip without horizontal scroll wrappers', async () => {
    const client = {
      getActionsSummary: vi.fn().mockResolvedValue({
        actions_enabled: true,
        unread_inbox: 1,
        enabled_jobs: 1,
        issues_count: 2,
        awaiting_approval: 0,
      }),
      listActionRuns: vi.fn().mockResolvedValue({ items: [] }),
      listActionJobs: vi.fn().mockResolvedValue({ items: [] }),
      listBundles: vi.fn().mockResolvedValue({ items: [] }),
      listAgents: vi.fn().mockResolvedValue({ items: [] }),
    } as unknown as GatewayClient;

    render(
      <ActionsView
        client={client}
        defaultCwd="/tmp"
        refreshSignal={0}
        onContinueInChat={() => {}}
        onStartChatWithAgent={() => {}}
      />
    );

    const tablist = screen.getByRole('tablist', { name: 'Actions sections' });
    expect(tablist.className).toContain('flex-wrap');
    expect(tablist.className).toContain('max-w-full');
    expect(tablist.className).not.toContain('overflow-x-auto');
    expect(tablist.parentElement?.className).not.toContain('overflow-x-auto');

    for (const label of ['Inbox', 'Jobs', 'Bundles', 'Studio', 'Issues']) {
      const tab = screen.getByRole('tab', { name: new RegExp(label, 'i') });
      expect(tab).toBeInTheDocument();
      expect(tab.className).not.toContain('shrink-0');
    }
  });

  it('SettingsView renders all six sub-tabs in a wrapping tab strip without horizontal scroll wrappers', async () => {
    const client = {
      getCliSettings: vi.fn().mockResolvedValue({ settings: {}, path: '/tmp/settings.json' }),
      getDefaultModel: vi.fn().mockResolvedValue({ model: 'gemini-2.5-pro' }),
      listModels: vi.fn().mockResolvedValue({ items: [] }),
      getGatewayHealth: vi.fn().mockResolvedValue({ ok: true }),
      listMcpServers: vi.fn().mockResolvedValue({ items: [] }),
      listPlugins: vi.fn().mockResolvedValue({ items: [] }),
      listSkills: vi.fn().mockResolvedValue({ items: [] }),
      listRules: vi.fn().mockResolvedValue({ items: [] }),
      listHooks: vi.fn().mockResolvedValue({ items: [] }),
      listProjects: vi.fn().mockResolvedValue({ items: [] }),
      getPermissions: vi.fn().mockResolvedValue({ rules: [] }),
    } as unknown as GatewayClient;

    const info: InfoResponse = {
      hostname: 'test-host',
      agy_version: '1.0.0',
      gateway_version: '1.0.0',
      acp_protocol_version: 1,
      default_cwd: '/tmp',
      capabilities: {},
      default_config_options: [],
    };

    render(<SettingsView client={client} info={info} onDisconnect={() => {}} />);

    const tablist = screen.getByRole('tablist', { name: 'Settings sections' });
    expect(tablist.className).toContain('flex-wrap');
    expect(tablist.className).toContain('max-w-full');
    expect(tablist.className).not.toContain('overflow-x-auto');
    expect(tablist.parentElement?.className).not.toContain('overflow-x-auto');

    for (const label of [
      'General',
      'MCP',
      'Plugins',
      'Skills & Rules',
      'Hooks & Projects',
      'Permissions',
    ]) {
      const tab = screen.getByRole('tab', { name: label });
      expect(tab).toBeInTheDocument();
      expect(tab.className).not.toContain('shrink-0');
    }
    expect(screen.getByRole('button', { name: 'Refresh settings' })).toBeInTheDocument();
  });

  it('SessionToolsDrawer renders all five tool tabs in a wrapping tab strip beside the close button', () => {
    const client = {
      getGitChanges: vi.fn().mockResolvedValue({ is_git_repo: true, branch: 'main', files: [] }),
      searchWorkspaceCode: vi.fn().mockResolvedValue({ items: [], matches: [] }),
      listSubagents: vi.fn().mockResolvedValue({ items: [] }),
      listArtifacts: vi.fn().mockResolvedValue({ items: [] }),
    } as unknown as GatewayClient;

    render(
      <SessionToolsDrawer
        client={client}
        sessionId="sess-reflow"
        initialTab="git"
        onClose={() => {}}
      />
    );

    const tablist = screen.getByRole('tablist', { name: 'Session tools' });
    expect(tablist.className).toContain('flex-wrap');
    expect(tablist.className).toContain('min-w-0');
    expect(tablist.className).not.toContain('overflow-x-auto');

    for (const label of ['Git', 'Search', '/btw', 'Subagents', 'Artifacts']) {
      const tab = screen.getByRole('tab', { name: label });
      expect(tab).toBeInTheDocument();
      expect(tab.className).not.toContain('shrink-0');
    }
    expect(screen.getByRole('button', { name: 'Close drawer' })).toBeInTheDocument();
  });
});
