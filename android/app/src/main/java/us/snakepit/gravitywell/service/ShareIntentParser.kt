package us.snakepit.gravitywell.service

import android.content.Intent
import android.net.Uri
import android.os.Build
import java.util.Locale
import us.snakepit.gravitywell.BuildConfig

/**
 * Normalized payload extracted from an incoming Android `ACTION_SEND` or `ACTION_SEND_MULTIPLE`
 * share intent.
 */
data class PendingSharePayload(
    val text: String = "",
    val subject: String? = null,
    val uris: List<Uri> = emptyList(),
) {
    val hasContent: Boolean
        get() = text.isNotBlank() || !subject.isNullOrBlank() || uris.isNotEmpty()

    fun formattedDraftText(): String {
        val cleanSubj = subject?.trim().orEmpty()
        val cleanText = text.trim()
        return when {
            cleanSubj.isNotEmpty() && cleanText.isNotEmpty() && !cleanText.contains(cleanSubj) ->
                "$cleanSubj\n\n$cleanText"
            cleanText.isNotEmpty() -> cleanText
            cleanSubj.isNotEmpty() -> cleanSubj
            else -> ""
        }
    }
}

object ShareIntentParser {

    private val DEFAULT_OWN_AUTHORITIES: Set<String> = setOf(
        "us.snakepit.gravitywell.fileprovider",
        "us.snakepit.gravitywell.debug.fileprovider",
        normalizeAuthority("${BuildConfig.APPLICATION_ID}.fileprovider"),
    )

    private fun normalizeAuthority(authority: String?): String =
        authority
            ?.substringAfterLast('@')
            ?.trim()
            ?.lowercase(Locale.ROOT)
            .orEmpty()

    /**
     * Only accept `content://` URIs from external providers, rejecting `file://` URIs
     * (which could point at app-private files), URIs carrying userInfo or port components,
     * and Gravity Well's own FileProvider authority.
     */
    fun isAllowedSharedUri(
        uri: Uri,
        ownAuthority: String? = null,
    ): Boolean {
        if (!uri.scheme.equals("content", ignoreCase = true)) return false
        if (uri.userInfo != null || uri.encodedUserInfo != null) return false
        if (uri.port != -1) return false

        val encodedAuthority = uri.encodedAuthority
        if (encodedAuthority.isNullOrBlank()) return false
        if (
            encodedAuthority.contains('@') ||
            encodedAuthority.contains(':') ||
            encodedAuthority.contains("%40", ignoreCase = true) ||
            encodedAuthority.contains("%3a", ignoreCase = true) ||
            encodedAuthority.any { it.isWhitespace() }
        ) {
            return false
        }

        val rawAuthority = uri.authority
        if (rawAuthority.isNullOrBlank()) return false
        if (
            rawAuthority.contains('@') ||
            rawAuthority.contains(':') ||
            rawAuthority.any { it.isWhitespace() }
        ) {
            return false
        }

        val authority = normalizeAuthority(rawAuthority)
        if (authority.isEmpty()) return false
        if (authority in DEFAULT_OWN_AUTHORITIES) return false
        val customOwn = normalizeAuthority(ownAuthority)
        if (customOwn.isNotEmpty() && authority == customOwn) return false
        return true
    }

    @Suppress("DEPRECATION")
    fun extract(
        intent: Intent?,
        ownAuthority: String? = null,
    ): PendingSharePayload? {
        if (intent == null) return null
        val action = intent.action
        if (action != Intent.ACTION_SEND && action != Intent.ACTION_SEND_MULTIPLE) {
            return null
        }

        val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString().orEmpty().trim()
        val subject = intent.getStringExtra(Intent.EXTRA_SUBJECT)?.trim()?.ifEmpty { null }

        val collectedUris = LinkedHashSet<Uri>()
        fun addIfAllowed(uri: Uri?) {
            if (uri != null && isAllowedSharedUri(uri, ownAuthority = ownAuthority)) {
                collectedUris += uri
            }
        }
        if (action == Intent.ACTION_SEND) {
            val streamUri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            } else {
                intent.getParcelableExtra(Intent.EXTRA_STREAM) as? Uri
            }
            addIfAllowed(streamUri)
        } else if (action == Intent.ACTION_SEND_MULTIPLE) {
            val streamUris = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
            } else {
                intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)
            }
            streamUris?.forEach { addIfAllowed(it) }
        }

        val clip = intent.clipData
        if (clip != null) {
            for (i in 0 until clip.itemCount) {
                addIfAllowed(clip.getItemAt(i)?.uri)
            }
        }

        val payload = PendingSharePayload(
            text = text,
            subject = subject,
            uris = collectedUris.toList(),
        )
        return payload.takeIf { it.hasContent }
    }
}
