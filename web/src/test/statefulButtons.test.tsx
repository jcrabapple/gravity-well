import { createRef } from 'react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import type { GatewayClient } from '../api/client';
import type { GatewayEvent, SessionSnapshot } from '../api/types';
import { DisclosureButton, ToggleButton } from '../components/ui/StatefulButtons';
import { ActionJobEditorModal } from '../components/actions/ActionJobEditorModal';
import { QuickNotesDrawer } from '../components/QuickNotesDrawer';
import { FolderPickerModal } from '../components/FolderPickerModal';
import { ChatConsole } from '../components/ChatConsole';
import { VoiceModeOverlay } from '../components/VoiceModeOverlay';
import { DockedApprovals } from '../components/DockedApprovals';

describe('StatefulButtons primitives', () => {
  it('ToggleButton enforces pressed, defaults type="button", merges active/inactive classes, and forwards ref', () => {
    const ref = createRef<HTMLButtonElement>();
    const { rerender } = render(
      <ToggleButton
        ref={ref}
        pressed={false}
        className="base-cls"
        activeClassName="active-cls"
        inactiveClassName="inactive-cls"
      >
        Filter
      </ToggleButton>
    );

    const btn = screen.getByRole('button', { name: 'Filter' });
    expect(ref.current).toBe(btn);
    expect(btn).toHaveAttribute('type', 'button');
    expect(btn).toHaveAttribute('aria-pressed', 'false');
    expect(btn).toHaveClass('base-cls', 'inactive-cls');
    expect(btn).not.toHaveClass('active-cls');

    rerender(
      <ToggleButton
        ref={ref}
        pressed={true}
        className="base-cls"
        activeClassName="active-cls"
        inactiveClassName="inactive-cls"
      >
        Filter
      </ToggleButton>
    );

    expect(btn).toHaveAttribute('aria-pressed', 'true');
    expect(btn).toHaveClass('base-cls', 'active-cls');
    expect(btn).not.toHaveClass('inactive-cls');

    // Compile-time guard: omitting required `pressed` must fail `tsc --noEmit`
    const _typecheckGuard = () => (
      // @ts-expect-error pressed is required on ToggleButton
      <ToggleButton>Missing pressed</ToggleButton>
    );
    expect(typeof _typecheckGuard).toBe('function');
  });

  it('DisclosureButton enforces expanded, defaults type="button", emits aria-controls only when controlsId is defined, and forwards ref', () => {
    const ref = createRef<HTMLButtonElement>();
    const { rerender } = render(
      <DisclosureButton ref={ref} expanded={false}>
        More
      </DisclosureButton>
    );

    const btn = screen.getByRole('button', { name: 'More' });
    expect(ref.current).toBe(btn);
    expect(btn).toHaveAttribute('type', 'button');
    expect(btn).toHaveAttribute('aria-expanded', 'false');
    expect(btn).not.toHaveAttribute('aria-controls');

    rerender(
      <DisclosureButton ref={ref} expanded={true} controlsId="panel-1">
        More
      </DisclosureButton>
    );

    expect(btn).toHaveAttribute('aria-expanded', 'true');
    expect(btn).toHaveAttribute('aria-controls', 'panel-1');

    // Compile-time guard: omitting required `expanded` must fail `tsc --noEmit`
    const _typecheckGuard = () => (
      // @ts-expect-error expanded is required on DisclosureButton
      <DisclosureButton>Missing expanded</DisclosureButton>
    );
    expect(typeof _typecheckGuard).toBe('function');
  });
});

