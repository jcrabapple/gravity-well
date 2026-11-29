package us.snakepit.gravitywell.ui.actions

import androidx.annotation.Keep
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query
import us.snakepit.gravitywell.net.NetworkModule
import us.snakepit.gravitywell.net.SessionSnapshotDto

@Keep
interface ActionsApi {

    @GET("api/actions/summary")
    suspend fun getSummary(): ActionsSummaryDto

    @POST("api/actions/cron/preview")
    suspend fun previewCron(@Body body: CronPreviewRequestDto): CronPreviewResponseDto

    @GET("api/actions/jobs")
    suspend fun listJobs(): ActionJobsListResponse

    @POST("api/actions/jobs")
    suspend fun createJob(@Body body: CreateActionJobRequestDto): ActionJobDto

    @PATCH("api/actions/jobs/{jobId}")
    suspend fun updateJob(
        @Path("jobId") jobId: String,
        @Body body: UpdateActionJobRequestDto,
    ): ActionJobDto

    @DELETE("api/actions/jobs/{jobId}")
    suspend fun deleteJob(@Path("jobId") jobId: String): Map<String, kotlinx.serialization.json.JsonElement>

    @POST("api/actions/jobs/{jobId}/run")
    suspend fun triggerJob(
        @Path("jobId") jobId: String,
        @Body body: TriggerJobRequestDto = TriggerJobRequestDto(),
    ): ActionRunDto

    @GET("api/actions/runs")
    suspend fun listRuns(
        @Query("view") view: String = "inbox",
        @Query("job_id") jobId: String? = null,
        @Query("q") q: String? = null,
        @Query("limit") limit: Int = 50,
        @Query("offset") offset: Int = 0,
    ): ActionRunsListResponse

    @GET("api/actions/runs/{runId}")
    suspend fun getRun(@Path("runId") runId: String): ActionRunDto

    @PATCH("api/actions/runs/{runId}")
    suspend fun updateRun(
        @Path("runId") runId: String,
        @Body body: UpdateRunTriageRequestDto,
    ): ActionRunDto

    @POST("api/actions/runs/{runId}/cancel")
    suspend fun cancelRun(@Path("runId") runId: String): ActionRunDto

    @POST("api/actions/runs/{runId}/retry")
    suspend fun retryRun(@Path("runId") runId: String): ActionRunDto

    @POST("api/actions/runs/{runId}/continue-in-chat")
    suspend fun continueInChat(@Path("runId") runId: String): SessionSnapshotDto

    @GET("api/actions/issues")
    suspend fun getIssues(): ActionIssuesResponse

    companion object {
        fun create(
            baseUrl: HttpUrl,
            okHttpClient: OkHttpClient,
            json: Json = NetworkModule.defaultJson,
        ): ActionsApi {
            val normalized = baseUrl.newBuilder()
                .encodedPath(baseUrl.encodedPath.trimEnd('/') + "/")
                .build()
            return Retrofit.Builder()
                .baseUrl(normalized)
                .client(okHttpClient)
                .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
                .build()
                .create(ActionsApi::class.java)
        }
    }
}
