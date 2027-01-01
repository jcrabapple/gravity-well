package us.snakepit.gravitywell.ui.shell

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SyncProblem
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected as semanticsSelected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import us.snakepit.gravitywell.cache.CachedHost
import us.snakepit.gravitywell.net.WsConnectionState
import us.snakepit.gravitywell.service.GravityWellNotifications
import us.snakepit.gravitywell.service.PairingQrScanner
import us.snakepit.gravitywell.service.QuickNoteReminderScheduler
import us.snakepit.gravitywell.theme.AppTheme
import us.snakepit.gravitywell.theme.GravityWellTheme
import us.snakepit.gravitywell.ui.actions.ActionsController
import us.snakepit.gravitywell.ui.actions.ActionsScreen
import us.snakepit.gravitywell.ui.components.LocalBottomNavigationInset
import us.snakepit.gravitywell.ui.console.ConsoleQuickAttachBay
import us.snakepit.gravitywell.ui.console.SessionConsoleController
import us.snakepit.gravitywell.ui.console.SessionConsoleScreen
import us.snakepit.gravitywell.ui.deck.AgentItemDto
import us.snakepit.gravitywell.ui.deck.ControlDeckController
import us.snakepit.gravitywell.ui.deck.ControlDeckScreen
import us.snakepit.gravitywell.ui.hosts.HostOnboardingController
import us.snakepit.gravitywell.ui.hosts.HostOnboardingScreen
import us.snakepit.gravitywell.ui.hosts.HostSwitcherSheet
import us.snakepit.gravitywell.ui.observatory.ObservatoryController
import us.snakepit.gravitywell.ui.observatory.ObservatoryScreen
import us.snakepit.gravitywell.ui.sessions.ChatListDensity
import us.snakepit.gravitywell.ui.sessions.SessionBrowserController
import us.snakepit.gravitywell.ui.sessions.SessionBrowserScreen

