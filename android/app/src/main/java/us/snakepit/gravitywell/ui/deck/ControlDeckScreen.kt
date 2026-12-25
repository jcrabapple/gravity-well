package us.snakepit.gravitywell.ui.deck

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import java.io.File
import kotlinx.coroutines.launch
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import us.snakepit.gravitywell.BuildConfig
import us.snakepit.gravitywell.cache.CachedHost
import us.snakepit.gravitywell.service.AppUpdateCheckResult
import us.snakepit.gravitywell.service.AppUpdateInstallResult
import us.snakepit.gravitywell.service.AppUpdateManager
import us.snakepit.gravitywell.service.AvailableAppUpdate
import us.snakepit.gravitywell.service.GravityWellNotifications
import us.snakepit.gravitywell.theme.AppTheme
import us.snakepit.gravitywell.theme.GravityWellTheme
import us.snakepit.gravitywell.ui.components.ExpressiveConnectedSegmentedBar
import us.snakepit.gravitywell.ui.components.ExpressiveDropdownMenu
import us.snakepit.gravitywell.ui.components.ExpressiveLoadingSpinner
import us.snakepit.gravitywell.ui.components.LocalBottomNavigationInset
import us.snakepit.gravitywell.ui.components.groupedItemShape
import us.snakepit.gravitywell.ui.console.formatModelDisplayName
import us.snakepit.gravitywell.ui.sessions.ChatListDensity
import us.snakepit.gravitywell.ui.sessions.HostFolderPickerSheet
import us.snakepit.gravitywell.ui.sessions.PermissionRuleDto
import us.snakepit.gravitywell.ui.sessions.basenameOfPath
import us.snakepit.gravitywell.ui.shell.AdaptiveShellBreakpoints

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ControlDeckScreen(
    state: ControlDeckUiState,
    hosts: List<CachedHost>,
    activeHost: CachedHost?,
    keepaliveEnabled: Boolean,
    onSelectTab: (ControlDeckTab) -> Unit,
    onRefreshAll: () -> Unit,
    onOpenAddMcpSheet: () -> Unit,
    onDismissAddMcpSheet: () -> Unit,
    onUpdateAddMcpForm: ((AddMcpFormState) -> AddMcpFormState) -> Unit,
    onSubmitAddMcp: () -> Unit,
    onToggleMcpEnabled: (name: String, enabled: Boolean) -> Unit,
    onRequestRemoveMcp: (String) -> Unit,
    onCancelRemoveMcp: () -> Unit,
    onConfirmRemoveMcp: () -> Unit,
    onUpdatePluginTarget: (String) -> Unit,
    onSetPluginStrict: (Boolean) -> Unit,
    onValidatePlugin: () -> Unit,
    onInstallPlugin: () -> Unit,
    onTogglePluginEnabled: (name: String, enabled: Boolean) -> Unit,
    onRequestUninstallPlugin: (String) -> Unit,
    onCancelUninstallPlugin: () -> Unit,
    onConfirmUninstallPlugin: () -> Unit,
    onOpenNewAgentSheet: () -> Unit,
    onOpenEditAgentSheet: (AgentItemDto) -> Unit,
    onDismissAgentEditor: () -> Unit,
    onUpdateAgentForm: ((AgentEditorFormState) -> AgentEditorFormState) -> Unit,
    onSubmitAgentForm: () -> Unit,
    onRequestDeleteAgent: (String) -> Unit,
    onCancelDeleteAgent: () -> Unit,
    onConfirmDeleteAgent: () -> Unit,
    onRefreshRules: () -> Unit,
    onRevokeRule: (String) -> Unit,
    onToggleAllowlistedSetting: (key: String, enabled: Boolean) -> Unit,
    onSetDefaultModel: (model: String, thoughtLevel: String?) -> Unit,
    onSetKeepaliveEnabled: (Boolean) -> Unit,
    onOpenSystemNotificationSettings: () -> Unit,
    onSelectHost: (String) -> Unit,
    onReverifyHost: (CachedHost) -> Unit,
    onAddNewHost: () -> Unit,
    onRequestDeleteHost: (String) -> Unit,
    onCancelDeleteHost: () -> Unit,
    onConfirmDeleteHost: () -> Unit,
    onDismissBanners: () -> Unit,
    modifier: Modifier = Modifier,
    onSubmitAddMcpAndAuth: () -> Unit = {},
    onStartMcpOAuth: (String) -> Unit = {},
    onUpdateMcpOAuthFlow: ((McpOAuthFlowUiState) -> McpOAuthFlowUiState) -> Unit = {},
    onRetryMcpOAuthDiscovery: () -> Unit = {},
    onSubmitMcpOAuthCode: () -> Unit = {},
    onDismissMcpOAuthSheet: () -> Unit = {},
    onRefreshMcpOAuth: (String) -> Unit = {},
    onSignOutMcpOAuth: (String) -> Unit = {},
    onInstallDiscoveredPlugin: (String) -> Unit = {},
    onOpenNewSkillSheet: () -> Unit = {},
    onOpenEditSkillSheet: (SkillItemDto) -> Unit = {},
    onDismissSkillEditor: () -> Unit = {},
    onUpdateSkillForm: ((SkillEditorFormState) -> SkillEditorFormState) -> Unit = {},
    onSubmitSkillForm: () -> Unit = {},
    onDeleteSkill: (String) -> Unit = {},
    onCancelDeleteSkill: () -> Unit = {},
    onConfirmDeleteSkill: () -> Unit = {},
    onOpenNewRuleSheet: () -> Unit = {},
    onOpenEditRuleSheet: (RuleItemDto) -> Unit = {},
    onDismissRuleEditor: () -> Unit = {},
    onUpdateRuleForm: ((RuleEditorFormState) -> RuleEditorFormState) -> Unit = {},
    onSubmitRuleForm: () -> Unit = {},
    onDeleteRule: (String) -> Unit = {},
    onCancelDeleteRule: () -> Unit = {},
    onConfirmDeleteRule: () -> Unit = {},
    onToggleCliBoolSetting: (key: String, enabled: Boolean) -> Unit = { _, _ -> },
    onSelectCliEnumSetting: (key: String, value: String) -> Unit = { _, _ -> },
    onCancelRiskyCliSetting: () -> Unit = {},
    onConfirmRiskyCliSetting: () -> Unit = {},
    chatListDensity: ChatListDensity = ChatListDensity.COMFORTABLE,
    onSelectChatListDensity: (ChatListDensity) -> Unit = {},
    appTheme: AppTheme = AppTheme.OBSIDIAN,
    onSelectAppTheme: (AppTheme) -> Unit = {},
    onApplyAgentTemplate: (AgentStudioTemplate) -> Unit = {},
    onGenerateAgentDraft: () -> Unit = {},
    onOpenAgentFolderPicker: (AgentFolderPickerTarget) -> Unit = {},
    onDismissAgentFolderPicker: () -> Unit = {},
    onNavigateAgentFolderPicker: (String) -> Unit = {},
    onNavigateAgentFolderPickerUp: () -> Unit = {},
    onToggleAgentFolderPickerHidden: () -> Unit = {},
    onUpdateAgentFolderPickerFilter: (String) -> Unit = {},
    onConfirmAgentFolderPicker: (String) -> Unit = {},
    onDuplicateAgent: (AgentItemDto) -> Unit = {},
    onStartChatWithAgent: (AgentItemDto) -> Unit = {},
    onRequestDeleteAgentItem: (AgentItemDto) -> Unit = { onRequestDeleteAgent(it.effectiveSlug) },
    onOpenWorkflowBundles: () -> Unit = {},
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var notifPermissionGranted by remember(context) {
        mutableStateOf(GravityWellNotifications.hasPostNotificationsPermission(context))
    }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                notifPermissionGranted = GravityWellNotifications.hasPostNotificationsPermission(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        notifPermissionGranted = granted
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(colors.chassisVoid),
    ) {
        val isExpanded = maxWidth.value.toInt() >= AdaptiveShellBreakpoints.EXPANDED_WIDTH_DP

        Column(modifier = Modifier.fillMaxSize()) {
            // ── Full-Width 4-Tab Connected Segmented Bar ───────────────────
            ExpressiveConnectedSegmentedBar(
                options = ControlDeckTab.entries,
                selected = state.activeTab,
                label = { it.label },
                onSelect = onSelectTab,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.chassisVoid)
                    .padding(horizontal = spacing.lg, vertical = spacing.xs),
            )

            PullToRefreshBox(
                isRefreshing = state.isLoading,
                onRefresh = onRefreshAll,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = spacing.lg,
                        end = spacing.lg,
                        top = spacing.sm,
                        bottom = spacing.xxl + LocalBottomNavigationInset.current,
                    ),
                    verticalArrangement = Arrangement.spacedBy(spacing.md),
                ) {
                    if (!state.errorBanner.isNullOrBlank()) {
                        item(key = "__error_banner__") {
                            BannerStrip(
                                message = state.errorBanner,
                                isError = true,
                                onDismiss = onDismissBanners,
                            )
                        }
                    } else if (!state.infoBanner.isNullOrBlank()) {
                        item(key = "__info_banner__") {
                            BannerStrip(
                                message = state.infoBanner,
                                isError = false,
                                onDismiss = onDismissBanners,
                            )
                        }
                    }

                    when (state.activeTab) {
                        ControlDeckTab.MCP -> {
                            item(key = "__mcp_header__") {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "MCP servers (${state.mcpServers.size})",
                                        style = type.titleBar,
                                        color = colors.inkPrimary,
                                    )
                                    Button(
                                        onClick = onOpenAddMcpSheet,
                                        shape = shapes.pill,
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = colors.signalCyanDim,
                                            contentColor = colors.signalCyan,
                                        ),
                                        elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                                        modifier = Modifier.defaultMinSize(
                                            minWidth = spacing.touchFloor,
                                            minHeight = spacing.touchFloor,
                                        ),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Add,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                        )
                                        Spacer(modifier = Modifier.width(spacing.xs))
                                        Text("Add server", style = type.labelUi)
                                    }
                                }
                            }
                            if (state.mcpServers.isEmpty()) {
                                item(key = "__mcp_empty__") {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(shapes.cardRow)
                                            .background(colors.stratumBase)
                                            .padding(spacing.lg),
                                    ) {
                                        Text(
                                            text = "No MCP servers configured on this host.",
                                            style = type.bodyCompact,
                                            color = colors.inkSecondary,
                                        )
                                    }
                                }
                            } else if (isExpanded && state.mcpServers.size > 1) {
                                items(
                                    items = state.mcpServers.chunked(2),
                                    key = { pair -> "mcp_row_${pair.first().name}" },
                                ) { pair ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(spacing.md),
                                        verticalAlignment = Alignment.Top,
                                    ) {
                                        McpServerCard(
                                            server = pair[0],
                                            isMutating = state.isMutating,
                                            onToggleEnabled = onToggleMcpEnabled,
                                            onAuthenticate = onStartMcpOAuth,
                                            onRefreshOAuth = onRefreshMcpOAuth,
                                            onSignOutOAuth = onSignOutMcpOAuth,
                                            onRequestRemove = onRequestRemoveMcp,
                                            modifier = Modifier.weight(1f),
                                        )
                                        if (pair.size > 1) {
                                            McpServerCard(
                                                server = pair[1],
                                                isMutating = state.isMutating,
                                                onToggleEnabled = onToggleMcpEnabled,
                                                onAuthenticate = onStartMcpOAuth,
                                                onRefreshOAuth = onRefreshMcpOAuth,
                                                onSignOutOAuth = onSignOutMcpOAuth,
                                                onRequestRemove = onRequestRemoveMcp,
                                                modifier = Modifier.weight(1f),
                                            )
                                        } else {
                                            Spacer(modifier = Modifier.weight(1f))
                                        }
                                    }
                                }
                            } else {
                                items(state.mcpServers, key = { "mcp_${it.name}" }) { srv ->
                                    McpServerCard(
                                        server = srv,
                                        isMutating = state.isMutating,
                                        onToggleEnabled = onToggleMcpEnabled,
                                        onAuthenticate = onStartMcpOAuth,
                                        onRefreshOAuth = onRefreshMcpOAuth,
                                        onSignOutOAuth = onSignOutMcpOAuth,
                                        onRequestRemove = onRequestRemoveMcp,
                                    )
                                }
                            }
                        }

                        ControlDeckTab.PLUGINS -> {
                            item(key = "__bundles_shortcut_banner__") {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = spacing.touchFloor)
                                        .clip(shapes.cardRow)
                                        .background(colors.signalVioletDim)
                                        .clickable(role = Role.Button, onClick = onOpenWorkflowBundles)
                                        .padding(spacing.md),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(spacing.md),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(40.dp)
                                            .clip(shapes.iconBox)
                                            .background(colors.stratumBase),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Inventory2,
                                            contentDescription = null,
                                            tint = colors.signalViolet,
                                            modifier = Modifier.size(20.dp),
                                        )
                                    }
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text("Workflow Bundles", style = type.labelUi, color = colors.inkPrimary)
                                        Text(
                                            text = "Curated sets of agents, skills, rules, plugins & starter jobs",
                                            style = type.bodyCompact,
                                            color = colors.inkSecondary,
                                        )
                                    }
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                        contentDescription = "Open Workflow Bundles",
                                        tint = colors.signalViolet,
                                    )
                                }
                            }
                            item(key = "__plugin_install_card__") {
                                PluginInstallValidateCard(
                                    targetDraft = state.pluginTargetDraft,
                                    validateStrict = state.pluginValidateStrict,
                                    validationResult = state.lastPluginValidation,
                                    installMessage = state.lastPluginInstallMessage,
                                    isMutating = state.isMutating,
                                    onTargetChange = onUpdatePluginTarget,
                                    onStrictChange = onSetPluginStrict,
                                    onValidate = onValidatePlugin,
                                    onInstall = onInstallPlugin,
                                )
                            }
                            item(key = "__plugins_header__") {
                                Text(
                                    text = "Installed plugins (${state.plugins.size})",
                                    style = type.titleBar,
                                    color = colors.inkPrimary,
                                )
                            }
                            if (state.plugins.isEmpty()) {
                                item(key = "__plugins_empty__") {
                                    Text(
                                        text = "No plugins installed on this host.",
                                        style = type.bodyCompact,
                                        color = colors.inkSecondary,
                                    )
                                }
                            } else if (isExpanded && state.plugins.size > 1) {
                                items(
                                    items = state.plugins.chunked(2),
                                    key = { pair -> "plugin_row_${pair.first().name}" },
                                ) { pair ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(spacing.md),
                                        verticalAlignment = Alignment.Top,
                                    ) {
                                        PluginCard(
                                            plugin = pair[0],
                                            isMutating = state.isMutating,
                                            onToggleEnabled = onTogglePluginEnabled,
                                            onRequestUninstall = onRequestUninstallPlugin,
                                            modifier = Modifier.weight(1f),
                                        )
                                        if (pair.size > 1) {
                                            PluginCard(
                                                plugin = pair[1],
                                                isMutating = state.isMutating,
                                                onToggleEnabled = onTogglePluginEnabled,
                                                onRequestUninstall = onRequestUninstallPlugin,
                                                modifier = Modifier.weight(1f),
                                            )
                                        } else {
                                            Spacer(modifier = Modifier.weight(1f))
                                        }
                                    }
                                }
                            } else {
                                items(state.plugins, key = { "plugin_${it.name}" }) { plugin ->
                                    PluginCard(
                                        plugin = plugin,
                                        isMutating = state.isMutating,
                                        onToggleEnabled = onTogglePluginEnabled,
                                        onRequestUninstall = onRequestUninstallPlugin,
                                    )
                                }
                            }
                            if (state.discoverPlugins.isNotEmpty()) {
                                item(key = "__discover_header__") {
                                    Text(
                                        text = "Discover plugins (${state.discoverPlugins.size})",
                                        style = type.titleBar,
                                        color = colors.inkPrimary,
                                        modifier = Modifier.padding(top = spacing.xs),
                                    )
                                }
                                items(
                                    items = state.discoverPlugins,
                                    key = { "disc_${it.marketplace}_${it.name}" },
                                ) { item ->
                                    DiscoverPluginCard(
                                        item = item,
                                        isMutating = state.isMutating,
                                        onInstallDiscovered = onInstallDiscoveredPlugin,
                                    )
                                }
                            }
                        }

                        ControlDeckTab.AGENTS_AND_RULES -> {
                            item(key = "__perm_rules_card__") {
                                PermissionRulesCard(
                                    rules = state.permissionRules,
                                    isMutating = state.isMutating,
                                    onRefreshRules = onRefreshRules,
                                    onRevokeRule = onRevokeRule,
                                )
                            }
                            item(key = "__agents_header__") {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Column(modifier = Modifier.weight(1f, fill = false)) {
                                            Text(
                                                text = "Agent Studio (${state.agents.size})",
                                                style = type.titleBar,
                                                color = colors.inkPrimary,
                                            )
                                            Text(
                                                text = "Reusable AI specialists with goals & resources",
                                                style = type.bodyCompact,
                                                color = colors.inkSecondary,
                                            )
                                        }
                                        StudioHelpTooltipButton(
                                            title = "Agent Studio",
                                            body = "Create personal ('For Me') or shared repository ('For My Team') agents with a custom icon, goal, attached folders/tools, and AI-drafted instructions. Launch any agent in one tap.",
                                        )
                                    }
                                    Button(
                                        onClick = onOpenNewAgentSheet,
                                        shape = shapes.pill,
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = colors.signalCyanDim,
                                            contentColor = colors.signalCyan,
                                        ),
                                        elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                                        modifier = Modifier.defaultMinSize(
                                            minWidth = spacing.touchFloor,
                                            minHeight = spacing.touchFloor,
                                        ),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Add,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                        )
                                        Spacer(modifier = Modifier.width(spacing.xs))
                                        Text("New agent", style = type.labelUi)
                                    }
                                }
                            }
                            if (state.agents.isEmpty()) {
                                item(key = "__agents_empty__") {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(shapes.cardRow)
                                            .background(colors.stratumBase)
                                            .padding(spacing.lg),
                                        verticalArrangement = Arrangement.spacedBy(spacing.sm),
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.AutoAwesome,
                                                contentDescription = null,
                                                tint = colors.signalViolet,
                                                modifier = Modifier.size(20.dp),
                                            )
                                            Text(
                                                text = "No custom agents yet",
                                                style = type.labelUi,
                                                color = colors.inkPrimary,
                                            )
                                        }
                                        Text(
                                            text = "Tap New agent to pick a starter template or describe a goal in plain English and let AI draft the instructions for you.",
                                            style = type.bodyCompact,
                                            color = colors.inkSecondary,
                                        )
                                    }
                                }
                            } else if (isExpanded && state.agents.size > 1) {
                                items(
                                    items = state.agents.chunked(2),
                                    key = { pair -> "agent_row_${pair.first().scope}_${pair.first().projectPath.orEmpty()}_${pair.first().effectiveSlug}" },
                                ) { pair ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(spacing.md),
                                        verticalAlignment = Alignment.Top,
                                    ) {
                                        AgentCard(
                                            agent = pair[0],
                                            isMutating = state.isMutating,
                                            onStartChat = onStartChatWithAgent,
                                            onEdit = onOpenEditAgentSheet,
                                            onDuplicate = onDuplicateAgent,
                                            onDelete = onRequestDeleteAgentItem,
                                            modifier = Modifier.weight(1f),
                                        )
                                        if (pair.size > 1) {
                                            AgentCard(
                                                agent = pair[1],
                                                isMutating = state.isMutating,
                                                onStartChat = onStartChatWithAgent,
                                                onEdit = onOpenEditAgentSheet,
                                                onDuplicate = onDuplicateAgent,
                                                onDelete = onRequestDeleteAgentItem,
                                                modifier = Modifier.weight(1f),
                                            )
                                        } else {
                                            Spacer(modifier = Modifier.weight(1f))
                                        }
                                    }
                                }
                            } else {
                                items(
                                    items = state.agents,
                                    key = { "agent_${it.source}_${it.scope}_${it.projectPath.orEmpty()}_${it.effectiveSlug}" },
                                ) { ag ->
                                    AgentCard(
                                        agent = ag,
                                        isMutating = state.isMutating,
                                        onStartChat = onStartChatWithAgent,
                                        onEdit = onOpenEditAgentSheet,
                                        onDuplicate = onDuplicateAgent,
                                        onDelete = onRequestDeleteAgentItem,
                                    )
                                }
                            }

                            item(key = "__skills_header__") {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = spacing.xs),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "Skills (${state.skills.size})",
                                        style = type.titleBar,
                                        color = colors.inkPrimary,
                                    )
                                    Button(
                                        onClick = onOpenNewSkillSheet,
                                        shape = shapes.pill,
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = colors.signalCyanDim,
                                            contentColor = colors.signalCyan,
                                        ),
                                        elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                                        modifier = Modifier.defaultMinSize(
                                            minWidth = spacing.touchFloor,
                                            minHeight = spacing.touchFloor,
                                        ),
                                    ) {
                                        Icon(Icons.Rounded.Add, null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("New skill", style = type.labelUi)
                                    }
                                }
                            }
                            if (state.skills.isEmpty()) {
                                item(key = "__skills_empty__") {
                                    Text(
                                        text = "No skills found in ~/.gemini/skills or ~/.agents/skills.",
                                        style = type.bodyCompact,
                                        color = colors.inkSecondary,
                                    )
                                }
                            } else {
                                items(state.skills, key = { "skill_${it.source}_${it.slug}" }) { skill ->
                                    SkillItemCard(
                                        skill = skill,
                                        isMutating = state.isMutating,
                                        onEditSkill = onOpenEditSkillSheet,
                                        onDeleteSkill = onDeleteSkill,
                                    )
                                }
                            }

                            item(key = "__rules_header__") {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = spacing.xs),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "Rules & GEMINI.md (${state.rules.size})",
                                        style = type.titleBar,
                                        color = colors.inkPrimary,
                                    )
                                    Button(
                                        onClick = onOpenNewRuleSheet,
                                        shape = shapes.pill,
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = colors.signalCyanDim,
                                            contentColor = colors.signalCyan,
                                        ),
                                        elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                                        modifier = Modifier.defaultMinSize(
                                            minWidth = spacing.touchFloor,
                                            minHeight = spacing.touchFloor,
                                        ),
                                    ) {
                                        Icon(Icons.Rounded.Add, null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("New rule", style = type.labelUi)
                                    }
                                }
                            }
                            if (state.rules.isEmpty()) {
                                item(key = "__rules_empty__") {
                                    Text(
                                        text = "No global rules configured in ~/.gemini/rules/ or GEMINI.md.",
                                        style = type.bodyCompact,
                                        color = colors.inkSecondary,
                                    )
                                }
                            } else {
                                items(state.rules, key = { "rule_${it.scope}_${it.slug}" }) { rule ->
                                    RuleItemCard(
                                        rule = rule,
                                        isMutating = state.isMutating,
                                        onEditRule = onOpenEditRuleSheet,
                                        onDeleteRule = onDeleteRule,
                                    )
                                }
                            }

                            item(key = "__hooks_card__") {
                                HooksSummaryCard(hooks = state.hooks)
                            }
                            if (state.projects.isNotEmpty()) {
                                item(key = "__projects_card__") {
                                    ProjectsSummaryCard(projects = state.projects)
                                }
                            }
                        }

                        ControlDeckTab.SYSTEM -> {
                            item(key = "__system_content__") {
                                SystemSettingsTabContent(
                                    previewFeaturesEnabled = state.previewFeaturesEnabled,
                                    promptCompletionEnabled = state.promptCompletionEnabled,
                                    cliSettings = state.cliSettings,
                                    keepaliveEnabled = keepaliveEnabled,
                                    chatListDensity = chatListDensity,
                                    appTheme = appTheme,
                                    notificationPermissionGranted = notifPermissionGranted,
                                    availableModels = state.availableModels,
                                    defaultModelId = state.defaultModelId,
                                    gatewayDefaultModel = state.gatewayDefaultModel,
                                    gatewayDefaultThoughtLevel = state.gatewayDefaultThoughtLevel,
                                    hosts = hosts,
                                    activeHost = activeHost,
                                    isExpanded = isExpanded,
                                    isMutating = state.isMutating,
                                    onToggleSetting = onToggleAllowlistedSetting,
                                    onToggleCliBool = onToggleCliBoolSetting,
                                    onSelectCliEnum = onSelectCliEnumSetting,
                                    onSetKeepalive = { enabled ->
                                        onSetKeepaliveEnabled(enabled)
                                        if (
                                            enabled &&
                                            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                            !GravityWellNotifications.hasPostNotificationsPermission(context)
                                        ) {
                                            permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                        }
                                    },
                                    onSelectChatListDensity = onSelectChatListDensity,
                                    onSelectAppTheme = onSelectAppTheme,
                                    onOpenNotificationSettings = onOpenSystemNotificationSettings,
                                    onSetDefaultModel = onSetDefaultModel,
                                    onSelectHost = onSelectHost,
                                    onReverifyHost = onReverifyHost,
                                    onAddNewHost = onAddNewHost,
                                    onRequestDeleteHost = onRequestDeleteHost,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // ── Sheets & Destructive Confirmations ───────────────────────────────────
    if (state.showAddMcpSheet) {
        AddMcpServerSheet(
            form = state.addMcpForm,
            isMutating = state.isMutating,
            onUpdateForm = onUpdateAddMcpForm,
            onSubmit = onSubmitAddMcp,
            onSubmitAndAuthenticate = onSubmitAddMcpAndAuth,
            onDismiss = onDismissAddMcpSheet,
        )
    }

    val oauthFlow = state.activeOAuthFlow
    if (oauthFlow != null) {
        McpOAuthSheet(
            flow = oauthFlow,
            onUpdateFlow = onUpdateMcpOAuthFlow,
            onStartDiscovery = onRetryMcpOAuthDiscovery,
            onSubmitCode = onSubmitMcpOAuthCode,
            onDismiss = onDismissMcpOAuthSheet,
        )
    }

    if (state.showAgentEditorSheet) {
        AgentStudioSheet(
            form = state.agentForm,
            availableSkills = state.skills,
            availableRules = state.rules,
            availableMcpServers = state.mcpServers,
            availableProjects = state.projects,
            availableModels = state.availableModels,
            isMutating = state.isMutating,
            onUpdateForm = onUpdateAgentForm,
            onApplyTemplate = onApplyAgentTemplate,
            onGenerateDraft = onGenerateAgentDraft,
            onBrowseFolder = onOpenAgentFolderPicker,
            onSubmit = onSubmitAgentForm,
            onDismiss = onDismissAgentEditor,
        )
    }

    if (state.agentFolderPicker.isOpen) {
        HostFolderPickerSheet(
            state = state.agentFolderPicker,
            onNavigate = onNavigateAgentFolderPicker,
            onNavigateUp = onNavigateAgentFolderPickerUp,
            onToggleShowHidden = onToggleAgentFolderPickerHidden,
            onFilterChange = onUpdateAgentFolderPickerFilter,
            onConfirmSelection = onConfirmAgentFolderPicker,
            onDismiss = onDismissAgentFolderPicker,
        )
    }

    if (state.showSkillEditorSheet) {
        SkillEditorSheet(
            form = state.skillForm,
            isMutating = state.isMutating,
            onUpdateForm = onUpdateSkillForm,
            onSubmit = onSubmitSkillForm,
            onDismiss = onDismissSkillEditor,
        )
    }

    if (state.showRuleEditorSheet) {
        RuleEditorSheet(
            form = state.ruleForm,
            isMutating = state.isMutating,
            onUpdateForm = onUpdateRuleForm,
            onSubmit = onSubmitRuleForm,
            onDismiss = onDismissRuleEditor,
        )
    }

    if (state.pendingRemoveMcpName != null) {
        DestructiveActionConfirmSheet(
            title = "Remove MCP server",
            detail = "Removes '${state.pendingRemoveMcpName}' from the host (`agy mcp remove`).",
            confirmLabel = "Remove",
            isBusy = state.isMutating,
            onConfirm = onConfirmRemoveMcp,
            onDismiss = onCancelRemoveMcp,
        )
    }

    if (state.pendingUninstallPluginName != null) {
        DestructiveActionConfirmSheet(
            title = "Uninstall plugin",
            detail = "Uninstalls '${state.pendingUninstallPluginName}' from the host (`agy plugin uninstall`).",
            confirmLabel = "Uninstall",
            isBusy = state.isMutating,
            onConfirm = onConfirmUninstallPlugin,
            onDismiss = onCancelUninstallPlugin,
        )
    }

    if (state.pendingDeleteAgentSlug != null) {
        val deletePathDetail = if (state.pendingDeleteAgentScope == "team" && !state.pendingDeleteAgentProjectPath.isNullOrBlank()) {
            "Deletes `${state.pendingDeleteAgentProjectPath}/.agents/agents/${state.pendingDeleteAgentSlug}.md`."
        } else {
            "Deletes `~/.gemini/antigravity-cli/agents/${state.pendingDeleteAgentSlug}.md`."
        }
        DestructiveActionConfirmSheet(
            title = "Delete custom agent",
            detail = deletePathDetail,
            confirmLabel = "Delete",
            isBusy = state.isMutating,
            onConfirm = onConfirmDeleteAgent,
            onDismiss = onCancelDeleteAgent,
        )
    }

    if (state.pendingDeleteSkillSlug != null) {
        DestructiveActionConfirmSheet(
            title = "Delete skill",
            detail = "Deletes `~/.gemini/skills/${state.pendingDeleteSkillSlug}/SKILL.md` from the host.",
            confirmLabel = "Delete",
            isBusy = state.isMutating,
            onConfirm = onConfirmDeleteSkill,
            onDismiss = onCancelDeleteSkill,
        )
    }

    if (state.pendingDeleteRuleSlug != null) {
        DestructiveActionConfirmSheet(
            title = "Delete rule",
            detail = "Deletes `~/.gemini/rules/${state.pendingDeleteRuleSlug}.md` from the host.",
            confirmLabel = "Delete",
            isBusy = state.isMutating,
            onConfirm = onConfirmDeleteRule,
            onDismiss = onCancelDeleteRule,
        )
    }

    state.pendingRiskyCliSetting?.let { pending ->
        DestructiveActionConfirmSheet(
            title = pending.title,
            detail = pending.detail,
            confirmLabel = "Apply change",
            isBusy = state.isMutating,
            onConfirm = onConfirmRiskyCliSetting,
            onDismiss = onCancelRiskyCliSetting,
        )
    }

    if (state.pendingDeleteHostId != null) {
        val targetLabel = hosts.firstOrNull { it.hostId == state.pendingDeleteHostId }?.label
            ?: state.pendingDeleteHostId
        DestructiveActionConfirmSheet(
            title = "Remove host",
            detail = "Removes '$targetLabel' from local storage and wipes its encrypted token from Android Keystore.",
            confirmLabel = "Remove host",
            isBusy = false,
            onConfirm = onConfirmDeleteHost,
            onDismiss = onCancelDeleteHost,
        )
    }
}

@Composable
private fun BannerStrip(
    message: String,
    isError: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing

    val bg = if (isError) colors.signalCrimsonDim else colors.signalEmeraldDim
    val fg = if (isError) colors.signalCrimson else colors.signalEmerald

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(shapes.compactRow)
            .background(bg)
            .padding(start = spacing.md, end = spacing.xs, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = message,
            style = type.bodyCompact,
            color = fg,
            modifier = Modifier.weight(1f),
        )
        IconButton(
            onClick = onDismiss,
            modifier = Modifier.defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor),
        ) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = "Dismiss notice",
                tint = fg,
            )
        }
    }
}

