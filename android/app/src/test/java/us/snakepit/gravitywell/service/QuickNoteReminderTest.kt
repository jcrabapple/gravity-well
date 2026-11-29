package us.snakepit.gravitywell.service

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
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
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import us.snakepit.gravitywell.cache.CachedHost
import us.snakepit.gravitywell.cache.CachedQuickNote
import us.snakepit.gravitywell.cache.GravityWellDbHelper
import us.snakepit.gravitywell.cache.OfflineCacheStore
import us.snakepit.gravitywell.net.NetworkModule
import us.snakepit.gravitywell.ui.console.SessionConsoleController
import us.snakepit.gravitywell.ui.sessions.QUICK_NOTE_DELAY_OPTIONS
import us.snakepit.gravitywell.ui.sessions.SessionBrowserController
import us.snakepit.gravitywell.ui.sessions.SessionSupplementaryApi

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class QuickNoteReminderTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var context: Context
    private lateinit var dbHelper: GravityWellDbHelper
    private lateinit var cacheStore: OfflineCacheStore
    private lateinit var scope: CoroutineScope
    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        dbHelper = GravityWellDbHelper(context, File(tempFolder.root, "quick_notes_test.db").absolutePath)
        cacheStore = OfflineCacheStore(dbHelper)
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        server = MockWebServer()
    }

    @After
    fun tearDown() {
        scope.cancel()
        dbHelper.close()
        server.close()
    }

    @Test
    fun `quick note pills expose exact 24h 12h 8h 4h 2h 1h choices and controller schedules persists snoozes and deletes`() {
        assertEquals(listOf(24, 12, 8, 4, 2, 1), QUICK_NOTE_DELAY_OPTIONS)

        server.start()
        val host = CachedHost(
            hostId = "h_qn",
            label = "aurora",
            baseUrl = server.url("/").toString(),
            defaultCwd = "/home/jason/projects/gravity-well",
            isActive = true,
            createdAt = "2026-11-28T22:50:00Z",
            lastVerifiedAt = "2026-11-28T22:50:00Z",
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

        ctrl.openQuickNoteOverlay()
        assertTrue(ctrl.state.value.quickNote.isOpen)

        // Blank note is rejected with validation error
        assertNull(ctrl.saveQuickNoteReminder(nowMs = 1_700_000_000_000L))
        assertNotNull(ctrl.state.value.quickNote.error)

        // Save a 12h reminder
        ctrl.updateQuickNoteDraft("Fix WebSocket cursor replay edge case")
        ctrl.selectQuickNoteDelayHours(12)
        val scheduled = mutableListOf<CachedQuickNote>()
        val nowMs = 1_700_000_000_000L
        val saved = ctrl.saveQuickNoteReminder(nowMs = nowMs) {
            scheduled += it
            true
        }
        assertNotNull(saved)
        assertEquals(12, saved!!.delayHours)
        assertEquals(nowMs + 12L * 3_600_000L, saved.remindAtMs)
        assertFalse(saved.fired)
        assertEquals(1, scheduled.size)
        assertFalse(ctrl.state.value.quickNote.isOpen)
        assertEquals(1, ctrl.state.value.quickNote.pendingCount)
        assertTrue(ctrl.state.value.infoNotice.orEmpty().contains("12h"))

        // Persisted in SQLite
        val fromDb = cacheStore.getQuickNote(saved.noteId)
        assertEquals("Fix WebSocket cursor replay edge case", fromDb?.content)

        // Snooze +1h updates remindAtMs and resets fired
        cacheStore.markQuickNoteFired(saved.noteId)
        val snoozedNotifsCancelled = mutableListOf<String>()
        ctrl.snoozeQuickNote1h(
            noteId = saved.noteId,
            nowMs = nowMs + 50_000_000L,
            scheduleAlarm = { scheduled += it; true },
            cancelNotification = { snoozedNotifsCancelled += it },
        )
        val afterSnooze = cacheStore.getQuickNote(saved.noteId)!!
        assertFalse(afterSnooze.fired)
        assertEquals(1, afterSnooze.delayHours)
        assertEquals(nowMs + 50_000_000L + 3_600_000L, afterSnooze.remindAtMs)
        assertEquals(listOf(saved.noteId), snoozedNotifsCancelled)

        // Delete cancels alarm & removes from DB
        val cancelledAlarms = mutableListOf<String>()
        ctrl.deleteQuickNote(
            noteId = saved.noteId,
            cancelAlarm = { cancelledAlarms += it },
            cancelNotification = { snoozedNotifsCancelled += it },
        )
        assertNull(cacheStore.getQuickNote(saved.noteId))
        assertEquals(listOf(saved.noteId), cancelledAlarms)
        assertEquals(0, ctrl.state.value.quickNote.pendingCount)
    }

    @Test
    fun `reminder receiver fires notification with actions snoozes and dismisses and boot rescheduler handles overdue notes`() {
        val nowMs = 1_700_000_000_000L
        val note = CachedQuickNote(
            noteId = "qn_test_1",
            content = "Build quick dashboard widget with Bearer secret_should_redact",
            delayHours = 2,
            createdAtMs = nowMs - 7_200_000L,
            remindAtMs = nowMs,
            fired = false,
        )
        cacheStore.upsertQuickNote(note)

        val fireIntent = Intent(context, QuickNoteReminderReceiver::class.java).apply {
            action = QuickNoteReminderReceiver.ACTION_FIRE_REMINDER
            putExtra(QuickNoteReminderReceiver.EXTRA_NOTE_ID, note.noteId)
        }
        assertTrue(QuickNoteReminderReceiver.handleIntent(context, fireIntent, cacheStore, nowMs))
        assertTrue(cacheStore.getQuickNote(note.noteId)!!.fired)

        val notifManager = context.getSystemService(NotificationManager::class.java)
        val shadowNm = Shadows.shadowOf(notifManager)
        val posted = shadowNm.getNotification(GravityWellNotifications.notificationIdForQuickNote(note.noteId))
        assertNotNull("Expected quick note notification to be posted", posted)
        val text = posted.extras.getCharSequence("android.text")?.toString().orEmpty()
        assertFalse("Bearer token must be redacted in notification", text.contains("secret_should_redact"))
        assertTrue(text.contains("Build quick dashboard widget"))
        assertEquals(2, posted.actions.size)
        assertEquals("Snooze 1h", posted.actions[0].title)
        assertEquals("Done", posted.actions[1].title)

        // Boot rescheduler fires overdue pending notes and schedules future ones
        val futureNote = CachedQuickNote(
            noteId = "qn_future",
            content = "Refactor settings schema",
            delayHours = 8,
            createdAtMs = nowMs,
            remindAtMs = nowMs + 8L * 3_600_000L,
            fired = false,
        )
        val overdueNote = CachedQuickNote(
            noteId = "qn_overdue",
            content = "Check CI flaky test",
            delayHours = 1,
            createdAtMs = nowMs - 4_000_000L,
            remindAtMs = nowMs - 10_000L,
            fired = false,
        )
        cacheStore.upsertQuickNote(futureNote)
        cacheStore.upsertQuickNote(overdueNote)

        val scheduledCount = QuickNoteReminderScheduler.rescheduleAllPending(context, cacheStore, nowMs = nowMs)
        assertEquals(1, scheduledCount)
        assertTrue(cacheStore.getQuickNote("qn_overdue")!!.fired)
        assertFalse(cacheStore.getQuickNote("qn_future")!!.fired)

        // Dismiss action deletes note
        val dismissIntent = Intent(context, QuickNoteReminderReceiver::class.java).apply {
            action = QuickNoteReminderReceiver.ACTION_DISMISS_NOTE
            putExtra(QuickNoteReminderReceiver.EXTRA_NOTE_ID, "qn_future")
        }
        assertTrue(QuickNoteReminderReceiver.handleIntent(context, dismissIntent, cacheStore, nowMs))
        assertNull(cacheStore.getQuickNote("qn_future"))
    }

    @Test
    fun `starting a chat from an active quick note prefills the chat composer by default and cancels its reminder`() = runBlocking {
        val postedPrompts = java.util.concurrent.CopyOnWriteArrayList<Pair<String, String>>()
        var sessionCounter = 0
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.url.encodedPath
                return when {
                    path == "/api/sessions" && request.method == "POST" -> {
                        sessionCounter += 1
                        val sid = "sess_qn_$sessionCounter"
                        MockResponse.Builder().code(201).body(
                            """{"session_id":"$sid","title":"New Chat","cwd":"/home/jason/projects/gravity-well","status":"idle","is_live":true,"cursor":1,"seq":1,"updated_at":"2026-11-28T23:05:00Z"}""",
                        ).build()
                    }
                    path.endsWith("/prompt") && request.method == "POST" -> {
                        val sid = path.removePrefix("/api/sessions/").removeSuffix("/prompt")
                        postedPrompts += path to request.body?.utf8().orEmpty()
                        MockResponse.Builder().code(202).body("""{"status":"started","session_id":"$sid","turn_id":"t_1"}""").build()
                    }
                    else -> MockResponse.Builder().code(200).body("""{"items":[],"total":0,"limit":100,"offset":0}""").build()
                }
            }
        }
        server.start()

        val host = CachedHost(
            hostId = "h_qn_chat",
            label = "aurora",
            baseUrl = server.url("/").toString(),
            defaultCwd = "/home/jason/projects/gravity-well",
            isActive = true,
            createdAt = "2026-11-28T23:05:00Z",
            lastVerifiedAt = "2026-11-28T23:05:00Z",
        )
        cacheStore.upsertHost(host)
        val okHttp = NetworkModule.createOkHttpClient(tokenProvider = { "gw_tok" })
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

        // 1. Default behavior: starting a chat from a quick note prefills the new chat composer
        //    without auto-sending, and cancels the reminder alarm & notification.
        val nowMs = 1_700_000_000_000L
        ctrl.openQuickNoteOverlay()
        ctrl.updateQuickNoteDraft("Fix dark theme contrast in diff viewer")
        ctrl.selectQuickNoteDelayHours(8)
        val note1 = ctrl.saveQuickNoteReminder(nowMs = nowMs)!!
        assertEquals(1, ctrl.state.value.quickNote.pendingCount)

        ctrl.startNewChatFromQuickNote(note1.noteId)
        assertTrue(ctrl.state.value.showNewSessionSheet)
        assertEquals(note1.noteId, ctrl.state.value.newSessionForm.sourceQuickNoteId)
        assertEquals("Fix dark theme contrast in diff viewer", ctrl.state.value.newSessionForm.initialPrompt)
        assertFalse(
            "Starting a chat from a quick note should prefill by default instead of auto-sending",
            ctrl.state.value.newSessionForm.sendInitialPromptImmediately,
        )

        val cancelledAlarms = mutableListOf<String>()
        val cancelledNotifs = mutableListOf<String>()
        val created1 = CompletableDeferred<String>()
        ctrl.submitCreateSession(
            onCreated = { created1.complete(it) },
            cancelQuickNoteAlarm = { cancelledAlarms += it },
            cancelQuickNoteNotification = { cancelledNotifs += it },
        )
        val sid1 = withTimeout(3_000L) { created1.await() }
        assertEquals("sess_qn_1", sid1)
        assertEquals(listOf(note1.noteId), cancelledAlarms)
        assertEquals(listOf(note1.noteId), cancelledNotifs)
        assertNull("Quick note must be deleted once chat starts", cacheStore.getQuickNote(note1.noteId))
        assertEquals(0, ctrl.state.value.quickNote.pendingCount)
        assertFalse(
            "Quick note must NOT be auto-sent by default",
            postedPrompts.any { it.first == "/api/sessions/sess_qn_1/prompt" },
        )
        assertEquals(
            "Fix dark theme contrast in diff viewer",
            cacheStore.getComposerDraft("h_qn_chat", "sess_qn_1")?.draftText,
        )

        // Opening the new session in SessionConsoleController immediately hydrates the prefilled draft
        val consoleCtrl = SessionConsoleController(
            host = host,
            sessionId = sid1,
            baseUrl = server.url("/"),
            okHttpClient = okHttp,
            gatewayApi = gwApi,
            supplementaryApi = suppApi,
            cacheStore = cacheStore,
            scope = scope,
            fileSearchDebounceMs = 0L,
        )
        assertEquals("Fix dark theme contrast in diff viewer", consoleCtrl.state.value.draftText)
        assertEquals("Fix dark theme contrast in diff viewer".length, consoleCtrl.state.value.draftCursorIndex)

        // 2. Optional toggle: enabling sendInitialPromptImmediately = true still sends immediately & cancels alarm
        ctrl.openQuickNoteOverlay()
        ctrl.updateQuickNoteDraft("Draft idea for plugin marketplace")
        ctrl.selectQuickNoteDelayHours(4)
        val note2 = ctrl.saveQuickNoteReminder(nowMs = nowMs)!!

        ctrl.startNewChatFromQuickNote(note2.noteId)
        ctrl.updateNewSessionForm { it.copy(sendInitialPromptImmediately = true) }
        val created2 = CompletableDeferred<String>()
        ctrl.submitCreateSession(
            onCreated = { created2.complete(it) },
            cancelQuickNoteAlarm = { cancelledAlarms += it },
            cancelQuickNoteNotification = { cancelledNotifs += it },
        )
        val sid2 = withTimeout(3_000L) { created2.await() }
        assertEquals("sess_qn_2", sid2)
        assertTrue(note2.noteId in cancelledAlarms)
        assertNull(cacheStore.getQuickNote(note2.noteId))
        assertTrue(postedPrompts.any { it.first == "/api/sessions/sess_qn_2/prompt" && it.second.contains("Draft idea for plugin marketplace") })
        assertNull(cacheStore.getComposerDraft("h_qn_chat", "sess_qn_2"))
    }
}
