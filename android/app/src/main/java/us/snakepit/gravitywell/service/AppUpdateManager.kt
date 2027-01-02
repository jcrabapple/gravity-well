package us.snakepit.gravitywell.service

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request

@Serializable
data class GitHubReleaseAssetDto(
    val name: String = "",
    @SerialName("browser_download_url") val browserDownloadUrl: String = "",
    val size: Long = 0L,
)

@Serializable
data class GitHubReleaseDto(
    @SerialName("tag_name") val tagName: String = "",
    val name: String = "",
    val body: String = "",
    @SerialName("html_url") val htmlUrl: String = "",
    val prerelease: Boolean = false,
    val draft: Boolean = false,
    val assets: List<GitHubReleaseAssetDto> = emptyList(),
)

data class AvailableAppUpdate(
    val tagName: String,
    val versionName: String,
    val releaseName: String,
    val releaseNotes: String,
    val htmlUrl: String,
    val apkName: String,
    val apkUrl: String,
    val apkSizeBytes: Long,
    val sha256Url: String,
)

sealed interface AppUpdateCheckResult {
    data class UpdateAvailable(val update: AvailableAppUpdate) : AppUpdateCheckResult
    data class UpToDate(val latestVersion: String) : AppUpdateCheckResult
    data class Error(val message: String) : AppUpdateCheckResult
}

sealed interface AppUpdateInstallResult {
    data object LaunchedInstaller : AppUpdateInstallResult
    data object NeedsUnknownSourcesPermission : AppUpdateInstallResult
    data class Error(val message: String) : AppUpdateInstallResult
}

object AppVersionComparator {

    internal data class ParsedVersion(
        val parts: List<Int>,
        val prerelease: String?,
    )

    internal fun parse(raw: String): ParsedVersion? {
        val cleaned = raw.trim().removePrefix("v").removePrefix("V")
        if (cleaned.isEmpty()) return null
        val noBuild = cleaned.substringBefore('+')
        val dashIdx = noBuild.indexOf('-')
        val coreStr = if (dashIdx >= 0) noBuild.substring(0, dashIdx) else noBuild
        val prerelease = if (dashIdx >= 0) noBuild.substring(dashIdx + 1).ifBlank { null } else null
        val parts = coreStr.split('.').map { it.toIntOrNull() ?: return null }
        if (parts.isEmpty()) return null
        return ParsedVersion(parts = parts, prerelease = prerelease)
    }

    /**
     * Returns true when [remoteTag] represents a strictly newer semantic version than [currentVersion].
     */
    fun isNewer(remoteTag: String, currentVersion: String): Boolean {
        val remote = parse(remoteTag) ?: return false
        val current = parse(currentVersion) ?: return false
        val maxLen = maxOf(remote.parts.size, current.parts.size)
        for (i in 0 until maxLen) {
            val r = remote.parts.getOrElse(i) { 0 }
            val c = current.parts.getOrElse(i) { 0 }
            if (r != c) return r > c
        }
        // Same numeric tuple: stable > prerelease; otherwise compare prerelease lexicographically.
        return when {
            remote.prerelease == null && current.prerelease != null -> true
            remote.prerelease != null && current.prerelease == null -> false
            remote.prerelease != null && current.prerelease != null -> remote.prerelease > current.prerelease
            else -> false
        }
    }
}

object AppUpdateVerifier {

    private val sha256Regex = Regex("^[0-9a-fA-F]{64}$")

    /**
     * Parses a standard `sha256sum` file (e.g. `<64-hex>  gravity-well-v3.2.0.apk`) or bare 64-hex digest.
     * When multiple lines are present and [expectedFilename] is provided, selects the line matching the basename.
     */
    fun parseSha256File(raw: String, expectedFilename: String? = null): String? {
        val lines = raw.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .toList()
        if (lines.isEmpty()) return null

        val targetBase = expectedFilename?.substringAfterLast('/')?.trim()?.lowercase()
        var fallbackHash: String? = null

        for (line in lines) {
            val parts = line.split(Regex("\\s+"), limit = 2)
            val candidateHash = parts[0].trim()
            if (!sha256Regex.matches(candidateHash)) continue
            val normalizedHash = candidateHash.lowercase()
            if (parts.size == 1) {
                if (fallbackHash == null) fallbackHash = normalizedHash
                continue
            }
            val listedName = parts[1].trim().removePrefix("*").substringAfterLast('/').lowercase()
            if (targetBase != null && listedName == targetBase) {
                return normalizedHash
            }
            if (fallbackHash == null) {
                fallbackHash = normalizedHash
            }
        }
        return if (targetBase != null && lines.size > 1) null else fallbackHash
    }

