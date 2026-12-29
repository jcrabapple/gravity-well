package us.snakepit.gravitywell.widget

import android.appwidget.AppWidgetProvider
import android.content.Context
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import us.snakepit.gravitywell.GravityWellRuntime
import us.snakepit.gravitywell.cache.CachedHost
import us.snakepit.gravitywell.net.NetworkModule

internal fun AppWidgetProvider.launchWidgetRefresh(
    dispatcher: CoroutineDispatcher = Dispatchers.IO,
    block: suspend () -> Unit,
) {
    val pendingResult = goAsync()
    CoroutineScope(SupervisorJob() + dispatcher).launch {
        try {
            block()
        } finally {
            pendingResult?.finish()
        }
    }
}

internal sealed interface WidgetNetworkRefreshResult<out T> {
    data object RuntimeUnavailable : WidgetNetworkRefreshResult<Nothing>
    data object NoActiveHost : WidgetNetworkRefreshResult<Nothing>
    data object OfflineOrUnauthenticated : WidgetNetworkRefreshResult<Nothing>
    data class Success<T>(
        val runtime: GravityWellRuntime,
        val host: CachedHost,
        val json: Json,
        val data: T,
    ) : WidgetNetworkRefreshResult<T>
}

internal object WidgetRefreshSupport {

    suspend fun <T : Any> fetchWithActiveHost(
        context: Context,
        timeoutMs: Long,
        fetch: suspend (baseUrl: HttpUrl, okHttp: OkHttpClient, json: Json) -> T,
    ): WidgetNetworkRefreshResult<T> {
        val appCtx = context.applicationContext
        val runtime = runCatching { GravityWellRuntime.get(appCtx) }.getOrNull()
            ?: return WidgetNetworkRefreshResult.RuntimeUnavailable
        val activeHost = runCatching { runtime.cacheStore.getActiveHost() }.getOrNull()
            ?: return WidgetNetworkRefreshResult.NoActiveHost

        val parsedBaseUrl = activeHost.baseUrl.toHttpUrlOrNull()
        val token = runCatching { runtime.tokenVault.getToken(activeHost.hostId) }.getOrNull()
        if (parsedBaseUrl == null || token.isNullOrBlank()) {
            return WidgetNetworkRefreshResult.OfflineOrUnauthenticated
        }

        val json = NetworkModule.defaultJson
        val data = withTimeoutOrNull(timeoutMs) {
            runCatching {
                val okHttp = NetworkModule.createOkHttpClient(
                    tokenProvider = { token },
                    json = json,
                )
                fetch(parsedBaseUrl, okHttp, json)
            }.getOrNull()
        } ?: return WidgetNetworkRefreshResult.OfflineOrUnauthenticated

        return WidgetNetworkRefreshResult.Success(
            runtime = runtime,
            host = activeHost,
            json = json,
            data = data,
        )
    }
}