describe('Migrated components ARIA state compliance', () => {
  afterEach(() => {
    vi.restoreAllMocks();
  });

  it('ActionJobEditorModal exposes aria-pressed on trigger types, cron presets, and session modes', async () => {
    const client = {
      listModels: vi.fn().mockResolvedValue({
        default_model_id: 'gemini-2.5-pro',
        items: [],
      }),
      previewCron: vi.fn().mockResolvedValue({ next_runs: [] }),
    } as unknown as GatewayClient;

    render(
      <ActionJobEditorModal
        client={client}
        defaultCwd="/tmp/repo"
        agents={[]}
        onClose={() => {}}
        onSaved={() => {}}
      />
    );

    // Trigger types
    const cronTrigger = screen.getByRole('button', { name: 'cron' });
    const manualTrigger = screen.getByRole('button', { name: 'manual' });
    expect(cronTrigger).toHaveAttribute('aria-pressed', 'true');
    expect(manualTrigger).toHaveAttribute('aria-pressed', 'false');

    // Cron presets (visible when triggerType === 'cron')
    const dailyPreset = screen.getByRole('button', { name: 'Daily 7:00 AM' });
    const hourlyPreset = screen.getByRole('button', { name: 'Hourly' });
    expect(dailyPreset).toHaveAttribute('aria-pressed', 'true');
    expect(hourlyPreset).toHaveAttribute('aria-pressed', 'false');

    fireEvent.click(hourlyPreset);
    expect(hourlyPreset).toHaveAttribute('aria-pressed', 'true');
    expect(dailyPreset).toHaveAttribute('aria-pressed', 'false');

    // Switching trigger type updates aria-pressed
    fireEvent.click(manualTrigger);
    expect(manualTrigger).toHaveAttribute('aria-pressed', 'true');
    expect(cronTrigger).toHaveAttribute('aria-pressed', 'false');

    // Session modes
    const freshSession = screen.getByRole('button', { name: /Fresh Session/i });
    const persistentSession = screen.getByRole('button', { name: /Persistent Session/i });
    expect(freshSession).toHaveAttribute('aria-pressed', 'true');
    expect(persistentSession).toHaveAttribute('aria-pressed', 'false');

    fireEvent.click(persistentSession);
    expect(persistentSession).toHaveAttribute('aria-pressed', 'true');
    expect(freshSession).toHaveAttribute('aria-pressed', 'false');

    await waitFor(() => expect(client.listModels).toHaveBeenCalled());
  });

  it('QuickNotesDrawer exposes aria-pressed on reminder preset buttons', () => {
    render(
      <QuickNotesDrawer
        notes={[]}
        onChange={() => {}}
        onStartChatFromNote={() => {}}
        onClose={() => {}}
      />
    );

    const fourHours = screen.getByRole('button', { name: '4h' });
    const oneHour = screen.getByRole('button', { name: '1h' });
    expect(fourHours).toHaveAttribute('aria-pressed', 'true');
    expect(oneHour).toHaveAttribute('aria-pressed', 'false');

    fireEvent.click(oneHour);
    expect(oneHour).toHaveAttribute('aria-pressed', 'true');
    expect(fourHours).toHaveAttribute('aria-pressed', 'false');
  });

  it('FolderPickerModal exposes aria-pressed on Hidden toggle and hides decorative icon', async () => {
    const client = {
      listDirectories: vi.fn().mockResolvedValue({
        path: '/tmp/repo',
        parent: '/tmp',
        entries: [],
      }),
    } as unknown as GatewayClient;

    render(
      <FolderPickerModal
        client={client}
        initialPath="/tmp/repo"
        onSelect={() => {}}
        onClose={() => {}}
      />
    );

    const hiddenBtn = screen.getByRole('button', { name: 'Hidden' });
    expect(hiddenBtn).toHaveAttribute('aria-pressed', 'false');
    expect(hiddenBtn.querySelector('svg')).toHaveAttribute('aria-hidden', 'true');

    fireEvent.click(hiddenBtn);
    expect(hiddenBtn).toHaveAttribute('aria-pressed', 'true');
    expect(hiddenBtn.querySelector('svg')).toHaveAttribute('aria-hidden', 'true');

    await waitFor(() => expect(client.listDirectories).toHaveBeenCalledTimes(2));
  });

  it('ChatConsole exposes aria-pressed on Voice toggle and aria-current="true" on active turn outline item', async () => {
    const client = {
      submitPrompt: vi.fn().mockResolvedValue({}),
      searchFiles: vi.fn().mockResolvedValue({ items: [] }),
      listAgents: vi.fn().mockResolvedValue({ items: [] }),
      listModels: vi.fn().mockResolvedValue({ items: [] }),
      listPermissionRules: vi.fn().mockResolvedValue({ items: [] }),
      listWorkflows: vi.fn().mockResolvedValue({ items: [] }),
    } as unknown as GatewayClient;

    const session: SessionSnapshot = {
      session_id: 's-stateful',
      title: 'Stateful Buttons Chat',
      cwd: '/tmp/repo',
      status: 'idle',
      is_live: true,
      pinned: false,
      archived: false,
      sandbox: false,
      updated_at: new Date().toISOString(),
      pending_permissions: [],
      pending_questions: [],
      queued_followups: [],
      config_options: [],
    };

    const events: GatewayEvent[] = [
      {
        cursor: 1,
        seq: 1,
        type: 'user_message_chunk',
        session_id: 's-stateful',
        ts: '2027-01-02T10:00:00Z',
        payload: { text: 'First prompt turn' },
      },
      {
        cursor: 2,
        seq: 2,
        type: 'agent_message_chunk',
        session_id: 's-stateful',
        ts: '2027-01-02T10:00:05Z',
        payload: { text: 'First reply' },
      },
      {
        cursor: 3,
        seq: 3,
        type: 'user_message_chunk',
        session_id: 's-stateful',
        ts: '2027-01-02T10:01:00Z',
        payload: { text: 'Second prompt turn' },
      },
    ];

    render(
      <ChatConsole
        client={client}
        session={session}
        events={events}
        streamState="live"
        latestCursor={3}
        onSessionUpdated={() => {}}
        onRefreshEvents={() => {}}
        onRenameSession={() => {}}
        onTogglePin={() => {}}
        onToggleArchive={() => {}}
      />
    );

    // Voice toggle
    const voiceBtn = screen.getByRole('button', { name: 'Voice' });
    expect(voiceBtn).toHaveAttribute('aria-pressed', 'false');
    expect(voiceBtn.querySelector('svg')).toHaveAttribute('aria-hidden', 'true');

    fireEvent.click(voiceBtn);
    expect(voiceBtn).toHaveAttribute('aria-pressed', 'true');

    // Open turn outline modal via the floating stepper button
    const outlineTrigger = screen.getByRole('button', { name: 'Open turn outline' });
    fireEvent.click(outlineTrigger);

    const dialog = screen.getByRole('dialog');
    const turn1Btn = within(dialog).getByRole('button', { name: /#1.*First prompt turn/i });
    const turn2Btn = within(dialog).getByRole('button', { name: /#2.*Second prompt turn/i });

    // Exactly one turn is active (defaults to last turn #2)
    expect(turn2Btn).toHaveAttribute('aria-current', 'true');
    expect(turn1Btn).not.toHaveAttribute('aria-current');

    // Jump to turn 1 and reopen outline to verify aria-current moves
    fireEvent.click(turn1Btn);
    fireEvent.click(screen.getByRole('button', { name: 'Open turn outline' }));

    const reopenedDialog = screen.getByRole('dialog');
    const reopenedTurn1 = within(reopenedDialog).getByRole('button', { name: /#1.*First prompt turn/i });
    const reopenedTurn2 = within(reopenedDialog).getByRole('button', { name: /#2.*Second prompt turn/i });
    expect(reopenedTurn1).toHaveAttribute('aria-current', 'true');
    expect(reopenedTurn2).not.toHaveAttribute('aria-current');
  });

  it('VoiceModeOverlay exposes aria-expanded/aria-controls on Voice picker and aria-pressed on voice options', () => {
    const mockVoices = [
      { name: 'Samantha', lang: 'en-US', voiceURI: 'samantha-uri' },
      { name: 'Daniel', lang: 'en-GB', voiceURI: 'daniel-uri' },
    ] as SpeechSynthesisVoice[];

    const originalSpeechSynthesis = Object.getOwnPropertyDescriptor(window, 'speechSynthesis');
    const originalUtterance = (window as unknown as { SpeechSynthesisUtterance?: unknown })
      .SpeechSynthesisUtterance;

    Object.defineProperty(window, 'speechSynthesis', {
      configurable: true,
      writable: true,
      value: {
        getVoices: () => mockVoices,
        cancel: vi.fn(),
        speak: vi.fn(),
        addEventListener: vi.fn(),
        removeEventListener: vi.fn(),
      },
    });

    (window as unknown as { SpeechSynthesisUtterance: unknown }).SpeechSynthesisUtterance = class {
      text: string;
      rate = 1;
      voice: SpeechSynthesisVoice | null = null;
      onend: (() => void) | null = null;
      onerror: (() => void) | null = null;
      constructor(text: string) {
        this.text = text;
      }
    };

    try {
      const { unmount } = render(
        <VoiceModeOverlay
          sessionTitle="Voice Test"
          isAgentRunning={false}
          latestAgentText=""
          onSendVoicePrompt={async () => {}}
          onClose={() => {}}
        />
      );

      const voicePickerTrigger = screen.getByRole('button', { name: 'Voice' });
      expect(voicePickerTrigger).toHaveAttribute('aria-expanded', 'false');
      expect(voicePickerTrigger).not.toHaveAttribute('aria-controls');

      fireEvent.click(voicePickerTrigger);
      expect(voicePickerTrigger).toHaveAttribute('aria-expanded', 'true');
      const controlsId = voicePickerTrigger.getAttribute('aria-controls');
      expect(controlsId).toBeTruthy();
      const pickerPanel = document.getElementById(controlsId!);
      expect(pickerPanel).toBeInTheDocument();

      const defaultOption = within(pickerPanel!).getByRole('button', { name: 'System Default' });
      const samanthaOption = within(pickerPanel!).getByRole('button', { name: /Samantha/i });
      expect(defaultOption).toHaveAttribute('aria-pressed', 'true');
      expect(samanthaOption).toHaveAttribute('aria-pressed', 'false');

      // Select Samantha (closes picker), then reopen to verify pressed state persisted
      fireEvent.click(samanthaOption);
      expect(voicePickerTrigger).toHaveAttribute('aria-expanded', 'false');
      expect(voicePickerTrigger).not.toHaveAttribute('aria-controls');

      fireEvent.click(voicePickerTrigger);
      const reopenedPanel = document.getElementById(voicePickerTrigger.getAttribute('aria-controls')!);
      expect(within(reopenedPanel!).getByRole('button', { name: 'System Default' })).toHaveAttribute(
        'aria-pressed',
        'false'
      );
      expect(within(reopenedPanel!).getByRole('button', { name: /Samantha/i })).toHaveAttribute(
        'aria-pressed',
        'true'
      );

      unmount();
    } finally {
      if (originalSpeechSynthesis) {
        Object.defineProperty(window, 'speechSynthesis', originalSpeechSynthesis);
      } else {
        delete (window as unknown as { speechSynthesis?: unknown }).speechSynthesis;
      }
      if (originalUtterance !== undefined) {
        (window as unknown as { SpeechSynthesisUtterance?: unknown }).SpeechSynthesisUtterance =
          originalUtterance;
      } else {
        delete (window as unknown as { SpeechSynthesisUtterance?: unknown })
          .SpeechSynthesisUtterance;
      }
    }
  });

  it('DockedApprovals exposes aria-expanded, valid aria-controls, and decorative chevron on Details/Less button', () => {
    const longPayload = Array.from({ length: 12 }, (_, i) => `line ${i + 1}: payload content`).join('\n');

    render(
      <DockedApprovals
        permissions={[
          {
            request_id: 'perm-long-1',
            tool_call: {
              title: 'Run shell command',
              kind: 'bash',
              raw_input: longPayload,
            },
            options: [{ optionId: 'allow-1', kind: 'allow_once', name: 'Allow once' }],
          },
        ]}
        questions={[]}
        onResolvePermission={async () => {}}
        onResolveQuestion={async () => {}}
      />
    );

    const detailsBtn = screen.getByRole('button', { name: 'Details' });
    expect(detailsBtn).toHaveAttribute('aria-expanded', 'false');
    expect(detailsBtn.querySelector('svg')).toHaveAttribute('aria-hidden', 'true');

    const controlsId = detailsBtn.getAttribute('aria-controls');
    expect(controlsId).toBeTruthy();
    const payloadRegion = document.getElementById(controlsId!);
    expect(payloadRegion).toBeInTheDocument();
    expect(payloadRegion).toHaveTextContent('line 1: payload content');

    fireEvent.click(detailsBtn);
    const lessBtn = screen.getByRole('button', { name: 'Less' });
    expect(lessBtn).toHaveAttribute('aria-expanded', 'true');
    expect(lessBtn).toHaveAttribute('aria-controls', controlsId);
    expect(lessBtn.querySelector('svg')).toHaveAttribute('aria-hidden', 'true');
  });
});
