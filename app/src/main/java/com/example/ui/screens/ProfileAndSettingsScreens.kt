package com.example.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Help
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Logout
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Pin
import androidx.compose.material.icons.rounded.Policy
import androidx.compose.material.icons.rounded.ScreenShare
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import coil.compose.AsyncImage
import com.example.R
import com.example.data.model.AccountRole
import com.example.data.model.AppNotification
import com.example.data.model.GlobalSettings
import com.example.data.model.UiState
import com.example.data.model.UserProfile
import com.example.service.FamilyGuardRemoteControlService
import com.example.service.FamilyGuardSyncService
import com.example.system.DeviceTelemetrySnapshot
import com.example.system.NotificationHelper
import com.example.system.UsageStatsHelper
import com.example.ui.components.DestructiveConfirmDialog
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.MonoCodeBadge
import com.example.ui.components.NeonGlassCard
import com.example.ui.components.NeonPillButton
import com.example.ui.components.SectionHeading
import com.example.ui.components.StatusPill
import com.example.ui.components.formatTimestamp
import com.example.ui.theme.DashboardAtmosphere
import com.example.ui.theme.LocalTelemetryColors
import com.example.ui.theme.NeonBlueEnd
import com.example.ui.theme.NeonBlueStart
import com.example.ui.theme.NeonCrimsonStart
import com.example.ui.theme.NeonCyanGlow
import com.example.ui.theme.NeonEmeraldStart
import com.example.ui.theme.NeonOrangeStart
import com.example.ui.theme.NeonPurpleStart
import com.example.ui.theme.ShieldEmeraldDark
import com.example.ui.theme.ThemeMode

