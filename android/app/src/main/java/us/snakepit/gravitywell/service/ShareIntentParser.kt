package us.snakepit.gravitywell.service

import android.content.Intent
import android.net.Uri
import android.os.Build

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
    @Suppress("DEPRECATION")
    fun extract(intent: Intent?): PendingSharePayload? {
        if (intent == null) return null
        val action = intent.action
        if (action != Intent.ACTION_SEND && action != Intent.ACTION_SEND_MULTIPLE) {
            return null
        }

        val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString().orEmpty().trim()
        val subject = intent.getStringExtra(Intent.EXTRA_SUBJECT)?.trim()?.ifEmpty { null }

        val collectedUris = LinkedHashSet<Uri>()
        if (action == Intent.ACTION_SEND) {
            val streamUri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            } else {
                intent.getParcelableExtra(Intent.EXTRA_STREAM) as? Uri
            }
            if (streamUri != null) collectedUris += streamUri
        } else if (action == Intent.ACTION_SEND_MULTIPLE) {
            val streamUris = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
            } else {
                intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)
            }
            streamUris?.forEach { if (it != null) collectedUris += it }
        }

        val clip = intent.clipData
        if (clip != null) {
            for (i in 0 until clip.itemCount) {
                val itemUri = clip.getItemAt(i)?.uri
                if (itemUri != null) collectedUris += itemUri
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
