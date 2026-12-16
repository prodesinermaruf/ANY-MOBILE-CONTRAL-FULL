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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddAlarm
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.LockClock
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.AppUsageEntry
import com.example.data.model.DevicePolicy
import com.example.data.model.ManagedDevice
import com.example.data.model.UsageSnapshot
import com.example.system.UsageReport
import com.example.system.UsageStatsHelper
import com.example.ui.components.AppUsageBarChart
import com.example.ui.components.DestructiveConfirmDialog
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.InstalledAppIconBox
import com.example.ui.components.NeonGlassCard
import com.example.ui.components.NeonPillButton
import com.example.ui.components.ScreenTimeDonutChart
import com.example.ui.components.StatusPill
import com.example.ui.components.formatMinutesCompact
import com.example.ui.components.isPolicyBlockedNow
import com.example.ui.components.resolveAppVisual
import com.example.ui.theme.LocalTelemetryColors
import com.example.ui.theme.NeonBlueEnd
import com.example.ui.theme.NeonBlueStart
import com.example.ui.theme.NeonCrimsonStart
import com.example.ui.theme.NeonEmeraldStart
import com.example.ui.theme.NeonOrangeStart
import com.example.ui.theme.NeonPurpleEnd
import com.example.ui.theme.NeonPurpleStart
import com.example.ui.theme.ShieldEmeraldDark
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun AppUsageAndLimitsScreen(
    isAdminMode: Boolean,
    canManageLimits: Boolean = true,
    localDeviceId: String,
    allDevices: List<ManagedDevice>,
    activeDevice: ManagedDevice?,
    usageReport: UsageReport,
    cloudSnapshots: List<UsageSnapshot>,
    policies: List<DevicePolicy>,
    onSelectDevice: (String) -> Unit,
    onRefreshUsage: () -> Unit,
    onRequestRemoteSync: (ManagedDevice) -> Unit,
    onSavePolicy: (ManagedDevice, String, String, Int, Int, Int, Int, Boolean) -> Unit,
    onDeletePolicy: (String, String) -> Unit
) {
    val context = LocalContext.current
    val telemetry = LocalTelemetryColors.current
    val usageHelper = remember(context) { UsageStatsHelper(context) }

    val isViewingRemoteChild = activeDevice != null && activeDevice.deviceId != localDeviceId
    var selectedTab by remember { mutableIntStateOf(0) } // 0 = Apps, 1 = Limits, 2 = Breakdown
    var searchQuery by remember { mutableStateOf("") }
    var deviceMenuExpanded by remember { mutableStateOf(false) }
    var editingPkg by remember { mutableStateOf<Pair<String, String>?>(null) }
    var editingExistingPolicy by remember { mutableStateOf<DevicePolicy?>(null) }
    var deletingPolicy by remember { mutableStateOf<DevicePolicy?>(null) }

    // CRITICAL FIX: When Admin views a Child device, display ONLY that Child device's synced apps from Firestore,
    // NEVER the Admin's own phone apps!
    val syncedChildApps: List<AppUsageEntry> = remember(isViewingRemoteChild, cloudSnapshots, usageReport) {
        if (isViewingRemoteChild) {
            cloudSnapshots.firstOrNull()?.parsedEntries().orEmpty()
        } else {
            val localCatalog = usageHelper.buildSyncedAppCatalog(usageReport)
            if (localCatalog.isNotEmpty()) localCatalog
            else cloudSnapshots.firstOrNull()?.parsedEntries().orEmpty()
        }
    }

    val filteredApps = remember(syncedChildApps, searchQuery) {
        val q = searchQuery.trim().lowercase(Locale.ROOT)
        if (q.isBlank()) syncedChildApps
        else syncedChildApps.filter {
            it.appName.lowercase(Locale.ROOT).contains(q) ||
                it.packageName.lowercase(Locale.ROOT).contains(q)
        }
    }

    val usedAppsOnly = remember(syncedChildApps) {
        syncedChildApps.filter { it.minutesUsed > 0 }
    }

    val totalMinutes = remember(isViewingRemoteChild, cloudSnapshots, usageReport, activeDevice) {
        if (isViewingRemoteChild) {
            cloudSnapshots.firstOrNull()?.totalMinutes ?: activeDevice?.dailyScreenTimeMinutes ?: 0
        } else {
            if (usageReport.permissionGranted) usageReport.dailyTotalMinutes
            else cloudSnapshots.firstOrNull()?.totalMinutes ?: 0
        }
    }

    val usageByPkg = remember(syncedChildApps) {
        syncedChildApps.associateBy { it.packageName }
    }

    val sortedDevices = remember(allDevices, localDeviceId) {
        allDevices.sortedWith(
            compareByDescending<ManagedDevice> { it.deviceId != localDeviceId }
                .thenByDescending { it.online }
                .thenBy { it.deviceName.lowercase(Locale.ROOT) }
        )
    }

    // FIXED TOP + SCROLLABLE MIDDLE ONLY (Eliminates awkward full-screen scrolling!)
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Pinned Header Card
        NeonGlassCard(
            borderColor = NeonBlueStart.copy(alpha = 0.55f),
            contentPadding = PaddingValues(12.dp)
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
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(11.dp))
                            .background(Brush.linearGradient(listOf(NeonBlueStart, NeonPurpleStart))),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Rounded.Apps, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
                    }
                    Column {
                        Text(
                            text = if (isViewingRemoteChild) "Child App Manager" else "App Manager & Usage",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = activeDevice?.let {
                                "${it.deviceName.ifBlank { it.model }} • ${syncedChildApps.size} apps • ${formatMinutesCompact(totalMinutes)} today"
                            } ?: "No device selected",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                NeonPillButton(
                    label = "Sync",
                    icon = Icons.Rounded.Refresh,
                    startColor = NeonBlueStart,
                    endColor = NeonPurpleStart,
                    onClick = {
                        if (isViewingRemoteChild && activeDevice != null) {
                            onRequestRemoteSync(activeDevice)
                        } else {
                            onRefreshUsage()
                        }
                    },
                    modifier = Modifier.testTag("sync_child_apps_button")
                )
            }

            // Admin Child Device Picker (Dropdown pill — zero horizontal scrolling!)
            if (isAdminMode && sortedDevices.isNotEmpty()) {
                Box {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                            .border(1.dp, NeonBlueStart.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
                            .clickable { deviceMenuExpanded = true }
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                            .testTag("usage_device_picker_button"),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.Devices, contentDescription = null, tint = ShieldEmeraldDark, modifier = Modifier.size(18.dp))
                            Text(
                                text = activeDevice?.let {
                                    val tag = if (it.deviceId == localDeviceId) "This Device" else "Child"
                                    "${it.deviceName.ifBlank { it.model }} ($tag)"
                                } ?: "Select Child Device",
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "Switch device", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    DropdownMenu(
                        expanded = deviceMenuExpanded,
                        onDismissRequest = { deviceMenuExpanded = false }
                    ) {
                        sortedDevices.forEach { dev ->
                            val isChild = dev.deviceId != localDeviceId
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = "${dev.deviceName.ifBlank { dev.model }} • ${if (isChild) "Child" else "Admin"} (${if (dev.online) "Online" else "Offline"})"
                                    )
                                },
                                onClick = {
                                    deviceMenuExpanded = false
                                    onSelectDevice(dev.deviceId)
                                }
                            )
                        }
                    }
                }
            }
        }

        // Pinned Equal-Width 3-Tab Segmented Bar (Zero horizontal scroll!)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf(
                0 to "Apps (${syncedChildApps.size})",
                1 to "Limits (${policies.size})",
                2 to "Breakdown"
            ).forEach { (idx, label) ->
                val selected = selectedTab == idx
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
                        .clickable { selectedTab = idx }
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

        if (selectedTab == 0) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                placeholder = { Text(if (isViewingRemoteChild) "Search child's installed apps…" else "Search installed apps…") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("usage_apps_search_input")
            )
        }

        // Scrollable Content Area ONLY
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(bottom = 12.dp)
        ) {
            // Permission helper only when viewing THIS device without Usage Access
            if (!isViewingRemoteChild && !usageReport.permissionGranted) {
                item {
                    NeonGlassCard(borderColor = NeonOrangeStart.copy(alpha = 0.6f), contentPadding = PaddingValues(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Enable Usage Access", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                Text(
                                    text = "Needed for daily minutes. Installed apps still sync automatically.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            NeonPillButton(
                                label = "Allow",
                                icon = Icons.Rounded.Settings,
                                startColor = NeonOrangeStart,
                                endColor = NeonCrimsonStart,
                                onClick = {
                                    runCatching { context.startActivity(usageHelper.openUsageAccessSettingsIntent()) }
                                },
                                modifier = Modifier.testTag("grant_usage_access_button")
                            )
                        }
                    }
                }
            }

            when (selectedTab) {
                0 -> {
                    // Tab 0: Child / Device Installed Apps List
                    if (filteredApps.isEmpty()) {
                        item {
                            EmptyStateCard(
                                icon = Icons.Rounded.Apps,
                                title = if (isViewingRemoteChild) "Waiting for Child App Sync" else "No matching apps",
                                message = if (isViewingRemoteChild) {
                                    "Tap Sync Child Apps below to pull the full installed app list from ${activeDevice?.deviceName ?: "this child device"}."
                                } else {
                                    "Try clearing the search query or tapping Sync."
                                },
                                actionLabel = if (isViewingRemoteChild && activeDevice != null) "Sync Child Apps Now" else "Refresh",
                                onAction = {
                                    if (isViewingRemoteChild && activeDevice != null) {
                                        onRequestRemoteSync(activeDevice)
                                    } else {
                                        onRefreshUsage()
                                    }
                                }
                            )
                        }
                    } else {
                        items(filteredApps, key = { it.packageName }) { app ->
                            val (bgColor, appIcon) = resolveAppVisual(app.appName)
                            val policy = policies.firstOrNull { it.packageName == app.packageName && it.enabled }
                            val limitHit = isPolicyBlockedNow(policy, app.minutesUsed)
                            NeonGlassCard(
                                borderColor = if (limitHit) NeonCrimsonStart.copy(alpha = 0.65f) else NeonBlueStart.copy(alpha = 0.35f),
                                contentPadding = PaddingValues(10.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    InstalledAppIconBox(
                                        packageName = app.packageName,
                                        appName = app.appName,
                                        fallbackIcon = appIcon,
                                        startColor = bgColor,
                                        endColor = bgColor.copy(alpha = 0.8f),
                                        boxSize = 40.dp,
                                        cornerRadius = 12.dp,
                                        iconSize = 20.dp
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = app.appName,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = buildString {
                                                append("Today: ${formatMinutesCompact(app.minutesUsed)}")
                                                if (policy != null) {
                                                    append(
                                                        if (policy.dailyLimitMinutes <= 0) " • Blocked Always"
                                                        else " • Limit: ${policy.dailyLimitMinutes}m"
                                                    )
                                                }
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (limitHit) NeonCrimsonStart else MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    if (activeDevice != null && canManageLimits) {
                                        NeonPillButton(
                                            label = if (policy != null) "Edit" else "Limit",
                                            icon = Icons.Rounded.AddAlarm,
                                            startColor = if (policy != null) NeonPurpleStart else NeonBlueStart,
                                            endColor = if (policy != null) NeonPurpleEnd else NeonBlueEnd,
                                            onClick = {
                                                editingExistingPolicy = policies.firstOrNull { it.packageName == app.packageName }
                                                editingPkg = app.packageName to app.appName
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                1 -> {
                    // Tab 1: Active Daily Limits
                    if (policies.isEmpty()) {
                        item {
                            EmptyStateCard(
                                icon = Icons.Rounded.LockClock,
                                title = "No app limits configured",
                                message = "Tap any app in the Apps tab to set a daily time limit and quiet-hour schedule.",
                                actionLabel = "Browse Apps",
                                onAction = { selectedTab = 0 }
                            )
                        }
                    } else {
                        items(policies, key = { it.id }) { policy ->
                            val usedToday = usageByPkg[policy.packageName]?.minutesUsed ?: 0
                            val isBlockedAlways = policy.enabled && policy.dailyLimitMinutes <= 0
                            val progress = if (isBlockedAlways) 1f else (usedToday.toFloat() / policy.dailyLimitMinutes.coerceAtLeast(1)).coerceIn(0f, 1f)
                            val barTint = when {
                                isBlockedAlways -> telemetry.danger
                                usedToday >= policy.dailyLimitMinutes -> telemetry.danger
                                progress * 100 >= policy.warningThresholdPercent -> telemetry.warning
                                else -> ShieldEmeraldDark
                            }
                            NeonGlassCard(
                                borderColor = barTint.copy(alpha = 0.55f),
                                contentPadding = PaddingValues(12.dp),
                                onClick = if (canManageLimits) {
                                    {
                                        editingExistingPolicy = policy
                                        editingPkg = policy.packageName to policy.appName
                                    }
                                } else null
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(policy.appName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                        Text(
                                            text = if (isBlockedAlways) {
                                                "Always blocked on device"
                                            } else {
                                                "Allowed ${policy.allowedStartHour}:00–${policy.allowedEndHour}:00 • Warn ${policy.warningThresholdPercent}%"
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    StatusPill(
                                        label = when {
                                            !policy.enabled -> "PAUSED"
                                            isBlockedAlways -> "BLOCKED"
                                            else -> "${usedToday}m / ${policy.dailyLimitMinutes}m"
                                        },
                                        dotColor = if (policy.enabled) barTint else MaterialTheme.colorScheme.outline
                                    )
                                    if (canManageLimits) {
                                        IconButton(onClick = { deletingPolicy = policy }) {
                                            Icon(Icons.Rounded.Delete, contentDescription = "Delete limit", tint = telemetry.danger)
                                        }
                                    }
                                }
                                LinearProgressIndicator(
                                    progress = { progress },
                                    color = barTint,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }
                }

                else -> {
                    // Tab 2: Screen Time Donut + Bar Breakdown
                    item {
                        NeonGlassCard(borderColor = NeonEmeraldStart.copy(alpha = 0.5f)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(16.dp)
                            ) {
                                ScreenTimeDonutChart(usedMinutes = totalMinutes, goalMinutes = 240)
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text("Today's Screen Time", style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        text = formatMinutesCompact(totalMinutes),
                                        style = MaterialTheme.typography.headlineMedium,
                                        color = ShieldEmeraldDark,
                                        fontWeight = FontWeight.ExtraBold
                                    )
                                    Text(
                                        text = "${syncedChildApps.size} installed • ${usedAppsOnly.size} active today",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            if (usedAppsOnly.isNotEmpty()) {
                                Spacer(Modifier.height(10.dp))
                                AppUsageBarChart(entries = usedAppsOnly)
                            }
                        }
                    }
                }
            }
        }
    }

    if (editingPkg != null && activeDevice != null) {
        val (pkg, appLabel) = editingPkg!!
        PolicyEditorDialog(
            initialPackage = pkg,
            initialAppName = appLabel,
            existing = editingExistingPolicy,
            onDismiss = { editingPkg = null },
            onSave = { pkgName, name, limitMin, startHr, endHr, warnPct, enabled ->
                onSavePolicy(activeDevice, pkgName, name, limitMin, startHr, endHr, warnPct, enabled)
                editingPkg = null
            }
        )
    }

    if (deletingPolicy != null && activeDevice != null) {
        DestructiveConfirmDialog(
            title = "Remove Time Limit?",
            message = "Delete the daily limit and schedule for ${deletingPolicy!!.appName}?",
            confirmLabel = "Delete",
            onConfirm = {
                onDeletePolicy(activeDevice.deviceId, deletingPolicy!!.id)
                deletingPolicy = null
            },
            onDismiss = { deletingPolicy = null }
        )
    }
}

@Composable
private fun PolicyEditorDialog(
    initialPackage: String,
    initialAppName: String,
    existing: DevicePolicy?,
    onDismiss: () -> Unit,
    onSave: (String, String, Int, Int, Int, Int, Boolean) -> Unit
) {
    var appName by remember { mutableStateOf(existing?.appName ?: initialAppName) }
    var packageName by remember { mutableStateOf(existing?.packageName ?: initialPackage) }
    var blockAlways by remember { mutableStateOf(existing != null && existing.dailyLimitMinutes <= 0) }
    var dailyLimit by remember {
        mutableFloatStateOf(
            if (existing != null && existing.dailyLimitMinutes > 0) existing.dailyLimitMinutes.toFloat() else 60f
        )
    }
    var startHour by remember { mutableIntStateOf(existing?.allowedStartHour ?: 7) }
    var endHour by remember { mutableIntStateOf(existing?.allowedEndHour ?: 21) }
    var warningPct by remember { mutableFloatStateOf((existing?.warningThresholdPercent ?: 85).toFloat()) }
    var enabled by remember { mutableStateOf(existing?.enabled ?: true) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Configure Time Limit", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = appName,
                    onValueChange = { appName = it },
                    label = { Text("App Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = packageName,
                    onValueChange = { packageName = it },
                    label = { Text("Package Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Block Always (0 min)", fontWeight = FontWeight.SemiBold)
                        Text(
                            text = "Prevent opening this app at any time",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = blockAlways,
                        onCheckedChange = { blockAlways = it },
                        modifier = Modifier.testTag("policy_block_always_switch")
                    )
                }
                if (!blockAlways) {
                    Text("Daily Limit: ${dailyLimit.roundToInt()} minutes", fontWeight = FontWeight.Medium)
                    Slider(
                        value = dailyLimit,
                        onValueChange = { dailyLimit = it },
                        valueRange = 10f..360f
                    )
                    Text("Warning Alert Threshold: ${warningPct.roundToInt()}%")
                    Slider(
                        value = warningPct,
                        onValueChange = { warningPct = it },
                        valueRange = 50f..95f
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = startHour.toString(),
                            onValueChange = { startHour = it.toIntOrNull()?.coerceIn(0, 23) ?: startHour },
                            label = { Text("Start Hr") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = endHour.toString(),
                            onValueChange = { endHour = it.toIntOrNull()?.coerceIn(1, 24) ?: endHour },
                            label = { Text("End Hr") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Policy Active")
                    Switch(checked = enabled, onCheckedChange = { enabled = it })
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val limitToSave = if (blockAlways) 0 else dailyLimit.roundToInt().coerceIn(1, 1440)
                    val endToSave = if (blockAlways) 0 else endHour.coerceAtLeast((startHour + 1).coerceAtMost(24))
                    onSave(
                        packageName.trim(),
                        appName.trim(),
                        limitToSave,
                        if (blockAlways) 0 else startHour.coerceIn(0, 23),
                        endToSave,
                        warningPct.roundToInt(),
                        enabled
                    )
                },
                modifier = Modifier.testTag("save_policy_button")
            ) { Text("Save Policy") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
