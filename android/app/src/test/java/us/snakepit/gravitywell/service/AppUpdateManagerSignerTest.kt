package us.snakepit.gravitywell.service

import android.app.Application
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.content.pm.SigningInfo
import android.os.Build
import androidx.test.core.app.ApplicationProvider
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(
    sdk = [26, 28, 33],
    shadows = [Api33PackageParserShadow::class],
)
class AppUpdateManagerSignerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var context: Application
    private lateinit var apkFile: File
    private val updater = AppUpdateManager()

    private val sigA = Signature("0102030405060708090a0b0c0d0e0f10")
    private val sigB = Signature("ffeeddccbbaa99887766554433221100")
    private val sigC = Signature("11223344556677889900aabbccddeeff")

    @Before
    fun setUp() {
        Api33PackageParserShadow.reset()
        context = ApplicationProvider.getApplicationContext()
        apkFile = tempFolder.newFile("gravity-well-update.apk").apply {
            writeBytes("PK\u0003\u0004fake-apk".toByteArray())
        }
        Api33PackageParserShadow.interceptedArchivePath = apkFile.absolutePath
        shadowOf(context.packageManager).setCanRequestPackageInstalls(false)
    }

    @After
    fun tearDown() {
        Api33PackageParserShadow.reset()
    }

    @Test
    fun `matching signers allow installer handoff`() {
        installCurrentPackageWithSignatures(listOf(sigA))
        registerArchiveWithSignatures(listOf(sigA))

        val result = updater.launchApkInstaller(context, apkFile)

        assertEquals(AppUpdateInstallResult.NeedsUnknownSourcesPermission, result)
        assertApi33FlagsIfApplicable()
    }

    @Test
    fun `matching signer among multiple signers allows installer handoff`() {
        installCurrentPackageWithSignatures(listOf(sigA, sigB))
        registerArchiveWithSignatures(listOf(sigB, sigC))

        val result = updater.launchApkInstaller(context, apkFile)

        assertEquals(AppUpdateInstallResult.NeedsUnknownSourcesPermission, result)
        assertApi33FlagsIfApplicable()
    }

    @Test
    fun `mismatched signers return signing certificate error`() {
        installCurrentPackageWithSignatures(listOf(sigA))
        registerArchiveWithSignatures(listOf(sigB))

        val result = updater.launchApkInstaller(context, apkFile)

        assertEquals(
            AppUpdateInstallResult.Error(
                "APK signing certificate does not match the currently installed app. Uninstall the existing build first only if you intentionally switched signing keys.",
            ),
            result,
        )
        assertApi33FlagsIfApplicable()
    }

    @Test
    fun `unparseable APK archive returns package parser error`() {
        installCurrentPackageWithSignatures(listOf(sigA))
        registerUnparseableArchive()

        val result = updater.launchApkInstaller(context, apkFile)

        assertEquals(
            AppUpdateInstallResult.Error(
                "Downloaded APK could not be parsed by Android PackageManager.",
            ),
            result,
        )
        assertApi33FlagsIfApplicable()
    }

    @Test
    fun `empty installed signatures do not block installation`() {
        installCurrentPackageWithSignatures(emptyList())
        registerArchiveWithSignatures(listOf(sigA))

        val result = updater.launchApkInstaller(context, apkFile)

        assertEquals(AppUpdateInstallResult.NeedsUnknownSourcesPermission, result)
        assertApi33FlagsIfApplicable()
    }

    @Test
    fun `empty archive signatures do not block installation`() {
        installCurrentPackageWithSignatures(listOf(sigA))
        registerArchiveWithSignatures(emptyList())

        val result = updater.launchApkInstaller(context, apkFile)

        assertEquals(AppUpdateInstallResult.NeedsUnknownSourcesPermission, result)
        assertApi33FlagsIfApplicable()
    }

    private fun assertApi33FlagsIfApplicable() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val recordedFlags = Api33PackageParserShadow.lastFlags ?: 0
            assertTrue(
                "Expected GET_SIGNING_CERTIFICATES flag on API 33+",
                (recordedFlags and PackageManager.GET_SIGNING_CERTIFICATES) != 0,
            )
        }
    }

    private fun installCurrentPackageWithSignatures(signatures: List<Signature>) {
        val pkgInfo = packageInfoWithSignatures(context.packageName, signatures)
        shadowOf(context.packageManager).installPackage(pkgInfo)
    }

    private fun registerArchiveWithSignatures(signatures: List<Signature>) {
        val archiveInfo = packageInfoWithSignatures(context.packageName, signatures)
        shadowOf(context.packageManager).setPackageArchiveInfo(apkFile.absolutePath, archiveInfo)
        Api33PackageParserShadow.archives[apkFile.absolutePath] = archiveInfo
    }

    private fun registerUnparseableArchive() {
        shadowOf(context.packageManager).setPackageArchiveInfo(apkFile.absolutePath, null)
        Api33PackageParserShadow.archives.remove(apkFile.absolutePath)
    }

    @Suppress("DEPRECATION")
    private fun packageInfoWithSignatures(packageName: String, signatures: List<Signature>): PackageInfo {
        val pkgInfo = PackageInfo().apply {
            this.packageName = packageName
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val signingInfo = SigningInfo()
            shadowOf(signingInfo).setSignatures(signatures.toTypedArray())
            pkgInfo.signingInfo = signingInfo
        } else {
            pkgInfo.signatures = signatures.toTypedArray()
        }
        return pkgInfo
    }
}
