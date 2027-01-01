package us.snakepit.gravitywell.ui.console

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.nio.charset.StandardCharsets
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import us.snakepit.gravitywell.cache.CachedHost
import us.snakepit.gravitywell.cache.GravityWellDbHelper
import us.snakepit.gravitywell.cache.OfflineCacheStore
import us.snakepit.gravitywell.net.NetworkModule
import us.snakepit.gravitywell.net.WsServerFrame
import us.snakepit.gravitywell.theme.DefaultGravityWellColors
import us.snakepit.gravitywell.ui.sessions.SessionSupplementaryApi

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class ConsoleEnginesAndControllerTest {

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
        dbHelper = GravityWellDbHelper(context, File(tempFolder.root, "console_test.db").absolutePath)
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
    fun `stream reducer coalesces thinking, auto-settles on prose, dedupes seq, and tracks swarm workers`() {
        var state = ReducedSessionState(sessionId = "s1")

        // Streaming thought chunks coalesce with isStreaming = true
        state = ConsoleStreamReducer.applyEvent(
            state,
            seq = 1L,
            cursor = 10L,
            type = "agent_thought_chunk",
            ts = "2026-11-23T15:00:01Z",
            payload = Json.parseToJsonElement("""{"text":"Line 1\n"}""").jsonObject,
        )
        state = ConsoleStreamReducer.applyEvent(
            state,
            seq = 2L,
            cursor = 11L,
            type = "agent_thought_chunk",
            ts = "2026-11-23T15:00:02Z",
            payload = Json.parseToJsonElement("""{"text":"Line 2"}""").jsonObject,
        )
        // Replaying seq=2 again MUST be ignored (idempotent cursor replay)
        state = ConsoleStreamReducer.applyEvent(
            state,
            seq = 2L,
            cursor = 11L,
            type = "agent_thought_chunk",
            ts = "2026-11-23T15:00:02Z",
            payload = Json.parseToJsonElement("""{"text":"DUPLICATE"}""").jsonObject,
        )

        val streamingThought = state.ledger.single() as LedgerItem.ThoughtBlock
        assertTrue(streamingThought.isStreaming)
        assertEquals("Line 1\nLine 2", streamingThought.text)
        assertEquals(2, streamingThought.lineCount)

        // Agent message chunk arrives -> settles thought block (isStreaming = false -> auto-collapses!)
        state = ConsoleStreamReducer.applyEvent(
            state,
            seq = 3L,
            cursor = 12L,
            type = "agent_message_chunk",
            ts = "2026-11-23T15:00:03Z",
            payload = Json.parseToJsonElement("""{"text":"Here is the fix."}""").jsonObject,
        )
        val settledThought = state.ledger[0] as LedgerItem.ThoughtBlock
        val activeProse = state.ledger[1] as LedgerItem.AgentProse
        assertFalse("Thought block must settle once agent prose begins", settledThought.isStreaming)
        assertTrue(activeProse.isStreaming)

        // Subagent / swarm tool call populates swarmWorkers strip
        state = ConsoleStreamReducer.applyEvent(
            state,
            seq = 4L,
            cursor = 13L,
            type = "tool_call",
            ts = "2026-11-23T15:00:04Z",
            payload = Json.parseToJsonElement(
                """{"tool_call_id":"tc_swarm_1","title":"delegate: researcher","kind":"subagent","status":"in_progress","raw_input":{"agent":"researcher"}}""",
            ).jsonObject,
        )
        assertEquals(1, state.swarmWorkers.size)
        assertEquals("researcher", state.swarmWorkers.single().label)
        assertTrue(state.swarmWorkers.single().isActive)

        // Tool call update completes worker and attaches unified diff
        state = ConsoleStreamReducer.applyEvent(
            state,
            seq = 5L,
            cursor = 14L,
            type = "tool_call_update",
            ts = "2026-11-23T15:00:05Z",
            payload = Json.parseToJsonElement(
                """{"tool_call_id":"tc_swarm_1","status":"completed","raw_output":{"status":"ok"},"diff":"--- a/auth.py\n+++ b/auth.py\n@@ -1,1 +1,1 @@\n-allow = True\n+allow = hmac.compare_digest(a, b)"}""",
            ).jsonObject,
        )
        assertFalse(state.swarmWorkers.single().isActive)
        val toolBlock = state.ledger.last() as LedgerItem.ToolCallBlock
        val toolDiff = toolBlock.parsedDiff
        assertNotNull(toolDiff)
        assertEquals("auth.py", toolDiff!!.filePath)
        assertEquals(1, toolDiff.addedCount)
        assertEquals(1, toolDiff.removedCount)
    }

    @Test
    fun `stream reducer parses user attachment labels with fallback order and distinct merge`() {
        var state = ReducedSessionState(sessionId = "s_att")
        state = ConsoleStreamReducer.applyEvent(
            state,
            seq = 1L,
            cursor = 1L,
            type = "user_message_chunk",
            ts = "2026-11-23T15:05:00Z",
            payload = Json.parseToJsonElement(
                """{"text":"Inspect ","attachments":[{"filename":"shot.png","name":"ignored"},{"name":"notes.txt"},{"label":"doc.pdf"},{"attachment_id":"att_1234567890abcdef"}]}""",
            ).jsonObject,
        )
        state = ConsoleStreamReducer.applyEvent(
            state,
            seq = 2L,
            cursor = 2L,
            type = "user_message_chunk",
            ts = "2026-11-23T15:05:00Z",
            payload = Json.parseToJsonElement(
                """{"text":"these","attachments":[{"filename":"shot.png"},{"attachment_id":"att_extra"}]}""",
            ).jsonObject,
        )
        val userTurn = state.ledger.single() as LedgerItem.UserTurn
        assertEquals("Inspect these", userTurn.text)
        assertEquals(
            listOf("shot.png", "notes.txt", "doc.pdf", "att_1234567890abcdef", "att_extra"),
            userTurn.attachmentLabels,
        )
    }

    @Test
    fun `diff engine parses unified and before-after hunks with word-level LCS spans`() {
        val rawUnified = """
            --- a/gateway/auth.py
            +++ b/gateway/auth.py
            @@ -10,2 +10,2 @@
             import hmac
            -return token == expected
            +return hmac.compare_digest(token, expected)
        """.trimIndent()

        val parsed = DiffEngine.parseUnifiedDiff(rawUnified)
        assertNotNull(parsed)
        assertEquals("gateway/auth.py", parsed!!.filePath)
        val lines = parsed.hunks.single().lines
        assertEquals(DiffLineKind.HUNK_HEADER, lines[0].kind)
        assertEquals(DiffLineKind.CONTEXT, lines[1].kind)
        assertEquals(10, lines[1].oldLineNumber)
        assertEquals(10, lines[1].newLineNumber)

        val remLine = lines[2]
        val addLine = lines[3]
        assertEquals(DiffLineKind.REMOVED, remLine.kind)
        assertEquals(11, remLine.oldLineNumber)
        assertNull(remLine.newLineNumber)
        assertEquals(DiffLineKind.ADDED, addLine.kind)
        assertNull(addLine.oldLineNumber)
        assertEquals(11, addLine.newLineNumber)

        // Word-level spans highlight removed `== ` vs added `hmac.compare_digest(..., )`
        val remSpans = remLine.wordSpans
        val addSpans = addLine.wordSpans
        assertNotNull(remSpans)
        assertNotNull(addSpans)
        assertTrue(remSpans!!.any { it is WordDiffSpan.Unchanged && it.text.contains("return") })
        assertTrue(remSpans.any { it is WordDiffSpan.Removed })
        assertTrue(addSpans!!.any { it is WordDiffSpan.Added && it.text.contains("compare_digest") })
    }

    @Test
    fun `markdown parser handles streaming unclosed code fences, tables, lists, and inline styles`() {
        val streamingMd = """
            # Vernier Telemetry
            Check `gateway/auth.py` and **hmac** [docs](https://example.com).

            | Col A | Col B |
            | --- | --- |
            | 10 | 20 |

            - First item
            - Second item

            ```kotlin
            fun verify(): Boolean {
                return true
        """.trimIndent()

        val blocks = ConsoleMarkdownParser.parseBlocks(streamingMd)
        assertTrue(blocks[0] is MarkdownBlock.Heading)
        assertTrue(blocks[1] is MarkdownBlock.Paragraph)
        val table = blocks[2] as MarkdownBlock.Table
        assertEquals(listOf("Col A", "Col B"), table.headers)
        assertEquals(listOf(listOf("10", "20")), table.rows)
        val list = blocks[3] as MarkdownBlock.ListBlock
        assertEquals(2, list.items.size)
        val fence = blocks[4] as MarkdownBlock.CodeFence
        assertEquals("kotlin", fence.language)
        assertFalse("Unclosed streaming fence must mark isClosed=false", fence.isClosed)
        assertTrue(fence.code.contains("fun verify()"))

        val inline = ConsoleMarkdownParser.parseInline("Use `code` and **bold**", DefaultGravityWellColors)
        assertTrue(inline.text.contains("code"))
        assertTrue(inline.text.contains("bold"))

        // Multi-line loose ordered lists preserve numbering and clickable http(s) links
        val reportMd = """
            # Daily Tech News Roundup

            1. **Story One**
            Two sentence summary here.
            **Source:** [Ars Technica](https://arstechnica.com/example)

            2. **Story Two**
            Another summary with **[nested link](https://example.org/news)**.
        """.trimIndent()
        val reportBlocks = ConsoleMarkdownParser.parseBlocks(reportMd)
        assertEquals(3, reportBlocks.size)
        val firstList = reportBlocks[1] as MarkdownBlock.ListBlock
        assertTrue(firstList.ordered)
        assertEquals(1, firstList.startNumber)
        assertEquals(1, firstList.items.size)
        assertTrue(firstList.items[0].contains("Two sentence summary here."))
        assertTrue(firstList.items[0].contains("[Ars Technica](https://arstechnica.com/example)"))
        val secondList = reportBlocks[2] as MarkdownBlock.ListBlock
        assertTrue(secondList.ordered)
        assertEquals(2, secondList.startNumber)

        val linked = ConsoleMarkdownParser.parseInline(
            "**Source:** [Ars Technica](https://arstechnica.com/example) and [bad](javascript:alert(1))",
            DefaultGravityWellColors,
        )
        val linkAnnotations = linked.getLinkAnnotations(0, linked.length)
        assertEquals(1, linkAnnotations.size)
        assertEquals(
            "https://arstechnica.com/example",
            (linkAnnotations[0].item as androidx.compose.ui.text.LinkAnnotation.Url).url,
        )
    }

    @Test
    fun `at-file tokenizer and magic-byte attachment sniffer enforce bounds and header signatures`() {
        // @file mention detection ignores emails and replaces cleanly
        assertNull(ComposerAutocompleteHelper.detectAtMention("contact jason@example.com", 25))
        val mention = ComposerAutocompleteHelper.detectAtMention("Inspect @gatew please", 14)
        assertNotNull(mention)
        assertEquals("gatew", mention!!.query)
        val (replaced, newCursor) = ComposerAutocompleteHelper.applyAtMentionReplacement(
            "Inspect @gatew please",
            mention,
            "gateway/auth.py",
        )
        assertEquals("Inspect @gateway/auth.py  please", replaced)
        assertEquals("Inspect @gateway/auth.py ".length, newCursor)

        // Slash command filter
        val slash = ComposerAutocompleteHelper.filterSlashCommands("/pl", forceShowSlashBar = false, available = emptyList())
        assertEquals(listOf("plan"), slash.map { it.name })

        // Magic-byte attachment sniffer: valid PNG
        val pngHeader = byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x00, 0x00, 0x00, 0x0D,
        )
        val validPng = AttachmentSniffer.sniffAndValidate(pngHeader, "shot.png", "image/png")
        assertTrue(validPng is SniffedAttachmentResult.Valid)
        assertEquals("image/png", (validPng as SniffedAttachmentResult.Valid).mimeType)

        // Mismatched text disguised as .png -> 415
        val fakePng = AttachmentSniffer.sniffAndValidate("not a png".toByteArray(), "fake.png", "image/png")
        assertTrue(fakePng is SniffedAttachmentResult.Rejected)
        assertEquals(415, (fakePng as SniffedAttachmentResult.Rejected).status)

        // ELF executable disguised as .txt -> 415
        val elfBytes = byteArrayOf(0x7F, 0x45, 0x4C, 0x46, 0x02, 0x01)
        val rejectedElf = AttachmentSniffer.sniffAndValidate(elfBytes, "notes.txt", "text/plain")
        assertTrue(rejectedElf is SniffedAttachmentResult.Rejected)
        assertEquals(415, (rejectedElf as SniffedAttachmentResult.Rejected).status)

        // > 10 MiB pre-check -> 413
        val tooBig = AttachmentSniffer.validateSizeOnly(AttachmentSniffer.MAX_ATTACHMENT_BYTES + 1L)
        assertNotNull(tooBig)
        assertEquals(413, tooBig!!.status)
    }

    @Test
    fun `console controller preserves composer draft on Send Now and resolves permissions questions and artifacts`() = runBlocking {
        val requests = CopyOnWriteArrayList<Pair<String, String>>() // method + path with query
        val postedBodies = CopyOnWriteArrayList<Pair<String, String>>()

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.url.encodedPath
                val bodyUtf8 = request.body?.utf8().orEmpty()
                requests += (request.method to request.target)
                if (request.method == "POST" || request.method == "PATCH") {
                    postedBodies += (path to bodyUtf8)
                }

                return when {
                    path == "/api/sessions/sess_live" && request.method == "GET" -> {
                        MockResponse.Builder().code(200).body(
                            """{
                              "session_id":"sess_live",
                              "title":"Console Spec",
                              "title_source":"acp",
                              "cwd":"/home/jason/projects/gravity-well",
                              "status":"awaiting_approval",
                              "is_live":true,
                              "sandbox":true,
                              "usage":{"used":8709,"size":1048576},
                              "pending_permissions":[{
                                "request_id":"perm_1",
                                "tool_call":{"kind":"execute","rawInput":{"CommandLine":"pytest -q"}},
                                "options":[{"optionId":"allow-once","name":"Allow Once","kind":"allow_once"},{"optionId":"allow-always","name":"Allow Always","kind":"allow_always"}]
                              }],
                              "pending_questions":[{
                                "request_id":"qst_1",
                                "mode":"form",
                                "message":"Pick target lane",
                                "requested_schema":{
                                  "type":"object",
                                  "required":["q_0"],
                                  "properties":{"q_0":{"type":"string","title":"Lane","enum":["alpha","beta"],"enumNames":["Alpha Lane","Beta Lane"]}}
                                }
                              }],
                              "queued_followups":[{"item_id":"q_99","position":0,"text":"Run lint after","attachment_ids":[],"status":"queued"}],
                              "cursor":20,
                              "seq":3,
                              "updated_at":"2026-11-23T15:00:00Z"
                            }""",
                        ).build()
                    }

                    path == "/api/sessions/sess_live/events" -> {
                        MockResponse.Builder().code(200).body(
                            """{"session_id":"sess_live","after":0,"min_cursor_retained":1,"latest_cursor":20,"truncated":false,"events":[]}""",
                        ).build()
                    }

                    path == "/api/sessions/sess_live/queue" && request.method == "GET" -> {
                        MockResponse.Builder().code(200).body(
                            """{"items":[{"item_id":"q_99","position":0,"text":"Run lint after","attachment_ids":[],"status":"queued"}],"paused":false}""",
                        ).build()
                    }

                    path == "/api/sessions/sess_live/queue/q_99/send-now" -> {
                        MockResponse.Builder().code(202).body("""{"status":"interrupting","session_id":"sess_live","item_id":"q_99"}""").build()
                    }

                    path == "/api/sessions/sess_live/permissions/perm_1" -> {
                        MockResponse.Builder().code(200).body("""{"request_id":"perm_1","resolved":true,"option_id":"allow-once"}""").build()
                    }

                    path == "/api/sessions/sess_live/questions/qst_1" -> {
                        MockResponse.Builder().code(200).body("""{"request_id":"qst_1","resolved":true,"action":"accept"}""").build()
                    }

                    path == "/api/sessions/sess_live/files" -> {
                        MockResponse.Builder().code(200).body(
                            """{"items":[{"path":"gateway/auth.py","root":"/home/jason/projects/gravity-well","size_bytes":2048}]}""",
                        ).build()
                    }

                    path == "/api/sessions/sess_live/attachments" -> {
                        MockResponse.Builder().code(201).body(
                            """{"attachment_id":"att_0123456789abcdef","filename":"note.md","mime_type":"text/markdown","size_bytes":12,"sha256":"abc"}""",
                        ).build()
                    }

                    path == "/api/sessions/sess_live/artifacts" -> {
                        MockResponse.Builder().code(200).body(
                            """{"session_id":"sess_live","items":[{"path":"logs/transcript.jsonl","size_bytes":128,"mime_type":"application/x-ndjson","modified_at":"2026-11-23T15:00:00Z"}]}""",
                        ).build()
                    }

                    path == "/api/sessions/sess_live/artifacts/logs/transcript.jsonl" -> {
                        MockResponse.Builder()
                            .code(200)
                            .addHeader("Content-Type", "application/x-ndjson; charset=utf-8")
                            .body("""{"line":"token=[REDACTED]"}""")
                            .build()
                    }

                    path == "/api/sessions/sess_live/prompt" -> {
                        MockResponse.Builder().code(202).body(
                            """{"status":"started","session_id":"sess_live","turn_id":"turn_1"}""",
                        ).build()
                    }

                    else -> MockResponse.Builder().code(404).body("""{"error":{"code":"not_found","message":"Not found: $path","status":404}}""").build()
                }
            }
        }
        server.start()

        val host = CachedHost(
            hostId = "h1",
            label = "aurora",
            baseUrl = server.url("/").toString(),
            defaultCwd = "/home/jason/projects/gravity-well",
            isActive = true,
            createdAt = "2026-11-23T14:00:00Z",
            lastVerifiedAt = "2026-11-23T14:00:00Z",
        )
        cacheStore.upsertHost(host)

        val okHttp = NetworkModule.createOkHttpClient(tokenProvider = { "gw_tok_live" })
        val gwApi = NetworkModule.createGatewayApi(server.url("/"), okHttp)
        val suppApi = SessionSupplementaryApi.create(server.url("/"), okHttp)

        val ctrl = SessionConsoleController(
            host = host,
            sessionId = "sess_live",
            baseUrl = server.url("/"),
            okHttpClient = okHttp,
            gatewayApi = gwApi,
            supplementaryApi = suppApi,
            cacheStore = cacheStore,
            scope = scope,
            fileSearchDebounceMs = 0L,
        )

        ctrl.syncWithGateway()
        awaitCondition { ctrl.state.value.session.pendingPermissions.size == 1 }

        // User types unsent draft with @file trigger
        val unsentDraft = "Half-written composer note @auth"
        ctrl.updateDraft(unsentDraft, unsentDraft.length)
        awaitCondition { ctrl.state.value.atFileCandidates.isNotEmpty() }
        assertEquals("gateway/auth.py", ctrl.state.value.atFileCandidates.single().path)
        assertEquals(unsentDraft, cacheStore.getComposerDraft("h1", "sess_live")?.draftText)

        // D6 CRITICAL INVARIANT: Tapping Send Now on queued follow-up MUST NOT touch composer draft!
        ctrl.sendQueueItemNow("q_99", interrupt = true)
        awaitCondition { postedBodies.any { it.first == "/api/sessions/sess_live/queue/q_99/send-now" } }
        assertEquals(
            "Send Now must preserve in-memory composer draftText",
            unsentDraft,
            ctrl.state.value.draftText,
        )
        assertEquals(
            "Send Now must preserve SQLite composer_drafts entry",
            unsentDraft,
            cacheStore.getComposerDraft("h1", "sess_live")?.draftText,
        )

        // Permission Gate resolution
        ctrl.resolvePermission("perm_1", decision = "allow_once", optionId = "allow-once")
        awaitCondition { ctrl.state.value.session.pendingPermissions.isEmpty() }

        // Question Broker resolution preserving exact q_0 schema key
        ctrl.updateQuestionDraftAnswer("qst_1", "q_0", "beta")
        ctrl.resolveQuestion("qst_1", action = "accept")
        awaitCondition { ctrl.state.value.session.pendingQuestions.isEmpty() }
        val qstBody = postedBodies.first { it.first == "/api/sessions/sess_live/questions/qst_1" }.second
        val qstJson = Json.parseToJsonElement(qstBody).jsonObject
        assertEquals("accept", qstJson["action"]!!.jsonPrimitive.content)
        assertEquals("beta", qstJson["answers"]!!.jsonObject["q_0"]!!.jsonPrimitive.content)

        // Magic-byte valid Markdown attachment upload + prompt submit clears draft
        ctrl.attachFileBytes("note.md", "text/markdown", "# Heading\nBody".toByteArray(StandardCharsets.UTF_8))
        awaitCondition { ctrl.state.value.draftAttachments.singleOrNull()?.state == AttachmentUploadState.READY }

        ctrl.submitComposerPrompt()
        awaitCondition { ctrl.state.value.draftText.isEmpty() && !ctrl.state.value.isSubmittingPrompt }
        assertNull("Submitting composer prompt clears SQLite draft", cacheStore.getComposerDraft("h1", "sess_live"))

        // brain/ Artifacts listing & redacted text viewer
        ctrl.openArtifactsSheet()
        awaitCondition { ctrl.state.value.artifacts.size == 1 }
        ctrl.openArtifactItem(ctrl.state.value.artifacts.single())
        awaitCondition { ctrl.state.value.selectedArtifact != null }
        assertTrue(ctrl.state.value.selectedArtifact!!.isSecretRedactedText)
        assertTrue(ctrl.state.value.selectedArtifact!!.textContent!!.contains("[REDACTED]"))

        // WS resync_required sets RESYNCED indicator
        ctrl.onWebSocketFrame(WsServerFrame.ResyncRequired(after = 2L, minCursorRetained = 15L, latestCursor = 20L))
        assertEquals(ConsoleStreamIndicator.RESYNCED, ctrl.state.value.streamIndicator)
    }

    @Test
    fun `required boolean question field is submittable via defaultValue and syncWithGateway prunes stale approvals with 2000 event catchup`() = runBlocking {
        val boolSchema = Json.parseToJsonElement(
            """{
              "type":"object",
              "required":["q_confirm"],
              "properties":{
                "q_confirm":{"type":"boolean","title":"Proceed?","default":false}
              }
            }""",
        ).jsonObject
        val parsedFields = QuestionSchemaParser.parseFields(boolSchema)
        assertTrue(
            "Required BooleanField must be submittable without toggling twice",
            QuestionSchemaParser.areRequiredAnswersSatisfied(parsedFields, emptyMap()),
        )
        val builtPayload = QuestionSchemaParser.buildAnswersPayload(parsedFields, emptyMap())
        assertEquals("false", builtPayload["q_confirm"]!!.jsonPrimitive.content)

        // ACP/MCP titled single-select (oneOf) + multi-select (type=array, items.anyOf) + optional write-in
        val v2Schema = Json.parseToJsonElement(
            """{
              "type":"object",
              "properties":{
                "q_0":{
                  "type":"string",
                  "title":"Primary database",
                  "oneOf":[
                    {"const":"opt_pg","title":"(Recommended) PostgreSQL"},
                    {"const":"opt_sqlite","title":"SQLite"}
                  ]
                },
                "q_0_other":{
                  "type":"string",
                  "title":"Other (write-in)"
                },
                "q_1":{
                  "type":"array",
                  "title":"Features",
                  "items":{
                    "anyOf":[
                      {"const":"feat_cache","title":"Redis Cache"},
                      {"const":"feat_audit","title":"Audit Logs"}
                    ]
                  }
                }
              }
            }""",
        ).jsonObject
        val v2Fields = QuestionSchemaParser.parseFields(v2Schema)
        assertEquals(3, v2Fields.size)
        val q0Field = v2Fields[0] as QuestionFieldSpec.EnumSelect
        assertEquals(listOf("opt_pg" to "(Recommended) PostgreSQL", "opt_sqlite" to "SQLite"), q0Field.options)
        val q1Field = v2Fields[2] as QuestionFieldSpec.MultiEnumSelect
        assertEquals(listOf("feat_cache" to "Redis Cache", "feat_audit" to "Audit Logs"), q1Field.options)

        val multi1 = QuestionSchemaParser.toggleMultiSelectOption(null, "feat_audit", q1Field.options)
        val multi2 = QuestionSchemaParser.toggleMultiSelectOption(multi1, "feat_cache", q1Field.options)
        val v2Payload = QuestionSchemaParser.buildAnswersPayload(
            v2Fields,
            mapOf("q_0" to "opt_pg", "q_0_other" to "", "q_1" to multi2),
        )
        assertEquals("opt_pg", v2Payload["q_0"]!!.jsonPrimitive.content)
        assertFalse("Untouched optional write-in must be omitted", v2Payload.containsKey("q_0_other"))
        val q1Arr = v2Payload["q_1"] as kotlinx.serialization.json.JsonArray
        assertEquals(listOf("feat_cache", "feat_audit"), q1Arr.map { it.jsonPrimitive.content })

        // Per-field QuestionSchemaParser.validateAnswers messages & areRequiredAnswersSatisfied parity
        val validationSchema = Json.parseToJsonElement(
            """{
              "type":"object",
              "required":["service","env","regions","retries","threshold"],
              "properties":{
                "service":{"type":"string","title":"Service Name"},
                "env":{"type":"string","title":"Environment","enum":["staging","prod"]},
                "regions":{
                  "type":"array",
                  "title":"Regions",
                  "minItems":2,
                  "maxItems":2,
                  "items":{"type":"string","enum":["us-east","eu-west","ap-south"]}
                },
                "retries":{"type":"integer","title":"Max Retries"},
                "threshold":{"type":"number","title":"Error Threshold"},
                "optional_count":{"type":"integer","title":"Optional Count"}
              }
            }""",
        ).jsonObject
        val validationFields = QuestionSchemaParser.parseFields(validationSchema)
        val initialErrors = QuestionSchemaParser.validateAnswers(validationFields, emptyMap())
        assertEquals("This field is required.", initialErrors["service"])
        assertEquals("Select an option.", initialErrors["env"])
        assertEquals("Select at least 2 options.", initialErrors["regions"])
        assertEquals("This field is required.", initialErrors["retries"])
        assertEquals("This field is required.", initialErrors["threshold"])
        assertNull("Untouched optional integer must not fail validation", initialErrors["optional_count"])
        assertFalse(QuestionSchemaParser.areRequiredAnswersSatisfied(validationFields, emptyMap()))

        val regionsSpec = validationFields.first { it.key == "regions" } as QuestionFieldSpec.MultiEnumSelect
        val threeRegions = QuestionSchemaParser.toggleMultiSelectOption(
            QuestionSchemaParser.toggleMultiSelectOption(
                QuestionSchemaParser.toggleMultiSelectOption(null, "us-east", regionsSpec.options),
                "eu-west",
                regionsSpec.options,
            ),
            "ap-south",
            regionsSpec.options,
        )
        val badTypeDrafts = mapOf(
            "service" to "api",
            "env" to "staging",
            "regions" to threeRegions,
            "retries" to "2.5",
            "threshold" to "not-a-number",
            "optional_count" to "1.2",
        )
        val badTypeErrors = QuestionSchemaParser.validateAnswers(validationFields, badTypeDrafts)
        assertNull(badTypeErrors["service"])
        assertNull(badTypeErrors["env"])
        assertEquals("Select at most 2 options.", badTypeErrors["regions"])
        assertEquals("Enter a whole number.", badTypeErrors["retries"])
        assertEquals("Enter a valid number.", badTypeErrors["threshold"])
        assertEquals("Enter a whole number.", badTypeErrors["optional_count"])
        assertFalse(QuestionSchemaParser.areRequiredAnswersSatisfied(validationFields, badTypeDrafts))

        val twoRegions = QuestionSchemaParser.toggleMultiSelectOption(
            QuestionSchemaParser.toggleMultiSelectOption(null, "us-east", regionsSpec.options),
            "eu-west",
            regionsSpec.options,
        )
        val validDrafts = mapOf(
            "service" to "api",
            "env" to "prod",
            "regions" to twoRegions,
            "retries" to "3",
            "threshold" to "0.05",
        )
        assertTrue(QuestionSchemaParser.validateAnswers(validationFields, validDrafts).isEmpty())
        assertTrue(QuestionSchemaParser.areRequiredAnswersSatisfied(validationFields, validDrafts))

        val observedEventsQueries = CopyOnWriteArrayList<String>()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.url.encodedPath
                return when {
                    path == "/api/sessions/sess_resync" -> MockResponse.Builder().code(200).body(
                        """{
                          "session_id":"sess_resync",
                          "title":"Resync Session",
                          "title_source":"acp",
                          "cwd":"/home/jason/projects/gravity-well",
                          "status":"idle",
                          "is_live":true,
                          "pending_permissions":[],
                          "pending_questions":[],
                          "queued_followups":[],
                          "cursor":2500,
                          "seq":2500,
                          "updated_at":"2026-11-23T16:00:00Z"
                        }""",
                    ).build()
                    path == "/api/sessions/sess_resync/events" -> {
                        observedEventsQueries += request.target
                        val after = request.url.queryParameter("after")?.toLongOrNull() ?: 0L
                        if (after > 0L) {
                            MockResponse.Builder().code(200).body(
                                """{"session_id":"sess_resync","after":$after,"min_cursor_retained":501,"latest_cursor":2500,"truncated":true,"events":[]}""",
                            ).build()
                        } else {
                            MockResponse.Builder().code(200).body(
                                """{"session_id":"sess_resync","after":0,"min_cursor_retained":501,"latest_cursor":2500,"truncated":false,"events":[{"cursor":2500,"seq":2500,"type":"agent_message_chunk","ts":"2026-11-23T16:00:00Z","payload":{"text":"Caught up 2000"}}]}""",
                            ).build()
                        }
                    }
                    path == "/api/sessions/sess_resync/queue" -> MockResponse.Builder().code(200).body(
                        """{"items":[],"paused":false}""",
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
            defaultCwd = "/home/jason/projects/gravity-well",
            isActive = true,
            createdAt = "2026-11-23T14:00:00Z",
            lastVerifiedAt = "2026-11-23T14:00:00Z",
        )
        cacheStore.upsertHost(host)
        cacheStore.upsertSession(
            us.snakepit.gravitywell.cache.CachedSession(
                hostId = "h1",
                sessionId = "sess_resync",
                title = "Resync Session",
                cwd = "/home/jason/projects/gravity-well",
                status = "awaiting_approval",
                isLive = true,
                lastCursor = 10L,
                lastSeq = 10L,
                updatedAt = "2026-11-23T15:00:00Z",
            ),
        )
        cacheStore.insertSessionEvent(
            us.snakepit.gravitywell.cache.CachedSessionEvent(
                hostId = "h1",
                sessionId = "sess_resync",
                seq = 10L,
                cursor = 10L,
                eventType = "user_message_chunk",
                payloadJson = """{"text":"old"}""",
                ts = "2026-11-23T15:00:00Z",
            ),
        )
        cacheStore.upsertPendingApproval(
            us.snakepit.gravitywell.cache.CachedPendingApproval(
                hostId = "h1",
                sessionId = "sess_resync",
                requestId = "stale_perm_99",
                kind = "permission",
                title = "Stale Gate",
                payloadJson = "{}",
                createdAt = "2026-11-23T15:00:00Z",
            ),
        )

        val okHttp = NetworkModule.createOkHttpClient(tokenProvider = { "gw_tok_resync" })
        val gwApi = NetworkModule.createGatewayApi(server.url("/"), okHttp)
        val suppApi = SessionSupplementaryApi.create(server.url("/"), okHttp)
        val ctrl = SessionConsoleController(
            host = host,
            sessionId = "sess_resync",
            baseUrl = server.url("/"),
            okHttpClient = okHttp,
            gatewayApi = gwApi,
            supplementaryApi = suppApi,
            cacheStore = cacheStore,
            scope = scope,
        )

        ctrl.syncWithGateway()
        awaitCondition { ctrl.state.value.streamIndicator == ConsoleStreamIndicator.RESYNCED }

        assertTrue(
            "Truncated catch-up must request limit=2000, got $observedEventsQueries",
            observedEventsQueries.any { it.contains("after=0") && it.contains("limit=2000") },
        )
        assertTrue(
            "Stale pending_approvals must be pruned when absent from snapshot",
            cacheStore.listPendingApprovals("h1", "sess_resync").isEmpty(),
        )
    }

    @Test
    fun `stream reducer parses and deduplicates attachment labels on user_message_chunk`() {
        var state = ReducedSessionState(sessionId = "s_att")
        state = ConsoleStreamReducer.applyEvent(
            state,
            seq = 1L,
            cursor = 1L,
            type = "user_message_chunk",
            ts = "2026-11-23T15:10:00Z",
            payload = Json.parseToJsonElement(
                """{"text":"Inspect files","attachments":[{"filename":"a.png"},{"name":"b.txt"},{"label":"c.md"},{"attachment_id":"att_1234567890abcdef"},{"filename":"a.png"}]}""",
            ).jsonObject,
        )
        state = ConsoleStreamReducer.applyEvent(
            state,
            seq = 2L,
            cursor = 2L,
            type = "user_message_chunk",
            ts = "2026-11-23T15:10:00Z",
            payload = Json.parseToJsonElement(
                """{"text":" please","attachments":[{"attachment_id":"att_1234567890abcdef"},{"filename":"d.log"}]}""",
            ).jsonObject,
        )

        val turn = state.ledger.single() as LedgerItem.UserTurn
        assertEquals("Inspect files please", turn.text)
        assertEquals(
            listOf("a.png", "b.txt", "c.md", "att_1234567890abcdef", "d.log"),
            turn.attachmentLabels,
        )
    }

    @Test
    fun `mergeSnapshot ignores stale cursor overwrite on volatile status gates and queue`() {
        val current = ReducedSessionState(
            sessionId = "s_guard",
            title = "Live",
            status = "running",
            isLive = true,
            lastCursor = 50L,
            lastSeq = 10L,
        )
        val stale = us.snakepit.gravitywell.net.SessionSnapshotDto(
            sessionId = "s_guard",
            title = "Live",
            status = "idle",
            isLive = false,
            cursor = 40L,
            seq = 8L,
        )
        val afterStale = ConsoleStreamReducer.mergeSnapshot(current, stale)
        assertEquals("running", afterStale.status)
        assertTrue(afterStale.isLive)
        assertEquals(50L, afterStale.lastCursor)

        val newer = stale.copy(status = "idle", isLive = false, cursor = 55L, seq = 11L)
        val afterNewer = ConsoleStreamReducer.mergeSnapshot(afterStale, newer)
        assertEquals("idle", afterNewer.status)
        assertFalse(afterNewer.isLive)
        assertEquals(55L, afterNewer.lastCursor)
    }

    @Test
    fun `resumed session recovers from gateway cursor and seq reset and displays new user prompt and reply`() = runBlocking {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.url.encodedPath
                return when {
                    path == "/api/sessions/sess_resumed" && request.method == "GET" -> MockResponse.Builder().code(200).body(
                        """{
                          "session_id":"sess_resumed",
                          "title":"Resumed Chat",
                          "title_source":"acp",
                          "cwd":"/home/jason/projects/gravity-well",
                          "status":"idle",
                          "is_live":true,
                          "pending_permissions":[],
                          "pending_questions":[],
                          "queued_followups":[],
                          "cursor":2,
                          "seq":1,
                          "updated_at":"2026-11-26T18:51:35Z"
                        }""",
                    ).build()
                    path == "/api/sessions/sess_resumed/events" -> {
                        val after = request.url.queryParameter("after")?.toLongOrNull() ?: 0L
                        if (after > 2L) {
                            // Even an unpatched server returning truncated=false with latest_cursor < after MUST trigger reset!
                            MockResponse.Builder().code(200).body(
                                """{"session_id":"sess_resumed","after":$after,"min_cursor_retained":2,"latest_cursor":2,"truncated":false,"events":[]}""",
                            ).build()
                        } else {
                            MockResponse.Builder().code(200).body(
                                """{"session_id":"sess_resumed","after":0,"min_cursor_retained":2,"latest_cursor":2,"truncated":false,"events":[{"cursor":2,"seq":1,"type":"session_started","ts":"2026-11-26T18:51:35Z","payload":{}}]}""",
                            ).build()
                        }
                    }
                    path == "/api/sessions/sess_resumed/queue" -> MockResponse.Builder().code(200).body(
                        """{"items":[],"paused":false}""",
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
            defaultCwd = "/home/jason/projects/gravity-well",
            lastCursor = 6255L,
            isActive = true,
            createdAt = "2026-11-25T14:00:00Z",
            lastVerifiedAt = "2026-11-25T14:00:00Z",
        )
        cacheStore.upsertHost(host)
        cacheStore.upsertSession(
            us.snakepit.gravitywell.cache.CachedSession(
                hostId = "h1",
                sessionId = "sess_resumed",
                title = "Resumed Chat",
                cwd = "/home/jason/projects/gravity-well",
                status = "closed",
                isLive = false,
                lastCursor = 6255L,
                lastSeq = 300L,
                updatedAt = "2026-11-25T18:28:49Z",
            ),
        )
        cacheStore.insertSessionEvents(
            listOf(
                us.snakepit.gravitywell.cache.CachedSessionEvent(
                    hostId = "h1",
                    sessionId = "sess_resumed",
                    seq = 299L,
                    cursor = 6254L,
                    eventType = "user_message_chunk",
                    payloadJson = """{"text":"Old pre-restart message"}""",
                    ts = "2026-11-25T18:28:00Z",
                ),
                us.snakepit.gravitywell.cache.CachedSessionEvent(
                    hostId = "h1",
                    sessionId = "sess_resumed",
                    seq = 300L,
                    cursor = 6255L,
                    eventType = "session_closed",
                    payloadJson = """{"exit_code":0,"reason":"closed"}""",
                    ts = "2026-11-25T18:28:49Z",
                ),
            ),
        )

        val okHttp = NetworkModule.createOkHttpClient(tokenProvider = { "gw_tok_resumed" })
        val gwApi = NetworkModule.createGatewayApi(server.url("/"), okHttp)
        val suppApi = SessionSupplementaryApi.create(server.url("/"), okHttp)
        val ctrl = SessionConsoleController(
            host = host,
            sessionId = "sess_resumed",
            baseUrl = server.url("/"),
            okHttpClient = okHttp,
            gatewayApi = gwApi,
            supplementaryApi = suppApi,
            cacheStore = cacheStore,
            scope = scope,
        )

        // Hydrated from stale cache before sync
        assertEquals(300L, ctrl.state.value.session.lastSeq)
        assertEquals(6255L, ctrl.state.value.session.lastCursor)

        // Sync detects cursor/seq reset and re-anchors to server epoch (seq=1, cursor=2, isLive=true)
        ctrl.syncWithGateway()
        awaitCondition { ctrl.state.value.session.isLive && ctrl.state.value.session.lastSeq == 1L }
        assertEquals(2L, ctrl.state.value.session.lastCursor)
        assertEquals(1L, cacheStore.getSession("h1", "sess_resumed")?.lastSeq)
        assertEquals(2L, cacheStore.getSession("h1", "sess_resumed")?.lastCursor)

        // New WS events after user sends a message MUST appear in the timeline!
        ctrl.onWebSocketFrame(
            WsServerFrame.Event(
                cursor = 3L,
                seq = 2L,
                sessionId = "sess_resumed",
                type = "user_message_chunk",
                ts = "2026-11-26T18:52:30Z",
                payload = Json.parseToJsonElement("""{"text":"Hello after resume"}""").jsonObject,
            ),
        )
        ctrl.onWebSocketFrame(
            WsServerFrame.Event(
                cursor = 4L,
                seq = 3L,
                sessionId = "sess_resumed",
                type = "agent_message_chunk",
                ts = "2026-11-26T18:52:31Z",
                payload = Json.parseToJsonElement("""{"text":"I am back!"}""").jsonObject,
            ),
        )

        val userTurns = ctrl.state.value.session.ledger.filterIsInstance<LedgerItem.UserTurn>()
        val agentTurns = ctrl.state.value.session.ledger.filterIsInstance<LedgerItem.AgentProse>()
        assertEquals(listOf("Hello after resume"), userTurns.map { it.text })
        assertEquals(listOf("I am back!"), agentTurns.map { it.text })
    }

    @Test
    fun `live ws event recovers from unannounced server seq reset while console is open`() = runBlocking {
        server.start()
        val host = CachedHost(
            hostId = "h1",
            label = "aurora",
            baseUrl = server.url("/").toString(),
            defaultCwd = "/home/jason/projects/gravity-well",
            lastCursor = 500L,
            isActive = true,
            createdAt = "2026-11-25T14:00:00Z",
            lastVerifiedAt = "2026-11-25T14:00:00Z",
        )
        cacheStore.upsertHost(host)
        cacheStore.upsertSession(
            us.snakepit.gravitywell.cache.CachedSession(
                hostId = "h1",
                sessionId = "sess_live_reset",
                title = "Open Chat",
                cwd = "/home/jason/projects/gravity-well",
                status = "closed",
                isLive = false,
                lastCursor = 500L,
                lastSeq = 10L,
                updatedAt = "2026-11-25T18:00:00Z",
            ),
        )
        cacheStore.insertSessionEvents(
            listOf(
                us.snakepit.gravitywell.cache.CachedSessionEvent(
                    hostId = "h1",
                    sessionId = "sess_live_reset",
                    seq = 2L,
                    cursor = 490L,
                    eventType = "user_message_chunk",
                    payloadJson = """{"text":"Old turn"}""",
                    ts = "2026-11-25T17:59:00Z",
                ),
                us.snakepit.gravitywell.cache.CachedSessionEvent(
                    hostId = "h1",
                    sessionId = "sess_live_reset",
                    seq = 10L,
                    cursor = 500L,
                    eventType = "session_closed",
                    payloadJson = """{"exit_code":0,"reason":"closed"}""",
                    ts = "2026-11-25T18:00:00Z",
                ),
            ),
        )

        val okHttp = NetworkModule.createOkHttpClient(tokenProvider = { "gw_tok" })
        val gwApi = NetworkModule.createGatewayApi(server.url("/"), okHttp)
        val suppApi = SessionSupplementaryApi.create(server.url("/"), okHttp)
        val ctrl = SessionConsoleController(
            host = host,
            sessionId = "sess_live_reset",
            baseUrl = server.url("/"),
            okHttpClient = okHttp,
            gatewayApi = gwApi,
            supplementaryApi = suppApi,
            cacheStore = cacheStore,
            scope = scope,
        )

        // Exact duplicate of cached seq=2 MUST still be ignored
        ctrl.onWebSocketFrame(
            WsServerFrame.Event(
                cursor = 490L,
                seq = 2L,
                sessionId = "sess_live_reset",
                type = "user_message_chunk",
                ts = "2026-11-25T17:59:00Z",
                payload = Json.parseToJsonElement("""{"text":"Old turn"}""").jsonObject,
            ),
        )
        assertEquals(10L, ctrl.state.value.session.lastSeq)

        // Brand-new post-restart event at seq=2 with a new timestamp MUST reset epoch and render!
        ctrl.onWebSocketFrame(
            WsServerFrame.Event(
                cursor = 3L,
                seq = 2L,
                sessionId = "sess_live_reset",
                type = "user_message_chunk",
                ts = "2026-11-26T19:00:00Z",
                payload = Json.parseToJsonElement("""{"text":"Fresh message after restart"}""").jsonObject,
            ),
        )
        assertEquals(2L, ctrl.state.value.session.lastSeq)
        assertEquals(3L, ctrl.state.value.session.lastCursor)
        val turns = ctrl.state.value.session.ledger.filterIsInstance<LedgerItem.UserTurn>()
        assertEquals(listOf("Fresh message after restart"), turns.map { it.text })
    }

    @Test
    fun `stream reducer tracks update_steps checklist and controller quotes messages and artifacts`() {
        var state = ReducedSessionState(sessionId = "s_steps")
        state = ConsoleStreamReducer.applyEvent(
            state,
            seq = 1L,
            cursor = 1L,
            type = "tool_call",
            ts = "2026-11-26T20:00:00Z",
            payload = Json.parseToJsonElement(
                """{
                  "tool_call_id": "tc_steps_1",
                  "title": "update_steps",
                  "kind": "other",
                  "status": "completed",
                  "raw_input": {
                    "steps": [
                      {"title": "Inspect API", "status": "done"},
                      {"title": "Implement UI", "status": "in_progress"},
                      {"title": "Run tests", "status": "pending"}
                    ]
                  }
                }""",
            ).jsonObject,
        )
        assertEquals(3, state.planSteps.size)
        assertEquals("Inspect API", state.planSteps[0].title)
        assertEquals("done", state.planSteps[0].status)
        assertEquals("in_progress", state.planSteps[1].status)
        assertEquals("pending", state.planSteps[2].status)

        // Subsequent update_steps replaces the full checklist
        state = ConsoleStreamReducer.applyEvent(
            state,
            seq = 2L,
            cursor = 2L,
            type = "tool_call",
            ts = "2026-11-26T20:01:00Z",
            payload = Json.parseToJsonElement(
                """{
                  "tool_call_id": "tc_steps_2",
                  "title": "update_steps",
                  "kind": "other",
                  "status": "completed",
                  "raw_input": {
                    "steps": [
                      {"title": "Inspect API", "status": "done"},
                      {"title": "Implement UI", "status": "done"},
                      {"title": "Run tests", "status": "done"}
                    ]
                  }
                }""",
            ).jsonObject,
        )
        assertTrue(state.planSteps.all { it.status == "done" })

        server.start()
        val host = CachedHost(
            hostId = "h1",
            label = "aurora",
            baseUrl = server.url("/").toString(),
            defaultCwd = "/home/jason/projects/gravity-well",
            isActive = true,
            createdAt = "2026-11-26T20:00:00Z",
            lastVerifiedAt = "2026-11-26T20:00:00Z",
        )
        cacheStore.upsertHost(host)
        val okHttp = NetworkModule.createOkHttpClient(tokenProvider = { "gw_tok" })
        val ctrl = SessionConsoleController(
            host = host,
            sessionId = "s_steps",
            baseUrl = server.url("/"),
            okHttpClient = okHttp,
            gatewayApi = NetworkModule.createGatewayApi(server.url("/"), okHttp),
            supplementaryApi = SessionSupplementaryApi.create(server.url("/"), okHttp),
            cacheStore = cacheStore,
            scope = scope,
        )
        ctrl.quoteTextIntoComposer("Line A\nLine B")
        assertTrue(ctrl.state.value.draftText.contains("> Line A\n> Line B"))
        ctrl.commentOnArtifact("plans/plan.md", "Step 2 looks risky")
        assertTrue(ctrl.state.value.draftText.contains("**Feedback on plan.md**"))
        assertTrue(ctrl.state.value.draftText.contains("> Step 2 looks risky"))
    }

    @Test
    fun `console controller handles btw side question, git changes, code search, and swarm subagents`() = runBlocking {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.url.encodedPath
                return when {
                    path == "/api/sessions/sess_p/btw" -> MockResponse.Builder().code(200).body(
                        """{"session_id":"sess_p","question":"Where is port set?","answer":"Port 9340 in config.py","ts":"2026-11-26T21:00:00Z"}""",
                    ).build()
                    path == "/api/sessions/sess_p/changes" -> MockResponse.Builder().code(200).body(
                        """{"is_git_repo":true,"branch":"main","scope":"uncommitted","ahead":1,"behind":0,"files":[{"path":"app.py","status":"modified","staged":false,"unstaged":true,"additions":2,"deletions":1,"diff":"--- a/app.py\n+++ b/app.py\n@@ -1 +1 @@\n-a\n+b"}]}""",
                    ).build()
                    path == "/api/sessions/sess_p/search" -> MockResponse.Builder().code(200).body(
                        """{"query":"port","items":[{"path":"config.py","root":"/repo","line":42,"column":5,"text":"port = 9340"}],"truncated":false}""",
                    ).build()
                    path == "/api/sessions/sess_p/subagents" -> MockResponse.Builder().code(200).body(
                        """{"session_id":"sess_p","items":[{"conversation_id":"child_1","parent_id":"sess_p","title":"Researcher","agent_name":"researcher","preview":"Scanning","status":"working","step_count":4}]}""",
                    ).build()
                    path == "/api/sessions/sess_p/subagents/child_1/transcript" -> MockResponse.Builder().code(200).body(
                        """{"parent_id":"sess_p","conversation_id":"child_1","title":"Researcher","agent_name":"researcher","status":"working","entries":[{"index":0,"role":"assistant","text":"Done checking","ts":"2026-11-26T21:00:00Z"}]}""",
                    ).build()
                    path == "/api/sessions/sess_p/files" -> MockResponse.Builder().code(200).body(
                        """{"items":[{"path":"config.py","root":"/repo","size_bytes":512}]}""",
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
            defaultCwd = "/home/jason/projects/gravity-well",
            isActive = true,
            createdAt = "2026-11-26T20:00:00Z",
            lastVerifiedAt = "2026-11-26T20:00:00Z",
        )
        cacheStore.upsertHost(host)
        val okHttp = NetworkModule.createOkHttpClient(tokenProvider = { "gw_tok" })
        val ctrl = SessionConsoleController(
            host = host,
            sessionId = "sess_p",
            baseUrl = server.url("/"),
            okHttpClient = okHttp,
            gatewayApi = NetworkModule.createGatewayApi(server.url("/"), okHttp),
            supplementaryApi = SessionSupplementaryApi.create(server.url("/"), okHttp),
            cacheStore = cacheStore,
            scope = scope,
            fileSearchDebounceMs = 0L,
        )

        // /btw submits to side question endpoint without touching main prompt
        ctrl.updateDraft("/btw Where is port set?")
        ctrl.submitComposerPrompt()
        awaitCondition {
            ctrl.state.value.showSideQuestionCard &&
                ctrl.state.value.sideQuestionHistory.lastOrNull()?.isPending == false
        }
        assertEquals("Port 9340 in config.py", ctrl.state.value.sideQuestionHistory.last().answer)

        // /diff opens Git changes sheet and loads file list
        ctrl.updateDraft("/diff")
        ctrl.submitComposerPrompt()
        awaitCondition { ctrl.state.value.gitChanges?.files?.size == 1 }
        assertEquals("app.py", ctrl.state.value.gitChanges!!.files.single().path)

        // /codesearch opens Code Search sheet and quotes match into composer
        ctrl.updateDraft("/codesearch port")
        ctrl.submitComposerPrompt()
        awaitCondition { ctrl.state.value.codeSearchResults.size == 1 }
        ctrl.insertCodeSearchHitIntoComposer(ctrl.state.value.codeSearchResults.single())
        assertTrue(ctrl.state.value.draftText.contains("@config.py:42"))

        // Swarm board loads subagents & transcript and supports @mention insertion
        ctrl.openSwarmSheet()
        awaitCondition { ctrl.state.value.subagents.size == 1 }
        ctrl.openSubagentTranscript("child_1")
        awaitCondition { ctrl.state.value.selectedSubagentTranscript?.entries?.size == 1 }
        ctrl.mentionWorkerInComposer("researcher")
        assertTrue(ctrl.state.value.draftText.startsWith("@researcher "))
    }

    @Test
    fun `canonical mode and effort labels stay consistent and concurrent btw submissions are guarded`() = runBlocking {
        // U1 & U2: Canonical mode & effort labels
        assertEquals("Ask", formatModeLabel("default"))
        assertEquals("Ask", formatModeLabel(""))
        assertEquals("Accept edits", formatModeLabel("accept-edits"))
        assertEquals("Auto", formatModeLabel("auto"))
        assertEquals("Plan", formatModeLabel("plan"))

        assertEquals("Default", formatThoughtLevelLabel(""))
        assertEquals("Low", formatThoughtLevelLabel("low"))
        assertEquals("Med", formatThoughtLevelLabel("medium"))
        assertEquals("High", formatThoughtLevelLabel("high"))
        assertEquals("XHigh", formatThoughtLevelLabel("xhigh"))

        val btwCalls = java.util.concurrent.atomic.AtomicInteger(0)
        val releaseFirstBtw = java.util.concurrent.CountDownLatch(1)
        val firstBtwEntered = java.util.concurrent.CountDownLatch(1)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                return when (request.url.encodedPath) {
                    "/api/sessions/sess_btw/btw" -> {
                        btwCalls.incrementAndGet()
                        firstBtwEntered.countDown()
                        releaseFirstBtw.await(3, java.util.concurrent.TimeUnit.SECONDS)
                        MockResponse.Builder().code(200).body(
                            """{"session_id":"sess_btw","question":"First","answer":"Done","ts":"2026-11-28T19:00:00Z"}""",
                        ).build()
                    }
                    "/api/ecosystem/models" -> MockResponse.Builder().code(200).body(
                        """{"items":[{"model_id":"gemini-4-ultra","family":"gemini-4-ultra","name":"Gemini 4 Ultra"}]}""",
                    ).build()
                    else -> MockResponse.Builder().code(404).build()
                }
            }
        }
        server.start()
        val host = CachedHost(
            hostId = "h_btw",
            label = "aurora",
            baseUrl = server.url("/").toString(),
            defaultCwd = "/home/jason/projects/gravity-well",
            isActive = true,
            createdAt = "2026-11-28T19:00:00Z",
            lastVerifiedAt = "2026-11-28T19:00:00Z",
        )
        cacheStore.upsertHost(host)
        val okHttp = NetworkModule.createOkHttpClient(tokenProvider = { "gw_tok" })
        val ctrl = SessionConsoleController(
            host = host,
            sessionId = "sess_btw",
            baseUrl = server.url("/"),
            okHttpClient = okHttp,
            gatewayApi = NetworkModule.createGatewayApi(server.url("/"), okHttp),
            supplementaryApi = SessionSupplementaryApi.create(server.url("/"), okHttp),
            cacheStore = cacheStore,
            scope = scope,
            fileSearchDebounceMs = 0L,
        )

        // U3: Opening config sheet fetches host available models
        ctrl.setShowConfigSheet(true)
        awaitCondition { ctrl.state.value.hostAvailableModels == listOf("gemini-4-ultra") }

        // S7: Concurrent /btw while first is in-flight is rejected locally without clearing composer draft
        ctrl.updateDraft("/btw First question")
        ctrl.submitComposerPrompt()
        assertTrue(firstBtwEntered.await(3, java.util.concurrent.TimeUnit.SECONDS))
        assertTrue(ctrl.state.value.isAskingSideQuestion)

        ctrl.updateDraft("/btw Second question")
        ctrl.submitComposerPrompt()
        assertEquals("/btw Second question", ctrl.state.value.draftText)
        assertTrue(ctrl.state.value.errorBanner?.message.orEmpty().contains("already running"))
        assertEquals(us.snakepit.gravitywell.net.ErrorRecoveryAction.NONE, ctrl.state.value.errorBanner?.action)
        assertEquals(1, btwCalls.get())

        releaseFirstBtw.countDown()
        awaitCondition { !ctrl.state.value.isAskingSideQuestion }
        assertEquals(1, btwCalls.get())
    }

    @Test
    fun `slash catalog omits unverified rewind and context command forwards to agent instead of local hijack`() = runBlocking {
        // U6: /rewind should not appear in built-in slash suggestions
        val slashNames = ComposerAutocompleteHelper.filterSlashCommands("/", forceShowSlashBar = true, available = emptyList())
            .map { it.name }
        assertFalse("Unverified /rewind should not be advertised", "rewind" in slashNames)
        assertTrue("Verified /btw should be advertised", "btw" in slashNames)

        val submittedPrompts = java.util.concurrent.CopyOnWriteArrayList<String>()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.url.encodedPath == "/api/sessions/sess_ctx/prompt" && request.method == "POST") {
                    submittedPrompts += request.body?.utf8().orEmpty()
                    return MockResponse.Builder().code(202).body("""{"status":"started","turn_id":"t1"}""").build()
                }
                return MockResponse.Builder().code(404).build()
            }
        }
        server.start()
        val host = CachedHost(
            hostId = "h_ctx",
            label = "aurora",
            baseUrl = server.url("/").toString(),
            defaultCwd = "/home/jason/projects/gravity-well",
            isActive = true,
            createdAt = "2026-11-28T19:00:00Z",
            lastVerifiedAt = "2026-11-28T19:00:00Z",
        )
        cacheStore.upsertHost(host)
        val okHttp = NetworkModule.createOkHttpClient(tokenProvider = { "gw_tok" })
        val ctrl = SessionConsoleController(
            host = host,
            sessionId = "sess_ctx",
            baseUrl = server.url("/"),
            okHttpClient = okHttp,
            gatewayApi = NetworkModule.createGatewayApi(server.url("/"), okHttp),
            supplementaryApi = SessionSupplementaryApi.create(server.url("/"), okHttp),
            cacheStore = cacheStore,
            scope = scope,
            fileSearchDebounceMs = 0L,
        )

        // U7: /context must be forwarded to the agent prompt endpoint, NOT intercepted to open showConfigSheet
        ctrl.updateDraft("/context")
        ctrl.submitComposerPrompt()
        awaitCondition { submittedPrompts.isNotEmpty() }
        assertFalse(ctrl.state.value.showConfigSheet)
        assertTrue(submittedPrompts.single().contains("/context"))

        // U9: dismissGitActionNotice clears notice cleanly
        ctrl.commitGitChanges() // empty message sets gitActionNotice
        assertTrue(!ctrl.state.value.gitActionNotice.isNullOrBlank())
        ctrl.dismissGitActionNotice()
        assertNull(ctrl.state.value.gitActionNotice)
    }

    @Test
    fun `console scroll policy starts resumed chats at bottom anchor and respects manual scroll up`() {
        assertEquals(0, ConsoleScrollPolicy.bottomAnchorIndex(0))
        assertEquals(25, ConsoleScrollPolicy.bottomAnchorIndex(25))

        // Empty list or short list that cannot scroll forward is always near bottom
        assertTrue(
            ConsoleScrollPolicy.isNearBottom(
                totalItemsCount = 0,
                canScrollForward = false,
                lastVisibleIndex = null,
                lastVisibleEndOffset = null,
                viewportEndOffset = 800,
            ),
        )
        assertTrue(
            ConsoleScrollPolicy.isNearBottom(
                totalItemsCount = 3,
                canScrollForward = false,
                lastVisibleIndex = 2,
                lastVisibleEndOffset = 400,
                viewportEndOffset = 800,
            ),
        )

        // Bottom anchor visible -> near bottom
        assertTrue(
            ConsoleScrollPolicy.isNearBottom(
                totalItemsCount = 26,
                canScrollForward = true,
                lastVisibleIndex = 25,
                lastVisibleEndOffset = 840,
                viewportEndOffset = 800,
            ),
        )

        // Newest message visible with bottom within slop -> near bottom
        assertTrue(
            ConsoleScrollPolicy.isNearBottom(
                totalItemsCount = 26,
                canScrollForward = true,
                lastVisibleIndex = 24,
                lastVisibleEndOffset = 880,
                viewportEndOffset = 800,
            ),
        )

        // Tall newest message scrolled far up from its bottom -> NOT near bottom
        assertFalse(
            ConsoleScrollPolicy.isNearBottom(
                totalItemsCount = 26,
                canScrollForward = true,
                lastVisibleIndex = 24,
                lastVisibleEndOffset = 1500,
                viewportEndOffset = 800,
            ),
        )

        // Scrolled up to older messages -> NOT near bottom
        assertFalse(
            ConsoleScrollPolicy.isNearBottom(
                totalItemsCount = 26,
                canScrollForward = true,
                lastVisibleIndex = 4,
                lastVisibleEndOffset = 800,
                viewportEndOffset = 800,
            ),
        )

        // Instant snap for initial open/resume, history replay, bulk loads, and streaming tail growth
        assertTrue(
            ConsoleScrollPolicy.shouldSnapInstantly(
                hasSnappedToBottom = false,
                previousLedgerSize = 0,
                currentLedgerSize = 25,
                streamIndicator = ConsoleStreamIndicator.LIVE,
                isStreamingTail = false,
            ),
        )
        assertTrue(
            ConsoleScrollPolicy.shouldSnapInstantly(
                hasSnappedToBottom = true,
                previousLedgerSize = 10,
                currentLedgerSize = 30,
                streamIndicator = ConsoleStreamIndicator.LIVE,
                isStreamingTail = false,
            ),
        )
        assertTrue(
            ConsoleScrollPolicy.shouldSnapInstantly(
                hasSnappedToBottom = true,
                previousLedgerSize = 10,
                currentLedgerSize = 11,
                streamIndicator = ConsoleStreamIndicator.REPLAYING,
                isStreamingTail = false,
            ),
        )
        assertTrue(
            ConsoleScrollPolicy.shouldSnapInstantly(
                hasSnappedToBottom = true,
                previousLedgerSize = 10,
                currentLedgerSize = 10,
                streamIndicator = ConsoleStreamIndicator.LIVE,
                isStreamingTail = true,
            ),
        )
        // Animated scroll for a single new non-streaming message in a live chat already at bottom
        assertFalse(
            ConsoleScrollPolicy.shouldSnapInstantly(
                hasSnappedToBottom = true,
                previousLedgerSize = 10,
                currentLedgerSize = 11,
                streamIndicator = ConsoleStreamIndicator.LIVE,
                isStreamingTail = false,
            ),
        )
    }

    @Test
    fun `console controller requests scroll to bottom on reopen, epoch resync, and prompt submit`() = runBlocking {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                return when {
                    request.url.encodedPath == "/api/sessions/sess_resume" && request.method == "GET" -> {
                        MockResponse.Builder().code(200).body(
                            """{
                              "session_id":"sess_resume",
                              "title":"Resumed Chat",
                              "title_source":"acp",
                              "cwd":"/home/jason/projects/gravity-well",
                              "status":"idle",
                              "is_live":true,
                              "sandbox":false,
                              "cursor":2,
                              "seq":2,
                              "updated_at":"2026-11-29T11:00:00Z"
                            }""",
                        ).build()
                    }
                    request.url.encodedPath == "/api/sessions/sess_resume/events" -> {
                        MockResponse.Builder().code(200).body(
                            """{
                              "session_id":"sess_resume",
                              "after":0,
                              "min_cursor_retained":1,
                              "latest_cursor":2,
                              "truncated":true,
                              "events":[
                                {"seq":1,"cursor":1,"type":"user_message_chunk","ts":"2026-11-29T10:59:00Z","payload":{"text":"Hello"}},
                                {"seq":2,"cursor":2,"type":"agent_message_chunk","ts":"2026-11-29T10:59:05Z","payload":{"text":"Hi there!"}}
                              ]
                            }""",
                        ).build()
                    }
                    request.url.encodedPath == "/api/sessions/sess_resume/queue" -> {
                        MockResponse.Builder().code(200).body("""{"items":[],"paused":false}""").build()
                    }
                    request.url.encodedPath == "/api/sessions/sess_resume/prompt" && request.method == "POST" -> {
                        MockResponse.Builder().code(202).body("""{"status":"started","session_id":"sess_resume","turn_id":"t_scroll"}""").build()
                    }
                    else -> MockResponse.Builder().code(404).build()
                }
            }
        }
        server.start()

        val host = CachedHost(
            hostId = "h_scroll",
            label = "aurora",
            baseUrl = server.url("/").toString(),
            defaultCwd = "/home/jason/projects/gravity-well",
            isActive = true,
            createdAt = "2026-11-29T10:00:00Z",
            lastVerifiedAt = "2026-11-29T10:00:00Z",
        )
        cacheStore.upsertHost(host)
        val okHttp = NetworkModule.createOkHttpClient(tokenProvider = { "gw_tok" })
        val ctrl = SessionConsoleController(
            host = host,
            sessionId = "sess_resume",
            baseUrl = server.url("/"),
            okHttpClient = okHttp,
            gatewayApi = NetworkModule.createGatewayApi(server.url("/"), okHttp),
            supplementaryApi = SessionSupplementaryApi.create(server.url("/"), okHttp),
            cacheStore = cacheStore,
            scope = scope,
            fileSearchDebounceMs = 0L,
        )

        assertEquals(0L, ctrl.state.value.scrollToBottomToken)
        ctrl.requestScrollToBottom()
        assertEquals(1L, ctrl.state.value.scrollToBottomToken)

        // Resynced/truncated history load increments scrollToBottomToken so UI snaps to newest message
        ctrl.syncWithGateway()
        awaitCondition { ctrl.state.value.session.ledger.size == 2 }
        assertTrue(ctrl.state.value.scrollToBottomToken >= 2L)

        val tokenBeforePrompt = ctrl.state.value.scrollToBottomToken
        ctrl.updateDraft("Follow-up message")
        ctrl.submitComposerPrompt()
        awaitCondition { ctrl.state.value.scrollToBottomToken > tokenBeforePrompt }
    }

    @Test
    fun `reducer handles system_notice for silent slash commands and avoids duplicate on turn_completed`() {
        assertEquals("compact", ConsoleStreamReducer.parseLeadingSlashCommand("/compact"))
        assertEquals("compact", ConsoleStreamReducer.parseLeadingSlashCommand("/compact focus on tests"))
        assertNull(ConsoleStreamReducer.parseLeadingSlashCommand("/home/jason/file.kt"))
        assertNull(ConsoleStreamReducer.parseLeadingSlashCommand("please /compact"))

        var state = ReducedSessionState(sessionId = "s_cmd")
        state = ConsoleStreamReducer.applyEvent(
            state = state,
            seq = 1L,
            cursor = 1L,
            type = "user_message_chunk",
            ts = "2026-12-01T14:00:00Z",
            payload = buildJsonObject { put("text", "/compact") },
        )
        state = ConsoleStreamReducer.applyEvent(
            state = state,
            seq = 2L,
            cursor = 2L,
            type = "system_notice",
            ts = "2026-12-01T14:00:04Z",
            payload = buildJsonObject {
                put("label", "COMPACT")
                put("message", "Conversation compacted (4.1s).")
                put("command", "compact")
                put("tone", "info")
            },
        )
        state = ConsoleStreamReducer.applyEvent(
            state = state,
            seq = 3L,
            cursor = 3L,
            type = "turn_completed",
            ts = "2026-12-01T14:00:04Z",
            payload = buildJsonObject {
                put("turn_id", "t1")
                put("stop_reason", "end_turn")
            },
        )

        assertEquals(2, state.ledger.size)
        val notice = state.ledger[1] as LedgerItem.SystemNotice
        assertEquals("COMPACT", notice.label)
        assertEquals("Conversation compacted (4.1s).", notice.message)
        assertFalse(notice.isError)

        // Fallback when older gateway emits only turn_completed after silent /compact
        var legacy = ReducedSessionState(sessionId = "s_legacy")
        legacy = ConsoleStreamReducer.applyEvent(
            state = legacy,
            seq = 1L,
            cursor = 1L,
            type = "user_message_chunk",
            ts = "2026-12-01T14:01:00Z",
            payload = buildJsonObject { put("text", "/compact") },
        )
        legacy = ConsoleStreamReducer.applyEvent(
            state = legacy,
            seq = 2L,
            cursor = 2L,
            type = "turn_completed",
            ts = "2026-12-01T14:01:02Z",
            payload = buildJsonObject {
                put("turn_id", "t2")
                put("stop_reason", "end_turn")
            },
        )
        assertEquals(2, legacy.ledger.size)
        val fallbackNotice = legacy.ledger[1] as LedgerItem.SystemNotice
        assertEquals("COMPACT", fallbackNotice.label)
        assertEquals("Conversation compacted.", fallbackNotice.message)
    }

    @Test
    fun `ContextRescuePolicy evaluates thresholds, critical escalation, and dismissal re-arming`() {
        // Below 80% or active turn -> hidden
        assertNull(ContextRescuePolicy.evaluate(79_000L, 100_000L, isTurnActive = false, dismissedAtPct = null))
        assertNull(ContextRescuePolicy.evaluate(88_000L, 100_000L, isTurnActive = true, dismissedAtPct = null))
        assertNull(ContextRescuePolicy.evaluate(0L, 0L, isTurnActive = false, dismissedAtPct = null))

        // 82% -> amber warning
        val warn = ContextRescuePolicy.evaluate(82_000L, 100_000L, isTurnActive = false, dismissedAtPct = null)
        assertNotNull(warn)
        assertEquals(82, warn!!.percent)
        assertFalse(warn.isCritical)

        // Dismissed at 82% -> stays hidden at 85%, re-arms at 87% (+5%)
        assertNull(ContextRescuePolicy.evaluate(85_000L, 100_000L, isTurnActive = false, dismissedAtPct = 82))
        val rearmed = ContextRescuePolicy.evaluate(87_000L, 100_000L, isTurnActive = false, dismissedAtPct = 82)
        assertNotNull(rearmed)
        assertEquals(87, rearmed!!.percent)
        assertFalse(rearmed.isCritical)

        // Crossing into critical (>=90%) immediately re-arms even if delta < 5%
        val critical = ContextRescuePolicy.evaluate(90_000L, 100_000L, isTurnActive = false, dismissedAtPct = 87)
        assertNotNull(critical)
        assertTrue(critical!!.isCritical)

        assertEquals("168k", ContextRescuePolicy.formatCompactTokens(168_000L))
        assertEquals("1.2M", ContextRescuePolicy.formatCompactTokens(1_200_000L))
    }

    @Test
    fun `TurnOutlinePolicy extracts turns, tool counts, and prev next navigation targets`() {
        val ledger = listOf(
            LedgerItem.UserTurn(id = "u1", seq = 1, ts = "2026-12-02T05:00:00Z", text = "First prompt\nwith newline"),
            LedgerItem.ToolCallBlock(
                id = "t1",
                seq = 2,
                ts = "2026-12-02T05:00:01Z",
                toolCallId = "tc1",
                title = "read_file",
                kind = "read",
                status = "completed",
                rawInputSummary = "",
                rawOutputSummary = "",
            ),
            LedgerItem.ToolCallBlock(
                id = "t2",
                seq = 3,
                ts = "2026-12-02T05:00:02Z",
                toolCallId = "tc2",
                title = "edit_file",
                kind = "edit",
                status = "completed",
                rawInputSummary = "",
                rawOutputSummary = "",
            ),
            LedgerItem.AgentProse(id = "a1", seq = 4, ts = "2026-12-02T05:00:03Z", text = "Done", isStreaming = false),
            LedgerItem.UserTurn(id = "u2", seq = 5, ts = "2026-12-02T05:01:00Z", text = "Second prompt"),
            LedgerItem.AgentProse(id = "a2", seq = 6, ts = "2026-12-02T05:01:02Z", text = "Reply 2", isStreaming = false),
            LedgerItem.UserTurn(id = "u3", seq = 7, ts = "2026-12-02T05:02:00Z", text = "Third prompt"),
        )
        val turns = TurnOutlinePolicy.extractTurns(ledger)
        assertEquals(3, turns.size)
        assertEquals("First prompt with newline", turns[0].preview)
        assertEquals(0, turns[0].ledgerIndex)
        assertEquals(2, turns[0].toolCount)
        assertTrue(turns[0].hasAgentReply)
        assertEquals(4, turns[1].ledgerIndex)
        assertEquals(0, turns[1].toolCount)
        assertEquals(6, turns[2].ledgerIndex)

        // When scrolled inside turn 1's reply (index 2), prev jumps back to turn 1 header (index 0), next jumps to turn 2 (index 4)
        assertEquals(0, TurnOutlinePolicy.activeTurnIndex(turns, firstVisibleLedgerIndex = 2))
        assertEquals("u1", TurnOutlinePolicy.previousTurnTarget(turns, firstVisibleLedgerIndex = 2)?.id)
        assertEquals("u2", TurnOutlinePolicy.nextTurnTarget(turns, firstVisibleLedgerIndex = 2)?.id)

        // At turn 2 header (index 4), prev jumps to turn 1 (index 0), next jumps to turn 3 (index 6)
        assertEquals(1, TurnOutlinePolicy.activeTurnIndex(turns, firstVisibleLedgerIndex = 4))
        assertEquals("u1", TurnOutlinePolicy.previousTurnTarget(turns, firstVisibleLedgerIndex = 4)?.id)
        assertEquals("u3", TurnOutlinePolicy.nextTurnTarget(turns, firstVisibleLedgerIndex = 4)?.id)

        // At bounds
        assertNull(TurnOutlinePolicy.previousTurnTarget(turns, firstVisibleLedgerIndex = 0))
        assertNull(TurnOutlinePolicy.nextTurnTarget(turns, firstVisibleLedgerIndex = 6))
    }

    @Test
    fun `reducer sets stalledMessage on turn_stalled and clears on progress or completion`() {
        var state = ReducedSessionState(sessionId = "s_stall", status = "running", isLive = true)
        state = ConsoleStreamReducer.applyEvent(
            state = state,
            seq = 1L,
            cursor = 1L,
            type = "turn_stalled",
            ts = "2026-12-02T05:03:00Z",
            payload = buildJsonObject {
                put("turn_id", "t1")
                put("idle_seconds", 180)
                put("message", "Turn has been quiet for 3m — still running.")
            },
        )
        assertEquals("Turn has been quiet for 3m — still running.", state.stalledMessage)

        state = ConsoleStreamReducer.applyEvent(
            state = state,
            seq = 2L,
            cursor = 2L,
            type = "agent_message_chunk",
            ts = "2026-12-02T05:03:05Z",
            payload = buildJsonObject { put("text", "Back with output") },
        )
        assertNull(state.stalledMessage)
    }

    @Test
    fun `Group 3 SessionMarkdownExporter MermaidHtmlBuilder and ShareIntentParser`() {
        // 1. Markdown Export
        val session = ReducedSessionState(
            sessionId = "abc12345-6789-0000-0000-000000000000",
            title = "Refactor Auth & Tests!",
            cwd = "/home/jason/repo",
            ledger = listOf(
                LedgerItem.UserTurn(
                    id = "u1",
                    seq = 1,
                    ts = "2026-12-02T06:00:00Z",
                    text = "Check the login flow",
                    attachmentLabels = listOf("trace.log"),
                ),
                LedgerItem.ThoughtBlock(
                    id = "th1",
                    seq = 2,
                    ts = "2026-12-02T06:00:01Z",
                    text = "Inspecting auth middleware",
                    isStreaming = false,
                ),
                LedgerItem.ToolCallBlock(
                    id = "tc1",
                    seq = 3,
                    ts = "2026-12-02T06:00:02Z",
                    toolCallId = "call_1",
                    title = "read_file",
                    kind = "read",
                    status = "completed",
                    rawInputSummary = "auth.py",
                    rawOutputSummary = "ok",
                ),
                LedgerItem.AgentProse(
                    id = "a1",
                    seq = 4,
                    ts = "2026-12-02T06:00:03Z",
                    text = "Found and fixed the token bug.",
                    isStreaming = false,
                ),
                LedgerItem.SystemNotice(
                    id = "n1",
                    seq = 5,
                    ts = "2026-12-02T06:01:00Z",
                    label = "COMPACT",
                    message = "Conversation compacted (2.1s).",
                ),
            ),
        )
        assertEquals("refactor-auth-tests-abc12345.md", SessionMarkdownExporter.buildExportFilename(session.title, session.sessionId))
        val md = SessionMarkdownExporter.export(session, exportedAtIso = "2026-12-02T06:05:00Z")
        assertTrue(md.contains("# Refactor Auth & Tests!"))
        assertTrue(md.contains("_Attachments: `trace.log`_"))
        assertTrue(md.contains("<summary>Thinking</summary>"))
        assertTrue(md.contains("<summary>Tool: read_file (completed)</summary>"))
        assertTrue(md.contains("## Antigravity"))
        assertTrue(md.contains("> **[COMPACT]** Conversation compacted (2.1s)."))

        // 2. Mermaid offline HTML escapes script breakout safely
        val html = MermaidHtmlBuilder.buildOfflineHtml("flowchart TD\nA[\"</script><img src=x>\"] --> B")
        assertTrue(html.contains(MermaidHtmlBuilder.MERMAID_ASSET_URL))
        assertTrue(html.contains("securityLevel: 'strict'"))
        assertFalse("Raw </script> tag must be escaped inside JS string", html.contains("\"</script>"))

        // 3. ShareIntentParser handles ACTION_SEND text/subject/stream and ACTION_SEND_MULTIPLE
        assertNull(us.snakepit.gravitywell.service.ShareIntentParser.extract(android.content.Intent(android.content.Intent.ACTION_MAIN)))

        val textIntent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(android.content.Intent.EXTRA_SUBJECT, "Crash log")
            putExtra(android.content.Intent.EXTRA_TEXT, "NullPointerException at line 42")
        }
        val parsedText = us.snakepit.gravitywell.service.ShareIntentParser.extract(textIntent)
        assertNotNull(parsedText)
        assertEquals("Crash log\n\nNullPointerException at line 42", parsedText!!.formattedDraftText())
        assertTrue(parsedText.uris.isEmpty())

        val multiIntent = android.content.Intent(android.content.Intent.ACTION_SEND_MULTIPLE).apply {
            type = "image/*"
            putParcelableArrayListExtra(
                android.content.Intent.EXTRA_STREAM,
                arrayListOf(
                    android.net.Uri.parse("content://example/img1.png"),
                    android.net.Uri.parse("content://example/img2.png"),
                ),
            )
        }
        val parsedMulti = us.snakepit.gravitywell.service.ShareIntentParser.extract(multiIntent)
        assertNotNull(parsedMulti)
        assertEquals(2, parsedMulti!!.uris.size)
    }

    @Test
    fun `computeTurnDiffSummary prefers live gitChanges and falls back to deduplicated latest turn diffs`() {
        val sampleDiffA = DiffEngine.parseUnifiedDiff(
            """
            --- a/FileA.kt
            +++ b/FileA.kt
            @@ -1,2 +1,3 @@
             line1
            -old
            +new1
            +new2
            """.trimIndent(),
        )
        val sampleDiffA2 = DiffEngine.parseUnifiedDiff(
            """
            --- a/FileA.kt
            +++ b/FileA.kt
            @@ -10,1 +10,2 @@
             keep
            +extra
            """.trimIndent(),
        )
        val sampleDiffOld = DiffEngine.parseUnifiedDiff(
            """
            --- a/OldTurn.kt
            +++ b/OldTurn.kt
            @@ -1,1 +1,2 @@
             old
            +ignored
            """.trimIndent(),
        )
        val ledger = listOf(
            LedgerItem.ToolCallBlock(
                id = "t_old",
                seq = 1L,
                ts = "2026-12-24T12:00:00Z",
                toolCallId = "tc_old",
                title = "Edit OldTurn.kt",
                kind = "edit",
                status = "completed",
                rawInputSummary = "",
                rawOutputSummary = "",
                parsedDiff = sampleDiffOld,
            ),
            LedgerItem.UserTurn(id = "u1", seq = 2L, ts = "2026-12-24T12:01:00Z", text = "Update FileA"),
            LedgerItem.ToolCallBlock(
                id = "t1",
                seq = 3L,
                ts = "2026-12-24T12:01:05Z",
                toolCallId = "tc_1",
                title = "Edit FileA.kt",
                kind = "edit",
                status = "completed",
                rawInputSummary = "",
                rawOutputSummary = "",
                parsedDiff = sampleDiffA,
            ),
            LedgerItem.ToolCallBlock(
                id = "t2",
                seq = 4L,
                ts = "2026-12-24T12:01:09Z",
                toolCallId = "tc_2",
                title = "Edit FileA.kt again",
                kind = "edit",
                status = "completed",
                rawInputSummary = "",
                rawOutputSummary = "",
                parsedDiff = sampleDiffA2,
            ),
        )

        // Fallback aggregates only tool calls after the latest UserTurn and deduplicates by filePath
        val fallbackSummary = computeTurnDiffSummary(ledger = ledger, gitChanges = null)
        assertNotNull(fallbackSummary)
        assertEquals(1, fallbackSummary!!.fileCount)
        assertEquals(3, fallbackSummary.additions)
        assertEquals(1, fallbackSummary.deletions)

        // Live Git changes take priority over parsed tool diffs when populated
        val liveGit = us.snakepit.gravitywell.ui.sessions.GitChangesResponseDto(
            isGitRepo = true,
            branch = "main",
            files = listOf(
                us.snakepit.gravitywell.ui.sessions.GitFileChangeDto(path = "A.kt", additions = 20, deletions = 4),
                us.snakepit.gravitywell.ui.sessions.GitFileChangeDto(path = "B.kt", additions = 6, deletions = 5),
            ),
        )
        val liveSummary = computeTurnDiffSummary(ledger = ledger, gitChanges = liveGit)
        assertNotNull(liveSummary)
        assertEquals(2, liveSummary!!.fileCount)
        assertEquals(26, liveSummary.additions)
        assertEquals(9, liveSummary.deletions)

        // Empty repo with no tool diffs returns null
        assertNull(computeTurnDiffSummary(emptyList(), null))
    }

    @Test
    fun `onWsConnectionStateChanged maps AuthFailed to AUTH_REQUIRED and Disconnected to OFFLINE`() {
        server.start()
        val baseUrl = server.url("/")
        val okHttp = NetworkModule.createOkHttpClient(tokenProvider = { "tok_test" })
        val gwApi = NetworkModule.createGatewayApi(baseUrl, okHttp)
        val suppApi = SessionSupplementaryApi.create(baseUrl, okHttp)
        val host = CachedHost(
            hostId = "h_auth",
            label = "workstation-dev",
            baseUrl = baseUrl.toString(),
            defaultCwd = "/workspace",
            isActive = true,
            createdAt = "2026-12-01T00:00:00Z",
            lastVerifiedAt = "2026-12-01T00:00:00Z",
        )
        val ctrl = SessionConsoleController(
            host = host,
            sessionId = "sess_auth_state",
            baseUrl = baseUrl,
            okHttpClient = okHttp,
            gatewayApi = gwApi,
            supplementaryApi = suppApi,
            cacheStore = cacheStore,
            scope = scope,
            fileSearchDebounceMs = 0L,
        )

        ctrl.onWsConnectionStateChanged(
            us.snakepit.gravitywell.net.WsConnectionState.AuthFailed(
                us.snakepit.gravitywell.net.GatewayHttpException(401, "unauthorized", "Token expired"),
            ),
        )
        assertEquals(ConsoleStreamIndicator.AUTH_REQUIRED, ctrl.state.value.streamIndicator)

        ctrl.onWsConnectionStateChanged(us.snakepit.gravitywell.net.WsConnectionState.Disconnected)
        assertEquals(ConsoleStreamIndicator.OFFLINE, ctrl.state.value.streamIndicator)

        ctrl.onWsConnectionStateChanged(
            us.snakepit.gravitywell.net.WsConnectionState.Reconnecting(attempt = 1, delayMs = 2_000L, reason = "drop"),
        )
        assertEquals(ConsoleStreamIndicator.RECONNECTING, ctrl.state.value.streamIndicator)

        ctrl.onWsConnectionStateChanged(us.snakepit.gravitywell.net.WsConnectionState.Live)
        assertEquals(ConsoleStreamIndicator.LIVE, ctrl.state.value.streamIndicator)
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
