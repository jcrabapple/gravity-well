package us.snakepit.gravitywell.ui.deck

import androidx.annotation.Keep
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query
import us.snakepit.gravitywell.net.NetworkModule
import us.snakepit.gravitywell.ui.actions.ApplyBundleRequestDto
import us.snakepit.gravitywell.ui.actions.ApplyBundleResponseDto
import us.snakepit.gravitywell.ui.actions.BundlesListResponseDto
import us.snakepit.gravitywell.ui.actions.DeleteBundleResponseDto
import us.snakepit.gravitywell.ui.actions.ExportBundlePluginRequestDto
import us.snakepit.gravitywell.ui.actions.ExportBundlePluginResponseDto
import us.snakepit.gravitywell.ui.actions.PackCustomBundleRequestDto
import us.snakepit.gravitywell.ui.actions.RemoveBundleResponseDto
import us.snakepit.gravitywell.ui.actions.WorkflowBundleDto

/**
 * Retrofit contract for `/api/ecosystem/...` routes, sharing [NetworkModule.createRetrofit]
 * auth and error normalization (SPEC.md D12, D14).
 */
@Keep
interface EcosystemApi {
    @GET("api/ecosystem/models")
    suspend fun listModels(): EcosystemModelsResponseDto

    @PUT("api/ecosystem/models/default")
    suspend fun setDefaultModel(
        @Body body: SetDefaultModelRequestDto,
    ): SetDefaultModelResponseDto

    @GET("api/ecosystem/agents")
    suspend fun listAgents(
        @Query("workspace") workspace: String? = null,
    ): AgentsListResponseDto

    @POST("api/ecosystem/agents")
    suspend fun upsertAgent(
        @Body body: UpsertAgentRequestDto,
    ): AgentItemDto

    @POST("api/ecosystem/agents/generate")
    suspend fun generateAgentDraft(
        @Body body: GenerateAgentRequestDto,
    ): GenerateAgentResponseDto

    @DELETE("api/ecosystem/agents/{name}")
    suspend fun deleteAgent(
        @Path("name") name: String,
        @Query("scope") scope: String = "personal",
        @Query("project_path") projectPath: String? = null,
    ): DeleteAgentResponseDto

    @GET("api/ecosystem/mcp")
    suspend fun listMcpServers(): McpServersListResponseDto

    @POST("api/ecosystem/mcp")
    suspend fun addMcpServer(
        @Body body: CreateMcpServerRequestDto,
    ): McpServerItemDto

    @POST("api/ecosystem/mcp/{name}/enable")
    suspend fun enableMcpServer(
        @Path("name") name: String,
    ): ToggleMcpServerResponseDto

    @POST("api/ecosystem/mcp/{name}/disable")
    suspend fun disableMcpServer(
        @Path("name") name: String,
    ): ToggleMcpServerResponseDto

    @DELETE("api/ecosystem/mcp/{name}")
    suspend fun removeMcpServer(
        @Path("name") name: String,
    ): DeleteMcpServerResponseDto

    @POST("api/ecosystem/mcp/{name}/oauth/start")
    suspend fun startMcpOAuth(
        @Path("name") name: String,
        @Body body: StartMcpOAuthRequestDto = StartMcpOAuthRequestDto(),
    ): StartMcpOAuthResponseDto

    @POST("api/ecosystem/mcp/{name}/oauth/complete")
    suspend fun completeMcpOAuth(
        @Path("name") name: String,
        @Body body: CompleteMcpOAuthRequestDto,
    ): CompleteMcpOAuthResponseDto

    @POST("api/ecosystem/mcp/{name}/oauth/refresh")
    suspend fun refreshMcpOAuth(
        @Path("name") name: String,
    ): CompleteMcpOAuthResponseDto

    @DELETE("api/ecosystem/mcp/{name}/oauth")
    suspend fun signOutMcpOAuth(
        @Path("name") name: String,
    ): SignOutMcpOAuthResponseDto

    @GET("api/ecosystem/plugins")
    suspend fun listPlugins(): PluginsListResponseDto

