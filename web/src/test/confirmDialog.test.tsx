import { describe, expect, it, vi } from 'vitest';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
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
  it('renders null when closed and closes after onConfirm resolves on submit', async () => {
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
    await waitFor(() => {
      expect(screen.queryByText('Delete Item')).toBeNull();
    });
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

  it('forwards trimmed prompt input, stays open while pending, surfaces async errors for retry, and closes on resolve', async () => {
    let rejectFirst!: (err: Error) => void;
    let resolveSecond!: () => void;
    const onConfirm = vi
      .fn()
      .mockImplementationOnce(
        () =>
          new Promise<void>((_resolve, reject) => {
            rejectFirst = reject;
          })
      )
      .mockImplementationOnce(
        () =>
          new Promise<void>((resolve) => {
            resolveSecond = resolve;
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

    // Valid input submits trimmed value and stays open while pending
    fireEvent.change(input, { target: { value: '  Renamed Session  ' } });
    expect(saveBtn).not.toBeDisabled();
    fireEvent.click(saveBtn);

    expect(screen.getByText('Rename Session')).toBeInTheDocument();
    expect(saveBtn).toBeDisabled();
    expect(onConfirm).toHaveBeenCalledTimes(1);
    expect(onConfirm).toHaveBeenCalledWith('Renamed Session');

    // Escape is ignored while submitting
    fireEvent.keyDown(window, { key: 'Escape' });
    expect(screen.getByText('Rename Session')).toBeInTheDocument();

    // Rejection keeps dialog open and renders inline alert
    rejectFirst(new Error('Network down'));
    await waitFor(() => {
      expect(screen.getByRole('alert')).toHaveTextContent('Network down');
    });
    expect(saveBtn).not.toBeDisabled();

    // Retry resolves and closes dialog
    fireEvent.click(saveBtn);
    expect(onConfirm).toHaveBeenCalledTimes(2);
    resolveSecond();
    await waitFor(() => {
      expect(screen.queryByText('Rename Session')).toBeNull();
    });
  });
});