@Composable
fun GravityWellAdaptiveShell(
    controller: ShellController,
    modifier: Modifier = Modifier,
) {
    val appContext = LocalContext.current.applicationContext
    LaunchedEffect(controller, appContext) {
        controller.bindApplicationContext(appContext)
    }

    val shellState by controller.state.collectAsState()
    val keepaliveEnabled by controller.keepaliveEnabled.collectAsState()
    val pendingShare by controller.pendingShare.collectAsState()
    val chatListDensity by controller.chatListDensity.collectAsState()
    val appTheme by controller.appTheme.collectAsState()
    val onboardingCtrl by controller.onboardingController.collectAsState()
    val browserCtrl by controller.sessionBrowserController.collectAsState()
    val consoleCtrl by controller.sessionConsoleController.collectAsState()
    val actionsCtrl by controller.actionsController.collectAsState()
    val observatoryCtrl by controller.observatoryController.collectAsState()
    val deckCtrl by controller.controlDeckController.collectAsState()
    val actionsUiState = actionsCtrl?.state?.collectAsState()?.value
    val actionsBadgeSummary = actionsUiState?.summary
    val actionsHasOpenRun = actionsUiState?.selectedRun != null

    val colors = GravityWellTheme.colors
    val spacing = GravityWellTheme.spacing

    if (!shellState.initialized) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(colors.chassisVoid),
        )
        return
    }

    // Full-screen 3-Leg Pre-Flight Onboarding when zero hosts exist or modal open
    if (shellState.hosts.isEmpty() || shellState.showAddHostModal) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(colors.chassisVoid)
                .systemBarsPadding(),
        ) {
            BoundHostOnboardingPane(
                controller = onboardingCtrl,
                canCancel = shellState.hosts.isNotEmpty(),
                onSaved = { saved -> controller.onHostOnboardingSaved(saved) },
                onCancel = { controller.dismissAddHostModal() },
            )
        }
        return
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(colors.chassisVoid)
            .systemBarsPadding(),
    ) {
        val widthDp = maxWidth.value.toInt()
        val layout = AdaptiveShellBreakpoints.resolveLayout(
            widthDp = widthDp,
            destination = shellState.destination,
            attachedSessionId = shellState.attachedSessionId,
        )
        val inCompactActionDetail = !layout.isExpanded &&
            shellState.destination == TopLevelDestination.ACTIONS &&
            actionsHasOpenRun
        val showFloatingBottomBar = layout.showBottomNavigationBar && !inCompactActionDetail

        BackHandler(enabled = layout.showCompactConsoleBackButton) {
            controller.exitCompactConsoleToSessions()
        }

        Row(modifier = Modifier.fillMaxSize()) {
            if (layout.showNavigationRail) {
                VernierNavigationRail(
                    activeDestination = shellState.destination,
                    activeHost = shellState.activeHost,
                    wsState = shellState.wsState,
                    actionsUnreadCount = actionsBadgeSummary?.unreadInbox ?: 0,
                    actionsIssuesCount = (actionsBadgeSummary?.issuesCount ?: 0) + (actionsBadgeSummary?.awaitingApproval ?: 0),
                    onSelectDestination = controller::selectDestination,
                    onOpenHostSwitcher = { controller.setShowHostSwitcher(true) },
                )
                VerticalDivider(
                    thickness = spacing.hairlineWidth,
                    color = colors.hairline.copy(alpha = 0.6f),
                )
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            ) {
                // Top Persistent Host Bar on Sessions / Observatory / Deck (and Quick-Attach Console)
                // On >=600dp two-pane Sessions+Console, render PersistentHostTopBar only over the left
                // master column so it never stacks above ConsoleTopBar in the detail pane.
                val showFullWidthTopHostBar = !layout.showTwoPaneSessionsConsole &&
                    !inCompactActionDetail &&
                    (shellState.destination != TopLevelDestination.CONSOLE || shellState.attachedSessionId == null)

                if (showFullWidthTopHostBar) {
                    PersistentHostTopBar(
                        destination = shellState.destination,
                        host = shellState.activeHost,
                        wsState = shellState.wsState,
                        onOpenHostSwitcher = { controller.setShowHostSwitcher(true) },
                    )
                    ShellConnectionRecoveryBanner(
                        host = shellState.activeHost,
                        wsState = shellState.wsState,
                        onReverifyHost = { shellState.activeHost?.let(controller::openReverifyHostModal) },
                        onSwitchHost = { controller.setShowHostSwitcher(true) },
                        onReconnectNow = controller::reconnectNow,
                    )
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                ) {
                    CompositionLocalProvider(
                        LocalBottomNavigationInset provides if (showFloatingBottomBar) 92.dp else 0.dp,
                    ) {
                        if (layout.showTwoPaneSessionsConsole) {
                        // >= 600dp Expanded Two-Pane Instrument Bench: 360dp Sessions + Console Detail
                        Row(modifier = Modifier.fillMaxSize()) {
                            Column(
                                modifier = Modifier
                                    .width(360.dp)
                                    .fillMaxHeight(),
                            ) {
                                PersistentHostTopBar(
                                    destination = TopLevelDestination.SESSIONS,
                                    host = shellState.activeHost,
                                    wsState = shellState.wsState,
                                    onOpenHostSwitcher = { controller.setShowHostSwitcher(true) },
                                )
                                ShellConnectionRecoveryBanner(
                                    host = shellState.activeHost,
                                    wsState = shellState.wsState,
                                    onReverifyHost = { shellState.activeHost?.let(controller::openReverifyHostModal) },
                                    onSwitchHost = { controller.setShowHostSwitcher(true) },
                                    onReconnectNow = controller::reconnectNow,
                                )
                                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                                    browserCtrl?.let { bCtrl ->
                                        BoundSessionBrowserPane(
                                            controller = bCtrl,
                                            selectedSessionId = shellState.attachedSessionId,
                                            hostLabel = shellState.activeHost?.label.orEmpty(),
                                            onOpenHostSwitcher = { controller.setShowHostSwitcher(true) },
                                            density = chatListDensity,
                                            onDensityChange = controller::setChatListDensity,
                                            onOpenSession = controller::openSessionInConsole,
                                            onOpenCreatedSession = controller::openCreatedSessionInConsole,
                                            onDismissNewSession = controller::clearDeferredNewChatShare,
                                            onSessionDeleted = { deletedId ->
                                                if (shellState.attachedSessionId == deletedId) {
                                                    controller.detachActiveConsoleSession()
                                                }
                                            },
                                        )
                                    }
                                }
                            }
                            VerticalDivider(thickness = spacing.hairlineWidth, color = colors.hairline)
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight(),
                            ) {
                                BoundConsoleOrQuickAttachPane(
                                    consoleCtrl = consoleCtrl,
                                    browserCtrl = browserCtrl,
                                    hostLabel = shellState.activeHost?.label.orEmpty(),
                                    showBackButton = false,
                                    onBack = controller::exitCompactConsoleToSessions,
                                    onAttachSession = controller::openSessionInConsole,
                                    onSessionClosed = controller::detachActiveConsoleSession,
                                    onCheckHost = { controller.setShowHostSwitcher(true) },
                                    onReverifyHost = { shellState.activeHost?.let(controller::openReverifyHostModal) },
                                    onReconnectNow = controller::reconnectNow,
                                )
                            }
                        }
                    } else {
                        when (shellState.destination) {
                            TopLevelDestination.SESSIONS -> {
                                browserCtrl?.let { bCtrl ->
                                    BoundSessionBrowserPane(
                                        controller = bCtrl,
                                        selectedSessionId = shellState.attachedSessionId,
                                        hostLabel = shellState.activeHost?.label.orEmpty(),
                                        onOpenHostSwitcher = { controller.setShowHostSwitcher(true) },
                                        density = chatListDensity,
                                        onDensityChange = controller::setChatListDensity,
                                        onOpenSession = controller::openSessionInConsole,
                                        onOpenCreatedSession = controller::openCreatedSessionInConsole,
                                        onDismissNewSession = controller::clearDeferredNewChatShare,
                                        onSessionDeleted = { deletedId ->
                                            if (shellState.attachedSessionId == deletedId) {
                                                controller.detachActiveConsoleSession()
                                            }
                                        },
                                    )
                                }
                            }

                            TopLevelDestination.CONSOLE -> {
                                BoundConsoleOrQuickAttachPane(
                                    consoleCtrl = consoleCtrl,
                                    browserCtrl = browserCtrl,
                                    hostLabel = shellState.activeHost?.label.orEmpty(),
                                    showBackButton = layout.showCompactConsoleBackButton,
                                    onBack = controller::exitCompactConsoleToSessions,
                                    onAttachSession = controller::openSessionInConsole,
                                    onSessionClosed = controller::detachActiveConsoleSession,
                                    onCheckHost = { controller.setShowHostSwitcher(true) },
                                    onReverifyHost = { shellState.activeHost?.let(controller::openReverifyHostModal) },
                                    onReconnectNow = controller::reconnectNow,
                                )
                            }

                            TopLevelDestination.ACTIONS -> {
                                actionsCtrl?.let { actCtrl ->
                                    BoundActionsPane(
                                        controller = actCtrl,
                                        onContinueInChat = { sessionId ->
                                            controller.openSessionInConsole(sessionId)
                                        },
                                        onCheckHost = { controller.setShowHostSwitcher(true) },
                                    )
                                }
                            }

                            TopLevelDestination.OBSERVATORY -> {
                                observatoryCtrl?.let { obsCtrl ->
                                    BoundObservatoryPane(
                                        controller = obsCtrl,
                                        browserController = browserCtrl,
                                        onOpenSessionInConsole = controller::openSessionInConsole,
                                        onCheckHost = { controller.setShowHostSwitcher(true) },
                                    )
                                }
                            }

                            TopLevelDestination.DECK -> {
                                deckCtrl?.let { dCtrl ->
                                    BoundControlDeckPane(
                                        controller = dCtrl,
                                        hosts = shellState.hosts,
                                        activeHost = shellState.activeHost,
                                        keepaliveEnabled = keepaliveEnabled,
                                        chatListDensity = chatListDensity,
                                        onSelectChatListDensity = controller::setChatListDensity,
                                        appTheme = appTheme,
                                        onSelectAppTheme = controller::setAppTheme,
                                        onSetKeepaliveEnabled = controller::setKeepaliveEnabled,
                                        onSelectHost = controller::selectActiveHost,
                                        onReverifyHost = controller::openReverifyHostModal,
                                        onAddNewHost = controller::openAddHostModal,
                                        onDeleteHost = controller::deleteHost,
                                        onStartChatWithAgent = controller::startNewChatWithAgent,
                                        onOpenWorkflowBundles = controller::openWorkflowBundles,
                                        onCheckHost = { controller.setShowHostSwitcher(true) },
                                    )
                                }
                            }
                        }
                    }
                    }

                    androidx.compose.animation.AnimatedVisibility(
                        visible = showFloatingBottomBar,
                        enter = slideInVertically(
                            animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
                        ) { it / 2 } + fadeIn(
                            animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
                        ),
                        exit = slideOutVertically(
                            animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
                        ) { it / 2 } + fadeOut(
                            animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
                        ),
                        modifier = Modifier.align(Alignment.BottomCenter),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    Brush.verticalGradient(
                                        colors = listOf(
                                            colors.chassisVoid.copy(alpha = 0f),
                                            colors.chassisVoid.copy(alpha = 0.88f),
                                            colors.chassisVoid,
                                        ),
                                    ),
                                )
                                .padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 12.dp),
                            contentAlignment = Alignment.BottomCenter,
                        ) {
                            VernierNavigationBar(
                                activeDestination = shellState.destination,
                                actionsUnreadCount = actionsBadgeSummary?.unreadInbox ?: 0,
                                actionsIssuesCount = (actionsBadgeSummary?.issuesCount ?: 0) + (actionsBadgeSummary?.awaitingApproval ?: 0),
                                onSelectDestination = controller::selectDestination,
                            )
                        }
                    }
                }
            }
        }
    }

    if (shellState.showHostSwitcherSheet) {
        HostSwitcherSheet(
            hosts = shellState.hosts,
            activeHostId = shellState.activeHost?.hostId,
            wsState = shellState.wsState,
            onSelectHost = controller::selectActiveHost,
            onReverifyHost = controller::openReverifyHostModal,
            onDeleteHost = controller::deleteHost,
            onAddNewHost = controller::openAddHostModal,
            onDismiss = { controller.setShowHostSwitcher(false) },
        )
    }

    val activeShare = pendingShare
    if (activeShare != null && shellState.activeHost != null) {
        val liveSessions = browserCtrl?.state?.collectAsState()?.value?.sessions
            ?.filter { it.isLive && it.status != "closed" && it.status != "archived" }
            .orEmpty()
        ShareTargetSheet(
            payload = activeShare,
            attachedSessionId = shellState.attachedSessionId,
            liveSessions = liveSessions,
            onSendToSession = { sid -> controller.routePendingShareToSession(appContext, sid) },
            onStartNewChat = controller::routePendingShareToNewChat,
            onDismiss = controller::dismissPendingShare,
        )
    }
}

