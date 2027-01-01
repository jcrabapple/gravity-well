package us.snakepit.gravitywell.ui.hosts

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import us.snakepit.gravitywell.cache.CachedHost
import us.snakepit.gravitywell.net.CapabilitiesDto
import us.snakepit.gravitywell.net.VerificationLegId
import us.snakepit.gravitywell.net.VerificationLegState
import us.snakepit.gravitywell.net.VerificationLegStatus
import us.snakepit.gravitywell.net.WsConnectionState
import us.snakepit.gravitywell.theme.GravityWellTheme
import us.snakepit.gravitywell.ui.components.ExpressiveCircleIconButton
import us.snakepit.gravitywell.ui.components.ExpressiveLoadingSpinner
import us.snakepit.gravitywell.ui.components.gravityWellOutlinedTextFieldColors
import us.snakepit.gravitywell.ui.components.groupedItemShape

@Composable
fun HostOnboardingScreen(
    state: HostOnboardingUiState,
    onLabelChange: (String) -> Unit,
    onBaseUrlChange: (String) -> Unit,
    onTokenChange: (String) -> Unit,
    onToggleTokenVisibility: () -> Unit,
    onRunPreflight: () -> Unit,
    onSaveVerifiedHost: () -> Unit,
    modifier: Modifier = Modifier,
    onCancel: (() -> Unit)? = null,
    onScanPairingQr: (() -> Unit)? = null,
    onSubmitPairingUri: ((String) -> Unit)? = null,
    onConfirmExternalPairing: (() -> Unit)? = null,
    onDismissExternalPairing: (() -> Unit)? = null,
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing
    var showPastePairingDialog by remember { mutableStateOf(false) }
    var pairingUriDraft by remember { mutableStateOf("") }

    var showHostCommands by rememberSaveable { mutableStateOf(false) }
    val hasFailedLeg = state.legs.values.any { it.status == VerificationLegStatus.FAILED }
    var showCheckDetails by rememberSaveable { mutableStateOf(hasFailedLeg) }
    var showManualSetup by rememberSaveable(state.editingHostId) {
        mutableStateOf(state.editingHostId != null || state.urlValidationError != null)
    }

    LaunchedEffect(hasFailedLeg) {
        if (hasFailedLeg) {
            showCheckDetails = true
        }
    }

    LaunchedEffect(state.editingHostId, state.urlValidationError) {
        if (state.editingHostId != null || state.urlValidationError != null) {
            showManualSetup = true
        }
    }

    val fieldColors = gravityWellOutlinedTextFieldColors(
        containerColor = colors.stratumWell,
        errorBorderColor = colors.signalCrimson,
        cursorColor = colors.signalCyan,
        focusedLabelColor = colors.signalCyan,
        unfocusedLabelColor = colors.inkSecondary,
    )

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = colors.chassisVoid,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            Surface(
                color = colors.chassisVoid,
                tonalElevation = spacing.elevationZero,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding(),
                ) {
                    HorizontalDivider(
                        thickness = spacing.hairlineWidth,
                        color = colors.hairline,
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = spacing.xl, vertical = spacing.md),
                        verticalArrangement = Arrangement.spacedBy(spacing.sm),
                    ) {
                        if (state.saveError != null) {
                            DiagnosticNoticeBanner(
                                text = state.saveError,
                                bgColor = colors.signalCrimsonDim,
                                inkColor = colors.signalCrimson,
                            )
                        }
                        Button(
                            onClick = onSaveVerifiedHost,
                            enabled = state.canSaveVerifiedHost,
                            shape = shapes.pill,
                            elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = colors.signalEmerald,
                                contentColor = colors.inkInverse,
                                disabledContainerColor = colors.stratumRaised,
                                disabledContentColor = colors.inkMuted,
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = spacing.touchFloor),
                        ) {
                            Text("Save & connect", style = type.labelUi)
                        }
                    }
                }
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = spacing.xl, vertical = spacing.lg),
            verticalArrangement = Arrangement.spacedBy(spacing.md),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(spacing.md),
                    modifier = Modifier.weight(1f),
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(colors.signalCyanDim),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            tint = colors.signalCyan,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                    Column {
                        Text(
                            text = if (state.editingHostId != null) "Re-verify host" else "Connect to Antigravity",
                            style = type.headlineScreen,
                            color = colors.inkPrimary,
                        )
                        Text(
                            text = "Gravity Well gateway",
                            style = type.bodyCompact,
                            color = colors.inkSecondary,
                        )
                    }
                }
                if (onCancel != null) {
                    ExpressiveCircleIconButton(
                        icon = Icons.Rounded.Close,
                        contentDescription = "Close host setup",
                        onClick = onCancel,
                        contentColor = colors.inkSecondary,
                    )
                }
            }

            Text(
                text = if (state.editingHostId != null) {
                    "Review your gateway details and re-run the connection check before saving."
                } else {
                    "Pair your Android device with your Gravity Well host in seconds."
                },
                style = type.bodyCompact,
                color = colors.inkSecondary,
            )

            if (onScanPairingQr != null || onSubmitPairingUri != null) {
                val hostCommandsChevronRotation by animateFloatAsState(
                    targetValue = if (showHostCommands) 180f else 0f,
                    label = "hostCommandsChevron",
                )

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(shapes.cardExpressive)
                        .background(colors.stratumBase)
                        .border(BorderStroke(spacing.hairlineWidth, colors.hairline), shapes.cardExpressive)
                        .padding(spacing.lg),
                    verticalArrangement = Arrangement.spacedBy(spacing.md),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
                        Text(
                            text = "Quick Pair",
                            style = type.headlineSection,
                            color = colors.inkPrimary,
                        )
                        Text(
                            text = "Generate a one-time pairing QR code on your computer.",
                            style = type.bodyCompact,
                            color = colors.inkSecondary,
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                    ) {
                        if (onScanPairingQr != null) {
                            Button(
                                onClick = onScanPairingQr,
                                enabled = !state.isRedeemingPairing && !state.isRunningPreflight,
                                shape = shapes.pill,
                                elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = colors.signalCyan,
                                    contentColor = colors.inkInverse,
                                    disabledContainerColor = colors.stratumRaised,
                                    disabledContentColor = colors.inkMuted,
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .defaultMinSize(minHeight = spacing.touchFloor),
                            ) {
                                if (state.isRedeemingPairing) {
                                    ExpressiveLoadingSpinner(
                                        size = 18.dp,
                                        color = colors.inkInverse,
                                    )
                                    Spacer(modifier = Modifier.width(spacing.xs))
                                    Text("Pairing...", style = type.labelUi)
                                } else {
                                    Icon(
                                        imageVector = Icons.Rounded.QrCodeScanner,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(modifier = Modifier.width(spacing.xs))
                                    Text("Scan QR", style = type.labelUi)
                                }
                            }
                        }
                        if (onSubmitPairingUri != null) {
                            Button(
                                onClick = {
                                    pairingUriDraft = ""
                                    showPastePairingDialog = true
                                },
                                enabled = !state.isRedeemingPairing && !state.isRunningPreflight,
                                shape = shapes.pill,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = colors.stratumRaised,
                                    contentColor = colors.inkPrimary,
                                    disabledContainerColor = colors.stratumWell,
                                    disabledContentColor = colors.inkMuted,
                                ),
                                elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .defaultMinSize(minHeight = spacing.touchFloor),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Link,
                                    contentDescription = null,
                                    tint = colors.signalCyan,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(modifier = Modifier.width(spacing.xs))
                                Text("Paste link", style = type.labelUi)
                            }
                        }
                    }

                    if (state.pairingStatusMessage != null) {
                        DiagnosticNoticeBanner(
                            text = state.pairingStatusMessage,
                            bgColor = colors.signalCyanDim,
                            inkColor = colors.signalCyan,
                        )
                    }
                    if (state.pairingError != null) {
                        DiagnosticNoticeBanner(
                            text = state.pairingError,
                            bgColor = colors.signalCrimsonDim,
                            inkColor = colors.signalCrimson,
                        )
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
                        HorizontalDivider(
                            thickness = spacing.hairlineWidth,
                            color = colors.hairline,
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(shapes.sm)
                                .clickable { showHostCommands = !showHostCommands }
                                .defaultMinSize(minHeight = spacing.touchFloor)
                                .padding(vertical = spacing.xs),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = "Show host commands",
                                style = type.labelUi,
                                color = colors.inkSecondary,
                            )
                            Icon(
                                imageVector = Icons.Rounded.KeyboardArrowDown,
                                contentDescription = if (showHostCommands) "Hide host commands" else "Show host commands",
                                tint = colors.inkSecondary,
                                modifier = Modifier
                                    .size(20.dp)
                                    .rotate(hostCommandsChevronRotation),
                            )
                        }
                        AnimatedVisibility(visible = showHostCommands) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(shapes.compactRow)
                                    .background(colors.stratumWell)
                                    .border(BorderStroke(spacing.hairlineWidth, colors.hairline), shapes.compactRow)
                                    .padding(spacing.md),
                                verticalArrangement = Arrangement.spacedBy(spacing.xs),
                            ) {
                                Text(
                                    text = "Run either command on your computer to show a 5-minute single-use QR code:",
                                    style = type.labelSmallUi,
                                    color = colors.inkSecondary,
                                )
                                Text(
                                    text = "python -m gravity_well_gateway.pairing",
                                    style = type.monoCode,
                                    color = colors.signalCyan,
                                )
                                Text(
                                    text = "install_tui.py --pair",
                                    style = type.monoCode,
                                    color = colors.signalCyan,
                                )
                            }
                        }
                    }
                }
            }

            ConnectionStatusCard(
                state = state,
                expanded = showCheckDetails,
                onToggleExpanded = { showCheckDetails = !showCheckDetails },
            )

            ManualSetupCard(
                state = state,
                expanded = showManualSetup,
                onToggleExpanded = { showManualSetup = !showManualSetup },
                fieldColors = fieldColors,
                onLabelChange = onLabelChange,
                onBaseUrlChange = onBaseUrlChange,
                onTokenChange = onTokenChange,
                onToggleTokenVisibility = onToggleTokenVisibility,
                onRunPreflight = onRunPreflight,
            )

            Spacer(modifier = Modifier.height(spacing.xs))
        }
    }

    val pendingExternal = state.pendingExternalPairing
    if (pendingExternal != null && onConfirmExternalPairing != null && onDismissExternalPairing != null) {
        AlertDialog(
            onDismissRequest = onDismissExternalPairing,
            containerColor = colors.stratumRaised,
            shape = shapes.cardExpressive,
            title = {
                Text("Confirm pairing link", style = type.titleBar, color = colors.inkPrimary)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
                    Text(
                        text = "This pairing link was opened from outside Gravity Well. Only continue if you recognize and trust this gateway:",
                        style = type.bodyCompact,
                        color = colors.inkSecondary,
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(shapes.compactRow)
                            .background(colors.stratumWell)
                            .padding(spacing.sm),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (!pendingExternal.hostName.isNullOrBlank()) {
                            Text(
                                text = pendingExternal.hostName,
                                style = type.labelUi,
                                color = colors.inkPrimary,
                            )
                        }
                        Text(
                            text = pendingExternal.baseUrl,
                            style = type.monoCode,
                            color = colors.signalCyan,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = onConfirmExternalPairing) {
                    Text("Pair with host", style = type.labelUi, color = colors.signalCyan)
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissExternalPairing) {
                    Text("Cancel", style = type.labelUi, color = colors.inkSecondary)
                }
            },
        )
    }

    if (showPastePairingDialog && onSubmitPairingUri != null) {
        AlertDialog(
            onDismissRequest = { showPastePairingDialog = false },
            containerColor = colors.stratumRaised,
            shape = shapes.cardExpressive,
            title = {
                Text("Paste pairing link", style = type.titleBar, color = colors.inkPrimary)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
                    Text(
                        text = "Paste the gravitywell://pair?... URI printed below the QR code in your terminal.",
                        style = type.bodyCompact,
                        color = colors.inkSecondary,
                    )
                    OutlinedTextField(
                        value = pairingUriDraft,
                        onValueChange = { pairingUriDraft = it },
                        placeholder = {
                            Text(
                                text = "gravitywell://pair?url=...&code=gwp_...",
                                style = type.monoMicro,
                                color = colors.inkMuted,
                            )
                        },
                        textStyle = type.monoCode,
                        maxLines = 4,
                        shape = shapes.sm,
                        colors = fieldColors,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = pairingUriDraft.isNotBlank(),
                    onClick = {
                        val uri = pairingUriDraft.trim()
                        showPastePairingDialog = false
                        onSubmitPairingUri(uri)
                    },
                ) {
                    Text("Pair", style = type.labelUi, color = colors.signalCyan)
                }
            },
            dismissButton = {
                TextButton(onClick = { showPastePairingDialog = false }) {
                    Text("Cancel", style = type.labelUi, color = colors.inkSecondary)
                }
            },
        )
    }
}

