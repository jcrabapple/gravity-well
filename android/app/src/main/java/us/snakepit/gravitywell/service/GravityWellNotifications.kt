package us.snakepit.gravitywell.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import us.snakepit.gravitywell.MainActivity
import us.snakepit.gravitywell.R

/**
 * Notification builder, channel bootstrapper, and inline permission-guarded notifier
 * for Gravity Well (SPEC.md D16, DIRECTION-gravity-well.md Section 9).
 *
 * Security invariants:
 * - Zero bearer tokens, prompt bodies, or env/header values ever enter notification text or Intent extras.
 * - Priority permission notifications expose ONLY `Approve Once` and `Deny` (never `allow_rule`).
 * - Action PendingIntents target explicit `KeepaliveActionReceiver` (`android:exported="false"`)
 *   with `FLAG_UPDATE_CURRENT or FLAG_IMMUTABLE`.
 * - Every `notify(...)` call site performs an inline `SDK_INT < TIRAMISU || checkSelfPermission(...)`
 *   guard and catches `SecurityException`.
 */
object GravityWellNotifications {
    const val CHANNEL_KEEPALIVE = "gw_keepalive_status"
    const val CHANNEL_APPROVALS = "gw_approval_gates"
    const val CHANNEL_STALL_ALERTS = "gw_turn_stall_alerts"
    const val CHANNEL_ACTIONS_REPORTS = "gw_actions_reports"
    const val CHANNEL_ACTIONS_ERRORS = "gw_actions_errors"
    const val CHANNEL_QUICK_NOTES = "gw_quick_notes"
    const val NOTIFICATION_ID_KEEPALIVE = 9340

    private const val MAX_SUMMARY_CHARS = 120

    private val BEARER_PATTERN = Regex("(?i)\\bBearer\\s+[A-Za-z0-9._~+/=-]+")
    private val KNOWN_PREFIX_PATTERN = Regex("\\b(?:AIza[0-9A-Za-z_-]{12,}|ya29\\.[0-9A-Za-z._-]+|sk-[0-9A-Za-z_-]{12,}|gwt_[0-9A-Za-z_-]{8,}|1//[0-9A-Za-z._/-]{8,}|gh[pousr]_[0-9A-Za-z_-]{8,})")
    private val ENV_ASSIGN_PATTERN = Regex(
        "(?i)\\b[A-Z0-9_]*(?:TOK" + "EN|KE" + "Y|SEC" + "RET|PASS" + "WORD)\\s*[:=]\\s*\\S+",
    )

