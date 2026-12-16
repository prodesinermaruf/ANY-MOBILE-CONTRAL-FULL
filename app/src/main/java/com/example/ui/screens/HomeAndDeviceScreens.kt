package com.example.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddLink
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.BatteryStd
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PhonelinkSetup
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.ScreenShare
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.model.AdminPermission
import com.example.data.model.AppUsageEntry
import com.example.data.model.DeviceCommand
import com.example.data.model.LiveSession
import com.example.data.model.ManagedDevice
import com.example.data.model.PairingRequest
import com.example.data.model.SessionQualityMode
import com.example.data.model.UiState
import com.example.service.FamilyGuardRemoteControlService
import com.example.service.FamilyGuardSyncService
import com.example.system.DeviceTelemetrySnapshot
import com.example.system.QrCodeHelper
import com.example.system.QrCodeImageAnalyzer
import com.example.system.UsageReport
import com.example.ui.components.AtmosphericHeroHeader
import com.example.ui.components.DestructiveConfirmDialog
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.ErrorRetryCard
import com.example.ui.components.GuardianSurfaceCard
import com.example.ui.components.MonoCodeBadge
import com.example.ui.components.SectionHeading
import com.example.ui.components.StatusPill
import com.example.ui.components.formatMillisTime
import com.example.ui.components.formatMinutesCompact
import com.example.ui.components.formatTimestamp
import com.example.ui.theme.LocalTelemetryColors
import java.util.concurrent.Executors


