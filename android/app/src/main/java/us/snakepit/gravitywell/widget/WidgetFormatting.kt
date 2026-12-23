package us.snakepit.gravitywell.widget

import android.content.Context
import android.view.View
import android.widget.RemoteViews
import androidx.annotation.ColorRes
import androidx.annotation.DrawableRes
import androidx.core.content.ContextCompat
import java.time.Duration
import java.time.Instant
import java.time.OffsetDateTime
import us.snakepit.gravitywell.R
import us.snakepit.gravitywell.ui.observatory.QuotaHealthTier

enum class WidgetTone {
    CYAN,
    HEALTHY,
    WARNING,
    CRITICAL,
    MUTED,
}

object WidgetFormatting {

    fun parseIsoMillisOrNull(iso: String?): Long? {
        val raw = iso?.trim().orEmpty()
        if (raw.isEmpty()) return null
        return runCatching { Instant.parse(raw).toEpochMilli() }.getOrNull()
            ?: runCatching { OffsetDateTime.parse(raw).toInstant().toEpochMilli() }.getOrNull()
    }

    fun formatRelativeAge(iso: String?, nowEpochMillis: Long): String? {
        val tsMillis = parseIsoMillisOrNull(iso) ?: return null
        val elapsedMin = Duration.ofMillis((nowEpochMillis - tsMillis).coerceAtLeast(0L)).toMinutes()
        return when {
            elapsedMin < 1L -> "Just now"
            elapsedMin < 60L -> "${elapsedMin}m ago"
            elapsedMin < 24L * 60L -> "${elapsedMin / 60L}h ago"
            else -> "${elapsedMin / (24L * 60L)}d ago"
        }
    }

    fun formatCompactAge(iso: String?, nowEpochMillis: Long): String {
        val tsMillis = parseIsoMillisOrNull(iso) ?: return "—"
        val elapsedMin = Duration.ofMillis((nowEpochMillis - tsMillis).coerceAtLeast(0L)).toMinutes()
        return when {
            elapsedMin < 1L -> "NOW"
            elapsedMin < 60L -> "${elapsedMin}m"
            elapsedMin < 24L * 60L -> "${elapsedMin / 60L}h"
            else -> "${elapsedMin / (24L * 60L)}d"
        }
    }

    fun formatCwdBasename(cwd: String?): String {
        val clean = cwd?.trim().orEmpty().trimEnd('/')
        if (clean.isEmpty()) return "workspace"
        return clean.substringAfterLast('/').ifBlank { clean }
    }

    @DrawableRes
    fun dotDrawableFor(tone: WidgetTone): Int = when (tone) {
        WidgetTone.CYAN -> R.drawable.widget_dot_gemini
        WidgetTone.HEALTHY -> R.drawable.widget_dot_healthy
        WidgetTone.WARNING -> R.drawable.widget_dot_warning
        WidgetTone.CRITICAL -> R.drawable.widget_dot_critical
        WidgetTone.MUTED -> R.drawable.widget_dot_muted
    }

    @DrawableRes
    fun pillBackgroundFor(tone: WidgetTone): Int = when (tone) {
        WidgetTone.CYAN -> R.drawable.widget_bg_pill_cyan
        WidgetTone.HEALTHY -> R.drawable.widget_bg_pill_emerald
        WidgetTone.WARNING -> R.drawable.widget_bg_pill_amber
        WidgetTone.CRITICAL -> R.drawable.widget_bg_pill_crimson
        WidgetTone.MUTED -> R.drawable.widget_bg_pill_neutral
    }

    @ColorRes
    fun textColorFor(tone: WidgetTone): Int = when (tone) {
        WidgetTone.CYAN -> R.color.widget_accent_gemini
        WidgetTone.HEALTHY -> R.color.widget_healthy
        WidgetTone.WARNING -> R.color.widget_warning
        WidgetTone.CRITICAL -> R.color.widget_critical
        WidgetTone.MUTED -> R.color.widget_ink_secondary
    }

    fun applyPillStyle(
        context: Context,
        views: RemoteViews,
        viewId: Int,
        text: String,
        tone: WidgetTone,
    ) {
        views.setTextViewText(viewId, text)
        views.setInt(viewId, "setBackgroundResource", pillBackgroundFor(tone))
        views.setTextColor(viewId, ContextCompat.getColor(context, textColorFor(tone)))
    }

    fun bindTieredProgressBar(
        views: RemoteViews,
        progress: Int,
        tier: QuotaHealthTier,
        hasData: Boolean,
        healthyBarId: Int,
        warningBarId: Int,
        criticalBarId: Int,
    ) {
        val activeBarId = when {
            !hasData -> healthyBarId
            tier == QuotaHealthTier.HEALTHY -> healthyBarId
            tier == QuotaHealthTier.WARNING -> warningBarId
            else -> criticalBarId
        }
        val clamped = if (hasData) progress.coerceIn(0, 100) else 0
        listOf(healthyBarId, warningBarId, criticalBarId).forEach { barId ->
            val visible = barId == activeBarId
            views.setViewVisibility(barId, if (visible) View.VISIBLE else View.GONE)
            if (visible) {
                views.setProgressBar(barId, 100, clamped, false)
            }
        }
    }
}
