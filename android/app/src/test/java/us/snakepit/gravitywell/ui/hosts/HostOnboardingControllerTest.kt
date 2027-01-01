package us.snakepit.gravitywell.ui.hosts

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import java.io.File
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.WebSocket
import okhttp3.WebSocketListener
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
import org.robolectric.annotation.Config
import us.snakepit.gravitywell.cache.GravityWellDbHelper
import us.snakepit.gravitywell.cache.OfflineCacheStore
import us.snakepit.gravitywell.net.HostVerificationReport
import us.snakepit.gravitywell.net.HostVerifier
import us.snakepit.gravitywell.net.NetworkModule
import us.snakepit.gravitywell.net.VerificationLegId
import us.snakepit.gravitywell.net.VerificationLegStatus
import us.snakepit.gravitywell.security.AndroidKeyStoreCipherEngine
import us.snakepit.gravitywell.security.EncryptedPayload
import us.snakepit.gravitywell.security.TokenVault
import us.snakepit.gravitywell.security.VaultCipherEngine

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class HostOnboardingControllerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var server: MockWebServer
    private lateinit var dbFile: File
    private lateinit var dbHelper: GravityWellDbHelper
    private lateinit var cacheStore: OfflineCacheStore
    private lateinit var tokenVault: TokenVault
    private lateinit var controllerScope: CoroutineScope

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

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        val context = ApplicationProvider.getApplicationContext<Context>()
        dbFile = File(tempFolder.root, "onboarding_test.db")
        dbHelper = GravityWellDbHelper(context, dbFile.absolutePath)
        cacheStore = OfflineCacheStore(dbHelper)
        tokenVault = TokenVault(File(tempFolder.root, "hosts_vault.json"), TestAesGcmEngine())
        controllerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }

    @After
    fun tearDown() {
        controllerScope.cancel()
        dbHelper.close()
        server.close()
    }

    @Test
    fun `release mode rejects cleartext http while debug mode surfaces amber warning`() {
        val verifier = HostVerifier(NetworkModule.createOkHttpClient())
        val releaseCtrl = HostOnboardingController(
            verifier = verifier,
            cacheStore = cacheStore,
            tokenVault = tokenVault,
            scope = controllerScope,
            isDebugBuild = false,
        )
        releaseCtrl.updateBaseUrl("http://192.168.1.10:9340")
        assertEquals(
            "HTTPS required in release builds (Tailscale Serve / TLS proxy)",
            releaseCtrl.state.value.urlValidationError,
        )
        assertFalse(releaseCtrl.state.value.showDebugCleartextWarning)

        val debugCtrl = HostOnboardingController(
            verifier = verifier,
            cacheStore = cacheStore,
            tokenVault = tokenVault,
            scope = controllerScope,
            isDebugBuild = true,
        )
        debugCtrl.updateBaseUrl("http://192.168.1.10:9340")
        assertNull(debugCtrl.state.value.urlValidationError)
        assertTrue(debugCtrl.state.value.showDebugCleartextWarning)
    }

    @Test
    fun `three-leg preflight gates save button, invalidates on edit, and stores token only in vault`() = runBlocking {
        val verifier = HostVerifier(NetworkModule.createOkHttpClient(), wsHelloTimeoutMs = 3_000L)
        val ctrl = HostOnboardingController(
            verifier = verifier,
            cacheStore = cacheStore,
            tokenVault = tokenVault,
            scope = controllerScope,
            isDebugBuild = true,
        )

        val rawSecret = "gw_super_secret_token_do_not_leak_9911"
        ctrl.updateBaseUrl(server.url("/").toString())
        ctrl.updateBearerToken(rawSecret)
        assertFalse(ctrl.state.value.canSaveVerifiedHost)
        assertNull("Cannot save before preflight passes", ctrl.saveVerifiedHost())
        assertTrue("Vault must remain empty before Leg 3 succeeds", tokenVault.listHostIds().isEmpty())

        // Enqueue 3 passing legs
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .body("""{"status":"ok","agy_version":"1.5.15","protocol_version":1}""")
                .build(),
        )
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .body("""{"gateway_version":"0.1.0","agy_version":"1.5.15","hostname":"aurora","default_cwd":"/home/jason","capabilities":{"resume_session":true,"fork":false,"gateway_title_override":true,"elicitation":true}}""")
                .build(),
        )
        server.enqueue(
            MockResponse.Builder()
                .code(201)
                .body("""{"ticket":"gwt_ok_1","ttl_seconds":30}""")
                .build(),
        )
        server.enqueue(
            MockResponse.Builder()
                .webSocketUpgrade(
                    object : WebSocketListener() {
                        override fun onOpen(webSocket: WebSocket, response: okhttp3.Response) {
                            webSocket.send("""{"frame":"hello","gateway_version":"0.1.0","agy_version":"1.5.15","server_time":"2026-11-23T15:00:00Z","latest_cursor":77,"capabilities":{"fork":false}}""")
                        }
                        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                            webSocket.close(1000, null)
                        }
                    },
                )
                .build(),
        )

        val done = CompletableDeferred<HostVerificationReport?>()
        ctrl.runPreflightCheck { done.complete(it) }
        val report = withTimeout(5_000L) { done.await() }
        assertNotNull(report)
        assertTrue(report!!.isAllVerified)
        assertTrue(ctrl.state.value.canSaveVerifiedHost)
        assertEquals("aurora", ctrl.state.value.label)
        assertEquals(VerificationLegStatus.VERIFIED, ctrl.state.value.legs[VerificationLegId.WS_TICKET_HELLO]?.status)

        // Mutating token after verification MUST invalidate canSaveVerifiedHost
        ctrl.updateBearerToken("tampered_unverified_token")
        assertFalse("Editing token after preflight must revoke save gate", ctrl.state.value.canSaveVerifiedHost)
        assertNull(ctrl.saveVerifiedHost())

        // Re-verify with genuine token and save
        ctrl.updateBearerToken(rawSecret)
        server.enqueue(MockResponse.Builder().code(200).body("""{"status":"ok","agy_version":"1.5.15","protocol_version":1}""").build())
        server.enqueue(MockResponse.Builder().code(200).body("""{"hostname":"aurora","default_cwd":"/home/jason","agy_version":"1.5.15","capabilities":{"fork":false}}""").build())
        server.enqueue(MockResponse.Builder().code(201).body("""{"ticket":"gwt_ok_2","ttl_seconds":30}""").build())
        server.enqueue(
            MockResponse.Builder()
                .webSocketUpgrade(
                    object : WebSocketListener() {
                        override fun onOpen(webSocket: WebSocket, response: okhttp3.Response) {
                            webSocket.send("""{"frame":"hello","latest_cursor":88,"capabilities":{"fork":false}}""")
                        }
                        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                            webSocket.close(1000, null)
                        }
                    },
                )
                .build(),
        )
        val done2 = CompletableDeferred<HostVerificationReport?>()
        ctrl.runPreflightCheck { done2.complete(it) }
        withTimeout(5_000L) { done2.await() }
        assertTrue(ctrl.state.value.canSaveVerifiedHost)

        val saved = ctrl.saveVerifiedHost()
        assertNotNull(saved)
        assertEquals("aurora", saved!!.label)
        assertEquals(88L, saved.lastCursor)
        assertEquals(rawSecret, tokenVault.getToken(saved.hostId))

        // Verify SQLite DB file on disk contains zero bytes of the bearer token
        dbHelper.writableDatabase.rawQuery("PRAGMA wal_checkpoint(FULL);", null).close()
        val sqliteBytes = dbFile.readBytes().decodeToString()
        assertFalse("SQLite cache must never contain bearer token", sqliteBytes.contains(rawSecret))
    }

    @Test
    fun `redeemPairingUri exchanges one-time code and auto-runs 3-leg verification`() = runBlocking {
        val verifier = HostVerifier(NetworkModule.createOkHttpClient(), wsHelloTimeoutMs = 3_000L)
        val ctrl = HostOnboardingController(
            verifier = verifier,
            cacheStore = cacheStore,
            tokenVault = tokenVault,
            scope = controllerScope,
            isDebugBuild = true,
        )

        val base = server.url("/").toString().trimEnd('/')
        val encodedUrl = java.net.URLEncoder.encode(base, "UTF-8")
        val pairingUri = "gravitywell://pair?url=$encodedUrl&code=gwp_once123&name=aurora"

        // 1. POST /api/pair/redeem -> returns bearer token
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .body("""{"token":"gw_paired_token_77","hostname":"aurora","gateway_version":"0.1.0","default_cwd":"/home/jason"}""")
                .build(),
        )
        // 2-4. Auto-triggered 3-leg preflight
        server.enqueue(MockResponse.Builder().code(200).body("""{"status":"ok","agy_version":"1.5.15","protocol_version":1}""").build())
        server.enqueue(MockResponse.Builder().code(200).body("""{"hostname":"aurora","default_cwd":"/home/jason","agy_version":"1.5.15","capabilities":{"fork":false}}""").build())
        server.enqueue(MockResponse.Builder().code(201).body("""{"ticket":"gwt_pair_1","ttl_seconds":30}""").build())
        server.enqueue(
            MockResponse.Builder()
                .webSocketUpgrade(
                    object : WebSocketListener() {
                        override fun onOpen(webSocket: WebSocket, response: okhttp3.Response) {
                            webSocket.send("""{"frame":"hello","latest_cursor":99,"capabilities":{"fork":false}}""")
                        }
                        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                            webSocket.close(1000, null)
                        }
                    },
                )
                .build(),
        )

        val done = CompletableDeferred<HostVerificationReport?>()
        ctrl.redeemPairingUri(pairingUri) { done.complete(it) }
        val report = withTimeout(5_000L) { done.await() }
        assertNotNull(report)
        assertTrue(report!!.isAllVerified)
        assertEquals("gw_paired_token_77", ctrl.state.value.bearerToken)
        assertEquals("aurora", ctrl.state.value.label)
        assertTrue(ctrl.state.value.canSaveVerifiedHost)
        assertNull(ctrl.state.value.pairingError)
        assertNull(
            "pairingStatusMessage must clear after preflight succeeds",
            ctrl.state.value.pairingStatusMessage,
        )

        // Verify expired/replayed code surfaces friendly 401 message without touching token
        val ctrl2 = HostOnboardingController(
            verifier = verifier,
            cacheStore = cacheStore,
            tokenVault = tokenVault,
            scope = controllerScope,
            isDebugBuild = true,
        )
        server.enqueue(
            MockResponse.Builder()
                .code(401)
                .body("""{"error":{"code":"unauthorized","message":"Pairing code is invalid or expired.","status":401,"details":{}}}""")
                .build(),
        )
        val doneErr = CompletableDeferred<HostVerificationReport?>()
        ctrl2.redeemPairingUri(pairingUri) { doneErr.complete(it) }
        val errReport = withTimeout(5_000L) { doneErr.await() }
        assertNull(errReport)
        assertEquals("", ctrl2.state.value.bearerToken)
        assertTrue(ctrl2.state.value.pairingError?.contains("expired or already used") == true)
        assertNull(ctrl2.state.value.pairingStatusMessage)
    }

    @Test
    fun `pairingStatusMessage clears after preflight failure and after manual credential edits`() = runBlocking {
        val verifier = HostVerifier(NetworkModule.createOkHttpClient(), wsHelloTimeoutMs = 3_000L)
        val ctrl = HostOnboardingController(
            verifier = verifier,
            cacheStore = cacheStore,
            tokenVault = tokenVault,
            scope = controllerScope,
            isDebugBuild = true,
        )

        val base = server.url("/").toString().trimEnd('/')
        val encodedUrl = java.net.URLEncoder.encode(base, "UTF-8")
        val pairingUri = "gravitywell://pair?url=$encodedUrl&code=gwp_failpreflight&name=aurora"

        // 1. Pairing redemption succeeds, then Leg 1 succeeds, Leg 2 fails with 401
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .body("""{"token":"gw_bad_after_pair","hostname":"aurora","gateway_version":"0.1.0","default_cwd":"/home/jason"}""")
                .build(),
        )
        server.enqueue(MockResponse.Builder().code(200).body("""{"status":"ok","agy_version":"1.5.15","protocol_version":1}""").build())
        server.enqueue(
            MockResponse.Builder()
                .code(401)
                .body("""{"error":{"code":"unauthorized","message":"Invalid token","status":401,"details":{}}}""")
                .build(),
        )

        val doneFail = CompletableDeferred<HostVerificationReport?>()
        ctrl.redeemPairingUri(pairingUri) { doneFail.complete(it) }
        val failReport = withTimeout(5_000L) { doneFail.await() }
        assertNotNull(failReport)
        assertFalse(failReport!!.isAllVerified)
        assertEquals(VerificationLegStatus.FAILED, ctrl.state.value.legs[VerificationLegId.AUTH_CAPABILITIES]?.status)
        assertNull(
            "pairingStatusMessage must clear after preflight failure",
            ctrl.state.value.pairingStatusMessage,
        )

        // 2. Editing baseUrl while pairingStatusMessage is active clears it immediately
        val ctrlUrlEdit = HostOnboardingController(
            verifier = verifier,
            cacheStore = cacheStore,
            tokenVault = tokenVault,
            scope = controllerScope,
            isDebugBuild = true,
        )
        // Delay redemption response so pairingStatusMessage is set ("Redeeming one-time pairing code...")
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .headersDelay(250, java.util.concurrent.TimeUnit.MILLISECONDS)
                .body("""{"token":"gw_tok_url_edit","hostname":"aurora","gateway_version":"0.1.0","default_cwd":"/home/jason"}""")
                .build(),
        )
        server.enqueue(MockResponse.Builder().code(500).body("""{"error":{"code":"err","message":"fail","status":500,"details":{}}}""").build())
        val doneUrlEdit = CompletableDeferred<HostVerificationReport?>()
        ctrlUrlEdit.redeemPairingUri(pairingUri) { doneUrlEdit.complete(it) }
        assertNotNull(ctrlUrlEdit.state.value.pairingStatusMessage)
        ctrlUrlEdit.updateBaseUrl(server.url("/edited").toString())
        assertNull(
            "updateBaseUrl must clear pairingStatusMessage",
            ctrlUrlEdit.state.value.pairingStatusMessage,
        )
        withTimeout(5_000L) { doneUrlEdit.await() }

        // 3. Editing bearerToken while pairingStatusMessage is active clears it immediately
        val ctrlTokenEdit = HostOnboardingController(
            verifier = verifier,
            cacheStore = cacheStore,
            tokenVault = tokenVault,
            scope = controllerScope,
            isDebugBuild = true,
        )
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .headersDelay(250, java.util.concurrent.TimeUnit.MILLISECONDS)
                .body("""{"token":"gw_tok_edit","hostname":"aurora","gateway_version":"0.1.0","default_cwd":"/home/jason"}""")
                .build(),
        )
        server.enqueue(MockResponse.Builder().code(500).body("""{"error":{"code":"err","message":"fail","status":500,"details":{}}}""").build())
        val doneTokenEdit = CompletableDeferred<HostVerificationReport?>()
        ctrlTokenEdit.redeemPairingUri(pairingUri) { doneTokenEdit.complete(it) }
        assertNotNull(ctrlTokenEdit.state.value.pairingStatusMessage)
        ctrlTokenEdit.updateBearerToken("gw_manual_override_token")
        assertNull(
            "updateBearerToken must clear pairingStatusMessage",
            ctrlTokenEdit.state.value.pairingStatusMessage,
        )
        withTimeout(5_000L) { doneTokenEdit.await() }

        // 4. Validation failure in runPreflightCheck clears pairingStatusMessage
        val releaseCtrl = HostOnboardingController(
            verifier = verifier,
            cacheStore = cacheStore,
            tokenVault = tokenVault,
            scope = controllerScope,
            isDebugBuild = false,
        )
        releaseCtrl.updateBaseUrl("http://192.168.1.10:9340")
        val doneValFail = CompletableDeferred<HostVerificationReport?>()
        releaseCtrl.runPreflightCheck { doneValFail.complete(it) }
        assertNull(withTimeout(5_000L) { doneValFail.await() })
        assertNotNull(releaseCtrl.state.value.urlValidationError)
        assertNull(releaseCtrl.state.value.pairingStatusMessage)
    }

    @Test
    fun `external pairing link requires explicit confirmation and does not hijack active host`() = runBlocking {
        // Seed an already-active host
        cacheStore.upsertHost(
            us.snakepit.gravitywell.cache.CachedHost(
                hostId = "host_existing",
                label = "primary",
                baseUrl = "https://primary.tailnet.ts.net/",
                isActive = true,
                createdAt = "2026-12-01T00:00:00Z",
                lastVerifiedAt = "2026-12-01T00:00:00Z",
            ),
        )

        val verifier = HostVerifier(NetworkModule.createOkHttpClient(), wsHelloTimeoutMs = 3_000L)
        val ctrl = HostOnboardingController(
            verifier = verifier,
            cacheStore = cacheStore,
            tokenVault = tokenVault,
            scope = controllerScope,
            isDebugBuild = true,
        )

        val base = server.url("/").toString().trimEnd('/')
        val encodedUrl = java.net.URLEncoder.encode(base, "UTF-8")
        val pairingUri = "gravitywell://pair?url=$encodedUrl&code=gwp_ext999&name=secondary"

        // Staging MUST NOT contact the server until user confirms
        ctrl.stageExternalPairingUri(pairingUri)
        assertNotNull(ctrl.state.value.pendingExternalPairing)
        assertEquals(base, ctrl.state.value.pendingExternalPairing?.baseUrl)
        assertEquals(0, server.requestCount)

        // Confirming redeems and runs 3-leg verification
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .body("""{"token":"gw_ext_tok","hostname":"secondary","gateway_version":"0.1.0","default_cwd":"/tmp"}""")
                .build(),
        )
        server.enqueue(MockResponse.Builder().code(200).body("""{"status":"ok","agy_version":"1.5.15","protocol_version":1}""").build())
        server.enqueue(MockResponse.Builder().code(200).body("""{"hostname":"secondary","default_cwd":"/tmp","agy_version":"1.5.15","capabilities":{"fork":false}}""").build())
        server.enqueue(MockResponse.Builder().code(201).body("""{"ticket":"gwt_ext_1","ttl_seconds":30}""").build())
        server.enqueue(
            MockResponse.Builder()
                .webSocketUpgrade(
                    object : WebSocketListener() {
                        override fun onOpen(webSocket: WebSocket, response: okhttp3.Response) {
                            webSocket.send("""{"frame":"hello","latest_cursor":10,"capabilities":{"fork":false}}""")
                        }
                        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                            webSocket.close(1000, null)
                        }
                    },
                )
                .build(),
        )

        val done = CompletableDeferred<HostVerificationReport?>()
        ctrl.confirmExternalPairing { done.complete(it) }
        val report = withTimeout(5_000L) { done.await() }
        assertNotNull(report)
        assertTrue(report!!.isAllVerified)
        assertNull(ctrl.state.value.pendingExternalPairing)

        val saved = ctrl.saveVerifiedHost()
        assertNotNull(saved)
        assertFalse(
            "External pairing must not hijack existing active host",
            saved!!.isActive,
        )
    }

    @Test
    fun `ShareIntentParser accepts external content URIs and rejects file and own FileProvider URIs`() {
        val externalContent = android.net.Uri.parse("content://com.example.gallery/media/42")
        val privateFile = android.net.Uri.parse("file:///data/data/us.snakepit.gravitywell/databases/gw.db")
        val ownProvider = android.net.Uri.parse("content://us.snakepit.gravitywell.fileprovider/exports/chat.md")
        val ownDebugProvider = android.net.Uri.parse("content://us.snakepit.gravitywell.debug.fileprovider/exports/chat.md")
        val userZeroOwnProvider = android.net.Uri.parse("content://0@us.snakepit.gravitywell.fileprovider/exports/chat.md")
        val userTenOwnDebugProvider = android.net.Uri.parse("content://10@us.snakepit.gravitywell.debug.fileprovider/exports/chat.md")
        val uppercaseOwnProvider = android.net.Uri.parse("content://US.SNAKEPIT.GRAVITYWELL.FILEPROVIDER/exports/chat.md")
        val mixedCasePrefixedOwnProvider = android.net.Uri.parse("content://0@Us.SnakePit.GravityWell.FileProvider/exports/chat.md")
        val externalWithUserInfo = android.net.Uri.parse("content://user@com.example.provider/item")
        val encodedAtOwnProvider = android.net.Uri.parse("content://0%40us.snakepit.gravitywell.fileprovider/exports/chat.md")
        val ownProviderWithPort = android.net.Uri.parse("content://us.snakepit.gravitywell.fileprovider:80/exports/chat.md")
        val externalWithPort = android.net.Uri.parse("content://com.example.provider:8080/item")
        val whitespaceOwnProvider = android.net.Uri.parse("content://%20us.snakepit.gravitywell.fileprovider/exports/chat.md")

        val multiIntent = android.content.Intent(android.content.Intent.ACTION_SEND_MULTIPLE).apply {
            putParcelableArrayListExtra(
                android.content.Intent.EXTRA_STREAM,
                arrayListOf(
                    externalContent,
                    privateFile,
                    ownProvider,
                    ownDebugProvider,
                    userZeroOwnProvider,
                    userTenOwnDebugProvider,
                    uppercaseOwnProvider,
                    mixedCasePrefixedOwnProvider,
                    externalWithUserInfo,
                    encodedAtOwnProvider,
                    ownProviderWithPort,
                    externalWithPort,
                    whitespaceOwnProvider,
                ),
            )
        }
        val extracted = us.snakepit.gravitywell.service.ShareIntentParser.extract(multiIntent)
        assertNotNull(extracted)
        assertEquals(listOf(externalContent), extracted!!.uris)

        assertTrue(us.snakepit.gravitywell.service.ShareIntentParser.isAllowedSharedUri(externalContent))
        assertFalse(us.snakepit.gravitywell.service.ShareIntentParser.isAllowedSharedUri(userZeroOwnProvider))
        assertFalse(us.snakepit.gravitywell.service.ShareIntentParser.isAllowedSharedUri(userTenOwnDebugProvider))
        assertFalse(us.snakepit.gravitywell.service.ShareIntentParser.isAllowedSharedUri(uppercaseOwnProvider))
        assertFalse(us.snakepit.gravitywell.service.ShareIntentParser.isAllowedSharedUri(mixedCasePrefixedOwnProvider))
        assertFalse(us.snakepit.gravitywell.service.ShareIntentParser.isAllowedSharedUri(externalWithUserInfo))
        assertFalse(us.snakepit.gravitywell.service.ShareIntentParser.isAllowedSharedUri(encodedAtOwnProvider))
        assertFalse(us.snakepit.gravitywell.service.ShareIntentParser.isAllowedSharedUri(ownProviderWithPort))
        assertFalse(us.snakepit.gravitywell.service.ShareIntentParser.isAllowedSharedUri(externalWithPort))
        assertFalse(us.snakepit.gravitywell.service.ShareIntentParser.isAllowedSharedUri(whitespaceOwnProvider))

        val customOwnUri = android.net.Uri.parse("content://com.custom.app.fileprovider/exports/chat.md")
        assertFalse(
            us.snakepit.gravitywell.service.ShareIntentParser.isAllowedSharedUri(
                customOwnUri,
                ownAuthority = " 0@Com.Custom.App.FileProvider ",
            ),
        )

        val onlyMalicious = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
            putExtra(android.content.Intent.EXTRA_STREAM, privateFile)
        }
        assertNull(us.snakepit.gravitywell.service.ShareIntentParser.extract(onlyMalicious))
    }
}
