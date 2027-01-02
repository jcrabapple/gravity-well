package us.snakepit.gravitywell.ui.sessions

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.MultipartBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import us.snakepit.gravitywell.net.SessionSnapshotDto
import us.snakepit.gravitywell.ui.deck.AgentsListResponseDto

class HostFolderPickerControllerTest {

    private lateinit var scope: CoroutineScope

    @Before
    fun setUp() {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }

    @After
    fun tearDown() {
        scope.cancel()
    }

    @Test
    fun `open loads initial path and preserves showHidden`() = runBlocking {
        val state = MutableStateFlow(FolderPickerState(showHidden = true))
        val calls = mutableListOf<Pair<String?, Boolean>>()
        val api = FakeSupplementaryApi { path, showHidden ->
            calls += path to showHidden
            DirectoryListResponseDto(
                path = "/home/jason/projects",
                parentPath = "/home/jason",
                isGitRepo = true,
                shortcuts = listOf(DirectoryShortcutDto("Home", "/home/jason")),
                items = listOf(
                    DirectoryEntryDto("gravity-well", "/home/jason/projects/gravity-well", isGitRepo = true),
                ),
            )
        }
        val controller = createController(api, state)

        controller.open(target = FolderPickerTarget.EXTRA_DIR, initialPath = "  /home/jason/projects  ")
        awaitCondition { !state.value.isLoading }

        assertEquals(listOf("/home/jason/projects" to true), calls)
        assertTrue(state.value.isOpen)
        assertEquals(FolderPickerTarget.EXTRA_DIR, state.value.targetField)
        assertEquals("/home/jason/projects", state.value.currentPath)
        assertEquals("/home/jason", state.value.parentPath)
        assertTrue(state.value.isCurrentGitRepo)
        assertTrue(state.value.showHidden)
        assertEquals(1, state.value.shortcuts.size)
        assertEquals(1, state.value.items.size)
        assertNull(state.value.error)
    }

    @Test
    fun `open falls back to default path when initial path fails`() = runBlocking {
        val state = MutableStateFlow(FolderPickerState())
        val calls = mutableListOf<Pair<String?, Boolean>>()
        val api = FakeSupplementaryApi { path, showHidden ->
            calls += path to showHidden
            if (path != null) {
                throw IllegalStateException("Directory does not exist")
            }
            DirectoryListResponseDto(
                path = "/home/jason",
                parentPath = "/home",
                items = listOf(DirectoryEntryDto("projects", "/home/jason/projects")),
            )
        }
        val controller = createController(api, state)

        controller.open(initialPath = "/missing/path")
        awaitCondition { !state.value.isLoading }

        assertEquals(listOf("/missing/path" to false, null to false), calls)
        assertEquals("/home/jason", state.value.currentPath)
        assertEquals("/home", state.value.parentPath)
        assertEquals(1, state.value.items.size)
        assertNull(state.value.error)
    }

    @Test
    fun `open displays original error when both initial path and default fallback fail`() = runBlocking {
        val state = MutableStateFlow(FolderPickerState())
        val api = FakeSupplementaryApi { path, _ ->
            if (path != null) {
                throw IllegalStateException("Initial failure")
            }
            throw IllegalStateException("Fallback failure")
        }
        val controller = createController(api, state)

        controller.open(initialPath = "/missing/path")
        awaitCondition { !state.value.isLoading }

        assertEquals("Initial failure", state.value.error)
    }

    @Test
    fun `navigate loads directory clears filter ignores blank and does not fallback`() = runBlocking {
        val state = MutableStateFlow(
            FolderPickerState(
                isOpen = true,
                currentPath = "/home/jason",
                filterQuery = "grav",
            ),
        )
        val calls = mutableListOf<Pair<String?, Boolean>>()
        val api = FakeSupplementaryApi { path, showHidden ->
            calls += path to showHidden
            if (path == "/forbidden") {
                throw IllegalStateException("Permission denied")
            }
            DirectoryListResponseDto(
                path = "/home/jason/projects",
                parentPath = "/home/jason",
                items = listOf(DirectoryEntryDto("gravity-well", "/home/jason/projects/gravity-well")),
            )
        }
        val controller = createController(api, state)

        // Blank path is a no-op
        controller.navigate("   ")
        assertTrue(calls.isEmpty())
        assertEquals("grav", state.value.filterQuery)

        // Valid navigation clears filterQuery and loads directory
        controller.navigate(" /home/jason/projects ")
        awaitCondition { !state.value.isLoading }
        assertEquals("/home/jason/projects", state.value.currentPath)
        assertEquals("", state.value.filterQuery)
        assertNull(state.value.error)

        // Error during navigate does NOT fall back to path = null
        controller.navigate("/forbidden")
        awaitCondition { !state.value.isLoading }
        assertEquals(listOf("/home/jason/projects" to false, "/forbidden" to false), calls)
        assertEquals("Permission denied", state.value.error)
    }