// ── Tab 1: MCP Servers ───────────────────────────────────────────────────────

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun McpServerCard(
    server: McpServerItemDto,
    isMutating: Boolean,
    onToggleEnabled: (name: String, enabled: Boolean) -> Unit,
    onAuthenticate: (String) -> Unit,
    onRefreshOAuth: (String) -> Unit,
    onSignOutOAuth: (String) -> Unit,
    onRequestRemove: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing
    var menuExpanded by remember(server.name) { mutableStateOf(false) }

    val enabled = !server.disabled
    val targetLine = if (server.type == "http") {
        server.serverUrl.orEmpty()
    } else {
        listOfNotNull(server.command)
            .plus(server.args)
            .joinToString(" ")
    }
    val maskedKeys = (
        server.envKeys.ifEmpty { server.env.keys.toList() }.map { "env:$it" } +
            server.headerKeys.ifEmpty { server.headers.keys.toList() }.map { "hdr:$it" }
        )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shapes.cardRow)
            .background(colors.stratumBase)
            .padding(start = spacing.lg, end = spacing.sm, top = spacing.md, bottom = spacing.md),
        verticalArrangement = Arrangement.spacedBy(spacing.sm),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                modifier = Modifier.weight(1f),
            ) {
                Text(
                    text = server.name,
                    style = type.titleBar,
                    color = colors.inkPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Box(
                    modifier = Modifier
                        .clip(shapes.pill)
                        .background(colors.stratumRaised)
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = if (server.type == "http") "HTTP" else "stdio",
                        style = type.labelSmallUi,
                        color = colors.signalCyan,
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier.defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor),
                    contentAlignment = Alignment.Center,
                ) {
                    Switch(
                        checked = enabled,
                        enabled = !isMutating,
                        onCheckedChange = { next -> onToggleEnabled(server.name, next) },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = colors.inkInverse,
                            checkedTrackColor = colors.signalEmerald,
                            uncheckedThumbColor = colors.inkSecondary,
                            uncheckedTrackColor = colors.stratumRaised,
                        ),
                    )
                }
                Box {
                    IconButton(
                        onClick = { menuExpanded = true },
                        enabled = !isMutating,
                        modifier = Modifier.defaultMinSize(
                            minWidth = spacing.touchFloor,
                            minHeight = spacing.touchFloor,
                        ),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MoreVert,
                            contentDescription = "MCP server actions for ${server.name}",
                            tint = colors.inkSecondary,
                        )
                    }
                    ExpressiveDropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false },
                    ) {
                        if (server.type == "http" && server.oauthStatus?.authenticated == true) {
                            if (server.oauthStatus.hasRefreshToken) {
                                DropdownMenuItem(
                                    text = { Text("Refresh OAuth token", style = type.bodyCompact, color = colors.inkPrimary) },
                                    onClick = {
                                        menuExpanded = false
                                        onRefreshOAuth(server.name)
                                    },
                                )
                            }
                            DropdownMenuItem(
                                text = { Text("Sign out OAuth", style = type.bodyCompact, color = colors.inkSecondary) },
                                onClick = {
                                    menuExpanded = false
                                    onSignOutOAuth(server.name)
                                },
                            )
                        }
                        DropdownMenuItem(
                            text = { Text("Remove server", style = type.bodyCompact, color = colors.signalCrimson) },
                            onClick = {
                                menuExpanded = false
                                onRequestRemove(server.name)
                            },
                        )
                    }
                }
            }
        }

        if (targetLine.isNotBlank()) {
            Text(
                text = targetLine,
                style = type.monoMicro,
                color = colors.inkSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(end = spacing.sm),
            )
        }

        if (maskedKeys.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(spacing.xs),
                verticalArrangement = Arrangement.spacedBy(spacing.xs),
                modifier = Modifier.padding(end = spacing.sm),
            ) {
                maskedKeys.forEach { keyTag ->
                    Row(
                        modifier = Modifier
                            .clip(shapes.pill)
                            .background(colors.stratumWell)
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(keyTag, style = type.monoMicro, color = colors.inkSecondary)
                        Box(
                            modifier = Modifier
                                .clip(shapes.pill)
                                .background(colors.signalVioletDim)
                                .padding(horizontal = 5.dp, vertical = 1.dp),
                        ) {
                            Text("[REDACTED]", style = type.monoMicro, color = colors.signalViolet)
                        }
                    }
                }
            }
        }

        val oauth = server.oauthStatus
        if (server.type == "http") {
            if (oauth?.authenticated == true) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(spacing.xs),
                    modifier = Modifier.padding(end = spacing.sm),
                ) {
                    Box(
                        modifier = Modifier
                            .clip(shapes.pill)
                            .background(colors.signalEmeraldDim)
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                    ) {
                        Text("OAuth authenticated", style = type.labelSmallUi, color = colors.signalEmerald)
                    }
                    if (!oauth.scope.isNullOrBlank()) {
                        Text(
                            text = oauth.scope,
                            style = type.monoMicro,
                            color = colors.inkMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(end = spacing.sm),
                    horizontalArrangement = Arrangement.End,
                ) {
                    Button(
                        onClick = { onAuthenticate(server.name) },
                        enabled = !isMutating,
                        shape = shapes.pill,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.signalCyanDim,
                            contentColor = colors.signalCyan,
                            disabledContainerColor = colors.stratumRaised,
                            disabledContentColor = colors.inkMuted,
                        ),
                        elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                        modifier = Modifier.defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor),
                    ) {
                        Text("Authenticate", style = type.labelUi)
                    }
                }
            }
        }
    }
}

