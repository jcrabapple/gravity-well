package us.snakepit.gravitywell.service

import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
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

class PairingAndUpdaterTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.close()
    }

    @Test
    fun `PairingUriParser parses valid URIs and rejects malformed inputs`() {
        val parsed = PairingUriParser.parse(
            "gravitywell://pair?url=https%3A%2F%2Faurora.tailnet.ts.net%3A9340&code=gwp_abc123&name=aurora",
        )
        assertNotNull(parsed)
        assertEquals("https://aurora.tailnet.ts.net:9340", parsed!!.baseUrl)
        assertEquals("gwp_abc123", parsed.code)
        assertEquals("aurora", parsed.hostName)

        val noName = PairingUriParser.parse("gravitywell://pair?url=http%3A%2F%2F127.0.0.1%3A9340&code=gwp_local")
        assertNotNull(noName)
        assertEquals("http://127.0.0.1:9340", noName!!.baseUrl)
        assertEquals("gwp_local", noName.code)
        assertNull(noName.hostName)

        assertNull(PairingUriParser.parse(""))
        assertNull(PairingUriParser.parse("https://pair?url=https://a&code=b"))
        assertNull(PairingUriParser.parse("gravitywell://session/abc"))
        assertNull(PairingUriParser.parse("gravitywell://pair?url=https://a"))
        assertNull(PairingUriParser.parse("gravitywell://pair?url=ftp://a&code=gwp_1"))
    }

    @Test
    fun `AppVersionComparator compares semantic versions accurately`() {
        assertTrue(AppVersionComparator.isNewer("v3.2.0", "3.1.1"))
        assertTrue(AppVersionComparator.isNewer("3.1.2", "3.1.1"))
        assertTrue(AppVersionComparator.isNewer("v4.0.0", "3.9.9"))
        assertTrue(AppVersionComparator.isNewer("v3.2.0", "3.2.0-rc1"))

        assertFalse(AppVersionComparator.isNewer("v3.1.1", "3.1.1"))
        assertFalse(AppVersionComparator.isNewer("v3.1.0", "3.1.1"))
        assertFalse(AppVersionComparator.isNewer("v3.2.0-rc1", "3.2.0"))
        assertFalse(AppVersionComparator.isNewer("invalid", "3.1.1"))
    }

    @Test
    fun `AppUpdateVerifier parses sha256sum formats and rejects invalid hashes`() {
        val hashA = "a".repeat(64)
        val hashB = "b".repeat(64)

        assertEquals(hashA, AppUpdateVerifier.parseSha256File("$hashA  gravity-well-v3.2.0.apk", "gravity-well-v3.2.0.apk"))
        assertEquals(hashA, AppUpdateVerifier.parseSha256File("${hashA.uppercase()} *dist/gravity-well-v3.2.0.apk", "gravity-well-v3.2.0.apk"))
        assertEquals(hashA, AppUpdateVerifier.parseSha256File(hashA, "gravity-well-v3.2.0.apk"))

        val multi = """
            $hashA  other-file.apk
            $hashB  gravity-well-v3.2.0.apk
        """.trimIndent()
        assertEquals(hashB, AppUpdateVerifier.parseSha256File(multi, "gravity-well-v3.2.0.apk"))
        assertNull(AppUpdateVerifier.parseSha256File(multi, "missing.apk"))
        assertNull(AppUpdateVerifier.parseSha256File("not-a-hash  gravity-well-v3.2.0.apk", "gravity-well-v3.2.0.apk"))
    }

    @Test
    fun `AppUpdateManager checks release and verifies matching SHA-256 APK`() = runBlocking {
        val fakeApkBytes = "PK\u0003\u0004gravity-well-v3.2.0-fake-apk-payload".toByteArray()
        val expectedSha = sha256Hex(fakeApkBytes)
        val apkUrl = server.url("/downloads/gravity-well-v3.2.0.apk").toString()
        val shaUrl = server.url("/downloads/gravity-well-v3.2.0.apk.sha256").toString()

        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .body(
                    """
                    {
                      "tag_name": "v3.2.0",
                      "name": "Gravity Well v3.2.0",
                      "body": "Adds QR pairing and SHA-256 verified updates.",
                      "html_url": "https://github.com/jcrabapple/gravity-well/releases/tag/v3.2.0",
                      "assets": [
                        {
                          "name": "gravity-well-v3.2.0.apk",
                          "browser_download_url": "$apkUrl",
                          "size": ${fakeApkBytes.size}
                        },
                        {
                          "name": "gravity-well-v3.2.0.apk.sha256",
                          "browser_download_url": "$shaUrl",
                          "size": 90
                        }
                      ]
                    }
                    """.trimIndent(),
                )
                .build(),
        )
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .body("$expectedSha  gravity-well-v3.2.0.apk\n")
                .build(),
        )
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .body(String(fakeApkBytes, Charsets.ISO_8859_1))
                .build(),
        )

        val manager = AppUpdateManager(
            releasesApiUrl = server.url("/repos/jcrabapple/gravity-well/releases/latest").toString(),
            allowCleartextForTest = true,
        )

        val check = manager.checkForUpdate("3.1.1")
        assertTrue(check is AppUpdateCheckResult.UpdateAvailable)
        val update = (check as AppUpdateCheckResult.UpdateAvailable).update
        assertEquals("v3.2.0", update.tagName)
        assertEquals("gravity-well-v3.2.0.apk", update.apkName)

        val cacheDir = tempFolder.newFolder("cache_ok")
        val dl = manager.downloadAndVerifyApk(cacheDir, update)
        assertTrue(dl.isSuccess)
        val apkFile = dl.getOrThrow()
        assertTrue(apkFile.isFile)
        assertEquals(expectedSha, AppUpdateVerifier.sha256Hex(apkFile))
    }

    @Test
    fun `AppUpdateManager deletes APK immediately on SHA-256 mismatch`() = runBlocking {
        val apkUrl = server.url("/downloads/gravity-well-v3.2.0.apk").toString()
        val shaUrl = server.url("/downloads/gravity-well-v3.2.0.apk.sha256").toString()
        val wrongHash = "0".repeat(64)

        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .body("$wrongHash  gravity-well-v3.2.0.apk\n")
                .build(),
        )
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .body("tampered-apk-bytes")
                .build(),
        )

        val manager = AppUpdateManager(
            releasesApiUrl = server.url("/releases/latest").toString(),
            allowCleartextForTest = true,
        )
        val update = AvailableAppUpdate(
            tagName = "v3.2.0",
            versionName = "3.2.0",
            releaseName = "v3.2.0",
            releaseNotes = "",
            htmlUrl = "https://github.com/jcrabapple/gravity-well/releases/tag/v3.2.0",
            apkName = "gravity-well-v3.2.0.apk",
            apkUrl = apkUrl,
            apkSizeBytes = 18L,
            sha256Url = shaUrl,
        )

        val cacheDir = tempFolder.newFolder("cache_bad")
        val dl = manager.downloadAndVerifyApk(cacheDir, update)
        assertTrue(dl.isFailure)
        assertTrue(dl.exceptionOrNull() is SecurityException)
        val updatesDir = File(cacheDir, "updates")
        assertTrue(updatesDir.listFiles().orEmpty().none { it.name.endsWith(".apk") })
    }

    @Test
    fun `AppUpdateManager refuses release missing sha256 asset and reports UpToDate`() = runBlocking {
        val apkUrl = server.url("/downloads/gravity-well-v3.2.0.apk").toString()
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .body(
                    """
                    {
                      "tag_name": "v3.2.0",
                      "assets": [
                        {
                          "name": "gravity-well-v3.2.0.apk",
                          "browser_download_url": "$apkUrl",
                          "size": 100
                        }
                      ]
                    }
                    """.trimIndent(),
                )
                .build(),
        )
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .body("""{"tag_name": "v3.1.1", "assets": []}""")
                .build(),
        )

        val manager = AppUpdateManager(
            releasesApiUrl = server.url("/releases/latest").toString(),
            allowCleartextForTest = true,
        )
        val missingSha = manager.checkForUpdate("3.1.1")
        assertTrue(missingSha is AppUpdateCheckResult.Error)
        assertTrue((missingSha as AppUpdateCheckResult.Error).message.contains(".sha256"))

        val upToDate = manager.checkForUpdate("3.1.1")
        assertTrue(upToDate is AppUpdateCheckResult.UpToDate)
    }

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256")
            .digest(bytes)
            .joinToString("") { "%02x".format(it) }
}
