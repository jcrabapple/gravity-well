import { useEffect, useMemo, useState } from 'react';
import { FormField } from './ui/FormField';
import { TextInput } from './ui/FormControls';
import {
  Check,
  ChevronLeft,
  Eye,
  EyeOff,
  Folder,
  FolderGit2,
  Loader2,
  Search,
  X,
} from 'lucide-react';
import type { GatewayClient } from '../api/client';
import type { DirectoryListResponse } from '../api/types';
import { pathBasename } from '../utils/format';
import { IconButton } from './IconButton';
import { AccessibleDialog } from './ui/AccessibleDialog';
import { ToggleButton } from './ui/StatefulButtons';

interface FolderPickerModalProps {
  client: GatewayClient;
  initialPath?: string;
  title?: string;
  onSelect: (path: string) => void;
  onClose: () => void;
}

export function FolderPickerModal({
  client,
  initialPath,
  title = 'Browse Host Directories',
  onSelect,
  onClose,
}: FolderPickerModalProps) {
  const [dirList, setDirList] = useState<DirectoryListResponse | null>(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [showHidden, setShowHidden] = useState(false);
  const [filter, setFilter] = useState('');

  const loadDir = async (targetPath?: string, hidden = showHidden) => {
    setLoading(true);
    setError(null);
    try {
      const res = await client.listDirectories(targetPath, hidden);
      setDirList(res);
      setFilter('');
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to browse directory');
      if (targetPath) {
        try {
          const fallback = await client.listDirectories(undefined, hidden);
          setDirList(fallback);
        } catch {
          // keep error visible
        }
      }
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    void loadDir(initialPath || undefined, showHidden);
  }, []);

  const filteredItems = useMemo(() => {
    const items = dirList?.items || [];
    const q = filter.trim().toLowerCase();
    if (!q) return items;
    return items.filter((it) => it.name.toLowerCase().includes(q));
  }, [dirList, filter]);

  const parentPath = dirList?.parent_path ?? dirList?.parent ?? null;
  const currentPath = dirList?.path || initialPath || '';

  return (
    <AccessibleDialog
      onClose={onClose}
      variant="modal"
      backdropClassName="fixed inset-0 z-[70] flex items-center justify-center bg-black/75 p-4"
      panelClassName="w-full max-w-lg max-h-[82vh] flex flex-col rounded-2xl bg-stratum-base border border-hairline overflow-hidden"
    >
      {({ titleId }) => (
        <>
          <div className="px-4 py-3 border-b border-hairline flex items-center justify-between gap-2">
            <div className="min-w-0">
              <h3 id={titleId} className="text-sm font-semibold text-ink-primary truncate">
                {title}
              </h3>
            {currentPath && (
              <p className="text-[11px] font-mono text-ink-muted truncate">{currentPath}</p>
            )}
          </div>
          <div className="flex items-center gap-1.5 shrink-0">
            <ToggleButton
              pressed={showHidden}
              onClick={() => {
                const next = !showHidden;
                setShowHidden(next);
                void loadDir(currentPath || undefined, next);
              }}
              title={showHidden ? 'Hide dotfiles' : 'Show hidden dotfiles'}
              className="h-8 px-2.5 rounded-lg border text-[11px] font-mono inline-flex items-center gap-1"
              activeClassName="bg-signal-cyan-dim border-signal-cyan/40 text-signal-cyan"
              inactiveClassName="bg-stratum-well border-hairline text-ink-secondary"
            >
              {showHidden ? (
                <Eye className="w-3.5 h-3.5" aria-hidden="true" />
              ) : (
                <EyeOff className="w-3.5 h-3.5" aria-hidden="true" />
              )}
              Hidden
            </ToggleButton>
            <IconButton
              size="sm"
              onClick={onClose}
              label="Close folder picker"
              className="p-1.5 rounded-lg hover:bg-stratum-raised text-ink-muted hover:text-ink-primary"
            >
              <X className="w-4 h-4" />
            </IconButton>
          </div>
        </div>

        {/* Navigation + Filter */}
        <div className="px-4 py-2.5 border-b border-hairline space-y-2 bg-chassis-void">
          <div className="flex items-center gap-2">
            {parentPath && (
              <button
                type="button"
                onClick={() => void loadDir(parentPath, showHidden)}
                className="h-8 px-2.5 rounded-lg bg-stratum-base border border-hairline text-xs font-mono text-ink-secondary hover:text-ink-primary inline-flex items-center gap-1 shrink-0"
              >
                <ChevronLeft className="w-3.5 h-3.5" /> Up
              </button>
            )}
            <div className="relative flex-1">
              <Search className="w-3.5 h-3.5 text-ink-muted absolute left-2.5 top-1/2 -translate-y-1/2" />
              <FormField label="Filter subfolders" hideLabel>
                {(field) => (
                  <TextInput
                    {...field}
                    type="text"
                    value={filter}
                    onChange={(e) => setFilter(e.target.value)}
                    placeholder="Filter subfolders…"
                    className="w-full h-8 rounded-lg pl-8 pr-7 text-xs"
                  />
                )}
              </FormField>
              {filter && (
                <IconButton
                  size="compact"
                  onClick={() => setFilter('')}
                  label="Clear folder filter"
                  className="absolute right-1 top-1/2 -translate-y-1/2 rounded-full text-ink-muted hover:text-ink-primary"
                >
                  <X className="w-3 h-3" />
                </IconButton>
              )}
            </div>
          </div>

          {dirList?.shortcuts && dirList.shortcuts.length > 0 && (
            <div className="flex flex-wrap gap-1.5">
              {dirList.shortcuts.map((sc) => (
                <button
                  key={sc.path}
                  type="button"
                  onClick={() => void loadDir(sc.path, showHidden)}
                  className="px-2 py-0.5 rounded-md bg-stratum-base border border-hairline text-[10.5px] font-mono text-ink-secondary hover:text-ink-primary"
                >
                  {sc.name}
                </button>
              ))}
            </div>
          )}
        </div>

        {error && (
          <div className="px-4 py-2 bg-signal-crimson-dim border-b border-signal-crimson/30 text-[11px] text-signal-crimson">
            {error}
          </div>
        )}

        {/* Folder list */}
        <div className="flex-1 overflow-y-auto p-2 space-y-1">
          {loading ? (
            <div className="py-8 flex items-center justify-center gap-2 text-xs text-ink-muted">
              <Loader2 className="w-4 h-4 animate-spin text-signal-cyan" /> Loading directories…
            </div>
          ) : filteredItems.length === 0 ? (
            <div className="py-8 text-center text-xs text-ink-muted">
              {filter ? 'No matching subfolders.' : 'No subdirectories here.'}
            </div>
          ) : (
            filteredItems.map((entry) => {
              const isGit = entry.is_git_repo ?? entry.is_git;
              return (
                <div
                  key={entry.path}
                  className="flex items-center justify-between gap-2 px-2.5 py-2 rounded-lg hover:bg-stratum-raised"
                >
                  <button
                    type="button"
                    onClick={() => void loadDir(entry.path, showHidden)}
                    className="flex-1 min-w-0 flex items-center gap-2 text-left text-xs text-ink-primary"
                  >
                    {isGit ? (
                      <FolderGit2 className="w-4 h-4 text-signal-cyan shrink-0" />
                    ) : (
                      <Folder className="w-4 h-4 text-ink-muted shrink-0" />
                    )}
                    <span className="truncate font-mono">{entry.name}</span>
                    {isGit && (
                      <span className="text-[9.5px] font-mono px-1.5 py-0.5 rounded bg-signal-cyan-dim text-signal-cyan shrink-0">
                        git
                      </span>
                    )}
                  </button>
                  <button
                    type="button"
                    onClick={() => {
                      onSelect(entry.path);
                      onClose();
                    }}
                    className="px-2.5 py-1 rounded-md bg-stratum-well border border-hairline text-[11px] font-mono text-signal-cyan hover:bg-signal-cyan-dim shrink-0"
                  >
                    Select
                  </button>
                </div>
              );
            })
          )}
        </div>

        {/* Footer CTA: Select current folder */}
        <div className="px-4 py-3 border-t border-hairline flex items-center justify-between gap-2 bg-stratum-well">
          <button
            type="button"
            onClick={onClose}
            className="h-9 px-3 rounded-lg bg-stratum-raised text-xs text-ink-secondary hover:text-ink-primary"
          >
            Cancel
          </button>
          <button
            type="button"
            disabled={!currentPath}
            onClick={() => {
              if (!currentPath) return;
              onSelect(currentPath);
              onClose();
            }}
            className="h-9 px-4 rounded-lg bg-signal-cyan text-chassis-void text-xs font-semibold inline-flex items-center gap-1.5 disabled:opacity-50"
          >
            <Check className="w-3.5 h-3.5" /> Select &ldquo;{pathBasename(currentPath)}&rdquo;
          </button>
        </div>
        </>
      )}
    </AccessibleDialog>
  );
}
