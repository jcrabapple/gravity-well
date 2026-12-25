package us.snakepit.gravitywell.widget

import android.content.Context
import android.view.View
import android.widget.FrameLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import us.snakepit.gravitywell.R
import us.snakepit.gravitywell.cache.CachedActionRun
import us.snakepit.gravitywell.cache.CachedQuickNote
import us.snakepit.gravitywell.cache.CachedSession
import us.snakepit.gravitywell.ui.actions.ActionRunDto
import us.snakepit.gravitywell.ui.actions.ActionsSummaryDto
import us.snakepit.gravitywell.ui.observatory.ObservatoryFullStatusDto
import us.snakepit.gravitywell.ui.observatory.QuotaHealthTier
import us.snakepit.gravitywell.ui.observatory.RemoteControlStatusDto
import us.snakepit.gravitywell.ui.observatory.UpdaterStatusDto
import us.snakepit.gravitywell.ui.sessions.ExternalSessionPresenceDto
import us.snakepit.gravitywell.ui.sessions.HostVitalsSummaryDto

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class HomeScreenWidgetsTest {

    private val nowMs = Instant.parse("2026-12-22T20:00:00Z").toEpochMilli()

    // ── Quick Launch Widget ─────────────────────────────────────────────────

    @Test
    fun `quick launch summarizes active gates, pending notes, and unread error actions`() {
        val sessions = listOf(
            CachedSession(
                hostId = "h1",
                sessionId = "s1",
                title = "Deploy review",
                cwd = "/home/jason/projects/gravity-well",
                status = "awaiting_approval",
                isLive = true,
                updatedAt = "2026-12-22T19:59:00Z",
            ),
            CachedSession(
                hostId = "h1",
                sessionId = "s2",
                title = "Refactor",
                cwd = "/home/jason/projects/feedecho",
                status = "running",
                isLive = true,
                updatedAt = "2026-12-22T19:55:00Z",
            ),
        )
        val runs = listOf(
            CachedActionRun(
                hostId = "h1",
                runId = "r1",
                jobId = "j1",
                jobName = "Nightly CI",
                status = "failed",
                attentionLevel = "error",
                isRead = false,
                isStarred = false,
                isArchived = false,
                payloadJson = "{}",
                startedAt = "2026-12-22T19:50:00Z",
            ),
            CachedActionRun(
                hostId = "h1",
                runId = "r2",
                jobId = "j2",
                jobName = "Digest",
                status = "succeeded",
                attentionLevel = "normal",
                isRead = false,
                isStarred = false,
                isArchived = false,
                payloadJson = "{}",
                startedAt = "2026-12-22T19:40:00Z",
            ),
            CachedActionRun(
                hostId = "h1",
                runId = "r3",
                jobId = "j3",
                jobName = "Archived",
                status = "succeeded",
                attentionLevel = "normal",
                isRead = false,
                isStarred = false,
                isArchived = true,
                payloadJson = "{}",
                startedAt = "2026-12-22T19:30:00Z",
            ),
        )
        val notes = listOf(
            CachedQuickNote("n1", "Fix parser", 4, nowMs - 10_000, nowMs + 10_000, fired = false),
            CachedQuickNote("n2", "Already fired", 2, nowMs - 20_000, nowMs - 5_000, fired = true),
        )

        val state = QuickLaunchWidgetExtractor.buildDisplayState(
            hostLabel = "aurora",
            sessions = sessions,
            actionRuns = runs,
            quickNotes = notes,
        )

        assertTrue(state.hasHost)
        assertEquals("New chat", state.title)
        assertEquals("aurora · 1 awaiting approval", state.subtitle)
        assertEquals(WidgetTone.WARNING, state.statusTone)
        assertEquals(1, state.pendingNotesCount)
        assertEquals(2, state.actionsBadgeCount)
        assertEquals(WidgetTone.CRITICAL, state.actionsBadgeTone)

        val context = ApplicationProvider.getApplicationContext<Context>()
        val applied = QuickLaunchWidgetUpdater.buildRemoteViews(context, state).apply(context, FrameLayout(context))
        assertEquals("New chat", applied.findViewById<TextView>(R.id.ql_primary_title).text.toString())
        assertEquals("aurora · 1 awaiting approval", applied.findViewById<TextView>(R.id.ql_primary_subtitle).text.toString())
        assertEquals(View.VISIBLE, applied.findViewById<TextView>(R.id.ql_notes_badge).visibility)
        assertEquals("1", applied.findViewById<TextView>(R.id.ql_notes_badge).text.toString())
        assertEquals(View.VISIBLE, applied.findViewById<TextView>(R.id.ql_actions_badge).visibility)
        assertEquals("2", applied.findViewById<TextView>(R.id.ql_actions_badge).text.toString())
    }

    @Test
    fun `quick launch hides badges when counts are zero and handles missing host`() {
        val state = QuickLaunchWidgetExtractor.buildDisplayState(
            hostLabel = null,
            sessions = emptyList(),
            actionRuns = emptyList(),
            quickNotes = emptyList(),
        )
        assertFalse(state.hasHost)
        assertEquals("Tap to connect host", state.subtitle)

        val context = ApplicationProvider.getApplicationContext<Context>()
        val applied = QuickLaunchWidgetUpdater.buildRemoteViews(context, state).apply(context, FrameLayout(context))
        assertEquals(View.GONE, applied.findViewById<TextView>(R.id.ql_notes_badge).visibility)
        assertEquals(View.GONE, applied.findViewById<TextView>(R.id.ql_actions_badge).visibility)
    }

    @Test
    fun `quick launch prefers authoritative action summary over stale unread cache rows`() {
        val staleUnreadRuns = (1..12).map { i ->
            CachedActionRun(
                hostId = "h1",
                runId = "stale_$i",
                jobId = "j1",
                jobName = "Old Job",
                status = "completed",
                attentionLevel = "normal",
                isRead = false,
                isStarred = false,
                isArchived = false,
                payloadJson = "{}",
                startedAt = "2026-12-22T18:00:00Z",
            )
        }
        val clearedSummary = ActionsSummaryDto(
            actionsEnabled = true,
            unreadInbox = 0,
            attentionCount = 0,
            unreadErrorsCount = 0,
        )

        val clearedState = QuickLaunchWidgetExtractor.buildDisplayState(
            hostLabel = "aurora",
            sessions = emptyList(),
            actionRuns = staleUnreadRuns,
            quickNotes = emptyList(),
            actionSummary = clearedSummary,
        )
        assertEquals(0, clearedState.actionsBadgeCount)

        val context = ApplicationProvider.getApplicationContext<Context>()
        val clearedViews = QuickLaunchWidgetUpdater.buildRemoteViews(context, clearedState).apply(context, FrameLayout(context))
        assertEquals(View.GONE, clearedViews.findViewById<TextView>(R.id.ql_actions_badge).visibility)

        val attnSummary = ActionsSummaryDto(
            actionsEnabled = true,
            unreadInbox = 3,
            attentionCount = 1,
            unreadErrorsCount = 0,
        )
        val attnState = QuickLaunchWidgetExtractor.buildDisplayState(
            hostLabel = "aurora",
            sessions = emptyList(),
            actionRuns = staleUnreadRuns,
            quickNotes = emptyList(),
            actionSummary = attnSummary,
        )
        assertEquals(3, attnState.actionsBadgeCount)
        assertEquals(WidgetTone.WARNING, attnState.actionsBadgeTone)
    }

    @Test
    fun `quick launch fallback excludes quiet and skipped runs from unread count`() {
        val runs = listOf(
            CachedActionRun(
                hostId = "h1",
                runId = "r_gate",
                jobId = "j1",
                jobName = "Stitch Gate",
                status = "skipped_by_gate",
                attentionLevel = "quiet",
                isRead = false,
                isStarred = false,
                isArchived = false,
                payloadJson = "{}",
                startedAt = "2026-12-22T19:50:00Z",
            ),
            CachedActionRun(
                hostId = "h1",
                runId = "r_silent",
                jobId = "j2",
                jobName = "Repo Health",
                status = "silent",
                attentionLevel = "quiet",
                isRead = false,
                isStarred = false,
                isArchived = false,
                payloadJson = "{}",
                startedAt = "2026-12-22T19:45:00Z",
            ),
            CachedActionRun(
                hostId = "h1",
                runId = "r_real",
                jobId = "j3",
                jobName = "Daily Digest",
                status = "completed",
                attentionLevel = "normal",
                isRead = false,
                isStarred = false,
                isArchived = false,
                payloadJson = "{}",
                startedAt = "2026-12-22T19:40:00Z",
            ),
        )

        val state = QuickLaunchWidgetExtractor.buildDisplayState(
            hostLabel = "aurora",
            sessions = emptyList(),
            actionRuns = runs,
            quickNotes = emptyList(),
            actionSummary = null,
        )
        assertEquals(1, state.actionsBadgeCount)
        assertEquals(WidgetTone.CYAN, state.actionsBadgeTone)
    }

    // ── Live Sessions Widget ────────────────────────────────────────────────

    @Test
    fun `live sessions prioritizes approval gates, then running, then live idle, capped at 3 rows`() {
        val sessions = listOf(
            CachedSession(
                hostId = "h1",
                sessionId = "s_closed",
                title = "Old closed chat",
                cwd = "/home/jason/projects/old",
                status = "closed",
                isLive = false,
                updatedAt = "2026-12-22T19:59:00Z",
            ),
            CachedSession(
                hostId = "h1",
                sessionId = "s_idle",
                title = "Idle chat",
                cwd = "/home/jason/projects/feedecho",
                status = "idle",
                isLive = true,
                updatedAt = "2026-12-22T19:45:00Z",
            ),
            CachedSession(
                hostId = "h1",
                sessionId = "s_run",
                title = "Widget build",
                cwd = "/home/jason/projects/gravity-well",
                status = "running",
                isLive = true,
                updatedAt = "2026-12-22T19:58:00Z",
            ),
            CachedSession(
                hostId = "h1",
                sessionId = "s_gate",
                title = "Permission gate session",
                cwd = "/home/jason/projects/gravity-well",
                status = "awaiting_approval",
                isLive = true,
                updatedAt = "2026-12-22T19:50:00Z",
            ),
            CachedSession(
                hostId = "h1",
                sessionId = "s_arch",
                title = "Archived hidden",
                cwd = "/home/jason/projects/hidden",
                status = "archived",
                isLive = false,
                isArchived = true,
                updatedAt = "2026-12-22T19:59:30Z",
            ),
        )

        val state = LiveSessionsWidgetExtractor.buildDisplayState(
            hostId = "h1",
            hostLabel = "aurora",
            sessions = sessions,
            nowEpochMillis = nowMs,
        )

        assertEquals(WidgetTone.WARNING, state.headerTone)
        assertEquals("aurora · 3 active · 1 gate", state.subtitle)
        assertEquals(3, state.rows.size)
        assertEquals("s_gate", state.rows[0].sessionId)
        assertEquals("GATE", state.rows[0].badgeText)
        assertEquals(WidgetTone.WARNING, state.rows[0].tone)
        assertEquals("s_run", state.rows[1].sessionId)
        assertEquals("RUN", state.rows[1].badgeText)
        assertEquals(WidgetTone.CYAN, state.rows[1].tone)
        assertEquals("s_idle", state.rows[2].sessionId)
        assertEquals("IDLE", state.rows[2].badgeText)
        assertEquals("feedecho · 15m ago", state.rows[2].meta)

        val context = ApplicationProvider.getApplicationContext<Context>()
        val applied = LiveSessionsWidgetUpdater.buildRemoteViews(context, state).apply(context, FrameLayout(context))
        assertEquals(View.GONE, applied.findViewById<View>(R.id.ls_empty_container).visibility)
        assertEquals(View.VISIBLE, applied.findViewById<View>(R.id.ls_rows_container).visibility)
        assertEquals("Permission gate session", applied.findViewById<TextView>(R.id.ls_row_1_title).text.toString())
        assertEquals("GATE", applied.findViewById<TextView>(R.id.ls_row_1_badge).text.toString())
        assertEquals("Widget build", applied.findViewById<TextView>(R.id.ls_row_2_title).text.toString())
        assertEquals("Idle chat", applied.findViewById<TextView>(R.id.ls_row_3_title).text.toString())
    }

    @Test
    fun `live sessions renders empty state when no visible sessions exist`() {
        val state = LiveSessionsWidgetExtractor.buildDisplayState(
            hostId = "h1",
            hostLabel = "aurora",
            sessions = emptyList(),
            nowEpochMillis = nowMs,
        )
        assertTrue(state.rows.isEmpty())
        assertEquals("No active sessions", state.emptyTitle)

        val context = ApplicationProvider.getApplicationContext<Context>()
        val applied = LiveSessionsWidgetUpdater.buildRemoteViews(context, state).apply(context, FrameLayout(context))
        assertEquals(View.VISIBLE, applied.findViewById<View>(R.id.ls_empty_container).visibility)
        assertEquals(View.GONE, applied.findViewById<View>(R.id.ls_rows_container).visibility)
    }

    // ── Actions Inbox Widget ────────────────────────────────────────────────

    @Test
    fun `actions inbox prioritizes unread errors and attention runs over read reports`() {
        val runs = listOf(
            ActionRunDto(
                runId = "r_read",
                jobId = "j1",
                jobName = "Nightly Backup",
                status = "succeeded",
                attentionLevel = "normal",
                summary = "Verified 3.2 GiB snapshot",
                isRead = true,
                startedAt = "2026-12-22T18:00:00Z",
            ),
            ActionRunDto(
                runId = "r_attn",
                jobId = "j2",
                jobName = "Morning Briefing",
                status = "succeeded",
                attentionLevel = "attention",
                attentionReason = "2 PRs need review",
                summary = "Summary fallback",
                isRead = false,
                startedAt = "2026-12-22T19:30:00Z",
            ),
            ActionRunDto(
                runId = "r_err",
                jobId = "j3",
                jobName = "Deploy Check",
                status = "failed",
                attentionLevel = "error",
                errorMessage = "SSH handshake timeout",
                isRead = false,
                startedAt = "2026-12-22T19:10:00Z",
            ),
        )

        val state = ActionsInboxWidgetExtractor.buildDisplayState(
            hostLabel = "aurora",
            runs = runs,
            enabledJobsCount = 3,
            totalJobsCount = 4,
            nowEpochMillis = nowMs,
        )

        assertEquals(WidgetTone.CRITICAL, state.headerTone)
        assertEquals("1 ERR", state.summaryPillText)
        assertEquals(WidgetTone.CRITICAL, state.summaryPillTone)
        assertEquals("aurora · 1 error · 2 unread", state.subtitle)
        assertEquals(3, state.rows.size)
        assertEquals("r_err", state.rows[0].runId)
        assertEquals("ERR", state.rows[0].badgeText)
        assertEquals("SSH handshake timeout", state.rows[0].summary)
        assertEquals("r_attn", state.rows[1].runId)
        assertEquals("ATTN", state.rows[1].badgeText)
        assertEquals("2 PRs need review", state.rows[1].summary)
        assertEquals("r_read", state.rows[2].runId)
        assertEquals("2h", state.rows[2].badgeText)

        val context = ApplicationProvider.getApplicationContext<Context>()
        val applied = ActionsInboxWidgetUpdater.buildRemoteViews(context, state).apply(context, FrameLayout(context))
        assertEquals(View.VISIBLE, applied.findViewById<TextView>(R.id.ai_summary_pill).visibility)
        assertEquals("1 ERR", applied.findViewById<TextView>(R.id.ai_summary_pill).text.toString())
        assertEquals("Deploy Check", applied.findViewById<TextView>(R.id.ai_row_1_title).text.toString())
        assertEquals("Morning Briefing", applied.findViewById<TextView>(R.id.ai_row_2_title).text.toString())
        assertEquals("Nightly Backup", applied.findViewById<TextView>(R.id.ai_row_3_title).text.toString())
    }

    @Test
    fun `actions inbox shows clear empty state when all caught up with no runs`() {
        val state = ActionsInboxWidgetExtractor.buildDisplayState(
            hostLabel = "aurora",
            runs = emptyList(),
            enabledJobsCount = 2,
            totalJobsCount = 2,
            nowEpochMillis = nowMs,
        )

        assertEquals(WidgetTone.HEALTHY, state.headerTone)
        assertNull(state.summaryPillText)
        assertEquals("Inbox clear", state.emptyTitle)
        assertEquals("2 scheduled jobs active", state.emptySubtitle)

        val context = ApplicationProvider.getApplicationContext<Context>()
        val applied = ActionsInboxWidgetUpdater.buildRemoteViews(context, state).apply(context, FrameLayout(context))
        assertEquals(View.GONE, applied.findViewById<TextView>(R.id.ai_summary_pill).visibility)
        assertEquals(View.VISIBLE, applied.findViewById<View>(R.id.ai_empty_container).visibility)
        assertEquals("2 scheduled jobs active", applied.findViewById<TextView>(R.id.ai_empty_subtitle).text.toString())
    }

    @Test
    fun `actions inbox excludes quiet and snoozed runs and respects authoritative summary`() {
        val runs = listOf(
            ActionRunDto(
                runId = "r_quiet",
                jobId = "j1",
                jobName = "Gate Check",
                status = "skipped_by_gate",
                attentionLevel = "quiet",
                isRead = false,
                startedAt = "2026-12-22T19:50:00Z",
            ),
            ActionRunDto(
                runId = "r_snoozed",
                jobId = "j2",
                jobName = "Snoozed Report",
                status = "completed",
                attentionLevel = "normal",
                isRead = false,
                snoozedUntil = "2026-12-22T22:00:00Z",
                startedAt = "2026-12-22T19:40:00Z",
            ),
            ActionRunDto(
                runId = "r_read",
                jobId = "j3",
                jobName = "Daily Roundup",
                status = "completed",
                attentionLevel = "normal",
                isRead = true,
                summary = "All stories summarized",
                startedAt = "2026-12-22T19:30:00Z",
            ),
        )
        val summary = ActionsSummaryDto(
            actionsEnabled = true,
            unreadInbox = 0,
            attentionCount = 0,
            unreadErrorsCount = 0,
            enabledJobs = 4,
            totalJobs = 4,
        )

        val state = ActionsInboxWidgetExtractor.buildDisplayState(
            hostLabel = "aurora",
            runs = runs,
            enabledJobsCount = 4,
            totalJobsCount = 4,
            nowEpochMillis = nowMs,
            summary = summary,
        )

        assertEquals(WidgetTone.HEALTHY, state.headerTone)
        assertNull(state.summaryPillText)
        assertEquals("aurora · All caught up · 4 active jobs", state.subtitle)
        assertEquals(1, state.rows.size)
        assertEquals("r_read", state.rows[0].runId)
    }

    // ── Host Vitals Widget ──────────────────────────────────────────────────

    @Test
    fun `host vitals extracts CPU, RAM, disk tiers and radar daemon state`() {
        val status = ObservatoryFullStatusDto(
            host = HostVitalsSummaryDto(
                cpuPercent = 78.4,
                loadAvg1m = 3.12,
                loadAvg5m = 2.45,
                ramUsedMb = 29_696L,
                ramTotalMb = 32_768L,
                diskUsedGb = 450.0,
                diskTotalGb = 1000.0,
            ),
            externalSessions = listOf(
                ExternalSessionPresenceDto(sessionId = "e1", supervised = true),
                ExternalSessionPresenceDto(sessionId = "e2", supervised = false),
            ),
            activeExternalCount = 2,
            remoteControl = RemoteControlStatusDto(active = true, instanceName = "aurora"),
            updater = UpdaterStatusDto(agyVersion = "1.5.15"),
            checkedAt = "2026-12-22T19:56:00Z",
        )

        val state = HostVitalsWidgetExtractor.buildDisplayState(
            hostLabel = "aurora",
            agyVersion = "1.5.15",
            status = status,
            liveSessionsCount = 2,
            fetchedAtIso = null,
            nowEpochMillis = nowMs,
        )

        // RAM is 90.6% -> CRITICAL, CPU is 78.4% -> WARNING, Disk is 45% -> HEALTHY
        assertEquals(WidgetTone.CRITICAL, state.headerTone)
        assertEquals("aurora · agy 1.5.15 · 4m ago", state.subtitle)

        assertEquals("78%", state.cpu.valueText)
        assertEquals(QuotaHealthTier.WARNING, state.cpu.tier)
        assertEquals("Load 3.12 · 2.45", state.cpu.detailText)

        assertEquals("91%", state.ram.valueText)
        assertEquals(QuotaHealthTier.CRITICAL, state.ram.tier)
        assertEquals("29.0 / 32.0 GiB", state.ram.detailText)

        assertEquals("45%", state.disk.valueText)
        assertEquals(QuotaHealthTier.HEALTHY, state.disk.tier)
        assertEquals("450 / 1000 GB", state.disk.detailText)

        assertEquals("2 active", state.radarValue)
        assertEquals("2 live · 1 host", state.radarDetail)
        assertEquals("RC ON", state.radarBadgeText)
        assertEquals(WidgetTone.HEALTHY, state.radarBadgeTone)

        val context = ApplicationProvider.getApplicationContext<Context>()
        val applied = HostVitalsWidgetUpdater.buildRemoteViews(context, state).apply(context, FrameLayout(context))
        assertEquals("78%", applied.findViewById<TextView>(R.id.hv_cpu_value).text.toString())
        assertEquals("91%", applied.findViewById<TextView>(R.id.hv_ram_value).text.toString())
        assertEquals("45%", applied.findViewById<TextView>(R.id.hv_disk_value).text.toString())
        assertEquals("RC ON", applied.findViewById<TextView>(R.id.hv_radar_badge).text.toString())

        assertEquals(View.VISIBLE, applied.findViewById<ProgressBar>(R.id.hv_cpu_bar_warning).visibility)
        assertEquals(78, applied.findViewById<ProgressBar>(R.id.hv_cpu_bar_warning).progress)
        assertEquals(View.VISIBLE, applied.findViewById<ProgressBar>(R.id.hv_ram_bar_critical).visibility)
        assertEquals(91, applied.findViewById<ProgressBar>(R.id.hv_ram_bar_critical).progress)
        assertEquals(View.VISIBLE, applied.findViewById<ProgressBar>(R.id.hv_disk_bar_healthy).visibility)
        assertEquals(45, applied.findViewById<ProgressBar>(R.id.hv_disk_bar_healthy).progress)
    }

    @Test
    fun `host vitals handles missing status gracefully`() {
        val state = HostVitalsWidgetExtractor.buildDisplayState(
            hostLabel = "aurora",
            agyVersion = "1.5.15",
            status = null,
            liveSessionsCount = 1,
            fetchedAtIso = null,
            nowEpochMillis = nowMs,
        )

        assertTrue(state.hasHost)
        assertEquals("—", state.cpu.valueText)
        assertFalse(state.cpu.hasData)
        assertEquals("1 live", state.radarValue)
        assertEquals("—", state.radarBadgeText)
    }
}
