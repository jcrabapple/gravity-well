package us.snakepit.gravitywell.ui.actions

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import java.util.concurrent.atomic.AtomicBoolean
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import us.snakepit.gravitywell.cache.CachedActionJob
import us.snakepit.gravitywell.cache.CachedActionRun
import us.snakepit.gravitywell.cache.CachedHost
import us.snakepit.gravitywell.cache.GravityWellDbHelper
import us.snakepit.gravitywell.cache.OfflineCacheStore
import us.snakepit.gravitywell.net.NetworkModule
import us.snakepit.gravitywell.net.WsServerFrame
import us.snakepit.gravitywell.service.KeepaliveCoordinator
import us.snakepit.gravitywell.service.KeepalivePreferences
import us.snakepit.gravitywell.service.KeepaliveWatchSnapshot
import us.snakepit.gravitywell.ui.deck.EcosystemApi
import us.snakepit.gravitywell.ui.sessions.SessionSupplementaryApi

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class ActionsControllerAndCacheTest {

    private lateinit var server: MockWebServer
    private lateinit var dbHelper: GravityWellDbHelper
    private lateinit var cacheStore: OfflineCacheStore
    private lateinit var host: CachedHost

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        dbHelper = GravityWellDbHelper(ctx, databaseName = null)
        cacheStore = OfflineCacheStore(dbHelper)
        host = CachedHost(
            hostId = "host_actions_1",
            label = "aurora",
            baseUrl = server.url("/").toString(),
            defaultCwd = "/home/jason",
            createdAt = "2026-11-28T00:00:00Z",
            lastVerifiedAt = "2026-11-28T00:00:00Z",
            isActive = true,
        )
        cacheStore.upsertHost(host)
    }

    @After
    fun tearDown() {
        dbHelper.close()
        server.close()
    }

    private suspend fun awaitCondition(timeoutMs: Long = 3_000L, predicate: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (predicate()) return
            delay(20L)
        }
        assertTrue("Condition timed out after ${timeoutMs}ms", predicate())
    }

    @Test
    fun offlineCachePersistsJobsRunsAndCascadesOnHostDelete() {
        cacheStore.replaceActionJobs(
            host.hostId,
            listOf(
                CachedActionJob(
                    hostId = host.hostId,
                    jobId = "job_1",
                    name = "Morning Brief",
                    enabled = true,
                    triggerType = "cron",
                    payloadJson = """{"job_id":"job_1","name":"Morning Brief"}""",
                    updatedAt = "2026-11-28T07:00:00Z",
                ),
            ),
        )
        cacheStore.upsertActionRuns(
            host.hostId,
            listOf(
                CachedActionRun(
                    hostId = host.hostId,
                    runId = "run_1",
                    jobId = "job_1",
                    jobName = "Morning Brief",
                    status = "completed",
                    attentionLevel = "normal",
                    isRead = false,
                    isStarred = true,
                    isArchived = false,
                    payloadJson = """{"run_id":"run_1","job_id":"job_1","job_name":"Morning Brief","report_markdown":"Hello"}""",
                    startedAt = "2026-11-28T07:00:01Z",
                ),
            ),
        )

        assertEquals(1, cacheStore.listActionJobs(host.hostId).size)
        assertEquals(1, cacheStore.listActionRuns(host.hostId).size)
        assertNotNull(cacheStore.getActionRun(host.hostId, "run_1"))

        cacheStore.deleteHost(host.hostId)
        assertTrue(cacheStore.listActionJobs(host.hostId).isEmpty())
        assertTrue(cacheStore.listActionRuns(host.hostId).isEmpty())
    }

    @Test
    fun controllerLoadsInboxJobsIssuesAndContinueInChat() = runBlocking {
        // refreshAll() calls: summary, jobs, runs, issues
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .body("""{"actions_enabled":true,"unread_inbox":1,"attention_count":1,"issues_count":1,"enabled_jobs":1}""")
                .build(),
        )
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .body("""{"actions_enabled":true,"items":[{"job_id":"job_1","name":"FeedEcho Watch","enabled":true,"trigger_type":"cron","cron_expr":"0 7 * * *","permission_policy":"auto_sandbox"}]}""")
                .build(),
        )
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .body("""{"items":[{"run_id":"run_1","job_id":"job_1","job_name":"FeedEcho Watch","status":"completed","attention_level":"attention","should_notify":true,"session_id":"sess_abc","summary":"1 error found","is_read":false,"started_at":"2026-11-28T07:00:00Z"}],"total":1}""")
                .build(),
        )
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .body("""{"broken_jobs":[],"failed_runs":[],"total_issues":0}""")
                .build(),
        )
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .body("""{"session_id":"sess_abc","title":"FeedEcho Watch","cwd":"/home/jason","status":"idle","is_live":true}""")
                .build(),
        )

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val okHttp = NetworkModule.createOkHttpClient(tokenProvider = { "tok_test" })
            val api = ActionsApi.create(server.url("/"), okHttp)

            val ctrl = ActionsController(
                host = host,
                api = api,
                cacheStore = cacheStore,
                scope = scope,
            )
            ctrl.refreshAll()
            awaitCondition { !ctrl.state.value.isLoading && ctrl.state.value.jobs.size == 1 && ctrl.state.value.runs.size == 1 }

            val st = ctrl.state.value
            assertTrue(st.actionsEnabled)
            assertEquals(1, st.jobs.size)
            assertEquals(1, st.runs.size)
            assertTrue(st.runs.first().shouldNotify)
            assertEquals("auto_sandbox", st.jobs.first().permissionPolicy)

            var openedSessionId: String? = null
            ctrl.continueRunInChat("run_1") { sid -> openedSessionId = sid }
            awaitCondition { openedSessionId == "sess_abc" }
            assertEquals("sess_abc", openedSessionId)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun controllerRespectsDisabledFeatureGate() = runBlocking {
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .body("""{"actions_enabled":false,"unread_inbox":0,"issues_count":0}""")
                .build(),
        )
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val okHttp = NetworkModule.createOkHttpClient(tokenProvider = { "tok_test" })
            val api = ActionsApi.create(server.url("/"), okHttp)

            val ctrl = ActionsController(
                host = host,
                api = api,
                cacheStore = cacheStore,
                scope = scope,
            )
            ctrl.refreshAll()
            awaitCondition { !ctrl.state.value.isLoading && !ctrl.state.value.actionsEnabled }

            assertFalse(ctrl.state.value.actionsEnabled)
            assertEquals(1, server.requestCount)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun keepaliveCoordinatorPostsNativeActionAlertWhenBackgrounded() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val posted = mutableListOf<Triple<String, String, Boolean>>()
        val driver = object : KeepaliveCoordinator.ServiceDriver {
            override fun startOrUpdateKeepalive(context: Context, snapshot: KeepaliveWatchSnapshot) {}
            override fun stopKeepalive(context: Context) {}
            override fun postGateAlert(
                context: Context,
                hostId: String,
                sessionId: String,
                sessionTitle: String,
                requestId: String,
                kind: String,
                summary: String,
            ) {}
            override fun cancelGateAlert(context: Context, hostId: String, sessionId: String, requestId: String) {}
            override fun postActionAlert(
                context: Context,
                runId: String,
                title: String,
                body: String,
                isErrorOrAttention: Boolean,
            ) {
                posted += Triple(runId, title, isErrorOrAttention)
            }
            override fun cancelAllNotifications(context: Context) {}
        }

        val coordinator = KeepaliveCoordinator(
            cacheStore = cacheStore,
            preferences = KeepalivePreferences.inMemory(true),
            isForegroundProvider = { false },
            serviceController = driver,
        )

        val notifyFrame = WsServerFrame.Event(
            cursor = 10L,
            seq = 0L,
            sessionId = null,
            type = "action_run_updated",
            ts = "2026-11-28T07:00:00Z",
            payload = buildJsonObject {
                put("run_id", "run_alert_1")
                put("job_name", "Morning Brief")
                put("status", "completed")
                put("attention_level", "attention")
                put("summary", "ATTENTION: Disk at 92%")
                put("notify", true)
            },
        )
        coordinator.onWebSocketEvent(ctx, host, null, notifyFrame)
        assertEquals(1, posted.size)
        assertEquals("run_alert_1", posted.first().first)
        assertEquals("Morning Brief", posted.first().second)
        assertTrue(posted.first().third)

        // Quiet / notify=false event must not post
        val quietFrame = notifyFrame.copy(
            cursor = 11L,
            payload = buildJsonObject {
                put("run_id", "run_quiet_2")
                put("job_name", "Hourly Ping")
                put("status", "silent")
                put("attention_level", "quiet")
                put("notify", false)
            },
        )
        coordinator.onWebSocketEvent(ctx, host, null, quietFrame)
        assertEquals(1, posted.size)
    }

    @Test
    fun openRunRefreshesLiveWithFullReportOnWebSocketUpdate() = runBlocking {
        val runCompleted = AtomicBoolean(false)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.url.encodedPath
                return when {
                    path == "/api/actions/summary" ->
                        MockResponse.Builder().code(200).body("""{"actions_enabled":true,"unread_inbox":1}""").build()
                    path == "/api/actions/jobs" ->
                        MockResponse.Builder().code(200).body("""{"actions_enabled":true,"items":[]}""").build()
                    path == "/api/actions/issues" ->
                        MockResponse.Builder().code(200).body("""{"broken_jobs":[],"failed_runs":[],"total_issues":0}""").build()
                    path == "/api/actions/runs" -> {
                        val body = if (!runCompleted.get()) {
                            """{"items":[{"run_id":"run_live","job_id":"job_1","job_name":"Nightly Audit","status":"running","summary":"","is_read":true,"started_at":"2026-11-29T03:00:00Z"}],"total":1}"""
                        } else {
                            // list_runs on gateway has include_body=False (no report_markdown / diff_vs_previous)
                            """{"items":[{"run_id":"run_live","job_id":"job_1","job_name":"Nightly Audit","status":"completed","summary":"All checks green","has_diff":true,"is_read":true,"started_at":"2026-11-29T03:00:00Z"}],"total":1}"""
                        }
                        MockResponse.Builder().code(200).body(body).build()
                    }
                    path == "/api/actions/runs/run_live" && request.method == "GET" -> {
                        val body = if (!runCompleted.get()) {
                            """{"run_id":"run_live","job_id":"job_1","job_name":"Nightly Audit","status":"running","summary":"","report_markdown":"","is_read":true,"started_at":"2026-11-29T03:00:00Z"}"""
                        } else {
                            """{"run_id":"run_live","job_id":"job_1","job_name":"Nightly Audit","status":"completed","summary":"All checks green","report_markdown":"## Full Report\nEverything passed.","diff_vs_previous":"+1 line","has_diff":true,"is_read":true,"started_at":"2026-11-29T03:00:00Z"}"""
                        }
                        MockResponse.Builder().code(200).body(body).build()
                    }
                    else -> MockResponse.Builder().code(404).body("{}").build()
                }
            }
        }

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val okHttp = NetworkModule.createOkHttpClient(tokenProvider = { "tok_test" })
            val api = ActionsApi.create(server.url("/"), okHttp)
            val ctrl = ActionsController(host = host, api = api, cacheStore = cacheStore, scope = scope)

            ctrl.openRun("run_live")
            awaitCondition { ctrl.state.value.selectedRun?.runId == "run_live" && ctrl.state.value.selectedRun?.status == "running" }

            runCompleted.set(true)
            ctrl.onWebSocketFrame(
                WsServerFrame.Event(
                    cursor = 20L,
                    seq = 0L,
                    sessionId = null,
                    type = "action_run_updated",
                    ts = "2026-11-29T03:00:10Z",
                    payload = buildJsonObject {
                        put("run_id", "run_live")
                        put("status", "completed")
                    },
                ),
            )

            awaitCondition {
                ctrl.state.value.selectedRun?.status == "completed" &&
                    ctrl.state.value.selectedRun?.reportMarkdown?.contains("Full Report") == true
            }
            assertEquals("completed", ctrl.state.value.selectedRun?.status)
            assertEquals("## Full Report\nEverything passed.", ctrl.state.value.selectedRun?.reportMarkdown)
            assertEquals("+1 line", ctrl.state.value.selectedRun?.diffVsPrevious)

            val cachedPayload = cacheStore.getActionRun(host.hostId, "run_live")?.payloadJson.orEmpty()
            assertTrue("Cached full report must not be clobbered by list_runs summary", cachedPayload.contains("Full Report"))
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun jobEditorValidationAndHttpErrorsSurfaceOnJobForm() = runBlocking {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.url.encodedPath
                return when {
                    path == "/api/actions/cron/preview" ->
                        MockResponse.Builder().code(200).body("""{"cron_expr":"0 7 * * *","timezone":"America/New_York","next_runs":[]}""").build()
                    path == "/api/actions/jobs" && request.method == "POST" ->
                        MockResponse.Builder()
                            .code(400)
                            .body("""{"error":{"code":"bad_request","message":"Invalid cron expression: bad_cron","status":400}}""")
                            .build()
                    else -> MockResponse.Builder().code(200).body("{}").build()
                }
            }
        }

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val okHttp = NetworkModule.createOkHttpClient(tokenProvider = { "tok_test" })
            val api = ActionsApi.create(server.url("/"), okHttp)
            val ctrl = ActionsController(host = host, api = api, cacheStore = cacheStore, scope = scope)

            ctrl.openNewJobSheet()
            ctrl.updateJobForm { it.copy(name = "", prompt = "") }
            ctrl.submitJobForm()

            assertTrue(ctrl.state.value.showJobEditorSheet)
            assertEquals("Job name and prompt are required.", ctrl.state.value.jobForm.errorMessage)

            ctrl.updateJobForm { it.copy(name = "Broken Schedule", prompt = "Check health", cronExpr = "bad_cron") }
            ctrl.submitJobForm()
            awaitCondition { !ctrl.state.value.jobForm.isSubmitting && ctrl.state.value.jobForm.errorMessage == "Invalid cron expression: bad_cron" }

            assertTrue(ctrl.state.value.showJobEditorSheet)
            assertEquals("Invalid cron expression: bad_cron", ctrl.state.value.jobForm.errorMessage)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun workflowBundlesLoadApplyExportPackAndRemove() = runBlocking {
        var ecosystemChangedCalls = 0
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val method = request.method
                val path = request.url.encodedPath
                return when {
                    method == "GET" && path == "/api/ecosystem/bundles" -> MockResponse.Builder()
                        .code(200)
                        .body(
                            """
                            {
                              "actions_enabled": true,
                              "items": [
                                {
                                  "id": "release-devops",
                                  "name": "Release & DevOps Helper",
                                  "tagline": "Pre-tag checks & release notes",
                                  "category": "engineering",
                                  "icon": "rocket",
                                  "color": "cyan",
                                  "builtin": true,
                                  "status": "available",
                                  "installed_count": 0,
                                  "total_count": 2,
                                  "agents": [{"slug": "release-helper", "display_name": "Release Helper", "installed": false}],
                                  "skills": [{"slug": "pre-release-checklist", "description": "Checks", "installed": false}],
                                  "rules": [],
                                  "plugins": [],
                                  "action_jobs": []
                                }
                              ]
                            }
                            """.trimIndent(),
                        )
                        .build()

                    method == "POST" && path == "/api/ecosystem/bundles/release-devops/apply" -> MockResponse.Builder()
                        .code(200)
                        .body(
                            """
                            {
                              "bundle": {
                                "id": "release-devops",
                                "name": "Release & DevOps Helper",
                                "tagline": "Pre-tag checks & release notes",
                                "category": "engineering",
                                "icon": "rocket",
                                "color": "cyan",
                                "builtin": true,
                                "status": "installed",
                                "installed_count": 2,
                                "total_count": 2,
                                "agents": [{"slug": "release-helper", "display_name": "Release Helper", "installed": true}],
                                "skills": [{"slug": "pre-release-checklist", "description": "Checks", "installed": true}],
                                "rules": [],
                                "plugins": [],
                                "action_jobs": []
                              },
                              "applied": ["agent:release-helper", "skill:pre-release-checklist"],
                              "skipped": [],
                              "errors": []
                            }
                            """.trimIndent(),
                        )
                        .build()

                    method == "POST" && path == "/api/ecosystem/bundles/release-devops/export-plugin" -> MockResponse.Builder()
                        .code(200)
                        .body("""{"exported":true,"id":"release-devops","plugin_path":"/home/jason/.agents/plugins/release-devops","files":["plugin.json"]}""")
                        .build()

                    method == "POST" && path == "/api/ecosystem/bundles/release-devops/remove" -> MockResponse.Builder()
                        .code(200)
                        .body(
                            """
                            {
                              "bundle": {
                                "id": "release-devops",
                                "name": "Release & DevOps Helper",
                                "category": "engineering",
                                "builtin": true,
                                "status": "available",
                                "installed_count": 0,
                                "total_count": 2,
                                "agents": [{"slug": "release-helper", "installed": false}],
                                "skills": [{"slug": "pre-release-checklist", "installed": false}]
                              },
                              "removed": ["agent:release-helper", "skill:pre-release-checklist"],
                              "skipped": []
                            }
                            """.trimIndent(),
                        )
                        .build()

                    method == "GET" && path == "/api/ecosystem/agents" -> MockResponse.Builder()
                        .code(200)
                        .body("""{"items":[{"name":"my-bot","slug":"my-bot","display_name":"My Bot","editable":true}]}""")
                        .build()

                    method == "GET" && path == "/api/ecosystem/skills" -> MockResponse.Builder()
                        .code(200)
                        .body("""{"items":[]}""")
                        .build()

                    method == "GET" && path == "/api/ecosystem/rules" -> MockResponse.Builder()
                        .code(200)
                        .body("""{"items":[]}""")
                        .build()

                    method == "GET" && path == "/api/ecosystem/plugins" -> MockResponse.Builder()
                        .code(200)
                        .body("""{"items":[],"builtins":[]}""")
                        .build()

                    method == "GET" && path == "/api/actions/jobs" -> MockResponse.Builder()
                        .code(200)
                        .body("""{"actions_enabled":true,"items":[]}""")
                        .build()

                    method == "GET" && path == "/api/actions/summary" -> MockResponse.Builder()
                        .code(200)
                        .body("""{"actions_enabled":true}""")
                        .build()

                    method == "POST" && path == "/api/ecosystem/bundles/pack" -> MockResponse.Builder()
                        .code(201)
                        .body("""{"id":"my-stack","name":"My Stack","tagline":"Custom","category":"custom","builtin":false,"status":"installed","installed_count":1,"total_count":1,"agents":[{"slug":"my-bot","display_name":"My Bot","installed":true}]}""")
                        .build()

                    else -> MockResponse.Builder().code(404).build()
                }
            }
        }

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val okHttp = NetworkModule.createOkHttpClient(tokenProvider = { "tok_bundles" })
            val actApi = ActionsApi.create(server.url("/"), okHttp)
            val ecoApi = EcosystemApi.create(server.url("/"), okHttp)
            val ctrl = ActionsController(
                host = host,
                api = actApi,
                cacheStore = cacheStore,
                scope = scope,
                ecosystemApi = ecoApi,
                onEcosystemChanged = { ecosystemChangedCalls += 1 },
            )

            ctrl.selectSubTab(ActionsSubTab.BUNDLES)
            awaitCondition { !ctrl.state.value.bundlesLoading && ctrl.state.value.bundles.size == 1 }
            val bundle = ctrl.state.value.bundles.single()
            assertEquals("available", bundle.status)

            ctrl.openBundleDetail(bundle)
            assertEquals(2, ctrl.state.value.bundleApplyDraft.selectedTotalCount)

            ctrl.applySelectedBundle()
            awaitCondition {
                !ctrl.state.value.bundleApplyDraft.isBusy &&
                    ctrl.state.value.bundles.single().isInstalled
            }
            assertEquals(1, ecosystemChangedCalls)

            ctrl.exportBundleAsPlugin(ctrl.state.value.bundles.single())
            awaitCondition { ctrl.state.value.noticeBanner?.contains("Exported plugin") == true }

            ctrl.requestRemoveBundle(ctrl.state.value.bundles.single())
            ctrl.confirmRemoveBundle()
            awaitCondition {
                !ctrl.state.value.bundleApplyDraft.isBusy &&
                    ctrl.state.value.bundles.single().status == "available"
            }
            assertEquals(2, ecosystemChangedCalls)

            // Pack My Setup flow
            ctrl.openPackBundleSheet()
            awaitCondition { !ctrl.state.value.packBundleForm.isLoadingInventory && ctrl.state.value.packBundleForm.availableAgents.size == 1 }
            ctrl.updatePackBundleForm { it.copy(name = "My Stack", id = "my-stack", selectedAgents = setOf("my-bot")) }
            ctrl.submitPackBundleForm()
            awaitCondition { !ctrl.state.value.showPackBundleSheet && ctrl.state.value.bundles.any { it.id == "my-stack" } }
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun jobEditorLoadsCatalogsDefaultsToHostModelAndSupportsFolderPicker() = runBlocking {
        var lastCreateBody: String? = null
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val method = request.method
                val path = request.url.encodedPath
                return when {
                    method == "GET" && path == "/api/ecosystem/models" -> MockResponse.Builder()
                        .code(200)
                        .body(
                            """
                            {
                              "default_model_id": "gemini-2.5-pro",
                              "gateway_default_model": "gemini-2.5-pro",
                              "items": [
                                {"model_id": "gemini-2.5-pro-high", "display_name": "Gemini 2.5 Pro (High)", "family": "gemini-2.5-pro", "is_default": true},
                                {"model_id": "claude-sonnet-4", "display_name": "Claude Sonnet 4", "family": "claude-sonnet-4"}
                              ]
                            }
                            """.trimIndent(),
                        )
                        .build()

                    method == "GET" && path == "/api/ecosystem/agents" -> MockResponse.Builder()
                        .code(200)
                        .body("""{"items":[{"name":"reviewer","slug":"reviewer","display_name":"Code Reviewer","description":"Reviews PRs"}]}""")
                        .build()

                    method == "GET" && path == "/api/storage/directories" -> MockResponse.Builder()
                        .code(200)
                        .body(
                            """
                            {
                              "path": "/home/jason/projects",
                              "parent_path": "/home/jason",
                              "is_git_repo": false,
                              "shortcuts": [],
                              "items": [{"name": "gravity-well", "path": "/home/jason/projects/gravity-well", "is_git_repo": true}]
                            }
                            """.trimIndent(),
                        )
                        .build()

                    method == "POST" && path == "/api/actions/cron/preview" -> MockResponse.Builder()
                        .code(200)
                        .body("""{"cron_expr":"0 7 * * *","timezone":"America/New_York","next_runs":["2026-12-01T12:00:00Z"]}""")
                        .build()

                    method == "POST" && path == "/api/actions/jobs" -> {
                        lastCreateBody = request.body?.utf8()
                        MockResponse.Builder()
                            .code(201)
                            .body("""{"job_id":"job_created","name":"Morning Digest","model":"gemini-2.5-pro","cwd":"/home/jason/projects/gravity-well","agent":"reviewer"}""")
                            .build()
                    }

                    else -> MockResponse.Builder().code(200).body("""{"actions_enabled":true,"items":[]}""").build()
                }
            }
        }

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val okHttp = NetworkModule.createOkHttpClient(tokenProvider = { "tok_catalog" })
            val actApi = ActionsApi.create(server.url("/"), okHttp)
            val ecoApi = EcosystemApi.create(server.url("/"), okHttp)
            val suppApi = SessionSupplementaryApi.create(server.url("/"), okHttp)
            val ctrl = ActionsController(
                host = host,
                api = actApi,
                cacheStore = cacheStore,
                scope = scope,
                ecosystemApi = ecoApi,
                supplementaryApi = suppApi,
            )

            ctrl.openNewJobSheet()
            awaitCondition {
                ctrl.state.value.gatewayDefaultModel == "gemini-2.5-pro" &&
                    ctrl.state.value.availableModels.size == 2 &&
                    ctrl.state.value.availableAgents.size == 1
            }

            // New job form does not hardcode gemini-helium
            assertEquals("", ctrl.state.value.jobForm.model)
            assertEquals("gemini-2.5-pro", ctrl.state.value.gatewayDefaultModel)

            // Open host folder picker and confirm directory
            ctrl.openFolderPicker()
            awaitCondition {
                ctrl.state.value.folderPicker.isOpen &&
                    !ctrl.state.value.folderPicker.isLoading &&
                    ctrl.state.value.folderPicker.items.size == 1
            }
            ctrl.confirmFolderPickerSelection("/home/jason/projects/gravity-well")
            assertFalse(ctrl.state.value.folderPicker.isOpen)
            assertEquals("/home/jason/projects/gravity-well", ctrl.state.value.jobForm.cwd)

            // Submit with host default model & selected agent
            ctrl.updateJobForm {
                it.copy(
                    name = "Morning Digest",
                    prompt = "Summarize overnight CI",
                    agent = "reviewer",
                )
            }
            ctrl.submitJobForm()
            awaitCondition { lastCreateBody != null && !ctrl.state.value.showJobEditorSheet }

            assertTrue("Expected host default model in request payload: $lastCreateBody", lastCreateBody!!.contains("\"model\":\"gemini-2.5-pro\""))
            assertTrue("Expected selected agent in request payload: $lastCreateBody", lastCreateBody!!.contains("\"agent\":\"reviewer\""))
            assertTrue("Expected picked cwd in request payload: $lastCreateBody", lastCreateBody!!.contains("/home/jason/projects/gravity-well"))
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun jobEditorSurfacesCronPreviewErrorAndBlocksInvalidSchedules() = runBlocking {
        var postCalls = 0
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.url.encodedPath
                return when {
                    path == "/api/actions/cron/preview" -> {
                        val reqBody = request.body?.utf8().orEmpty()
                        if (reqBody.contains("0 25 * * *")) {
                            MockResponse.Builder()
                                .code(400)
                                .body("""{"error":{"code":"bad_request","message":"Cron value 25 out of range [0..23]","status":400}}""")
                                .build()
                        } else {
                            MockResponse.Builder()
                                .code(200)
                                .body("""{"cron_expr":"0 7 * * *","timezone":"America/New_York","next_runs":["2026-12-01T12:00:00Z"]}""")
                                .build()
                        }
                    }

                    path == "/api/actions/jobs" && request.method == "POST" -> {
                        postCalls += 1
                        MockResponse.Builder().code(201).body("""{"job_id":"job_ok","name":"Valid"}""").build()
                    }

                    else -> MockResponse.Builder().code(200).body("""{"actions_enabled":true,"items":[]}""").build()
                }
            }
        }

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val okHttp = NetworkModule.createOkHttpClient(tokenProvider = { "tok_guard" })
            val actApi = ActionsApi.create(server.url("/"), okHttp)
            val ctrl = ActionsController(host = host, api = actApi, cacheStore = cacheStore, scope = scope)

            ctrl.openNewJobSheet()
            ctrl.updateJobForm {
                it.copy(
                    name = "Nightly Audit",
                    prompt = "Inspect logs",
                    cronExpr = "0 25 * * *",
                )
            }
            awaitCondition { ctrl.state.value.jobForm.cronError?.contains("25 out of range") == true }

            // Cron error disables submit and blocks submitJobForm
            assertFalse(ctrl.state.value.jobForm.canSubmit)
            ctrl.submitJobForm()
            assertEquals(0, postCalls)
            assertTrue(ctrl.state.value.jobForm.errorMessage?.contains("25 out of range") == true)

            // Blank cron also blocks submit
            ctrl.updateJobForm { it.copy(cronExpr = "   ") }
            assertEquals("Cron expression is required.", ctrl.state.value.jobForm.effectiveCronError)
            assertFalse(ctrl.state.value.jobForm.canSubmit)
            ctrl.submitJobForm()
            assertEquals(0, postCalls)

            // Switching to once with blank or invalid runAt blocks submit
            ctrl.updateJobForm { it.copy(triggerType = "once", runAt = "") }
            assertEquals("Run date and time is required.", ctrl.state.value.jobForm.effectiveRunAtError)
            assertFalse(ctrl.state.value.jobForm.canSubmit)
            ctrl.submitJobForm()
            assertEquals(0, postCalls)

            ctrl.updateJobForm { it.copy(runAt = "not-a-timestamp") }
            assertEquals("Enter a valid date and time.", ctrl.state.value.jobForm.effectiveRunAtError)
            assertFalse(ctrl.state.value.jobForm.canSubmit)
            ctrl.submitJobForm()
            assertEquals(0, postCalls)

            // Valid once timestamp re-enables submit
            ctrl.updateJobForm { it.copy(runAt = "2026-12-31T20:00:00Z") }
            assertEquals(null, ctrl.state.value.jobForm.effectiveRunAtError)
            assertTrue(ctrl.state.value.jobForm.canSubmit)
        } finally {
            scope.cancel()
        }
    }
}
