package us.snakepit.gravitywell.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import androidx.core.content.ContextCompat
import java.time.Instant
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.encodeToString
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import us.snakepit.gravitywell.GravityWellRuntime
import us.snakepit.gravitywell.MainActivity
import us.snakepit.gravitywell.R
import us.snakepit.gravitywell.cache.CachedObservatorySnapshot
import us.snakepit.gravitywell.net.NetworkModule
import us.snakepit.gravitywell.ui.observatory.ObservatoryApi
import us.snakepit.gravitywell.ui.observatory.ObservatoryFullStatusDto
import us.snakepit.gravitywell.ui.observatory.ObservatoryTelemetryMath
import us.snakepit.gravitywell.ui.observatory.QuotaHealthTier

data class VitalMetricDisplay(
    val valueText: String,
    val detailText: String,
    val progress: Int,
    val tier: QuotaHealthTier,
    val hasData: Boolean,
)

data class HostVitalsDisplayState(
    val title: String,
    val subtitle: String,
    val headerTone: WidgetTone,
    val cpu: VitalMetricDisplay,
    val ram: VitalMetricDisplay,
    val disk: VitalMetricDisplay,
    val radarValue: String,
    val radarDetail: String,
    val radarBadgeText: String,
    val radarBadgeTone: WidgetTone,
    val hasHost: Boolean,
    val isRefreshing: Boolean = false,
)

object HostVitalsWidgetExtractor {

