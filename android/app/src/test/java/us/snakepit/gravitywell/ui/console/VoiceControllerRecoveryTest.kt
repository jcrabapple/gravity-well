package us.snakepit.gravitywell.ui.console

import android.content.Context
import android.content.Intent
import android.content.pm.ResolveInfo
import android.content.pm.ServiceInfo
import android.os.Looper
import android.speech.RecognitionService
import android.speech.SpeechRecognizer
import androidx.test.core.app.ApplicationProvider
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import us.snakepit.gravitywell.cache.CachedHost
import us.snakepit.gravitywell.cache.GravityWellDbHelper
import us.snakepit.gravitywell.cache.OfflineCacheStore
import us.snakepit.gravitywell.net.NetworkModule
import us.snakepit.gravitywell.security.AndroidKeyStoreCipherEngine
import us.snakepit.gravitywell.security.EncryptedPayload
import us.snakepit.gravitywell.security.TokenVault
import us.snakepit.gravitywell.security.VaultCipherEngine
import us.snakepit.gravitywell.ui.sessions.SessionSupplementaryApi
import us.snakepit.gravitywell.ui.shell.ShellController

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class VoiceControllerRecoveryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private class TestAesGcmEngine : VaultCipherEngine {
        private val key: SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        override fun encrypt(plaintext: ByteArray): EncryptedPayload {
            val cipher = Cipher.getInstance(AndroidKeyStoreCipherEngine.TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, key)
            val ct = cipher.doFinal(plaintext)
            return EncryptedPayload(iv = cipher.iv, ciphertext = ct)
        }

        override fun decrypt(payload: EncryptedPayload): ByteArray {
            val cipher = Cipher.getInstance(AndroidKeyStoreCipherEngine.TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, payload.iv))
            return cipher.doFinal(payload.ciphertext)
        }
    }

    private fun registerFakeRecognitionService(ctx: Context) {
        val resolveInfo = ResolveInfo().apply {
            serviceInfo = ServiceInfo().apply {
                packageName = ctx.packageName
                name = "FakeRecognitionService"
            }
        }
        @Suppress("DEPRECATION")
        shadowOf(ctx.packageManager).addResolveInfoForIntent(
            Intent(RecognitionService.SERVICE_INTERFACE),
            resolveInfo,
        )
    }

    private fun createConsoleController(
        ctx: Context,
        scope: CoroutineScope,
        sessionId: String = "sess_voice",
    ): Pair<SessionConsoleController, GravityWellDbHelper> {
        val db = GravityWellDbHelper(ctx, null)
        val cacheStore = OfflineCacheStore(db)
        val baseUrl = "https://example.local/".toHttpUrl()
        val host = CachedHost(
            hostId = "h_voice",
            label = "aurora",
            baseUrl = baseUrl.toString(),
            defaultCwd = "/tmp",
            isActive = true,
            createdAt = "2026-12-28T00:00:00Z",
            lastVerifiedAt = "2026-12-28T00:00:00Z",
        )
        cacheStore.upsertHost(host)
        val okHttp = NetworkModule.createOkHttpClient(tokenProvider = { "tok" })
        val gwApi = NetworkModule.createGatewayApi(baseUrl, okHttp)
        val suppApi = SessionSupplementaryApi.create(baseUrl, okHttp)
        val ctrl = SessionConsoleController(
            host = host,
            sessionId = sessionId,
            baseUrl = baseUrl,
            okHttpClient = okHttp,
            gatewayApi = gwApi,
            supplementaryApi = suppApi,
            cacheStore = cacheStore,
            scope = scope,
            fileSearchDebounceMs = 0L,
            applicationContext = ctx,
        )
        return ctrl to db
    }

    @Test
    fun unavailableRecognitionShowsRecoveryBannerAndDoesNotAppendStartedNotice() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val (ctrl, db) = createConsoleController(ctx, scope)
        try {
            ctrl.startVoiceMode()
            shadowOf(Looper.getMainLooper()).idle()

            val banner = ctrl.state.value.voiceRecoveryBanner
            assertNotNull("Recovery banner must appear when speech recognition is unavailable", banner)
            assertEquals(VoiceRecoveryAction.RETRY, banner!!.action)
            assertEquals("Retry", banner.actionLabel)
            assertEquals(VoiceRecoveryMode.VOICE, banner.mode)
            assertEquals(VoiceErrorMapper.UNAVAILABLE_MESSAGE, banner.message)

            val notices = ctrl.state.value.session.ledger.filterIsInstance<LedgerItem.SystemNotice>()
            assertTrue(
                "Must not append 'Started voice chat' when startup fails",
                notices.none { it.message.contains("Started voice chat") },
            )
            assertFalse(ctrl.voiceState.value.isActive)
        } finally {
            ctrl.release()
            shadowOf(Looper.getMainLooper()).idle()
            scope.cancel()
            db.close()
        }
    }

    @Test
    fun verifiedVoiceStartupAppendsStartedNoticeAndClearsRecoveryBanner() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        registerFakeRecognitionService(ctx)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val (ctrl, db) = createConsoleController(ctx, scope)
        try {
            ctrl.onMicPermissionDenied(VoiceRecoveryMode.VOICE, shouldShowRationale = true)
            assertNotNull(ctrl.state.value.voiceRecoveryBanner)

            ctrl.startVoiceMode()
            shadowOf(Looper.getMainLooper()).idle()

            assertNull("Successful startup must dismiss recovery banner", ctrl.state.value.voiceRecoveryBanner)
            assertTrue(ctrl.voiceState.value.isActive)
            val notices = ctrl.state.value.session.ledger.filterIsInstance<LedgerItem.SystemNotice>()
            assertTrue(notices.any { it.label == "VOICE MODE" && it.message == "Started voice chat" })
        } finally {
            ctrl.release()
            shadowOf(Looper.getMainLooper()).idle()
            scope.cancel()
            db.close()
        }
    }

    @Test
    fun micPermissionDenialShowsTryAgainOnFirstDenialAndOpenSettingsOnPermanentDenial() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val (ctrl, db) = createConsoleController(ctx, scope)
        try {
            ctrl.onMicPermissionDenied(VoiceRecoveryMode.VOICE, shouldShowRationale = true)
            val firstDenial = ctrl.state.value.voiceRecoveryBanner
            assertNotNull(firstDenial)
            assertEquals(VoiceRecoveryAction.RETRY, firstDenial!!.action)
            assertEquals("Try again", firstDenial.actionLabel)
            assertEquals(VoiceRecoveryMode.VOICE, firstDenial.mode)

            ctrl.onMicPermissionDenied(VoiceRecoveryMode.DICTATE, shouldShowRationale = false)
            val permanentDenial = ctrl.state.value.voiceRecoveryBanner
            assertNotNull(permanentDenial)
            assertEquals(VoiceRecoveryAction.OPEN_SETTINGS, permanentDenial!!.action)
            assertEquals("Open Settings", permanentDenial.actionLabel)
            assertEquals(VoiceRecoveryMode.DICTATE, permanentDenial.mode)

            ctrl.dismissVoiceRecoveryBanner()
            assertNull(ctrl.state.value.voiceRecoveryBanner)
        } finally {
            ctrl.release()
            shadowOf(Looper.getMainLooper()).idle()
            scope.cancel()
            db.close()
        }
    }

    @Test
    fun midCallPermissionRevocationStopsVoiceModeAndKeepsOpenSettingsBannerVisible() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        registerFakeRecognitionService(ctx)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val (ctrl, db) = createConsoleController(ctx, scope)
        try {
            ctrl.startVoiceMode()
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue(ctrl.voiceState.value.isActive)

            ctrl.voiceEngineForTest()!!.handleRecognitionError(SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS)
            shadowOf(Looper.getMainLooper()).idle()

            assertFalse("Voice call must stop on ERROR_INSUFFICIENT_PERMISSIONS", ctrl.voiceState.value.isActive)
            val banner = ctrl.state.value.voiceRecoveryBanner
            assertNotNull("Permission recovery banner must remain visible after stopVoiceMode()", banner)
            assertEquals(VoiceRecoveryAction.OPEN_SETTINGS, banner!!.action)
            assertEquals("Open Settings", banner.actionLabel)
            assertEquals(VoiceRecoveryMode.VOICE, banner.mode)
        } finally {
            ctrl.release()
            shadowOf(Looper.getMainLooper()).idle()
            scope.cancel()
            db.close()
        }
    }

    @Test
    fun shellControllerRetainsActiveVoiceEngineAcrossRebindAndReleasesOnSwitchDetachAndShutdown() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        registerFakeRecognitionService(ctx)
        val db = GravityWellDbHelper(ctx, null)
        val cacheStore = OfflineCacheStore(db)
        val tokenVault = TokenVault(
            vaultFile = tempFolder.newFile("vault.json"),
            cipherEngine = TestAesGcmEngine(),
        )
        val host = CachedHost(
            hostId = "h_shell",
            label = "aurora",
            baseUrl = "https://example.local/",
            defaultCwd = "/tmp",
            isActive = true,
            createdAt = "2026-12-28T00:00:00Z",
            lastVerifiedAt = "2026-12-28T00:00:00Z",
        )
        cacheStore.upsertHost(host)
        tokenVault.putToken(host.hostId, "tok")

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val shell = ShellController(
            cacheStore = cacheStore,
            tokenVault = tokenVault,
            scope = scope,
            autoConnectWebSocket = false,
            initialContext = ctx,
        )
        try {
            shell.openSessionInConsole("sess_a")
            val ctrlA = shell.sessionConsoleController.value
            assertNotNull(ctrlA)
            ctrlA!!.startVoiceMode()
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue(ctrlA.voiceState.value.isActive)
            val engineA = ctrlA.voiceEngineForTest()
            assertNotNull(engineA)

            // Re-opening the same session (as on config change / re-attach) retains controller and active voice engine
            shell.openSessionInConsole("sess_a")
            assertSame(ctrlA, shell.sessionConsoleController.value)
            assertSame(engineA, ctrlA.voiceEngineForTest())
            assertTrue(ctrlA.voiceState.value.isActive)

            // Switching to session B releases session A's voice engine
            shell.openSessionInConsole("sess_b")
            shadowOf(Looper.getMainLooper()).idle()
            assertNull("Switching sessions must release previous voice engine", ctrlA.voiceEngineForTest())
            assertFalse(ctrlA.voiceState.value.isActive)

            val ctrlB = shell.sessionConsoleController.value
            assertNotNull(ctrlB)
            ctrlB!!.startVoiceMode()
            shadowOf(Looper.getMainLooper()).idle()
            assertNotNull(ctrlB.voiceEngineForTest())

            // Detaching releases session B's voice engine
            shell.detachActiveConsoleSession()
            shadowOf(Looper.getMainLooper()).idle()
            assertNull("Detaching session must release voice engine", ctrlB.voiceEngineForTest())

            // Re-opening session C and shutting down ShellController releases session C's voice engine
            shell.openSessionInConsole("sess_c")
            val ctrlC = shell.sessionConsoleController.value!!
            ctrlC.startVoiceMode()
            shadowOf(Looper.getMainLooper()).idle()
            assertNotNull(ctrlC.voiceEngineForTest())

            shell.shutdown()
            shadowOf(Looper.getMainLooper()).idle()
            assertNull("ShellController.shutdown() must release voice engine", ctrlC.voiceEngineForTest())
        } finally {
            shell.shutdown()
            shadowOf(Looper.getMainLooper()).idle()
            scope.cancel()
            db.close()
        }
    }
}