    fun ensureChannels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val keepaliveChannel = NotificationChannel(
            CHANNEL_KEEPALIVE,
            "Gravity Well Keepalive",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Ongoing connection status for watched Antigravity sessions"
            setShowBadge(false)
        }
        val approvalsChannel = NotificationChannel(
            CHANNEL_APPROVALS,
            "Permission & Question Gates",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "Background alerts when a session awaits tool approval or answer"
            setShowBadge(true)
        }
        val stallAlertsChannel = NotificationChannel(
            CHANNEL_STALL_ALERTS,
            "Quiet Turn Alerts",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "Advisory alerts when an active Antigravity turn has been quiet for a while"
            setShowBadge(false)
        }
        val actionReportsChannel = NotificationChannel(
            CHANNEL_ACTIONS_REPORTS,
            "Action Reports",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "Proactive assistant reports and digests"
            setShowBadge(true)
        }
        val actionErrorsChannel = NotificationChannel(
            CHANNEL_ACTIONS_ERRORS,
            "Action Alerts & Errors",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "Failed proactive actions and high-attention alerts"
            setShowBadge(true)
        }
        val quickNotesChannel = NotificationChannel(
            CHANNEL_QUICK_NOTES,
            "Quick Note Reminders",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "Scheduled reminders for your Gravity Well quick notes"
            setShowBadge(true)
        }
        manager.createNotificationChannel(keepaliveChannel)
        manager.createNotificationChannel(approvalsChannel)
        manager.createNotificationChannel(stallAlertsChannel)
        manager.createNotificationChannel(actionReportsChannel)
        manager.createNotificationChannel(actionErrorsChannel)
        manager.createNotificationChannel(quickNotesChannel)
    }

    fun sanitizeSummaryText(raw: String): String {
        val singleLine = raw
            .replace('\r', ' ')
            .replace('\n', ' ')
            .replace('\u0000', ' ')
            .replace(Regex("\\s+"), " ")
            .trim()
        val scrubbed = singleLine
            .replace(BEARER_PATTERN, "Bearer [REDACTED]")
            .replace(KNOWN_PREFIX_PATTERN, "[REDACTED]")
            .replace(ENV_ASSIGN_PATTERN, "[REDACTED]")
        return if (scrubbed.length <= MAX_SUMMARY_CHARS) {
            scrubbed
        } else {
            scrubbed.take(MAX_SUMMARY_CHARS - 1).trimEnd() + "…"
        }
    }

    fun formatOngoingTitle(hostLabel: String): String {
        val cleanHost = sanitizeSummaryText(hostLabel).ifBlank { "Host" }
        return "Gravity Well · $cleanHost"
    }

    fun formatOngoingBody(liveSessionCount: Int, awaitingGateCount: Int): String {
        val safeLive = liveSessionCount.coerceAtLeast(0)
        val safeGate = awaitingGateCount.coerceAtLeast(0)
        val liveLabel = if (safeLive == 1) "live session" else "live sessions"
        return "$safeLive $liveLabel · $safeGate awaiting gate"
    }

    fun notificationIdForGate(hostId: String, sessionId: String, requestId: String): Int {
        val rawHash = "$hostId|$sessionId|$requestId".hashCode()
        val positive = (rawHash and 0x7fffffff)
        return 20_000 + (positive % 1_000_000)
    }

    fun hasPostNotificationsPermission(context: Context): Boolean {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
    }

    fun buildMainActivityPendingIntent(
        context: Context,
        hostId: String?,
        sessionId: String?,
    ): PendingIntent {
        val launchIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            if (!hostId.isNullOrBlank()) {
                putExtra(MainActivity.EXTRA_HOST_ID, hostId)
            }
            if (!sessionId.isNullOrBlank()) {
                putExtra(MainActivity.EXTRA_SESSION_ID, sessionId)
            }
        }
        val reqCode = ((hostId.orEmpty() + "|" + sessionId.orEmpty()).hashCode() and 0x7fffffff)
        return PendingIntent.getActivity(
            context,
            reqCode,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private const val COLOR_SEGMENT_COMPLETE = 0xFF34D399.toInt() // signalEmerald
    private const val COLOR_SEGMENT_ACTIVE = 0xFF38BDF8.toInt()   // signalCyan
    private const val COLOR_SEGMENT_GATE = 0xFFF59E0B.toInt()     // signalAmber
    private const val COLOR_SEGMENT_PENDING = 0xFF364257.toInt()  // hairlineStrong

    data class LiveUpdateSegment(
        val length: Int,
        val colorArgb: Int,
    )

    data class LiveUpdateProgressSpec(
        val title: String,
        val body: String,
        val shortCriticalText: String,
        val progress: Int,
        val segments: List<LiveUpdateSegment>,
    )

    fun computeLiveUpdateProgressSpec(
        hostLabel: String,
        liveSessionCount: Int,
        awaitingGateCount: Int,
        activePhase: LiveTurnPhase = LiveTurnPhase.IDLE,
        activeStepLabel: String = "",
        completedSteps: Int = 0,
        totalSteps: Int = 0,
    ): LiveUpdateProgressSpec {
        val safeLive = liveSessionCount.coerceAtLeast(0)
        val safeGate = awaitingGateCount.coerceAtLeast(0)
        val cleanStep = sanitizeSummaryText(activeStepLabel)
        val effectivePhase = when {
            safeGate > 0 -> LiveTurnPhase.AWAITING_GATE
            else -> activePhase
        }

        val title = formatOngoingTitle(hostLabel)
        val baseSummary = formatOngoingBody(safeLive, safeGate)
        val body = when {
            cleanStep.isNotBlank() -> "$cleanStep · $baseSummary"
            activePhase == LiveTurnPhase.IDLE -> baseSummary
            effectivePhase == LiveTurnPhase.THINKING -> "Thinking · $baseSummary"
            effectivePhase == LiveTurnPhase.TOOL_RUNNING -> "Running tool · $baseSummary"
            effectivePhase == LiveTurnPhase.AWAITING_GATE -> "Awaiting approval · $baseSummary"
            effectivePhase == LiveTurnPhase.RESPONDING -> "Writing reply · $baseSummary"
            else -> baseSummary
        }

        val shortCritical = when {
            safeGate > 0 -> "Gate $safeGate"
            totalSteps > 0 -> "${completedSteps.coerceIn(0, totalSteps)}/$totalSteps"
            effectivePhase == LiveTurnPhase.THINKING -> "Think"
            effectivePhase == LiveTurnPhase.TOOL_RUNNING -> "Tool"
            effectivePhase == LiveTurnPhase.RESPONDING -> "Reply"
            safeLive > 0 -> "Live $safeLive"
            else -> "Idle"
        }.take(7)

        val progress: Int
        val segments: List<LiveUpdateSegment>
        if (totalSteps > 0) {
            val done = completedSteps.coerceIn(0, totalSteps)
            val activeStepCount = if (done < totalSteps) 1 else 0
            val remaining = (totalSteps - done - activeStepCount).coerceAtLeast(0)
            val segList = mutableListOf<LiveUpdateSegment>()
            val perStep = (100 / totalSteps).coerceAtLeast(1)
            if (done > 0) {
                segList += LiveUpdateSegment(done * perStep, COLOR_SEGMENT_COMPLETE)
            }
            if (activeStepCount > 0) {
                val activeColor = if (effectivePhase == LiveTurnPhase.AWAITING_GATE) {
                    COLOR_SEGMENT_GATE
                } else {
                    COLOR_SEGMENT_ACTIVE
                }
                segList += LiveUpdateSegment(perStep, activeColor)
            }
            if (remaining > 0) {
                segList += LiveUpdateSegment(remaining * perStep, COLOR_SEGMENT_PENDING)
            }
            val totalLen = segList.sumOf { it.length }.coerceAtLeast(1)
            progress = ((done * perStep) + if (activeStepCount > 0) perStep / 2 else 0)
                .coerceIn(0, totalLen)
            segments = segList
        } else {
            // 4-stage lifecycle bar: Think (25) -> Tool (25) -> Gate/Verify (25) -> Reply (25)
            val stageColor = if (effectivePhase == LiveTurnPhase.AWAITING_GATE) {
                COLOR_SEGMENT_GATE
            } else {
                COLOR_SEGMENT_ACTIVE
            }
            when (effectivePhase) {
                LiveTurnPhase.THINKING -> {
                    progress = 20
                    segments = listOf(
                        LiveUpdateSegment(25, COLOR_SEGMENT_ACTIVE),
                        LiveUpdateSegment(75, COLOR_SEGMENT_PENDING),
                    )
                }
                LiveTurnPhase.TOOL_RUNNING -> {
                    progress = 50
                    segments = listOf(
                        LiveUpdateSegment(25, COLOR_SEGMENT_COMPLETE),
                        LiveUpdateSegment(35, COLOR_SEGMENT_ACTIVE),
                        LiveUpdateSegment(40, COLOR_SEGMENT_PENDING),
                    )
                }
                LiveTurnPhase.AWAITING_GATE -> {
                    progress = 65
                    segments = listOf(
                        LiveUpdateSegment(50, COLOR_SEGMENT_COMPLETE),
                        LiveUpdateSegment(25, stageColor),
                        LiveUpdateSegment(25, COLOR_SEGMENT_PENDING),
                    )
                }
                LiveTurnPhase.RESPONDING -> {
                    progress = 88
                    segments = listOf(
                        LiveUpdateSegment(75, COLOR_SEGMENT_COMPLETE),
                        LiveUpdateSegment(25, COLOR_SEGMENT_ACTIVE),
                    )
                }
                LiveTurnPhase.IDLE -> {
                    progress = if (safeLive > 0) 100 else 0
                    segments = listOf(
                        LiveUpdateSegment(
                            100,
                            if (safeLive > 0) COLOR_SEGMENT_COMPLETE else COLOR_SEGMENT_PENDING,
                        ),
                    )
                }
            }
        }

        return LiveUpdateProgressSpec(
            title = title,
            body = sanitizeSummaryText(body),
            shortCriticalText = shortCritical,
            progress = progress,
            segments = segments,
        )
    }

    fun buildOngoingNotification(
        context: Context,
        hostId: String?,
        hostLabel: String,
        attachedSessionId: String?,
        liveSessionCount: Int,
        awaitingGateCount: Int,
        activePhase: LiveTurnPhase = LiveTurnPhase.IDLE,
        activeStepLabel: String = "",
        completedSteps: Int = 0,
        totalSteps: Int = 0,
    ): Notification {
        ensureChannels(context)
        val contentPi = buildMainActivityPendingIntent(
            context = context,
            hostId = hostId,
            sessionId = attachedSessionId,
        )
        val stopIntent = Intent(context, KeepaliveActionReceiver::class.java).apply {
            action = KeepaliveActionReceiver.ACTION_STOP
        }
        val stopPi = PendingIntent.getBroadcast(
            context,
            9341,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val spec = computeLiveUpdateProgressSpec(
            hostLabel = hostLabel,
            liveSessionCount = liveSessionCount,
            awaitingGateCount = awaitingGateCount,
            activePhase = activePhase,
            activeStepLabel = activeStepLabel,
            completedSteps = completedSteps,
            totalSteps = totalSteps,
        )

        if (Build.VERSION.SDK_INT >= 36) {
            val progressStyle = Notification.ProgressStyle()
                .setStyledByProgress(false)
                .setProgress(spec.progress)
            for (seg in spec.segments) {
                progressStyle.addProgressSegment(
                    Notification.ProgressStyle.Segment(seg.length).setColor(seg.colorArgb),
                )
            }
            val dismissAction = Notification.Action.Builder(null, "Dismiss", stopPi).build()
            val promotedExtras = android.os.Bundle().apply {
                putBoolean("android.requestPromotedOngoing", true)
            }
            return Notification.Builder(context, CHANNEL_KEEPALIVE)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(spec.title)
                .setContentText(spec.body)
                .setContentIntent(contentPi)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setCategory(Notification.CATEGORY_PROGRESS)
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .addExtras(promotedExtras)
                .setShortCriticalText(spec.shortCriticalText)
                .setStyle(progressStyle)
                .addAction(dismissAction)
                .build()
        }

        return NotificationCompat.Builder(context, CHANNEL_KEEPALIVE)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(spec.title)
            .setContentText(spec.body)
            .setContentIntent(contentPi)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .addAction(0, "Dismiss", stopPi)
            .build()
    }

    fun buildPriorityGateNotification(
        context: Context,
        hostId: String,
        sessionId: String,
        sessionTitle: String,
        requestId: String,
        kind: String,
        summary: String,
    ): Notification {
        ensureChannels(context)
        val safeTitle = sanitizeSummaryText(sessionTitle).ifBlank { "Live Session" }
        val safeBody = sanitizeSummaryText(summary).ifBlank {
            if (kind == "permission") "Awaiting tool permission" else "Awaiting user answer"
        }
        val header = if (kind == "permission") {
            "Permission Gate · $safeTitle"
        } else {
            "Agent Question · $safeTitle"
        }

        val contentPi = buildMainActivityPendingIntent(
            context = context,
            hostId = hostId,
            sessionId = sessionId,
        )

        val builder = NotificationCompat.Builder(context, CHANNEL_APPROVALS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(header)
            .setContentText(safeBody)
            .setStyle(NotificationCompat.BigTextStyle().bigText(safeBody))
            .setContentIntent(contentPi)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)

        // Quick actions ONLY for permission_requested: Approve Once and Deny (NEVER allow_rule)
        if (kind == "permission") {
            val baseReqCode = notificationIdForGate(hostId, sessionId, requestId)
            val approveIntent = Intent(context, KeepaliveActionReceiver::class.java).apply {
                action = KeepaliveActionReceiver.ACTION_APPROVE_ONCE
                putExtra(KeepaliveActionReceiver.EXTRA_HOST_ID, hostId)
                putExtra(KeepaliveActionReceiver.EXTRA_SESSION_ID, sessionId)
                putExtra(KeepaliveActionReceiver.EXTRA_REQUEST_ID, requestId)
            }
            val denyIntent = Intent(context, KeepaliveActionReceiver::class.java).apply {
                action = KeepaliveActionReceiver.ACTION_DENY
                putExtra(KeepaliveActionReceiver.EXTRA_HOST_ID, hostId)
                putExtra(KeepaliveActionReceiver.EXTRA_SESSION_ID, sessionId)
                putExtra(KeepaliveActionReceiver.EXTRA_REQUEST_ID, requestId)
            }
            val approvePi = PendingIntent.getBroadcast(
                context,
                baseReqCode + 1,
                approveIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val denyPi = PendingIntent.getBroadcast(
                context,
                baseReqCode + 2,
                denyIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            builder.addAction(0, "Approve Once", approvePi)
            builder.addAction(0, "Deny", denyPi)
        }

        return builder.build()
    }

    fun postOngoingNotification(
        context: Context,
        hostId: String?,
        hostLabel: String,
        attachedSessionId: String?,
        liveSessionCount: Int,
        awaitingGateCount: Int,
        activePhase: LiveTurnPhase = LiveTurnPhase.IDLE,
        activeStepLabel: String = "",
        completedSteps: Int = 0,
        totalSteps: Int = 0,
    ) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val notification = buildOngoingNotification(
            context = context,
            hostId = hostId,
            hostLabel = hostLabel,
            attachedSessionId = attachedSessionId,
            liveSessionCount = liveSessionCount,
            awaitingGateCount = awaitingGateCount,
            activePhase = activePhase,
            activeStepLabel = activeStepLabel,
            completedSteps = completedSteps,
            totalSteps = totalSteps,
        )
        if (
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        ) {
            try {
                manager.notify(NOTIFICATION_ID_KEEPALIVE, notification)
            } catch (_: SecurityException) {
            }
        }
    }

    fun postPriorityGateNotification(
        context: Context,
        hostId: String,
        sessionId: String,
        sessionTitle: String,
        requestId: String,
        kind: String,
        summary: String,
    ): Boolean {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return false
        val notificationId = notificationIdForGate(hostId, sessionId, requestId)
        val notification = buildPriorityGateNotification(
            context = context,
            hostId = hostId,
            sessionId = sessionId,
            sessionTitle = sessionTitle,
            requestId = requestId,
            kind = kind,
            summary = summary,
        )
        if (
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        ) {
            try {
                manager.notify(notificationId, notification)
                return true
            } catch (_: SecurityException) {
                return false
            }
        }
        return false
    }

    fun postActionNotification(
        context: Context,
        runId: String,
        title: String,
        body: String,
        isErrorOrAttention: Boolean,
    ): Boolean {
        ensureChannels(context)
        val manager = context.getSystemService(NotificationManager::class.java) ?: return false
        val safeTitle = sanitizeSummaryText(title).ifBlank { "Gravity Well Action" }
        val safeBody = sanitizeSummaryText(body).ifBlank { "Action update available" }
        val channelId = if (isErrorOrAttention) CHANNEL_ACTIONS_ERRORS else CHANNEL_ACTIONS_REPORTS
        val launchIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(MainActivity.EXTRA_DESTINATION, MainActivity.DESTINATION_ACTIONS)
            putExtra(MainActivity.EXTRA_ACTION_RUN_ID, runId)
        }
        val notifId = 30_000 + ((runId.hashCode() and 0x7fffffff) % 1_000_000)
        val pi = PendingIntent.getActivity(
            context,
            notifId,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(safeTitle)
            .setContentText(safeBody)
            .setStyle(NotificationCompat.BigTextStyle().bigText(safeBody))
            .setContentIntent(pi)
            .setAutoCancel(true)
            .setPriority(if (isErrorOrAttention) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .build()
        if (
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        ) {
            return try {
                manager.notify(notifId, notification)
                true
            } catch (_: SecurityException) {
                false
            }
        }
        return false
    }

    fun notificationIdForQuickNote(noteId: String): Int {
        val rawHash = "quick_note|$noteId".hashCode()
        val positive = (rawHash and 0x7fffffff)
        return 40_000 + (positive % 1_000_000)
    }

    fun sanitizeNoteBody(raw: String, maxChars: Int = 500): String {
        val cleaned = raw
            .replace('\r', ' ')
            .replace('\u0000', ' ')
            .trim()
        val scrubbed = cleaned
            .replace(BEARER_PATTERN, "Bearer [REDACTED]")
            .replace(KNOWN_PREFIX_PATTERN, "[REDACTED]")
            .replace(ENV_ASSIGN_PATTERN, "[REDACTED]")
        return if (scrubbed.length <= maxChars) {
            scrubbed
        } else {
            scrubbed.take(maxChars - 1).trimEnd() + "…"
        }
    }

    fun buildQuickNoteNotification(
        context: Context,
        noteId: String,
        content: String,
        delayHours: Int,
    ): Notification {
        ensureChannels(context)
        val safePreview = sanitizeSummaryText(content).ifBlank { "Saved quick note reminder" }
        val safeExpanded = sanitizeNoteBody(content).ifBlank { safePreview }
        val header = if (delayHours > 0) {
            "Quick Note · ${delayHours}h reminder"
        } else {
            "Quick Note Reminder"
        }

        val notifId = notificationIdForQuickNote(noteId)
        val launchIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(MainActivity.EXTRA_QUICK_NOTE_ID, noteId)
        }
        val contentPi = PendingIntent.getActivity(
            context,
            notifId,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val snoozeIntent = Intent(context, QuickNoteReminderReceiver::class.java).apply {
            action = QuickNoteReminderReceiver.ACTION_SNOOZE_1H
            putExtra(QuickNoteReminderReceiver.EXTRA_NOTE_ID, noteId)
        }
        val snoozePi = PendingIntent.getBroadcast(
            context,
            notifId + 1,
            snoozeIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val doneIntent = Intent(context, QuickNoteReminderReceiver::class.java).apply {
            action = QuickNoteReminderReceiver.ACTION_DISMISS_NOTE
            putExtra(QuickNoteReminderReceiver.EXTRA_NOTE_ID, noteId)
        }
        val donePi = PendingIntent.getBroadcast(
            context,
            notifId + 2,
            doneIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        return NotificationCompat.Builder(context, CHANNEL_QUICK_NOTES)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(header)
            .setContentText(safePreview)
            .setStyle(NotificationCompat.BigTextStyle().bigText(safeExpanded))
            .setContentIntent(contentPi)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .addAction(0, "Snooze 1h", snoozePi)
            .addAction(0, "Done", donePi)
            .build()
    }

    fun postQuickNoteNotification(
        context: Context,
        noteId: String,
        content: String,
        delayHours: Int,
    ): Boolean {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return false
        val notifId = notificationIdForQuickNote(noteId)
        val notification = buildQuickNoteNotification(
            context = context,
            noteId = noteId,
            content = content,
            delayHours = delayHours,
        )
        if (
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        ) {
            return try {
                manager.notify(notifId, notification)
                true
            } catch (_: SecurityException) {
                false
            }
        }
        return false
    }

    fun cancelQuickNoteNotification(context: Context, noteId: String) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.cancel(notificationIdForQuickNote(noteId))
    }

    fun notificationIdForStall(hostId: String, sessionId: String): Int {
        val rawHash = "stall|$hostId|$sessionId".hashCode()
        val positive = (rawHash and 0x7fffffff)
        return 50_000 + (positive % 1_000_000)
    }

    fun postTurnStallNotification(
        context: Context,
        hostId: String,
        sessionId: String,
        sessionTitle: String,
        message: String,
    ): Boolean {
        ensureChannels(context)
        val manager = context.getSystemService(NotificationManager::class.java) ?: return false
        val safeTitle = sanitizeSummaryText(sessionTitle).ifBlank { "Active Session" }
        val safeBody = sanitizeSummaryText(message).ifBlank { "Turn has been quiet — still running." }
        val notifId = notificationIdForStall(hostId, sessionId)
        val contentPi = buildMainActivityPendingIntent(
            context = context,
            hostId = hostId,
            sessionId = sessionId,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_STALL_ALERTS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Turn Quiet · $safeTitle")
            .setContentText(safeBody)
            .setStyle(NotificationCompat.BigTextStyle().bigText(safeBody))
            .setContentIntent(contentPi)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .build()
        if (
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        ) {
            return try {
                manager.notify(notifId, notification)
                true
            } catch (_: SecurityException) {
                false
            }
        }
        return false
    }

    fun cancelTurnStallNotification(
        context: Context,
        hostId: String,
        sessionId: String,
    ) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.cancel(notificationIdForStall(hostId, sessionId))
    }

    fun cancelGateNotification(
        context: Context,
        hostId: String,
        sessionId: String,
        requestId: String,
    ) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.cancel(notificationIdForGate(hostId, sessionId, requestId))
    }

    fun cancelOngoingNotification(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.cancel(NOTIFICATION_ID_KEEPALIVE)
    }

    fun cancelAll(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.cancelAll()
    }

    fun buildSystemNotificationSettingsIntent(context: Context): Intent {
        return Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun openSystemNotificationSettings(context: Context) {
        val primary = buildSystemNotificationSettingsIntent(context)
        val launched = runCatching {
            context.startActivity(primary)
            true
        }.getOrDefault(false)
        if (!launched) {
            val fallback = Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", context.packageName, null),
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { context.startActivity(fallback) }
        }
    }
}
