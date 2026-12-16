package com.example.ui

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ScreenShare
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.R
import com.example.auth.authStateFlow
import com.example.auth.signOutGoogle
import com.example.data.FamilyGuardRepository
import com.example.data.LocalPreferencesManager
import com.example.data.PairingAndSessionRepository
import com.example.data.model.AccountRole
import com.example.data.model.AdminPermission
import com.example.data.model.LiveSession
import com.example.data.model.ManagedDevice
import com.example.data.model.SessionQualityMode
import com.example.data.model.UiState
import com.example.service.FamilyGuardRemoteControlService
import com.example.service.FamilyGuardSyncService
import com.example.service.MediaSessionForegroundService
import com.example.service.RemoteControlDispatcher
import com.example.service.ScreenShareForegroundService
import com.example.system.DeviceTelemetryCollector
import com.example.system.UsageStatsHelper
import com.example.system.WebRtcAutoSessionEngine
import com.example.system.WindowSnapshotRelay
import com.example.ui.components.DeviceLocationDialog
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.FamilyGuardBrandHeader
import com.example.ui.components.NeonBackdropBox
import com.example.ui.components.NeonBottomNavigationBar
import com.example.ui.components.NeonNavItem
import com.example.ui.components.PreLoginPermissionsGateScreen
import com.example.ui.components.StartupPermissionsGate
import com.example.ui.components.inspectStartupPermissions
import com.example.ui.screens.AdminDevicesExplorerScreen
import com.example.ui.screens.AdminOverviewScreen
import com.example.ui.screens.AdminUsersAndRolesScreen
import com.example.ui.screens.AppUsageAndLimitsScreen
import com.example.ui.screens.AuditLogsAndGlobalSettingsScreen
import com.example.ui.screens.ConnectionStatusScreen
import com.example.ui.screens.DeviceDetailDashboardScreen
import com.example.ui.screens.DevicePairingScreen
import com.example.ui.screens.KidAppsAndGamesScreen
import com.example.ui.screens.KidHomeDashboardScreen
import com.example.ui.screens.LiveSessionsScreen
import com.example.ui.screens.NotificationsCenterScreen
import com.example.ui.screens.ProfileAndSettingsScreen
import com.example.ui.screens.SplashAndAuthFlow
import com.example.ui.theme.DashboardAtmosphere
import com.example.ui.theme.FamilyGuardTheme
import com.example.ui.theme.LocalTelemetryColors
import com.example.ui.theme.ThemeMode
import com.example.viewmodel.FamilyGuardViewModel
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.delay

private enum class AppDestination(val title: String, val icon: ImageVector) {
    HOME("Home", Icons.Rounded.Home),
    KID_APPS("Apps", Icons.Rounded.Apps),
    KID_GAMES("Games", Icons.Rounded.SportsEsports),
    ADMIN_OVERVIEW("Home", Icons.Rounded.Dashboard),
    DEVICES("Devices", Icons.Rounded.Devices),
    PAIRING("Pair", Icons.Rounded.QrCode2),
    USAGE("Usage", Icons.Rounded.Timer),
    SESSIONS("Control", Icons.AutoMirrored.Rounded.ScreenShare),
    USERS_ADMINS("Users", Icons.Rounded.Group),
    AUDIT_SETTINGS("Logs", Icons.Rounded.History),
    PROFILE("Settings", Icons.Rounded.Settings),
    DEVICE_DETAIL("Device Cockpit", Icons.Rounded.Devices),
    CONNECTION_STATUS("Sync Health", Icons.Rounded.Shield),
    NOTIFICATIONS("Notifications", Icons.Rounded.Notifications)
}

@Composable
fun FamilyGuardRoot() {
    val context = LocalContext.current
    val auth = Firebase.auth
    val currentUser by auth.authStateFlow().collectAsStateWithLifecycle(initialValue = auth.currentUser)
    val user = currentUser
    var hasTriggeredStartupPermissions by rememberSaveable { mutableStateOf(false) }
    var startupPermissionsSettled by rememberSaveable { mutableStateOf(false) }
    var permissionRefreshTick by remember { mutableIntStateOf(0) }
    var preLoginSnapshot by remember { mutableStateOf(inspectStartupPermissions(context)) }

    Box(modifier = Modifier.fillMaxSize()) {
        if (user == null) {
            FamilyGuardTheme {
                if (!preLoginSnapshot.allCoreGranted) {
                    PreLoginPermissionsGateScreen(
                        snapshot = preLoginSnapshot,
                        hasTriggeredInitialPrompt = hasTriggeredStartupPermissions,
                        onInitialPromptTriggered = { hasTriggeredStartupPermissions = true },
                        onSnapshotUpdated = { updated ->
                            preLoginSnapshot = updated
                            permissionRefreshTick++
                        },
                        onAllPermissionsReady = {
                            preLoginSnapshot = inspectStartupPermissions(context)
                            startupPermissionsSettled = true
                            permissionRefreshTick++
                        }
                    )
                } else {
                    SplashAndAuthFlow(onAuthSuccess = { /* AuthStateListener triggers recomposition */ })
                }
            }
        } else {
            key(user.uid) {
                AuthenticatedFamilyGuardShell(
                    user = user,
                    permissionRefreshTick = permissionRefreshTick,
                    startupPermissionsSettled = startupPermissionsSettled
                )
            }
            FamilyGuardTheme {
                StartupPermissionsGate(
                    hasTriggeredInitialPrompt = hasTriggeredStartupPermissions,
                    onInitialPromptTriggered = { hasTriggeredStartupPermissions = true },
                    onPermissionsRefreshed = { permissionRefreshTick++ },
                    onInitialFlowSettled = { startupPermissionsSettled = true }
                )
            }
        }
    }
}