    fun buildDisplayState(
        hostLabel: String?,
        agyVersion: String?,
        status: ObservatoryFullStatusDto?,
        liveSessionsCount: Int,
        fetchedAtIso: String?,
        nowEpochMillis: Long = System.currentTimeMillis(),
        isRefreshing: Boolean = false,
        offlineNotice: Boolean = false,
    ): HostVitalsDisplayState {
        if (hostLabel.isNullOrBlank()) {
            val empty = placeholderMetric("Connect host")
            return HostVitalsDisplayState(
                title = "Host Vitals",
                subtitle = "Tap to connect host",
                headerTone = WidgetTone.MUTED,
                cpu = empty,
                ram = empty,
                disk = empty,
                radarValue = "No host",
                radarDetail = "Open app to pair",
                radarBadgeText = "OFF",
                radarBadgeTone = WidgetTone.MUTED,
                hasHost = false,
                isRefreshing = false,
            )
        }

        val updatedIso = status?.checkedAt?.ifBlank { null } ?: fetchedAtIso
        val versionPart = (status?.updater?.agyVersion?.ifBlank { null } ?: agyVersion?.ifBlank { null })
            ?.let { "agy $it" }

        val subtitle = when {
            isRefreshing -> "$hostLabel · Refreshing..."
            offlineNotice -> {
                val rel = WidgetFormatting.formatRelativeAge(updatedIso, nowEpochMillis)
                if (rel != null) "$hostLabel · Cached ($rel)" else "$hostLabel · Offline"
            }
            updatedIso != null -> {
                val rel = WidgetFormatting.formatRelativeAge(updatedIso, nowEpochMillis)
                listOfNotNull(hostLabel, versionPart, rel).joinToString(" · ")
            }
            else -> listOfNotNull(hostLabel, versionPart, "Tap refresh").joinToString(" · ")
        }

        if (status == null) {
            val empty = placeholderMetric("Tap refresh")
            return HostVitalsDisplayState(
                title = "Host Vitals",
                subtitle = subtitle,
                headerTone = if (offlineNotice) WidgetTone.WARNING else WidgetTone.MUTED,
                cpu = empty,
                ram = empty,
                disk = empty,
                radarValue = "$liveSessionsCount live",
                radarDetail = "Tap refresh for radar",
                radarBadgeText = "—",
                radarBadgeTone = WidgetTone.MUTED,
                hasHost = true,
                isRefreshing = isRefreshing,
            )
        }

        val host = status.host
        val cpuPct = host.cpuPercent.coerceIn(0.0, 100.0)
        val cpuDisplay = VitalMetricDisplay(
            valueText = "${cpuPct.roundToInt()}%",
            detailText = String.format(Locale.US, "Load %.2f · %.2f", host.loadAvg1m, host.loadAvg5m),
            progress = cpuPct.roundToInt(),
            tier = resolveUsageTier(cpuPct, warningAt = 70.0, criticalAt = 90.0),
            hasData = true,
        )

        val ramPct = if (host.ramTotalMb > 0L) {
            ((host.ramUsedMb.toDouble() / host.ramTotalMb.toDouble()) * 100.0).coerceIn(0.0, 100.0)
        } else {
            0.0
        }
        val ramDisplay = VitalMetricDisplay(
            valueText = "${ramPct.roundToInt()}%",
            detailText = ObservatoryTelemetryMath.formatRamReadout(host.ramUsedMb, host.ramTotalMb),
            progress = ramPct.roundToInt(),
            tier = resolveUsageTier(ramPct, warningAt = 75.0, criticalAt = 90.0),
            hasData = host.ramTotalMb > 0L,
        )

        val diskPct = if (host.diskTotalGb > 0.0) {
            ((host.diskUsedGb / host.diskTotalGb) * 100.0).coerceIn(0.0, 100.0)
        } else {
            0.0
        }
        val diskDisplay = VitalMetricDisplay(
            valueText = "${diskPct.roundToInt()}%",
            detailText = ObservatoryTelemetryMath.formatDiskReadout(host.diskUsedGb, host.diskTotalGb),
            progress = diskPct.roundToInt(),
            tier = resolveUsageTier(diskPct, warningAt = 80.0, criticalAt = 92.0),
            hasData = host.diskTotalGb > 0.0,
        )

        val externalCount = status.activeExternalCount.coerceAtLeast(0)
        val totalActive = maxOf(liveSessionsCount, externalCount)
        val unsupervisedCount = status.externalSessions.count { !it.supervised }
        val radarValue = "$totalActive active"
        val radarDetail = when {
            unsupervisedCount > 0 && liveSessionsCount > 0 -> "$liveSessionsCount live · $unsupervisedCount host"
            unsupervisedCount > 0 -> "$unsupervisedCount external host"
            liveSessionsCount > 0 -> "$liveSessionsCount supervised"
            else -> "No active sessions"
        }
        val remoteActive = status.remoteControl.active
        val radarBadgeText = if (remoteActive) "RC ON" else "RC OFF"
        val radarBadgeTone = if (remoteActive) WidgetTone.HEALTHY else WidgetTone.MUTED

        val worstTier = listOf(cpuDisplay.tier, ramDisplay.tier, diskDisplay.tier).maxByOrNull {
            when (it) {
                QuotaHealthTier.HEALTHY -> 0
                QuotaHealthTier.WARNING -> 1
                QuotaHealthTier.CRITICAL -> 2
            }
        } ?: QuotaHealthTier.HEALTHY

        val headerTone = when {
            offlineNotice -> WidgetTone.WARNING
            worstTier == QuotaHealthTier.CRITICAL -> WidgetTone.CRITICAL
            worstTier == QuotaHealthTier.WARNING -> WidgetTone.WARNING
            else -> WidgetTone.HEALTHY
        }

        return HostVitalsDisplayState(
            title = "Host Vitals",
            subtitle = subtitle,
            headerTone = headerTone,
            cpu = cpuDisplay,
            ram = ramDisplay,
            disk = diskDisplay,
            radarValue = radarValue,
            radarDetail = radarDetail,
            radarBadgeText = radarBadgeText,
            radarBadgeTone = radarBadgeTone,
            hasHost = true,
            isRefreshing = isRefreshing,
        )
    }

    internal fun resolveUsageTier(
        usedPercent: Double,
        warningAt: Double,
        criticalAt: Double,
    ): QuotaHealthTier = when {
        usedPercent >= criticalAt -> QuotaHealthTier.CRITICAL
        usedPercent >= warningAt -> QuotaHealthTier.WARNING
        else -> QuotaHealthTier.HEALTHY
    }

    private fun placeholderMetric(detail: String): VitalMetricDisplay = VitalMetricDisplay(
        valueText = "—",
        detailText = detail,
        progress = 0,
        tier = QuotaHealthTier.HEALTHY,
        hasData = false,
    )
}

object HostVitalsWidgetUpdater {

