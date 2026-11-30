import { describe, expect, it, vi } from 'vitest';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { GatewayClient } from '../api/client';
import type { GatewayEvent } from '../api/types';
import { reduceEventsToTimeline } from '../components/ChatConsole';
import { NewSessionModal } from '../components/NewSessionModal';
import { SettingsView } from '../components/settings/SettingsView';
import { StatusView } from '../components/StatusView';

describe('Code Review Regression Fixes', () => {
  it('separates consecutive user prompts across turn boundaries and preserves attachments', () => {
    const events: GatewayEvent[] = [
      {
        cursor: 1,
        seq: 1,
        session_id: 's1',
        type: 'user_message_chunk',
        ts: '2026-11-30T15:00:00Z',
        payload: {
          text: 'First prompt',
          attachments: [{ attachment_id: 'att_1', filename: 'spec.md' }],
        },
      },
      {
        cursor: 2,
        seq: 2,
        session_id: 's1',
        type: 'session_status',
        ts: '2026-11-30T15:00:01Z',
        payload: { status: 'error', reason: 'cancelled' },
      },
      {
        cursor: 3,
        seq: 3,
        session_id: 's1',
        type: 'user_message_chunk',
        ts: '2026-11-30T15:00:02Z',
        payload: { text: 'Second prompt' },
      },
    ];

    const timeline = reduceEventsToTimeline(events);
    expect(timeline).toHaveLength(2);
    expect(timeline[0].text).toBe('First prompt');
    expect(timeline[0].attachments?.[0].filename).toBe('spec.md');
    expect(timeline[1].text).toBe('Second prompt');
  });

  it('pretty-prints JSON artifacts to string without returning raw objects', async () => {
    const fetchMock = vi.spyOn(globalThis, 'fetch').mockResolvedValueOnce(
      new Response(JSON.stringify({ hello: 'world', count: 2 }), {
        status: 200,
        headers: { 'content-type': 'application/json; charset=utf-8' },
      })
    );
    const client = new GatewayClient('tok');
    const preview = await client.getArtifactPreview('sess-1', 'plan.json');
    expect(preview.kind).toBe('text');
    expect(typeof preview.content).toBe('string');
    expect(preview.content).toContain('"hello": "world"');
    fetchMock.mockRestore();
  });

  it('renders Host Vitals from status.host and AI Credits on StatusView', async () => {
    const client = new GatewayClient('tok');
    vi.spyOn(client, 'getUsage').mockResolvedValue({ status: 'SUCCESS', groups: [] });
    vi.spyOn(client, 'getCredits').mockResolvedValue({
      status: 'SUCCESS',
      remaining_credits: 4250,
      upgrade_uri: 'https://example.com/credits',
    });
    vi.spyOn(client, 'getObservatoryStatus').mockResolvedValue({
      host: {
        cpu_percent: 17,
        load_avg_1m: 0.42,
        ram_used_mb: 8192,
        ram_total_mb: 32768,
        disk_used_gb: 120,
        disk_total_gb: 500,
      },
      external_sessions: [],
      remote_control: { active: true, instance_name: 'aurora' },
    });
    vi.spyOn(client, 'getObservatoryLogs').mockResolvedValue({ source: 'cli', lines: [] });

    render(<StatusView client={client} hostname="aurora" agyVersion="1.5.15" />);

    await waitFor(() => expect(screen.getByText('17%')).toBeInTheDocument());
    expect(screen.getByText('4,250')).toBeInTheDocument();
    expect(screen.getByText('25%')).toBeInTheDocument();
  });

  it('renders parent_path Up button, shortcuts, and fallback selectors in NewSessionModal', async () => {
    const client = new GatewayClient('tok');
    vi.spyOn(client, 'listAgents').mockResolvedValue({ items: [] });
    vi.spyOn(client, 'listModels').mockResolvedValue({
      default_model_id: 'gemini-4-neon',
      items: [{ model_id: 'gemini-4-neon', display_name: 'Gemini 4 Neon' }],
    });
    vi.spyOn(client, 'listDirectories').mockResolvedValue({
      path: '/home/jason/projects',
      parent_path: '/home/jason',
      shortcuts: [{ name: 'Home', path: '/home/jason' }],
      items: [{ name: 'gravity-well', path: '/home/jason/projects/gravity-well', is_git_repo: true }],
    });

    render(
      <NewSessionModal
        client={client}
        defaultCwd="/home/jason/projects"
        defaultConfigOptions={[
          { id: 'model', name: 'Model', currentValue: 'gemini-4-neon', options: [] },
          { id: 'thought_level', name: 'Thought Level', currentValue: 'high', options: [] },
          { id: 'mode', name: 'Mode', currentValue: 'default', options: [] },
        ]}
        recentWorkspaces={[]}
        onClose={() => {}}
        onCreated={() => {}}
      />
    );

    await waitFor(() => expect(screen.getByDisplayValue('high')).toBeInTheDocument());
    expect(screen.getByDisplayValue('default')).toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: 'Browse host' }));
    await waitFor(() => expect(screen.getByRole('button', { name: /Up/i })).toBeInTheDocument());
    expect(screen.getByRole('button', { name: 'Home' })).toBeInTheDocument();
  });

  it('blocks non-http OAuth authorization URLs in SettingsView', async () => {
    const client = new GatewayClient('tok');
    const openSpy = vi.spyOn(window, 'open').mockImplementation(() => null);
    vi.spyOn(client, 'getSettings').mockResolvedValue({
      settings: { general: {} },
      gateway_prefs: {},
      allowlist: [],
    });
    vi.spyOn(client, 'getCliSettings').mockRejectedValue(new Error('skip'));
    vi.spyOn(client, 'listMcpServers').mockResolvedValue({
      items: [{ name: 'unsafe-mcp', type: 'http', server_url: 'https://mcp.example.com' }],
    });
    vi.spyOn(client, 'startMcpOAuth').mockResolvedValue({
      flow_id: 'f1',
      authorization_url: 'javascript:alert(1)',
    });

    render(
      <SettingsView
        client={client}
        info={{
          gateway_version: '3.0.0',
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

    fireEvent.click(screen.getByRole('button', { name: 'MCP' }));
    await waitFor(() => expect(screen.getByText('unsafe-mcp')).toBeInTheDocument());
    fireEvent.click(screen.getByRole('button', { name: /OAuth Sign-In/i }));
    await waitFor(() =>
      expect(screen.getByText(/non-HTTP authorization URL/i)).toBeInTheDocument()
    );
    expect(openSpy).not.toHaveBeenCalled();
    openSpy.mockRestore();
  });
});