    @GET("api/ecosystem/plugins/discover")
    suspend fun discoverPlugins(): DiscoverPluginsResponseDto

    @POST("api/ecosystem/plugins/validate")
    suspend fun validatePlugin(
        @Body body: ValidatePluginRequestDto,
    ): ValidatePluginResponseDto

    @POST("api/ecosystem/plugins/install")
    suspend fun installPlugin(
        @Body body: InstallPluginRequestDto,
    ): InstallPluginResponseDto

    @POST("api/ecosystem/plugins/{name}/enable")
    suspend fun enablePlugin(
        @Path("name") name: String,
    ): TogglePluginResponseDto

    @POST("api/ecosystem/plugins/{name}/disable")
    suspend fun disablePlugin(
        @Path("name") name: String,
    ): TogglePluginResponseDto

    @DELETE("api/ecosystem/plugins/{name}")
    suspend fun uninstallPlugin(
        @Path("name") name: String,
    ): DeletePluginResponseDto

    @GET("api/ecosystem/settings")
    suspend fun getSettings(): EcosystemSettingsResponseDto

    @PATCH("api/ecosystem/settings")
    suspend fun patchSettings(
        @Body body: JsonObject,
    ): EcosystemSettingsResponseDto

    @GET("api/ecosystem/cli-settings")
    suspend fun getCliSettings(): CliSettingsResponseDto

    @PATCH("api/ecosystem/cli-settings")
    suspend fun patchCliSettings(
        @Body body: JsonObject,
    ): CliSettingsResponseDto

    @GET("api/ecosystem/skills")
    suspend fun listSkills(): SkillsListResponseDto

    @POST("api/ecosystem/skills")
    suspend fun upsertSkill(
        @Body body: UpsertSkillRequestDto,
    ): SkillItemDto

    @DELETE("api/ecosystem/skills/{slug}")
    suspend fun deleteSkill(
        @Path("slug") slug: String,
    ): DeleteSlugResponseDto

    @GET("api/ecosystem/rules")
    suspend fun listRules(): RulesListResponseDto

    @POST("api/ecosystem/rules")
    suspend fun upsertRule(
        @Body body: UpsertRuleRequestDto,
    ): RuleItemDto

    @DELETE("api/ecosystem/rules/{slug}")
    suspend fun deleteRule(
        @Path("slug") slug: String,
    ): DeleteSlugResponseDto

    @GET("api/ecosystem/hooks")
    suspend fun listHooks(): HooksListResponseDto

    @GET("api/ecosystem/projects")
    suspend fun listProjects(): ProjectsListResponseDto

    @GET("api/ecosystem/bundles")
    suspend fun listBundles(): BundlesListResponseDto

    @POST("api/ecosystem/bundles/{bundleId}/apply")
    suspend fun applyBundle(
        @Path("bundleId") bundleId: String,
        @Body body: ApplyBundleRequestDto = ApplyBundleRequestDto(),
    ): ApplyBundleResponseDto

    @POST("api/ecosystem/bundles/{bundleId}/remove")
    suspend fun removeBundle(
        @Path("bundleId") bundleId: String,
    ): RemoveBundleResponseDto

    @POST("api/ecosystem/bundles/pack")
    suspend fun packCustomBundle(
        @Body body: PackCustomBundleRequestDto,
    ): WorkflowBundleDto

    @DELETE("api/ecosystem/bundles/{bundleId}")
    suspend fun deleteCustomBundle(
        @Path("bundleId") bundleId: String,
    ): DeleteBundleResponseDto

    @POST("api/ecosystem/bundles/{bundleId}/export-plugin")
    suspend fun exportBundlePlugin(
        @Path("bundleId") bundleId: String,
        @Body body: ExportBundlePluginRequestDto = ExportBundlePluginRequestDto(),
    ): ExportBundlePluginResponseDto

    companion object {
        fun create(
            baseUrl: HttpUrl,
            okHttpClient: OkHttpClient,
            json: Json = NetworkModule.defaultJson,
        ): EcosystemApi =
            NetworkModule.createRetrofit(baseUrl, okHttpClient, json)
                .create(EcosystemApi::class.java)
    }
}