// ── Tab 2: Plugins ───────────────────────────────────────────────────────────

@Composable
private fun PluginInstallValidateCard(
    targetDraft: String,
    validateStrict: Boolean,
    validationResult: ValidatePluginResponseDto?,
    installMessage: String?,
    isMutating: Boolean,
    onTargetChange: (String) -> Unit,
    onStrictChange: (Boolean) -> Unit,
    onValidate: () -> Unit,
    onInstall: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shapes.cardRow)
            .background(colors.stratumBase)
            .padding(spacing.lg),
        verticalArrangement = Arrangement.spacedBy(spacing.sm),
    ) {
        Text("Install or validate a plugin", style = type.titleBar, color = colors.inkPrimary)
        OutlinedTextField(
            value = targetDraft,
            onValueChange = onTargetChange,
            singleLine = true,
            textStyle = type.monoCode,
            placeholder = {
                Text(
                    text = "Plugin directory path or https:// URL",
                    style = type.bodyCompact,
                    color = colors.inkMuted,
                )
            },
            shape = shapes.sm,
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = colors.stratumWell,
                unfocusedContainerColor = colors.stratumWell,
                focusedBorderColor = colors.signalCyan,
                unfocusedBorderColor = colors.hairline,
                focusedTextColor = colors.inkPrimary,
                unfocusedTextColor = colors.inkPrimary,
            ),
            modifier = Modifier.fillMaxWidth(),
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = spacing.touchFloor)
                .clip(shapes.sm)
                .clickable(role = Role.Checkbox) { onStrictChange(!validateStrict) },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(
                checked = validateStrict,
                onCheckedChange = null,
                colors = CheckboxDefaults.colors(
                    checkedColor = colors.signalCyan,
                    checkmarkColor = colors.inkInverse,
                    uncheckedColor = colors.inkSecondary,
                ),
            )
            Spacer(modifier = Modifier.width(spacing.xs))
            Text("Strict validation (--strict)", style = type.bodyCompact, color = colors.inkPrimary)
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(spacing.sm),
        ) {
            Button(
                onClick = onValidate,
                enabled = !isMutating,
                shape = shapes.pill,
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.signalCyanDim,
                    contentColor = colors.signalCyan,
                    disabledContainerColor = colors.stratumRaised,
                    disabledContentColor = colors.inkMuted,
                ),
                elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = spacing.touchFloor),
            ) {
                Text("Validate", style = type.labelUi)
            }
            Button(
                onClick = onInstall,
                enabled = !isMutating,
                shape = shapes.pill,
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.signalCyan,
                    contentColor = colors.inkInverse,
                ),
                elevation = ButtonDefaults.buttonElevation(
                    defaultElevation = spacing.elevationZero,
                    pressedElevation = spacing.elevationZero,
                ),
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = spacing.touchFloor),
            ) {
                Text("Install", style = type.labelUi)
            }
        }

        if (validationResult != null) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(shapes.compactRow)
                    .background(if (validationResult.valid) colors.signalEmeraldDim else colors.signalCrimsonDim)
                    .padding(spacing.sm),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = if (validationResult.valid) "Validation passed" else "Validation failed",
                    style = type.labelSmallUi,
                    color = if (validationResult.valid) colors.signalEmerald else colors.signalCrimson,
                )
                val details = validationResult.errors.ifBlank { validationResult.report?.toString().orEmpty() }
                if (details.isNotBlank()) {
                    Text(
                        text = details,
                        style = type.monoMicro,
                        color = colors.inkSecondary,
                        maxLines = 5,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        if (!installMessage.isNullOrBlank()) {
            Text(installMessage, style = type.bodyCompact, color = colors.signalEmerald)
        }
    }
}

