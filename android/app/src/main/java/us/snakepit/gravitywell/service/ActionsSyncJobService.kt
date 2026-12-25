package us.snakepit.gravitywell.service

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import androidx.core.content.edit
import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import us.snakepit.gravitywell.GravityWellRuntime
import us.snakepit.gravitywell.cache.CachedActionRun
import us.snakepit.gravitywell.cache.CachedActionSummary
import us.snakepit.gravitywell.net.NetworkModule
import us.snakepit.gravitywell.ui.actions.ActionsApi
import us.snakepit.gravitywell.widget.GravityWellWidgets

/**
 * Native Gravity Well background sync (`JobScheduler`, 15-minute interval) that delivers
 * Action notifications using [GravityWellNotifications] whenever the live keepalive WebSocket
 * is not attached. Respects [KeepalivePreferences.isKeepaliveEnabled] and deduplicates run IDs
 * already notified over WebSocket.
 */
class ActionsSyncJobService : JobService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var activeJob: Job? = null

    override fun onStartJob(params: JobParameters?): Boolean {
        activeJob?.cancel()
        activeJob = scope.launch {
            try {
                pollAndNotify(applicationContext)
            } catch (_: Exception) {
            } finally {
                jobFinished(params, false)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters?): Boolean {
        activeJob?.cancel()
        return true
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val JOB_ID = 9345
        private const val PERIOD_MS = 15L * 60L * 1000L
        private const val PREFS_NAME = "gravity_well_actions_sync"
        private const val KEY_NOTIFIED_RUN_IDS = "notified_run_ids"
        private const val MAX_TRACKED_IDS = 64

        fun schedulePeriodicSync(context: Context) {
            val appCtx = context.applicationContext
            val scheduler = appCtx.getSystemService(JobScheduler::class.java) ?: return
            val persisted = JobInfo.Builder(JOB_ID, ComponentName(appCtx, ActionsSyncJobService::class.java))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPeriodic(PERIOD_MS)
                .setPersisted(true)
                .build()
            runCatching { scheduler.schedule(persisted) }.onFailure {
                val nonPersisted = JobInfo.Builder(JOB_ID, ComponentName(appCtx, ActionsSyncJobService::class.java))
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setPeriodic(PERIOD_MS)
                    .setPersisted(false)
                    .build()
                runCatching { scheduler.schedule(nonPersisted) }
            }
        }

        fun cancelPeriodicSync(context: Context) {
            val scheduler = context.applicationContext.getSystemService(JobScheduler::class.java) ?: return
            runCatching { scheduler.cancel(JOB_ID) }
        }

        fun markRunNotified(context: Context, runId: String) {
            val clean = runId.trim()
            if (clean.isEmpty()) return
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val current = prefs.getString(KEY_NOTIFIED_RUN_IDS, "")
                .orEmpty()
                .split(',')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .toMutableList()
            if (clean !in current) {
                current.add(0, clean)
                val trimmed = current.take(MAX_TRACKED_IDS)
                prefs.edit { putString(KEY_NOTIFIED_RUN_IDS, trimmed.joinToString(",")) }
            }
        }

        private fun isRunAlreadyNotified(context: Context, runId: String): Boolean {
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val current = prefs.getString(KEY_NOTIFIED_RUN_IDS, "")
                .orEmpty()
                .split(',')
            return runId in current
        }

        internal suspend fun pollAndNotify(context: Context) {
            val appCtx = context.applicationContext
            if (!KeepalivePreferences.get(appCtx).isKeepaliveEnabled) return
            val runtime = GravityWellRuntime.get(appCtx)
            val host = runtime.cacheStore.getActiveHost() ?: return
            val baseUrl = host.baseUrl.toHttpUrlOrNull() ?: return
            val token = runtime.tokenVault.getToken(host.hostId) ?: return
            val okHttp = NetworkModule.createOkHttpClient(tokenProvider = { token })
            val api = ActionsApi.create(baseUrl, okHttp)
            val json = NetworkModule.defaultJson
            val summary = api.getSummary()
            runCatching {
                runtime.cacheStore.saveActionSummary(
                    CachedActionSummary(
                        hostId = host.hostId,
                        payloadJson = json.encodeToString(summary),
                        fetchedAt = Instant.now().toString(),
                    ),
                )
            }
            if (!summary.actionsEnabled) {
                GravityWellWidgets.refreshActionWidgets(appCtx)
                return
            }

            val recentRuns = api.listRuns(view = "inbox", limit = 20).items
            runCatching {
                val cachedRuns = recentRuns.map { run ->
                    val existing = runtime.cacheStore.getActionRun(host.hostId, run.runId)?.let { row ->
                        runCatching {
                            json.decodeFromString<us.snakepit.gravitywell.ui.actions.ActionRunDto>(row.payloadJson)
                        }.getOrNull()
                    }
                    val merged = if (run.reportMarkdown.isBlank() && existing != null && existing.reportMarkdown.isNotBlank()) {
                        run.copy(
                            reportMarkdown = existing.reportMarkdown,
                            diffVsPrevious = run.diffVsPrevious ?: existing.diffVsPrevious,
                            gateOutputExcerpt = run.gateOutputExcerpt ?: existing.gateOutputExcerpt,
                        )
                    } else {
                        run
                    }
                    CachedActionRun(
                        hostId = host.hostId,
                        runId = merged.runId,
                        jobId = merged.jobId,
                        jobName = merged.jobName,
                        status = merged.status,
                        attentionLevel = merged.attentionLevel,
                        isRead = merged.isRead,
                        isStarred = merged.isStarred,
                        isArchived = merged.isArchived,
                        payloadJson = json.encodeToString(merged),
                        startedAt = merged.startedAt,
                    )
                }
                runtime.cacheStore.replaceActionRuns(host.hostId, cachedRuns)
            }
            GravityWellWidgets.refreshActionWidgets(appCtx)
            for (run in recentRuns) {
                if (!run.shouldNotify || run.isRead) continue
                if (isRunAlreadyNotified(appCtx, run.runId)) continue
                val isErrorOrAttn = run.attentionLevel == "attention" || run.attentionLevel == "error" ||
                    run.status in setOf("failed", "timed_out", "approval_timed_out", "awaiting_approval")
                val title = if (run.status in setOf("failed", "timed_out", "approval_timed_out")) {
                    "Action Failed · ${run.jobName}"
                } else {
                    run.jobName
                }
                GravityWellNotifications.postActionNotification(
                    context = appCtx,
                    runId = run.runId,
                    title = title,
                    body = run.errorMessage ?: run.summary,
                    isErrorOrAttention = isErrorOrAttn,
                )
                markRunNotified(appCtx, run.runId)
            }
        }
    }
}
