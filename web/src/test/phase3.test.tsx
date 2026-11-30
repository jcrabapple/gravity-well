import { describe, expect, it, vi } from 'vitest';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { GatewayClient } from '../api/client';
import { QuickNotesDrawer, type QuickNote } from '../components/QuickNotesDrawer';
import { SettingsView } from '../components/settings/SettingsView';
import { VoiceModeOverlay } from '../components/VoiceModeOverlay';

describe('SettingsView Control Deck', () => {
  it('renders MCP redacted keys and revokes permission rules', async () => {
    const client = new GatewayClient('tok');
    vi.spyOn(client, 'getSettings').mockResolvedValue({
      settings: { general: { previewFeatures: true, enablePromptCompletion: false } },
      gateway_prefs: { model: 'gemini-4-neon', thought_level: 'high' },
      allowlist: ['general.previewFeatures'],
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
    vi.spyOn(client, 'listMcpServers').mockResolvedValue({
      items: [
        {
          name: 'open-knowledge',
          type: 'http',
          disabled: false,
          server_url: 'https://ok.local/mcp',
          env_keys: ['OK_API_KEY'],
        },
      ],
    });
    vi.spyOn(client, 'listPermissionRules').mockResolvedValue({
      items: [
        {
          rule_id: 'rule-1',
          workspace_root: '/home/jason/projects/gravity-well',
          tool_kind: 'execute',
          command_prefix: 'pytest',
        },
      ],
    });
    const revokeSpy = vi.spyOn(client, 'revokePermissionRule').mockResolvedValue({ revoked: true });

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
    await waitFor(() => expect(screen.getByText('open-knowledge')).toBeInTheDocument());
    expect(screen.getByText('OK_API_KEY=[REDACTED]')).toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: 'Permissions' }));
    await waitFor(() => expect(screen.getByText('pytest')).toBeInTheDocument());
    fireEvent.click(screen.getByRole('button', { name: 'Revoke' }));
    await waitFor(() => expect(revokeSpy).toHaveBeenCalledWith('rule-1'));
  });
});

describe('QuickNotesDrawer', () => {
  it('adds a note with reminder and launches Start Chat', () => {
    let notes: QuickNote[] = [];
    const onChange = vi.fn((next: QuickNote[]) => {
      notes = next;
    });
    const onStartChat = vi.fn();

    const { rerender } = render(
      <QuickNotesDrawer
        notes={notes}
        onChange={onChange}
        onStartChatFromNote={onStartChat}
        onClose={() => {}}
      />
    );

    fireEvent.change(screen.getByPlaceholderText(/Capture a quick thought/i), {
      target: { value: 'Check gateway logs' },
    });
    fireEvent.click(screen.getByRole('button', { name: '1h' }));
    fireEvent.click(screen.getByRole('button', { name: 'Save' }));

    expect(onChange).toHaveBeenCalledTimes(1);
    expect(notes[0].text).toBe('Check gateway logs');
    expect(notes[0].remindAt).not.toBeNull();

    rerender(
      <QuickNotesDrawer
        notes={notes}
        onChange={onChange}
        onStartChatFromNote={onStartChat}
        onClose={() => {}}
      />
    );
    fireEvent.click(screen.getByRole('button', { name: /Start Chat/i }));
    expect(onStartChat).toHaveBeenCalledWith(
      'Check gateway logs',
      expect.objectContaining({ text: 'Check gateway logs' })
    );
  });
});

describe('VoiceModeOverlay', () => {
  it('renders graceful fallback when Web Speech API is unavailable and closes cleanly', () => {
    const onClose = vi.fn();
    render(
      <VoiceModeOverlay
        sessionTitle="Test Chat"
        isAgentRunning={false}
        latestAgentText=""
        onSendVoicePrompt={async () => {}}
        onClose={onClose}
      />
    );
    expect(screen.getByText(/Web Speech API unavailable/i)).toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: 'Exit Voice Mode' }));
    expect(onClose).toHaveBeenCalledTimes(1);
  });
});
