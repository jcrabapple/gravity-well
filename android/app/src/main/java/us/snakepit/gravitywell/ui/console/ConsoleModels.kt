package us.snakepit.gravitywell.ui.console

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import us.snakepit.gravitywell.net.AvailableCommandDto
import us.snakepit.gravitywell.net.AvailableModelDto
import us.snakepit.gravitywell.net.ConfigOptionDto
import us.snakepit.gravitywell.net.PendingPermissionDto
import us.snakepit.gravitywell.net.PendingQuestionDto
import us.snakepit.gravitywell.net.QueueItemDto
import us.snakepit.gravitywell.net.UsageDto

@Immutable
data class AutoReviewInfo(
    val badge: String,
    val detail: String?,
    val escalated: Boolean,
)

fun parseAutoReview(obj: JsonObject?): AutoReviewInfo? {
    if (obj == null || obj.isEmpty()) return null
    val decisionRaw = (obj["decision"] as? JsonPrimitive)?.contentOrNull?.trim()?.lowercase().orEmpty()
    val escalated = decisionRaw == "escalated" || decisionRaw == "ask" || decisionRaw == "review"
    val approved = decisionRaw == "approved" ||
        decisionRaw == "auto_approved" ||
        decisionRaw == "allowed" ||
        decisionRaw == "allow"
    val mode = (obj["mode"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()

    val triggerElem = obj["trigger"]
    val triggerText = (obj["reason"] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
        ?: when (triggerElem) {
            is JsonPrimitive -> triggerElem.contentOrNull?.trim()?.replace('_', ' ').orEmpty()
            is JsonObject -> {
                (triggerElem["reason"] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
                    ?: (triggerElem["detail"] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
                    ?: (triggerElem["rule"] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
                    ?: (triggerElem["type"] as? JsonPrimitive)?.contentOrNull?.trim()?.replace('_', ' ').orEmpty()
            }
            else -> ""
        }

    val badge = when {
        escalated -> "Escalated"
        approved -> "Auto-approved"
        decisionRaw.isNotEmpty() -> decisionRaw.replace('_', ' ')
        else -> "Auto Review"
    }

    val parts = buildList {
        if (mode.isNotEmpty()) add("$mode mode")
        if (triggerText.isNotEmpty()) add(triggerText)
    }

    return AutoReviewInfo(
        badge = badge,
        detail = parts.takeIf { it.isNotEmpty() }?.joinToString(" · "),
        escalated = escalated,
    )
}

enum class ConsoleStreamIndicator {
    LIVE,
    REPLAYING,
    RECONNECTING,
    RESYNCED,
    OFFLINE,
    AUTH_REQUIRED,
}

enum class DiffDisplayMode {
    UNIFIED,
    WORD,
}

sealed interface LedgerItem {
    val id: String
    val seq: Long
    val ts: String

    @Immutable
    data class UserTurn(
        override val id: String,
        override val seq: Long,
        override val ts: String,
        val text: String,
        val attachmentLabels: List<String> = emptyList(),
    ) : LedgerItem

    @Immutable
    data class ThoughtBlock(
        override val id: String,
        override val seq: Long,
        override val ts: String,
        val text: String,
        val isStreaming: Boolean,
    ) : LedgerItem {
        val lineCount: Int
            get() = if (text.isEmpty()) 0 else text.count { it == '\n' } + 1
    }

    @Immutable
    data class AgentProse(
        override val id: String,
        override val seq: Long,
        override val ts: String,
        val text: String,
        val isStreaming: Boolean,
    ) : LedgerItem

    @Immutable
    data class ToolCallBlock(
        override val id: String,
        override val seq: Long,
        override val ts: String,
        val toolCallId: String,
        val title: String,
        val kind: String,
        val status: String,
        val rawInputSummary: String,
        val rawOutputSummary: String,
        val parsedDiff: ParsedDiff? = null,
        val isSubagentWorker: Boolean = false,
        val workerLabel: String? = null,
        val autoReview: AutoReviewInfo? = null,
    ) : LedgerItem {
        val normalizedKindBadge: String
            get() = when (kind.lowercase().trim()) {
                "execute", "bash", "shell", "command", "terminal", "run" -> "EXECUTE"
                "edit", "write", "patch", "modify", "replace" -> "EDIT"
                "read", "view", "cat" -> "READ"
                "search", "grep", "find", "glob" -> "SEARCH"
                else -> kind.uppercase().take(10).ifBlank { "TOOL" }
            }
    }

    @Immutable
    data class SystemNotice(
        override val id: String,
        override val seq: Long,
        override val ts: String,
        val label: String,
        val message: String,
        val isError: Boolean = false,
    ) : LedgerItem
}

@Immutable
data class PlanStepItem(
    val title: String,
    val status: String, // pending | in_progress | done | skipped | failed
)

@Immutable
data class SideQuestionRecord(
    val id: String,
    val question: String,
    val answer: String,
    val ts: String,
    val isPending: Boolean = false,
    val isError: Boolean = false,
)

enum class AtMentionKind {
    FILE,
    AGENT,
    CHAT,
}

@Immutable
data class AtMentionCandidate(
    val kind: AtMentionKind,
    val insertValue: String,
    val title: String,
    val subtitle: String = "",
)

@Immutable
data class SwarmWorkerBadge(
    val toolCallId: String,
    val label: String,
    val status: String,
    val ledgerItemId: String,
) {
    val isActive: Boolean
        get() = status == "pending" || status == "in_progress" || status == "running"
}

enum class AttachmentUploadState {
    UPLOADING,
    READY,
    FAILED,
}

@Serializable
@Immutable
data class DraftAttachmentRecord(
    val localId: String,
    val attachmentId: String? = null,
    val filename: String,
    val mimeType: String,
    val sizeBytes: Long,
    val state: AttachmentUploadState = AttachmentUploadState.READY,
    val errorStatus: Int? = null,
    val errorCode: String? = null,
    val errorMessage: String? = null,
)

@Immutable
sealed interface QuestionFieldSpec {
    val key: String
    val title: String
    val description: String?
    val required: Boolean

    data class EnumSelect(
        override val key: String,
        override val title: String,
        override val description: String?,
        override val required: Boolean,
        val options: List<Pair<String, String>>, // (rawConstOrEnumValue, displayLabel)
    ) : QuestionFieldSpec

    data class MultiEnumSelect(
        override val key: String,
        override val title: String,
        override val description: String?,
        override val required: Boolean,
        val options: List<Pair<String, String>>, // (rawConstOrEnumValue, displayLabel)
        val minItems: Int? = null,
        val maxItems: Int? = null,
    ) : QuestionFieldSpec

    data class TextField(
        override val key: String,
        override val title: String,
        override val description: String?,
        override val required: Boolean,
        val numericOnly: Boolean = false,
        val integerOnly: Boolean = false,
    ) : QuestionFieldSpec

    data class BooleanField(
        override val key: String,
        override val title: String,
        override val description: String?,
        override val required: Boolean,
        val defaultValue: Boolean = false,
    ) : QuestionFieldSpec
}

object QuestionSchemaParser {
    private fun parseTitledOptions(entries: JsonArray?): List<Pair<String, String>> {
        if (entries == null || entries.isEmpty()) return emptyList()
        return entries.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val rawVal = (obj["const"] as? JsonPrimitive)?.contentOrNull
                ?: ((obj["enum"] as? JsonArray)?.singleOrNull() as? JsonPrimitive)?.contentOrNull
                ?: return@mapNotNull null
            val label = (obj["title"] as? JsonPrimitive)?.contentOrNull?.ifBlank { null }
                ?: (obj["description"] as? JsonPrimitive)?.contentOrNull?.ifBlank { null }
                ?: rawVal
            rawVal to label
        }
    }

    private fun parseEnumOptions(
        enumArr: JsonArray?,
        enumNamesArr: JsonArray?,
    ): List<Pair<String, String>> {
        if (enumArr == null || enumArr.isEmpty()) return emptyList()
        return enumArr.mapIndexedNotNull { idx, elem ->
            val rawVal = (elem as? JsonPrimitive)?.contentOrNull ?: return@mapIndexedNotNull null
            val label = (enumNamesArr?.getOrNull(idx) as? JsonPrimitive)?.contentOrNull
                ?.ifBlank { rawVal }
                ?: rawVal
            rawVal to label
        }
    }

    fun decodeMultiSelectDraft(raw: String?): List<String> {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return emptyList()
        if (trimmed.startsWith("[")) {
            val parsed = runCatching { Json.parseToJsonElement(trimmed) as? JsonArray }.getOrNull()
            if (parsed != null) {
                return parsed.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.distinct()
            }
        }
        return listOf(trimmed)
    }

    fun encodeMultiSelectDraft(selected: List<String>): String {
        val unique = selected.distinct()
        if (unique.isEmpty()) return ""
        return JsonArray(unique.map { JsonPrimitive(it) }).toString()
    }

    fun toggleMultiSelectOption(
        raw: String?,
        optionValue: String,
        orderedOptions: List<Pair<String, String>>,
    ): String {
        val current = decodeMultiSelectDraft(raw).toMutableSet()
        if (optionValue in current) {
            current -= optionValue
        } else {
            current += optionValue
        }
        if (current.isEmpty()) return ""
        val ordered = orderedOptions.map { it.first }.filter { it in current }
        val extras = current.filterNot { it in ordered }
        return encodeMultiSelectDraft(ordered + extras)
    }

    /**
     * Parses ACP elicitation/create requestedSchema.properties while preserving exact
     * schema property keys (e.g. q_0, q_1) per SPEC D7 & R6.
     * Supports MCP/ACP titled single-select (`oneOf`), multi-select (`type: "array"` +
     * `items.anyOf` / `items.oneOf` / `items.enum`), legacy `enum`/`enumNames`, booleans,
     * numbers, and free-text fields.
     */
    fun parseFields(schema: JsonObject): List<QuestionFieldSpec> {
        val props = schema["properties"] as? JsonObject ?: return emptyList()
        val requiredSet = (schema["required"] as? JsonArray)
            ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
            ?.toSet()
            ?: emptySet()

        return props.entries.mapNotNull { (propKey, rawSpec) ->
            val specObj = rawSpec as? JsonObject ?: return@mapNotNull null
            val typeStr = specObj["type"]?.jsonPrimitive?.contentOrNull ?: "string"
            val title = specObj["title"]?.jsonPrimitive?.contentOrNull?.ifBlank { null }
                ?: specObj["description"]?.jsonPrimitive?.contentOrNull?.ifBlank { null }
                ?: propKey
            val desc = specObj["description"]?.jsonPrimitive?.contentOrNull
                ?.takeIf { it != title && it.isNotBlank() }
            val isReq = propKey in requiredSet

            val itemsObj = specObj["items"] as? JsonObject
            if (typeStr == "array" || itemsObj != null) {
                val multiOptions = parseTitledOptions(itemsObj?.get("anyOf") as? JsonArray)
                    .ifEmpty { parseTitledOptions(itemsObj?.get("oneOf") as? JsonArray) }
                    .ifEmpty {
                        parseEnumOptions(
                            itemsObj?.get("enum") as? JsonArray,
                            itemsObj?.get("enumNames") as? JsonArray,
                        )
                    }
                if (multiOptions.isNotEmpty()) {
                    return@mapNotNull QuestionFieldSpec.MultiEnumSelect(
                        key = propKey,
                        title = title,
                        description = desc,
                        required = isReq,
                        options = multiOptions,
                        minItems = (specObj["minItems"] as? JsonPrimitive)?.intOrNull,
                        maxItems = (specObj["maxItems"] as? JsonPrimitive)?.intOrNull,
                    )
                }
            }

            val singleOptions = parseTitledOptions(specObj["oneOf"] as? JsonArray)
                .ifEmpty { parseTitledOptions(specObj["anyOf"] as? JsonArray) }
                .ifEmpty {
                    parseEnumOptions(
                        specObj["enum"] as? JsonArray,
                        specObj["enumNames"] as? JsonArray,
                    )
                }
            if (singleOptions.isNotEmpty()) {
                QuestionFieldSpec.EnumSelect(
                    key = propKey,
                    title = title,
                    description = desc,
                    required = isReq,
                    options = singleOptions,
                )
            } else {
                when (typeStr) {
                    "boolean" -> QuestionFieldSpec.BooleanField(
                        key = propKey,
                        title = title,
                        description = desc,
                        required = isReq,
                        defaultValue = specObj["default"]?.jsonPrimitive?.booleanOrNull ?: false,
                    )
                    "integer" -> QuestionFieldSpec.TextField(
                        key = propKey,
                        title = title,
                        description = desc,
                        required = isReq,
                        numericOnly = true,
                        integerOnly = true,
                    )
                    "number" -> QuestionFieldSpec.TextField(
                        key = propKey,
                        title = title,
                        description = desc,
                        required = isReq,
                        numericOnly = true,
                        integerOnly = false,
                    )
                    else -> QuestionFieldSpec.TextField(
                        key = propKey,
                        title = title,
                        description = desc,
                        required = isReq,
                    )
                }
            }
        }
    }

    fun validateAnswers(
        fields: List<QuestionFieldSpec>,
        draftAnswers: Map<String, String>,
    ): Map<String, String> {
        val errors = LinkedHashMap<String, String>()
        for (field in fields) {
            when (field) {
                is QuestionFieldSpec.MultiEnumSelect -> {
                    val selected = decodeMultiSelectDraft(draftAnswers[field.key])
                    val minItems = field.minItems
                    val maxItems = field.maxItems
                    if (minItems != null && minItems > 1 && (field.required || selected.isNotEmpty()) && selected.size < minItems) {
                        errors[field.key] = "Select at least $minItems options."
                    } else if (field.required && selected.isEmpty()) {
                        errors[field.key] = "Select at least one option."
                    } else if (minItems != null && (field.required || selected.isNotEmpty()) && selected.size < minItems) {
                        val suffix = if (minItems == 1) "" else "s"
                        errors[field.key] = "Select at least $minItems option$suffix."
                    } else if (maxItems != null && selected.size > maxItems) {
                        val suffix = if (maxItems == 1) "" else "s"
                        errors[field.key] = "Select at most $maxItems option$suffix."
                    }
                }
                is QuestionFieldSpec.BooleanField -> {
                    val raw = draftAnswers[field.key]?.trim()?.ifEmpty { null }
                        ?: field.defaultValue.toString()
                    if (field.required && raw.toBooleanStrictOrNull() == null) {
                        errors[field.key] = "Choose true or false."
                    }
                }
                is QuestionFieldSpec.EnumSelect -> {
                    val raw = draftAnswers[field.key]?.trim().orEmpty()
                    if (field.required && raw.isEmpty()) {
                        errors[field.key] = "Select an option."
                    }
                }
                is QuestionFieldSpec.TextField -> {
                    val raw = draftAnswers[field.key]?.trim().orEmpty()
                    if (field.required && raw.isEmpty()) {
                        errors[field.key] = "This field is required."
                    } else if (raw.isNotEmpty()) {
                        if (field.integerOnly && raw.toLongOrNull() == null) {
                            errors[field.key] = "Enter a whole number."
                        } else if (field.numericOnly && !field.integerOnly && raw.toDoubleOrNull() == null) {
                            errors[field.key] = "Enter a valid number."
                        }
                    }
                }
            }
        }
        return errors
    }

    fun areRequiredAnswersSatisfied(
        fields: List<QuestionFieldSpec>,
        draftAnswers: Map<String, String>,
    ): Boolean = validateAnswers(fields, draftAnswers).isEmpty()

    fun buildAnswersPayload(
        fields: List<QuestionFieldSpec>,
        draftAnswers: Map<String, String>,
    ): JsonObject {
        val out = LinkedHashMap<String, JsonElement>()
        for (field in fields) {
            val raw = draftAnswers[field.key]
            when (field) {
                is QuestionFieldSpec.BooleanField -> {
                    val b = raw?.toBooleanStrictOrNull() ?: field.defaultValue
                    out[field.key] = JsonPrimitive(b)
                }
                is QuestionFieldSpec.TextField -> {
                    val trimmed = raw?.trim().orEmpty()
                    if (trimmed.isEmpty() && !field.required) continue
                    when {
                        field.integerOnly -> trimmed.toLongOrNull()?.let { out[field.key] = JsonPrimitive(it) }
                        field.numericOnly -> trimmed.toDoubleOrNull()?.let { out[field.key] = JsonPrimitive(it) }
                        else -> out[field.key] = JsonPrimitive(raw.orEmpty())
                    }
                }
                is QuestionFieldSpec.EnumSelect -> {
                    if (!raw.isNullOrEmpty()) {
                        out[field.key] = JsonPrimitive(raw)
                    }
                }
                is QuestionFieldSpec.MultiEnumSelect -> {
                    val selected = decodeMultiSelectDraft(raw)
                    if (selected.isNotEmpty()) {
                        out[field.key] = JsonArray(selected.map { JsonPrimitive(it) })
                    }
                }
            }
        }
        return JsonObject(out)
    }
}

@Immutable
data class ReducedSessionState(
    val sessionId: String = "",
    val title: String = "Session",
    val titleSource: String = "acp",
    val cwd: String = "",
    val addDirs: List<String> = emptyList(),
    val status: String = "idle",
    val isLive: Boolean = false,
    val isPinned: Boolean = false,
    val isArchived: Boolean = false,
    val sandbox: Boolean = false,
    val configOptions: List<ConfigOptionDto> = emptyList(),
    val availableModels: List<AvailableModelDto> = emptyList(),
    val availableCommands: List<AvailableCommandDto> = emptyList(),
    val usage: UsageDto = UsageDto(),
    val pendingPermissions: List<PendingPermissionDto> = emptyList(),
    val pendingQuestions: List<PendingQuestionDto> = emptyList(),
    val queuedFollowups: List<QueueItemDto> = emptyList(),
    val queuePaused: Boolean = false,
    val ledger: List<LedgerItem> = emptyList(),
    val swarmWorkers: List<SwarmWorkerBadge> = emptyList(),
    val planSteps: List<PlanStepItem> = emptyList(),
    val stalledMessage: String? = null,
    val lastSeq: Long = 0L,
    val lastCursor: Long = 0L,
) {
    val modelId: String
        get() = configOptions.firstOrNull { it.id == "model" }?.currentValue?.ifBlank { null }
            ?: "gemini-4-neon"

    val thoughtLevel: String
        get() = configOptions.firstOrNull { it.id == "thought_level" }?.currentValue?.ifBlank { null }
            ?: "high"

    val modeId: String
        get() = configOptions.firstOrNull { it.id == "mode" }?.currentValue?.ifBlank { null }
            ?: "default"

    val isTurnActive: Boolean
        get() = status == "running" ||
            status == "starting" ||
            status == "awaiting_approval" ||
            status == "awaiting_question"
}