@Composable
private fun BoundActionsPane(
    controller: ActionsController,
    onContinueInChat: (String) -> Unit,
    onCheckHost: () -> Unit = {},
) {
    val st by controller.state.collectAsState()
    ActionsScreen(
        state = st,
        onSelectSubTab = controller::selectSubTab,
        onSelectInboxFilter = controller::selectInboxFilter,
        onSearchQueryChange = controller::setSearchQuery,
        onRefresh = controller::refreshAll,
        onOpenRun = controller::openRun,
        onCloseRunDetail = controller::closeRunDetail,
        onSetReportViewMode = controller::setReportViewMode,
        onToggleStarRun = controller::toggleStarRun,
        onToggleArchiveRun = controller::toggleArchiveRun,
        onRetryRun = controller::retryRun,
        onCancelRun = controller::cancelRun,
        onContinueInChat = { runId -> controller.continueRunInChat(runId, onContinueInChat) },
        onOpenNewJobSheet = controller::openNewJobSheet,
        onOpenEditJobSheet = controller::openEditJobSheet,
        onDismissJobEditor = controller::dismissJobEditorSheet,
        onUpdateJobForm = controller::updateJobForm,
        onSubmitJobForm = controller::submitJobForm,
        onToggleJobEnabled = controller::toggleJobEnabled,
        onRunJobNow = controller::runJobNow,
        onRequestDeleteJob = controller::requestDeleteJob,
        onCancelDeleteJob = controller::cancelDeleteJob,
        onConfirmDeleteJob = controller::confirmDeleteJob,
        onDismissBanners = controller::dismissBanners,
        onRetryError = controller::retryLastAction,
        onCheckHost = onCheckHost,
        onRefreshBundles = controller::refreshBundles,
        onBundleSearchQueryChange = controller::setBundleSearchQuery,
        onSelectBundleCategory = controller::selectBundleCategory,
        onOpenBundle = controller::openBundleDetail,
        onDismissBundle = controller::dismissBundleDetail,
        onUpdateBundleApplyDraft = controller::updateBundleApplyDraft,
        onApplySelectedBundle = controller::applySelectedBundle,
        onRequestRemoveBundle = controller::requestRemoveBundle,
        onCancelRemoveBundle = controller::cancelRemoveBundle,
        onConfirmRemoveBundle = controller::confirmRemoveBundle,
        onExportBundlePlugin = controller::exportBundleAsPlugin,
        onOpenPackBundleSheet = controller::openPackBundleSheet,
        onDismissPackBundleSheet = controller::dismissPackBundleSheet,
        onUpdatePackBundleForm = controller::updatePackBundleForm,
        onSubmitPackBundleForm = controller::submitPackBundleForm,
        onRequestDeleteCustomBundle = controller::requestDeleteCustomBundle,
        onCancelDeleteCustomBundle = controller::cancelDeleteCustomBundle,
        onConfirmDeleteCustomBundle = controller::confirmDeleteCustomBundle,
        onOpenFolderPicker = controller::openFolderPicker,
        onNavigateFolderPicker = controller::navigateFolderPicker,
        onNavigateFolderPickerUp = controller::navigateFolderPickerUp,
        onToggleFolderPickerHidden = controller::toggleFolderPickerShowHidden,
        onUpdateFolderPickerFilter = controller::updateFolderPickerFilter,
        onConfirmFolderPicker = controller::confirmFolderPickerSelection,
        onDismissFolderPicker = controller::dismissFolderPicker,
    )
}

@Composable
private fun BoundObservatoryPane(
    controller: ObservatoryController,
    browserController: SessionBrowserController?,
    onOpenSessionInConsole: (String) -> Unit,
    onCheckHost: () -> Unit = {},
) {
    val st by controller.state.collectAsState()
    ObservatoryScreen(
        state = st,
        onRefreshAll = { controller.refreshAll(forceRefreshUsage = false) },
        onRefreshUsageBypassCache = controller::refreshUsageBypassCache,
        onUpdateDaemonNameDraft = controller::updateDaemonNameDraft,
        onSetDaemonSessionScoped = controller::setDaemonSessionScoped,
        onStartDaemon = controller::startRemoteControl,
        onStopDaemon = controller::stopRemoteControl,
        onOpenUpdateConfirmSheet = controller::openUpdateConfirmSheet,
        onDismissUpdateConfirmSheet = controller::dismissUpdateConfirmSheet,
        onConfirmAndRunUpdate = controller::confirmAndRunUpdate,
        onSelectLogSource = controller::selectLogSource,
        onSelectCrashFile = controller::selectCrashFile,
        onSelectLogTail = controller::selectLogTail,
        onUpdateLogSearchQuery = controller::updateLogSearchQuery,
        onFetchLogsNow = controller::fetchLogsNow,
        onSetShowExpandedLogSheet = controller::setShowExpandedLogSheet,
        onOpenOrResumeExternalSession = { ext ->
            if (ext.supervised) {
                onOpenSessionInConsole(ext.sessionId)
            } else {
                browserController?.confirmResumeSession(
                    sessionId = ext.sessionId,
                    cwd = ext.cwd,
                    loadHistory = true,
                    onResumed = onOpenSessionInConsole,
                )
            }
        },
        onDismissErrorBanner = controller::dismissErrorBanner,
        onRetryError = controller::retryLastAction,
        onCheckHost = onCheckHost,
    )
}

