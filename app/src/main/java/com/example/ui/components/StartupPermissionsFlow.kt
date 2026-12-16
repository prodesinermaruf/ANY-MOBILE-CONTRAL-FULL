package com.example.ui.components

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.QueryStats
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.service.FamilyGuardDeviceAdminReceiver
import com.example.service.FamilyGuardRemoteControlService
import com.example.system.UsageStatsHelper
import com.example.ui.theme.LocalTelemetryColors
import kotlinx.coroutines.delay

data class StartupPermissionSnapshot(
    val notificationsGranted: Boolean,
    val cameraGranted: Boolean,
    val microphoneGranted: Boolean,
    val locationGranted: Boolean,
    val usageAccessGranted: Boolean,
    val remoteTouchEnabled: Boolean = false,
    val deviceAdminEnabled: Boolean = false
) {
    val totalRequiredCount: Int = 7

    val allRuntimeGranted: Boolean
        get() = notificationsGranted && cameraGranted && microphoneGranted && locationGranted

    val allCoreGranted: Boolean
        get() = allRuntimeGranted &&
            usageAccessGranted &&
            remoteTouchEnabled &&
            deviceAdminEnabled

    val grantedCount: Int
        get() = listOf(
            notificationsGranted,
            cameraGranted,
            microphoneGranted,
            locationGranted,
            usageAccessGranted,
            remoteTouchEnabled,
            deviceAdminEnabled
        ).count { it }

    val remainingCount: Int
        get() = (totalRequiredCount - grantedCount).coerceAtLeast(0)
}

private fun requiredRuntimePermissions(): Array<String> = buildList {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        add(Manifest.permission.POST_NOTIFICATIONS)
    }
    add(Manifest.permission.CAMERA)
    add(Manifest.permission.RECORD_AUDIO)
    add(Manifest.permission.ACCESS_COARSE_LOCATION)
    add(Manifest.permission.ACCESS_FINE_LOCATION)
}.toTypedArray()

fun inspectStartupPermissions(context: Context): StartupPermissionSnapshot {
    val notificationsGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    } else {
        true
    }
    val cameraGranted = ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.CAMERA
    ) == PackageManager.PERMISSION_GRANTED
    val microphoneGranted = ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.RECORD_AUDIO
    ) == PackageManager.PERMISSION_GRANTED
    val locationGranted = ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.ACCESS_COARSE_LOCATION
    ) == PackageManager.PERMISSION_GRANTED || ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.ACCESS_FINE_LOCATION
    ) == PackageManager.PERMISSION_GRANTED
    val usageGranted = UsageStatsHelper(context).hasUsageStatsPermission()
    val remoteTouch = FamilyGuardRemoteControlService.isEnabledInSettings(context)
    val deviceAdmin = FamilyGuardDeviceAdminReceiver.isAdminActive(context)

    return StartupPermissionSnapshot(
        notificationsGranted = notificationsGranted,
        cameraGranted = cameraGranted,
        microphoneGranted = microphoneGranted,
        locationGranted = locationGranted,
        usageAccessGranted = usageGranted,
        remoteTouchEnabled = remoteTouch,
        deviceAdminEnabled = deviceAdmin
    )
}

private fun Context.findActivity(): Activity? {
    var current: Context? = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return null
}

private fun openAppDetailsSettings(context: Context) {
    runCatching {
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", context.packageName, null)
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }
}

/**
 * Full-screen mandatory Pre-Login Permissions Gate.
 * Users MUST grant all 7 required permissions before the Login screen is unlocked.
 * Automatically re-checks on ON_RESUME whenever returning from Android Settings.
 */