@Composable
private fun ConnectionStatusCard(
    state: HostOnboardingUiState,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing

    val verifiedCount = VerificationLegId.entries.count {
        state.legs[it]?.status == VerificationLegStatus.VERIFIED
    }
    val failedLeg = VerificationLegId.entries.firstOrNull {
        state.legs[it]?.status == VerificationLegStatus.FAILED
    }
    val isRunning = state.isRunningPreflight ||
        state.legs.values.any { it.status == VerificationLegStatus.RUNNING }
    val hostDisplayName = state.label.trim()
        .ifEmpty { state.lastReport?.info?.hostname?.trim().orEmpty() }
        .ifEmpty { "gateway" }

    val summaryTitle = when {
        failedLeg != null -> "Connection check failed"
        state.isAllLegsVerified -> "Connected to $hostDisplayName"
        isRunning -> "Checking connection..."
        else -> "Connection not checked yet"
    }
    val summarySubtitle = when {
        failedLeg != null -> when (failedLeg) {
            VerificationLegId.REACHABILITY_TLS -> "Could not reach server or verify TLS"
            VerificationLegId.AUTH_CAPABILITIES -> "Authentication or capability check failed"
            VerificationLegId.WS_TICKET_HELLO -> "Live stream handshake failed"
        }
        state.isAllLegsVerified -> "All 3 connection checks passed"
        isRunning -> "$verifiedCount of 3 connection checks passed"
        else -> "3 checks run before saving to Keystore"
    }

    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        label = "connectionDetailsChevron",
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shapes.cardExpressive)
            .background(colors.stratumBase)
            .border(BorderStroke(spacing.hairlineWidth, colors.hairline), shapes.cardExpressive)
            .padding(horizontal = spacing.lg, vertical = spacing.md),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = spacing.touchFloor),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.md),
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(
                        when {
                            failedLeg != null -> colors.signalCrimsonDim
                            state.isAllLegsVerified -> colors.signalEmeraldDim
                            isRunning -> colors.signalCyanDim
                            else -> colors.stratumRaised
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                when {
                    failedLeg != null -> Icon(
                        imageVector = Icons.Rounded.ErrorOutline,
                        contentDescription = "Connection check failed",
                        tint = colors.signalCrimson,
                        modifier = Modifier.size(20.dp),
                    )
                    state.isAllLegsVerified -> Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = "Connected",
                        tint = colors.signalEmerald,
                        modifier = Modifier.size(20.dp),
                    )
                    isRunning -> ExpressiveLoadingSpinner(
                        size = 18.dp,
                        color = colors.signalCyan,
                    )
                    else -> Icon(
                        imageVector = Icons.Rounded.RadioButtonUnchecked,
                        contentDescription = "Not checked",
                        tint = colors.inkMuted,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = summaryTitle,
                    style = type.titleBar,
                    color = colors.inkPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = summarySubtitle,
                    style = type.labelSmallUi,
                    color = if (failedLeg != null) colors.signalCrimson else colors.inkSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Row(
                modifier = Modifier
                    .clip(shapes.pill)
                    .clickable(onClick = onToggleExpanded)
                    .defaultMinSize(minHeight = spacing.touchFloor)
                    .padding(horizontal = spacing.sm),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.xs),
            ) {
                Text(
                    text = "Details",
                    style = type.labelSmallUi,
                    color = colors.inkSecondary,
                )
                Icon(
                    imageVector = Icons.Rounded.KeyboardArrowDown,
                    contentDescription = if (expanded) "Hide connection details" else "Show connection details",
                    tint = colors.inkSecondary,
                    modifier = Modifier
                        .size(18.dp)
                        .rotate(chevronRotation),
                )
            }
        }

        AnimatedVisibility(visible = expanded) {
            Column(
                modifier = Modifier.padding(top = spacing.md),
                verticalArrangement = Arrangement.spacedBy(spacing.sm),
            ) {
                HorizontalDivider(
                    thickness = spacing.hairlineWidth,
                    color = colors.hairline,
                )
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    PreflightLegRow(
                        stepTitle = "1. Server & TLS",
                        endpointHint = "GET /api/health",
                        legState = state.legs[VerificationLegId.REACHABILITY_TLS]
                            ?: VerificationLegState(VerificationLegId.REACHABILITY_TLS),
                        capabilities = null,
                        shape = groupedItemShape(index = 0, count = 3, outerRadius = 16.dp, innerRadius = 6.dp),
                    )

                    PreflightLegRow(
                        stepTitle = "2. Authentication & capabilities",
                        endpointHint = "GET /api/info",
                        legState = state.legs[VerificationLegId.AUTH_CAPABILITIES]
                            ?: VerificationLegState(VerificationLegId.AUTH_CAPABILITIES),
                        capabilities = state.lastReport?.info?.capabilities,
                        shape = groupedItemShape(index = 1, count = 3, outerRadius = 16.dp, innerRadius = 6.dp),
                    )

                    PreflightLegRow(
                        stepTitle = "3. Live chat stream",
                        endpointHint = "POST /api/ws-ticket · WS /api/ws",
                        legState = state.legs[VerificationLegId.WS_TICKET_HELLO]
                            ?: VerificationLegState(VerificationLegId.WS_TICKET_HELLO),
                        capabilities = null,
                        shape = groupedItemShape(index = 2, count = 3, outerRadius = 16.dp, innerRadius = 6.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun ManualSetupCard(
    state: HostOnboardingUiState,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    fieldColors: androidx.compose.material3.TextFieldColors,
    onLabelChange: (String) -> Unit,
    onBaseUrlChange: (String) -> Unit,
    onTokenChange: (String) -> Unit,
    onToggleTokenVisibility: () -> Unit,
    onRunPreflight: () -> Unit,
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing

    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        label = "manualSetupChevron",
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shapes.cardExpressive)
            .background(colors.stratumBase)
            .border(BorderStroke(spacing.hairlineWidth, colors.hairline), shapes.cardExpressive)
            .padding(horizontal = spacing.lg, vertical = spacing.md),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shapes.sm)
                .clickable(onClick = onToggleExpanded)
                .defaultMinSize(minHeight = spacing.touchFloor),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = "Connect manually",
                    style = type.titleBar,
                    color = colors.inkPrimary,
                )
                Text(
                    text = "Use gateway URL and access token",
                    style = type.labelSmallUi,
                    color = colors.inkSecondary,
                )
            }
            Icon(
                imageVector = Icons.Rounded.KeyboardArrowDown,
                contentDescription = if (expanded) "Collapse manual setup" else "Expand manual setup",
                tint = colors.inkSecondary,
                modifier = Modifier
                    .size(22.dp)
                    .rotate(chevronRotation),
            )
        }

        AnimatedVisibility(visible = expanded) {
            Column(
                modifier = Modifier.padding(top = spacing.md),
                verticalArrangement = Arrangement.spacedBy(spacing.md),
            ) {
                HorizontalDivider(
                    thickness = spacing.hairlineWidth,
                    color = colors.hairline,
                )

                OutlinedTextField(
                    value = state.label,
                    onValueChange = onLabelChange,
                    label = { Text("Host name (optional)", style = type.labelSmallUi) },
                    placeholder = { Text("aurora", style = type.bodyProse, color = colors.inkMuted) },
                    textStyle = type.bodyProse,
                    singleLine = true,
                    shape = shapes.sm,
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth(),
                )

                OutlinedTextField(
                    value = state.baseUrl,
                    onValueChange = onBaseUrlChange,
                    label = { Text("Gateway URL", style = type.labelSmallUi) },
                    placeholder = { Text("https://aurora.tailnet.ts.net:9340", style = type.monoCode, color = colors.inkMuted) },
                    textStyle = type.monoCode,
                    singleLine = true,
                    isError = state.urlValidationError != null,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Uri,
                        capitalization = KeyboardCapitalization.None,
                        autoCorrectEnabled = false,
                    ),
                    shape = shapes.sm,
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth(),
                )

                if (state.urlValidationError != null) {
                    DiagnosticNoticeBanner(
                        text = state.urlValidationError,
                        bgColor = colors.signalCrimsonDim,
                        inkColor = colors.signalCrimson,
                    )
                } else if (state.showDebugCleartextWarning) {
                    DiagnosticNoticeBanner(
                        text = "Debug HTTP mode — use only on trusted local networks.",
                        bgColor = colors.signalAmberDim,
                        inkColor = colors.signalAmber,
                    )
                }

                OutlinedTextField(
                    value = state.bearerToken,
                    onValueChange = onTokenChange,
                    label = { Text("Access token", style = type.labelSmallUi) },
                    placeholder = { Text("Paste GRAVITY_WELL_TOKEN", style = type.monoCode, color = colors.inkMuted) },
                    textStyle = type.monoCode,
                    singleLine = true,
                    visualTransformation = if (state.isTokenVisible) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        capitalization = KeyboardCapitalization.None,
                        autoCorrectEnabled = false,
                    ),
                    trailingIcon = {
                        IconButton(
                            onClick = onToggleTokenVisibility,
                            modifier = Modifier.defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor),
                        ) {
                            Icon(
                                imageVector = if (state.isTokenVisible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                contentDescription = if (state.isTokenVisible) "Hide token" else "Show token",
                                tint = colors.inkSecondary,
                            )
                        }
                    },
                    shape = shapes.sm,
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth(),
                )

                Button(
                    onClick = onRunPreflight,
                    enabled = !state.isRunningPreflight && state.baseUrl.isNotBlank(),
                    shape = shapes.pill,
                    elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.signalCyanDim,
                        contentColor = colors.signalCyan,
                        disabledContainerColor = colors.stratumRaised,
                        disabledContentColor = colors.inkMuted,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = spacing.touchFloor),
                ) {
                    if (state.isRunningPreflight) {
                        ExpressiveLoadingSpinner(
                            size = 18.dp,
                            color = colors.signalCyan,
                        )
                        Spacer(modifier = Modifier.width(spacing.sm))
                        Text("Checking connection...", style = type.labelUi)
                    } else {
                        Text("Test connection", style = type.labelUi)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PreflightLegRow(
    stepTitle: String,
    endpointHint: String,
    legState: VerificationLegState,
    capabilities: CapabilitiesDto?,
    shape: Shape = GravityWellTheme.shapes.cardRow,
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing

    val statusColor = when (legState.status) {
        VerificationLegStatus.NOT_RUN -> colors.inkMuted
        VerificationLegStatus.RUNNING -> colors.signalCyan
        VerificationLegStatus.VERIFIED -> colors.signalEmerald
        VerificationLegStatus.FAILED -> colors.signalCrimson
    }

    val statusText = when (legState.status) {
        VerificationLegStatus.NOT_RUN -> "Waiting"
        VerificationLegStatus.RUNNING -> "Checking..."
        VerificationLegStatus.VERIFIED -> "Verified"
        VerificationLegStatus.FAILED -> "Failed"
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.stratumWell)
            .padding(spacing.md),
        verticalArrangement = Arrangement.spacedBy(spacing.xs),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = stepTitle,
                style = type.labelUi,
                color = colors.inkPrimary,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (legState.latencyMs != null) {
                    Text(
                        text = "${legState.latencyMs} ms",
                        style = type.monoMicro,
                        color = colors.inkMuted,
                    )
                }
                when (legState.status) {
                    VerificationLegStatus.VERIFIED -> Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = "Verified",
                        tint = colors.signalEmerald,
                        modifier = Modifier.size(16.dp),
                    )
                    VerificationLegStatus.FAILED -> Icon(
                        imageVector = Icons.Rounded.ErrorOutline,
                        contentDescription = "Failed",
                        tint = colors.signalCrimson,
                        modifier = Modifier.size(16.dp),
                    )
                    VerificationLegStatus.RUNNING -> ExpressiveLoadingSpinner(
                        size = 16.dp,
                        color = colors.signalCyan,
                    )
                    VerificationLegStatus.NOT_RUN -> Unit
                }
                Text(
                    text = statusText,
                    style = type.labelSmallUi,
                    color = statusColor,
                )
            }
        }

        Text(
            text = endpointHint,
            style = type.monoMicro,
            color = colors.inkMuted,
        )

        if (!legState.summary.isNullOrBlank()) {
            Text(
                text = legState.summary,
                style = type.bodyCompact,
                color = colors.inkSecondary,
            )
        }

        if (legState.status == VerificationLegStatus.VERIFIED && capabilities != null) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(spacing.xs),
                verticalArrangement = Arrangement.spacedBy(spacing.xs),
            ) {
                CapabilityChip("Resume", capabilities.resumeSession)
                CapabilityChip("History", capabilities.loadSession)
                CapabilityChip("Questions", capabilities.elicitation)
                CapabilityChip("Rename", capabilities.gatewayTitleOverride)
                CapabilityChip(
                    label = if (capabilities.fork) "Fork" else "Fork unavailable",
                    supported = capabilities.fork,
                )
            }
        }

        if (legState.status == VerificationLegStatus.FAILED) {
            val diagStatus = legState.errorStatus?.toString() ?: "IO"
            val diagCode = legState.errorCode ?: "error"
            val diagMsg = legState.errorMessage ?: "Connection check failed"
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(shapes.compactRow)
                    .background(colors.signalCrimsonDim)
                    .padding(spacing.sm),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = "$diagStatus · $diagCode",
                    style = type.monoCode,
                    color = colors.signalCrimson,
                )
                Text(
                    text = diagMsg,
                    style = type.bodyCompact,
                    color = colors.inkPrimary,
                )
            }
        }
    }
}