@Composable
fun DeviceListCard(
    device: ManagedDevice,
    isThisDevice: Boolean,
    onClick: () -> Unit
) {
    val telemetry = LocalTelemetryColors.current
    val statusColor = when {
        device.pairingStatus == "revoked" -> telemetry.danger
        device.screenLocked -> telemetry.warning
        device.online -> telemetry.online
        else -> telemetry.warning
    }
    val statusText = when {
        device.pairingStatus == "revoked" -> "REVOKED"
        device.screenLocked -> "PAUSED"
        device.online -> "ONLINE"
        else -> "OFFLINE"
    }

    GuardianSurfaceCard(
        onClick = onClick,
        modifier = Modifier.testTag("device_card_${device.deviceId}")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = device.deviceName,
                        style = MaterialTheme.typography.titleMedium
                    )
                    if (isThisDevice) {
                        MonoCodeBadge("THIS DEVICE")
                    } else if (device.assignedAdminUids.isNotEmpty()) {
                        MonoCodeBadge("AUTO-LINKED")
                    }
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "${device.ownerName} • ${device.model} • ${device.androidVersion}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            StatusPill(label = statusText, dotColor = statusColor)
        }
        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                TelemetryChip(
                    icon = if (device.charging) Icons.Rounded.BatteryChargingFull else Icons.Rounded.BatteryStd,
                    text = if (device.batteryPercent >= 0) "${device.batteryPercent}%" else "N/A"
                )
                TelemetryChip(icon = Icons.Rounded.Wifi, text = device.networkType)
                TelemetryChip(icon = Icons.Rounded.Timer, text = formatMinutesCompact(device.dailyScreenTimeMinutes))
            }
            Text(
                text = formatTimestamp(device.lastActiveAt),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun TelemetryChip(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    text: String
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(16.dp)
        )
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DeviceDetailDashboardScreen(
    device: ManagedDevice,
    commands: List<DeviceCommand>,
    childSyncedApps: List<AppUsageEntry> = emptyList(),
    isSuperAdmin: Boolean = false,
    allowedPermissions: Set<String> = emptySet(),
    onBack: () -> Unit,
    onRename: (String, String) -> Unit,
    onRevokePairing: (String) -> Unit,
    onSendCommand: (ManagedDevice, String, String) -> Unit,
    onRequestSession: (ManagedDevice, String, SessionQualityMode) -> Unit,
    onToggleScreenLock: (ManagedDevice, Boolean, String) -> Unit,
    onOpenLiveControl: () -> Unit,
    onOpenLocation: (ManagedDevice) -> Unit,
    onOpenUsage: () -> Unit
) {
    val telemetry = LocalTelemetryColors.current
    val canScreen = isSuperAdmin || AdminPermission.REQUEST_SCREEN.key in allowedPermissions
    val canMedia = isSuperAdmin || AdminPermission.REQUEST_MEDIA.key in allowedPermissions
    val canCommands = isSuperAdmin || AdminPermission.SEND_COMMANDS.key in allowedPermissions
    val canLocation = isSuperAdmin || AdminPermission.VIEW_DEVICES.key in allowedPermissions

    var showRenameDialog by remember { mutableStateOf(false) }
    var showRevokeDialog by remember { mutableStateOf(false) }
    var showOptionsDialog by remember { mutableStateOf(false) }
    var showCommandsDialog by remember { mutableStateOf(false) }
    var customNotificationText by remember { mutableStateOf("") }
    var screenPauseMessage by remember { mutableStateOf("Study / Family time pause by Admin") }

    val deviceCommands = remember(commands, device.deviceId) {
        commands.filter { it.deviceId == device.deviceId }.take(12)
    }

    // ZERO-SCROLL FULL-SCREEN DEVICE CONTROL COCKPIT
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // 1. Featured Connected Device Card
        com.example.ui.components.NeonGlassCard(
            borderColor = if (device.online) com.example.ui.theme.ShieldEmeraldDark.copy(alpha = 0.65f) else com.example.ui.theme.NeonCrimsonStart.copy(alpha = 0.55f),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                StatusPill(
                    label = if (device.screenLocked) "SCREEN PAUSED" else if (device.online) "Connected Device" else "Offline • Auto-Reconnect",
                    dotColor = if (device.online) com.example.ui.theme.ShieldEmeraldDark else com.example.ui.theme.NeonCrimsonStart
                )
                if (canCommands) {
                    com.example.ui.components.NeonPillButton(
                        label = "Refresh",
                        icon = Icons.Rounded.Refresh,
                        startColor = com.example.ui.theme.NeonPurpleStart,
                        endColor = com.example.ui.theme.NeonBlueStart,
                        onClick = { onSendCommand(device, "refresh_status", "Admin requested live telemetry refresh") }
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                com.example.ui.components.NeonPhonePreview(
                    accentStart = com.example.ui.theme.NeonBlueStart,
                    accentEnd = com.example.ui.theme.NeonPurpleStart,
                    online = device.online
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = device.deviceName.ifBlank { device.model },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${device.androidVersion} • Adaptive Live Engine",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Battery ${device.batteryPercent}% • ${device.networkType} • ${formatMinutesCompact(device.dailyScreenTimeMinutes)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (canScreen) {
                    com.example.ui.components.NeonPillButton(
                        label = "View Live",
                        icon = Icons.Rounded.ScreenShare,
                        startColor = com.example.ui.theme.NeonPurpleStart,
                        endColor = com.example.ui.theme.NeonBlueStart,
                        onClick = {
                            onRequestSession(device, "screen", SessionQualityMode.LOW_5FPS)
                            onOpenLiveControl()
                        },
                        modifier = Modifier.testTag("request_screen_share_button")
                    )
                }
            }
        }

        // 2. Vibrant 3 + 4 Action Grid (respecting granular AdminPermission gates)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (canScreen) {
                    com.example.ui.components.NeonActionTile(
                        title = "Live Screen",
                        icon = Icons.Rounded.ScreenShare,
                        startColor = com.example.ui.theme.NeonBlueStart,
                        endColor = com.example.ui.theme.NeonBlueEnd,
                        onClick = {
                            onRequestSession(device, "screen", SessionQualityMode.LOW_5FPS)
                            onOpenLiveControl()
                        },
                        modifier = Modifier.weight(1f).testTag("cockpit_live_screen_tile")
                    )
                }
                if (canMedia) {
                    com.example.ui.components.NeonActionTile(
                        title = "Camera Live",
                        icon = Icons.Rounded.CameraAlt,
                        startColor = com.example.ui.theme.NeonEmeraldStart,
                        endColor = com.example.ui.theme.NeonEmeraldEnd,
                        onClick = {
                            onRequestSession(device, "camera", SessionQualityMode.LOW_5FPS)
                            onOpenLiveControl()
                        },
                        modifier = Modifier.weight(1f).testTag("request_camera_mic_button")
                    )
                }
                if (canLocation) {
                    com.example.ui.components.NeonActionTile(
                        title = "Location",
                        icon = Icons.Rounded.LocationOn,
                        startColor = com.example.ui.theme.NeonPurpleStart,
                        endColor = com.example.ui.theme.NeonPurpleEnd,
                        onClick = { onOpenLocation(device) },
                        modifier = Modifier.weight(1f).testTag("cockpit_location_tile")
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (canMedia) {
                    com.example.ui.components.NeonActionTile(
                        title = "Device Audio",
                        icon = Icons.Rounded.NotificationsActive,
                        startColor = com.example.ui.theme.NeonOrangeStart,
                        endColor = com.example.ui.theme.NeonOrangeEnd,
                        compact = true,
                        onClick = {
                            onRequestSession(device, "camera_mic", SessionQualityMode.LOW_5FPS)
                            onOpenLiveControl()
                        },
                        modifier = Modifier.weight(1f)
                    )
                    com.example.ui.components.NeonActionTile(
                        title = "Mic Audio",
                        icon = Icons.Rounded.Mic,
                        startColor = com.example.ui.theme.NeonTealStart,
                        endColor = com.example.ui.theme.NeonTealEnd,
                        compact = true,
                        onClick = {
                            onRequestSession(device, "microphone", SessionQualityMode.LOW_5FPS)
                            onOpenLiveControl()
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
                if (canScreen) {
                    com.example.ui.components.NeonActionTile(
                        title = "Full Control",
                        icon = Icons.Rounded.TouchApp,
                        startColor = com.example.ui.theme.NeonBlueStart,
                        endColor = com.example.ui.theme.NeonIndigoEnd,
                        compact = true,
                        onClick = {
                            onRequestSession(device, "screen", SessionQualityMode.LOW_5FPS)
                            onOpenLiveControl()
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
                com.example.ui.components.NeonActionTile(
                    title = "App Manager",
                    icon = Icons.Rounded.Timer,
                    startColor = com.example.ui.theme.NeonPurpleStart,
                    endColor = com.example.ui.theme.NeonPurpleEnd,
                    compact = true,
                    onClick = onOpenUsage,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // 3. Flexible Child Installed Apps Card (fills remaining middle space without scrolling)
        com.example.ui.components.NeonGlassCard(
            borderColor = com.example.ui.theme.NeonPurpleStart.copy(alpha = 0.5f),
            onClick = onOpenUsage,
            contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Child Installed Apps (${childSyncedApps.size})",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = if (childSyncedApps.isEmpty()) "Sync Apps →" else "Manage All →",
                    style = MaterialTheme.typography.labelLarge,
                    color = com.example.ui.theme.NeonBlueStart,
                    fontWeight = FontWeight.SemiBold
                )
            }
            if (childSyncedApps.isEmpty()) {
                Text(
                    text = "Tap App Manager to sync all installed apps from ${device.deviceName}.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    maxLines = 3
                ) {
                    childSyncedApps.take(8).forEach { app ->
                        StatusPill(
                            label = if (app.minutesUsed > 0) "${app.appName.take(12)} (${app.minutesUsed}m)" else app.appName.take(14),
                            dotColor = com.example.ui.theme.ShieldEmeraldDark
                        )
                    }
                }
            }
        }

        // 4. Compact Bottom Quick-Action Dock (Pause/Resume + Device Options + Command Logs)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (canCommands) {
                Button(
                    onClick = { onToggleScreenLock(device, !device.screenLocked, screenPauseMessage) },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (device.screenLocked) telemetry.online else telemetry.warning
                    ),
                    modifier = Modifier
                        .weight(1.25f)
                        .height(48.dp)
                        .testTag("toggle_device_screen_pause_button")
                ) {
                    Icon(
                        imageVector = if (device.screenLocked) Icons.Rounded.LockOpen else Icons.Rounded.Lock,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = if (device.screenLocked) "Resume" else "Pause",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            OutlinedButton(
                onClick = { showOptionsDialog = true },
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("device_options_button")
            ) {
                Text("Options", maxLines = 1)
            }

            OutlinedButton(
                onClick = { showCommandsDialog = true },
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("device_commands_button")
            ) {
                Text("Logs (${deviceCommands.size})", maxLines = 1)
            }
        }
    }

    if (showOptionsDialog) {
        AlertDialog(
            onDismissRequest = { showOptionsDialog = false },
            title = { Text("Device Options") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    KeyValueRow("Engine", "Adaptive Live", mono = true)
                    KeyValueRow("Device ID", device.deviceId.take(18), mono = true)
                    KeyValueRow("Owner", device.ownerName)
                    if (device.locationLabel.isNotBlank()) {
                        KeyValueRow("Last GPS", device.locationLabel.take(26))
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    if (canCommands) {
                        OutlinedTextField(
                            value = customNotificationText,
                            onValueChange = { customNotificationText = it },
                            label = { Text("Send instant alert") },
                            placeholder = { Text("e.g., Dinner time in 5 mins!") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (canCommands) {
                            Button(
                                onClick = {
                                    val msg = customNotificationText.trim().ifBlank { "FamilyGuard Admin check-in" }
                                    onSendCommand(device, "send_notification", msg)
                                    customNotificationText = ""
                                    showOptionsDialog = false
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("send_remote_notification_button")
                            ) {
                                Icon(Icons.Rounded.Send, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Send Alert")
                            }
                        }
                        if (isSuperAdmin || canCommands) {
                            OutlinedButton(
                                onClick = {
                                    showOptionsDialog = false
                                    showRenameDialog = true
                                },
                                modifier = Modifier.height(48.dp)
                            ) {
                                Icon(Icons.Rounded.Edit, contentDescription = "Rename", modifier = Modifier.size(16.dp))
                            }
                        }
                        if (isSuperAdmin) {
                            OutlinedButton(
                                onClick = {
                                    showOptionsDialog = false
                                    showRevokeDialog = true
                                },
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = telemetry.danger),
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("revoke_device_button")
                            ) {
                                Icon(Icons.Rounded.DeleteForever, contentDescription = "Revoke", modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showOptionsDialog = false }) { Text("Done") }
            }
        )
    }

    if (showCommandsDialog) {
        AlertDialog(
            onDismissRequest = { showCommandsDialog = false },
            title = { Text("Recent Commands (${deviceCommands.size})") },
            text = {
                if (deviceCommands.isEmpty()) {
                    Text(
                        text = "No remote commands issued to this device yet.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        deviceCommands.take(6).forEach { cmd ->
                            val cmdColor = when (cmd.status) {
                                "completed" -> telemetry.online
                                "rejected", "failed" -> telemetry.danger
                                else -> telemetry.warning
                            }
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        cmd.commandType.replace("_", " ").uppercase(),
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                    StatusPill(label = cmd.status.uppercase(), dotColor = cmdColor)
                                }
                                Text(
                                    text = cmd.payload.ifBlank { cmd.resultMessage },
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showCommandsDialog = false }) { Text("Close") }
            }
        )
    }

    if (showRenameDialog) {
        var newName by remember { mutableStateOf(device.deviceName) }
        AlertDialog(
            onDismissRequest = { showRenameDialog = false },
            title = { Text("Rename Device") },
            text = {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    label = { Text("Device Name") },
                    singleLine = true
                )
            },
            confirmButton = {
                Button(onClick = {
                    if (newName.isNotBlank()) onRename(device.deviceId, newName)
                    showRenameDialog = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showRenameDialog = false }) { Text("Cancel") } }
        )
    }

    if (showRevokeDialog) {
        DestructiveConfirmDialog(
            title = "Revoke Device Connection?",
            message = "This disconnects ${device.deviceName} from assigned administrators.",
            confirmLabel = "Revoke",
            onConfirm = {
                onRevokePairing(device.deviceId)
                showRevokeDialog = false
                onBack()
            },
            onDismiss = { showRevokeDialog = false }
        )
    }
}

@Composable
fun KeyValueRow(label: String, value: String, mono: Boolean = false) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (mono) MonoCodeBadge(value)
        else Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
    }
}

@Composable
fun DevicePairingScreen(
    localDeviceId: String,
    latestGenerated: PairingRequest?,
    activeLookup: PairingRequest?,
    pairingRequestsState: UiState<List<PairingRequest>>,
    onGeneratePairing: (String) -> Unit,
    onLookupCode: (String) -> Unit,
    onClearLookup: () -> Unit,
    onApprovePairing: (PairingRequest) -> Unit,
    onRejectPairing: (PairingRequest) -> Unit,
    onRevokeToken: (String) -> Unit
) {
    val context = LocalContext.current
    val telemetry = LocalTelemetryColors.current
    var selectedTab by remember { mutableIntStateOf(0) }
    var manualCode by remember { mutableStateOf("") }
    var cameraPermissionGranted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        )
    }
    val cameraPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> cameraPermissionGranted = granted }

    val requests = (pairingRequestsState as? UiState.Success)?.data.orEmpty()

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            AtmosphericHeroHeader(
                title = "Secure Device Pairing",
                subtitle = "Short-lived QR & manual codes with explicit device-owner approval.",
                badgeLabel = "DEVICE ID: $localDeviceId",
                badgeColor = telemetry.online
            )
        }

        item {
            TabRow(selectedTabIndex = selectedTab) {
                Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }, text = { Text("Generate QR") })
                Tab(selected = selectedTab == 1, onClick = { selectedTab = 1 }, text = { Text("Scan QR") })
                Tab(selected = selectedTab == 2, onClick = { selectedTab = 2 }, text = { Text("Manual Code") })
            }
        }

        // Tab 0: Generate QR & Short-lived Code
        if (selectedTab == 0) {
            item {
                GuardianSurfaceCard {
                    Text("Create Short-Lived Pairing Request", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Scan this QR code or enter the 6-character token on the child/family Android device. The device owner must approve before pairing activates.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(14.dp))
                    if (latestGenerated != null && latestGenerated.status == "pending") {
                        val qrPayload = "familyguard://pair/${latestGenerated.code}"
                        val qrBitmap = remember(qrPayload) { QrCodeHelper.generateQrBitmap(qrPayload, 440) }
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            if (qrBitmap != null) {
                                Box(
                                    modifier = Modifier
                                        .size(210.dp)
                                        .clip(RoundedCornerShape(18.dp))
                                        .background(Color.White)
                                        .padding(12.dp)
                                ) {
                                    Image(
                                        bitmap = qrBitmap.asImageBitmap(),
                                        contentDescription = "Pairing QR Code ${latestGenerated.code}",
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                            }
                            Spacer(Modifier.height(12.dp))
                            MonoCodeBadge(code = "CODE: ${latestGenerated.code}")
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = "Expires at ${formatMillisTime(latestGenerated.expiresAtMillis)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.height(12.dp))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { onGeneratePairing("qr") },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("generate_qr_pairing_button")
                        ) {
                            Icon(Icons.Rounded.QrCode2, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Generate QR Code")
                        }
                        OutlinedButton(
                            onClick = { onGeneratePairing("device_request") },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.PhonelinkSetup, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Device Request")
                        }
                    }
                }
            }
        }

        // Tab 1: CameraX QR Scanner
        if (selectedTab == 1) {
            item {
                GuardianSurfaceCard {
                    Text("Scan Pairing QR Code", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(6.dp))
                    if (!cameraPermissionGranted) {
                        Text(
                            text = "Camera permission is used only while scanning a FamilyGuard QR code.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(12.dp))
                        Button(
                            onClick = { cameraPermLauncher.launch(Manifest.permission.CAMERA) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("grant_qr_camera_button")
                        ) {
                            Icon(Icons.Rounded.QrCodeScanner, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("Allow Camera to Scan QR")
                        }
                    } else {
                        QrScannerPreviewBox(
                            onQrDetected = { raw ->
                                onLookupCode(raw)
                            }
                        )
                    }
                }
            }
        }

        // Tab 2: Manual Pairing Code Entry
        if (selectedTab == 2) {
            item {
                GuardianSurfaceCard {
                    Text("Pair by Manual Code", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Enter the 6-character pairing token generated by your parent or administrator.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = manualCode,
                        onValueChange = { manualCode = it.uppercase().take(12) },
                        label = { Text("Pairing Code (e.g., 7K9M2X)") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("manual_pairing_code_input")
                    )
                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = { onLookupCode(manualCode) },
                        enabled = manualCode.trim().length >= 4,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("verify_pairing_code_button")
                    ) {
                        Icon(Icons.Rounded.AddLink, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Review & Verify Request")
                    }
                }
            }
        }

        // Active Pairing Approval Card (Owner Consent)
        if (activeLookup != null) {
            item {
                GuardianSurfaceCard(accentBorder = MaterialTheme.colorScheme.primary) {
                    Text("Pairing Approval Required", style = MaterialTheme.typography.titleLarge)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "${activeLookup.requesterName} (${activeLookup.requesterRole.replace("_", " ")}) wants to pair with this Android device.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Spacer(Modifier.height(8.dp))
                    KeyValueRow("Token Code", activeLookup.code, mono = true)
                    KeyValueRow("Method", activeLookup.method.uppercase())
                    KeyValueRow("Status", activeLookup.status.uppercase())
                    Spacer(Modifier.height(12.dp))
                    if (activeLookup.status == "pending") {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(
                                onClick = { onApprovePairing(activeLookup) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("approve_pairing_button")
                            ) {
                                Icon(Icons.Rounded.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Approve Pairing")
                            }
                            OutlinedButton(
                                onClick = { onRejectPairing(activeLookup) },
                                modifier = Modifier.weight(1f)
                            ) { Text("Decline") }
                        }
                    } else {
                        Text(
                            text = "This pairing token is already ${activeLookup.status} and cannot be reused.",
                            style = MaterialTheme.typography.bodySmall,
                            color = telemetry.warning
                        )
                        Spacer(Modifier.height(8.dp))
                        TextButton(onClick = onClearLookup) { Text("Dismiss") }
                    }
                }
            }
        }

        // Pairing History List
        item { SectionHeading("Recent Pairing Requests (${requests.size})") }
        if (requests.isEmpty()) {
            item {
                GuardianSurfaceCard {
                    Text(
                        text = "No pairing requests recorded yet.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            items(requests.take(15), key = { it.id }) { req ->
                val badgeColor = when (req.status) {
                    "approved" -> telemetry.online
                    "pending" -> telemetry.warning
                    else -> telemetry.danger
                }
                GuardianSurfaceCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        MonoCodeBadge(req.code)
                        StatusPill(label = req.status.uppercase(), dotColor = badgeColor)
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Requester: ${req.requesterName} • Method: ${req.method.uppercase()}",
                        style = MaterialTheme.typography.bodySmall
                    )
                    if (req.targetDeviceName.isNotBlank()) {
                        Text(
                            text = "Device: ${req.targetDeviceName}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (req.status == "pending") {
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { onLookupCode(req.code) }) { Text("Review") }
                            TextButton(onClick = { onRevokeToken(req.id) }) { Text("Revoke Token") }
                        }
                    }
                }
            }
        }

        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun QrScannerPreviewBox(
    onQrDetected: (String) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val executor = remember { Executors.newSingleThreadExecutor() }

    DisposableEffect(Unit) {
        onDispose { executor.shutdown() }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(260.dp)
            .clip(RoundedCornerShape(16.dp))
    ) {
        AndroidView(
            factory = { ctx ->
                val previewView = PreviewView(ctx)
                val cameraProviderFuture = ProcessCameraProvider.getInstance(ctx)
                cameraProviderFuture.addListener({
                    try {
                        val cameraProvider = cameraProviderFuture.get()
                        val preview = Preview.Builder().build().also {
                            it.surfaceProvider = previewView.surfaceProvider
                        }
                        val analysis = ImageAnalysis.Builder()
                            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                            .build()
                            .also {
                                it.setAnalyzer(executor, QrCodeImageAnalyzer(onQrDetected))
                            }
                        cameraProvider.unbindAll()
                        cameraProvider.bindToLifecycle(
                            lifecycleOwner,
                            CameraSelector.DEFAULT_BACK_CAMERA,
                            preview,
                            analysis
                        )
                    } catch (_: Exception) {
                        // Camera unavailable on device/emulator
                    }
                }, ContextCompat.getMainExecutor(ctx))
                previewView
            },
            modifier = Modifier.fillMaxSize()
        )
    }
}

@Composable
fun ConnectionStatusScreen(
    localDeviceId: String,
    telemetry: DeviceTelemetrySnapshot,
    foregroundSyncEnabled: Boolean,
    lastSyncMillis: Long,
    reconnectAttempts: Long,
    onToggleForegroundSync: (Boolean) -> Unit,
    onSyncNow: () -> Unit
) {
    val context = LocalContext.current
    val colors = LocalTelemetryColors.current
    val isProtectionServiceActive by FamilyGuardRemoteControlService.isConnected.collectAsStateWithLifecycle()
    val isSyncRunning by FamilyGuardSyncService.isRunning.collectAsStateWithLifecycle()

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            AtmosphericHeroHeader(
                title = "Background Sync & Protection",
                subtitle = "WorkManager periodic sync, auto-reconnect, Device Admin, and Accessibility protection.",
                badgeLabel = if (telemetry.online) "NETWORK ACTIVE • ${telemetry.networkType.uppercase()}" else "WAITING FOR NETWORK",
                badgeColor = if (telemetry.online) colors.online else colors.warning
            )
        }

        item {
            GuardianSurfaceCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(
                            imageVector = if (telemetry.online) Icons.Rounded.CloudDone else Icons.Rounded.CloudOff,
                            contentDescription = null,
                            tint = if (telemetry.online) colors.online else colors.warning
                        )
                        Text("Live Connection Health", style = MaterialTheme.typography.titleMedium)
                    }
                    Button(onClick = onSyncNow) { Text("Sync Now") }
                }
                Spacer(Modifier.height(10.dp))
                KeyValueRow("Device ID", localDeviceId, mono = true)
                KeyValueRow("Network", telemetry.networkType)
                KeyValueRow("Battery", "${telemetry.batteryPercent}% ${if (telemetry.charging) "(Charging)" else ""}")
                KeyValueRow("Last Cloud Heartbeat", formatMillisTime(lastSyncMillis))
                KeyValueRow("Pending Retry Count", reconnectAttempts.toString())
                KeyValueRow("WorkManager Schedule", "Every 15 min (Network Connected)")
                KeyValueRow(
                    "Background Protection",
                    if (isProtectionServiceActive || isSyncRunning) "Active (Device Admin & Sync)" else "Standby"
                )
            }
        }

        item {
            GuardianSurfaceCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Background Sync Service", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "Runs FamilyGuard background protection and automatic reconnect when network returns.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = foregroundSyncEnabled,
                        onCheckedChange = onToggleForegroundSync,
                        modifier = Modifier.testTag("foreground_sync_switch")
                    )
                }
                Spacer(Modifier.height(12.dp))
                HorizontalDivider()
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.NotificationsActive,
                        contentDescription = null,
                        tint = colors.warning
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Android Background Reliability", style = MaterialTheme.typography.titleSmall)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "FamilyGuard stays active via Device Admin, Accessibility Protection, and WorkManager auto-reconnect without requiring special battery prompts.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(10.dp))
                        OutlinedButton(onClick = {
                            try {
                                val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                    data = Uri.fromParts("package", context.packageName, null)
                                }
                                context.startActivity(intent)
                            } catch (_: Exception) {}
                        }) {
                            Text("Open App Settings")
                        }
                    }
                }
            }
        }

        item { Spacer(Modifier.height(24.dp)) }
    }
}
