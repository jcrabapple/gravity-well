package us.snakepit.gravitywell

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import us.snakepit.gravitywell.cache.GravityWellDbHelper
import us.snakepit.gravitywell.cache.OfflineCacheStore
import us.snakepit.gravitywell.security.TokenVault
import us.snakepit.gravitywell.service.PendingSharePayload
import us.snakepit.gravitywell.theme.GravityWellTheme
import us.snakepit.gravitywell.ui.shell.GravityWellAdaptiveShell
import us.snakepit.gravitywell.ui.shell.PendingDeepLink
import us.snakepit.gravitywell.ui.shell.ShellController
import us.snakepit.gravitywell.ui.shell.TopLevelDestination

/**
 * App-scoped dependency holder lazily initialized from applicationContext so
 * SQLite WAL OfflineCacheStore and AndroidKeyStore TokenVault are shared safely.
 */
class GravityWellRuntime(
    val dbHelper: GravityWellDbHelper,
    val cacheStore: OfflineCacheStore,
    val tokenVault: TokenVault,
    val appContext: Context? = null,
) {
    companion object {
        @Volatile
        private var instance: GravityWellRuntime? = null

        fun get(context: Context): GravityWellRuntime {
            val existing = instance
            if (existing != null) return existing
            return synchronized(this) {
                instance ?: run {
                    val appCtx = context.applicationContext
                    val db = GravityWellDbHelper(appCtx)
                    val cache = OfflineCacheStore(db)
                    val vault = TokenVault(appCtx)
                    GravityWellRuntime(db, cache, vault, appCtx).also { instance = it }
                }
            }
        }

        internal fun setForTest(testRuntime: GravityWellRuntime?) {
            synchronized(this) {
                instance = testRuntime
            }
        }
    }
}

class GravityWellShellViewModel(
    runtime: GravityWellRuntime,
) : ViewModel() {
    val controller: ShellController = ShellController(
        cacheStore = runtime.cacheStore,
        tokenVault = runtime.tokenVault,
        scope = viewModelScope,
        initialContext = runtime.appContext,
    )

    override fun onCleared() {
        controller.shutdown()
        super.onCleared()
    }

    class Factory(private val runtime: GravityWellRuntime) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            require(modelClass.isAssignableFrom(GravityWellShellViewModel::class.java))
            return GravityWellShellViewModel(runtime) as T
        }
    }
}

@Composable
fun GravityWellApp(
    pendingDeepLink: PendingDeepLink? = null,
    onDeepLinkConsumed: () -> Unit = {},
    requestedDestination: TopLevelDestination? = null,
    onDestinationConsumed: () -> Unit = {},
    requestedActionRunId: String? = null,
    onActionRunConsumed: () -> Unit = {},
    requestedQuickNoteId: String? = null,
    onQuickNoteConsumed: () -> Unit = {},
    requestedLaunchAction: String? = null,
    onLaunchActionConsumed: () -> Unit = {},
    pendingShare: PendingSharePayload? = null,
    onShareConsumed: () -> Unit = {},
    pendingPairingUri: String? = null,
    onPairingUriConsumed: () -> Unit = {},
    explicitController: ShellController? = null,
) {
    val context = LocalContext.current
    val controller = explicitController ?: run {
        val vm: GravityWellShellViewModel = viewModel(
            factory = GravityWellShellViewModel.Factory(GravityWellRuntime.get(context)),
        )
        vm.controller
    }

    LaunchedEffect(pendingDeepLink) {
        if (pendingDeepLink != null) {
            controller.consumeDeepLink(pendingDeepLink)
            onDeepLinkConsumed()
        }
    }

    LaunchedEffect(requestedDestination) {
        if (requestedDestination != null) {
            controller.selectDestination(requestedDestination)
            onDestinationConsumed()
        }
    }

    LaunchedEffect(requestedActionRunId) {
        if (!requestedActionRunId.isNullOrBlank()) {
            controller.openActionRun(requestedActionRunId)
            onActionRunConsumed()
        }
    }

    LaunchedEffect(requestedQuickNoteId) {
        if (!requestedQuickNoteId.isNullOrBlank()) {
            controller.openQuickNoteReminder(requestedQuickNoteId)
            onQuickNoteConsumed()
        }
    }

    LaunchedEffect(requestedLaunchAction) {
        if (!requestedLaunchAction.isNullOrBlank()) {
            when (requestedLaunchAction) {
                MainActivity.LAUNCH_ACTION_NEW_CHAT -> controller.openNewChatFromWidget()
                MainActivity.LAUNCH_ACTION_QUICK_NOTE -> controller.openQuickNoteReminder(null)
            }
            onLaunchActionConsumed()
        }
    }

    LaunchedEffect(pendingShare) {
        if (pendingShare != null) {
            controller.receiveSharedPayload(pendingShare)
            onShareConsumed()
        }
    }

    LaunchedEffect(pendingPairingUri) {
        if (!pendingPairingUri.isNullOrBlank()) {
            controller.handleIncomingPairingUri(pendingPairingUri)
            onPairingUriConsumed()
        }
    }

    val currentTheme by controller.appTheme.collectAsState()
    val view = LocalView.current
    SideEffect {
        val window = view.context.findActivity()?.window ?: return@SideEffect
        val insets = WindowCompat.getInsetsController(window, view)
        insets.isAppearanceLightStatusBars = currentTheme.isLight
        insets.isAppearanceLightNavigationBars = currentTheme.isLight
    }

    GravityWellTheme(appTheme = currentTheme, dynamicColor = false) {
        GravityWellAdaptiveShell(controller = controller)
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