@Composable
private fun PluginCard(
    plugin: PluginUiItem,
    isMutating: Boolean,
    onToggleEnabled: (name: String, enabled: Boolean) -> Unit,
    onRequestUninstall: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing
    var menuExpanded by remember(plugin.name) { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shapes.cardRow)
            .background(colors.stratumBase)
            .padding(start = spacing.lg, end = spacing.sm, top = spacing.md, bottom = spacing.md),
        verticalArrangement = Arrangement.spacedBy(spacing.xs),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(spacing.xs),
                ) {
                    Text(
                        text = plugin.displayName,
                        style = type.titleBar,
                        color = colors.inkPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (plugin.builtin) {
                        Box(
                            modifier = Modifier
                                .clip(shapes.pill)
                                .background(colors.signalCyanDim)
                                .padding(horizontal = 8.dp, vertical = 2.dp),
                        ) {
                            Text("Built-in", style = type.labelSmallUi, color = colors.signalCyan)
                        }
                    }
                    if (!plugin.version.isNullOrBlank()) {
                        Text("v${plugin.version}", style = type.monoMicro, color = colors.inkMuted)
                    }
                }
                if (plugin.description.isNotBlank()) {
                    Text(plugin.description, style = type.bodyCompact, color = colors.inkSecondary)
                }
            }

            if (!plugin.builtin) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier.defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor),
                        contentAlignment = Alignment.Center,
                    ) {
                        Switch(
                            checked = plugin.enabled,
                            enabled = !isMutating,
                            onCheckedChange = { next -> onToggleEnabled(plugin.name, next) },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = colors.inkInverse,
                                checkedTrackColor = colors.signalEmerald,
                                uncheckedThumbColor = colors.inkSecondary,
                                uncheckedTrackColor = colors.stratumRaised,
                            ),
                        )
                    }
                    Box {
                        IconButton(
                            onClick = { menuExpanded = true },
                            enabled = !isMutating,
                            modifier = Modifier.defaultMinSize(
                                minWidth = spacing.touchFloor,
                                minHeight = spacing.touchFloor,
                            ),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.MoreVert,
                                contentDescription = "Plugin actions for ${plugin.displayName}",
                                tint = colors.inkSecondary,
                            )
                        }
                        ExpressiveDropdownMenu(
                            expanded = menuExpanded,
                            onDismissRequest = { menuExpanded = false },
                        ) {
                            DropdownMenuItem(
                                text = { Text("Uninstall plugin", style = type.bodyCompact, color = colors.signalCrimson) },
                                onClick = {
                                    menuExpanded = false
                                    onRequestUninstall(plugin.name)
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

// ── Tab 3: Agents & Project Permission Rules ─────────────────────────────────

@Composable
private fun PermissionRulesCard(
    rules: List<PermissionRuleDto>,
    isMutating: Boolean,
    onRefreshRules: () -> Unit,
    onRevokeRule: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shapes.cardRow)
            .background(colors.stratumBase)
            .padding(spacing.lg),
        verticalArrangement = Arrangement.spacedBy(spacing.sm),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Project permission rules", style = type.titleBar, color = colors.inkPrimary)
                Text(
                    text = "${rules.size} saved auto-approval rule(s)",
                    style = type.bodyCompact,
                    color = colors.inkSecondary,
                )
            }
            IconButton(
                onClick = onRefreshRules,
                modifier = Modifier.defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = "Refresh permission rules",
                    tint = colors.inkSecondary,
                )
            }
        }

        if (rules.isEmpty()) {
            Text(
                text = "No persistent project auto-allow rules active.",
                style = type.bodyCompact,
                color = colors.inkMuted,
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                rules.forEachIndexed { index, rule ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(
                                groupedItemShape(
                                    index = index,
                                    count = rules.size,
                                    outerRadius = 16.dp,
                                    innerRadius = 6.dp,
                                ),
                            )
                            .background(colors.stratumRaised)
                            .padding(spacing.md),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${rule.toolKind} · ${rule.commandPrefix.ifBlank { "*" }}",
                                style = type.monoCode,
                                color = colors.inkPrimary,
                            )
                            Text(
                                text = rule.workspaceRoot,
                                style = type.monoMicro,
                                color = colors.inkSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Spacer(modifier = Modifier.width(spacing.sm))
                        Button(
                            onClick = { onRevokeRule(rule.ruleId) },
                            enabled = !isMutating,
                            shape = shapes.pill,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = colors.signalCrimsonDim,
                                contentColor = colors.signalCrimson,
                                disabledContainerColor = colors.stratumWell,
                                disabledContentColor = colors.inkMuted,
                            ),
                            elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                            modifier = Modifier.defaultMinSize(
                                minWidth = spacing.touchFloor,
                                minHeight = spacing.touchFloor,
                            ),
                        ) {
                            Text("Revoke", style = type.labelUi)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AgentCard(
    agent: AgentItemDto,
    isMutating: Boolean,
    onStartChat: (AgentItemDto) -> Unit,
    onEdit: (AgentItemDto) -> Unit,
    onDuplicate: (AgentItemDto) -> Unit,
    onDelete: (AgentItemDto) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing
    val (accentFg, accentBg) = AgentVisualCatalog.accentPair(agent.color, colors)
    var menuExpanded by remember(agent.effectiveSlug, agent.scope, agent.projectPath) { mutableStateOf(false) }

    val scopeLabel = when {
        agent.isTeamScope -> "Team · ${basenameOfPath(agent.projectPath.orEmpty().ifBlank { "repo" })}"
        agent.editable -> "For Me"
        else -> "Built-in"
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shapes.cardExpressive)
            .background(colors.stratumBase)
            .padding(start = spacing.md, end = spacing.sm, top = spacing.md, bottom = spacing.md),
        verticalArrangement = Arrangement.spacedBy(spacing.sm),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                modifier = Modifier.weight(1f),
            ) {
                AgentAvatarBadge(
                    iconId = agent.icon,
                    colorId = agent.color,
                    size = 40.dp,
                    iconSize = 20.dp,
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(spacing.xs),
                    ) {
                        Text(
                            text = agent.friendlyName,
                            style = type.titleBar,
                            color = colors.inkPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Box(
                            modifier = Modifier
                                .clip(shapes.pill)
                                .background(if (agent.editable) accentBg else colors.stratumRaised)
                                .padding(horizontal = 8.dp, vertical = 2.dp),
                        ) {
                            Text(
                                text = scopeLabel,
                                style = type.monoMicro,
                                color = if (agent.editable) accentFg else colors.inkSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Text(
                        text = "@${agent.effectiveSlug}",
                        style = type.monoMicro,
                        color = colors.inkMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Box {
                IconButton(
                    onClick = { menuExpanded = true },
                    enabled = !isMutating,
                    modifier = Modifier.defaultMinSize(
                        minWidth = spacing.touchFloor,
                        minHeight = spacing.touchFloor,
                    ),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MoreVert,
                        contentDescription = "Agent actions for ${agent.friendlyName}",
                        tint = colors.inkSecondary,
                    )
                }
                ExpressiveDropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                ) {
                    DropdownMenuItem(
                        text = { Text("Start chat with agent", style = type.bodyCompact, color = colors.signalCyan) },
                        onClick = {
                            menuExpanded = false
                            onStartChat(agent)
                        },
                    )
                    if (agent.editable) {
                        DropdownMenuItem(
                            text = { Text("Edit in Agent Studio", style = type.bodyCompact, color = colors.inkPrimary) },
                            onClick = {
                                menuExpanded = false
                                onEdit(agent)
                            },
                        )
                    }
                    DropdownMenuItem(
                        text = { Text("Duplicate as new agent", style = type.bodyCompact, color = colors.inkPrimary) },
                        onClick = {
                            menuExpanded = false
                            onDuplicate(agent)
                        },
                    )
                    if (agent.editable) {
                        DropdownMenuItem(
                            text = { Text("Delete agent", style = type.bodyCompact, color = colors.signalCrimson) },
                            onClick = {
                                menuExpanded = false
                                onDelete(agent)
                            },
                        )
                    }
                }
            }
        }

        val summary = agent.goal.ifBlank { agent.description }
        if (summary.isNotBlank()) {
            Text(
                text = summary,
                style = type.bodyCompact,
                color = colors.inkSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(end = spacing.sm),
            )
        }

        val chips = buildList {
            agent.workspace?.takeIf { it.isNotBlank() }?.let { add(basenameOfPath(it)) }
            if (agent.skills.isNotEmpty()) add("${agent.skills.size} skill${if (agent.skills.size == 1) "" else "s"}")
            if (agent.rules.isNotEmpty()) add("${agent.rules.size} rule${if (agent.rules.size == 1) "" else "s"}")
            if (agent.mcpServers.isNotEmpty()) add("${agent.mcpServers.size} MCP")
            if (agent.defaultSandbox) add("Sandbox")
            agent.defaultModel?.takeIf { it.isNotBlank() }?.let { add(formatModelDisplayName(it)) }
        }
        if (chips.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.padding(end = spacing.sm),
            ) {
                chips.forEach { chip ->
                    Box(
                        modifier = Modifier
                            .clip(shapes.pill)
                            .background(colors.stratumRaised)
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                    ) {
                        Text(chip, style = type.monoMicro, color = colors.inkSecondary)
                    }
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(end = spacing.xs),
            horizontalArrangement = Arrangement.spacedBy(spacing.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Button(
                onClick = { onStartChat(agent) },
                enabled = !isMutating,
                shape = shapes.pill,
                colors = ButtonDefaults.buttonColors(
                    containerColor = accentBg,
                    contentColor = accentFg,
                    disabledContainerColor = colors.stratumRaised,
                    disabledContentColor = colors.inkMuted,
                ),
                elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                modifier = Modifier.defaultMinSize(minHeight = spacing.touchFloor),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.Chat,
                    contentDescription = null,
                    modifier = Modifier.size(15.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text("Start chat", style = type.labelSmallUi)
            }
            if (agent.editable) {
                Button(
                    onClick = { onEdit(agent) },
                    enabled = !isMutating,
                    shape = shapes.pill,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.stratumRaised,
                        contentColor = colors.inkPrimary,
                        disabledContainerColor = colors.stratumWell,
                        disabledContentColor = colors.inkMuted,
                    ),
                    elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    modifier = Modifier.defaultMinSize(minHeight = spacing.touchFloor),
                ) {
                    Text("Edit", style = type.labelSmallUi)
                }
            }
        }
    }
}

// ── Tab 4: System (Preferences, Notifications, Default Model, Hosts) ────────

@Composable
private fun SystemSettingsTabContent(
    previewFeaturesEnabled: Boolean,
    promptCompletionEnabled: Boolean,
    cliSettings: CliSettingsValuesDto,
    keepaliveEnabled: Boolean,
    chatListDensity: ChatListDensity,
    appTheme: AppTheme,
    notificationPermissionGranted: Boolean,
    availableModels: List<EcosystemModelItemDto>,
    defaultModelId: String?,
    gatewayDefaultModel: String?,
    gatewayDefaultThoughtLevel: String?,
    hosts: List<CachedHost>,
    activeHost: CachedHost?,
    isExpanded: Boolean,
    isMutating: Boolean,
    onToggleSetting: (key: String, enabled: Boolean) -> Unit,
    onToggleCliBool: (key: String, enabled: Boolean) -> Unit,
    onSelectCliEnum: (key: String, value: String) -> Unit,
    onSetKeepalive: (Boolean) -> Unit,
    onSelectChatListDensity: (ChatListDensity) -> Unit,
    onSelectAppTheme: (AppTheme) -> Unit,
    onOpenNotificationSettings: () -> Unit,
    onSetDefaultModel: (model: String, thoughtLevel: String?) -> Unit,
    onSelectHost: (String) -> Unit,
    onReverifyHost: (CachedHost) -> Unit,
    onAddNewHost: () -> Unit,
    onRequestDeleteHost: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = GravityWellTheme.spacing

    if (isExpanded) {
        Column(
            modifier = modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(spacing.md),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(spacing.md),
                verticalAlignment = Alignment.Top,
            ) {
                DefaultModelPanel(
                    availableModels = availableModels,
                    defaultModelId = defaultModelId,
                    gatewayDefaultModel = gatewayDefaultModel,
                    gatewayDefaultThoughtLevel = gatewayDefaultThoughtLevel,
                    isMutating = isMutating,
                    onSetDefaultModel = onSetDefaultModel,
                    modifier = Modifier.weight(1f),
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(spacing.md),
                ) {
                    KeepaliveAndNotificationsPanel(
                        keepaliveEnabled = keepaliveEnabled,
                        notificationPermissionGranted = notificationPermissionGranted,
                        onSetKeepalive = onSetKeepalive,
                        onOpenNotificationSettings = onOpenNotificationSettings,
                    )
                    AppThemePanel(
                        selectedTheme = appTheme,
                        onSelectTheme = onSelectAppTheme,
                    )
                    ChatDensityPanel(
                        density = chatListDensity,
                        onSelectDensity = onSelectChatListDensity,
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(spacing.md),
                verticalAlignment = Alignment.Top,
            ) {
                AntigravityCliSettingsPanel(
                    cliSettings = cliSettings,
                    isMutating = isMutating,
                    onToggleBool = onToggleCliBool,
                    onSelectEnum = onSelectCliEnum,
                    previewFeaturesEnabled = previewFeaturesEnabled,
                    promptCompletionEnabled = promptCompletionEnabled,
                    onToggleAllowlistedSetting = onToggleSetting,
                    modifier = Modifier.weight(1f),
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(spacing.md),
                ) {
                    HostManagerPanel(
                        hosts = hosts,
                        activeHost = activeHost,
                        onSelectHost = onSelectHost,
                        onReverifyHost = onReverifyHost,
                        onAddNewHost = onAddNewHost,
                        onRequestDeleteHost = onRequestDeleteHost,
                    )
                    AppUpdatesPanel()
                }
            }
        }
    } else {
        Column(
            modifier = modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(spacing.md),
        ) {
            DefaultModelPanel(
                availableModels = availableModels,
                defaultModelId = defaultModelId,
                gatewayDefaultModel = gatewayDefaultModel,
                gatewayDefaultThoughtLevel = gatewayDefaultThoughtLevel,
                isMutating = isMutating,
                onSetDefaultModel = onSetDefaultModel,
            )
            AppThemePanel(
                selectedTheme = appTheme,
                onSelectTheme = onSelectAppTheme,
            )
            ChatDensityPanel(
                density = chatListDensity,
                onSelectDensity = onSelectChatListDensity,
            )
            KeepaliveAndNotificationsPanel(
                keepaliveEnabled = keepaliveEnabled,
                notificationPermissionGranted = notificationPermissionGranted,
                onSetKeepalive = onSetKeepalive,
                onOpenNotificationSettings = onOpenNotificationSettings,
            )
            AntigravityCliSettingsPanel(
                cliSettings = cliSettings,
                isMutating = isMutating,
                onToggleBool = onToggleCliBool,
                onSelectEnum = onSelectCliEnum,
                previewFeaturesEnabled = previewFeaturesEnabled,
                promptCompletionEnabled = promptCompletionEnabled,
                onToggleAllowlistedSetting = onToggleSetting,
            )
            HostManagerPanel(
                hosts = hosts,
                activeHost = activeHost,
                onSelectHost = onSelectHost,
                onReverifyHost = onReverifyHost,
                onAddNewHost = onAddNewHost,
                onRequestDeleteHost = onRequestDeleteHost,
            )
            AppUpdatesPanel()
        }
    }
}

@Composable
private fun AppThemePanel(
    selectedTheme: AppTheme,
    onSelectTheme: (AppTheme) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shapes.cardExpressive)
            .background(colors.stratumBase)
            .padding(spacing.lg),
        verticalArrangement = Arrangement.spacedBy(spacing.sm),
    ) {
        Text("Theme", style = type.titleBar, color = colors.inkPrimary)
        Text(
            text = "Switch between Gravity Well's dark instrument palette and the official Google Antigravity desktop aesthetic.",
            style = type.bodyCompact,
            color = colors.inkSecondary,
        )

        Column(verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
            AppTheme.entries.chunked(2).forEach { pair ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                ) {
                    pair.forEach { option ->
                        val selected = option == selectedTheme
                        val preview = option.colors()
                        val selectedRing = if (selected) {
                            Modifier.border(2.dp, colors.signalCyan, shapes.cardRow)
                        } else {
                            Modifier
                        }
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = spacing.touchFloor)
                                .clip(shapes.cardRow)
                                .background(if (selected) colors.signalCyanDim else colors.stratumRaised)
                                .then(selectedRing)
                                .clickable(role = Role.RadioButton) { onSelectTheme(option) }
                                .padding(spacing.sm),
                            verticalArrangement = Arrangement.spacedBy(spacing.xs),
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(54.dp)
                                    .clip(shapes.compactRow)
                                    .background(preview.chassisVoid)
                                    .padding(8.dp),
                                verticalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(width = 20.dp, height = 6.dp)
                                            .clip(shapes.pill)
                                            .background(preview.signalCyan),
                                    )
                                    Box(
                                        modifier = Modifier
                                            .size(6.dp)
                                            .clip(shapes.pill)
                                            .background(preview.inkMuted),
                                    )
                                }
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth(0.85f)
                                            .height(10.dp)
                                            .clip(shapes.inlineCode)
                                            .background(preview.stratumBase),
                                    )
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth(0.6f)
                                            .height(10.dp)
                                            .clip(shapes.inlineCode)
                                            .background(preview.stratumRaised),
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = option.label,
                                    style = type.labelUi,
                                    color = if (selected) colors.signalCyan else colors.inkPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                if (selected) {
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Icon(
                                        imageVector = Icons.Rounded.CheckCircle,
                                        contentDescription = "Active theme",
                                        tint = colors.signalCyan,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }
                            Text(
                                text = option.description,
                                style = type.labelSmallUi,
                                color = colors.inkSecondary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 2.dp),
                            )
                        }
                    }
                    if (pair.size == 1) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun ChatDensityPanel(
    density: ChatListDensity,
    onSelectDensity: (ChatListDensity) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shapes.cardRow)
            .background(colors.stratumBase)
            .padding(spacing.lg),
        verticalArrangement = Arrangement.spacedBy(spacing.sm),
    ) {
        Text("Chats density", style = type.titleBar, color = colors.inkPrimary)
        Text(
            text = "Choose how much detail each chat row shows on the Chats screen.",
            style = type.bodyCompact,
            color = colors.inkSecondary,
        )

        ExpressiveConnectedSegmentedBar(
            options = ChatListDensity.entries,
            selected = density,
            label = { it.label },
            onSelect = onSelectDensity,
            unselectedContainerColor = colors.stratumRaised,
        )

        Text(
            text = "${density.label}: ${density.description}.",
            style = type.labelSmallUi,
            color = colors.inkMuted,
        )
    }
}

@Composable
private fun SettingSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val spacing = GravityWellTheme.spacing

    Row(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = spacing.touchFloor),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = type.labelUi, color = colors.inkPrimary)
            Text(subtitle, style = type.bodyCompact, color = colors.inkSecondary)
        }
        Spacer(modifier = Modifier.width(spacing.sm))
        Box(
            modifier = Modifier.defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor),
            contentAlignment = Alignment.CenterEnd,
        ) {
            Switch(
                checked = checked,
                enabled = enabled,
                onCheckedChange = onCheckedChange,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = colors.inkInverse,
                    checkedTrackColor = colors.signalCyan,
                    uncheckedThumbColor = colors.inkSecondary,
                    uncheckedTrackColor = colors.stratumRaised,
                ),
            )
        }
    }
}