@Composable
fun PreLoginPermissionsGateScreen(
    snapshot: StartupPermissionSnapshot,
    hasTriggeredInitialPrompt: Boolean,
    onInitialPromptTriggered: () -> Unit,
    onSnapshotUpdated: (StartupPermissionSnapshot) -> Unit,
    onAllPermissionsReady: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val telemetryColors = LocalTelemetryColors.current

    var hasRequestedRuntimeAtLeastOnce by remember { mutableStateOf(false) }

    fun refreshNow() {
        val updated = inspectStartupPermissions(context)
        onSnapshotUpdated(updated)
        if (updated.allCoreGranted) {
            onAllPermissionsReady()
        }
    }

    val runtimePermissionsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        hasRequestedRuntimeAtLeastOnce = true
        refreshNow()
    }

    val deviceAdminLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        refreshNow()
    }

    // Automatically re-check all permissions whenever the user returns from Android Settings
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refreshNow()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Auto-prompt standard Android runtime permissions once on initial app open
    LaunchedEffect(hasTriggeredInitialPrompt) {
        if (hasTriggeredInitialPrompt) return@LaunchedEffect
        onInitialPromptTriggered()
        delay(280L)
        val current = inspectStartupPermissions(context)
        onSnapshotUpdated(current)
        if (current.allCoreGranted) {
            onAllPermissionsReady()
            return@LaunchedEffect
        }
        val missingRuntime = requiredRuntimePermissions().filter { perm ->
            ContextCompat.checkSelfPermission(context, perm) != PackageManager.PERMISSION_GRANTED
        }
        if (missingRuntime.isNotEmpty()) {
            runtimePermissionsLauncher.launch(missingRuntime.toTypedArray())
        }
    }

    val activity = context.findActivity()
    val missingRuntime = requiredRuntimePermissions().filter { perm ->
        ContextCompat.checkSelfPermission(context, perm) != PackageManager.PERMISSION_GRANTED
    }
    val shouldOpenAppSettingsForRuntime = hasRequestedRuntimeAtLeastOnce &&
        missingRuntime.isNotEmpty() &&
        activity != null &&
        missingRuntime.none { perm ->
            ActivityCompat.shouldShowRequestPermissionRationale(activity, perm)
        }

    val requestRuntimeAction: () -> Unit = {
        if (shouldOpenAppSettingsForRuntime) {
            openAppDetailsSettings(context)
        } else if (missingRuntime.isNotEmpty()) {
            runtimePermissionsLauncher.launch(missingRuntime.toTypedArray())
        } else {
            refreshNow()
        }
    }
    val openUsageAccessAction: () -> Unit = {
        runCatching {
            context.startActivity(UsageStatsHelper(context).openUsageAccessSettingsIntent())
        }.onFailure {
            openAppDetailsSettings(context)
        }
    }
    val openRemoteTouchAction: () -> Unit = {
        FamilyGuardRemoteControlService.openAccessibilitySettings(context)
    }
    val openDeviceAdminAction: () -> Unit = {
        runCatching {
            deviceAdminLauncher.launch(FamilyGuardDeviceAdminReceiver.createEnableIntent(context))
        }.onFailure {
            openAppDetailsSettings(context)
        }
    }

    val progress by animateFloatAsState(
        targetValue = snapshot.grantedCount.toFloat() / snapshot.totalRequiredCount.toFloat(),
        label = "pre_login_permission_progress"
    )

    val nextActionLabel: String
    val nextActionClick: () -> Unit
    when {
        !snapshot.allRuntimeGranted -> {
            nextActionLabel = if (shouldOpenAppSettingsForRuntime) {
                stringResource(R.string.startup_permissions_open_app_settings)
            } else {
                stringResource(R.string.startup_permissions_allow_runtime)
            }
            nextActionClick = requestRuntimeAction
        }
        !snapshot.usageAccessGranted -> {
            nextActionLabel = stringResource(R.string.startup_permissions_enable_usage)
            nextActionClick = openUsageAccessAction
        }
        !snapshot.remoteTouchEnabled -> {
            nextActionLabel = "Enable Background Run & Control"
            nextActionClick = openRemoteTouchAction
        }
        !snapshot.deviceAdminEnabled -> {
            nextActionLabel = stringResource(R.string.startup_permissions_device_admin)
            nextActionClick = openDeviceAdminAction
        }
        else -> {
            nextActionLabel = stringResource(R.string.startup_permissions_continue)
            nextActionClick = onAllPermissionsReady
        }
    }

    NeonBackdropBox(modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 560.dp)
                    .padding(horizontal = 20.dp, vertical = 16.dp)
                    .testTag("pre_login_permissions_screen"),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Header Card
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                    border = BorderStroke(1.dp, telemetryColors.surfaceBorder),
                    tonalElevation = 4.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Surface(
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    shape = RoundedCornerShape(14.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Security,
                                        contentDescription = stringResource(R.string.startup_permissions_title),
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier
                                            .padding(10.dp)
                                            .size(24.dp)
                                    )
                                }
                                Column {
                                    Text(
                                        text = stringResource(R.string.startup_permissions_title),
                                        style = MaterialTheme.typography.titleLarge,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = "Step 1 of 2 • Required before Login",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                            Surface(
                                color = if (snapshot.allCoreGranted) {
                                    telemetryColors.onlineContainer
                                } else {
                                    telemetryColors.warningContainer
                                },
                                shape = RoundedCornerShape(999.dp)
                            ) {
                                Text(
                                    text = "${snapshot.grantedCount}/${snapshot.totalRequiredCount}",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = if (snapshot.allCoreGranted) {
                                        telemetryColors.online
                                    } else {
                                        telemetryColors.warning
                                    },
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                                )
                            }
                        }

                        Text(
                            text = stringResource(R.string.startup_permissions_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        LinearProgressIndicator(
                            progress = { progress },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .clip(RoundedCornerShape(999.dp)),
                            strokeCap = StrokeCap.Round
                        )
                    }
                }

                // Scrollable list of all 7 required permissions
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    PermissionStatusItem(
                        icon = Icons.Rounded.Notifications,
                        title = "Notifications",
                        subtitle = "Alerts, Ask Help, pairing notices & live sync indicator",
                        granted = snapshot.notificationsGranted,
                        optional = false,
                        testTag = "perm_item_notifications",
                        onClick = if (!snapshot.notificationsGranted) requestRuntimeAction else null
                    )

                    PermissionStatusItem(
                        icon = Icons.Rounded.CameraAlt,
                        title = "Camera",
                        subtitle = "Live camera check-ins when requested by Admin",
                        granted = snapshot.cameraGranted,
                        optional = false,
                        testTag = "perm_item_camera",
                        onClick = if (!snapshot.cameraGranted) requestRuntimeAction else null
                    )

                    PermissionStatusItem(
                        icon = Icons.Rounded.Mic,
                        title = "Microphone",
                        subtitle = "Live audio check-in sessions",
                        granted = snapshot.microphoneGranted,
                        optional = false,
                        testTag = "perm_item_microphone",
                        onClick = if (!snapshot.microphoneGranted) requestRuntimeAction else null
                    )

                    PermissionStatusItem(
                        icon = Icons.Rounded.LocationOn,
                        title = "Location (GPS)",
                        subtitle = "Family safety map & foreground GPS check-in",
                        granted = snapshot.locationGranted,
                        optional = false,
                        testTag = "perm_item_location",
                        onClick = if (!snapshot.locationGranted) requestRuntimeAction else null
                    )

                    PermissionStatusItem(
                        icon = Icons.Rounded.QueryStats,
                        title = "App Usage Access",
                        subtitle = "Screen-time reports and daily app limits",
                        granted = snapshot.usageAccessGranted,
                        optional = false,
                        testTag = "perm_item_usage_access",
                        onClick = if (!snapshot.usageAccessGranted) openUsageAccessAction else null
                    )

                    PermissionStatusItem(
                        icon = Icons.Rounded.TouchApp,
                        title = "Background Run & Remote Control",
                        subtitle = "Keeps FamilyGuard active in background for limits, blocking & touch",
                        granted = snapshot.remoteTouchEnabled,
                        optional = false,
                        testTag = "perm_item_remote_touch",
                        onClick = if (!snapshot.remoteTouchEnabled) openRemoteTouchAction else null
                    )

                    PermissionStatusItem(
                        icon = Icons.Rounded.AdminPanelSettings,
                        title = "Device Admin Protection",
                        subtitle = "Enables always-on parental protection & instant device pause (no battery prompt needed)",
                        granted = snapshot.deviceAdminEnabled,
                        optional = false,
                        testTag = "perm_item_device_admin",
                        onClick = if (!snapshot.deviceAdminEnabled) openDeviceAdminAction else null
                    )

                    if (!snapshot.remoteTouchEnabled) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.85f),
                            border = BorderStroke(1.dp, telemetryColors.surfaceBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { openAppDetailsSettings(context) }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Settings,
                                    contentDescription = "Open App Info for restricted settings",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                                Text(
                                    text = stringResource(R.string.startup_permissions_screen_note),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }

                // Bottom Action Footer (Primary next permission + Locked Login status)
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
                    border = BorderStroke(1.dp, telemetryColors.surfaceBorder),
                    tonalElevation = 6.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = nextActionClick,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                                .testTag("pre_login_next_permission_button")
                        ) {
                            Text(text = nextActionLabel, fontWeight = FontWeight.SemiBold)
                        }

                        if (!snapshot.allCoreGranted) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 2.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Lock,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(Modifier.size(6.dp))
                                Text(
                                    text = "Login unlocks after ${snapshot.remainingCount} more permission${if (snapshot.remainingCount == 1) "" else "s"}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Post-login permission watchdog dialog if an already-signed-in user later revokes a required permission.
 */
@Composable
fun StartupPermissionsGate(
    hasTriggeredInitialPrompt: Boolean,
    onInitialPromptTriggered: () -> Unit,
    onPermissionsRefreshed: () -> Unit = {},
    onInitialFlowSettled: () -> Unit = {}
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var snapshot by remember { mutableStateOf(inspectStartupPermissions(context)) }
    var showChecklistDialog by remember { mutableStateOf(false) }
    var hasRequestedRuntimeAtLeastOnce by remember { mutableStateOf(false) }
    var dismissedByUser by remember { mutableStateOf(false) }

    fun refreshSnapshot(autoDismissWhenReady: Boolean = true) {
        val updated = inspectStartupPermissions(context)
        snapshot = updated
        onPermissionsRefreshed()
        if (autoDismissWhenReady && updated.allCoreGranted) {
            if (showChecklistDialog) {
                showChecklistDialog = false
                onInitialFlowSettled()
            }
        }
    }

    val runtimePermissionsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        hasRequestedRuntimeAtLeastOnce = true
        val updated = inspectStartupPermissions(context)
        snapshot = updated
        onPermissionsRefreshed()
        if (!updated.allCoreGranted && !dismissedByUser) {
            showChecklistDialog = true
        } else {
            showChecklistDialog = false
            onInitialFlowSettled()
        }
    }

    val deviceAdminLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        refreshSnapshot(autoDismissWhenReady = true)
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refreshSnapshot(autoDismissWhenReady = true)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(hasTriggeredInitialPrompt) {
        if (hasTriggeredInitialPrompt) {
            if (!showChecklistDialog) onInitialFlowSettled()
            return@LaunchedEffect
        }
        onInitialPromptTriggered()
        delay(350L)

        val current = inspectStartupPermissions(context)
        snapshot = current
        val missingRuntime = requiredRuntimePermissions().filter { perm ->
            ContextCompat.checkSelfPermission(context, perm) != PackageManager.PERMISSION_GRANTED
        }

        if (missingRuntime.isNotEmpty()) {
            runtimePermissionsLauncher.launch(missingRuntime.toTypedArray())
        } else if (!current.allCoreGranted) {
            showChecklistDialog = true
        } else {
            onInitialFlowSettled()
        }
    }

    if (showChecklistDialog) {
        val activity = context.findActivity()
        val missingRuntime = requiredRuntimePermissions().filter { perm ->
            ContextCompat.checkSelfPermission(context, perm) != PackageManager.PERMISSION_GRANTED
        }
        val shouldOpenAppSettingsForRuntime = hasRequestedRuntimeAtLeastOnce &&
            missingRuntime.isNotEmpty() &&
            activity != null &&
            missingRuntime.none { perm ->
                ActivityCompat.shouldShowRequestPermissionRationale(activity, perm)
            }

        StartupPermissionsDialog(
            snapshot = snapshot,
            shouldOpenAppSettingsForRuntime = shouldOpenAppSettingsForRuntime,
            onRequestRuntimePermissions = {
                if (shouldOpenAppSettingsForRuntime) {
                    openAppDetailsSettings(context)
                } else if (missingRuntime.isNotEmpty()) {
                    runtimePermissionsLauncher.launch(missingRuntime.toTypedArray())
                }
            },
            onOpenUsageAccess = {
                runCatching {
                    context.startActivity(UsageStatsHelper(context).openUsageAccessSettingsIntent())
                }.onFailure {
                    openAppDetailsSettings(context)
                }
            },
            onOpenDeviceAdmin = {
                runCatching {
                    deviceAdminLauncher.launch(FamilyGuardDeviceAdminReceiver.createEnableIntent(context))
                }.onFailure {
                    openAppDetailsSettings(context)
                }
            },
            onOpenRemoteTouchSettings = {
                FamilyGuardRemoteControlService.openAccessibilitySettings(context)
            },
            onDismiss = {
                dismissedByUser = true
                showChecklistDialog = false
                onInitialFlowSettled()
            }
        )
    }
}