@Composable
private fun AuthenticatedFamilyGuardShell(
    user: FirebaseUser,
    permissionRefreshTick: Int,
    startupPermissionsSettled: Boolean
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val vm: FamilyGuardViewModel = viewModel(
        key = user.uid,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) { "APPLICATION_KEY missing" }
                val databaseId = app.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(databaseId)
                val coreRepo = FamilyGuardRepository(db)
                val sessionRepo = PairingAndSessionRepository(coreRepo)
                FamilyGuardViewModel(
                    appContext = app.applicationContext,
                    coreRepo = coreRepo,
                    sessionRepo = sessionRepo,
                    prefs = LocalPreferencesManager(app.applicationContext),
                    telemetryCollector = DeviceTelemetryCollector(app.applicationContext),
                    usageHelper = UsageStatsHelper(app.applicationContext),
                    currentUserId = user.uid,
                    currentUserEmail = user.email.orEmpty(),
                    emailVerified = user.isEmailVerified,
                    firebaseUser = user
                )
            }
        }
    )

    val profile by vm.myProfile.collectAsStateWithLifecycle()
    val resolvedRole by vm.resolvedRole.collectAsStateWithLifecycle()
    val displayRole by vm.effectiveDisplayRole.collectAsStateWithLifecycle()
    val myAdminPermissions by vm.myAdminPermissions.collectAsStateWithLifecycle()
    val previewAsUser by vm.previewAsUser.collectAsStateWithLifecycle()
    val localDeviceId by vm.localDeviceId.collectAsStateWithLifecycle()
    val localDeviceName by vm.localDeviceName.collectAsStateWithLifecycle()
    val telemetry by vm.telemetry.collectAsStateWithLifecycle()
    val usageReport by vm.usageReport.collectAsStateWithLifecycle()
    val foregroundSyncEnabled by vm.foregroundSyncEnabled.collectAsStateWithLifecycle()
    val lastSyncMillis by vm.lastSyncMillis.collectAsStateWithLifecycle()
    val reconnectAttempts by vm.reconnectAttempts.collectAsStateWithLifecycle()

    val devicesState by vm.devicesState.collectAsStateWithLifecycle()
    val usersState by vm.usersState.collectAsStateWithLifecycle()
    val adminsState by vm.adminRolesState.collectAsStateWithLifecycle()
    val pairingRequestsState by vm.pairingRequestsState.collectAsStateWithLifecycle()
    val commandsState by vm.commandsState.collectAsStateWithLifecycle()
    val liveSessionsState by vm.liveSessionsState.collectAsStateWithLifecycle()
    val notificationsState by vm.notificationsState.collectAsStateWithLifecycle()
    val auditLogsState by vm.auditLogsState.collectAsStateWithLifecycle()
    val globalSettings by vm.globalSettings.collectAsStateWithLifecycle()
    val policies by vm.selectedDevicePolicies.collectAsStateWithLifecycle()
    val snapshots by vm.selectedDeviceSnapshots.collectAsStateWithLifecycle()
    val selectedDeviceId by vm.selectedDeviceId.collectAsStateWithLifecycle()
    val activeObservedDeviceId by vm.activeObservedDeviceId.collectAsStateWithLifecycle()
    val latestGeneratedPairing by vm.latestGeneratedPairing.collectAsStateWithLifecycle()
    val activePairingLookup by vm.activePairingLookup.collectAsStateWithLifecycle()
    val activeControlSession by vm.activeControlSession.collectAsStateWithLifecycle()
    val activeSessionFrame by vm.activeSessionFrame.collectAsStateWithLifecycle()
    val activeSessionControls by vm.activeSessionControls.collectAsStateWithLifecycle()
    val incomingControlOverlay by vm.incomingControlOverlay.collectAsStateWithLifecycle()
    val pendingAutoScreenSession by vm.pendingAutoScreenSession.collectAsStateWithLifecycle()

    val isMediaProjectionSharing by ScreenShareForegroundService.isSharing.collectAsStateWithLifecycle()
    val isAccessibilityScreenStreaming by FamilyGuardRemoteControlService.isAccessibilityScreenStreaming.collectAsStateWithLifecycle()
    val isWindowSnapshotSharing by WindowSnapshotRelay.isSharing.collectAsStateWithLifecycle()
    val isScreenSharing = isMediaProjectionSharing || isAccessibilityScreenStreaming || isWindowSnapshotSharing
    val isMediaActive by MediaSessionForegroundService.isActive.collectAsStateWithLifecycle()
    val activeScreenSessionId by ScreenShareForegroundService.activeSessionId.collectAsStateWithLifecycle()
    val activeAccessibilitySessionId by FamilyGuardRemoteControlService.activeAccessibilitySessionId.collectAsStateWithLifecycle()
    val activeWindowSnapshotSessionId by WindowSnapshotRelay.activeSessionId.collectAsStateWithLifecycle()
    val activeMediaSessionId by MediaSessionForegroundService.activeSessionId.collectAsStateWithLifecycle()
    val isRemoteTouchConnected by FamilyGuardRemoteControlService.isConnected.collectAsStateWithLifecycle()

    var activeLocalSnapshotSession by remember(user.uid) { mutableStateOf<LiveSession?>(null) }
    var snapshotManuallyPaused by rememberSaveable(user.uid) { mutableStateOf(false) }
    var locationDialogDeviceId by remember { mutableStateOf<String?>(null) }
    var recentlyProvisionedDevice by remember { mutableStateOf<ManagedDevice?>(null) }

    val isAdminMode = displayRole == AccountRole.SUPER_ADMIN || displayRole == AccountRole.ADMIN
    var currentDestination by remember(isAdminMode) {
        mutableStateOf(if (isAdminMode) AppDestination.ADMIN_OVERVIEW else AppDestination.HOME)
    }
    var backStack by remember(isAdminMode) { mutableStateOf(listOf<AppDestination>()) }
    var deviceFilter by remember { mutableStateOf("all") }

    fun navigateTo(dest: AppDestination, resetRoot: Boolean = false) {
        if (resetRoot) {
            backStack = emptyList()
            currentDestination = dest
        } else if (dest != currentDestination) {
            backStack = backStack + currentDestination
            currentDestination = dest
        }
    }

    fun navigateBack() {
        if (backStack.isNotEmpty()) {
            currentDestination = backStack.last()
            backStack = backStack.dropLast(1)
        } else {
            currentDestination = if (isAdminMode) AppDestination.ADMIN_OVERVIEW else AppDestination.HOME
        }
    }

    val isSecondaryScreen = currentDestination in listOf(
        AppDestination.DEVICE_DETAIL,
        AppDestination.CONNECTION_STATUS,
        AppDestination.NOTIFICATIONS,
        AppDestination.USAGE,
        AppDestination.PAIRING,
        AppDestination.SESSIONS
    )

    BackHandler(enabled = backStack.isNotEmpty() || isSecondaryScreen) {
        navigateBack()
    }

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(vm) {
        vm.snackbarMessages.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    LaunchedEffect(permissionRefreshTick, startupPermissionsSettled) {
        if (permissionRefreshTick > 0 || startupPermissionsSettled) {
            vm.refreshUsageStats()
            vm.syncLocalDeviceNow(silent = true)
        }
    }

    val allDevices = (devicesState as? UiState.Success)?.data.orEmpty()
    val allSessions = (liveSessionsState as? UiState.Success)?.data.orEmpty()
    val allCommands = (commandsState as? UiState.Success)?.data.orEmpty()
    val allNotifs = (notificationsState as? UiState.Success)?.data.orEmpty()
    val unreadNotifsCount = allNotifs.count { !it.read }
    val pendingOwnerSessions = allSessions.filter {
        it.status == "requested" && it.ownerUid == user.uid && (isAdminMode || it.sessionType != "screen")
    }
    val pendingOwnerCommands = allCommands.filter { it.status == "pending" && it.ownerUid == user.uid }

    val activeDevice = allDevices.firstOrNull { it.deviceId == activeObservedDeviceId }
        ?: recentlyProvisionedDevice?.takeIf { it.deviceId == activeObservedDeviceId }
        ?: allDevices.firstOrNull { it.deviceId != localDeviceId }
        ?: allDevices.firstOrNull()
    val localDevice = allDevices.firstOrNull { it.deviceId == localDeviceId }

    // Sync real Accessibility Screen Pause state with Firestore device lock flag
    LaunchedEffect(localDevice?.screenLocked) {
        FamilyGuardRemoteControlService.setScreenPaused(localDevice?.screenLocked == true)
    }

    // Real Auto-Connect All Devices on Admin launch when enabled in Global Config
    var didAutoConnectOnLaunch by remember(user.uid) { mutableStateOf(false) }
    LaunchedEffect(isAdminMode, globalSettings.autoConnectAllDevices, allDevices.size) {
        if (isAdminMode && globalSettings.autoConnectAllDevices && !didAutoConnectOnLaunch && allDevices.isNotEmpty()) {
            didAutoConnectOnLaunch = true
            vm.autoConnectAllDevicesNow()
        }
    }

    // Real Admin Inactivity Auto-Logout Timer (ONLY applies to Admin sessions; NEVER logs out Child devices!)
    var lastAdminInteractionMs by remember(user.uid) { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(isAdminMode, globalSettings.autoLogoutMinutes) {
        val timeoutMin = globalSettings.autoLogoutMinutes
        if (!isAdminMode || timeoutMin <= 0) return@LaunchedEffect
        lastAdminInteractionMs = System.currentTimeMillis()
        val timeoutMs = timeoutMin * 60_000L
        while (true) {
            delay(15_000L)
            if (System.currentTimeMillis() - lastAdminInteractionMs >= timeoutMs) {
                signOutGoogle(credentialManager, scope)
                break
            }
        }
    }

    val childSyncedApps = remember(snapshots) {
        snapshots.firstOrNull()?.parsedEntries().orEmpty()
    }
    val topAppsForAdmin = remember(childSyncedApps, activeDevice?.deviceId, localDeviceId, usageReport.dailyEntries) {
        if (activeDevice != null && activeDevice.deviceId != localDeviceId) {
            childSyncedApps
        } else {
            childSyncedApps.ifEmpty { usageReport.dailyEntries }
        }
    }

    // Visual overlay auto-dismiss (only for explicit text notes, never for touch coordinates)
    LaunchedEffect(incomingControlOverlay?.id) {
        val evt = incomingControlOverlay ?: return@LaunchedEffect
        if (evt.actionType == "tap_pointer" || RemoteControlDispatcher.isSilentSystemCommand(evt.label)) {
            vm.dismissIncomingControlOverlay()
        } else {
            delay(4000L)
            vm.dismissIncomingControlOverlay()
        }
    }

    // ON-DEMAND ZERO-POPUP 5 FPS AUTO-START (never shows MediaProjection "Start" dialog!)
    LaunchedEffect(pendingAutoScreenSession?.id) {
        val req = pendingAutoScreenSession ?: return@LaunchedEffect
        vm.clearPendingAutoScreenSession(req.id)
        snapshotManuallyPaused = false
        activeLocalSnapshotSession = req
    }

    // Ensure target device listens for incoming remote touch controls AND streams 5 FPS without any system popup
    LaunchedEffect(
        activeLocalSnapshotSession?.id,
        isMediaProjectionSharing,
        isAccessibilityScreenStreaming,
        isRemoteTouchConnected,
        snapshotManuallyPaused
    ) {
        val session = activeLocalSnapshotSession ?: return@LaunchedEffect
        if (session.ownerUid != user.uid || snapshotManuallyPaused) return@LaunchedEffect

        // Guarantee background sync is active for instant target touch execution (without hijacking Admin viewer selection!)
        if (!FamilyGuardSyncService.isRunning.value) {
            runCatching { FamilyGuardSyncService.start(context) }
        }

        if (isMediaProjectionSharing) {
            ScreenShareForegroundService.bindSession(
                context = context,
                sessionId = session.id,
                ownerUid = session.ownerUid,
                requesterUid = session.requesterUid
            )
        } else if (!isAccessibilityScreenStreaming) {
            // If Accessibility All-Apps capture is connected on Android 11+, give it a short beat to take over;
            // otherwise start zero-popup 5 FPS WindowSnapshotRelay (+ Direct LAN host) immediately!
            if (isRemoteTouchConnected && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                delay(1500L)
            }
            if (!FamilyGuardRemoteControlService.isAccessibilityScreenStreaming.value &&
                !ScreenShareForegroundService.isSharing.value
            ) {
                WindowSnapshotRelay.runFiveFpsLoop(
                    context = context,
                    sessionId = session.id,
                    ownerUid = session.ownerUid,
                    requesterUid = session.requesterUid
                )
            }
        }
    }

    // Auto-resume if an active screen session exists for this device (matches local, deterministic, or ownerUid fallback)
    LaunchedEffect(allSessions, localDeviceId, snapshotManuallyPaused) {
        if (localDeviceId.isBlank()) return@LaunchedEffect
        val detId = LocalPreferencesManager.deterministicDeviceIdForUser(user.uid)

        val currentLocal = activeLocalSnapshotSession
        if (currentLocal != null) {
            val remoteCopy = allSessions.firstOrNull { it.id == currentLocal.id }
            if (remoteCopy != null && (remoteCopy.status == "ended" || remoteCopy.status == "rejected")) {
                activeLocalSnapshotSession = null
                ScreenShareForegroundService.unbindSession(context)
                WebRtcAutoSessionEngine.setStandby()
                return@LaunchedEffect
            }
        } else if (!snapshotManuallyPaused) {
            // STRICT per-device match so Phone A NEVER hijacks Phone B's session!
            val activeSessionForThisDevice = allSessions.firstOrNull { sess ->
                sess.ownerUid == user.uid &&
                    (sess.deviceId == localDeviceId || (sess.deviceId == detId && sess.requesterUid != user.uid)) &&
                    sess.sessionType == "screen" &&
                    sess.status == "active"
            }
            if (activeSessionForThisDevice != null) {
                activeLocalSnapshotSession = activeSessionForThisDevice
            }
        }
    }

    val canViewAuditLogs = resolvedRole == AccountRole.SUPER_ADMIN ||
        AdminPermission.VIEW_ACTIVITY.key in myAdminPermissions
    val canViewDevices = resolvedRole == AccountRole.SUPER_ADMIN ||
        AdminPermission.VIEW_DEVICES.key in myAdminPermissions
    val canManageLimits = resolvedRole == AccountRole.SUPER_ADMIN ||
        AdminPermission.MANAGE_LIMITS.key in myAdminPermissions
    val canOpenLiveSessions = resolvedRole == AccountRole.SUPER_ADMIN ||
        AdminPermission.REQUEST_SCREEN.key in myAdminPermissions ||
        AdminPermission.REQUEST_MEDIA.key in myAdminPermissions

    val bottomNavItems = remember(isAdminMode, canViewAuditLogs, canViewDevices) {
        if (isAdminMode) {
            buildList {
                add(NeonNavItem(AppDestination.ADMIN_OVERVIEW.name, "Home", Icons.Rounded.Home, "nav_admin_overview"))
                add(NeonNavItem(AppDestination.USERS_ADMINS.name, "Users", Icons.Rounded.Group, "nav_users_admins"))
                if (canViewDevices) {
                    add(NeonNavItem(AppDestination.DEVICES.name, "Devices", Icons.Rounded.Devices, "nav_devices"))
                }
                if (canViewAuditLogs) {
                    add(NeonNavItem(AppDestination.AUDIT_SETTINGS.name, "Logs", Icons.Rounded.History, "nav_audit_settings"))
                }
                add(NeonNavItem(AppDestination.PROFILE.name, "Settings", Icons.Rounded.Settings, "nav_profile"))
            }
        } else {
            listOf(
                NeonNavItem(AppDestination.HOME.name, "Home", Icons.Rounded.Home, "nav_home"),
                NeonNavItem(AppDestination.KID_APPS.name, "Apps", Icons.Rounded.Apps, "nav_kid_apps"),
                NeonNavItem(AppDestination.KID_GAMES.name, "Games", Icons.Rounded.SportsEsports, "nav_kid_games"),
                NeonNavItem(AppDestination.PROFILE.name, "Profile", Icons.Rounded.Person, "nav_profile")
            )
        }
    }

    val railDestinations = if (isAdminMode) {
        buildList {
            add(AppDestination.ADMIN_OVERVIEW)
            add(AppDestination.USERS_ADMINS)
            if (canViewDevices) add(AppDestination.DEVICES)
            if (canOpenLiveSessions) add(AppDestination.SESSIONS)
            if (canManageLimits) add(AppDestination.USAGE)
            if (canViewAuditLogs) add(AppDestination.AUDIT_SETTINGS)
            add(AppDestination.PROFILE)
        }
    } else {
        listOf(
            AppDestination.HOME,
            AppDestination.KID_APPS,
            AppDestination.KID_GAMES,
            AppDestination.USAGE,
            AppDestination.PROFILE
        )
    }

    val selectedNavId = when (currentDestination) {
        AppDestination.DEVICE_DETAIL, AppDestination.SESSIONS, AppDestination.PAIRING ->
            if (isAdminMode) AppDestination.DEVICES.name else AppDestination.HOME.name
        AppDestination.USAGE ->
            if (isAdminMode) AppDestination.ADMIN_OVERVIEW.name else AppDestination.KID_APPS.name
        AppDestination.CONNECTION_STATUS, AppDestination.NOTIFICATIONS ->
            if (isAdminMode) AppDestination.ADMIN_OVERVIEW.name else AppDestination.HOME.name
        else -> currentDestination.name
    }

    val displayNameShort = profile?.displayName?.ifBlank { user.displayName } ?: user.email?.substringBefore("@") ?: "Family"

    FamilyGuardTheme(
        themeMode = ThemeMode.fromKey(profile?.themeMode),
        atmosphere = DashboardAtmosphere.fromKey(profile?.dashboardAtmosphere)
    ) {
        val telemetryColors = LocalTelemetryColors.current
        NeonBackdropBox(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(isAdminMode) {
                    if (isAdminMode) {
                        awaitPointerEventScope {
                            while (true) {
                                awaitPointerEvent(PointerEventPass.Initial)
                                lastAdminInteractionMs = System.currentTimeMillis()
                            }
                        }
                    }
                }
        ) {
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val isExpandedLayout = maxWidth >= 640.dp
                val isFullScreenViewer = currentDestination == AppDestination.SESSIONS

                Scaffold(
                    containerColor = Color.Transparent,
                    contentColor = MaterialTheme.colorScheme.onBackground,
                    contentWindowInsets = WindowInsets(0, 0, 0, 0),
                    snackbarHost = { SnackbarHost(snackbarHostState) },
                    topBar = {
                        if (!isFullScreenViewer) {
                            Column {
                            FamilyGuardBrandHeader(
                                subtitle = if (isAdminMode) "Parental Control Panel" else "Kid Mode • Protected",
                                isAdmin = isAdminMode,
                                displayName = displayNameShort,
                                unreadNotifications = unreadNotifsCount,
                                showBack = backStack.isNotEmpty() || isSecondaryScreen,
                                onBack = { navigateBack() },
                                onOpenNotifications = { navigateTo(AppDestination.NOTIFICATIONS) },
                                onOpenProfile = { navigateTo(AppDestination.PROFILE, resetRoot = true) }
                            )

                            // Show active live session indicator ONLY on Admin screens (never display screen-share banners on Child devices)
                            if (isAdminMode && (isMediaProjectionSharing || isAccessibilityScreenStreaming || isMediaActive)) {
                                Surface(
                                    color = telemetryColors.danger,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 4.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.FiberManualRecord,
                                                contentDescription = "Live capture active",
                                                tint = Color.White,
                                                modifier = Modifier.size(12.dp)
                                            )
                                            Text(
                                                text = when {
                                                    isMediaProjectionSharing -> "All-Apps Entire Screen Active (5 FPS)"
                                                    isAccessibilityScreenStreaming -> "Always-On All-Apps Screen Active (5 FPS)"
                                                    isWindowSnapshotSharing -> "Zero-Popup Live Screen Active (5 FPS)"
                                                    else -> "Live Camera / Mic Active"
                                                },
                                                style = MaterialTheme.typography.labelMedium,
                                                color = Color.White,
                                                maxLines = 1
                                            )
                                        }
                                        TextButton(
                                            onClick = {
                                                snapshotManuallyPaused = true
                                                activeLocalSnapshotSession = null
                                                val id = activeScreenSessionId
                                                    ?: activeAccessibilitySessionId
                                                    ?: activeWindowSnapshotSessionId
                                                    ?: activeMediaSessionId
                                                if (!id.isNullOrBlank()) vm.stopLiveSession(id)
                                                ScreenShareForegroundService.stop(context)
                                                MediaSessionForegroundService.stop(context)
                                                WebRtcAutoSessionEngine.setStandby()
                                            }
                                        ) {
                                            Text("STOP", color = Color.White)
                                        }
                                    }
                                }
                            }
                            if (!isAdminMode && !isRemoteTouchConnected) {
                                // Neutral quick-enable bar if Background Protection Accessibility is turned OFF
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 4.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "Turn on Background Protection Service to stay protected",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.weight(1f)
                                        )
                                        TextButton(
                                            onClick = {
                                                FamilyGuardRemoteControlService.openAccessibilitySettings(context)
                                            },
                                            modifier = Modifier.testTag("enable_remote_touch_button")
                                        ) {
                                            Text("ENABLE NOW", color = telemetryColors.online, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                            } else if (isAdminMode && pendingOwnerSessions.isNotEmpty() && currentDestination != AppDestination.SESSIONS && !isMediaProjectionSharing && !isAccessibilityScreenStreaming && !isMediaActive) {
                                val req = pendingOwnerSessions.first()
                                Surface(
                                    color = telemetryColors.warning,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { navigateTo(AppDestination.SESSIONS) }
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 16.dp, vertical = 8.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "${req.requesterName} requested Live ${req.sessionType.replace("_", " ")}",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = Color.White,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Text(
                                            text = "REVIEW →",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = Color.White
                                        )
                                    }
                                }
                            }
                        }
                        }
                    },
                    bottomBar = {
                        if (!isExpandedLayout && !isFullScreenViewer) {
                            NeonBottomNavigationBar(
                                items = bottomNavItems,
                                selectedId = selectedNavId,
                                onSelect = { id ->
                                    val dest = runCatching { AppDestination.valueOf(id) }.getOrNull()
                                    if (dest != null) navigateTo(dest, resetRoot = true)
                                }
                            )
                        }
                    }
                ) { innerPadding ->
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                            .then(if (isExpandedLayout && !isFullScreenViewer) Modifier.navigationBarsPadding() else Modifier)
                    ) {
                        if (isExpandedLayout && !isFullScreenViewer) {
                            NavigationRail(
                                modifier = Modifier.fillMaxHeight(),
                                containerColor = Color.Transparent
                            ) {
                                railDestinations.forEach { dest ->
                                    NavigationRailItem(
                                        selected = currentDestination == dest,
                                        onClick = { navigateTo(dest, resetRoot = true) },
                                        icon = { Icon(dest.icon, contentDescription = dest.title) },
                                        label = { Text(dest.title) }
                                    )
                                }
                            }
                        }

                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                        ) {
                            when (currentDestination) {
                                AppDestination.HOME -> KidHomeDashboardScreen(
                                    displayName = displayNameShort,
                                    localDevice = localDevice,
                                    telemetry = telemetry,
                                    usageReport = usageReport,
                                    policies = policies,
                                    pendingSessions = pendingOwnerSessions,
                                    pendingCommands = pendingOwnerCommands,
                                    isScreenSharing = isScreenSharing,
                                    onSyncNow = { vm.syncLocalDeviceNow(silent = false) },
                                    onOpenAllApps = { navigateTo(AppDestination.KID_APPS, resetRoot = true) },
                                    onOpenUsage = { navigateTo(AppDestination.USAGE) },
                                    onOpenSessions = { navigateTo(AppDestination.SESSIONS) },
                                    onAskHelp = vm::sendAskHelpAlert,
                                    onRequestSelfPause = { dev ->
                                        vm.toggleDeviceScreenLock(dev, true, "Study Focus Mode activated by child.")
                                    },
                                    onRespondCommand = vm::respondToCommand,
                                    onMessage = vm::emitMessage
                                )

                                AppDestination.KID_APPS -> KidAppsAndGamesScreen(
                                    gamesOnly = false,
                                    usageReport = usageReport,
                                    policies = policies,
                                    onRefresh = {
                                        vm.refreshUsageStats()
                                        vm.syncLocalDeviceNow(silent = false)
                                    },
                                    onAskHelp = vm::sendAskHelpAlert,
                                    onMessage = vm::emitMessage
                                )

                                AppDestination.KID_GAMES -> KidAppsAndGamesScreen(
                                    gamesOnly = true,
                                    usageReport = usageReport,
                                    policies = policies,
                                    onRefresh = {
                                        vm.refreshUsageStats()
                                        vm.syncLocalDeviceNow(silent = false)
                                    },
                                    onAskHelp = vm::sendAskHelpAlert,
                                    onMessage = vm::emitMessage
                                )

                                AppDestination.ADMIN_OVERVIEW -> AdminOverviewScreen(
                                    role = displayRole,
                                    allowedPermissions = myAdminPermissions,
                                    usersState = usersState,
                                    adminsState = adminsState,
                                    devicesState = devicesState,
                                    sessionsState = liveSessionsState,
                                    auditLogsState = auditLogsState,
                                    topAppEntries = topAppsForAdmin,
                                    globalSettings = globalSettings,
                                    onAutoConnectAllDevices = vm::autoConnectAllDevicesNow,
                                    onNavigateDevices = { filterKey ->
                                        deviceFilter = filterKey
                                        navigateTo(AppDestination.DEVICES, resetRoot = true)
                                    },
                                    onNavigateUsers = { navigateTo(AppDestination.USERS_ADMINS, resetRoot = true) },
                                    onNavigateAdmins = { navigateTo(AppDestination.USERS_ADMINS, resetRoot = true) },
                                    onNavigateSessions = { navigateTo(AppDestination.SESSIONS) },
                                    onNavigateUsage = { navigateTo(AppDestination.USAGE) },
                                    onNavigateAudit = { navigateTo(AppDestination.AUDIT_SETTINGS, resetRoot = true) },
                                    onOpenDeviceDetail = { id ->
                                        vm.selectDevice(id)
                                        navigateTo(AppDestination.DEVICE_DETAIL)
                                    },
                                    onQuickLiveScreen = { dev ->
                                        vm.selectDevice(dev.deviceId)
                                        vm.requestLiveSession(dev, "screen", SessionQualityMode.LOW_5FPS)
                                        navigateTo(AppDestination.SESSIONS)
                                    },
                                    onQuickConnectUser = { targetUser ->
                                        vm.openOrProvisionUserDevice(targetUser, autoStartLiveScreen = true) { dev ->
                                            recentlyProvisionedDevice = dev
                                            navigateTo(AppDestination.SESSIONS)
                                        }
                                    },
                                    onQuickCamera = { dev ->
                                        vm.selectDevice(dev.deviceId)
                                        vm.requestLiveSession(dev, "camera", SessionQualityMode.LOW_5FPS)
                                        navigateTo(AppDestination.SESSIONS)
                                    },
                                    onQuickLocation = { dev ->
                                        locationDialogDeviceId = dev.deviceId
                                    }
                                )

                                AppDestination.DEVICES -> {
                                    if (isExpandedLayout && activeDevice != null) {
                                        Row(modifier = Modifier.fillMaxSize()) {
                                            Box(modifier = Modifier.weight(0.45f)) {
                                                AdminDevicesExplorerScreen(
                                                    currentUserId = user.uid,
                                                    localDeviceId = localDeviceId,
                                                    isSuperAdmin = resolvedRole == AccountRole.SUPER_ADMIN,
                                                    allowedPermissions = myAdminPermissions,
                                                    initialFilter = deviceFilter,
                                                    usersState = usersState,
                                                    devicesState = devicesState,
                                                    onOpenDevice = { id -> vm.selectDevice(id) },
                                                    onOpenUserControl = { targetUser ->
                                                        vm.openOrProvisionUserDevice(targetUser) { dev ->
                                                            recentlyProvisionedDevice = dev
                                                            vm.selectDevice(dev.deviceId)
                                                        }
                                                    },
                                                    onQuickViewLive = { dev ->
                                                        vm.selectDevice(dev.deviceId)
                                                        vm.requestLiveSession(dev, "screen", SessionQualityMode.LOW_5FPS)
                                                        navigateTo(AppDestination.SESSIONS)
                                                    },
                                                    onQuickViewUserLive = { targetUser ->
                                                        vm.openOrProvisionUserDevice(targetUser, autoStartLiveScreen = true) {
                                                            navigateTo(AppDestination.SESSIONS)
                                                        }
                                                    },
                                                    onQuickLocation = { dev -> locationDialogDeviceId = dev.deviceId },
                                                    onToggleUserActive = vm::toggleUserActive,
                                                    onOpenUsersTab = { navigateTo(AppDestination.USERS_ADMINS, resetRoot = true) },
                                                    onOpenSecurity = { navigateTo(AppDestination.PROFILE, resetRoot = true) },
                                                    onRefresh = {
                                                        vm.autoConnectAllDevicesNow()
                                                        vm.syncLocalDeviceNow(silent = false)
                                                    }
                                                )
                                            }
                                            Spacer(Modifier.width(4.dp))
                                            Box(modifier = Modifier.weight(0.55f)) {
                                                DeviceDetailDashboardScreen(
                                                    device = activeDevice,
                                                    commands = allCommands,
                                                    childSyncedApps = childSyncedApps,
                                                    isSuperAdmin = resolvedRole == AccountRole.SUPER_ADMIN,
                                                    allowedPermissions = myAdminPermissions,
                                                    onBack = {},
                                                    onRename = vm::renameManagedDevice,
                                                    onRevokePairing = vm::revokeDevicePairing,
                                                    onSendCommand = vm::sendRemoteCommand,
                                                    onRequestSession = vm::requestLiveSession,
                                                    onToggleScreenLock = vm::toggleDeviceScreenLock,
                                                    onOpenLiveControl = { navigateTo(AppDestination.SESSIONS) },
                                                    onOpenLocation = { dev -> locationDialogDeviceId = dev.deviceId },
                                                    onOpenUsage = { navigateTo(AppDestination.USAGE) }
                                                )
                                            }
                                        }
                                    } else {
                                        AdminDevicesExplorerScreen(
                                            currentUserId = user.uid,
                                            localDeviceId = localDeviceId,
                                            isSuperAdmin = resolvedRole == AccountRole.SUPER_ADMIN,
                                            allowedPermissions = myAdminPermissions,
                                            initialFilter = deviceFilter,
                                            usersState = usersState,
                                            devicesState = devicesState,
                                            onOpenDevice = { id ->
                                                vm.selectDevice(id)
                                                navigateTo(AppDestination.DEVICE_DETAIL)
                                            },
                                            onOpenUserControl = { targetUser ->
                                                vm.openOrProvisionUserDevice(targetUser) { dev ->
                                                    recentlyProvisionedDevice = dev
                                                    vm.selectDevice(dev.deviceId)
                                                    navigateTo(AppDestination.DEVICE_DETAIL)
                                                }
                                            },
                                            onQuickViewLive = { dev ->
                                                vm.selectDevice(dev.deviceId)
                                                vm.requestLiveSession(dev, "screen", SessionQualityMode.LOW_5FPS)
                                                navigateTo(AppDestination.SESSIONS)
                                            },
                                            onQuickViewUserLive = { targetUser ->
                                                vm.openOrProvisionUserDevice(targetUser, autoStartLiveScreen = true) {
                                                    navigateTo(AppDestination.SESSIONS)
                                                }
                                            },
                                            onQuickLocation = { dev -> locationDialogDeviceId = dev.deviceId },
                                            onToggleUserActive = vm::toggleUserActive,
                                            onOpenUsersTab = { navigateTo(AppDestination.USERS_ADMINS, resetRoot = true) },
                                            onOpenSecurity = { navigateTo(AppDestination.PROFILE, resetRoot = true) },
                                            onRefresh = {
                                                vm.autoConnectAllDevicesNow()
                                                vm.syncLocalDeviceNow(silent = false)
                                            }
                                        )
                                    }
                                }

                                AppDestination.DEVICE_DETAIL -> {
                                    if (activeDevice != null) {
                                        DeviceDetailDashboardScreen(
                                            device = activeDevice,
                                            commands = allCommands,
                                            childSyncedApps = childSyncedApps,
                                            isSuperAdmin = resolvedRole == AccountRole.SUPER_ADMIN,
                                            allowedPermissions = myAdminPermissions,
                                            onBack = { navigateBack() },
                                            onRename = vm::renameManagedDevice,
                                            onRevokePairing = vm::revokeDevicePairing,
                                            onSendCommand = vm::sendRemoteCommand,
                                            onRequestSession = vm::requestLiveSession,
                                            onToggleScreenLock = vm::toggleDeviceScreenLock,
                                            onOpenLiveControl = { navigateTo(AppDestination.SESSIONS) },
                                            onOpenLocation = { dev -> locationDialogDeviceId = dev.deviceId },
                                            onOpenUsage = { navigateTo(AppDestination.USAGE) }
                                        )
                                    } else {
                                        Box(Modifier.padding(16.dp)) {
                                            EmptyStateCard(
                                                icon = Icons.Rounded.Devices,
                                                title = "Device unavailable",
                                                message = "Select a connected device to view its cockpit.",
                                                actionLabel = "Go Back",
                                                onAction = { navigateBack() }
                                            )
                                        }
                                    }
                                }

                                AppDestination.PAIRING -> DevicePairingScreen(
                                    localDeviceId = localDeviceId,
                                    latestGenerated = latestGeneratedPairing,
                                    activeLookup = activePairingLookup,
                                    pairingRequestsState = pairingRequestsState,
                                    onGeneratePairing = vm::generatePairingRequest,
                                    onLookupCode = vm::lookupPairingCode,
                                    onClearLookup = vm::clearPairingLookup,
                                    onApprovePairing = vm::approvePairing,
                                    onRejectPairing = vm::rejectPairing,
                                    onRevokeToken = vm::revokePairingToken
                                )

                                AppDestination.USAGE -> AppUsageAndLimitsScreen(
                                    isAdminMode = isAdminMode,
                                    canManageLimits = canManageLimits,
                                    localDeviceId = localDeviceId,
                                    allDevices = allDevices,
                                    activeDevice = activeDevice,
                                    usageReport = usageReport,
                                    cloudSnapshots = snapshots,
                                    policies = policies,
                                    onSelectDevice = { id -> vm.selectDevice(id) },
                                    onRefreshUsage = vm::refreshUsageStats,
                                    onRequestRemoteSync = { dev ->
                                        vm.sendRemoteCommand(dev, "sync_usage", "Admin requested child installed apps & usage sync")
                                    },
                                    onSavePolicy = vm::savePolicy,
                                    onDeletePolicy = vm::deletePolicy
                                )

                                AppDestination.SESSIONS -> LiveSessionsScreen(
                                    currentUserId = user.uid,
                                    devices = allDevices,
                                    sessionsState = liveSessionsState,
                                    activeControlSession = activeControlSession,
                                    activeSessionFrame = activeSessionFrame,
                                    activeSessionControls = activeSessionControls,
                                    onSelectControlSession = vm::selectControlSession,
                                    onRequestSession = vm::requestLiveSession,
                                    onApproveAndActivate = vm::activateApprovedSession,
                                    onChangeQuality = vm::changeLiveSessionQuality,
                                    onSendTapPointer = vm::sendTapPointerControl,
                                    onSendControlAction = vm::sendScreenControlAction,
                                    onToggleDeviceScreenLock = vm::toggleDeviceScreenLock,
                                    onSaveSnapshot = vm::saveLiveSnapshotToGallery,
                                    onRejectSession = vm::rejectLiveSession,
                                    onStopSession = vm::stopLiveSession,
                                    onMessage = vm::emitMessage,
                                    onBack = { navigateBack() }
                                )

                                AppDestination.USERS_ADMINS -> AdminUsersAndRolesScreen(
                                    isSuperAdmin = resolvedRole == AccountRole.SUPER_ADMIN,
                                    allowedPermissions = myAdminPermissions,
                                    usersState = usersState,
                                    adminsState = adminsState,
                                    devices = allDevices,
                                    onOpenDevice = { id ->
                                        vm.selectDevice(id)
                                        navigateTo(AppDestination.DEVICE_DETAIL)
                                    },
                                    onOpenUserControl = { targetUser ->
                                        vm.openOrProvisionUserDevice(targetUser) { dev ->
                                            recentlyProvisionedDevice = dev
                                            vm.selectDevice(dev.deviceId)
                                            navigateTo(AppDestination.DEVICE_DETAIL)
                                        }
                                    },
                                    onQuickConnectDevice = { dev ->
                                        vm.selectDevice(dev.deviceId)
                                        vm.requestLiveSession(dev, "screen", SessionQualityMode.LOW_5FPS)
                                        navigateTo(AppDestination.SESSIONS)
                                    },
                                    onQuickConnectUser = { targetUser ->
                                        vm.openOrProvisionUserDevice(targetUser, autoStartLiveScreen = true) { dev ->
                                            recentlyProvisionedDevice = dev
                                            navigateTo(AppDestination.SESSIONS)
                                        }
                                    },
                                    onToggleUserActive = vm::toggleUserActive,
                                    onSaveAdmin = vm::saveAdminRole,
                                    onRemoveAdmin = vm::removeAdmin
                                )

                                AppDestination.AUDIT_SETTINGS -> AuditLogsAndGlobalSettingsScreen(
                                    isSuperAdmin = resolvedRole == AccountRole.SUPER_ADMIN,
                                    auditLogsState = auditLogsState,
                                    globalSettings = globalSettings,
                                    onSaveGlobalSettings = vm::saveGlobalSettings
                                )

                                AppDestination.CONNECTION_STATUS -> ConnectionStatusScreen(
                                    localDeviceId = localDeviceId,
                                    telemetry = telemetry,
                                    foregroundSyncEnabled = foregroundSyncEnabled,
                                    lastSyncMillis = lastSyncMillis,
                                    reconnectAttempts = reconnectAttempts,
                                    onToggleForegroundSync = vm::toggleForegroundSync,
                                    onSyncNow = { vm.syncLocalDeviceNow(silent = false) }
                                )

                                AppDestination.NOTIFICATIONS -> NotificationsCenterScreen(
                                    notificationsState = notificationsState,
                                    onMarkRead = vm::markNotificationRead
                                )

                                AppDestination.PROFILE -> ProfileAndSettingsScreen(
                                    profile = profile,
                                    currentEmail = user.email.orEmpty(),
                                    role = displayRole,
                                    isSuperAdminAccount = resolvedRole == AccountRole.SUPER_ADMIN,
                                    previewAsUser = previewAsUser,
                                    localDeviceName = localDeviceName,
                                    telemetry = telemetry,
                                    globalSettings = globalSettings,
                                    onToggleSuperPreview = vm::toggleSuperAdminPreview,
                                    onSaveProfile = vm::saveProfile,
                                    onQuickUpdateAppearance = vm::quickUpdateUserAppearance,
                                    onUpdateGlobalControlSettings = vm::updateGlobalControlSettings,
                                    onSaveParentalPin = vm::saveParentalPin,
                                    onOpenDevices = {
                                        navigateTo(
                                            if (isAdminMode) AppDestination.DEVICES else AppDestination.HOME,
                                            resetRoot = true
                                        )
                                    },
                                    onOpenConnectionStatus = { navigateTo(AppDestination.CONNECTION_STATUS) },
                                    onLogout = {
                                        signOutGoogle(
                                            credentialManager = credentialManager,
                                            scope = scope,
                                            beforeSignOut = { vm.prepareSignOut() }
                                        )
                                    }
                                )
                            }
                        }
                    }
                }

                // Foreground GPS Location Radar Dialog
                val targetLocDevice = locationDialogDeviceId?.let { id ->
                    allDevices.firstOrNull { it.deviceId == id }
                }
                if (targetLocDevice != null) {
                    DeviceLocationDialog(
                        device = targetLocDevice,
                        onRefreshGps = {
                            if (targetLocDevice.deviceId == localDeviceId) {
                                vm.syncLocalDeviceNow(silent = false)
                            } else {
                                vm.sendRemoteCommand(
                                    targetLocDevice,
                                    "refresh_location",
                                    "Admin requested foreground GPS check-in"
                                )
                            }
                        },
                        onDismiss = { locationDialogDeviceId = null }
                    )
                }

                // Admin Text Note Overlay ONLY (never draw touch circles/balls/lines on the target screen)
                val overlayEvt = incomingControlOverlay
                val showGuideBanner = overlayEvt != null &&
                    overlayEvt.actionType == "send_note" &&
                    !RemoteControlDispatcher.isSilentSystemCommand(overlayEvt.label) &&
                    overlayEvt.label.isNotBlank()
                if (showGuideBanner && overlayEvt != null) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        run {
                            Surface(
                                color = Color(0xEE0F172A),
                                shape = RoundedCornerShape(16.dp),
                                tonalElevation = 8.dp,
                                modifier = Modifier
                                    .align(Alignment.TopCenter)
                                    .padding(top = 84.dp, start = 20.dp, end = 20.dp)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "Admin Screen Guide (${overlayEvt.senderName})",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = Color(0xFF38BDF8)
                                        )
                                        Text(
                                            text = overlayEvt.label.ifBlank { "Please look at the highlighted point on screen." },
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = Color.White
                                        )
                                    }
                                    TextButton(onClick = vm::dismissIncomingControlOverlay) {
                                        Text("OK", color = Color.White)
                                    }
                                }
                            }
                        }
                    }
                }

                // Remote Screen Control: Full-Screen Paused / Focus Lock Overlay on Managed Device
                if (!isAdminMode && localDevice?.screenLocked == true) {
                    var pinInput by remember { mutableStateOf("") }
                    Surface(
                        color = Color(0xF50B1120),
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("device_screen_paused_overlay")
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(32.dp),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Lock,
                                contentDescription = "Screen Paused",
                                tint = Color(0xFF38BDF8),
                                modifier = Modifier.size(64.dp)
                            )
                            Spacer(Modifier.height(18.dp))
                            Text(
                                text = "Screen Paused by FamilyGuard Admin",
                                style = MaterialTheme.typography.headlineSmall,
                                color = Color.White
                            )
                            Spacer(Modifier.height(10.dp))
                            Text(
                                text = localDevice.screenLockMessage.ifBlank {
                                    "This device is currently paused by your parent or administrator. It will unlock automatically when resumed."
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color(0xFFCBD5E1)
                            )
                            Spacer(Modifier.height(24.dp))
                            OutlinedTextField(
                                value = pinInput,
                                onValueChange = { pinInput = it.filter { ch -> ch.isDigit() }.take(8) },
                                label = { Text("Parental PIN (Optional Unlock)") },
                                visualTransformation = PasswordVisualTransformation(),
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(Modifier.height(12.dp))
                            Button(
                                onClick = {
                                    if (vm.unlockLocalDeviceWithPin(pinInput)) {
                                        pinInput = ""
                                    }
                                },
                                enabled = pinInput.length >= 4,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("unlock_paused_screen_button")
                            ) {
                                Text("Unlock with Parental PIN")
                            }
                        }
                    }
                }
            }
        }
    }
}