@Composable
private fun KeepaliveAndNotificationsPanel(
    keepaliveEnabled: Boolean,
    notificationPermissionGranted: Boolean,
    onSetKeepalive: (Boolean) -> Unit,
    onOpenNotificationSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shapes.cardRow)
            .background(colors.stratumBase)
            .padding(spacing.lg),
        verticalArrangement = Arrangement.spacedBy(spacing.sm),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Background alerts", style = type.titleBar, color = colors.inkPrimary)
            Box(
                modifier = Modifier
                    .clip(shapes.pill)
                    .background(if (notificationPermissionGranted) colors.signalEmeraldDim else colors.signalAmberDim)
                    .padding(horizontal = 10.dp, vertical = 3.dp),
            ) {
                Text(
                    text = if (notificationPermissionGranted) "Allowed" else "Off",
                    style = type.labelSmallUi,
                    color = if (notificationPermissionGranted) colors.signalEmerald else colors.signalAmber,
                )
            }
        }

        SettingSwitchRow(
            title = "Keep connection alive",
            subtitle = "Stay connected in the background for live approval alerts. Turning off stops background sync immediately.",
            checked = keepaliveEnabled,
            enabled = true,
            onCheckedChange = onSetKeepalive,
        )

        Button(
            onClick = onOpenNotificationSettings,
            shape = shapes.pill,
            colors = ButtonDefaults.buttonColors(
                containerColor = colors.stratumRaised,
                contentColor = colors.inkPrimary,
            ),
            elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = spacing.touchFloor),
        ) {
            Icon(
                imageVector = Icons.Rounded.Notifications,
                contentDescription = null,
                tint = colors.signalCyan,
                modifier = Modifier.size(16.dp),
            )
            Spacer(modifier = Modifier.width(spacing.xs))
            Text(
                text = "System notification settings",
                style = type.labelUi,
                color = colors.inkPrimary,
            )
        }
    }
}