@Composable
private fun StartupPermissionsDialog(
    snapshot: StartupPermissionSnapshot,
    shouldOpenAppSettingsForRuntime: Boolean,
    onRequestRuntimePermissions: () -> Unit,
    onOpenUsageAccess: () -> Unit,
    onOpenDeviceAdmin: () -> Unit,
    onOpenRemoteTouchSettings: () -> Unit,
    onDismiss: () -> Unit
) {
    val telemetryColors = LocalTelemetryColors.current

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
            border = BorderStroke(1.dp, telemetryColors.surfaceBorder),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 24.dp)
                .widthIn(max = 480.dp)
                .testTag("startup_permissions_dialog")
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Security,
                                contentDescription = stringResource(R.string.startup_permissions_title),
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier
                                    .padding(10.dp)
                                    .size(22.dp)
                            )
                        }
                        Text(
                            text = stringResource(R.string.startup_permissions_title),
                            style = MaterialTheme.typography.titleLarge
                        )
                    }
                    Surface(
                        color = if (snapshot.allCoreGranted) {
                            telemetryColors.onlineContainer
                        } else {
                            telemetryColors.warningContainer
                        },
                        shape = RoundedCornerShape(999.dp)
                    ) {
                        Text(
                            text = "${snapshot.grantedCount}/${snapshot.totalRequiredCount}",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (snapshot.allCoreGranted) {
                                telemetryColors.online
                            } else {
                                telemetryColors.warning
                            },
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }

                PermissionStatusItem(
                    icon = Icons.Rounded.Notifications,
                    title = "Notifications",
                    subtitle = "Screen control alerts, Ask Help & live sync status",
                    granted = snapshot.notificationsGranted,
                    optional = false,
                    onClick = if (!snapshot.notificationsGranted) onRequestRuntimePermissions else null
                )

                PermissionStatusItem(
                    icon = Icons.Rounded.CameraAlt,
                    title = "Camera",
                    subtitle = "Live camera check-ins when requested by Admin",
                    granted = snapshot.cameraGranted,
                    optional = false,
                    onClick = if (!snapshot.cameraGranted) onRequestRuntimePermissions else null
                )

                PermissionStatusItem(
                    icon = Icons.Rounded.Mic,
                    title = "Microphone",
                    subtitle = "Live audio check-in sessions",
                    granted = snapshot.microphoneGranted,
                    optional = false,
                    onClick = if (!snapshot.microphoneGranted) onRequestRuntimePermissions else null
                )

                PermissionStatusItem(
                    icon = Icons.Rounded.LocationOn,
                    title = "Location (GPS)",
                    subtitle = "Foreground GPS check-in for family safety map",
                    granted = snapshot.locationGranted,
                    optional = false,
                    onClick = if (!snapshot.locationGranted) onRequestRuntimePermissions else null
                )

                PermissionStatusItem(
                    icon = Icons.Rounded.QueryStats,
                    title = "App Usage Access",
                    subtitle = "Screen-time reports and daily app limits",
                    granted = snapshot.usageAccessGranted,
                    optional = false,
                    onClick = if (!snapshot.usageAccessGranted) onOpenUsageAccess else null
                )

                PermissionStatusItem(
                    icon = Icons.Rounded.TouchApp,
                    title = "Background Run & Remote Control",
                    subtitle = "Keeps FamilyGuard active in background for limits, blocking & touch",
                    granted = snapshot.remoteTouchEnabled,
                    optional = false,
                    onClick = if (!snapshot.remoteTouchEnabled) onOpenRemoteTouchSettings else null
                )

                PermissionStatusItem(
                    icon = Icons.Rounded.AdminPanelSettings,
                    title = "Device Admin Protection",
                    subtitle = "Keeps parental protection active without requiring battery exemption",
                    granted = snapshot.deviceAdminEnabled,
                    optional = false,
                    onClick = if (!snapshot.deviceAdminEnabled) onOpenDeviceAdmin else null
                )

                if (!snapshot.allRuntimeGranted) {
                    Button(
                        onClick = onRequestRuntimePermissions,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("grant_all_runtime_permissions_button")
                    ) {
                        Text(
                            text = if (shouldOpenAppSettingsForRuntime) {
                                stringResource(R.string.startup_permissions_open_app_settings)
                            } else {
                                stringResource(R.string.startup_permissions_allow_runtime)
                            }
                        )
                    }
                }

                if (!snapshot.usageAccessGranted) {
                    FilledTonalButton(
                        onClick = onOpenUsageAccess,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("grant_usage_access_startup_button")
                    ) {
                        Text(stringResource(R.string.startup_permissions_enable_usage))
                    }
                }

                if (!snapshot.remoteTouchEnabled) {
                    Button(
                        onClick = onOpenRemoteTouchSettings,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("grant_remote_touch_startup_button")
                    ) {
                        Text("Enable Background Run & Control")
                    }
                }

                if (!snapshot.deviceAdminEnabled) {
                    OutlinedButton(
                        onClick = onOpenDeviceAdmin,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("grant_device_admin_startup_button")
                    ) {
                        Text(stringResource(R.string.startup_permissions_device_admin))
                    }
                }

                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .align(Alignment.End)
                        .height(48.dp)
                        .testTag("dismiss_startup_permissions_button")
                ) {
                    Text("Close")
                }
            }
        }
    }
}