    @Test
    fun `navigateUp navigates to parentPath and is no-op when parentPath is null`() = runBlocking {
        val state = MutableStateFlow(
            FolderPickerState(
                isOpen = true,
                currentPath = "/home/jason/projects",
                parentPath = "/home/jason",
            ),
        )
        val calls = mutableListOf<String?>()
        val api = FakeSupplementaryApi { path, _ ->
            calls += path
            DirectoryListResponseDto(
                path = path.orEmpty(),
                parentPath = null,
            )
        }
        val controller = createController(api, state)

        controller.navigateUp()
        awaitCondition { !state.value.isLoading }
        assertEquals("/home/jason", state.value.currentPath)
        assertNull(state.value.parentPath)
        assertEquals(listOf("/home/jason"), calls)

        // Calling navigateUp again when parentPath is null does nothing
        controller.navigateUp()
        assertEquals(listOf("/home/jason"), calls)
    }

    @Test
    fun `toggleShowHidden flips flag and reloads current path`() = runBlocking {
        val state = MutableStateFlow(
            FolderPickerState(
                isOpen = true,
                currentPath = "/home/jason",
                showHidden = false,
            ),
        )
        val calls = mutableListOf<Pair<String?, Boolean>>()
        val api = FakeSupplementaryApi { path, showHidden ->
            calls += path to showHidden
            val items = if (showHidden) {
                listOf(
                    DirectoryEntryDto(".config", "/home/jason/.config"),
                    DirectoryEntryDto("projects", "/home/jason/projects"),
                )
            } else {
                listOf(DirectoryEntryDto("projects", "/home/jason/projects"))
            }
            DirectoryListResponseDto(path = "/home/jason", parentPath = "/home", items = items)
        }
        val controller = createController(api, state)

        controller.toggleShowHidden()
        awaitCondition { !state.value.isLoading }
        assertTrue(state.value.showHidden)
        assertEquals(2, state.value.items.size)
        assertEquals(listOf("/home/jason" to true), calls)

        controller.toggleShowHidden()
        awaitCondition { !state.value.isLoading }
        assertFalse(state.value.showHidden)
        assertEquals(1, state.value.items.size)
        assertEquals(listOf("/home/jason" to true, "/home/jason" to false), calls)
    }

    @Test
    fun `updateFilter and dismiss update picker state`() {
        val state = MutableStateFlow(
            FolderPickerState(
                isOpen = true,
                error = "Previous error",
            ),
        )
        val controller = createController(null, state)

        controller.updateFilter("gravity")
        assertEquals("gravity", state.value.filterQuery)

        controller.dismiss()
        assertFalse(state.value.isOpen)
        assertNull(state.value.error)
    }

    @Test
    fun `null supplementaryApi emits unavailable error without loading`() {
        val state = MutableStateFlow(FolderPickerState())
        val controller = createController(supplementaryApi = null, state = state)

        controller.open(initialPath = "/home/jason")

        assertTrue(state.value.isOpen)
        assertFalse(state.value.isLoading)
        assertEquals("Host folder browser is unavailable.", state.value.error)
    }

    @Test
    fun `error with null message uses unified fallback text`() = runBlocking {
        val state = MutableStateFlow(FolderPickerState())
        val api = FakeSupplementaryApi { _, _ ->
            throw RuntimeException()
        }
        val controller = createController(api, state)

        controller.open(initialPath = null)
        awaitCondition { !state.value.isLoading }

        assertFalse(state.value.isLoading)
        assertEquals("Failed to load directories", state.value.error)
    }