@Composable
private fun DefaultModelPanel(
    availableModels: List<EcosystemModelItemDto>,
    defaultModelId: String?,
    gatewayDefaultModel: String?,
    gatewayDefaultThoughtLevel: String?,
    isMutating: Boolean,
    onSetDefaultModel: (model: String, thoughtLevel: String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing

    val families = remember(availableModels, defaultModelId, gatewayDefaultModel) {
        buildList {
            availableModels.map { it.family.ifBlank { it.modelId } }.forEach { add(it) }
            if (!gatewayDefaultModel.isNullOrBlank()) add(gatewayDefaultModel)
            if (!defaultModelId.isNullOrBlank()) add(defaultModelId)
            if (isEmpty()) {
                addAll(listOf("gemini-4-neon", "gemini-helium", "claude-sonnet-5-5"))
            }
        }.distinct()
    }
    val activeFamily = gatewayDefaultModel ?: defaultModelId ?: families.firstOrNull().orEmpty()
    val activeThought = gatewayDefaultThoughtLevel ?: "high"

    val thoughtOptions = listOf(
        "low" to "Low",
        "medium" to "Med",
        "high" to "High",
        "xhigh" to "XHigh",
    )

    val shownFamilies = families.take(6)
    val selectedThoughtOption = thoughtOptions.firstOrNull { it.first == activeThought.lowercase() } ?: thoughtOptions[2]

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shapes.cardExpressive)
            .background(colors.stratumBase)
            .padding(spacing.lg),
        verticalArrangement = Arrangement.spacedBy(spacing.sm),
    ) {
        Text("Default model", style = type.titleBar, color = colors.inkPrimary)
        Text(
            text = "Used automatically when starting new chats.",
            style = type.bodyCompact,
            color = colors.inkSecondary,
        )

        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            shownFamilies.forEachIndexed { index, fam ->
                val selected = fam == activeFamily
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = spacing.touchFloor)
                        .clip(
                            groupedItemShape(
                                index = index,
                                count = shownFamilies.size,
                                outerRadius = 18.dp,
                                innerRadius = 6.dp,
                            ),
                        )
                        .background(if (selected) colors.signalCyanDim else colors.stratumRaised)
                        .clickable(enabled = !isMutating) { onSetDefaultModel(fam, activeThought) }
                        .padding(horizontal = spacing.md),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = formatModelDisplayName(fam),
                        style = type.bodyCompact,
                        color = if (selected) colors.signalCyan else colors.inkPrimary,
                    )
                    if (selected) {
                        Text("Default", style = type.labelSmallUi, color = colors.signalCyan)
                    }
                }
            }
        }

        ExpressiveConnectedSegmentedBar(
            options = thoughtOptions,
            selected = selectedThoughtOption,
            label = { it.second },
            enabled = !isMutating && activeFamily.isNotBlank(),
            unselectedContainerColor = colors.stratumRaised,
            onSelect = { (lvl, _) -> onSetDefaultModel(activeFamily, lvl) },
        )
    }
}