@Composable
private fun BoundControlDeckPane(
    controller: ControlDeckController,
    hosts: List<CachedHost>,
    activeHost: CachedHost?,
    keepaliveEnabled: Boolean,
    chatListDensity: ChatListDensity,
    onSelectChatListDensity: (ChatListDensity) -> Unit,
    appTheme: AppTheme,
    onSelectAppTheme: (AppTheme) -> Unit,
    onSetKeepaliveEnabled: (Boolean) -> Unit,
    onSelectHost: (String) -> Unit,
    onReverifyHost: (CachedHost) -> Unit,
    onAddNewHost: () -> Unit,
    onDeleteHost: (String) -> Unit,
    onStartChatWithAgent: (AgentItemDto) -> Unit,
    onOpenWorkflowBundles: () -> Unit,
    onCheckHost: () -> Unit = {},
) {
    val context = LocalContext.current
    val st by controller.state.collectAsState()
    ControlDeckScreen(
        state = st,
        hosts = hosts,
        activeHost = activeHost,
        keepaliveEnabled = keepaliveEnabled,
        chatListDensity = chatListDensity,
        onSelectChatListDensity = onSelectChatListDensity,
        appTheme = appTheme,
        onSelectAppTheme = onSelectAppTheme,
        onSelectTab = controller::selectTab,
        onRefreshAll = controller::refreshAll,
        onOpenAddMcpSheet = controller::openAddMcpSheet,
        onDismissAddMcpSheet = controller::dismissAddMcpSheet,
        onUpdateAddMcpForm = controller::updateAddMcpForm,
        onSubmitAddMcp = { controller.submitAddMcpServer(authenticateAfterSave = false) },
        onSubmitAddMcpAndAuth = { controller.submitAddMcpServer(authenticateAfterSave = true) },
        onStartMcpOAuth = { name -> controller.openMcpOAuthFlow(name) },
        onUpdateMcpOAuthFlow = controller::updateMcpOAuthFlow,
        onRetryMcpOAuthDiscovery = controller::startMcpOAuthDiscovery,
        onSubmitMcpOAuthCode = controller::submitMcpOAuthCode,
        onDismissMcpOAuthSheet = controller::dismissMcpOAuthSheet,
        onRefreshMcpOAuth = controller::refreshMcpOAuthToken,
        onSignOutMcpOAuth = controller::signOutMcpOAuth,
        onToggleMcpEnabled = controller::toggleMcpServerEnabled,
        onRequestRemoveMcp = controller::requestRemoveMcpServer,
        onCancelRemoveMcp = controller::cancelRemoveMcpServer,
        onConfirmRemoveMcp = controller::confirmRemoveMcpServer,
        onUpdatePluginTarget = controller::updatePluginTargetDraft,
        onSetPluginStrict = controller::setPluginValidateStrict,
        onValidatePlugin = controller::validatePluginTarget,
        onInstallPlugin = controller::installPluginTarget,
        onInstallDiscoveredPlugin = controller::installDiscoveredPlugin,
        onTogglePluginEnabled = controller::togglePluginEnabled,
        onRequestUninstallPlugin = controller::requestUninstallPlugin,
        onCancelUninstallPlugin = controller::cancelUninstallPlugin,
        onConfirmUninstallPlugin = controller::confirmUninstallPlugin,
        onOpenNewAgentSheet = controller::openNewAgentSheet,
        onOpenWorkflowBundles = onOpenWorkflowBundles,
        onOpenEditAgentSheet = controller::openEditAgentSheet,
        onDuplicateAgent = controller::openDuplicateAgentSheet,
        onStartChatWithAgent = onStartChatWithAgent,
        onDismissAgentEditor = controller::dismissAgentEditorSheet,
        onUpdateAgentForm = controller::updateAgentForm,
        onApplyAgentTemplate = controller::applyAgentTemplate,
        onGenerateAgentDraft = controller::generateAgentDraftWithAi,
        onOpenAgentFolderPicker = controller::openAgentFolderPicker,
        onDismissAgentFolderPicker = controller::dismissAgentFolderPicker,
        onNavigateAgentFolderPicker = controller::navigateAgentFolderPicker,
        onNavigateAgentFolderPickerUp = controller::navigateAgentFolderPickerUp,
        onToggleAgentFolderPickerHidden = controller::toggleAgentFolderPickerShowHidden,
        onUpdateAgentFolderPickerFilter = controller::updateAgentFolderPickerFilter,
        onConfirmAgentFolderPicker = controller::confirmAgentFolderPickerSelection,
        onSubmitAgentForm = controller::submitAgentForm,
        onRequestDeleteAgent = controller::requestDeleteAgent,
        onRequestDeleteAgentItem = controller::requestDeleteAgent,
        onCancelDeleteAgent = controller::cancelDeleteAgent,
        onConfirmDeleteAgent = controller::confirmDeleteAgent,
        onOpenNewSkillSheet = controller::openNewSkillSheet,
        onOpenEditSkillSheet = controller::openEditSkillSheet,
        onDismissSkillEditor = controller::dismissSkillEditorSheet,
        onUpdateSkillForm = controller::updateSkillForm,
        onSubmitSkillForm = controller::submitSkillForm,
        onDeleteSkill = controller::requestDeleteSkill,
        onCancelDeleteSkill = controller::cancelDeleteSkill,
        onConfirmDeleteSkill = controller::confirmDeleteSkill,
        onOpenNewRuleSheet = controller::openNewRuleSheet,
        onOpenEditRuleSheet = controller::openEditRuleSheet,
        onDismissRuleEditor = controller::dismissRuleEditorSheet,
        onUpdateRuleForm = controller::updateRuleForm,
        onSubmitRuleForm = controller::submitRuleForm,
        onDeleteRule = controller::requestDeleteRule,
        onCancelDeleteRule = controller::cancelDeleteRule,
        onConfirmDeleteRule = controller::confirmDeleteRule,
        onRefreshRules = controller::refreshPermissionRules,
        onRevokeRule = controller::revokePermissionRule,
        onToggleAllowlistedSetting = controller::updateAllowlistedSetting,
        onToggleCliBoolSetting = controller::requestOrUpdateCliBoolSetting,
        onSelectCliEnumSetting = controller::requestOrUpdateCliEnumSetting,
        onCancelRiskyCliSetting = controller::cancelRiskyCliSetting,
        onConfirmRiskyCliSetting = controller::confirmRiskyCliSetting,
        onSetDefaultModel = controller::updateGatewayDefaultModel,
        onSetKeepaliveEnabled = onSetKeepaliveEnabled,
        onOpenSystemNotificationSettings = { GravityWellNotifications.openSystemNotificationSettings(context) },
        onSelectHost = onSelectHost,
        onReverifyHost = onReverifyHost,
        onAddNewHost = onAddNewHost,
        onRequestDeleteHost = controller::requestDeleteHost,
        onCancelDeleteHost = controller::cancelDeleteHost,
        onConfirmDeleteHost = {
            val target = controller.consumeDeleteHostTarget()
            if (target != null) {
                onDeleteHost(target)
            }
        },
        onDismissBanners = controller::dismissBanners,
        onRetryError = controller::retryLastAction,
        onCheckHost = onCheckHost,
    )
}