@Composable
fun ProfileAndSettingsScreen(
    profile: UserProfile?,
    currentEmail: String,
    role: AccountRole,
    isSuperAdminAccount: Boolean,
    previewAsUser: Boolean,
    localDeviceName: String,
    telemetry: DeviceTelemetrySnapshot,
    globalSettings: GlobalSettings,
    onToggleSuperPreview: (Boolean) -> Unit,
    onSaveProfile: (String, String, String?, String?, String, String, String, Boolean) -> Unit,
    onQuickUpdateAppearance: (String?, String?, String?, Boolean?) -> Unit,
    onUpdateGlobalControlSettings: (Boolean?, Boolean?, Boolean?, Int?) -> Unit,
    onSaveParentalPin: (String) -> Unit,
    onOpenDevices: () -> Unit,
    onOpenConnectionStatus: () -> Unit,
    onLogout: () -> Unit
) {
    val context = LocalContext.current
    val telemetryColors = LocalTelemetryColors.current
    val usageHelper = remember(context) { UsageStatsHelper(context) }

    var showEditProfileDialog by remember { mutableStateOf(false) }
    var showPinDialog by remember { mutableStateOf(false) }
    var showPrivacyDialog by remember { mutableStateOf(false) }
    var showSupportDialog by remember { mutableStateOf(false) }
    var showLogoutDialog by remember { mutableStateOf(false) }
    var langMenuOpen by remember { mutableStateOf(false) }
    var autoLogoutMenuOpen by remember { mutableStateOf(false) }

    val currentTheme = ThemeMode.fromKey(profile?.themeMode)
    val currentAtmosphere = DashboardAtmosphere.fromKey(profile?.dashboardAtmosphere)
    val currentLang = profile?.languageCode ?: "en"
    val notificationsEnabled = profile?.notificationsEnabled ?: true
    val displayTitle = profile?.displayName?.ifBlank { currentEmail.substringBefore("@") }
        ?: currentEmail.substringBefore("@").ifBlank { "FamilyGuard User" }

    val notifPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ -> }

    val usageGranted = usageHelper.hasUsageStatsPermission()
    val notifGranted = NotificationHelper.hasNotificationPermission(context)
    val cameraGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    val micGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    val locationGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
    val isRemoteControlActive by FamilyGuardRemoteControlService.isConnected.collectAsStateWithLifecycle()
    val isSyncRunning by FamilyGuardSyncService.isRunning.collectAsStateWithLifecycle()

    val isAdmin = role == AccountRole.SUPER_ADMIN || role == AccountRole.ADMIN

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Profile Header Card (Mockup 5)
        item {
            NeonGlassCard(
                borderColor = NeonBlueStart.copy(alpha = 0.65f)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box {
                        if (!profile?.photoUri.isNullOrBlank()) {
                            AsyncImage(
                                model = profile?.photoUri,
                                contentDescription = "Profile photo",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(62.dp)
                                    .clip(CircleShape)
                                    .border(2.dp, NeonCyanGlow, CircleShape)
                            )
                        } else {
                            Image(
                                painter = painterResource(id = R.drawable.img_admin_avatar_1797266625404),
                                contentDescription = "Profile avatar",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(62.dp)
                                    .clip(CircleShape)
                                    .border(2.dp, NeonCyanGlow, CircleShape)
                            )
                        }
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .size(14.dp)
                                .clip(CircleShape)
                                .background(ShieldEmeraldDark)
                                .border(2.dp, MaterialTheme.colorScheme.surface, CircleShape)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = displayTitle,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            StatusPill(
                                label = if (isAdmin) "Admin" else "Kid Mode",
                                dotColor = if (isAdmin) NeonBlueStart else ShieldEmeraldDark
                            )
                        }
                        Text(
                            text = currentEmail,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = if (isAdmin) "Admin Access • Full Control" else "Protected by FamilyGuard",
                            style = MaterialTheme.typography.labelSmall,
                            color = ShieldEmeraldDark
                        )
                    }
                    NeonPillButton(
                        label = "Edit",
                        icon = Icons.Rounded.Edit,
                        startColor = NeonPurpleStart,
                        endColor = NeonBlueStart,
                        onClick = { showEditProfileDialog = true },
                        modifier = Modifier.testTag("edit_profile_button")
                    )
                }
            }
        }

        // Super Admin Kid Mode Preview Switch
        if (isSuperAdminAccount) {
            item {
                NeonGlassCard(borderColor = NeonPurpleStart.copy(alpha = 0.55f)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Preview Kid / Normal User View", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            Text(
                                text = "Switch smoothly between Super Admin Panel and Kid Home dashboard.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = previewAsUser,
                            onCheckedChange = onToggleSuperPreview,
                            modifier = Modifier.testTag("toggle_user_preview_switch")
                        )
                    }
                }
            }
        }

        // App Settings Card (Mockup 5)
        item {
            NeonGlassCard(borderColor = NeonBlueStart.copy(alpha = 0.50f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.Settings, contentDescription = null, tint = NeonPurpleStart)
                    Text("App Settings", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                }

                if (isAdmin) {
                    SettingsActionRow(
                        icon = Icons.Rounded.Speed,
                        title = "Adaptive Live Engine",
                        subtitle = "Auto LAN / Cloud Relay with auto-reconnect",
                        trailing = { MonoCodeBadge("5 FPS AUTO") }
                    )

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }

                // Theme Accent Swatches (4 Glowing Dots) + Dark/Light toggle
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
                        Icon(Icons.Rounded.Palette, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Column {
                            Text("Theme Accent", style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = if (currentTheme == ThemeMode.LIGHT) "Crisp Ivory" else "Midnight Neon",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        listOf(
                            DashboardAtmosphere.COBALT to NeonBlueStart,
                            DashboardAtmosphere.INDIGO to NeonPurpleStart,
                            DashboardAtmosphere.EMERALD to ShieldEmeraldDark,
                            DashboardAtmosphere.ORANGE to NeonOrangeStart
                        ).forEach { (atm, swatchColor) ->
                            val selected = currentAtmosphere == atm
                            Box(
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clip(CircleShape)
                                    .clickable {
                                        onQuickUpdateAppearance(null, atm.key, null, null)
                                    }
                                    .testTag("theme_swatch_${atm.key}"),
                                contentAlignment = Alignment.Center
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(if (selected) 30.dp else 24.dp)
                                        .clip(CircleShape)
                                        .background(swatchColor)
                                        .border(
                                            width = if (selected) 2.5.dp else 1.dp,
                                            color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outline,
                                            shape = CircleShape
                                        )
                                )
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Dark Midnight Neon Mode", style = MaterialTheme.typography.bodyMedium)
                    Switch(
                        checked = currentTheme != ThemeMode.LIGHT,
                        onCheckedChange = { dark ->
                            onQuickUpdateAppearance(if (dark) "dark" else "light", null, null, null)
                        }
                    )
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                SettingsActionRow(
                    icon = Icons.Rounded.Notifications,
                    title = "Notifications",
                    subtitle = "Get safety alerts & Ask Help pings",
                    trailing = {
                        Switch(
                            checked = notificationsEnabled,
                            onCheckedChange = { onQuickUpdateAppearance(null, null, null, it) }
                        )
                    }
                )

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                val langLabel = when (currentLang) {
                    "bn" -> "বাংলা"
                    "es" -> "Español"
                    else -> "English"
                }
                SettingsActionRow(
                    icon = Icons.Rounded.Language,
                    title = "Language",
                    subtitle = "Select app language",
                    trailing = {
                        Box {
                            NeonPillButton(
                                label = langLabel,
                                startColor = NeonBlueStart,
                                endColor = NeonBlueEnd,
                                onClick = { langMenuOpen = true }
                            )
                            DropdownMenu(expanded = langMenuOpen, onDismissRequest = { langMenuOpen = false }) {
                                listOf("en" to "English", "bn" to "বাংলা", "es" to "Español").forEach { (code, label) ->
                                    DropdownMenuItem(
                                        text = { Text(label) },
                                        onClick = {
                                            langMenuOpen = false
                                            onQuickUpdateAppearance(null, null, code, null)
                                        }
                                    )
                                }
                            }
                        }
                    }
                )
            }
        }

        // Device Control Card (Mockup 5 — Admin Global Toggles)
        if (isAdmin) {
            item {
                NeonGlassCard(borderColor = ShieldEmeraldDark.copy(alpha = 0.55f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.Security, contentDescription = null, tint = ShieldEmeraldDark)
                        Text("Device Control", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    }

                    SettingsActionRow(
                        icon = Icons.Rounded.Devices,
                        title = "Connected Devices",
                        subtitle = "Manage all auto-connected devices",
                        trailing = {
                            NeonPillButton(
                                label = "Manage",
                                startColor = NeonBlueStart,
                                endColor = NeonPurpleStart,
                                onClick = onOpenDevices
                            )
                        }
                    )

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    SettingsActionRow(
                        icon = Icons.Rounded.ScreenShare,
                        title = "Screen Control",
                        subtitle = "Allow live screen viewing & remote touch",
                        trailing = {
                            Switch(
                                checked = globalSettings.screenControlEnabled,
                                onCheckedChange = { onUpdateGlobalControlSettings(it, null, null, null) },
                                modifier = Modifier.testTag("toggle_global_screen_control")
                            )
                        }
                    )

                    SettingsActionRow(
                        icon = Icons.Rounded.CameraAlt,
                        title = "Camera Access",
                        subtitle = "Allow remote live camera check-ins",
                        trailing = {
                            Switch(
                                checked = globalSettings.cameraAccessEnabled,
                                onCheckedChange = { onUpdateGlobalControlSettings(null, it, null, null) },
                                modifier = Modifier.testTag("toggle_global_camera_access")
                            )
                        }
                    )

                    SettingsActionRow(
                        icon = Icons.Rounded.Mic,
                        title = "Microphone Access",
                        subtitle = "Allow remote live microphone audio",
                        trailing = {
                            Switch(
                                checked = globalSettings.micAccessEnabled,
                                onCheckedChange = { onUpdateGlobalControlSettings(null, null, it, null) },
                                modifier = Modifier.testTag("toggle_global_mic_access")
                            )
                        }
                    )
                }
            }
        }

        // Security Card (Mockup 5)
        item {
            NeonGlassCard(borderColor = NeonOrangeStart.copy(alpha = 0.55f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.Lock, contentDescription = null, tint = NeonOrangeStart)
                    Text("Security", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                }

                SettingsActionRow(
                    icon = Icons.Rounded.Pin,
                    title = "Admin / Parental PIN",
                    subtitle = if (profile?.parentalPinHash.isNullOrBlank()) "Set a SHA-256 protected 4–8 digit PIN" else "PIN active • Tap to change",
                    trailing = {
                        NeonPillButton(
                            label = "Change",
                            startColor = NeonBlueStart,
                            endColor = NeonPurpleStart,
                            onClick = { showPinDialog = true },
                            modifier = Modifier.testTag("change_pin_button")
                        )
                    }
                )

                if (isAdmin) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    val logoutLabel = if (globalSettings.autoLogoutMinutes <= 0) "Off" else "${globalSettings.autoLogoutMinutes} min"
                    SettingsActionRow(
                        icon = Icons.Rounded.Timer,
                        title = "Auto Logout",
                        subtitle = "Logout after admin inactivity",
                        trailing = {
                            Box {
                                NeonPillButton(
                                    label = logoutLabel,
                                    startColor = NeonPurpleStart,
                                    endColor = NeonBlueStart,
                                    onClick = { autoLogoutMenuOpen = true }
                                )
                                DropdownMenu(expanded = autoLogoutMenuOpen, onDismissRequest = { autoLogoutMenuOpen = false }) {
                                    listOf(15 to "15 min", 30 to "30 min", 60 to "60 min", 0 to "Off").forEach { (mins, lbl) ->
                                        DropdownMenuItem(
                                            text = { Text(lbl) },
                                            onClick = {
                                                autoLogoutMenuOpen = false
                                                onUpdateGlobalControlSettings(null, null, null, mins)
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    )
                }
            }
        }

        // Permissions & Sync Health Card
        item {
            NeonGlassCard(borderColor = NeonCyanGlow.copy(alpha = 0.45f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.Security, contentDescription = null, tint = NeonCyanGlow)
                    Text("Permissions & Sync Health", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                }
                PermissionStatusRow(
                    title = "App Usage Access",
                    explanation = "Tracks screen time and daily app limits.",
                    granted = usageGranted,
                    actionLabel = "Settings",
                    onAction = { runCatching { context.startActivity(usageHelper.openUsageAccessSettingsIntent()) } }
                )
                PermissionStatusRow(
                    title = "Notifications",
                    explanation = "Delivers alerts, Ask Help pings, and live indicators.",
                    granted = notifGranted,
                    actionLabel = "Allow",
                    onAction = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    }
                )
                PermissionStatusRow(
                    title = "Camera, Mic & Foreground GPS",
                    explanation = "Used for live check-ins and family location map.",
                    granted = cameraGranted && micGranted && locationGranted,
                    actionLabel = "App Info",
                    onAction = {
                        runCatching {
                            val i = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                            context.startActivity(i)
                        }
                    }
                )
                val bgProtectionOk = isRemoteControlActive || isSyncRunning
                PermissionStatusRow(
                    title = "Background Protection & Sync",
                    explanation = if (bgProtectionOk) "Device protection & background sync active." else "Tap Inspect to check connection & protection services.",
                    granted = bgProtectionOk,
                    actionLabel = "Inspect",
                    onAction = onOpenConnectionStatus
                )
            }
        }

        // About Card (Mockup 5)
        item {
            NeonGlassCard(borderColor = NeonBlueStart.copy(alpha = 0.40f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.Info, contentDescription = null, tint = NeonCyanGlow)
                    Text("About", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                }
                SettingsActionRow(
                    icon = Icons.Rounded.Info,
                    title = "App Version",
                    subtitle = "v1.0.0 • Family Safety & Sync",
                    trailing = { StatusPill(label = "Up to Date", dotColor = ShieldEmeraldDark) }
                )
                SettingsActionRow(
                    icon = Icons.Rounded.Policy,
                    title = "Privacy Policy",
                    subtitle = "View transparent data & permissions policy",
                    trailing = { TextButton(onClick = { showPrivacyDialog = true }) { Text("View") } }
                )
                SettingsActionRow(
                    icon = Icons.Rounded.Help,
                    title = "Help & Support",
                    subtitle = "Connection & troubleshooting guide",
                    trailing = { TextButton(onClick = { showSupportDialog = true }) { Text("Info") } }
                )
            }
        }

        // Secure Logout
        item {
            Button(
                onClick = { showLogoutDialog = true },
                colors = ButtonDefaults.buttonColors(containerColor = NeonCrimsonStart),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("logout_button")
            ) {
                Icon(Icons.Rounded.Logout, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Log Out Securely", fontWeight = FontWeight.Bold)
            }
        }

        item { Spacer(Modifier.height(20.dp)) }
    }

    if (showEditProfileDialog) {
        EditProfileDialog(
            initialDisplayName = profile?.displayName.orEmpty(),
            initialDeviceName = localDeviceName,
            initialPhone = profile?.phoneNumber.orEmpty(),
            initialPhotoUri = profile?.photoUri,
            onDismiss = { showEditProfileDialog = false },
            onSave = { name, devName, phone, uri ->
                onSaveProfile(
                    name,
                    devName,
                    phone.ifBlank { null },
                    uri,
                    currentTheme.key,
                    currentAtmosphere.key,
                    currentLang,
                    notificationsEnabled
                )
                showEditProfileDialog = false
            }
        )
    }

    if (showPinDialog) {
        var pinInput by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showPinDialog = false },
            title = { Text("Update Security PIN") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Enter a 4–8 digit PIN. Stored securely using SHA-256 hashing.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedTextField(
                        value = pinInput,
                        onValueChange = { pinInput = it.filter { ch -> ch.isDigit() }.take(8) },
                        label = { Text("New 4–8 Digit PIN") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onSaveParentalPin(pinInput)
                        showPinDialog = false
                    },
                    enabled = pinInput.length in 4..8
                ) { Text("Save PIN") }
            },
            dismissButton = { TextButton(onClick = { showPinDialog = false }) { Text("Cancel") } }
        )
    }

    if (showPrivacyDialog) {
        AlertDialog(
            onDismissRequest = { showPrivacyDialog = false },
            title = { Text("FamilyGuard Privacy Policy") },
            text = {
                Text(
                    "FamilyGuard operates with transparent family safety controls:\n• Remote sessions work strictly within your linked family account.\n• Location uses foreground GPS while the app is syncing.\n• Activity logs are automatically cleaned up every 7 days and bounded within a compact 20 MB storage cap.",
                    style = MaterialTheme.typography.bodySmall
                )
            },
            confirmButton = { Button(onClick = { showPrivacyDialog = false }) { Text("Got It") } }
        )
    }

    if (showSupportDialog) {
        AlertDialog(
            onDismissRequest = { showSupportDialog = false },
            title = { Text("Help & Troubleshooting") },
            text = {
                Text(
                    "• Auto-Connect: Sign in with Google on any child device; it automatically links to the Super Admin panel.\n• Auto-Reconnect: If Wi-Fi or mobile data drops, FamilyGuard reconnects automatically when signal returns.\n• Permissions: Grant Notifications, Camera, Mic, Location, and Usage Access on startup for full automation.",
                    style = MaterialTheme.typography.bodySmall
                )
            },
            confirmButton = { Button(onClick = { showSupportDialog = false }) { Text("Close") } }
        )
    }

    if (showLogoutDialog) {
        DestructiveConfirmDialog(
            title = "Log out of FamilyGuard?",
            message = "Active live sessions will stop cleanly, and this device will be marked offline until you sign in again.",
            confirmLabel = "Log Out",
            onConfirm = {
                showLogoutDialog = false
                onLogout()
            },
            onDismiss = { showLogoutDialog = false }
        )
    }
}

@Composable
private fun SettingsActionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    trailing: @Composable () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
            Column {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.width(8.dp))
        trailing()
    }
}

@Composable
private fun EditProfileDialog(
    initialDisplayName: String,
    initialDeviceName: String,
    initialPhone: String,
    initialPhotoUri: String?,
    onDismiss: () -> Unit,
    onSave: (String, String, String, String?) -> Unit
) {
    var displayName by remember { mutableStateOf(initialDisplayName) }
    var deviceName by remember { mutableStateOf(initialDeviceName) }
    var phone by remember { mutableStateOf(initialPhone) }
    var photoUri by remember { mutableStateOf(initialPhotoUri) }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri -> if (uri != null) photoUri = uri.toString() }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit Profile") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = {
                        photoPickerLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (photoUri.isNullOrBlank()) "Choose Custom Avatar Photo" else "Change Avatar Photo")
                }
                OutlinedTextField(
                    value = displayName,
                    onValueChange = { displayName = it },
                    label = { Text("Display Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = deviceName,
                    onValueChange = { deviceName = it },
                    label = { Text("This Device Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = phone,
                    onValueChange = { phone = it },
                    label = { Text("Contact Phone (Optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(displayName, deviceName, phone, photoUri) },
                modifier = Modifier.testTag("save_profile_button")
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun PermissionStatusRow(
    title: String,
    explanation: String,
    granted: Boolean,
    actionLabel: String,
    onAction: () -> Unit
) {
    val telemetry = LocalTelemetryColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.Top
        ) {
            Icon(
                imageVector = if (granted) Icons.Rounded.CheckCircle else Icons.Rounded.Warning,
                contentDescription = if (granted) "Granted" else "Needs attention",
                tint = if (granted) telemetry.online else telemetry.warning,
                modifier = Modifier.size(18.dp)
            )
            Column {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(explanation, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.width(8.dp))
        OutlinedButton(onClick = onAction) { Text(actionLabel) }
    }
}

@Composable
fun NotificationsCenterScreen(
    notificationsState: UiState<List<AppNotification>>,
    onMarkRead: (String) -> Unit
) {
    val telemetry = LocalTelemetryColors.current
    val itemsList = (notificationsState as? UiState.Success)?.data.orEmpty()

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            SectionHeading("Safety & System Alerts (${itemsList.count { !it.read }} unread)")
        }
        if (itemsList.isEmpty()) {
            item {
                EmptyStateCard(
                    icon = Icons.Rounded.NotificationsNone,
                    title = "All caught up",
                    message = "Ask Help alerts, family device updates, and app limit warnings appear here in real time."
                )
            }
        } else {
            items(itemsList, key = { it.id }) { notif ->
                NeonGlassCard(
                    borderColor = if (!notif.read) NeonBlueStart.copy(alpha = 0.7f) else null,
                    onClick = { if (!notif.read) onMarkRead(notif.id) }
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Notifications,
                                contentDescription = null,
                                tint = if (!notif.read) NeonBlueStart else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(notif.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        }
                        StatusPill(
                            label = notif.category.uppercase(),
                            dotColor = if (!notif.read) NeonBlueStart else telemetry.online
                        )
                    }
                    Text(notif.body, style = MaterialTheme.typography.bodyMedium)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(formatTimestamp(notif.createdAt), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (!notif.read) MonoCodeBadge("TAP TO MARK READ")
                    }
                }
            }
        }
        item { Spacer(Modifier.height(20.dp)) }
    }
}
