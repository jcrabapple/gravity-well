package us.snakepit.gravitywell

import android.content.Intent
import android.graphics.Color as AndroidColor
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import kotlinx.coroutines.flow.MutableStateFlow
import us.snakepit.gravitywell.service.AppForegroundTracker
import us.snakepit.gravitywell.service.DeepLinkIntentQueue
import us.snakepit.gravitywell.service.PendingSharePayload
import us.snakepit.gravitywell.service.ShareIntentParser
import us.snakepit.gravitywell.ui.shell.PendingDeepLink
import us.snakepit.gravitywell.ui.shell.TopLevelDestination

class MainActivity : ComponentActivity() {

    internal val deepLinkQueue = DeepLinkIntentQueue()
    private val pendingDestination = MutableStateFlow<TopLevelDestination?>(null)
    private val pendingActionRunId = MutableStateFlow<String?>(null)
    private val pendingQuickNoteId = MutableStateFlow<String?>(null)
    private val pendingLaunchAction = MutableStateFlow<String?>(null)
    private val pendingShare = MutableStateFlow<PendingSharePayload?>(null)
    private val pendingPairingUri = MutableStateFlow<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)

        deepLinkQueue.restoreFromBundle(savedInstanceState)
        val launchedFromHistory = (intent?.flags ?: 0) and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        enqueueAndClearDeepLinkExtras(
            targetIntent = intent,
            allowOneShotIntents = savedInstanceState == null && !launchedFromHistory,
        )

        setContent {
            val headDeepLink by deepLinkQueue.head.collectAsState()
            val requestedDestination by pendingDestination.collectAsState()
            val requestedActionRunId by pendingActionRunId.collectAsState()
            val requestedQuickNoteId by pendingQuickNoteId.collectAsState()
            val requestedLaunchAction by pendingLaunchAction.collectAsState()
            val incomingShare by pendingShare.collectAsState()
            val incomingPairingUri by pendingPairingUri.collectAsState()
            GravityWellApp(
                pendingDeepLink = headDeepLink,
                onDeepLinkConsumed = {
                    val current = headDeepLink
                    if (current != null) {
                        deepLinkQueue.acknowledge(current)
                    }
                },
                requestedDestination = requestedDestination,
                onDestinationConsumed = { pendingDestination.value = null },
                requestedActionRunId = requestedActionRunId,
                onActionRunConsumed = { pendingActionRunId.value = null },
                requestedQuickNoteId = requestedQuickNoteId,
                onQuickNoteConsumed = { pendingQuickNoteId.value = null },
                requestedLaunchAction = requestedLaunchAction,
                onLaunchActionConsumed = { pendingLaunchAction.value = null },
                pendingShare = incomingShare,
                onShareConsumed = { pendingShare.value = null },
                pendingPairingUri = incomingPairingUri,
                onPairingUriConsumed = { pendingPairingUri.value = null },
            )
        }
    }

    override fun onStart() {
        super.onStart()
        AppForegroundTracker.onActivityStarted()
    }

    override fun onStop() {
        AppForegroundTracker.onActivityStopped()
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        enqueueAndClearDeepLinkExtras(intent)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        deepLinkQueue.saveToBundle(outState)
    }

    private fun enqueueAndClearDeepLinkExtras(
        targetIntent: Intent?,
        allowOneShotIntents: Boolean = true,
    ) {
        if (targetIntent == null) return
        // Handle custom URI deep links from ntfy notifications:
        // gravitywell://actions/run/<run_id>, gravitywell://actions/inbox, gravitywell://session/<session_id>
        val uri = targetIntent.data
        if (uri != null && uri.scheme.equals("gravitywell", ignoreCase = true)) {
            val host = uri.host?.lowercase().orEmpty()
            val segments = uri.pathSegments.orEmpty()
            when (host) {
                "actions" -> {
                    pendingDestination.value = TopLevelDestination.ACTIONS
                    if (segments.size >= 2 && segments[0] == "run" && segments[1].isNotBlank()) {
                        pendingActionRunId.value = segments[1].trim()
                    }
                    targetIntent.data = null
                }
                "session" -> {
                    val sid = segments.firstOrNull()?.trim().orEmpty()
                    if (sid.isNotEmpty()) {
                        targetIntent.putExtra(EXTRA_SESSION_ID, sid)
                    }
                    targetIntent.data = null
                }
                "pair" -> {
                    if (allowOneShotIntents) {
                        pendingPairingUri.value = uri.toString()
                    }
                    targetIntent.data = null
                }
            }
        }
        if (deepLinkQueue.enqueueIntent(targetIntent)) {
            targetIntent.removeExtra(EXTRA_SESSION_ID)
            targetIntent.removeExtra(EXTRA_HOST_ID)
        }
        val destRaw = targetIntent.getStringExtra(EXTRA_DESTINATION)?.trim()?.lowercase()
        when (destRaw) {
            DESTINATION_STATUS -> {
                pendingDestination.value = TopLevelDestination.OBSERVATORY
                targetIntent.removeExtra(EXTRA_DESTINATION)
            }
            DESTINATION_ACTIONS -> {
                pendingDestination.value = TopLevelDestination.ACTIONS
                targetIntent.removeExtra(EXTRA_DESTINATION)
            }
            DESTINATION_CHATS -> {
                pendingDestination.value = TopLevelDestination.SESSIONS
                targetIntent.removeExtra(EXTRA_DESTINATION)
            }
        }
        val launchAction = targetIntent.getStringExtra(EXTRA_LAUNCH_ACTION)?.trim()?.lowercase().orEmpty()
        if (launchAction.isNotEmpty()) {
            if (allowOneShotIntents && (launchAction == LAUNCH_ACTION_NEW_CHAT || launchAction == LAUNCH_ACTION_QUICK_NOTE)) {
                pendingDestination.value = TopLevelDestination.SESSIONS
                pendingLaunchAction.value = launchAction
            }
            targetIntent.removeExtra(EXTRA_LAUNCH_ACTION)
        }
        val runId = targetIntent.getStringExtra(EXTRA_ACTION_RUN_ID)?.trim().orEmpty()
        if (runId.isNotEmpty()) {
            pendingDestination.value = TopLevelDestination.ACTIONS
            pendingActionRunId.value = runId
            targetIntent.removeExtra(EXTRA_ACTION_RUN_ID)
        }
        val quickNoteId = targetIntent.getStringExtra(EXTRA_QUICK_NOTE_ID)?.trim().orEmpty()
        if (quickNoteId.isNotEmpty()) {
            pendingDestination.value = TopLevelDestination.SESSIONS
            pendingQuickNoteId.value = quickNoteId
            targetIntent.removeExtra(EXTRA_QUICK_NOTE_ID)
        }
        if (allowOneShotIntents) {
            val shared = ShareIntentParser.extract(
                intent = targetIntent,
                ownAuthority = "$packageName.fileprovider",
            )
            if (shared != null) {
                pendingShare.value = shared
                targetIntent.action = Intent.ACTION_MAIN
                targetIntent.removeExtra(Intent.EXTRA_TEXT)
                targetIntent.removeExtra(Intent.EXTRA_SUBJECT)
                targetIntent.removeExtra(Intent.EXTRA_STREAM)
                targetIntent.clipData = null
            }
        }
    }

    companion object {
        const val EXTRA_HOST_ID = "us.snakepit.gravitywell.extra.HOST_ID"
        const val EXTRA_SESSION_ID = "us.snakepit.gravitywell.extra.SESSION_ID"
        const val EXTRA_DESTINATION = "us.snakepit.gravitywell.extra.DESTINATION"
        const val EXTRA_ACTION_RUN_ID = "us.snakepit.gravitywell.extra.ACTION_RUN_ID"
        const val EXTRA_QUICK_NOTE_ID = "us.snakepit.gravitywell.extra.QUICK_NOTE_ID"
        const val EXTRA_LAUNCH_ACTION = "us.snakepit.gravitywell.extra.LAUNCH_ACTION"
        const val DESTINATION_CHATS = "chats"
        const val DESTINATION_STATUS = "status"
        const val DESTINATION_ACTIONS = "actions"
        const val LAUNCH_ACTION_NEW_CHAT = "new_chat"
        const val LAUNCH_ACTION_QUICK_NOTE = "quick_note"

        fun extractDeepLink(intent: Intent?): PendingDeepLink? {
            if (intent == null) return null
            val sessionId = intent.getStringExtra(EXTRA_SESSION_ID)?.trim().orEmpty()
            if (sessionId.isEmpty()) return null
            val hostId = intent.getStringExtra(EXTRA_HOST_ID)?.trim()?.ifEmpty { null }
            return PendingDeepLink(hostId = hostId, sessionId = sessionId)
        }
    }
}