@Composable
private fun BoundHostOnboardingPane(
    controller: HostOnboardingController,
    canCancel: Boolean,
    onSaved: (CachedHost) -> Unit,
    onCancel: () -> Unit,
) {
    val context = LocalContext.current
    val st by controller.state.collectAsState()
    HostOnboardingScreen(
        state = st,
        onLabelChange = controller::updateLabel,
        onBaseUrlChange = controller::updateBaseUrl,
        onTokenChange = controller::updateBearerToken,
        onToggleTokenVisibility = controller::toggleTokenVisibility,
        onRunPreflight = { controller.runPreflightCheck() },
        onSaveVerifiedHost = { controller.saveVerifiedHost(onSaved = onSaved) },
        onCancel = if (canCancel) onCancel else null,
        onScanPairingQr = {
            PairingQrScanner.scanQrCode(
                context = context,
                onScanned = { scanned -> controller.redeemPairingUri(scanned) },
                onUnavailableOrError = { errMsg -> controller.setPairingError(errMsg) },
            )
        },
        onSubmitPairingUri = { uri -> controller.redeemPairingUri(uri) },
        onConfirmExternalPairing = { controller.confirmExternalPairing() },
        onDismissExternalPairing = controller::dismissExternalPairing,
    )
}

@Composable
private fun BoundSessionBrowserPane(
    controller: SessionBrowserController,
    selectedSessionId: String?,
    density: ChatListDensity,
    onDensityChange: (ChatListDensity) -> Unit,
    onOpenSession: (String) -> Unit,
    hostLabel: String = "",
    onOpenHostSwitcher: () -> Unit = {},
    onOpenCreatedSession: (String) -> Unit = onOpenSession,
    onDismissNewSession: () -> Unit = {},
    onSessionDeleted: (String) -> Unit = {},
) {
    val appCtx = LocalContext.current.applicationContext
    val st by controller.state.collectAsState()
    SessionBrowserScreen(
        state = st,
        selectedSessionId = selectedSessionId,
        hostLabel = hostLabel,
        onOpenHostSwitcher = onOpenHostSwitcher,
        density = density,
        onDensityChange = onDensityChange,
        onScopeChange = controller::setScope,
        onSearchQueryChange = controller::setSearchQuery,
        onSelectWorkspace = controller::selectWorkspace,
        onToggleRadar = controller::toggleRadarExpanded,
        onRefresh = controller::refresh,
        onLoadMore = controller::loadMore,
        onOpenNewSession = controller::openNewSessionSheet,
        onSessionClick = { item -> controller.onSessionRowClick(item, onOpenSession) },
        onRenameRequest = controller::openRenameDialog,
        onTogglePin = controller::togglePinSession,
        onToggleArchive = controller::toggleArchiveSession,
        onRequestDelete = controller::requestDeleteSession,
        onDismissDelete = controller::dismissDeleteSession,
        onConfirmDelete = { controller.confirmDeleteSession(onDeleted = onSessionDeleted) },
        onCloseSession = controller::closeLiveSession,
        onForkSession = { item -> controller.attemptForkSession(item, onOpenSession) },
        onResumeExternalSession = { ext ->
            controller.confirmResumeSession(
                sessionId = ext.sessionId,
                cwd = ext.cwd,
                loadHistory = true,
                onResumed = onOpenSession,
            )
        },
        onDismissResumePrompt = controller::dismissResumePrompt,
        onConfirmResume = { sid, cwd, loadHist ->
            controller.confirmResumeSession(sid, cwd, loadHist, onOpenSession)
        },
        onUpdateRenameDraft = controller::updateRenameDraft,
        onDismissRename = controller::dismissRenameDialog,
        onSubmitRename = controller::submitRename,
        onDismissNewSession = {
            onDismissNewSession()
            controller.dismissNewSessionSheet()
        },
        onUpdateNewSessionForm = controller::updateNewSessionForm,
        onSelectAgentForNewSession = controller::selectAgentInNewSessionForm,
        onOpenFolderPicker = { target -> controller.openFolderPicker(target) },
        onDismissFolderPicker = controller::dismissFolderPicker,
        onNavigateFolderPicker = controller::navigateFolderPicker,
        onNavigateFolderPickerUp = controller::navigateFolderPickerUp,
        onToggleFolderPickerHidden = controller::toggleFolderPickerShowHidden,
        onUpdateFolderPickerFilter = controller::updateFolderPickerFilter,
        onConfirmFolderPicker = controller::confirmFolderPickerSelection,
        onAddExtraDir = controller::addExtraDirectoryChip,
        onRemoveExtraDir = controller::removeExtraDirectoryChip,
        onSubmitCreateSession = {
            controller.submitCreateSession(
                onCreated = onOpenCreatedSession,
                cancelQuickNoteAlarm = { id -> QuickNoteReminderScheduler.cancelReminder(appCtx, id) },
                cancelQuickNoteNotification = { id -> GravityWellNotifications.cancelQuickNoteNotification(appCtx, id) },
            )
        },
        onOpenQuickNote = { controller.openQuickNoteOverlay() },
        onDismissQuickNote = controller::dismissQuickNoteOverlay,
        onUpdateQuickNoteDraft = controller::updateQuickNoteDraft,
        onSelectQuickNoteDelayHours = controller::selectQuickNoteDelayHours,
        onSaveQuickNote = {
            controller.saveQuickNoteReminder(
                scheduleAlarm = { note -> QuickNoteReminderScheduler.scheduleReminder(appCtx, note) },
            )
        },
        onSnoozeQuickNote = { noteId ->
            controller.snoozeQuickNote1h(
                noteId = noteId,
                scheduleAlarm = { note -> QuickNoteReminderScheduler.scheduleReminder(appCtx, note) },
                cancelNotification = { id -> GravityWellNotifications.cancelQuickNoteNotification(appCtx, id) },
            )
        },
        onDeleteQuickNote = { noteId ->
            controller.deleteQuickNote(
                noteId = noteId,
                cancelAlarm = { id -> QuickNoteReminderScheduler.cancelReminder(appCtx, id) },
                cancelNotification = { id -> GravityWellNotifications.cancelQuickNoteNotification(appCtx, id) },
            )
        },
        onToggleQuickNotesBanner = controller::toggleQuickNotesBannerExpanded,
        onStartChatFromQuickNote = controller::startNewChatFromQuickNote,
        onDismissNotices = controller::dismissNotices,
        onRetryError = controller::retryLastAction,
        onCheckHost = onOpenHostSwitcher,
    )
}