@Composable
private fun PermissionStatusItem(
    icon: ImageVector,
    title: String,
    subtitle: String,
    granted: Boolean,
    optional: Boolean,
    testTag: String? = null,
    onClick: (() -> Unit)?
) {
    val telemetryColors = LocalTelemetryColors.current
    val pillBg = when {
        granted -> telemetryColors.onlineContainer
        optional -> MaterialTheme.colorScheme.surfaceContainerHigh
        else -> telemetryColors.warningContainer
    }
    val pillText = when {
        granted -> telemetryColors.online
        optional -> MaterialTheme.colorScheme.onSurfaceVariant
        else -> telemetryColors.warning
    }
    val statusLabel = when {
        granted -> "GRANTED"
        optional -> "OPTIONAL"
        else -> "REQUIRED"
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(
            width = 1.dp,
            color = if (granted) telemetryColors.online.copy(alpha = 0.45f) else telemetryColors.surfaceBorder
        ),
        modifier = Modifier
            .fillMaxWidth()
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = if (granted) Icons.Rounded.CheckCircle else icon,
                contentDescription = title,
                tint = if (granted) telemetryColors.online else MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Surface(
                color = pillBg,
                shape = RoundedCornerShape(999.dp)
            ) {
                Text(
                    text = statusLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = pillText,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }
    }
}