    @Test
    fun `confirm trims path and passes targetField while ignoring blank input`() {
        val state = MutableStateFlow(
            FolderPickerState(
                isOpen = true,
                targetField = FolderPickerTarget.EXTRA_DIR,
            ),
        )
        val confirmed = mutableListOf<Pair<String, FolderPickerTarget>>()
        val controller = HostFolderPickerController(
            supplementaryApi = null,
            scope = scope,
            readState = { state.value },
            updateState = { transform -> state.update(transform) },
            onConfirm = { path, target -> confirmed += path to target },
        )

        controller.confirm("   ")
        assertTrue(confirmed.isEmpty())

        controller.confirm("  /home/jason/projects/gravity-well  ")
        assertEquals(
            listOf("/home/jason/projects/gravity-well" to FolderPickerTarget.EXTRA_DIR),
            confirmed,
        )
    }

    @Test
    fun `cancellation exception is rethrown without setting error state`() = runBlocking {
        val state = MutableStateFlow(FolderPickerState())
        val api = FakeSupplementaryApi { _, _ ->
            throw CancellationException("cancelled")
        }
        val controller = createController(api, state)

        controller.open(initialPath = "/home/jason")
        delay(50L)

        assertNull(state.value.error)
    }

    private fun createController(
        supplementaryApi: SessionSupplementaryApi?,
        state: MutableStateFlow<FolderPickerState>,
        onConfirm: (String, FolderPickerTarget) -> Unit = { _, _ -> },
    ): HostFolderPickerController = HostFolderPickerController(
        supplementaryApi = supplementaryApi,
        scope = scope,
        readState = { state.value },
        updateState = { transform -> state.update(transform) },
        onConfirm = onConfirm,
    )

    private suspend fun awaitCondition(timeoutMs: Long = 3_000L, predicate: () -> Boolean) {
        withTimeout(timeoutMs) {
            while (!predicate()) {
                delay(10L)
            }
        }
    }

    private class FakeSupplementaryApi(
        private val onListDirectories: suspend (path: String?, showHidden: Boolean) -> DirectoryListResponseDto,
    ) : SessionSupplementaryApi {
        override suspend fun listDirectories(path: String?, showHidden: Boolean): DirectoryListResponseDto =
            onListDirectories(path, showHidden)

        override suspend fun forkSession(sessionId: String, body: ForkSessionRequestDto): SessionSnapshotDto =
            error("unused")

        override suspend fun getObservatoryStatus(): ObservatoryStatusSummaryDto = error("unused")

        override suspend fun searchWorkspaceFiles(sessionId: String, query: String, limit: Int): WorkspaceFilesResponseDto =
            error("unused")

        override suspend fun listSessionArtifacts(sessionId: String): ArtifactsListResponseDto = error("unused")

        override suspend fun uploadAttachment(sessionId: String, file: MultipartBody.Part): AttachmentUploadResponseDto =
            error("unused")

        override suspend fun listPermissionRules(workspace: String?): PermissionRulesListResponseDto = error("unused")

        override suspend fun revokePermissionRule(ruleId: String): RevokePermissionRuleResponseDto = error("unused")

        override suspend fun getSessionChanges(sessionId: String, scope: String): GitChangesResponseDto = error("unused")

        override suspend fun stageSessionChange(sessionId: String, body: GitPathActionRequestDto): GitActionResponseDto =
            error("unused")

        override suspend fun unstageSessionChange(sessionId: String, body: GitPathActionRequestDto): GitActionResponseDto =
            error("unused")

        override suspend fun discardSessionChange(sessionId: String, body: GitPathActionRequestDto): GitActionResponseDto =
            error("unused")

        override suspend fun commitSessionChanges(sessionId: String, body: GitCommitRequestDto): GitActionResponseDto =
            error("unused")

        override suspend fun pushSessionChanges(sessionId: String): GitActionResponseDto = error("unused")

        override suspend fun searchWorkspaceCode(sessionId: String, query: String, limit: Int): CodeSearchResponseDto =
            error("unused")

        override suspend fun askSideQuestion(sessionId: String, body: SideQuestionRequestDto): SideQuestionResponseDto =
            error("unused")

        override suspend fun listSessionSubagents(sessionId: String): SubagentsListResponseDto = error("unused")

        override suspend fun getSubagentTranscript(sessionId: String, childId: String, limit: Int): SubagentTranscriptResponseDto =
            error("unused")

        override suspend fun listAvailableModels(): AvailableModelsResponseDto = error("unused")

        override suspend fun listAvailableAgents(workspace: String?): AgentsListResponseDto = error("unused")
    }
}