    fun sha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(64 * 1024)
        FileInputStream(file).use { input ->
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                digest.update(buf, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun constantTimeHashEquals(expectedHex: String, actualHex: String): Boolean {
        val a = expectedHex.trim().lowercase().toByteArray(Charsets.US_ASCII)
        val b = actualHex.trim().lowercase().toByteArray(Charsets.US_ASCII)
        return a.size == 64 && MessageDigest.isEqual(a, b)
    }
}

/**
 * In-app sideload updater that queries GitHub Releases for `jcrabapple/gravity-well`,
 * downloads the APK + matching `.sha256` asset, verifies SHA-256 before installation,
 * and hands off to Android's package installer via [FileProvider].
 */
class AppUpdateManager(
    private val httpClient: OkHttpClient = defaultHttpClient(),
    private val json: Json = defaultJson,
    private val releasesApiUrl: String = GITHUB_RELEASES_API_URL,
    private val allowCleartextForTest: Boolean = false,
) {

    suspend fun checkForUpdate(currentVersion: String): AppUpdateCheckResult = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder()
                .url(releasesApiUrl)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "GravityWell-Android/$currentVersion")
                .get()
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@withContext AppUpdateCheckResult.Error(
                        "GitHub Releases check failed (HTTP ${resp.code}).",
                    )
                }
                val body = resp.body.string()
                val release = json.decodeFromString<GitHubReleaseDto>(body)
                if (release.draft || release.tagName.isBlank()) {
                    return@withContext AppUpdateCheckResult.Error("No published release metadata found.")
                }
                val cleanRemoteVersion = release.tagName.trim().removePrefix("v").removePrefix("V")
                if (!AppVersionComparator.isNewer(release.tagName, currentVersion)) {
                    return@withContext AppUpdateCheckResult.UpToDate(latestVersion = cleanRemoteVersion)
                }
                val apkAsset = release.assets.firstOrNull {
                    it.name.endsWith(".apk", ignoreCase = true) &&
                        it.name.contains("gravity-well", ignoreCase = true)
                } ?: release.assets.firstOrNull { it.name.endsWith(".apk", ignoreCase = true) }
                    ?: return@withContext AppUpdateCheckResult.Error(
                        "Release ${release.tagName} does not contain an APK asset yet.",
                    )

                val shaAsset = release.assets.firstOrNull {
                    it.name.equals("${apkAsset.name}.sha256", ignoreCase = true)
                } ?: release.assets.firstOrNull {
                    it.name.endsWith(".sha256", ignoreCase = true)
                } ?: return@withContext AppUpdateCheckResult.Error(
                    "Release ${release.tagName} is missing its .sha256 checksum asset; refusing unverified install.",
                )

                if (!isAllowedDownloadUrl(apkAsset.browserDownloadUrl) ||
                    !isAllowedDownloadUrl(shaAsset.browserDownloadUrl)
                ) {
                    return@withContext AppUpdateCheckResult.Error(
                        "Release asset URLs must use HTTPS.",
                    )
                }

