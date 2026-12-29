import { describe, expect, it, vi } from 'vitest';
import { fireEvent, render, screen } from '@testing-library/react';
import { useConfirmDialog, type ConfirmDialogOptions } from '../components/ConfirmDialog';

function HookHarness({ options }: { options: ConfirmDialogOptions }) {
  const { confirm, dialog } = useConfirmDialog();
  return (
    <div>
      <button type="button" onClick={() => confirm(options)}>
        Open Dialog
      </button>
      {dialog}
    </div>
  );
}

describe('useConfirmDialog', () => {
  it('renders null when closed and closes before invoking onConfirm on submit', () => {
    const onConfirm = vi.fn();
    render(
      <HookHarness
        options={{
          title: 'Delete Item',
          message: 'This action cannot be undone.',
          confirmLabel: 'Delete',
          destructive: true,
          onConfirm,
        }}
      />
    );

    expect(screen.queryByText('Delete Item')).toBeNull();

    fireEvent.click(screen.getByRole('button', { name: 'Open Dialog' }));
    expect(screen.getByText('Delete Item')).toBeInTheDocument();
    expect(screen.getByText('This action cannot be undone.')).toBeInTheDocument();

    const submitBtn = screen.getByRole('button', { name: 'Delete' });
    expect(submitBtn.className).toContain('bg-signal-crimson');

    fireEvent.click(submitBtn);
    expect(screen.queryByText('Delete Item')).toBeNull();
    expect(onConfirm).toHaveBeenCalledTimes(1);
    expect(onConfirm).toHaveBeenCalledWith(undefined);
  });

  it('closes without invoking onConfirm when Cancel button or close icon is clicked', () => {
    const onConfirm = vi.fn();
    render(
      <HookHarness
        options={{
          title: 'Remove Server',
          message: 'Remove MCP server?',
          confirmLabel: 'Remove',
          onConfirm,
        }}
      />
    );

    // Click text Cancel button
    fireEvent.click(screen.getByRole('button', { name: 'Open Dialog' }));
    expect(screen.getByText('Remove Server')).toBeInTheDocument();
    const cancelButtons = screen.getAllByRole('button', { name: 'Cancel' });
    expect(cancelButtons).toHaveLength(2);
    fireEvent.click(cancelButtons[1]);
    expect(screen.queryByText('Remove Server')).toBeNull();
    expect(onConfirm).not.toHaveBeenCalled();

    // Click close icon button
    fireEvent.click(screen.getByRole('button', { name: 'Open Dialog' }));
    expect(screen.getByText('Remove Server')).toBeInTheDocument();
    const iconCloseButton = screen.getAllByRole('button', { name: 'Cancel' })[0];
    fireEvent.click(iconCloseButton);
    expect(screen.queryByText('Remove Server')).toBeNull();
    expect(onConfirm).not.toHaveBeenCalled();
  });

  it('closes without invoking onConfirm when Escape is pressed', () => {
    const onConfirm = vi.fn();
    render(
      <HookHarness
        options={{
          title: 'Push Commits',
          message: 'Push branch to remote?',
          confirmLabel: 'Push',
          onConfirm,
        }}
      />
    );

    fireEvent.click(screen.getByRole('button', { name: 'Open Dialog' }));
    expect(screen.getByText('Push Commits')).toBeInTheDocument();

    fireEvent.keyDown(window, { key: 'Escape' });
    expect(screen.queryByText('Push Commits')).toBeNull();
    expect(onConfirm).not.toHaveBeenCalled();
  });

  it('forwards trimmed prompt input, validates non-empty input, and supports async onConfirm', async () => {
    let resolveAsync!: () => void;
    const onConfirm = vi.fn(
      () =>
        new Promise<void>((resolve) => {
          resolveAsync = resolve;
        })
    );

    render(
      <HookHarness
        options={{
          title: 'Rename Session',
          inputDefaultValue: 'Initial Title',
          inputPlaceholder: 'Session title',
          confirmLabel: 'Save',
          onConfirm,
        }}
      />
    );

    fireEvent.click(screen.getByRole('button', { name: 'Open Dialog' }));
    const input = screen.getByPlaceholderText('Session title') as HTMLInputElement;
    expect(input.value).toBe('Initial Title');

    const saveBtn = screen.getByRole('button', { name: 'Save' });
    expect(saveBtn.className).toContain('bg-signal-cyan');

    // Empty/whitespace input disables submit
    fireEvent.change(input, { target: { value: '   ' } });
    expect(saveBtn).toBeDisabled();

    // Valid input with surrounding whitespace submits trimmed value and closes immediately
    fireEvent.change(input, { target: { value: '  Renamed Session  ' } });
    expect(saveBtn).not.toBeDisabled();
    fireEvent.click(saveBtn);

    expect(screen.queryByText('Rename Session')).toBeNull();
    expect(onConfirm).toHaveBeenCalledTimes(1);
    expect(onConfirm).toHaveBeenCalledWith('Renamed Session');

    resolveAsync();
  });
});
