package us.snakepit.gravitywell.ui.sessions

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Shared state-machine and directory-loading delegate for the host folder picker sheet
 * across Session Browser, Actions, and Control Deck controllers.
 */
class HostFolderPickerController(
    private val supplementaryApi: SessionSupplementaryApi?,
    private val scope: CoroutineScope,
    private val readState: () -> FolderPickerState,
    private val updateState: ((FolderPickerState) -> FolderPickerState) -> Unit,
    private val onConfirm: (selectedPath: String, targetField: FolderPickerTarget) -> Unit,
) {
    fun open(
        target: FolderPickerTarget = FolderPickerTarget.PRIMARY_CWD,
        initialPath: String? = null,
    ) {
        val candidate = initialPath?.trim()?.ifEmpty { null }
        updateState { cur ->
            FolderPickerState(
                isOpen = true,
                targetField = target,
                currentPath = candidate.orEmpty(),
                showHidden = cur.showHidden,
                isLoading = true,
            )
        }
        loadDirectory(path = candidate, allowDefaultFallback = true)
    }

    fun dismiss() {
        updateState { it.copy(isOpen = false, error = null) }
    }

    fun navigate(path: String) {
        val clean = path.trim()
        if (clean.isEmpty()) return
        updateState { cur ->
            cur.copy(
                currentPath = clean,
                filterQuery = "",
                isLoading = true,
                error = null,
            )
        }
        loadDirectory(path = clean, allowDefaultFallback = false)
    }

    fun navigateUp() {
        val parent = readState().parentPath ?: return
        navigate(parent)
    }

    fun toggleShowHidden() {
        val nextShowHidden = !readState().showHidden
        val curPath = readState().currentPath.ifBlank { null }
        updateState { cur ->
            cur.copy(
                showHidden = nextShowHidden,
                isLoading = true,
                error = null,
            )
        }
        loadDirectory(path = curPath, allowDefaultFallback = false)
    }

    fun updateFilter(query: String) {
        updateState { cur -> cur.copy(filterQuery = query) }
    }

    fun confirm(selectedPath: String) {
        val clean = selectedPath.trim()
        if (clean.isEmpty()) return
        val target = readState().targetField
        onConfirm(clean, target)
    }

    private fun loadDirectory(
        path: String?,
        allowDefaultFallback: Boolean,
    ) {
        val supp = supplementaryApi
        if (supp == null) {
            updateState { cur ->
                cur.copy(
                    isLoading = false,
                    error = "Host folder browser is unavailable.",
                )
            }
            return
        }
        val showHidden = readState().showHidden
        scope.launch {
            try {
                val res = supp.listDirectories(path = path, showHidden = showHidden)
                updateState { cur ->
                    cur.copy(
                        currentPath = res.path,
                        parentPath = res.parentPath,
                        isCurrentGitRepo = res.isGitRepo,
                        shortcuts = res.shortcuts,
                        items = res.items,
                        isLoading = false,
                        error = null,
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                if (allowDefaultFallback && !path.isNullOrBlank()) {
                    try {
                        val fallbackRes = supp.listDirectories(path = null, showHidden = showHidden)
                        updateState { cur ->
                            cur.copy(
                                currentPath = fallbackRes.path,
                                parentPath = fallbackRes.parentPath,
                                isCurrentGitRepo = fallbackRes.isGitRepo,
                                shortcuts = fallbackRes.shortcuts,
                                items = fallbackRes.items,
                                isLoading = false,
                                error = null,
                            )
                        }
                        return@launch
                    } catch (ce2: CancellationException) {
                        throw ce2
                    } catch (_: Throwable) {
                        // Fall through to display original error
                    }
                }
                updateState { cur ->
                    cur.copy(
                        isLoading = false,
                        error = t.message ?: "Failed to load directories",
                    )
                }
            }
        }
    }
}