                AppUpdateCheckResult.UpdateAvailable(
                    AvailableAppUpdate(
                        tagName = release.tagName.trim(),
                        versionName = cleanRemoteVersion,
                        releaseName = release.name.ifBlank { release.tagName.trim() },
                        releaseNotes = release.body.trim(),
                        htmlUrl = release.htmlUrl.ifBlank { GITHUB_RELEASES_PAGE_URL },
                        apkName = apkAsset.name,
                        apkUrl = apkAsset.browserDownloadUrl,
                        apkSizeBytes = apkAsset.size,
                        sha256Url = shaAsset.browserDownloadUrl,
                    ),
                )
            }
        } catch (t: Throwable) {
            AppUpdateCheckResult.Error(t.message?.ifBlank { null } ?: "Unable to check for updates.")
        }
    }

    /**
     * Downloads the `.sha256` manifest and `.apk` into `<cacheDir>/updates/`, verifies the SHA-256 digest,
     * and deletes the APK immediately if verification fails.
     */
    suspend fun downloadAndVerifyApk(
        cacheDir: File,
        update: AvailableAppUpdate,
        onProgress: (Float?) -> Unit = {},
    ): Result<File> = withContext(Dispatchers.IO) {
        if (!isAllowedDownloadUrl(update.apkUrl) || !isAllowedDownloadUrl(update.sha256Url)) {
            return@withContext Result.failure(IllegalArgumentException("Update URLs must use HTTPS."))
        }
        val updatesDir = File(cacheDir, "updates").apply { mkdirs() }
        // Clean stale APKs from previous update attempts.
        updatesDir.listFiles()?.forEach { existing ->
            if (existing.isFile && existing.name.endsWith(".apk", ignoreCase = true)) {
                runCatching { existing.delete() }
            }
        }

        val expectedHash = try {
            val shaReq = Request.Builder()
                .url(update.sha256Url)
                .header("User-Agent", "GravityWell-Android")
                .get()
                .build()
            httpClient.newCall(shaReq).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@withContext Result.failure(
                        IllegalStateException("Failed to download SHA-256 checksum (HTTP ${resp.code})."),
                    )
                }
                val rawSha = resp.body.string()
                AppUpdateVerifier.parseSha256File(rawSha, expectedFilename = update.apkName)
                    ?: return@withContext Result.failure(
                        IllegalStateException("Invalid or empty .sha256 checksum file for ${update.apkName}."),
                    )
            }
        } catch (t: Throwable) {
            return@withContext Result.failure(t)
        }

        val safeName = update.apkName
            .substringAfterLast('/')
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
            .ifBlank { "gravity-well-update.apk" }
        val targetFile = File(updatesDir, safeName)

        try {
            val apkReq = Request.Builder()
                .url(update.apkUrl)
                .header("User-Agent", "GravityWell-Android")
                .get()
                .build()
            httpClient.newCall(apkReq).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@withContext Result.failure(
                        IllegalStateException("APK download failed (HTTP ${resp.code})."),
                    )
                }
                val body = resp.body
                val totalBytes = body.contentLength().takeIf { it > 0L } ?: update.apkSizeBytes
                val maxAllowedBytes = if (update.apkSizeBytes > 0L) {
                    minOf(MAX_APK_BYTES, update.apkSizeBytes + 5L * 1024L * 1024L)
                } else {
                    MAX_APK_BYTES
                }
                if (totalBytes > maxAllowedBytes) {
                    return@withContext Result.failure(
                        IllegalStateException("APK exceeds maximum allowed download size."),
                    )
                }
                var downloaded = 0L
                val buf = ByteArray(64 * 1024)
                body.byteStream().use { input ->
                    FileOutputStream(targetFile).use { output ->
                        while (true) {
                            val read = input.read(buf)
                            if (read <= 0) break
                            downloaded += read
                            if (downloaded > maxAllowedBytes) {
                                throw IllegalStateException("APK download exceeded maximum allowed size.")
                            }
                            output.write(buf, 0, read)
                            if (totalBytes > 0L) {
                                onProgress((downloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f))
                            } else {
                                onProgress(null)
                            }
                        }
                        output.flush()
                    }
                }
            }

            val actualHash = AppUpdateVerifier.sha256Hex(targetFile)
            if (!AppUpdateVerifier.constantTimeHashEquals(expectedHash, actualHash)) {
                runCatching { targetFile.delete() }
                return@withContext Result.failure(
                    SecurityException(
                        "SHA-256 verification failed! Expected ${expectedHash.take(12)}…, got ${actualHash.take(12)}…. Deleted unverified APK.",
                    ),
                )
            }
            Result.success(targetFile)
        } catch (t: Throwable) {
            runCatching { targetFile.delete() }
            Result.failure(t)
        }
    }

    fun launchApkInstaller(context: Context, apkFile: File): AppUpdateInstallResult {
        if (!apkFile.isFile) {
            return AppUpdateInstallResult.Error("Verified APK file is no longer available.")
        }
        val signerMismatch = verifyApkSignerMatchesInstalled(context, apkFile)
        if (signerMismatch != null) {
            return AppUpdateInstallResult.Error(signerMismatch)
        }
        return try {
            if (!context.packageManager.canRequestPackageInstalls()) {
                val settingsIntent = Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${context.packageName}"),
                ).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(settingsIntent)
                return AppUpdateInstallResult.NeedsUnknownSourcesPermission
            }
            val apkUri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile,
            )
            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(apkUri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(installIntent)
            AppUpdateInstallResult.LaunchedInstaller
        } catch (t: Throwable) {
            AppUpdateInstallResult.Error(t.message?.ifBlank { null } ?: "Failed to launch Android installer.")
        }
    }

    private fun verifyApkSignerMatchesInstalled(context: Context, apkFile: File): String? {
        return runCatching {
            val pm = context.packageManager
            val installedDigests = signaturesToSha256Digests(
                PackageInfoCompat.getSignatures(pm, context.packageName),
            )
            val archiveInfo = getArchivePackageInfo(pm, apkFile.absolutePath)
                ?: return@runCatching "Downloaded APK could not be parsed by Android PackageManager."

            val archiveDigests = extractSignerSha256Digests(archiveInfo)
            if (installedDigests.isNotEmpty() && archiveDigests.isNotEmpty() &&
                installedDigests.intersect(archiveDigests).isEmpty()
            ) {
                "APK signing certificate does not match the currently installed app. Uninstall the existing build first only if you intentionally switched signing keys."
            } else {
                null
            }
        }.getOrNull()
    }

    private fun getArchivePackageInfo(pm: PackageManager, archivePath: String): PackageInfo? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageArchiveInfo(
                archivePath,
                PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong()),
            )
        } else {
            getArchivePackageInfoLegacy(pm, archivePath)
        }

    @Suppress("DEPRECATION")
    private fun getArchivePackageInfoLegacy(pm: PackageManager, archivePath: String): PackageInfo? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            pm.getPackageArchiveInfo(archivePath, PackageManager.GET_SIGNING_CERTIFICATES)
        } else {
            pm.getPackageArchiveInfo(archivePath, PackageManager.GET_SIGNATURES)
        }

    private fun extractSignerSha256Digests(pkgInfo: PackageInfo): Set<String> {
        val sigs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val signingInfo = pkgInfo.signingInfo
            if (signingInfo != null) {
                if (signingInfo.hasMultipleSigners()) signingInfo.apkContentsSigners else signingInfo.signingCertificateHistory
            } else {
                null
            }
        } else {
            legacyPackageSignatures(pkgInfo)
        } ?: return emptySet()

        return signaturesToSha256Digests(sigs.asList())
    }

    @Suppress("DEPRECATION")
    private fun legacyPackageSignatures(pkgInfo: PackageInfo): Array<Signature>? = pkgInfo.signatures

    private fun signaturesToSha256Digests(signatures: List<Signature>): Set<String> =
        signatures.map { sig ->
            MessageDigest.getInstance("SHA-256")
                .digest(sig.toByteArray())
                .joinToString("") { "%02x".format(it) }
        }.toSet()

    private fun isAllowedDownloadUrl(url: String): Boolean {
        val lower = url.trim().lowercase()
        return lower.startsWith("https://") || (allowCleartextForTest && lower.startsWith("http://"))
    }

    companion object {
        const val GITHUB_RELEASES_API_URL =
            "https://api.github.com/repos/jcrabapple/gravity-well/releases/latest"
        const val GITHUB_RELEASES_PAGE_URL =
            "https://github.com/jcrabapple/gravity-well/releases"
        private const val MAX_APK_BYTES = 150L * 1024L * 1024L

        private val defaultJson = Json {
            ignoreUnknownKeys = true
            coerceInputValues = true
        }

        private fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(false)
            .build()

        fun formatMegabytes(bytes: Long): String {
            if (bytes <= 0L) return ""
            val mb = bytes.toDouble() / (1024.0 * 1024.0)
            return String.format(java.util.Locale.US, "%.1f MB", mb)
        }
    }
}