@Composable
private fun CapabilityChip(
    label: String,
    supported: Boolean,
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes

    Box(
        modifier = Modifier
            .clip(shapes.pill)
            .background(if (supported) colors.signalEmeraldDim else colors.stratumRaised)
            .padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
        Text(
            text = label,
            style = type.labelSmallUi,
            color = if (supported) colors.signalEmerald else colors.inkMuted,
        )
    }
}

@Composable
private fun DiagnosticNoticeBanner(
    text: String,
    bgColor: Color,
    inkColor: Color,
) {
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shapes.compactRow)
            .background(bgColor)
            .padding(spacing.md),
    ) {
        Text(
            text = text,
            style = type.bodyCompact,
            color = inkColor,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HostSwitcherSheet(
    hosts: List<CachedHost>,
    activeHostId: String?,
    wsState: WsConnectionState = WsConnectionState.Disconnected,
    onSelectHost: (String) -> Unit,
    onReverifyHost: (CachedHost) -> Unit,
    onDeleteHost: (String) -> Unit,
    onAddNewHost: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = colors.stratumBase,
        contentColor = colors.inkPrimary,
        tonalElevation = spacing.elevationZero,
        shape = shapes.sheetTop,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = spacing.xl, vertical = spacing.sm),
            verticalArrangement = Arrangement.spacedBy(spacing.md),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Hosts",
                    style = type.headlineSection,
                    color = colors.inkPrimary,
                )
                Button(
                    onClick = onAddNewHost,
                    shape = shapes.pill,
                    elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.signalCyanDim,
                        contentColor = colors.signalCyan,
                    ),
                    modifier = Modifier.defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(spacing.xs))
                    Text("Add host", style = type.labelUi)
                }
            }

            hosts.forEach { host ->
                val isSelected = host.hostId == activeHostId
                val isAuthFailed = isSelected && wsState is WsConnectionState.AuthFailed
                val (statusLabel, statusColor) = when (wsState) {
                    is WsConnectionState.Live -> "Connected" to colors.signalEmerald
                    is WsConnectionState.Connecting -> "Connecting..." to colors.signalCyan
                    is WsConnectionState.Replaying -> "Syncing..." to colors.signalCyan
                    is WsConnectionState.Reconnecting -> "Reconnecting..." to colors.signalAmber
                    is WsConnectionState.AuthFailed -> "Session expired" to colors.signalCrimson
                    is WsConnectionState.Disconnected -> "Disconnected" to colors.inkMuted
                }
                val rowBg = when {
                    isAuthFailed -> colors.signalCrimsonDim
                    isSelected -> colors.signalCyanDim
                    else -> colors.stratumRaised
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(shapes.cardRow)
                        .background(rowBg)
                        .clickable { onSelectHost(host.hostId) }
                        .defaultMinSize(minHeight = spacing.touchFloor)
                        .padding(start = spacing.lg, end = spacing.xs, top = spacing.sm, bottom = spacing.sm)
                        .semantics { contentDescription = "Select host ${host.label}" },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(spacing.xs),
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = buildString {
                                append(host.label)
                                if (!host.agyVersion.isNullOrBlank()) {
                                    append(" · v")
                                    append(host.agyVersion)
                                }
                            },
                            style = type.titleBar,
                            color = colors.inkPrimary,
                        )
                        Text(
                            text = host.baseUrl,
                            style = type.monoMicro,
                            color = colors.inkSecondary,
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                        )
                        if (isSelected) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(statusColor),
                                )
                                Text(
                                    text = statusLabel,
                                    style = type.labelSmallUi,
                                    color = statusColor,
                                )
                            }
                        }
                    }
                    if (isAuthFailed) {
                        Button(
                            onClick = { onReverifyHost(host) },
                            shape = shapes.pill,
                            elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = colors.signalCrimson,
                                contentColor = colors.inkInverse,
                            ),
                            modifier = Modifier
                                .defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor)
                                .semantics { contentDescription = "Re-verify ${host.label}" },
                        ) {
                            Text("Re-verify", style = type.labelSmallUi)
                        }
                    } else {
                        OutlinedButton(
                            onClick = { onReverifyHost(host) },
                            shape = shapes.pill,
                            border = BorderStroke(spacing.hairlineWidth, colors.hairlineStrong),
                            modifier = Modifier
                                .defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor)
                                .semantics { contentDescription = "Re-verify ${host.label}" },
                        ) {
                            Text("Re-verify", style = type.labelSmallUi, color = colors.inkPrimary)
                        }
                    }
                    IconButton(
                        onClick = { onDeleteHost(host.hostId) },
                        modifier = Modifier.defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = "Remove ${host.label}",
                            tint = colors.signalCrimson,
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(spacing.lg))
        }
    }
}
