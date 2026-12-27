package us.snakepit.gravitywell.ui.sessions

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import us.snakepit.gravitywell.cache.CachedHost
import us.snakepit.gravitywell.cache.CachedSession
import us.snakepit.gravitywell.cache.GravityWellDbHelper
import us.snakepit.gravitywell.cache.OfflineCacheStore
import us.snakepit.gravitywell.net.NetworkModule
import us.snakepit.gravitywell.net.WsServerFrame
import us.snakepit.gravitywell.ui.deck.AgentItemDto

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class SessionBrowserControllerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var server: MockWebServer
    private lateinit var dbHelper: GravityWellDbHelper
    private lateinit var cacheStore: OfflineCacheStore
    private lateinit var scope: CoroutineScope

    @Before
    fun setUp() {
        server = MockWebServer()
        val context = ApplicationProvider.getApplicationContext<Context>()
        dbHelper = GravityWellDbHelper(context, File(tempFolder.root, "sessions_test.db").absolutePath)
        cacheStore = OfflineCacheStore(dbHelper)
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }

    @After
    fun tearDown() {
        scope.cancel()
        dbHelper.close()
        server.close()
    }

    @Test
    fun `browser queries live and archived fts5, tracks flock external radar, resumes and handles unsupported fork`() = runBlocking {
        val observedTargets = java.util.concurrent.CopyOnWriteArrayList<String>()

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                observedTargets += request.target
                val path = request.url.encodedPath
                return when {
                    path == "/api/sessions" -> {
                        val q = request.url.queryParameter("q")
                        val status = request.url.queryParameter("status")
                        if (q == "auth") {
                            MockResponse.Builder().code(200).body(
                                """{"items":[{"session_id":"arch_auth","title":"Auth Audit","preview":"hmac.compare_digest","cwd":"/home/jason/projects/gravity-well","is_live":false,"status":"archived","step_count":9,"updated_at":"2026-11-23T14:00:00Z"}],"total":1,"limit":50,"offset":0}""",
                            ).build()
                        } else if (status == "live") {
                            MockResponse.Builder().code(200).body(
                                """{"items":[{"session_id":"live_1","title":"Live Rig","preview":"Streaming","cwd":"/home/jason/projects/gravity-well","is_live":true,"status":"running","step_count":4,"model_id":"gemini-4-neon","thought_level":"high","mode_id":"default","updated_at":"2026-11-23T15:00:00Z"}],"total":1,"limit":50,"offset":0}""",
                            ).build()
                        } else {
                            MockResponse.Builder().code(200).body(
                                """{"items":[
                                  {"session_id":"live_1","title":"Live Rig","preview":"Streaming","cwd":"/home/jason/projects/gravity-well","is_live":true,"status":"running","step_count":4,"model_id":"gemini-4-neon","thought_level":"high","mode_id":"default","updated_at":"2026-11-23T15:00:00Z"},
                                  {"session_id":"arch_1","title":"Old Trajectory","preview":"Done","cwd":"/home/jason/projects/other","is_live":false,"status":"archived","step_count":14,"updated_at":"2026-11-22T10:00:00Z"}
                                ],"total":2,"limit":50,"offset":0}""",
                            ).build()
                        }
                    }

                    path == "/api/observatory/status" -> {
                        // Note stale_lock_count = 710 vs active_external_count = 1 (D10)
                        MockResponse.Builder().code(200).body(
                            """{
                              "host":{"cpu_percent":14.2,"ram_used_mb":12000,"ram_total_mb":64000},
                              "external_sessions":[{"session_id":"ext_99","title":"CLI Terminal Run","cwd":"/home/jason/projects/gravity-well","supervised":false,"pid":4242}],
                              "active_external_count":1,
                              "stale_lock_count":710,
                              "checked_at":"2026-11-23T15:00:00Z"
                            }""",
                        ).build()
                    }

                    path == "/api/sessions/arch_auth/resume" -> {
                        MockResponse.Builder().code(200).body(
                            """{"session_id":"arch_auth","title":"Auth Audit","title_source":"acp","cwd":"/home/jason/projects/gravity-well","status":"idle","is_live":true,"cursor":12,"seq":9,"updated_at":"2026-11-23T15:01:00Z"}""",
                        ).build()
                    }

                    path == "/api/sessions/live_1" && request.method == "PATCH" -> {
                        MockResponse.Builder().code(200).body(
                            """{"session_id":"live_1","title":"Renamed By Gateway","title_source":"gateway","cwd":"/home/jason/projects/gravity-well","status":"running","is_live":true,"cursor":15,"seq":5,"updated_at":"2026-11-23T15:02:00Z"}""",
                        ).build()
                    }

                    else -> MockResponse.Builder().code(404).body("""{"error":{"code":"not_found","message":"Not found","status":404}}""").build()
                }
            }
        }
        server.start()

        val host = CachedHost(
            hostId = "h_aurora",
            label = "aurora",
            baseUrl = server.url("/").toString(),
            hostname = "aurora",
            defaultCwd = "/home/jason/projects/gravity-well",
            agyVersion = "1.5.15",
            capabilitiesJson = """{"fork":false,"resume_session":true,"load_session":true,"gateway_title_override":true}""",
            isActive = true,
            createdAt = "2026-11-23T14:00:00Z",
            lastVerifiedAt = "2026-11-23T14:00:00Z",
        )
        cacheStore.upsertHost(host)

        val okHttp = NetworkModule.createOkHttpClient(tokenProvider = { "gw_tok_test" })
        val gwApi = NetworkModule.createGatewayApi(server.url("/"), okHttp)
        val suppApi = SessionSupplementaryApi.create(server.url("/"), okHttp)

        val ctrl = SessionBrowserController(
            host = host,
            gatewayApi = gwApi,
            supplementaryApi = suppApi,
            cacheStore = cacheStore,
            scope = scope,
            searchDebounceMs = 0L,
        )

        ctrl.refresh()
        awaitCondition { ctrl.state.value.sessions.size == 2 && ctrl.state.value.externalSessions.size == 1 }

        // D10: Only the 1 FLOCK-verified external session is shown, never the 710 stale lock files
        assertEquals(1, ctrl.state.value.externalSessions.size)
        assertEquals("ext_99", ctrl.state.value.externalSessions.first().sessionId)
        assertFalse(ctrl.state.value.externalSessions.first().supervised)

        // Unsupported fork surfaces D4 -32601 guidance without hitting /fork when capabilities.fork == false
        ctrl.attemptForkSession(ctrl.state.value.sessions.first())
        assertTrue(ctrl.state.value.infoNotice.orEmpty().contains("-32601 unsupported on agy 1.5.15"))

        // Rename persists gateway title_source
        ctrl.openRenameDialog(ctrl.state.value.sessions.first())
        ctrl.updateRenameDraft("Renamed By Gateway")
        ctrl.submitRename()
        awaitCondition { ctrl.state.value.sessions.firstOrNull()?.title == "Renamed By Gateway" }
        assertEquals("gateway", ctrl.state.value.sessions.first().titleSource)

        // FTS5 search query forwarding
        ctrl.setSearchQuery("auth")
        awaitCondition { ctrl.state.value.sessions.size == 1 && ctrl.state.value.sessions.first().sessionId == "arch_auth" }
        assertTrue(observedTargets.any { it.contains("q=auth") })

        // Clicking archived session opens resume prompt -> confirm resume with load_history=true
        var openedConsoleId: String? = null
        ctrl.onSessionRowClick(ctrl.state.value.sessions.first()) { openedConsoleId = it }
        assertEquals("arch_auth", ctrl.state.value.resumePromptTarget?.sessionId)

        val resumedId = CompletableDeferred<String>()
        ctrl.confirmResumeSession("arch_auth", "/home/jason/projects/gravity-well", loadHistory = true) {
            resumedId.complete(it)
        }
        assertEquals("arch_auth", withTimeout(3_000L) { resumedId.await() })
        assertNullOrCleared(openedConsoleId)

        // Live WS presence_update frame updates radar
        val wsFrame = WsServerFrame.Event(
            cursor = 50L,
            seq = 0L,
            sessionId = null,
            type = "presence_update",
            ts = "2026-11-23T15:05:00Z",
            payload = Json.parseToJsonElement(
                """{"external_sessions":[{"session_id":"ext_1","title":"IDE Agent","cwd":"/tmp","supervised":false},{"session_id":"live_1","title":"Live Rig","cwd":"/tmp","supervised":true}],"active_count":2}""",
            ).jsonObject,
        )
        ctrl.onWebSocketFrame(wsFrame)
        assertEquals(2, ctrl.state.value.externalSessions.size)
        assertEquals(1, ctrl.state.value.unsupervisedExternalCount)
    }

    @Test
    fun `folder picker navigates host directories and populates new session cwd and extra dirs`() = runBlocking {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.url.encodedPath
                val dirParam = request.url.queryParameter("path")
                return when {
                    path == "/api/storage/directories" && dirParam == "/home/jason/projects" -> MockResponse.Builder().code(200).body(
                        """{
                          "path":"/home/jason/projects",
                          "parent_path":"/home/jason",
                          "is_git_repo":false,
                          "roots":["/home/jason"],
                          "shortcuts":[{"name":"Home","path":"/home/jason"},{"name":"projects","path":"/home/jason/projects"}],
                          "items":[
                            {"name":"gravity-well","path":"/home/jason/projects/gravity-well","is_git_repo":true},
                            {"name":"feedecho","path":"/home/jason/projects/feedecho","is_git_repo":true}
                          ]
                        }""",
                    ).build()
                    path == "/api/storage/directories" -> MockResponse.Builder().code(200).body(
                        """{
                          "path":"/home/jason",
                          "parent_path":null,
                          "is_git_repo":false,
                          "roots":["/home/jason"],
                          "shortcuts":[{"name":"Home","path":"/home/jason"}],
                          "items":[{"name":"projects","path":"/home/jason/projects","is_git_repo":false}]
                        }""",
                    ).build()
                    else -> MockResponse.Builder().code(404).build()
                }
            }
        }
        server.start()

        val host = CachedHost(
            hostId = "h1",
            label = "aurora",
            baseUrl = server.url("/").toString(),
            defaultCwd = "/home/jason",
            isActive = true,
            createdAt = "2026-11-27T14:00:00Z",
            lastVerifiedAt = "2026-11-27T14:00:00Z",
        )
        cacheStore.upsertHost(host)
        val okHttp = NetworkModule.createOkHttpClient(tokenProvider = { "gw_tok" })
        val ctrl = SessionBrowserController(
            host = host,
            gatewayApi = NetworkModule.createGatewayApi(server.url("/"), okHttp),
            supplementaryApi = SessionSupplementaryApi.create(server.url("/"), okHttp),
            cacheStore = cacheStore,
            scope = scope,
            searchDebounceMs = 0L,
        )

        ctrl.openNewSessionSheet()
        ctrl.openFolderPicker(FolderPickerTarget.PRIMARY_CWD)
        awaitCondition { !ctrl.state.value.folderPicker.isLoading && ctrl.state.value.folderPicker.items.size == 1 }
        assertEquals("/home/jason", ctrl.state.value.folderPicker.currentPath)

        ctrl.navigateFolderPicker("/home/jason/projects")
        awaitCondition { !ctrl.state.value.folderPicker.isLoading && ctrl.state.value.folderPicker.items.size == 2 }
        assertTrue(ctrl.state.value.folderPicker.items.first().isGitRepo)

        ctrl.confirmFolderPickerSelection("/home/jason/projects/feedecho")
        assertEquals(false, ctrl.state.value.folderPicker.isOpen)
        assertEquals("/home/jason/projects/feedecho", ctrl.state.value.newSessionForm.cwd)

        // Extra directory target appends cleanly to addDirs
        ctrl.openFolderPicker(FolderPickerTarget.EXTRA_DIR, initialPath = "/home/jason/projects")
        awaitCondition { !ctrl.state.value.folderPicker.isLoading && ctrl.state.value.folderPicker.items.size == 2 }
        ctrl.confirmFolderPickerSelection("/home/jason/projects/gravity-well")
        assertEquals(listOf("/home/jason/projects/gravity-well"), ctrl.state.value.newSessionForm.addDirs)
    }

    @Test
    fun `archived scope filter only shows explicitly archived chats and excludes non-archived closed chats`() = runBlocking {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val status = request.url.queryParameter("status")
                return when (status) {
                    "archived" -> MockResponse.Builder().code(200).body(
                        """{"items":[{"session_id":"explicit_arch","title":"Archived Chat","preview":"","cwd":"/home/jason/projects/gravity-well","is_live":false,"status":"archived","archived":true,"updated_at":"2026-11-28T10:00:00Z"}],"total":1,"limit":100,"offset":0}""",
                    ).build()
                    else -> MockResponse.Builder().code(200).body(
                        """{"items":[{"session_id":"closed_normal","title":"Normal Past Chat","preview":"","cwd":"/home/jason/projects/gravity-well","is_live":false,"status":"archived","archived":false,"updated_at":"2026-11-28T11:00:00Z"}],"total":1,"limit":100,"offset":0}""",
                    ).build()
                }
            }
        }
        server.start()

        val host = CachedHost(
            hostId = "h_arch",
            label = "aurora",
            baseUrl = server.url("/").toString(),
            defaultCwd = "/home/jason/projects/gravity-well",
            isActive = true,
            createdAt = "2026-11-28T10:00:00Z",
            lastVerifiedAt = "2026-11-28T10:00:00Z",
        )
        cacheStore.upsertHost(host)
        cacheStore.upsertSession(
            us.snakepit.gravitywell.cache.CachedSession(
                hostId = "h_arch",
                sessionId = "closed_normal",
                title = "Normal Past Chat",
                cwd = "/home/jason/projects/gravity-well",
                status = "archived",
                isLive = false,
                isArchived = false,
                updatedAt = "2026-11-28T11:00:00Z",
            ),
        )
        cacheStore.upsertSession(
            us.snakepit.gravitywell.cache.CachedSession(
                hostId = "h_arch",
                sessionId = "explicit_arch",
                title = "Archived Chat",
                cwd = "/home/jason/projects/gravity-well",
                status = "archived",
                isLive = false,
                isArchived = true,
                updatedAt = "2026-11-28T10:00:00Z",
            ),
        )

        val okHttp = NetworkModule.createOkHttpClient(tokenProvider = { "gw_tok" })
        val ctrl = SessionBrowserController(
            host = host,
            gatewayApi = NetworkModule.createGatewayApi(server.url("/"), okHttp),
            supplementaryApi = SessionSupplementaryApi.create(server.url("/"), okHttp),
            cacheStore = cacheStore,
            scope = scope,
            searchDebounceMs = 0L,
        )

        // Default ALL scope shows non-archived closed chat, hides archived chat
        assertEquals(listOf("closed_normal"), ctrl.state.value.sessions.map { it.sessionId })

        // Switching to ARCHIVED immediately filters cache to only explicitly archived chats
        ctrl.setScope(SessionScopeFilter.ARCHIVED)
        assertEquals(listOf("explicit_arch"), ctrl.state.value.sessions.map { it.sessionId })
        awaitCondition { !ctrl.state.value.isLoading }
        assertEquals(listOf("explicit_arch"), ctrl.state.value.sessions.map { it.sessionId })
    }

    @Test
    fun `new session defaults omit model and thought_level so gateway defaults apply`() = runBlocking {
        var capturedCreateBody: String? = null
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                return when {
                    request.url.encodedPath == "/api/sessions" && request.method == "POST" -> {
                        capturedCreateBody = request.body?.utf8()
                        MockResponse.Builder().code(201).body(
                            """{"session_id":"sess_def","title":"New Chat","cwd":"/home/jason/projects/gravity-well","status":"idle","is_live":true,"cursor":1,"seq":1,"updated_at":"2026-11-28T18:55:00Z"}""",
                        ).build()
                    }
                    else -> MockResponse.Builder().code(200).body("""{"items":[],"total":0,"limit":100,"offset":0}""").build()
                }
            }
        }
        server.start()

        val host = CachedHost(
            hostId = "h_def",
            label = "aurora",
            baseUrl = server.url("/").toString(),
            defaultCwd = "/home/jason/projects/gravity-well",
            isActive = true,
            createdAt = "2026-11-28T18:55:00Z",
            lastVerifiedAt = "2026-11-28T18:55:00Z",
        )
        cacheStore.upsertHost(host)
        val okHttp = NetworkModule.createOkHttpClient(tokenProvider = { "gw_tok" })
        val ctrl = SessionBrowserController(
            host = host,
            gatewayApi = NetworkModule.createGatewayApi(server.url("/"), okHttp),
            supplementaryApi = SessionSupplementaryApi.create(server.url("/"), okHttp),
            cacheStore = cacheStore,
            scope = scope,
            searchDebounceMs = 0L,
        )

        ctrl.openNewSessionSheet()
        assertEquals("", ctrl.state.value.newSessionForm.model)
        assertEquals("", ctrl.state.value.newSessionForm.thoughtLevel)
        val createdId = CompletableDeferred<String>()
        ctrl.submitCreateSession { createdId.complete(it) }
        assertEquals("sess_def", withTimeout(3_000L) { createdId.await() })
        val parsed = Json.parseToJsonElement(capturedCreateBody!!).jsonObject
        assertFalse("model should be omitted when default is chosen", "model" in parsed)
        assertFalse("thought_level should be omitted when default is chosen", "thought_level" in parsed)
    }

    @Test
    fun `opening new session sheet dynamically populates models from ecosystem models endpoint`() = runBlocking {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                return when (request.url.encodedPath) {
                    "/api/ecosystem/models" -> MockResponse.Builder().code(200).body(
                        """{
                          "items":[
                            {"model_id":"gemini-4-pro","family":"gemini-4-pro","name":"Gemini 4 Pro","is_default":true},
                            {"model_id":"claude-opus-5","family":"claude-opus-5","name":"Claude Opus 5","is_default":false}
                          ],
                          "default_model_id":"gemini-4-pro",
                          "gateway_default_model":"claude-opus-5"
                        }""",
                    ).build()
                    else -> MockResponse.Builder().code(200).body("""{"items":[],"total":0,"limit":100,"offset":0}""").build()
                }
            }
        }
        server.start()

        val host = CachedHost(
            hostId = "h_models",
            label = "aurora",
            baseUrl = server.url("/").toString(),
            defaultCwd = "/home/jason/projects/gravity-well",
            isActive = true,
            createdAt = "2026-11-28T19:00:00Z",
            lastVerifiedAt = "2026-11-28T19:00:00Z",
        )
        cacheStore.upsertHost(host)
        val okHttp = NetworkModule.createOkHttpClient(tokenProvider = { "gw_tok" })
        val ctrl = SessionBrowserController(
            host = host,
            gatewayApi = NetworkModule.createGatewayApi(server.url("/"), okHttp),
            supplementaryApi = SessionSupplementaryApi.create(server.url("/"), okHttp),
            cacheStore = cacheStore,
            scope = scope,
            searchDebounceMs = 0L,
        )

        ctrl.openNewSessionSheet()
        awaitCondition { ctrl.state.value.availableModels.size == 2 }
        assertEquals(listOf("gemini-4-pro", "claude-opus-5"), ctrl.state.value.availableModels)
        assertEquals("claude-opus-5", ctrl.state.value.gatewayDefaultModel)
    }

    @Test
    fun `loadMore paginates sessions when total exceeds initial page`() = runBlocking {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.url.encodedPath == "/api/sessions") {
                    val offset = request.url.queryParameter("offset")?.toIntOrNull() ?: 0
                    return if (offset == 0) {
                        MockResponse.Builder().code(200).body(
                            """{"items":[
                              {"session_id":"s_1","title":"Chat 1","preview":"","cwd":"/home/jason/projects/gravity-well","is_live":false,"status":"archived","updated_at":"2026-11-28T19:00:00Z"},
                              {"session_id":"s_2","title":"Chat 2","preview":"","cwd":"/home/jason/projects/gravity-well","is_live":false,"status":"archived","updated_at":"2026-11-28T18:00:00Z"}
                            ],"total":3,"limit":100,"offset":0}""",
                        ).build()
                    } else {
                        MockResponse.Builder().code(200).body(
                            """{"items":[
                              {"session_id":"s_3","title":"Chat 3","preview":"","cwd":"/home/jason/projects/gravity-well","is_live":false,"status":"archived","updated_at":"2026-11-28T17:00:00Z"}
                            ],"total":3,"limit":100,"offset":2}""",
                        ).build()
                    }
                }
                return MockResponse.Builder().code(200).body("""{"items":[]}""").build()
            }
        }
        server.start()

        val host = CachedHost(
            hostId = "h_page",
            label = "aurora",
            baseUrl = server.url("/").toString(),
            defaultCwd = "/home/jason/projects/gravity-well",
            isActive = true,
            createdAt = "2026-11-28T19:00:00Z",
            lastVerifiedAt = "2026-11-28T19:00:00Z",
        )
        cacheStore.upsertHost(host)
        val okHttp = NetworkModule.createOkHttpClient(tokenProvider = { "gw_tok" })
        val ctrl = SessionBrowserController(
            host = host,
            gatewayApi = NetworkModule.createGatewayApi(server.url("/"), okHttp),
            supplementaryApi = SessionSupplementaryApi.create(server.url("/"), okHttp),
            cacheStore = cacheStore,
            scope = scope,
            searchDebounceMs = 0L,
        )

        ctrl.refresh()
        awaitCondition { ctrl.state.value.sessions.size == 2 }
        assertEquals(3, ctrl.state.value.totalSessions)
        assertTrue(ctrl.state.value.hasMoreSessions)

        ctrl.loadMore()
        awaitCondition { ctrl.state.value.sessions.size == 3 }
        assertFalse(ctrl.state.value.hasMoreSessions)
        assertEquals(listOf("s_1", "s_2", "s_3"), ctrl.state.value.sessions.map { it.sessionId })
    }

    @Test
    fun `selecting or launching custom agent pre-fills workspace, extra dirs, model, effort, and sandbox`() = runBlocking {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                when (request.url.encodedPath) {
                    "/api/ecosystem/agents" -> MockResponse.Builder().code(200).body(
                        """
                        {
                          "items": [
                            {
                              "name": "release-helper",
                              "slug": "release-helper",
                              "display_name": "Release Helper",
                              "icon": "rocket",
                              "color": "violet",
                              "workspace": "/home/jason/projects/feedecho",
                              "extra_dirs": ["/home/jason/docs"],
                              "default_model": "gemini-4-neon",
                              "default_thought_level": "high",
                              "default_sandbox": true
                            }
                          ]
                        }
                        """.trimIndent(),
                    ).build()
                    else -> MockResponse.Builder().code(200).body("""{"items":[]}""").build()
                }
        }
        server.start()

        val host = CachedHost(
            hostId = "h_agents",
            label = "aurora",
            baseUrl = server.url("/").toString(),
            defaultCwd = "/home/jason/projects/gravity-well",
            isActive = true,
            createdAt = "2026-11-29T19:00:00Z",
            lastVerifiedAt = "2026-11-29T19:00:00Z",
        )
        cacheStore.upsertHost(host)
        val okHttp = NetworkModule.createOkHttpClient(tokenProvider = { "gw_tok" })
        val ctrl = SessionBrowserController(
            host = host,
            gatewayApi = NetworkModule.createGatewayApi(server.url("/"), okHttp),
            supplementaryApi = SessionSupplementaryApi.create(server.url("/"), okHttp),
            cacheStore = cacheStore,
            scope = scope,
            searchDebounceMs = 0L,
        )

        val agent = AgentItemDto(
            name = "release-helper",
            slug = "release-helper",
            displayName = "Release Helper",
            icon = "rocket",
            color = "violet",
            workspace = "/home/jason/projects/feedecho",
            extraDirs = listOf("/home/jason/docs"),
            defaultModel = "gemini-4-neon",
            defaultThoughtLevel = "high",
            defaultSandbox = true,
        )

        ctrl.openNewSessionForAgent(agent)
        val form = ctrl.state.value.newSessionForm
        assertTrue(ctrl.state.value.showNewSessionSheet)
        assertEquals("release-helper", form.agent)
        assertEquals("/home/jason/projects/feedecho", form.cwd)
        assertEquals(listOf("/home/jason/docs"), form.addDirs)
        assertEquals("gemini-4-neon", form.model)
        assertEquals("high", form.thoughtLevel)
        assertTrue(form.sandbox)

        // Switching back to Default clears agent slug
        ctrl.selectAgentInNewSessionForm(null)
        assertEquals("", ctrl.state.value.newSessionForm.agent)
    }

    @Test
    fun `refresh reconciles stale cached live sessions when server returns zero live sessions`() = runBlocking {
        var totalOverride = 150
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                when (request.url.encodedPath) {
                    "/api/sessions" -> {
                        val status = request.url.queryParameter("status") ?: "all"
                        if (status == "live") {
                            MockResponse.Builder().code(200).body(
                                """{"items":[],"total":0,"limit":100,"offset":0}""",
                            ).build()
                        } else {
                            MockResponse.Builder().code(200).body(
                                """
                                {
                                  "items": [
                                    {
                                      "session_id": "s_hist",
                                      "title": "Historical Chat",
                                      "preview": "Old summary",
                                      "cwd": "/home/jason/projects/gravity-well",
                                      "is_live": false,
                                      "status": "archived",
                                      "pinned": false,
                                      "archived": false,
                                      "step_count": 4,
                                      "updated_at": "2026-12-01T10:00:00Z"
                                    }
                                  ],
                                  "total": $totalOverride,
                                  "limit": 100,
                                  "offset": 0
                                }
                                """.trimIndent(),
                            ).build()
                        }
                    }
                    else -> MockResponse.Builder().code(200).body("""{"items":[]}""").build()
                }
        }
        server.start()

        val host = CachedHost(
            hostId = "h_reconcile",
            label = "aurora",
            baseUrl = server.url("/").toString(),
            defaultCwd = "/home/jason/projects/gravity-well",
            isActive = true,
            createdAt = "2026-12-01T10:00:00Z",
            lastVerifiedAt = "2026-12-01T10:00:00Z",
        )
        cacheStore.upsertHost(host)
        // Seed a ghost live session (e.g. hidden action run or remotely closed session missed by WS)
        cacheStore.upsertSession(
            CachedSession(
                hostId = host.hostId,
                sessionId = "s_ghost_action",
                title = "Live Session",
                cwd = "/home/jason/projects/gravity-well",
                status = "running",
                isLive = true,
                updatedAt = "2026-12-01T12:00:00Z",
            ),
        )
        assertEquals(1, cacheStore.listSessions(host.hostId, isLiveFilter = true).size)

        var reconciledCallbacks = 0
        val okHttp = NetworkModule.createOkHttpClient(tokenProvider = { "gw_tok" })
        val ctrl = SessionBrowserController(
            host = host,
            gatewayApi = NetworkModule.createGatewayApi(server.url("/"), okHttp),
            supplementaryApi = SessionSupplementaryApi.create(server.url("/"), okHttp),
            cacheStore = cacheStore,
            scope = scope,
            searchDebounceMs = 0L,
            onSessionsReconciled = { reconciledCallbacks++ },
        )

        // Filtered workspace refresh must NOT prematurely clear cached live sessions
        ctrl.selectWorkspace("/home/jason/other")
        awaitCondition { !ctrl.state.value.isLoading }
        assertEquals(1, cacheStore.listSessions(host.hostId, isLiveFilter = true).size)
        assertEquals(0, reconciledCallbacks)

        // Unfiltered ALL refresh (even with total=150 > items.size=1 because last item is unpinned & non-live)
        // authoritatively clears the stale ghost live session.
        ctrl.selectWorkspace(null)
        awaitCondition { !ctrl.state.value.isLoading && reconciledCallbacks == 1 }
        assertEquals(0, cacheStore.listSessions(host.hostId, isLiveFilter = true).size)
        val ghostAfter = cacheStore.getSession(host.hostId, "s_ghost_action")
        assertNotNull(ghostAfter)
        assertFalse(ghostAfter!!.isLive)
        assertEquals("closed", ghostAfter.status)

        // Re-seed ghost live session and verify LIVE scope with empty items also clears it
        cacheStore.upsertSession(ghostAfter.copy(isLive = true, status = "idle"))
        totalOverride = 0
        ctrl.setScope(SessionScopeFilter.LIVE)
        awaitCondition { !ctrl.state.value.isLoading && reconciledCallbacks == 2 }
        assertEquals(0, cacheStore.listSessions(host.hostId, isLiveFilter = true).size)

        // Complete unfiltered ALL refresh (items.size >= total) prunes stale ghost rows from cache
        // and hydrateFromCache never resurrects non-live "Live Session" placeholders.
        totalOverride = 1
        ctrl.setScope(SessionScopeFilter.ALL)
        awaitCondition { !ctrl.state.value.isLoading && reconciledCallbacks == 3 }
        assertEquals(null, cacheStore.getSession(host.hostId, "s_ghost_action"))

        // Even if a stale non-live "Live Session" placeholder exists in SQLite (e.g. partial page),
        // hydrateFromCache hides it so backing out of a session doesn't display placeholder rows.
        cacheStore.upsertSession(
            CachedSession(
                hostId = host.hostId,
                sessionId = "s_stale_placeholder",
                title = "Live Session",
                cwd = "/home/jason/projects/gravity-well",
                status = "closed",
                isLive = false,
                updatedAt = "2026-12-01T13:00:00Z",
            ),
        )
        ctrl.hydrateFromCache()
        assertTrue(ctrl.state.value.sessions.none { it.sessionId == "s_stale_placeholder" })
    }

    @Test
    fun `computeTimeOfDayGreeting maps morning afternoon evening and night hours`() {
        assertEquals("Good morning", computeTimeOfDayGreeting(6))
        assertEquals("Good morning", computeTimeOfDayGreeting(11))
        assertEquals("Good afternoon", computeTimeOfDayGreeting(12))
        assertEquals("Good afternoon", computeTimeOfDayGreeting(16))
        assertEquals("Good evening", computeTimeOfDayGreeting(20))
        assertEquals("Good evening", computeTimeOfDayGreeting(2))
    }

    private fun assertNullOrCleared(v: String?) {
        assertEquals(null, v)
    }

    private suspend fun awaitCondition(timeoutMs: Long = 3_000L, predicate: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (predicate()) return
            delay(20L)
        }
        assertTrue("Condition timed out after ${timeoutMs}ms", predicate())
    }
}