    const val ACTION_REFRESH_VITALS = "us.snakepit.gravitywell.widget.ACTION_REFRESH_VITALS"

    private const val REQ_OPEN_STATUS = 4601
    private const val REQ_REFRESH = 4602
    private const val NETWORK_TIMEOUT_MS = 12_000L

    fun renderFromCache(
        context: Context,
        isRefreshing: Boolean = false,
        offlineNotice: Boolean = false,
    ) {
        val appCtx = context.applicationContext
        val manager = AppWidgetManager.getInstance(appCtx) ?: return
        val ids = manager.getAppWidgetIds(ComponentName(appCtx, HostVitalsWidgetProvider::class.java))
        if (ids.isEmpty()) return

        val runtime = runCatching { GravityWellRuntime.get(appCtx) }.getOrNull()
        val host = runtime?.let { runCatching { it.cacheStore.getActiveHost() }.getOrNull() }
        val snap = if (runtime != null && host != null) {
            runCatching { runtime.cacheStore.getObservatorySnapshot(host.hostId) }.getOrNull()
        } else {
            null
        }
        val parsedStatus = snap?.statusJson
            ?.takeIf { it.isNotBlank() && it != "{}" }
            ?.let { raw ->
                runCatching { NetworkModule.defaultJson.decodeFromString<ObservatoryFullStatusDto>(raw) }.getOrNull()
            }
        val liveSessionsCount = if (runtime != null && host != null) {
            runCatching { runtime.cacheStore.listSessions(host.hostId, isLiveFilter = true).size }.getOrDefault(0)
        } else {
            0
        }

        val state = HostVitalsWidgetExtractor.buildDisplayState(
            hostLabel = host?.label,
            agyVersion = host?.agyVersion,
            status = parsedStatus,
            liveSessionsCount = liveSessionsCount,
            fetchedAtIso = snap?.fetchedAt,
            nowEpochMillis = System.currentTimeMillis(),
            isRefreshing = isRefreshing,
            offlineNotice = offlineNotice,
        )
        manager.updateAppWidget(ids, buildRemoteViews(appCtx, state))
    }

    suspend fun refreshFromNetworkAndRender(context: Context) {
        val appCtx = context.applicationContext
        val runtime = runCatching { GravityWellRuntime.get(appCtx) }.getOrNull() ?: return
        val activeHost = runCatching { runtime.cacheStore.getActiveHost() }.getOrNull()
        if (activeHost == null) {
            renderFromCache(appCtx, isRefreshing = false, offlineNotice = false)
            return
        }

        val parsedBaseUrl = activeHost.baseUrl.toHttpUrlOrNull()
        val token = runCatching { runtime.tokenVault.getToken(activeHost.hostId) }.getOrNull()
        if (parsedBaseUrl == null || token.isNullOrBlank()) {
            renderFromCache(appCtx, isRefreshing = false, offlineNotice = true)
            return
        }

        val json = NetworkModule.defaultJson
        val freshStatus = withTimeoutOrNull(NETWORK_TIMEOUT_MS) {
            runCatching {
                val okHttp = NetworkModule.createOkHttpClient(
                    tokenProvider = { token },
                    json = json,
                )
                val api = ObservatoryApi.create(parsedBaseUrl, okHttp, json)
                api.getStatus()
            }.getOrNull()
        }

        if (freshStatus != null) {
            runCatching {
                val existing = runtime.cacheStore.getObservatorySnapshot(activeHost.hostId)
                runtime.cacheStore.saveObservatorySnapshot(
                    CachedObservatorySnapshot(
                        hostId = activeHost.hostId,
                        usageJson = existing?.usageJson ?: "{}",
                        statusJson = json.encodeToString(freshStatus),
                        fetchedAt = Instant.now().toString(),
                    ),
                )
            }
            renderFromCache(appCtx, isRefreshing = false, offlineNotice = false)
        } else {
            renderFromCache(appCtx, isRefreshing = false, offlineNotice = true)
        }
    }

