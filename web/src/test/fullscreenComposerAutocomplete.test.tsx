import { describe, expect, it, vi } from 'vitest';
import { fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import type { GatewayClient } from '../api/client';
import type { GatewayEvent, SessionSnapshot } from '../api/types';
import { ChatConsole } from '../components/ChatConsole';

function renderChatConsole() {
  const submitPrompt = vi.fn().mockResolvedValue({});
  const searchFiles = vi.fn().mockResolvedValue({
    items: [
      { path: 'src/app.tsx', size_bytes: 512 },
      { path: 'src/components/ChatConsole.tsx', size_bytes: 4096 },
    ],
  });

  const client = {
    submitPrompt,
    searchFiles,
    listAgents: vi.fn().mockResolvedValue({ items: [] }),
    listModels: vi.fn().mockResolvedValue({ items: [] }),
    listPermissionRules: vi.fn().mockResolvedValue({ items: [] }),
    listWorkflows: vi.fn().mockResolvedValue({ items: [] }),
  } as unknown as GatewayClient;

  const session: SessionSnapshot = {
    session_id: 's-fullscreen-ac',
    title: 'Fullscreen Autocomplete',
    cwd: '/tmp/repo',
    status: 'idle',
    is_live: true,
    pinned: false,
    archived: false,
    sandbox: false,
    agent: 'planner',
    updated_at: new Date().toISOString(),
    usage: { used: 1000, size: 10000 },
    available_commands: [
      { name: 'diff', description: 'Show git diff' },
      { name: 'compact', description: 'Compact context' },
    ],
    pending_permissions: [],
    pending_questions: [],
    queued_followups: [],
    config_options: [],
  };

  const events: GatewayEvent[] = [];

  render(
    <ChatConsole
      client={client}
      session={session}
      events={events}
      streamState="live"
      latestCursor={0}
      onSessionUpdated={() => {}}
      onRefreshEvents={() => {}}
      onRenameSession={() => {}}
      onTogglePin={() => {}}
      onToggleArchive={() => {}}
    />
  );

  return { submitPrompt, searchFiles };
}

describe('Fullscreen composer autocomplete and draft preservation', () => {
  it('renders a single slash autocomplete listbox inside the fullscreen dialog with keyboard navigation and focus retention', async () => {
    const { submitPrompt } = renderChatConsole();

    fireEvent.click(screen.getByRole('button', { name: 'Expand fullscreen composer' }));

    const dialog = screen.getByRole('dialog');
    const fullscreenTextarea = within(dialog).getByPlaceholderText(
      /use @file or \/command/i
    ) as HTMLTextAreaElement;
    expect(fullscreenTextarea).toHaveAttribute('aria-autocomplete', 'list');
    expect(fullscreenTextarea).not.toHaveAttribute('aria-controls');

    fireEvent.change(fullscreenTextarea, { target: { value: '/', selectionStart: 1 } });

    const listbox = await within(dialog).findByRole('listbox', { name: 'Slash commands' });
    // Ensure only one listbox is mounted in the entire document (no duplicate IDs in inline composer)
    expect(document.querySelectorAll('[role="listbox"]')).toHaveLength(1);
    expect(fullscreenTextarea).toHaveAttribute('aria-controls', listbox.id);

    const options = within(listbox).getAllByRole('option');
    expect(options.length).toBeGreaterThan(1);
    expect(options[0]).toHaveAttribute('aria-selected', 'true');

    // ArrowDown highlights second option
    fireEvent.keyDown(fullscreenTextarea, { key: 'ArrowDown' });
    expect(options[1]).toHaveAttribute('aria-selected', 'true');

    // Enter selects the highlighted option without submitting or closing the dialog, and retains focus
    fireEvent.keyDown(fullscreenTextarea, { key: 'Enter' });
    expect(submitPrompt).not.toHaveBeenCalled();
    expect(screen.getByRole('dialog')).toBeInTheDocument();
    expect(within(dialog).queryByRole('listbox')).not.toBeInTheDocument();
    expect(fullscreenTextarea.value).toMatch(/^\/[a-z0-9_-]+ $/i);
    expect(document.activeElement).toBe(fullscreenTextarea);
  });

  it('renders @ mention autocomplete inside the fullscreen dialog and retains modal focus on selection', async () => {
    const { submitPrompt } = renderChatConsole();

    fireEvent.click(screen.getByRole('button', { name: 'Expand fullscreen composer' }));

    const dialog = screen.getByRole('dialog');
    const fullscreenTextarea = within(dialog).getByPlaceholderText(
      /use @file or \/command/i
    ) as HTMLTextAreaElement;

    fireEvent.change(fullscreenTextarea, { target: { value: 'Check @app', selectionStart: 10 } });

    const mentionListbox = await within(dialog).findByRole('listbox', { name: 'Mentions' });
    expect(document.querySelectorAll('[role="listbox"]')).toHaveLength(1);
    expect(fullscreenTextarea).toHaveAttribute('aria-controls', mentionListbox.id);

    const fileOption = await within(mentionListbox).findByRole('option', {
      name: /@src\/app\.tsx/i,
    });
    expect(fileOption).toHaveAttribute('aria-selected', 'true');

    fireEvent.keyDown(fullscreenTextarea, { key: 'Enter' });
    expect(submitPrompt).not.toHaveBeenCalled();
    expect(screen.getByRole('dialog')).toBeInTheDocument();
    expect(fullscreenTextarea.value).toBe('Check @src/app.tsx ');
    expect(document.activeElement).toBe(fullscreenTextarea);
  });

  it('closes only the autocomplete listbox on Escape while keeping the fullscreen dialog open', async () => {
    renderChatConsole();

    fireEvent.click(screen.getByRole('button', { name: 'Expand fullscreen composer' }));
    const dialog = screen.getByRole('dialog');
    const fullscreenTextarea = within(dialog).getByPlaceholderText(
      /use @file or \/command/i
    ) as HTMLTextAreaElement;

    fireEvent.change(fullscreenTextarea, { target: { value: '/', selectionStart: 1 } });
    await within(dialog).findByRole('listbox', { name: 'Slash commands' });

    // First Escape dismisses autocomplete without closing the modal
    fireEvent.keyDown(fullscreenTextarea, { key: 'Escape' });
    expect(within(dialog).queryByRole('listbox')).not.toBeInTheDocument();
    expect(screen.getByRole('dialog')).toBeInTheDocument();

    // Second Escape (no autocomplete open) closes the fullscreen modal
    fireEvent.keyDown(fullscreenTextarea, { key: 'Escape' });
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument();
  });

  it('inserts / cleanly for empty drafts and preserves existing text when clicking Insert slash command', async () => {
    renderChatConsole();

    fireEvent.click(screen.getByRole('button', { name: 'Expand fullscreen composer' }));
    const dialog = screen.getByRole('dialog');
    const fullscreenTextarea = within(dialog).getByPlaceholderText(
      /use @file or \/command/i
    ) as HTMLTextAreaElement;
    const insertSlashBtn = within(dialog).getByRole('button', { name: 'Insert slash command' });

    // Empty draft -> "/" with caret at index 1 and slash listbox open
    fireEvent.click(insertSlashBtn);
    expect(fullscreenTextarea.value).toBe('/');
    expect(fullscreenTextarea.selectionStart).toBe(1);
    expect(document.activeElement).toBe(fullscreenTextarea);
    await within(dialog).findByRole('listbox', { name: 'Slash commands' });

    // Non-empty draft "hello" -> "/ hello" (not "/hello") with caret at index 1 and slash listbox open
    fireEvent.change(fullscreenTextarea, { target: { value: 'hello', selectionStart: 5 } });
    expect(within(dialog).queryByRole('listbox')).not.toBeInTheDocument();

    fireEvent.click(insertSlashBtn);
    expect(fullscreenTextarea.value).toBe('/ hello');
    expect(fullscreenTextarea.value).not.toBe('/hello');
    expect(fullscreenTextarea.selectionStart).toBe(1);
    expect(document.activeElement).toBe(fullscreenTextarea);

    const listbox = await within(dialog).findByRole('listbox', { name: 'Slash commands' });
    const firstOptionCmd = within(listbox).getAllByRole('option')[0].querySelector('span')?.textContent || '';
    expect(firstOptionCmd).toMatch(/^\/[a-z0-9_-]+$/i);

    // Selecting a slash command preserves "hello" after the inserted command and keeps focus in fullscreen textarea
    fireEvent.keyDown(fullscreenTextarea, { key: 'Enter' });
    expect(fullscreenTextarea.value).toBe(`${firstOptionCmd} hello`);
    expect(document.activeElement).toBe(fullscreenTextarea);
  });

  it('keeps inline composer autocomplete, Enter submit, and Shift+Enter newline unchanged when fullscreen is closed', async () => {
    const { submitPrompt } = renderChatConsole();

    const inlineTextarea = screen.getByPlaceholderText(
      /Message Antigravity/i
    ) as HTMLTextAreaElement;

    fireEvent.change(inlineTextarea, { target: { value: '/', selectionStart: 1 } });
    const listbox = await screen.findByRole('listbox', { name: 'Slash commands' });
    expect(inlineTextarea).toHaveAttribute('aria-controls', listbox.id);

    fireEvent.keyDown(inlineTextarea, { key: 'Enter' });
    expect(submitPrompt).not.toHaveBeenCalled();
    expect(document.activeElement).toBe(inlineTextarea);

    // Shift+Enter does not submit
    fireEvent.change(inlineTextarea, { target: { value: 'Line 1', selectionStart: 6 } });
    fireEvent.keyDown(inlineTextarea, { key: 'Enter', shiftKey: true });
    expect(submitPrompt).not.toHaveBeenCalled();

    // Plain Enter submits
    fireEvent.keyDown(inlineTextarea, { key: 'Enter' });
    await waitFor(() => expect(submitPrompt).toHaveBeenCalledTimes(1));
  });
});