@Composable
private fun BoundConsoleOrQuickAttachPane(
    consoleCtrl: SessionConsoleController?,
    browserCtrl: SessionBrowserController?,
    hostLabel: String = "",
    showBackButton: Boolean,
    onBack: () -> Unit,
    onAttachSession: (String) -> Unit,
    onSessionClosed: () -> Unit,
    onCheckHost: () -> Unit = {},
    onReverifyHost: () -> Unit = {},
    onReconnectNow: () -> Unit = {},
) {
    if (consoleCtrl == null) {
        val browserState = browserCtrl?.state?.collectAsState()?.value
        val liveSessions = browserState?.sessions?.filter { it.isLive }.orEmpty()
        ConsoleQuickAttachBay(
            liveSessions = liveSessions,
            onAttachSession = onAttachSession,
            onCreateNewSession = { browserCtrl?.openNewSessionSheet() },
        )
        return
    }

    val st by consoleCtrl.state.collectAsState()
    val voiceState by consoleCtrl.voiceState.collectAsState()
    key(st.session.sessionId) {
        SessionConsoleScreen(
            state = st,
            hostLabel = hostLabel,
            showBackButton = showBackButton,
            onBack = onBack,
            onRenameTitleClick = consoleCtrl::openRenameDialog,
            onTogglePin = { consoleCtrl.togglePinSession(onChanged = { browserCtrl?.refresh() }) },
            onToggleArchive = {
                consoleCtrl.toggleArchiveSession(
                    onArchived = {
                        browserCtrl?.refresh()
                        onSessionClosed()
                    },
                )
            },
            onDeleteSession = {
                consoleCtrl.deleteSessionPermanently(
                    onDeleted = {
                        browserCtrl?.refresh()
                        onSessionClosed()
                    },
                )
            },
            onUpdateRenameDraft = consoleCtrl::updateRenameDraft,
            onDismissRename = consoleCtrl::dismissRenameDialog,
            onSubmitRename = consoleCtrl::submitRenameSession,
            onCancelTurn = consoleCtrl::cancelActiveTurn,
            onOpenConfigSheet = { consoleCtrl.setShowConfigSheet(true) },
            onDismissConfigSheet = { consoleCtrl.setShowConfigSheet(false) },
            onUpdateLiveConfig = consoleCtrl::updateLiveConfig,
            onCompactNow = consoleCtrl::runCompactNow,
            onQuickSwitchMode = { mode -> consoleCtrl.updateLiveConfig(mode = mode) },
            onQuoteText = { text -> consoleCtrl.quoteTextIntoComposer(text) },
            onOpenChanges = { consoleCtrl.openChangesSheet() },
            onDismissChanges = consoleCtrl::closeChangesSheet,
            onSelectChangesScope = consoleCtrl::setChangesScope,
            onRefreshChanges = { consoleCtrl.refreshGitChanges() },
            onStageGitPath = consoleCtrl::stageGitFile,
            onUnstageGitPath = consoleCtrl::unstageGitFile,
            onDiscardGitPath = consoleCtrl::discardGitFile,
            onCommentGitFile = consoleCtrl::commentOnGitDiff,
            onUpdateCommitMessage = consoleCtrl::updateCommitMessage,
            onToggleCommitAmend = consoleCtrl::toggleCommitAmend,
            onCommitGitChanges = consoleCtrl::commitGitChanges,
            onPushGitChanges = consoleCtrl::pushGitChanges,
            onDismissGitNotice = consoleCtrl::dismissGitActionNotice,
            onOpenCodeSearch = { consoleCtrl.openCodeSearchSheet() },
            onDismissCodeSearch = consoleCtrl::closeCodeSearchSheet,
            onUpdateCodeSearchQuery = consoleCtrl::updateCodeSearchQuery,
            onSelectCodeSearchHit = consoleCtrl::insertCodeSearchHitIntoComposer,
            onSelectSideQuestionIndex = consoleCtrl::selectSideQuestionIndex,
            onPromoteSideQuestion = consoleCtrl::promoteSideQuestionToComposer,
            onDismissSideQuestion = consoleCtrl::dismissSideQuestionCard,
            onOpenSwarmBoard = consoleCtrl::openSwarmSheet,
            onDismissSwarmBoard = consoleCtrl::closeSwarmSheet,
            onRefreshSubagents = consoleCtrl::refreshSubagents,
            onOpenSubagentTranscript = consoleCtrl::openSubagentTranscript,
            onBackToSubagents = consoleCtrl::clearSubagentTranscript,
            onMessageWorker = consoleCtrl::mentionWorkerInComposer,
            onOpenArtifacts = consoleCtrl::openArtifactsSheet,
            onDismissArtifacts = consoleCtrl::closeArtifactsSheet,
            onSelectArtifact = consoleCtrl::openArtifactItem,
            onBackToArtifactList = consoleCtrl::clearSelectedArtifact,
            onApproveArtifact = consoleCtrl::approveArtifact,
            onCommentArtifact = consoleCtrl::commentOnArtifact,
            onOpenWorkspaceRules = consoleCtrl::openWorkspaceRulesSheet,
            onDismissWorkspaceRules = consoleCtrl::closeWorkspaceRulesSheet,
            onRevokeWorkspaceRule = consoleCtrl::revokeWorkspaceRule,
            onCloseSession = { consoleCtrl.closeSession(onClosed = onSessionClosed) },
            onToggleThought = consoleCtrl::toggleThoughtExpanded,
            onToggleToolGutter = consoleCtrl::toggleToolExpanded,
            onExpandSwarmTool = consoleCtrl::expandToolAndFocus,
            onSetToolDiffMode = consoleCtrl::setToolDiffMode,
            onResolvePermission = consoleCtrl::resolvePermission,
            onUpdateQuestionAnswer = consoleCtrl::updateQuestionDraftAnswer,
            onResolveQuestion = consoleCtrl::resolveQuestion,
            onResumeQueue = consoleCtrl::resumePausedQueue,
            onStartEditQueueItem = { q -> consoleCtrl.startEditingQueueItem(q.itemId, q.text) },
            onUpdateEditQueueText = consoleCtrl::updateEditingQueueText,
            onSaveEditQueueItem = consoleCtrl::saveEditedQueueItem,
            onCancelEditQueueItem = consoleCtrl::cancelEditingQueueItem,
            onDeleteQueueItem = consoleCtrl::deleteQueueItem,
            onSendQueueItemNow = { itemId -> consoleCtrl.sendQueueItemNow(itemId, interrupt = true) },
            onDraftChange = consoleCtrl::updateDraft,
            onSubmitSpokenPrompt = consoleCtrl::submitSpokenPrompt,
            onAppendVoiceNotice = consoleCtrl::appendVoiceNotice,
            voiceState = voiceState,
            onStartVoiceMode = consoleCtrl::startVoiceMode,
            onToggleVoiceMode = consoleCtrl::toggleVoiceMode,
            onStopVoiceMode = consoleCtrl::stopVoiceMode,
            onStartDictation = consoleCtrl::startDictation,
            onToggleDictation = consoleCtrl::toggleDictation,
            onToggleVoiceMicMuted = consoleCtrl::toggleVoiceMicMuted,
            onToggleVoiceAgentMuted = consoleCtrl::toggleVoiceAgentMuted,
            onCycleVoiceSpeed = consoleCtrl::cycleVoiceSpeed,
            onSetVoiceMinimized = consoleCtrl::setVoiceMinimized,
            onSetShowVoicePicker = consoleCtrl::setShowVoicePicker,
            onSelectVoice = { id -> consoleCtrl.selectVoice(id, preview = true) },
            onInterruptVoiceSpeaking = consoleCtrl::interruptVoiceSpeakingAndListen,
            onMicPermissionDenied = consoleCtrl::onMicPermissionDenied,
            onDismissVoiceRecoveryBanner = consoleCtrl::dismissVoiceRecoveryBanner,
            onAttachBytes = consoleCtrl::attachFileBytes,
            onRejectOversizedAttachment = consoleCtrl::rejectOversizedAttachment,
            onRemoveAttachment = consoleCtrl::removeAttachment,
            onToggleSlashBar = consoleCtrl::toggleSlashCommandChips,
            onSelectSlashCommand = consoleCtrl::selectSlashCommandChip,
            onSelectAtFile = consoleCtrl::selectAtFileCandidate,
            onSelectAtMention = consoleCtrl::selectAtMentionCandidate,
            onSubmitPrompt = consoleCtrl::submitComposerPrompt,
            onDismissErrorBanner = consoleCtrl::dismissErrorBanner,
            onRetryError = consoleCtrl::retryLastAction,
            onCheckHost = onCheckHost,
            onReverifyHost = onReverifyHost,
            onReconnectNow = onReconnectNow,
        )
    }
}

