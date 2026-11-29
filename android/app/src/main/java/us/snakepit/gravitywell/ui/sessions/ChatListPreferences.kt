package us.snakepit.gravitywell.ui.sessions

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.Immutable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ChatListDensity(
    val storageValue: String,
    val label: String,
    val description: String,
) {
    COMFORTABLE(
        storageValue = "comfortable",
        label = "Comfortable",
        description = "Shows message previews and full badges",
    ),
    COMPACT(
        storageValue = "compact",
        label = "Compact",
        description = "Tighter rows to fit more chats on screen",
    ),
    ;

    fun toggle(): ChatListDensity = when (this) {
        COMFORTABLE -> COMPACT
        COMPACT -> COMFORTABLE
    }

    fun metrics(): ChatListDensityMetrics = when (this) {
        COMFORTABLE -> ChatListDensityMetrics(
            headerSectionSpacing = 8.dp,
            headerBottomSpacer = 4.dp,
            listTopPadding = 4.dp,
            listItemSpacing = 8.dp,
            rowStartPadding = 16.dp,
            rowEndPadding = 4.dp,
            rowVerticalPadding = 12.dp,
            rowContentSpacing = 4.dp,
            minRowHeight = 48.dp,
            statusDotSize = 9.dp,
            statusDotGap = 12.dp,
            pinIconSize = 14.dp,
            showPreview = true,
            useFolderPill = true,
            skeletonItemCount = 5,
        )
        COMPACT -> ChatListDensityMetrics(
            headerSectionSpacing = 4.dp,
            headerBottomSpacer = 2.dp,
            listTopPadding = 2.dp,
            listItemSpacing = 4.dp,
            rowStartPadding = 12.dp,
            rowEndPadding = 2.dp,
            rowVerticalPadding = 6.dp,
            rowContentSpacing = 2.dp,
            minRowHeight = 48.dp,
            statusDotSize = 8.dp,
            statusDotGap = 10.dp,
            pinIconSize = 12.dp,
            showPreview = false,
            useFolderPill = false,
            skeletonItemCount = 8,
        )
    }

    companion object {
        fun fromStorageValue(value: String?): ChatListDensity =
            entries.firstOrNull { it.storageValue.equals(value?.trim(), ignoreCase = true) }
                ?: COMFORTABLE
    }
}

@Immutable
data class ChatListDensityMetrics(
    val headerSectionSpacing: Dp,
    val headerBottomSpacer: Dp,
    val listTopPadding: Dp,
    val listItemSpacing: Dp,
    val rowStartPadding: Dp,
    val rowEndPadding: Dp,
    val rowVerticalPadding: Dp,
    val rowContentSpacing: Dp,
    val minRowHeight: Dp,
    val statusDotSize: Dp,
    val statusDotGap: Dp,
    val pinIconSize: Dp,
    val showPreview: Boolean,
    val useFolderPill: Boolean,
    val skeletonItemCount: Int,
)

/**
 * Non-secret local UI preference backing Compact vs Comfortable density on the Chats screen.
 * Zero credentials or tokens are ever stored here.
 */
class ChatListPreferences private constructor(
    private val prefs: SharedPreferences?,
    initialDefault: ChatListDensity = ChatListDensity.COMFORTABLE,
) {
    private val _density = MutableStateFlow(
        prefs?.getString(KEY_CHAT_LIST_DENSITY, null)
            ?.let { ChatListDensity.fromStorageValue(it) }
            ?: initialDefault,
    )
    val density: StateFlow<ChatListDensity> = _density.asStateFlow()

    val currentDensity: ChatListDensity
        get() = _density.value

    fun setDensity(density: ChatListDensity) {
        prefs?.edit { putString(KEY_CHAT_LIST_DENSITY, density.storageValue) }
        _density.value = density
    }

    fun reload() {
        if (prefs != null) {
            _density.value = ChatListDensity.fromStorageValue(
                prefs.getString(KEY_CHAT_LIST_DENSITY, null),
            )
        }
    }

    companion object {
        private const val PREFS_NAME = "gravity_well_ui_prefs"
        private const val KEY_CHAT_LIST_DENSITY = "chat_list_density"

        @Volatile
        private var instance: ChatListPreferences? = null

        fun get(context: Context): ChatListPreferences {
            val existing = instance
            if (existing != null) return existing
            return synchronized(this) {
                instance ?: ChatListPreferences(
                    prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE),
                ).also { instance = it }
            }
        }

        fun inMemory(initialDensity: ChatListDensity = ChatListDensity.COMFORTABLE): ChatListPreferences =
            ChatListPreferences(prefs = null, initialDefault = initialDensity)

        internal fun fromSharedPreferences(prefs: SharedPreferences): ChatListPreferences =
            ChatListPreferences(prefs = prefs)
    }
}