@Composable
private fun HostManagerPanel(
    hosts: List<CachedHost>,
    activeHost: CachedHost?,
    onSelectHost: (String) -> Unit,
    onReverifyHost: (CachedHost) -> Unit,
    onAddNewHost: () -> Unit,
    onRequestDeleteHost: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shapes.cardExpressive)
            .background(colors.stratumBase)
            .padding(spacing.lg),
        verticalArrangement = Arrangement.spacedBy(spacing.sm),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Connected hosts (${hosts.size})", style = type.titleBar, color = colors.inkPrimary)
            Button(
                onClick = onAddNewHost,
                shape = shapes.pill,
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.signalCyanDim,
                    contentColor = colors.signalCyan,
                ),
                elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                modifier = Modifier.defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor),
            ) {
                Icon(imageVector = Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(spacing.xs))
                Text("Add host", style = type.labelUi)
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            hosts.forEachIndexed { index, host ->
                val isActive = host.hostId == activeHost?.hostId
                var hostMenuExpanded by remember(host.hostId) { mutableStateOf(false) }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(
                            groupedItemShape(
                                index = index,
                                count = hosts.size,
                                outerRadius = 18.dp,
                                innerRadius = 6.dp,
                            ),
                        )
                        .background(if (isActive) colors.signalCyanDim else colors.stratumRaised)
                        .padding(start = spacing.md, end = spacing.xs, top = spacing.sm, bottom = spacing.sm),
                    verticalArrangement = Arrangement.spacedBy(spacing.xs),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${host.label} · v${host.agyVersion ?: "unknown"}",
                                style = type.labelUi,
                                color = colors.inkPrimary,
                            )
                            Text(
                                text = host.baseUrl,
                                style = type.monoMicro,
                                color = colors.inkSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (isActive) {
                                Box(
                                    modifier = Modifier
                                        .clip(shapes.pill)
                                        .background(colors.signalEmeraldDim)
                                        .padding(horizontal = 8.dp, vertical = 3.dp),
                                ) {
                                    Text("Active", style = type.labelSmallUi, color = colors.signalEmerald)
                                }
                            } else {
                                Button(
                                    onClick = { onSelectHost(host.hostId) },
                                    shape = shapes.pill,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = colors.signalCyanDim,
                                        contentColor = colors.signalCyan,
                                    ),
                                    elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                                    modifier = Modifier.defaultMinSize(
                                        minWidth = spacing.touchFloor,
                                        minHeight = spacing.touchFloor,
                                    ),
                                ) {
                                    Text("Switch", style = type.labelSmallUi)
                                }
                            }
                            Box {
                                IconButton(
                                    onClick = { hostMenuExpanded = true },
                                    modifier = Modifier.defaultMinSize(
                                        minWidth = spacing.touchFloor,
                                        minHeight = spacing.touchFloor,
                                    ),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.MoreVert,
                                        contentDescription = "Host actions for ${host.label}",
                                        tint = colors.inkSecondary,
                                    )
                                }
                                ExpressiveDropdownMenu(
                                    expanded = hostMenuExpanded,
                                    onDismissRequest = { hostMenuExpanded = false },
                                ) {
                                    DropdownMenuItem(
                                        text = { Text("Re-verify host", style = type.bodyCompact, color = colors.inkPrimary) },
                                        onClick = {
                                            hostMenuExpanded = false
                                            onReverifyHost(host)
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Remove host", style = type.bodyCompact, color = colors.signalCrimson) },
                                        onClick = {
                                            hostMenuExpanded = false
                                            onRequestDeleteHost(host.hostId)
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AppUpdatesPanel(
    modifier: Modifier = Modifier,
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val updater = remember { AppUpdateManager() }

    var isChecking by remember { mutableStateOf(false) }
    var isDownloading by remember { mutableStateOf(false) }
    var downloadProgress by remember { mutableStateOf<Float?>(null) }
    var availableUpdate by remember { mutableStateOf<AvailableAppUpdate?>(null) }
    var verifiedApkFile by remember { mutableStateOf<File?>(null) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var isStatusError by remember { mutableStateOf(false) }
    var isUpToDate by remember { mutableStateOf(false) }

    fun triggerInstall(apk: File) {
        when (val res = updater.launchApkInstaller(context, apk)) {
            is AppUpdateInstallResult.LaunchedInstaller -> {
                statusMessage = "SHA-256 verified. Follow Android's installer prompt to finish updating."
                isStatusError = false
            }
            is AppUpdateInstallResult.NeedsUnknownSourcesPermission -> {
                statusMessage = "Enable \"Allow from this source\" for Gravity Well, then tap Install verified APK."
                isStatusError = false
            }
            is AppUpdateInstallResult.Error -> {
                statusMessage = res.message
                isStatusError = true
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shapes.cardRow)
            .background(colors.stratumBase)
            .padding(spacing.lg),
        verticalArrangement = Arrangement.spacedBy(spacing.sm),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("App updates", style = type.titleBar, color = colors.inkPrimary)
                Text(
                    text = "Installed v${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE})",
                    style = type.monoMicro,
                    color = colors.inkSecondary,
                )
            }
            if (isUpToDate) {
                Box(
                    modifier = Modifier
                        .clip(shapes.pill)
                        .background(colors.signalEmeraldDim)
                        .padding(horizontal = 10.dp, vertical = 3.dp),
                ) {
                    Text("Up to date", style = type.labelSmallUi, color = colors.signalEmerald)
                }
            }
        }

        Text(
            text = "Checks GitHub Releases and verifies the published SHA-256 checksum before launching the Android package installer.",
            style = type.bodyCompact,
            color = colors.inkSecondary,
        )

        val update = availableUpdate
        if (update != null) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(shapes.compactRow)
                    .background(colors.signalCyanDim)
                    .padding(spacing.md),
                verticalArrangement = Arrangement.spacedBy(spacing.xs),
            ) {
                val sizeLabel = AppUpdateManager.formatMegabytes(update.apkSizeBytes)
                Text(
                    text = buildString {
                        append("Update available: ")
                        append(update.tagName)
                        if (sizeLabel.isNotBlank()) {
                            append(" · ")
                            append(sizeLabel)
                        }
                    },
                    style = type.labelUi,
                    color = colors.signalCyan,
                )
                if (update.releaseNotes.isNotBlank()) {
                    Text(
                        text = update.releaseNotes,
                        style = type.bodyCompact,
                        color = colors.inkPrimary,
                        maxLines = 6,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                if (isDownloading) {
                    val progress = downloadProgress
                    if (progress != null) {
                        LinearProgressIndicator(
                            progress = { progress },
                            modifier = Modifier.fillMaxWidth(),
                            color = colors.signalCyan,
                            trackColor = colors.stratumRaised,
                        )
                    } else {
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth(),
                            color = colors.signalCyan,
                            trackColor = colors.stratumRaised,
                        )
                    }
                }

                val readyFile = verifiedApkFile?.takeIf { it.isFile }
                Button(
                    onClick = {
                        if (readyFile != null) {
                            triggerInstall(readyFile)
                        } else {
                            scope.launch {
                                isDownloading = true
                                downloadProgress = 0f
                                statusMessage = "Downloading APK and verifying SHA-256 checksum..."
                                isStatusError = false
                                val res = updater.downloadAndVerifyApk(
                                    cacheDir = context.cacheDir,
                                    update = update,
                                    onProgress = { pct -> downloadProgress = pct },
                                )
                                isDownloading = false
                                res.fold(
                                    onSuccess = { file ->
                                        verifiedApkFile = file
                                        triggerInstall(file)
                                    },
                                    onFailure = { err ->
                                        verifiedApkFile = null
                                        statusMessage = err.message ?: "Download or SHA-256 verification failed."
                                        isStatusError = true
                                    },
                                )
                            }
                        }
                    },
                    enabled = !isDownloading && !isChecking,
                    shape = shapes.pill,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.signalCyan,
                        contentColor = colors.inkInverse,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = spacing.touchFloor),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SystemUpdate,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(spacing.xs))
                    Text(
                        text = when {
                            isDownloading -> "Downloading & verifying..."
                            readyFile != null -> "Install verified APK"
                            else -> "Download & install ${update.tagName}"
                        },
                        style = type.labelUi,
                    )
                }
            }
        }

        if (statusMessage != null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(shapes.compactRow)
                    .background(if (isStatusError) colors.signalCrimsonDim else colors.stratumRaised)
                    .padding(spacing.sm),
            ) {
                Text(
                    text = statusMessage.orEmpty(),
                    style = type.bodyCompact,
                    color = if (isStatusError) colors.signalCrimson else colors.inkPrimary,
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(spacing.sm),
        ) {
            Button(
                onClick = {
                    scope.launch {
                        isChecking = true
                        isUpToDate = false
                        statusMessage = null
                        isStatusError = false
                        verifiedApkFile = null
                        when (val result = updater.checkForUpdate(BuildConfig.VERSION_NAME)) {
                            is AppUpdateCheckResult.UpdateAvailable -> {
                                availableUpdate = result.update
                            }
                            is AppUpdateCheckResult.UpToDate -> {
                                availableUpdate = null
                                isUpToDate = true
                                statusMessage = "You're on the latest release (v${result.latestVersion})."
                            }
                            is AppUpdateCheckResult.Error -> {
                                statusMessage = result.message
                                isStatusError = true
                            }
                        }
                        isChecking = false
                    }
                },
                enabled = !isChecking && !isDownloading,
                shape = shapes.pill,
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.signalCyanDim,
                    contentColor = colors.signalCyan,
                    disabledContainerColor = colors.stratumRaised,
                    disabledContentColor = colors.inkMuted,
                ),
                elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = spacing.touchFloor),
            ) {
                if (isChecking) {
                    ExpressiveLoadingSpinner(
                        size = 18.dp,
                        color = colors.signalCyan,
                    )
                    Spacer(modifier = Modifier.width(spacing.xs))
                    Text("Checking...", style = type.labelUi)
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(spacing.xs))
                    Text("Check for updates", style = type.labelUi)
                }
            }

            Button(
                onClick = {
                    runCatching {
                        val intent = Intent(
                            Intent.ACTION_VIEW,
                            Uri.parse(AppUpdateManager.GITHUB_RELEASES_PAGE_URL),
                        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        context.startActivity(intent)
                    }
                },
                shape = shapes.pill,
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.stratumRaised,
                    contentColor = colors.inkSecondary,
                ),
                elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                modifier = Modifier.defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                    contentDescription = "Open GitHub Releases",
                    modifier = Modifier.size(16.dp),
                )
            }
        }

        Text(
            text = "Also works with Obtainium: track github.com/jcrabapple/gravity-well for automatic sideload updates.",
            style = type.labelSmallUi,
            color = colors.inkMuted,
        )
    }
}
