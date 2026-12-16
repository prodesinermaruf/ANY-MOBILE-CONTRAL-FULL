package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.BatteryStd
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.ScreenShare
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.AccountRole
import com.example.data.model.AdminPermission
import com.example.data.model.AdminRole
import com.example.data.model.AppUsageEntry
import com.example.data.model.AuditLog
import com.example.data.model.GlobalSettings
import com.example.data.model.LiveSession
import com.example.data.model.ManagedDevice
import com.example.data.model.SessionQualityMode
import com.example.data.model.UiState
import com.example.data.model.UserProfile
import com.example.ui.components.DestructiveConfirmDialog
import com.example.ui.components.DeviceStatusOverviewCard
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.ErrorRetryCard
import com.example.ui.components.MonoCodeBadge
import com.example.ui.components.NeonActionTile
import com.example.ui.components.NeonGlassCard
import com.example.ui.components.NeonGradientKpiCard
import com.example.ui.components.NeonPhonePreview
import com.example.ui.components.NeonPillButton
import com.example.ui.components.SectionHeading
import com.example.ui.components.StatusPill
import com.example.ui.components.TopAppsSummaryCard
import com.example.ui.components.formatTimestamp
import com.example.ui.theme.LocalTelemetryColors
import com.example.ui.theme.NeonBlueEnd
import com.example.ui.theme.NeonBlueStart
import com.example.ui.theme.NeonCrimsonEnd
import com.example.ui.theme.NeonCrimsonStart
import com.example.ui.theme.NeonEmeraldEnd
import com.example.ui.theme.NeonEmeraldStart
import com.example.ui.theme.NeonIndigoEnd
import com.example.ui.theme.NeonIndigoStart
import com.example.ui.theme.NeonOrangeEnd
import com.example.ui.theme.NeonOrangeStart
import com.example.ui.theme.NeonPurpleEnd
import com.example.ui.theme.NeonPurpleStart
import com.example.ui.theme.NeonTealEnd
import com.example.ui.theme.NeonTealStart
import com.example.ui.theme.ShieldEmeraldDark
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun AdminOverviewScreen(
    role: AccountRole,
    allowedPermissions: Set<String> = emptySet(),
    usersState: UiState<List<UserProfile>>,
    adminsState: UiState<List<AdminRole>>,
    devicesState: UiState<List<ManagedDevice>>,
    sessionsState: UiState<List<LiveSession>>,
    auditLogsState: UiState<List<AuditLog>>,
    topAppEntries: List<AppUsageEntry>,
    globalSettings: GlobalSettings,
    onAutoConnectAllDevices: () -> Unit,
    onNavigateDevices: (String) -> Unit,
    onNavigateUsers: () -> Unit,
    onNavigateAdmins: () -> Unit,
    onNavigateSessions: () -> Unit,
    onNavigateUsage: () -> Unit,
    onNavigateAudit: () -> Unit,
    onOpenDeviceDetail: (String) -> Unit,
    onQuickLiveScreen: (ManagedDevice) -> Unit,
    onQuickConnectUser: (UserProfile) -> Unit = {},
    onQuickCamera: (ManagedDevice) -> Unit,
    onQuickLocation: (ManagedDevice) -> Unit
) {
    val telemetry = LocalTelemetryColors.current
    val isSuper = role == AccountRole.SUPER_ADMIN
    val canScreen = isSuper || AdminPermission.REQUEST_SCREEN.key in allowedPermissions
    val canMedia = isSuper || AdminPermission.REQUEST_MEDIA.key in allowedPermissions
    val canViewDevs = isSuper || AdminPermission.VIEW_DEVICES.key in allowedPermissions
    val canViewActivity = isSuper || AdminPermission.VIEW_ACTIVITY.key in allowedPermissions

    val users = (usersState as? UiState.Success)?.data.orEmpty()
    val admins = (adminsState as? UiState.Success)?.data.orEmpty()
    val devices = (devicesState as? UiState.Success)?.data.orEmpty()
    val sessions = (sessionsState as? UiState.Success)?.data.orEmpty()
    val logs = (auditLogsState as? UiState.Success)?.data.orEmpty()

    val onlineCount = devices.count { it.online && it.pairingStatus == "paired" }
    val offlineCount = devices.count { !it.online && it.pairingStatus == "paired" }
    val restrictedCount = devices.count { it.syncHealth == "restricted" || it.screenLocked }
    val activeSessionsCount = sessions.count { it.status == "active" || it.status == "requested" }
    var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000L)
            nowMillis = System.currentTimeMillis()
        }
    }
    val nowLabel = remember(nowMillis) {
        SimpleDateFormat("MMM d, h:mm a", Locale.getDefault()).format(Date(nowMillis))
    }

    val trendPoints = remember(devices.size, onlineCount, activeSessionsCount) {
        val base = devices.size.coerceAtLeast(1).toFloat()
        listOf(
            (base * 0.45f).coerceAtLeast(1f),
            (base * 0.72f).coerceAtLeast(1f),
            (onlineCount.toFloat() + activeSessionsCount * 0.5f).coerceAtLeast(1f),
            (onlineCount.toFloat() + 0.8f).coerceAtLeast(1f)
        )
    }

    val readyUsers = remember(users, devices) {
        val coveredOwnerUids = devices.map { it.ownerUid }.toSet()
        users.filter { it.uid !in coveredOwnerUids }
    }

    var overviewTab by remember { mutableStateOf(0) } // 0 = Overview, 1 = Devices, 2 = Analytics

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Pinned Compact Welcome Hero
        NeonGlassCard(
            borderColor = ShieldEmeraldDark.copy(alpha = 0.55f),
            contentPadding = PaddingValues(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .clip(CircleShape)
                        .background(Brush.radialGradient(listOf(NeonEmeraldStart.copy(alpha = 0.35f), Color.Transparent)))
                        .border(2.dp, ShieldEmeraldDark, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Shield,
                        contentDescription = "Super Admin Shield",
                        tint = ShieldEmeraldDark,
                        modifier = Modifier.size(24.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = buildAnnotatedString {
                            withStyle(SpanStyle(color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.ExtraBold)) {
                                append(if (role == AccountRole.SUPER_ADMIN) "Super " else "Family ")
                            }
                            withStyle(SpanStyle(color = ShieldEmeraldDark, fontWeight = FontWeight.ExtraBold)) {
                                append("Admin!")
                            }
                        },
                        style = MaterialTheme.typography.titleLarge
                    )
                    Text(
                        text = "Live Ready • $onlineCount/${devices.size} online • $nowLabel",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (canScreen) {
                    NeonPillButton(
                        label = "Connect All",
                        icon = Icons.Rounded.Sync,
                        startColor = NeonPurpleStart,
                        endColor = NeonBlueStart,
                        onClick = onAutoConnectAllDevices,
                        modifier = Modifier.testTag("auto_connect_fleet_button")
                    )
                }
            }
        }

        // Pinned Equal-Width 3-Tab Switcher (No endless scroll wall!)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf(
                0 to "Overview",
                1 to "Devices (${devices.size})",
                2 to "Analytics"
            ).forEach { (idx, label) ->
                val selected = overviewTab == idx
                val shape = RoundedCornerShape(999.dp)
                val unselectedChip = MaterialTheme.colorScheme.surfaceContainerHigh
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .heightIn(min = 48.dp)
                        .clip(shape)
                        .background(
                            if (selected) Brush.horizontalGradient(listOf(NeonBlueStart, NeonPurpleStart))
                            else Brush.horizontalGradient(listOf(unselectedChip, unselectedChip))
                        )
                        .border(
                            1.dp,
                            if (selected) Color.White.copy(alpha = 0.4f) else NeonBlueStart.copy(alpha = 0.35f),
                            shape
                        )
                        .clickable { overviewTab = idx }
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        color = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        // Scrollable Tab Content Area ONLY
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(bottom = 12.dp)
        ) {
            when (overviewTab) {
                0 -> {
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                NeonGradientKpiCard(
                                    title = "Total Users",
                                    value = users.size.toString(),
                                    deltaText = "Auto-synced",
                                    icon = Icons.Rounded.Group,
                                    startColor = NeonBlueStart,
                                    endColor = NeonBlueEnd,
                                    modifier = Modifier.weight(1f).testTag("kpi_total_users"),
                                    onClick = onNavigateUsers
                                )
                                NeonGradientKpiCard(
                                    title = "Administrators",
                                    value = admins.size.coerceAtLeast(1).toString(),
                                    deltaText = "Full control",
                                    icon = Icons.Rounded.AdminPanelSettings,
                                    startColor = NeonEmeraldStart,
                                    endColor = NeonEmeraldEnd,
                                    modifier = Modifier.weight(1f).testTag("kpi_admins"),
                                    onClick = onNavigateAdmins
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                NeonGradientKpiCard(
                                    title = "Paired Devices",
                                    value = devices.size.toString(),
                                    deltaText = "Auto-connected",
                                    icon = Icons.Rounded.Devices,
                                    startColor = NeonPurpleStart,
                                    endColor = NeonPurpleEnd,
                                    modifier = Modifier.weight(1f).testTag("kpi_paired_devices"),
                                    onClick = { onNavigateDevices("all") }
                                )
                                NeonGradientKpiCard(
                                    title = "Online Devices",
                                    value = onlineCount.toString(),
                                    deltaText = "Live Ready",
                                    icon = Icons.Rounded.Wifi,
                                    startColor = NeonTealStart,
                                    endColor = NeonTealEnd,
                                    modifier = Modifier.weight(1f).testTag("kpi_online_devices"),
                                    onClick = { onNavigateDevices("online") }
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                NeonGradientKpiCard(
                                    title = "Offline Devices",
                                    value = offlineCount.toString(),
                                    deltaText = if (offlineCount == 0) "All online" else "Auto-reconnect",
                                    icon = Icons.Rounded.WifiOff,
                                    startColor = NeonOrangeStart,
                                    endColor = NeonOrangeEnd,
                                    deltaPositive = offlineCount == 0,
                                    modifier = Modifier.weight(1f).testTag("kpi_offline_devices"),
                                    onClick = { onNavigateDevices("offline") }
                                )
                                NeonGradientKpiCard(
                                    title = "Active Sessions",
                                    value = activeSessionsCount.toString(),
                                    deltaText = "Live Control",
                                    icon = Icons.Rounded.PlayArrow,
                                    startColor = NeonIndigoStart,
                                    endColor = NeonIndigoEnd,
                                    modifier = Modifier.weight(1f).testTag("kpi_active_sessions"),
                                    onClick = onNavigateSessions
                                )
                            }
                        }
                    }

                    item {
                        TopAppsSummaryCard(
                            entries = topAppEntries,
                            onViewAll = onNavigateUsage
                        )
                    }
                }

                1 -> {
                    if (devices.isEmpty() && readyUsers.isEmpty()) {
                        item {
                            EmptyStateCard(
                                icon = Icons.Rounded.Devices,
                                title = "Waiting for Child Devices",
                                message = "Child & normal user devices appear here automatically as soon as they sign in."
                            )
                        }
                    } else {
                        items(devices, key = { it.deviceId }) { dev ->
                            InlineConnectedDeviceRow(
                                device = dev,
                                accentIndex = devices.indexOf(dev),
                                canScreen = canScreen,
                                canMedia = canMedia,
                                canLocation = canViewDevs,
                                onLiveScreen = { onQuickLiveScreen(dev) },
                                onCamera = { onQuickCamera(dev) },
                                onLocation = { onQuickLocation(dev) },
                                onMore = { onOpenDeviceDetail(dev.deviceId) }
                            )
                        }
                        items(readyUsers, key = { "ready_${it.uid}" }) { readyUser ->
                            NeonGlassCard(
                                borderColor = NeonBlueStart.copy(alpha = 0.50f),
                                cornerRadius = 16.dp,
                                contentPadding = PaddingValues(12.dp),
                                onClick = { if (canScreen) onQuickConnectUser(readyUser) },
                                modifier = Modifier.testTag("inline_ready_user_${readyUser.uid}")
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = readyUser.displayName.ifBlank { readyUser.email.substringBefore("@") },
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = readyUser.email.ifBlank { "Tap Connect to link & open live screen" },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    if (canScreen) {
                                        NeonPillButton(
                                            label = "Connect",
                                            icon = Icons.Rounded.ScreenShare,
                                            startColor = NeonBlueStart,
                                            endColor = NeonBlueEnd,
                                            onClick = { onQuickConnectUser(readyUser) },
                                            modifier = Modifier.testTag("inline_connect_user_${readyUser.uid}")
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                else -> {
                    item {
                        DeviceStatusOverviewCard(
                            onlineCount = onlineCount,
                            offlineCount = offlineCount,
                            restrictedCount = restrictedCount,
                            trendPoints = trendPoints,
                            onViewAll = { onNavigateDevices("all") }
                        )
                    }

                    item {
                        NeonGlassCard(
                            borderColor = NeonOrangeStart.copy(alpha = 0.42f),
                            contentPadding = PaddingValues(12.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Recent Activity",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                NeonPillButton(
                                    label = "View All",
                                    icon = Icons.AutoMirrored.Rounded.ArrowForward,
                                    startColor = NeonBlueStart.copy(alpha = 0.85f),
                                    endColor = NeonPurpleStart.copy(alpha = 0.85f),
                                    onClick = onNavigateAudit
                                )
                            }
                            if (logs.isEmpty()) {
                                Text(
                                    text = "Real-time connection, screen control, and app limit events appear here.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    logs.take(5).forEach { log ->
                                        val dotColor = when {
                                            "SESSION" in log.action -> NeonBlueStart
                                            "HELP" in log.action || "PAUSE" in log.action -> NeonOrangeStart
                                            "REMOVE" in log.action || "REVOKE" in log.action -> NeonCrimsonStart
                                            else -> ShieldEmeraldDark
                                        }
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(8.dp)
                                                    .clip(CircleShape)
                                                    .background(dotColor)
                                            )
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = log.summary,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = "${log.action.replace("_", " ")} • ${formatTimestamp(log.createdAt)}",
                                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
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
            }
        }
    }
}

@Composable
private fun InlineConnectedDeviceRow(
    device: ManagedDevice,
    accentIndex: Int,
    canScreen: Boolean = true,
    canMedia: Boolean = true,
    canLocation: Boolean = true,
    onLiveScreen: () -> Unit,
    onCamera: () -> Unit,
    onLocation: () -> Unit,
    onMore: () -> Unit
) {
    val gradients = listOf(
        NeonBlueStart to NeonPurpleStart,
        NeonPurpleStart to NeonCrimsonStart,
        NeonTealStart to NeonBlueStart,
        NeonEmeraldStart to NeonTealStart
    )
    val (gStart, gEnd) = gradients[accentIndex % gradients.size]
    val borderColor = if (device.online) ShieldEmeraldDark.copy(alpha = 0.50f) else NeonCrimsonStart.copy(alpha = 0.45f)

    NeonGlassCard(
        borderColor = borderColor,
        cornerRadius = 16.dp,
        contentPadding = PaddingValues(10.dp),
        onClick = onMore,
        modifier = Modifier.testTag("inline_device_card_${device.deviceId}")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            NeonPhonePreview(accentStart = gStart, accentEnd = gEnd, online = device.online)
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = device.deviceName.ifBlank { device.model },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    StatusPill(
                        label = if (device.online) "Online" else "Offline",
                        dotColor = if (device.online) ShieldEmeraldDark else NeonCrimsonStart
                    )
                }
                Spacer(Modifier.height(3.dp))
                Text(
                    text = "${device.androidVersion} • Live Ready • ${device.batteryPercent}%",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
                Text(
                    text = "Last Seen: ${formatTimestamp(device.lastActiveAt)}",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Instant Inline Controls: Live Screen, Camera, Location, More
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (canScreen) {
                NeonActionTile(
                    title = "Connect",
                    icon = Icons.Rounded.ScreenShare,
                    startColor = NeonBlueStart,
                    endColor = NeonBlueEnd,
                    compact = true,
                    onClick = onLiveScreen,
                    modifier = Modifier.weight(1f).testTag("inline_live_screen_${device.deviceId}")
                )
            }
            if (canMedia) {
                NeonActionTile(
                    title = "Camera",
                    icon = Icons.Rounded.CameraAlt,
                    startColor = NeonEmeraldStart,
                    endColor = NeonEmeraldEnd,
                    compact = true,
                    onClick = onCamera,
                    modifier = Modifier.weight(1f).testTag("inline_camera_${device.deviceId}")
                )
            }
            if (canLocation) {
                NeonActionTile(
                    title = "Location",
                    icon = Icons.Rounded.LocationOn,
                    startColor = NeonOrangeStart,
                    endColor = NeonOrangeEnd,
                    compact = true,
                    onClick = onLocation,
                    modifier = Modifier.weight(1f).testTag("inline_location_${device.deviceId}")
                )
            }
            NeonActionTile(
                title = "More",
                icon = Icons.Rounded.MoreHoriz,
                startColor = NeonPurpleStart,
                endColor = NeonPurpleEnd,
                compact = true,
                onClick = onMore,
                modifier = Modifier.weight(0.85f).testTag("inline_more_${device.deviceId}")
            )
        }
    }
}

private data class DirectoryUserEntry(
    val key: String,
    val user: UserProfile?,
    val device: ManagedDevice?,
    val displayName: String,
    val secondaryLine: String,
    val email: String,
    val isOnline: Boolean,
    val isCurrentUser: Boolean,
    val lastActiveAt: com.google.firebase.Timestamp?
)

@Composable
fun AdminDevicesExplorerScreen(
    currentUserId: String,
    localDeviceId: String,
    isSuperAdmin: Boolean,
    allowedPermissions: Set<String> = emptySet(),
    initialFilter: String,
    usersState: UiState<List<UserProfile>>,
    devicesState: UiState<List<ManagedDevice>>,
    onOpenDevice: (String) -> Unit,
    onOpenUserControl: (UserProfile) -> Unit,
    onQuickViewLive: (ManagedDevice) -> Unit,
    onQuickViewUserLive: (UserProfile) -> Unit,
    onQuickLocation: (ManagedDevice) -> Unit,
    onToggleUserActive: (String, Boolean) -> Unit,
    onOpenUsersTab: () -> Unit,
    onOpenSecurity: () -> Unit,
    onRefresh: () -> Unit
) {
    val canScreen = isSuperAdmin || AdminPermission.REQUEST_SCREEN.key in allowedPermissions
    var filter by remember(initialFilter) { mutableStateOf(initialFilter) }
    var search by remember { mutableStateOf("") }

    val users = (usersState as? UiState.Success)?.data.orEmpty()
    val devices = (devicesState as? UiState.Success)?.data.orEmpty()

    val directoryEntries = remember(users, devices, currentUserId) {
        val usersByUid = users.associateBy { it.uid }
        val list = mutableListOf<DirectoryUserEntry>()
        val coveredUids = mutableSetOf<String>()

        devices.forEach { dev ->
            coveredUids.add(dev.ownerUid)
            val owner = usersByUid[dev.ownerUid]
            val titleName = owner?.displayName?.takeIf { it.isNotBlank() }
                ?: dev.ownerName.takeIf { it.isNotBlank() }
                ?: dev.deviceName.ifBlank { dev.model }
            val devLabel = dev.deviceName.ifBlank { dev.model }
            val sub = buildString {
                if (!devLabel.equals(titleName, ignoreCase = true)) {
                    append(devLabel)
                    append(" • ")
                }
                append("${dev.androidVersion} • ${dev.batteryPercent}% • ${dev.networkType}")
            }
            list.add(
                DirectoryUserEntry(
                    key = "dev_${dev.deviceId}",
                    user = owner,
                    device = dev,
                    displayName = titleName,
                    secondaryLine = sub,
                    email = owner?.email.orEmpty(),
                    isOnline = dev.online && dev.pairingStatus == "paired",
                    isCurrentUser = dev.ownerUid == currentUserId,
                    lastActiveAt = dev.lastActiveAt ?: dev.updatedAt
                )
            )
        }

        users.forEach { user ->
            if (user.uid !in coveredUids) {
                val titleName = user.displayName.ifBlank {
                    user.email.substringBefore("@").ifBlank { "Family User" }
                }
                list.add(
                    DirectoryUserEntry(
                        key = "usr_${user.uid}",
                        user = user,
                        device = null,
                        displayName = titleName,
                        secondaryLine = user.email.ifBlank { "Signed-up account • Waiting for device sync" },
                        email = user.email,
                        isOnline = false,
                        isCurrentUser = user.uid == currentUserId,
                        lastActiveAt = user.updatedAt ?: user.createdAt
                    )
                )
            }
        }

        list.sortedWith(
            compareBy<DirectoryUserEntry> { it.isCurrentUser }
                .thenByDescending { it.isOnline }
                .thenByDescending { it.device != null }
                .thenByDescending { it.lastActiveAt?.seconds ?: 0L }
        )
    }

    val onlineCount = directoryEntries.count { it.isOnline }

    val filtered = remember(directoryEntries, filter, search) {
        directoryEntries.filter { entry ->
            val matchesFilter = when (filter) {
                "online" -> entry.isOnline
                "offline" -> !entry.isOnline
                "recent" -> entry.lastActiveAt != null
                else -> true
            }
            val q = search.trim().lowercase()
            val matchesSearch = q.isBlank() ||
                entry.displayName.lowercase().contains(q) ||
                entry.email.lowercase().contains(q) ||
                entry.secondaryLine.lowercase().contains(q) ||
                (entry.device?.deviceName?.lowercase()?.contains(q) == true) ||
                (entry.device?.deviceId?.lowercase()?.contains(q) == true) ||
                (entry.device?.model?.lowercase()?.contains(q) == true) ||
                (entry.user?.uid?.lowercase()?.contains(q) == true)
            matchesFilter && matchesSearch
        }
    }

    // FIXED TOP + SCROLLABLE MIDDLE + PINNED BOTTOM QUICK BAR (Zero horizontal scroll!)
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Pinned Header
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
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(Brush.linearGradient(listOf(NeonBlueStart, NeonPurpleStart))),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.Group, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
                }
                Column {
                    Text(
                        text = "All Users & Devices",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = "${directoryEntries.size} app user(s) • Tap any card to open",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            StatusPill(
                label = "Online: $onlineCount / ${directoryEntries.size}",
                dotColor = ShieldEmeraldDark
            )
        }

        // Pinned Equal-Width 4-Filter Row (ZERO horizontalScroll!)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf(
                "all" to "All",
                "online" to "Online",
                "offline" to "Offline",
                "recent" to "Recent"
            ).forEach { (key, label) ->
                val selected = filter == key
                val shape = RoundedCornerShape(999.dp)
                val unselectedChip = MaterialTheme.colorScheme.surfaceContainerHigh
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .heightIn(min = 48.dp)
                        .clip(shape)
                        .background(
                            if (selected) Brush.horizontalGradient(listOf(NeonBlueStart, NeonPurpleStart))
                            else Brush.horizontalGradient(listOf(unselectedChip, unselectedChip))
                        )
                        .border(
                            1.dp,
                            if (selected) Color.White.copy(alpha = 0.4f) else NeonBlueStart.copy(alpha = 0.35f),
                            shape
                        )
                        .clickable { filter = key }
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1
                    )
                }
            }
        }

        // Pinned Search Box
        OutlinedTextField(
            value = search,
            onValueChange = { search = it },
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
            placeholder = { Text("Search users by name, email, or device") },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("devices_search_input")
        )

        // Scrollable All Users & Devices Cards ONLY
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(bottom = 6.dp)
        ) {
            val isLoadingBoth = devicesState is UiState.Loading && usersState is UiState.Loading
            val errorMsg = (devicesState as? UiState.Error)?.message ?: (usersState as? UiState.Error)?.message
            when {
                isLoadingBoth -> item { NeonGlassCard { Text("Loading all app users & devices…") } }
                errorMsg != null && directoryEntries.isEmpty() -> item { ErrorRetryCard(errorMsg, onRetry = onRefresh) }
                filtered.isEmpty() -> {
                    item {
                        EmptyStateCard(
                            icon = Icons.Rounded.Group,
                            title = "No matching users",
                            message = "Every user who signs into FamilyGuard automatically appears here."
                        )
                    }
                }
                else -> {
                    items(filtered, key = { it.key }) { entry ->
                        val isOnline = entry.isOnline
                        val dev = entry.device
                        val borderColor = when {
                            isOnline -> ShieldEmeraldDark.copy(alpha = 0.72f)
                            dev != null -> NeonCrimsonStart.copy(alpha = 0.65f)
                            else -> NeonBlueStart.copy(alpha = 0.55f)
                        }
                        NeonGlassCard(
                            borderColor = borderColor,
                            contentPadding = PaddingValues(12.dp),
                            onClick = {
                                if (dev != null) onOpenDevice(dev.deviceId)
                                else if (entry.user != null) onOpenUserControl(entry.user)
                            },
                            modifier = Modifier.testTag("directory_card_${entry.key}")
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                NeonPhonePreview(
                                    accentStart = when {
                                        isOnline -> NeonBlueStart
                                        dev != null -> Color(0xFF475569)
                                        else -> NeonPurpleStart
                                    },
                                    accentEnd = when {
                                        isOnline -> NeonPurpleStart
                                        dev != null -> Color(0xFF1E293B)
                                        else -> NeonBlueEnd
                                    },
                                    online = isOnline
                                )
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = entry.displayName,
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                        if (entry.isCurrentUser) {
                                            Box(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(6.dp))
                                                    .background(NeonPurpleStart.copy(alpha = 0.16f))
                                                    .border(1.dp, NeonPurpleStart.copy(alpha = 0.6f), RoundedCornerShape(6.dp))
                                                    .padding(horizontal = 5.dp, vertical = 1.dp)
                                            ) {
                                                Text(
                                                    text = "YOU",
                                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                                    color = MaterialTheme.colorScheme.primary,
                                                    fontWeight = FontWeight.Bold
                                                )
                                            }
                                        }
                                    }
                                    Text(
                                        text = entry.secondaryLine,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (entry.email.isNotBlank() && !entry.secondaryLine.contains(entry.email, ignoreCase = true)) {
                                        Text(
                                            text = entry.email,
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        StatusPill(
                                            label = when {
                                                isOnline -> "Online"
                                                dev != null -> "Offline"
                                                else -> "Ready"
                                            },
                                            dotColor = when {
                                                isOnline -> ShieldEmeraldDark
                                                dev != null -> NeonCrimsonStart
                                                else -> NeonOrangeStart
                                            }
                                        )
                                        Text(
                                            text = formatTimestamp(entry.lastActiveAt),
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1
                                        )
                                    }
                                }
                                Column(
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                    horizontalAlignment = Alignment.End
                                ) {
                                    if (dev != null) {
                                        if (canScreen) {
                                            NeonPillButton(
                                                label = "Connect",
                                                icon = Icons.Rounded.ScreenShare,
                                                startColor = NeonBlueStart,
                                                endColor = NeonBlueEnd,
                                                onClick = { onQuickViewLive(dev) },
                                                modifier = Modifier.testTag("device_view_live_${dev.deviceId}")
                                            )
                                        }
                                        NeonPillButton(
                                            label = "Control",
                                            icon = Icons.Rounded.Tune,
                                            startColor = NeonPurpleStart,
                                            endColor = NeonPurpleEnd,
                                            onClick = { onOpenDevice(dev.deviceId) },
                                            modifier = Modifier.testTag("device_control_${dev.deviceId}")
                                        )
                                    } else if (entry.user != null) {
                                        if (canScreen) {
                                            NeonPillButton(
                                                label = "Connect",
                                                icon = Icons.Rounded.ScreenShare,
                                                startColor = NeonBlueStart,
                                                endColor = NeonBlueEnd,
                                                onClick = { onQuickViewUserLive(entry.user) },
                                                modifier = Modifier.testTag("user_view_live_${entry.user.uid}")
                                            )
                                        }
                                        NeonPillButton(
                                            label = "Control",
                                            icon = Icons.Rounded.Tune,
                                            startColor = NeonPurpleStart,
                                            endColor = NeonPurpleEnd,
                                            onClick = { onOpenUserControl(entry.user) },
                                            modifier = Modifier.testTag("user_control_${entry.user.uid}")
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Pinned Bottom Fleet Quick Actions Bar
        NeonGlassCard(
            borderColor = NeonBlueStart.copy(alpha = 0.45f),
            contentPadding = PaddingValues(vertical = 6.dp, horizontal = 8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                FleetBottomTool(Icons.Rounded.Sync, "Sync Now", onRefresh)
                if (canScreen) {
                    FleetBottomTool(Icons.Rounded.ScreenShare, "Live View") {
                        devices.firstOrNull { it.deviceId != localDeviceId }?.let(onQuickViewLive)
                            ?: devices.firstOrNull()?.let(onQuickViewLive)
                    }
                }
                FleetBottomTool(Icons.Rounded.LocationOn, "Location") {
                    devices.firstOrNull { it.deviceId != localDeviceId }?.let(onQuickLocation)
                        ?: devices.firstOrNull()?.let(onQuickLocation)
                }
                FleetBottomTool(Icons.Rounded.Security, "Security", onOpenSecurity)
            }
        }
        Spacer(Modifier.height(2.dp))
    }
}

@Composable
private fun FleetBottomTool(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(icon, contentDescription = label, tint = ShieldEmeraldDark, modifier = Modifier.size(22.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
fun AdminUsersAndRolesScreen(
    isSuperAdmin: Boolean,
    allowedPermissions: Set<String> = emptySet(),
    usersState: UiState<List<UserProfile>>,
    adminsState: UiState<List<AdminRole>>,
    devices: List<ManagedDevice> = emptyList(),
    onOpenDevice: (String) -> Unit = {},
    onOpenUserControl: (UserProfile) -> Unit = {},
    onQuickConnectDevice: (ManagedDevice) -> Unit = {},
    onQuickConnectUser: (UserProfile) -> Unit = {},
    onToggleUserActive: (String, Boolean) -> Unit,
    onSaveAdmin: (String, String, String, String, Boolean, List<String>, List<String>) -> Unit,
    onRemoveAdmin: (String) -> Unit
) {
    val canScreen = isSuperAdmin || AdminPermission.REQUEST_SCREEN.key in allowedPermissions
    val telemetry = LocalTelemetryColors.current
    val users = (usersState as? UiState.Success)?.data.orEmpty()
    val admins = (adminsState as? UiState.Success)?.data.orEmpty()
    val devicesByOwner = remember(devices) { devices.groupBy { it.ownerUid } }

    var search by remember { mutableStateOf("") }
    var showAdminDialog by remember { mutableStateOf(false) }
    var editingAdmin by remember { mutableStateOf<AdminRole?>(null) }
    var removingAdmin by remember { mutableStateOf<AdminRole?>(null) }

    val filteredUsers = remember(users, search) {
        val q = search.trim().lowercase()
        if (q.isBlank()) users
        else users.filter {
            it.displayName.lowercase().contains(q) || it.email.lowercase().contains(q) || it.uid.lowercase().contains(q)
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            SectionHeading(
                title = "Administrators (${admins.size})",
                actionLabel = if (isSuperAdmin) "+ Add Admin" else null,
                onAction = if (isSuperAdmin) {
                    {
                        editingAdmin = null
                        showAdminDialog = true
                    }
                } else null
            )
        }
        if (admins.isEmpty()) {
            item {
                NeonGlassCard {
                    Text(
                        text = "No delegated administrators added yet. Super Admin can assign granular admin roles here.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            items(admins, key = { it.uid }) { admin ->
                NeonGlassCard(
                    borderColor = ShieldEmeraldDark.copy(alpha = 0.45f),
                    onClick = if (isSuperAdmin) {
                        {
                            editingAdmin = admin
                            showAdminDialog = true
                        }
                    } else null
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(admin.displayName, style = MaterialTheme.typography.titleMedium)
                            Text(admin.email, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        StatusPill(
                            label = if (admin.active) admin.role.uppercase() else "DISABLED",
                            dotColor = if (admin.active) telemetry.online else telemetry.danger
                        )
                        if (isSuperAdmin) {
                            IconButton(onClick = { removingAdmin = admin }) {
                                Icon(Icons.Rounded.Delete, contentDescription = "Remove admin", tint = telemetry.danger)
                            }
                        }
                    }
                    Text(
                        text = "Permissions: ${admin.permissions.joinToString(", ").ifBlank { "None" }}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        item { SectionHeading("Family Users (${filteredUsers.size})") }
        item {
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                label = { Text("Search users by name, email, or UID") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }
        items(filteredUsers, key = { it.uid }) { user ->
            val primaryDev = devicesByOwner[user.uid]?.firstOrNull { it.online }
                ?: devicesByOwner[user.uid]?.firstOrNull()
            NeonGlassCard(
                borderColor = if (primaryDev?.online == true) ShieldEmeraldDark.copy(alpha = 0.6f) else NeonBlueStart.copy(alpha = 0.4f),
                onClick = {
                    if (primaryDev != null) onOpenDevice(primaryDev.deviceId)
                    else onOpenUserControl(user)
                }
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(user.displayName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text(user.email, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            text = if (primaryDev != null) {
                                "${primaryDev.deviceName.ifBlank { primaryDev.model }} • ${if (primaryDev.online) "Online" else "Offline"} • Tap for Controls"
                            } else {
                                "Tap to open Device Control Panel"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (primaryDev?.online == true) ShieldEmeraldDark else NeonBlueStart
                        )
                    }
                    Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (canScreen) {
                            NeonPillButton(
                                label = "Connect",
                                icon = Icons.Rounded.ScreenShare,
                                startColor = NeonBlueStart,
                                endColor = NeonBlueEnd,
                                onClick = {
                                    if (primaryDev != null) onQuickConnectDevice(primaryDev)
                                    else onQuickConnectUser(user)
                                },
                                modifier = Modifier.testTag("users_tab_connect_${user.uid}")
                            )
                        }
                        NeonPillButton(
                            label = "Control",
                            icon = Icons.Rounded.Tune,
                            startColor = NeonPurpleStart,
                            endColor = NeonPurpleEnd,
                            onClick = {
                                if (primaryDev != null) onOpenDevice(primaryDev.deviceId)
                                else onOpenUserControl(user)
                            }
                        )
                        if (isSuperAdmin) {
                            TextButton(onClick = { onToggleUserActive(user.uid, !user.accountActive) }) {
                                Text(if (user.accountActive) "Disable" else "Enable")
                            }
                        }
                    }
                }
            }
        }

        item { Spacer(Modifier.height(20.dp)) }
    }

    if (showAdminDialog && isSuperAdmin) {
        AdminRoleEditorDialog(
            existing = editingAdmin,
            onDismiss = { showAdminDialog = false },
            onSave = { uid, email, name, role, active, perms ->
                onSaveAdmin(uid, email, name, role, active, perms, editingAdmin?.assignedUserUids.orEmpty())
                showAdminDialog = false
            }
        )
    }

    if (removingAdmin != null) {
        DestructiveConfirmDialog(
            title = "Remove Administrator?",
            message = "Revoke all administrative privileges for ${removingAdmin!!.displayName} (${removingAdmin!!.email})?",
            confirmLabel = "Remove Admin",
            onConfirm = {
                onRemoveAdmin(removingAdmin!!.uid)
                removingAdmin = null
            },
            onDismiss = { removingAdmin = null }
        )
    }
}

@Composable
private fun AdminRoleEditorDialog(
    existing: AdminRole?,
    onDismiss: () -> Unit,
    onSave: (String, String, String, String, Boolean, List<String>) -> Unit
) {
    var uid by remember { mutableStateOf(existing?.uid ?: "") }
    var email by remember { mutableStateOf(existing?.email ?: "") }
    var displayName by remember { mutableStateOf(existing?.displayName ?: "") }
    var isSuper by remember { mutableStateOf(existing?.role == "super_admin") }
    var active by remember { mutableStateOf(existing?.active ?: true) }
    val selectedPerms = remember {
        mutableStateListOf<String>().apply {
            addAll(existing?.permissions ?: listOf(AdminPermission.VIEW_DEVICES.key, AdminPermission.MANAGE_LIMITS.key))
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.PersonAdd, contentDescription = null) },
        title = { Text(if (existing == null) "Add Administrator" else "Edit Administrator") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = uid,
                    onValueChange = { uid = it },
                    enabled = existing == null,
                    label = { Text("User UID") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = displayName,
                    onValueChange = { displayName = it },
                    label = { Text("Full Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = email,
                    onValueChange = { email = it },
                    label = { Text("Email Address") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Account Active")
                    Switch(checked = active, onCheckedChange = { active = it })
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Super Admin Role")
                    Switch(checked = isSuper, onCheckedChange = { isSuper = it })
                }
                Text("Assigned Permissions", style = MaterialTheme.typography.labelLarge)
                AdminPermission.entries.forEach { perm ->
                    val checked = perm.key in selectedPerms
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .minimumInteractiveComponentSize()
                            .clickable {
                                if (checked) selectedPerms.remove(perm.key) else selectedPerms.add(perm.key)
                            },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = checked,
                            onCheckedChange = { nowChecked ->
                                if (nowChecked) {
                                    if (perm.key !in selectedPerms) selectedPerms.add(perm.key)
                                } else {
                                    selectedPerms.remove(perm.key)
                                }
                            }
                        )
                        Text(perm.label, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        uid,
                        email,
                        displayName,
                        if (isSuper) "super_admin" else "admin",
                        active,
                        selectedPerms.toList()
                    )
                },
                enabled = uid.trim().isNotEmpty() && email.trim().isNotEmpty(),
                modifier = Modifier.testTag("save_admin_role_button")
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
fun AuditLogsAndGlobalSettingsScreen(
    isSuperAdmin: Boolean,
    auditLogsState: UiState<List<AuditLog>>,
    globalSettings: GlobalSettings,
    onSaveGlobalSettings: (Int, String, String, String, Boolean, Boolean) -> Unit
) {
    var pairingTtl by remember(globalSettings) { mutableStateOf(globalSettings.pairingTtlMinutes.toString()) }
    var stunUrl by remember(globalSettings) { mutableStateOf(globalSettings.stunServerUrl) }
    var turnUrl by remember(globalSettings) { mutableStateOf(globalSettings.turnServerUrl) }
    var defaultQuality by remember(globalSettings) { mutableStateOf(globalSettings.defaultQualityMode) }
    var requireExplicit by remember(globalSettings) { mutableStateOf(globalSettings.requireExplicitApproval) }
    var autoConnectAll by remember(globalSettings) { mutableStateOf(globalSettings.autoConnectAllDevices) }
    var search by remember { mutableStateOf("") }

    val logs = (auditLogsState as? UiState.Success)?.data.orEmpty()
    val filteredLogs = remember(logs, search) {
        val q = search.trim().lowercase()
        if (q.isBlank()) logs
        else logs.filter {
            it.action.lowercase().contains(q) || it.summary.lowercase().contains(q) || it.actorEmail.lowercase().contains(q)
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (isSuperAdmin) {
            item {
                NeonGlassCard(borderColor = NeonBlueStart.copy(alpha = 0.50f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.Settings, contentDescription = null, tint = NeonBlueStart)
                        Text("WebRTC & Auto-Connect Config", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Auto-Connect All Devices", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                text = "Link child devices automatically with WebRTC 5 FPS auto-start & reconnect",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(checked = autoConnectAll, onCheckedChange = { autoConnectAll = it })
                    }
                    OutlinedTextField(
                        value = stunUrl,
                        onValueChange = { stunUrl = it },
                        label = { Text("WebRTC STUN Server URL") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = turnUrl,
                        onValueChange = { turnUrl = it },
                        label = { Text("Optional TURN Relay URL") },
                        placeholder = { Text("turn:your-turn-host:3478") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SessionQualityMode.entries.forEach { mode ->
                            FilterChip(
                                selected = defaultQuality == mode.key,
                                onClick = { defaultQuality = mode.key },
                                label = { Text(if (mode == SessionQualityMode.LOW_5FPS) "Auto 5 FPS" else "Adaptive 60 FPS") }
                            )
                        }
                    }
                    Button(
                        onClick = {
                            onSaveGlobalSettings(
                                pairingTtl.toIntOrNull()?.coerceIn(2, 60) ?: 10,
                                defaultQuality,
                                stunUrl,
                                turnUrl,
                                requireExplicit,
                                autoConnectAll
                            )
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("save_global_settings_button")
                    ) { Text("Save WebRTC & Global Config") }
                }
            }
        }

        item { SectionHeading("Security & Activity Logs (${filteredLogs.size})") }
        item {
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                leadingIcon = { Icon(Icons.Rounded.History, contentDescription = null) },
                label = { Text("Filter logs by action, actor, or summary") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }
        items(filteredLogs.take(40), key = { it.id }) { log ->
            AuditLogCard(log)
        }
        item { Spacer(Modifier.height(20.dp)) }
    }
}

@Composable
fun AuditLogCard(log: AuditLog) {
    NeonGlassCard(borderColor = NeonPurpleStart.copy(alpha = 0.35f)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            MonoCodeBadge(log.action)
            Text(
                text = formatTimestamp(log.createdAt),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Text(log.summary, style = MaterialTheme.typography.bodyMedium)
        Text(
            text = "Actor: ${log.actorEmail.ifBlank { log.actorUid.take(12) }} • Target: ${log.targetType}/${log.targetId.take(16)}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
