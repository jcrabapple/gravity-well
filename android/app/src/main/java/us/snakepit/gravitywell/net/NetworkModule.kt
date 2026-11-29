package us.snakepit.gravitywell.net

import java.util.concurrent.TimeUnit
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

data class NetworkTimeouts(
    val connectTimeoutMs: Long = 10_000L,
    val readTimeoutMs: Long = 30_000L,
    val writeTimeoutMs: Long = 30_000L,
    val pingIntervalMs: Long = 20_000L,
)

/**
 * Shared networking factory (docs/SPEC.md D14).
 * Both app runtime and JVM MockWebServer tests MUST construct OkHttpClient and
 * GatewayApi through this module so auth injection and error mapping share one pipeline.
 */
object NetworkModule {
    val defaultJson: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }

    private val sharedRootClient: OkHttpClient = OkHttpClient()

    fun createOkHttpClient(
        tokenProvider: () -> String? = { null },
        timeouts: NetworkTimeouts = NetworkTimeouts(),
        json: Json = defaultJson,
        configure: (OkHttpClient.Builder) -> Unit = {},
    ): OkHttpClient {
        val builder = sharedRootClient.newBuilder()
            .connectTimeout(timeouts.connectTimeoutMs, TimeUnit.MILLISECONDS)
            .readTimeout(timeouts.readTimeoutMs, TimeUnit.MILLISECONDS)
            .writeTimeout(timeouts.writeTimeoutMs, TimeUnit.MILLISECONDS)
            .pingInterval(timeouts.pingIntervalMs, TimeUnit.MILLISECONDS)
            .addInterceptor(LongOperationTimeoutInterceptor(defaultReadTimeoutMs = timeouts.readTimeoutMs))
            .addInterceptor(AuthHeaderInterceptor(tokenProvider))
            .addInterceptor(GatewayErrorInterceptor(json))
        configure(builder)
        return builder.build()
    }

    /**
     * Raises per-call read timeouts for legitimately long-running gateway operations
     * (`/btw` up to 65s, `git push` up to 45s, `POST /api/sessions` with worktree/ACP start,
     * `/resume` with history replay, and `agy update`) without bloating normal API timeouts.
     */
    private class LongOperationTimeoutInterceptor(
        private val defaultReadTimeoutMs: Long,
    ) : Interceptor {
        override fun intercept(chain: Interceptor.Chain): okhttp3.Response {
            val req = chain.request()
            val path = req.url.encodedPath
            val method = req.method
            val neededMs = when {
                method == "POST" && path.endsWith("/btw") -> 80_000L
                method == "POST" && path.endsWith("/changes/push") -> 60_000L
                method == "POST" && path.endsWith("/resume") -> 75_000L
                method == "POST" && path.endsWith("/api/sessions") -> 60_000L
                method == "POST" && path.endsWith("/api/observatory/update") -> 75_000L
                method == "POST" && (path.endsWith("/plugins/install") || path.endsWith("/plugins/validate")) -> 45_000L
                else -> defaultReadTimeoutMs
            }
            val effectiveChain = if (neededMs > defaultReadTimeoutMs) {
                chain.withReadTimeout(neededMs.toInt(), TimeUnit.MILLISECONDS)
            } else {
                chain
            }
            return effectiveChain.proceed(req)
        }
    }

    fun createRetrofit(
        baseUrl: HttpUrl,
        okHttpClient: OkHttpClient,
        json: Json = defaultJson,
    ): Retrofit {
        val normalized = if (baseUrl.encodedPath.endsWith("/")) {
            baseUrl
        } else {
            baseUrl.newBuilder().encodedPath("${baseUrl.encodedPath}/").build()
        }
        return Retrofit.Builder()
            .baseUrl(normalized)
            .client(okHttpClient)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
    }

    fun createGatewayApi(
        baseUrl: HttpUrl,
        okHttpClient: OkHttpClient,
        json: Json = defaultJson,
    ): GatewayApi = createRetrofit(baseUrl, okHttpClient, json).create(GatewayApi::class.java)
}
