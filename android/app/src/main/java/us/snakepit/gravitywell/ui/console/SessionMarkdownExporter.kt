package us.snakepit.gravitywell.ui.console

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File
import java.time.Instant

/**
 * Serializes a [ReducedSessionState] into clean GitHub-Flavored Markdown and exports it
 * through Android's native Share Sheet using a scoped [FileProvider] cache path.
 */
object SessionMarkdownExporter {

    fun buildExportFilename(title: String, sessionId: String): String {
        val slug = title
            .lowercase()
            .replace(Regex("[^a-z0-9]+"), "-")
            .trim('-')
            .take(48)
            .ifBlank { "gravity-well-chat" }
        val shortId = sessionId.take(8).ifBlank { "session" }
        return "$slug-$shortId.md"
    }

    fun export(
        session: ReducedSessionState,
        exportedAtIso: String = Instant.now().toString(),
    ): String {
        val sb = StringBuilder()
        val title = session.title.trim().ifBlank { "Untitled Session" }
        sb.appendLine("# $title")
        sb.appendLine()
        sb.appendLine("- **Session ID:** `${session.sessionId}`")
        if (session.cwd.isNotBlank()) {
            sb.appendLine("- **Workspace:** `${session.cwd}`")
        }
        if (session.modelId.isNotBlank()) {
            sb.appendLine("- **Model:** `${session.modelId}`")
        }
        sb.appendLine("- **Exported:** $exportedAtIso")
        sb.appendLine()
        sb.appendLine("---")
        sb.appendLine()

        for (item in session.ledger) {
            when (item) {
                is LedgerItem.UserTurn -> {
                    sb.appendLine("## You")
                    sb.appendLine()
                    if (item.attachmentLabels.isNotEmpty()) {
                        val labels = item.attachmentLabels.joinToString(", ") { "`$it`" }
                        sb.appendLine("_Attachments: ${labels}_")
                        sb.appendLine()
                    }
                    if (item.text.isNotBlank()) {
                        sb.appendLine(item.text.trim())
                        sb.appendLine()
                    }
                }

                is LedgerItem.AgentProse -> {
                    if (item.text.isNotBlank()) {
                        sb.appendLine("## Antigravity")
                        sb.appendLine()
                        sb.appendLine(item.text.trim())
                        sb.appendLine()
                    }
                }

                is LedgerItem.ThoughtBlock -> {
                    if (item.text.isNotBlank()) {
                        sb.appendLine("<details>")
                        sb.appendLine("<summary>Thinking</summary>")
                        sb.appendLine()
                        sb.appendLine(item.text.trim())
                        sb.appendLine()
                        sb.appendLine("</details>")
                        sb.appendLine()
                    }
                }

                is LedgerItem.ToolCallBlock -> {
                    val label = item.title.ifBlank { item.normalizedKindBadge }
                    val statusSuffix = if (item.status.isNotBlank()) " (${item.status})" else ""
                    sb.appendLine("<details>")
                    sb.appendLine("<summary>Tool: $label$statusSuffix</summary>")
                    sb.appendLine()
                    if (item.rawInputSummary.isNotBlank()) {
                        sb.appendLine("```text")
                        sb.appendLine(item.rawInputSummary.trim())
                        sb.appendLine("```")
                        sb.appendLine()
                    }
                    if (item.rawOutputSummary.isNotBlank()) {
                        sb.appendLine("```text")
                        sb.appendLine(item.rawOutputSummary.trim())
                        sb.appendLine("```")
                        sb.appendLine()
                    }
                    sb.appendLine("</details>")
                    sb.appendLine()
                }

                is LedgerItem.SystemNotice -> {
                    if (item.message.isNotBlank()) {
                        val prefix = if (item.label.isNotBlank()) "**[${item.label}]** " else ""
                        sb.appendLine("> $prefix${item.message.trim()}")
                        sb.appendLine()
                    }
                }
            }
        }
        return sb.toString().trimEnd() + "\n"
    }

    fun shareExport(context: Context, session: ReducedSessionState): Boolean {
        return runCatching {
            val exportsDir = File(context.cacheDir, "exports").apply { mkdirs() }
            val filename = buildExportFilename(session.title, session.sessionId)
            val targetFile = File(exportsDir, filename)
            targetFile.writeText(export(session), Charsets.UTF_8)

            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                targetFile,
            )
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/markdown"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, session.title.ifBlank { "Gravity Well Chat" })
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(shareIntent, "Export chat as Markdown").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
            true
        }.getOrDefault(false)
    }
}