    internal fun buildRemoteViews(
        context: Context,
        state: HostVitalsDisplayState,
    ): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_host_vitals)

        views.setImageViewResource(R.id.hv_header_dot, WidgetFormatting.dotDrawableFor(state.headerTone))
        views.setTextViewText(R.id.hv_title, state.title)
        views.setTextViewText(R.id.hv_subtitle, state.subtitle)

        bindMetric(
            context = context,
            views = views,
            metric = state.cpu,
            valueId = R.id.hv_cpu_value,
            detailId = R.id.hv_cpu_detail,
            healthyBarId = R.id.hv_cpu_bar_healthy,
            warningBarId = R.id.hv_cpu_bar_warning,
            criticalBarId = R.id.hv_cpu_bar_critical,
        )

        bindMetric(
            context = context,
            views = views,
            metric = state.ram,
            valueId = R.id.hv_ram_value,
            detailId = R.id.hv_ram_detail,
            healthyBarId = R.id.hv_ram_bar_healthy,
            warningBarId = R.id.hv_ram_bar_warning,
            criticalBarId = R.id.hv_ram_bar_critical,
        )

        bindMetric(
            context = context,
            views = views,
            metric = state.disk,
            valueId = R.id.hv_disk_value,
            detailId = R.id.hv_disk_detail,
            healthyBarId = R.id.hv_disk_bar_healthy,
            warningBarId = R.id.hv_disk_bar_warning,
            criticalBarId = R.id.hv_disk_bar_critical,
        )

        views.setTextViewText(R.id.hv_radar_value, state.radarValue)
        views.setTextViewText(R.id.hv_radar_detail, state.radarDetail)
        WidgetFormatting.applyPillStyle(
            context,
            views,
            R.id.hv_radar_badge,
            state.radarBadgeText,
            state.radarBadgeTone,
        )

        // Tap card -> Status tab
        val openStatusIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(MainActivity.EXTRA_DESTINATION, MainActivity.DESTINATION_STATUS)
        }
        views.setOnClickPendingIntent(
            R.id.hv_root,
            PendingIntent.getActivity(
                context,
                REQ_OPEN_STATUS,
                openStatusIntent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            ),
        )

        // Refresh button -> broadcast refresh
        val refreshIntent = Intent(context, HostVitalsWidgetProvider::class.java).apply {
            action = ACTION_REFRESH_VITALS
        }
        views.setOnClickPendingIntent(
            R.id.hv_refresh_btn,
            PendingIntent.getBroadcast(
                context,
                REQ_REFRESH,
                refreshIntent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            ),
        )

        return views
    }

    private fun bindMetric(
        context: Context,
        views: RemoteViews,
        metric: VitalMetricDisplay,
        valueId: Int,
        detailId: Int,
        healthyBarId: Int,
        warningBarId: Int,
        criticalBarId: Int,
    ) {
        views.setTextViewText(valueId, metric.valueText)
        views.setTextViewText(detailId, metric.detailText)

        val colorRes = if (!metric.hasData) {
            R.color.widget_ink_muted
        } else {
            when (metric.tier) {
                QuotaHealthTier.HEALTHY -> R.color.widget_healthy
                QuotaHealthTier.WARNING -> R.color.widget_warning
                QuotaHealthTier.CRITICAL -> R.color.widget_critical
            }
        }
        views.setTextColor(valueId, ContextCompat.getColor(context, colorRes))

        WidgetFormatting.bindTieredProgressBar(
            views = views,
            progress = metric.progress,
            tier = metric.tier,
            hasData = metric.hasData,
            healthyBarId = healthyBarId,
            warningBarId = warningBarId,
            criticalBarId = criticalBarId,
        )
    }
}

class HostVitalsWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        val appCtx = context.applicationContext
        HostVitalsWidgetUpdater.renderFromCache(appCtx)
        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                HostVitalsWidgetUpdater.refreshFromNetworkAndRender(appCtx)
            } finally {
                pendingResult.finish()
            }
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == HostVitalsWidgetUpdater.ACTION_REFRESH_VITALS) {
            val appCtx = context.applicationContext
            HostVitalsWidgetUpdater.renderFromCache(appCtx, isRefreshing = true)
            val pendingResult = goAsync()
            CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                try {
                    HostVitalsWidgetUpdater.refreshFromNetworkAndRender(appCtx)
                } finally {
                    pendingResult.finish()
                }
            }
            return
        }
        super.onReceive(context, intent)
    }
}
