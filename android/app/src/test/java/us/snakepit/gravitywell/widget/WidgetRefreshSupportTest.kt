package us.snakepit.gravitywell.widget

import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.Context
import android.os.Bundle
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Request
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowBroadcastPendingResult
import org.robolectric.util.ReflectionHelpers
import us.snakepit.gravitywell.GravityWellRuntime
import us.snakepit.gravitywell.cache.CachedHost
import us.snakepit.gravitywell.cache.GravityWellDbHelper
import us.snakepit.gravitywell.cache.OfflineCacheStore
import us.snakepit.gravitywell.security.AndroidKeyStoreCipherEngine
import us.snakepit.gravitywell.security.EncryptedPayload
import us.snakepit.gravitywell.security.TokenVault
import us.snakepit.gravitywell.security.VaultCipherEngine

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class WidgetRefreshSupportTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var context: Context
    private lateinit var dbHelper: GravityWellDbHelper
    private lateinit var cacheStore: OfflineCacheStore
    private lateinit var tokenVault: TokenVault

    private class TestAesGcmEngine : VaultCipherEngine {
        private val key: SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        override fun encrypt(plaintext: ByteArray): EncryptedPayload {
            val cipher = Cipher.getInstance(AndroidKeyStoreCipherEngine.TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, key)
            return EncryptedPayload(iv = cipher.iv, ciphertext = cipher.doFinal(plaintext))
        }

        override fun decrypt(payload: EncryptedPayload): ByteArray {
            val cipher = Cipher.getInstance(AndroidKeyStoreCipherEngine.TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, payload.iv))
            return cipher.doFinal(payload.ciphertext)
        }
    }

    private class TestWidgetProvider : AppWidgetProvider()

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        dbHelper = GravityWellDbHelper(context, databaseName = null)
        cacheStore = OfflineCacheStore(dbHelper)
        tokenVault = TokenVault(File(tempFolder.root, "widget_refresh_vault.json"), TestAesGcmEngine())
        GravityWellRuntime.setForTest(GravityWellRuntime(dbHelper, cacheStore, tokenVault, context))
    }

    @After
    fun tearDown() {
        GravityWellRuntime.setForTest(null)
        dbHelper.close()
    }

    private fun attachPendingResult(provider: BroadcastReceiver): BroadcastReceiver.PendingResult {
        val pending: BroadcastReceiver.PendingResult = ReflectionHelpers.callStaticMethod(
            ShadowBroadcastPendingResult::class.java,
            "create",
            ReflectionHelpers.ClassParameter.from(Int::class.javaPrimitiveType!!, 0),
            ReflectionHelpers.ClassParameter.from(String::class.java, null),
            ReflectionHelpers.ClassParameter.from(Bundle::class.java, Bundle()),
            ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType!!, false),
        )
        ReflectionHelpers.setField(provider, "mPendingResult", pending)
        return pending
    }

    private fun saveActiveHost(
        hostId: String = "h1",
        baseUrl: String = "http://127.0.0.1:8080",
    ) {
        cacheStore.upsertHost(
            CachedHost(
                hostId = hostId,
                label = "aurora",
                baseUrl = baseUrl,
                isActive = true,
                createdAt = "2026-12-22T19:00:00Z",
                lastVerifiedAt = "2026-12-22T19:00:00Z",
            ),
        )
    }

    @Test
    fun `launchWidgetRefresh runs suspend block and finishes pendingResult`() = runTest {
        val provider = TestWidgetProvider()
        val pending = attachPendingResult(provider)

        val ran = AtomicBoolean(false)
        val dispatcher = StandardTestDispatcher(testScheduler)
        provider.launchWidgetRefresh(dispatcher = dispatcher) {
            ran.set(true)
        }

        assertFalse(Shadows.shadowOf(pending).future.isDone)
        testScheduler.advanceUntilIdle()
        assertTrue(ran.get())
        assertTrue(Shadows.shadowOf(pending).future.isDone)
    }

    @Test
    fun `launchWidgetRefresh finishes pendingResult even when block throws`() {
        val provider = TestWidgetProvider()
        val pending = attachPendingResult(provider)

        val started = CountDownLatch(1)
        val originalHandler = Thread.getDefaultUncaughtExceptionHandler()
        val uncaught = CountDownLatch(1)
        Thread.setDefaultUncaughtExceptionHandler { _, _ -> uncaught.countDown() }
        try {
            provider.launchWidgetRefresh {
                started.countDown()
                error("boom")
            }
            assertTrue(started.await(5, TimeUnit.SECONDS))
            assertTrue(uncaught.await(5, TimeUnit.SECONDS))
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(originalHandler)
        }
        assertTrue(Shadows.shadowOf(pending).future.isDone)
    }

    @Test
    fun `fetchWithActiveHost returns NoActiveHost when cache has no active host`() = runBlocking {
        val result = WidgetRefreshSupport.fetchWithActiveHost(
            context = context,
            timeoutMs = 1_000L,
        ) { _, _, _ -> "unexpected" }

        assertEquals(WidgetNetworkRefreshResult.NoActiveHost, result)
    }

    @Test
    fun `fetchWithActiveHost returns OfflineOrUnauthenticated when baseUrl is invalid`() = runBlocking {
        saveActiveHost(baseUrl = "not-a-valid-url")
        tokenVault.putToken("h1", "secret-token")

        val result = WidgetRefreshSupport.fetchWithActiveHost(
            context = context,
            timeoutMs = 1_000L,
        ) { _, _, _ -> "unexpected" }

        assertEquals(WidgetNetworkRefreshResult.OfflineOrUnauthenticated, result)
    }

    @Test
    fun `fetchWithActiveHost returns OfflineOrUnauthenticated when token is missing`() = runBlocking {
        saveActiveHost(baseUrl = "https://aurora.example.test")

        val result = WidgetRefreshSupport.fetchWithActiveHost(
            context = context,
            timeoutMs = 1_000L,
        ) { _, _, _ -> "unexpected" }

        assertEquals(WidgetNetworkRefreshResult.OfflineOrUnauthenticated, result)
    }

    @Test
    fun `fetchWithActiveHost returns OfflineOrUnauthenticated when fetch throws`() = runBlocking {
        saveActiveHost(baseUrl = "https://aurora.example.test")
        tokenVault.putToken("h1", "secret-token")

        val result = WidgetRefreshSupport.fetchWithActiveHost(
            context = context,
            timeoutMs = 1_000L,
        ) { _, _, _ ->
            throw IllegalStateException("network failure")
        }

        assertEquals(WidgetNetworkRefreshResult.OfflineOrUnauthenticated, result)
    }

    @Test
    fun `fetchWithActiveHost returns OfflineOrUnauthenticated when request exceeds timeoutMs`() = runBlocking {
        saveActiveHost(baseUrl = "https://aurora.example.test")
        tokenVault.putToken("h1", "secret-token")

        val result = WidgetRefreshSupport.fetchWithActiveHost(
            context = context,
            timeoutMs = 50L,
        ) { _, _, _ ->
            delay(500L)
            "too-late"
        }

        assertEquals(WidgetNetworkRefreshResult.OfflineOrUnauthenticated, result)
    }

    @Test
    fun `fetchWithActiveHost creates authenticated OkHttpClient and returns Success`() = runBlocking {
        val server = MockWebServer()
        server.enqueue(MockResponse.Builder().code(200).body("""{"ok":true}""").build())
        server.start()
        try {
            saveActiveHost(baseUrl = server.url("/").toString())
            tokenVault.putToken("h1", "tok_widget_123")

            val result = WidgetRefreshSupport.fetchWithActiveHost(
                context = context,
                timeoutMs = 5_000L,
            ) { baseUrl, okHttp, _ ->
                val req = Request.Builder()
                    .url(baseUrl.newBuilder().addPathSegment("ping").build())
                    .build()
                okHttp.newCall(req).execute().use { resp ->
                    resp.body.string()
                }
            }

            assertTrue(result is WidgetNetworkRefreshResult.Success)
            val success = result as WidgetNetworkRefreshResult.Success
            assertEquals("h1", success.host.hostId)
            assertEquals("""{"ok":true}""", success.data)

            val recorded = server.takeRequest(2, TimeUnit.SECONDS)
            assertEquals("Bearer tok_widget_123", recorded?.headers?.get("Authorization"))
            assertEquals("/ping", recorded?.target)
        } finally {
            server.close()
        }
    }
}
