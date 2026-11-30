import { describe, expect, it, vi } from 'vitest';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { GatewayClient } from '../api/client';
import { AgentStudioModal } from '../components/studio/AgentStudioModal';
import { BundlesView } from '../components/actions/BundlesView';

describe('AgentStudioModal', () => {
  it('applies starter template, drafts instructions with AI, and saves agent', async () => {
    const client = new GatewayClient('tok');
    vi.spyOn(client, 'listSkills').mockResolvedValue({ items: [{ slug: 'daily-briefing' }] });
    vi.spyOn(client, 'listRules').mockResolvedValue({ items: [{ slug: 'assistant-tone' }] });
    vi.spyOn(client, 'listMcpServers').mockResolvedValue({ items: [{ name: 'open-knowledge' }] });
    const genSpy = vi.spyOn(client, 'generateAgentDraft').mockResolvedValue({
      display_name: 'Security Auditor',
      slug: 'security-auditor',
      icon: 'shield',
      color: 'emerald',
      description: 'Audits diffs for vulnerabilities.',
      goal: 'Audit code',
      prompt: 'You are a security auditor.',
    });
    const upsertSpy = vi.spyOn(client, 'upsertAgent').mockResolvedValue({
      name: 'code-reviewer',
      display_name: 'Code Reviewer',
    });
    const onSaved = vi.fn();

    render(
      <AgentStudioModal
        client={client}
        defaultCwd="/home/jason/projects/gravity-well"
        onClose={() => {}}
        onSaved={onSaved}
      />
    );

    // 1-tap starter template updates preview
    fireEvent.click(screen.getByRole('button', { name: 'Code Reviewer' }));
    expect(screen.getByText('@code-reviewer')).toBeInTheDocument();

    // Advance to Step 2 and run AI drafting
    fireEvent.click(screen.getByRole('button', { name: /Next/i }));
    fireEvent.click(screen.getByRole('button', { name: /Draft instructions with AI/i }));
    await waitFor(() => expect(genSpy).toHaveBeenCalledTimes(1));

    // Jump to Step 4 and save
    fireEvent.click(screen.getByRole('button', { name: '4. Defaults' }));
    fireEvent.click(screen.getByRole('button', { name: 'Save Agent' }));
    await waitFor(() => expect(upsertSpy).toHaveBeenCalledTimes(1));
    expect(onSaved).toHaveBeenCalledTimes(1);
  });
});

describe('BundlesView', () => {
  it('renders bundles catalog and triggers install and plugin export', async () => {
    const client = new GatewayClient('tok');
    vi.spyOn(client, 'listBundles').mockResolvedValue({
      actions_enabled: true,
      items: [
        {
          id: 'personal-assistant',
          name: 'Personal Assistant',
          tagline: 'Daily companion',
          description: 'Briefings and memory.',
          category: 'assistant',
          icon: 'sparkles',
          color: 'violet',
          builtin: true,
          status: 'available',
          installed_count: 0,
          total_count: 3,
          applied_at: null,
          agents: [
            {
              slug: 'assistant',
              display_name: 'Personal Assistant',
              description: 'Helper',
              icon: 'sparkles',
              color: 'violet',
              installed: false,
            },
          ],
          skills: [{ slug: 'daily-briefing', description: 'Briefing', installed: false }],
          rules: [{ slug: 'assistant-tone', installed: false }],
          plugins: [],
          action_jobs: [],
        },
      ],
    });
    const applySpy = vi.spyOn(client, 'applyBundle').mockResolvedValue({ applied: ['agent/daily-assistant'] });
    const exportSpy = vi.spyOn(client, 'exportBundlePlugin').mockResolvedValue({
      exported: true,
      id: 'personal-assistant',
      plugin_path: '/home/jason/.agents/plugins/personal-assistant',
      files: ['plugin.json'],
    });

    render(<BundlesView client={client} defaultCwd="/home/jason" />);

    await waitFor(() => expect(screen.getByText('Personal Assistant')).toBeInTheDocument());

    fireEvent.click(screen.getByRole('button', { name: /Install Bundle/i }));
    await waitFor(() => expect(applySpy).toHaveBeenCalledWith('personal-assistant', expect.any(Object)));

    fireEvent.click(screen.getByRole('button', { name: /Export plugin/i }));
    await waitFor(() => expect(exportSpy).toHaveBeenCalledWith('personal-assistant'));
    await waitFor(() =>
      expect(screen.getByText(/Exported plugin to \/home\/jason\/\.agents\/plugins\/personal-assistant/)).toBeInTheDocument()
    );
  });
});