// ── Material 3 Expressive Floating Pill Nav (<600dp) & Tonal Rail (>=600dp) ──

@Composable
fun VernierNavigationBar(
    activeDestination: TopLevelDestination,
    onSelectDestination: (TopLevelDestination) -> Unit,
    modifier: Modifier = Modifier,
    actionsUnreadCount: Int = 0,
    actionsIssuesCount: Int = 0,
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing
    val effectsSpec = MaterialTheme.motionScheme.fastEffectsSpec<androidx.compose.ui.graphics.Color>()
    val spatialSpec = MaterialTheme.motionScheme.fastSpatialSpec<androidx.compose.ui.unit.Dp>()

    val highlightedTab = if (activeDestination == TopLevelDestination.CONSOLE) {
        TopLevelDestination.SESSIONS
    } else {
        activeDestination
    }

    Row(
        modifier = modifier
            .widthIn(max = 420.dp)
            .fillMaxWidth()
            .height(68.dp)
            .clip(shapes.dock)
            .background(colors.stratumBase)
            .border(spacing.hairlineWidth, colors.hairline, shapes.dock)
            .padding(horizontal = 8.dp, vertical = 6.dp)
            .selectableGroup(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TopLevelDestination.primaryTabs.forEach { dest ->
            val selected = dest == highlightedTab
            val showDot = dest == TopLevelDestination.ACTIONS && (actionsUnreadCount > 0 || actionsIssuesCount > 0)
            val dotColor = if (actionsIssuesCount > 0) colors.signalCrimson else colors.signalCyan
            val pillBg by animateColorAsState(
                targetValue = if (selected) colors.signalCyanDim else colors.stratumBase.copy(alpha = 0f),
                animationSpec = effectsSpec,
                label = "nav_bar_bg_${dest.name}",
            )
            val pillPadH by animateDpAsState(
                targetValue = if (selected) 18.dp else 12.dp,
                animationSpec = spatialSpec,
                label = "nav_bar_pad_${dest.name}",
            )
            val iconTint by animateColorAsState(
                targetValue = if (selected) colors.signalCyan else colors.inkMuted,
                animationSpec = effectsSpec,
                label = "nav_bar_icon_${dest.name}",
            )
            val labelTint by animateColorAsState(
                targetValue = if (selected) colors.inkPrimary else colors.inkMuted,
                animationSpec = effectsSpec,
                label = "nav_bar_label_${dest.name}",
            )

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor)
                    .clip(shapes.cardRow)
                    .clickable(role = Role.Tab) { onSelectDestination(dest) }
                    .semantics { semanticsSelected = selected },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Box(
                    modifier = Modifier
                        .clip(shapes.pill)
                        .background(pillBg)
                        .padding(horizontal = pillPadH, vertical = 4.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = destinationIcon(dest),
                        contentDescription = dest.label,
                        tint = iconTint,
                        modifier = Modifier.size(21.dp),
                    )
                    if (showDot) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(dotColor)
                                .border(1.5.dp, colors.stratumBase, CircleShape),
                        )
                    }
                }
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = dest.label,
                    style = type.labelSmallUi.copy(
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    ),
                    color = labelTint,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
fun VernierNavigationRail(
    activeDestination: TopLevelDestination,
    activeHost: CachedHost?,
    wsState: WsConnectionState,
    onSelectDestination: (TopLevelDestination) -> Unit,
    onOpenHostSwitcher: () -> Unit,
    modifier: Modifier = Modifier,
    actionsUnreadCount: Int = 0,
    actionsIssuesCount: Int = 0,
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing
    val effectsSpec = MaterialTheme.motionScheme.fastEffectsSpec<androidx.compose.ui.graphics.Color>()
    val spatialSpec = MaterialTheme.motionScheme.fastSpatialSpec<androidx.compose.ui.unit.Dp>()

    val highlightedTab = if (activeDestination == TopLevelDestination.CONSOLE) {
        TopLevelDestination.SESSIONS
    } else {
        activeDestination
    }

    Column(
        modifier = modifier
            .width(84.dp)
            .fillMaxHeight()
            .background(colors.stratumBase)
            .padding(vertical = spacing.md)
            .selectableGroup(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(spacing.sm),
    ) {
        Box(
            modifier = Modifier
                .defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor)
                .clip(shapes.pill)
                .background(colors.stratumRaised)
                .clickable(role = Role.Button, onClick = onOpenHostSwitcher)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(wsDotColor(wsState)),
                )
                Icon(
                    imageVector = Icons.Rounded.Dns,
                    contentDescription = activeHost?.label ?: "Switch host",
                    tint = colors.inkPrimary,
                    modifier = Modifier.size(16.dp),
                )
            }
        }

        Spacer(modifier = Modifier.height(spacing.xs))

        TopLevelDestination.primaryTabs.forEach { dest ->
            val selected = dest == highlightedTab
            val showDot = dest == TopLevelDestination.ACTIONS && (actionsUnreadCount > 0 || actionsIssuesCount > 0)
            val dotColor = if (actionsIssuesCount > 0) colors.signalCrimson else colors.signalCyan
            val pillBg by animateColorAsState(
                targetValue = if (selected) colors.signalCyanDim else colors.stratumBase.copy(alpha = 0f),
                animationSpec = effectsSpec,
                label = "nav_rail_bg_${dest.name}",
            )
            val pillPadH by animateDpAsState(
                targetValue = if (selected) 16.dp else 12.dp,
                animationSpec = spatialSpec,
                label = "nav_rail_pad_${dest.name}",
            )
            val iconTint by animateColorAsState(
                targetValue = if (selected) colors.signalCyan else colors.inkMuted,
                animationSpec = effectsSpec,
                label = "nav_rail_icon_${dest.name}",
            )
            val labelTint by animateColorAsState(
                targetValue = if (selected) colors.inkPrimary else colors.inkMuted,
                animationSpec = effectsSpec,
                label = "nav_rail_label_${dest.name}",
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = spacing.sm)
                    .defaultMinSize(minHeight = 60.dp)
                    .clip(shapes.cardRow)
                    .clickable(role = Role.Tab) { onSelectDestination(dest) }
                    .semantics { semanticsSelected = selected }
                    .padding(vertical = spacing.xs),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Box(
                    modifier = Modifier
                        .clip(shapes.pill)
                        .background(pillBg)
                        .padding(horizontal = pillPadH, vertical = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = destinationIcon(dest),
                        contentDescription = dest.label,
                        tint = iconTint,
                        modifier = Modifier.size(20.dp),
                    )
                    if (showDot) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(dotColor)
                                .border(1.5.dp, colors.stratumBase, CircleShape),
                        )
                    }
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = dest.label,
                    style = type.labelSmallUi.copy(
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    ),
                    color = labelTint,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
fun PersistentHostTopBar(
    destination: TopLevelDestination,
    host: CachedHost?,
    wsState: WsConnectionState,
    onOpenHostSwitcher: () -> Unit,
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing

    val screenTitle = when (destination) {
        TopLevelDestination.SESSIONS,
        TopLevelDestination.CONSOLE,
        -> "Chats"
        TopLevelDestination.ACTIONS -> "Actions"
        TopLevelDestination.OBSERVATORY -> "Status"
        TopLevelDestination.DECK -> "Settings"
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 64.dp)
            .background(colors.chassisVoid)
            .padding(horizontal = spacing.xl, vertical = spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = screenTitle,
            style = type.headlineScreen,
            color = colors.inkPrimary,
        )

        Box(
            modifier = Modifier
                .defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor)
                .clip(shapes.pill)
                .clickable(role = Role.Button, onClick = onOpenHostSwitcher)
                .padding(vertical = 5.dp),
            contentAlignment = Alignment.Center,
        ) {
            Row(
                modifier = Modifier
                    .defaultMinSize(minHeight = 38.dp)
                    .clip(shapes.pill)
                    .background(colors.stratumRaised)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(wsDotColor(wsState)),
                )
                Text(
                    text = host?.label ?: "Select host",
                    style = type.labelUi,
                    color = colors.inkPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Icon(
                    imageVector = Icons.Rounded.ExpandMore,
                    contentDescription = "Switch host",
                    tint = colors.inkMuted,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

private fun destinationIcon(dest: TopLevelDestination): ImageVector = when (dest) {
    TopLevelDestination.SESSIONS -> Icons.Rounded.Forum
    TopLevelDestination.CONSOLE -> Icons.AutoMirrored.Rounded.Chat
    TopLevelDestination.ACTIONS -> Icons.Rounded.Bolt
    TopLevelDestination.OBSERVATORY -> Icons.Rounded.Insights
    TopLevelDestination.DECK -> Icons.Rounded.Settings
}

@Composable
fun ShellConnectionRecoveryBanner(
    host: CachedHost?,
    wsState: WsConnectionState,
    onReverifyHost: () -> Unit,
    onSwitchHost: () -> Unit,
    onReconnectNow: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val showBanner = wsState is WsConnectionState.AuthFailed ||
        wsState is WsConnectionState.Reconnecting ||
        wsState is WsConnectionState.Disconnected
    if (!showBanner) return

    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing

    val isAuthFailed = wsState is WsConnectionState.AuthFailed
    val surfaceColor = if (isAuthFailed) colors.signalCrimsonDim else colors.signalAmberDim
    val accentColor = if (isAuthFailed) colors.signalCrimson else colors.signalAmber
    val hostLabel = host?.label?.trim().orEmpty()

    val headlineText = when (wsState) {
        is WsConnectionState.AuthFailed -> {
            if (hostLabel.isNotEmpty()) "Session expired for $hostLabel" else "Host session expired"
        }
        is WsConnectionState.Reconnecting -> {
            if (hostLabel.isNotEmpty()) "Reconnecting to $hostLabel..." else "Reconnecting..."
        }
        is WsConnectionState.Disconnected -> {
            if (hostLabel.isNotEmpty()) "Disconnected from $hostLabel" else "Offline"
        }
        else -> ""
    }
    val bodyText = when (wsState) {
        is WsConnectionState.AuthFailed -> "Re-verify your host token to resume live updates."
        is WsConnectionState.Reconnecting -> "Live updates paused (attempt ${wsState.attempt}). Cached chats stay readable."
        is WsConnectionState.Disconnected -> "Live updates are paused. Cached chats stay readable."
        else -> ""
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = spacing.xl, vertical = spacing.xs)
            .clip(shapes.cardRow)
            .background(surfaceColor)
            .border(spacing.hairlineWidth, accentColor.copy(alpha = 0.4f), shapes.cardRow)
            .padding(spacing.lg),
        verticalArrangement = Arrangement.spacedBy(spacing.md),
    ) {
        Row(
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(spacing.sm),
        ) {
            Icon(
                imageVector = if (isAuthFailed) Icons.Rounded.Warning else Icons.Rounded.SyncProblem,
                contentDescription = null,
                tint = accentColor,
                modifier = Modifier
                    .padding(top = 2.dp)
                    .size(20.dp),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(spacing.xs),
            ) {
                Text(
                    text = headlineText,
                    style = type.titleBar,
                    color = colors.inkPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = bodyText,
                    style = type.bodyCompact,
                    color = colors.inkSecondary,
                )
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.sm),
        ) {
            if (isAuthFailed) {
                Button(
                    onClick = onReverifyHost,
                    shape = shapes.pill,
                    elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.signalCrimson,
                        contentColor = colors.inkInverse,
                    ),
                    modifier = Modifier.defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor),
                ) {
                    Text("Re-verify", style = type.labelUi)
                }
                TextButton(
                    onClick = onSwitchHost,
                    shape = shapes.pill,
                    modifier = Modifier.defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor),
                ) {
                    Text("Switch host", style = type.labelUi, color = colors.inkSecondary)
                }
            } else {
                Button(
                    onClick = onReconnectNow,
                    shape = shapes.pill,
                    elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.signalAmber,
                        contentColor = colors.inkInverse,
                    ),
                    modifier = Modifier.defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor),
                ) {
                    Text("Reconnect now", style = type.labelUi)
                }
            }
        }
    }
}

@Composable
private fun wsDotColor(wsState: WsConnectionState) = when (wsState) {
    is WsConnectionState.Live -> GravityWellTheme.colors.signalEmerald
    is WsConnectionState.Replaying,
    is WsConnectionState.Connecting,
    -> GravityWellTheme.colors.signalCyan
    is WsConnectionState.Reconnecting -> GravityWellTheme.colors.signalAmber
    is WsConnectionState.AuthFailed -> GravityWellTheme.colors.signalCrimson
    is WsConnectionState.Disconnected -> GravityWellTheme.colors.inkMuted
}
