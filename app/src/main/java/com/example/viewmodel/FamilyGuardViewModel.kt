package com.example.viewmodel

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.FamilyGuardRepository
import com.example.data.LocalPreferencesManager
import com.example.data.PairingAndSessionRepository
import com.example.data.model.AccountRole
import com.example.data.model.AdminPermission
import com.example.data.model.AdminRole
import com.example.data.model.AppNotification
import com.example.data.model.AuditLog
import com.example.data.model.BOOTSTRAPPED_SUPER_ADMIN_EMAIL
import com.example.data.model.DeviceCommand
import com.example.data.model.DevicePolicy
import com.example.data.model.GlobalSettings
import com.example.data.model.LiveSession
import com.example.data.model.LiveSessionFrame
import com.example.data.model.ManagedDevice
import com.example.data.model.PairingRequest
import com.example.data.model.ScreenControlEvent
import com.example.data.model.SessionQualityMode
import com.example.data.model.UiState
import com.example.data.model.UsageSnapshot
import com.example.data.model.UserProfile
import com.example.data.unwrapFirestoreError
import com.example.service.FamilyGuardSyncService
import com.example.service.MediaSessionForegroundService
import com.example.service.ScreenShareForegroundService
import com.example.service.TelemetrySyncWorker
import com.example.system.DeviceTelemetryCollector
import com.example.system.DeviceTelemetrySnapshot
import com.example.system.DirectLanStreamHost
import com.example.system.NotificationHelper
import com.example.system.SnapshotStorageHelper
import com.example.system.UsageReport
import com.example.system.UsageStatsHelper
import com.example.system.WindowSnapshotRelay
import com.google.firebase.auth.FirebaseUser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class)
class FamilyGuardViewModel(
    private val appContext: Context,
    private val coreRepo: FamilyGuardRepository,
    private val sessionRepo: PairingAndSessionRepository,
    private val prefs: LocalPreferencesManager,
    private val telemetryCollector: DeviceTelemetryCollector,
    private val usageHelper: UsageStatsHelper,
    val currentUserId: String,
    val currentUserEmail: String,
    val emailVerified: Boolean,
    firebaseUser: FirebaseUser?
) : ViewModel() {

    val isBootstrappedSuperAdmin: Boolean =
        emailVerified && currentUserEmail.equals(BOOTSTRAPPED_SUPER_ADMIN_EMAIL, ignoreCase = true)

    private val _localDeviceId = MutableStateFlow("")
    val localDeviceId: StateFlow<String> = _localDeviceId.asStateFlow()

    private val _localDeviceName = MutableStateFlow("")
    val localDeviceName: StateFlow<String> = _localDeviceName.asStateFlow()

    private val _telemetry = MutableStateFlow(telemetryCollector.collectSnapshot())
    val telemetry: StateFlow<DeviceTelemetrySnapshot> = _telemetry.asStateFlow()

    private val _usageReport = MutableStateFlow(usageHelper.collectUsageReport())
    val usageReport: StateFlow<UsageReport> = _usageReport.asStateFlow()

    private val _selectedDeviceId = MutableStateFlow<String?>(null)
    val selectedDeviceId: StateFlow<String?> = _selectedDeviceId.asStateFlow()

    private val _activePairingLookup = MutableStateFlow<PairingRequest?>(null)
    val activePairingLookup: StateFlow<PairingRequest?> = _activePairingLookup.asStateFlow()

    private val _latestGeneratedPairing = MutableStateFlow<PairingRequest?>(null)
    val latestGeneratedPairing: StateFlow<PairingRequest?> = _latestGeneratedPairing.asStateFlow()

    private val _snackbarMessages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val snackbarMessages = _snackbarMessages.asSharedFlow()

    // Perspective toggle for Super Admin to preview User vs Super Admin views smoothly
    private val _previewAsUser = MutableStateFlow(false)
    val previewAsUser: StateFlow<Boolean> = _previewAsUser.asStateFlow()

    private val _selectedControlSessionId = MutableStateFlow<String?>(null)
    val selectedControlSessionId: StateFlow<String?> = _selectedControlSessionId.asStateFlow()

    private val _preferredSessionType = MutableStateFlow<String?>(null)

    private val _incomingControlOverlay = MutableStateFlow<ScreenControlEvent?>(null)
    val incomingControlOverlay: StateFlow<ScreenControlEvent?> = _incomingControlOverlay.asStateFlow()

    private val _pendingAutoScreenSession = MutableStateFlow<LiveSession?>(null)
    val pendingAutoScreenSession: StateFlow<LiveSession?> = _pendingAutoScreenSession.asStateFlow()

    private val handledCommandIds = mutableSetOf<String>()
    private val notifiedSessionIds = mutableSetOf<String>()
    private val handledControlIds = mutableSetOf<String>()

    val foregroundSyncEnabled: StateFlow<Boolean> = prefs.foregroundSyncEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), false)

    val lastSyncMillis: StateFlow<Long> = prefs.lastSyncMillis
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), 0L)

    val reconnectAttempts: StateFlow<Long> = prefs.reconnectAttempts
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), 0L)

    val myProfile: StateFlow<UserProfile?> = coreRepo.observeUserProfile(currentUserId)
        .catch { error ->
            if (unwrapFirestoreError(error) == null && error is CancellationException) throw error
            emit(null)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), null)

    val myAdminRole: StateFlow<AdminRole?> = coreRepo.observeMyAdminRole(currentUserId)
        .catch { error ->
            if (unwrapFirestoreError(error) == null && error is CancellationException) throw error
            emit(null)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), null)

    val resolvedRole: StateFlow<AccountRole> = myAdminRole
        .map { adminDoc ->
            when {
                isBootstrappedSuperAdmin -> AccountRole.SUPER_ADMIN
                adminDoc != null && adminDoc.active -> AccountRole.fromKey(adminDoc.role)
                else -> AccountRole.USER
            }
        }
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5000L),
            if (isBootstrappedSuperAdmin) AccountRole.SUPER_ADMIN else AccountRole.USER
        )

    val effectiveDisplayRole: StateFlow<AccountRole> = combine(resolvedRole, previewAsUser) { role, preview ->
        if (role == AccountRole.SUPER_ADMIN && preview) AccountRole.USER else role
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), resolvedRole.value)

    val myAdminPermissions: StateFlow<Set<String>> = combine(resolvedRole, myAdminRole) { role, adminDoc ->
        when {
            isBootstrappedSuperAdmin || role == AccountRole.SUPER_ADMIN ->
                AdminPermission.entries.map { it.key }.toSet()
            role == AccountRole.ADMIN && adminDoc != null && adminDoc.active ->
                if (adminDoc.permissions.isEmpty()) AdminPermission.entries.map { it.key }.toSet()
                else adminDoc.permissions.toSet()
            else -> emptySet()
        }
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000L),
        if (isBootstrappedSuperAdmin) AdminPermission.entries.map { it.key }.toSet() else emptySet()
    )

    fun hasAdminPermission(permission: AdminPermission): Boolean {
        val role = resolvedRole.value
        if (isBootstrappedSuperAdmin || role == AccountRole.SUPER_ADMIN) return true
        if (role != AccountRole.ADMIN) return false
        return permission.key in myAdminPermissions.value
    }

    private fun <T> Flow<T>.toUiStateFlow(fallbackMessage: String): StateFlow<UiState<T>> =
        map<T, UiState<T>> { UiState.Success(it) }
            .catch { error ->
                val firestoreError = unwrapFirestoreError(error)
                if (firestoreError == null && error is CancellationException) throw error
                val root = firestoreError ?: error
                emit(UiState.Error(root.message ?: fallbackMessage))
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    val devicesState: StateFlow<UiState<List<ManagedDevice>>> = resolvedRole
        .flatMapLatest { role -> coreRepo.observeDevicesForRole(currentUserId, isBootstrappedSuperAdmin, role) }
        .toUiStateFlow("Failed to load paired devices")

    val usersState: StateFlow<UiState<List<UserProfile>>> = resolvedRole
        .flatMapLatest { role -> coreRepo.observeUsersForRole(currentUserId, isBootstrappedSuperAdmin, role) }
        .toUiStateFlow("Failed to load users")

    val adminRolesState: StateFlow<UiState<List<AdminRole>>> = resolvedRole
        .flatMapLatest { role ->
            coreRepo.observeAdminRoles(currentUserId, isBootstrappedSuperAdmin || role == AccountRole.SUPER_ADMIN)
        }
        .toUiStateFlow("Failed to load administrators")

    val pairingRequestsState: StateFlow<UiState<List<PairingRequest>>> = resolvedRole
        .flatMapLatest { role ->
            val canViewAll = isBootstrappedSuperAdmin || role == AccountRole.SUPER_ADMIN || role == AccountRole.ADMIN
            sessionRepo.observePairingRequests(currentUserId, canViewAll)
        }
        .toUiStateFlow("Failed to load pairing requests")

    val commandsState: StateFlow<UiState<List<DeviceCommand>>> = resolvedRole
        .flatMapLatest { role ->
            val canViewAll = isBootstrappedSuperAdmin || role == AccountRole.SUPER_ADMIN || role == AccountRole.ADMIN
            sessionRepo.observeDeviceCommands(currentUserId, canViewAll)
        }
        .toUiStateFlow("Failed to load device commands")

    val liveSessionsState: StateFlow<UiState<List<LiveSession>>> = resolvedRole
        .flatMapLatest { role ->
            val canViewAll = isBootstrappedSuperAdmin || role == AccountRole.SUPER_ADMIN || role == AccountRole.ADMIN
            sessionRepo.observeLiveSessions(currentUserId, canViewAll)
        }
        .toUiStateFlow("Failed to load live sessions")

    val notificationsState: StateFlow<UiState<List<AppNotification>>> = resolvedRole
        .flatMapLatest { role ->
            coreRepo.observeNotifications(currentUserId, isBootstrappedSuperAdmin || role == AccountRole.SUPER_ADMIN)
        }
        .toUiStateFlow("Failed to load notifications")

    val auditLogsState: StateFlow<UiState<List<AuditLog>>> = resolvedRole
        .flatMapLatest { role ->
            coreRepo.observeAuditLogs(currentUserId, isBootstrappedSuperAdmin || role == AccountRole.SUPER_ADMIN)
        }
        .toUiStateFlow("Failed to load audit logs")

    val globalSettings: StateFlow<GlobalSettings> = coreRepo.observeGlobalSettings(currentUserId)
        .catch { error ->
            if (unwrapFirestoreError(error) == null && error is CancellationException) throw error
            emit(GlobalSettings())
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), GlobalSettings())

    val activeObservedDeviceId: StateFlow<String> = combine(
        selectedDeviceId,
        localDeviceId,
        devicesState,
        resolvedRole
    ) { selected, local, devState, role ->
        if (!selected.isNullOrBlank()) {
            selected
        } else if (role == AccountRole.SUPER_ADMIN || role == AccountRole.ADMIN) {
            val devices = (devState as? UiState.Success)?.data.orEmpty()
            devices.firstOrNull { it.deviceId != local && it.online }?.deviceId
                ?: devices.firstOrNull { it.deviceId != local }?.deviceId
                ?: local
        } else {
            local
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), "")

    val selectedDevicePolicies: StateFlow<List<DevicePolicy>> =
        combine(activeObservedDeviceId, resolvedRole) { devId, role -> devId to role }
            .flatMapLatest { (devId, role) ->
                if (devId.isBlank()) flowOf(emptyList())
                else coreRepo.observePolicies(devId, currentUserId, isBootstrappedSuperAdmin, role)
                    .catch { err ->
                        if (unwrapFirestoreError(err) == null && err is CancellationException) throw err
                        emit(emptyList())
                    }
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val selectedDeviceSnapshots: StateFlow<List<UsageSnapshot>> =
        combine(activeObservedDeviceId, resolvedRole) { devId, role -> devId to role }
            .flatMapLatest { (devId, role) ->
                if (devId.isBlank()) flowOf(emptyList())
                else coreRepo.observeUsageSnapshots(devId, currentUserId, isBootstrappedSuperAdmin, role)
                    .catch { err ->
                        if (unwrapFirestoreError(err) == null && err is CancellationException) throw err
                        emit(emptyList())
                    }
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val activeControlSession: StateFlow<LiveSession?> = combine(
        liveSessionsState,
        selectedControlSessionId,
        activeObservedDeviceId,
        _preferredSessionType
    ) { state, selectedId, observedDevId, preferredType ->
        val list = (state as? UiState.Success)?.data.orEmpty()
        val liveList = list.filter { it.status == "active" || it.status == "requested" }
        // STRICT per-device session matching: NEVER fall back to another device's session!
        val bySelected = if (!selectedId.isNullOrBlank()) {
            liveList.firstOrNull { it.id == selectedId }
        } else null
        bySelected
            ?: (if (observedDevId.isNotBlank() && !preferredType.isNullOrBlank()) {
                liveList.firstOrNull { it.deviceId == observedDevId && it.sessionType == preferredType && it.status == "active" }
                    ?: liveList.firstOrNull { it.deviceId == observedDevId && it.sessionType == preferredType }
            } else null)
            ?: (if (observedDevId.isNotBlank()) {
                liveList.firstOrNull { it.deviceId == observedDevId && it.status == "active" }
                    ?: liveList.firstOrNull { it.deviceId == observedDevId }
            } else null)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), null)

    val activeSessionFrame: StateFlow<LiveSessionFrame?> = activeControlSession
        .map { it?.id.orEmpty() }
        .distinctUntilChanged()
        .flatMapLatest { sessionId ->
            if (sessionId.isBlank()) flowOf(null)
            else sessionRepo.observeLatestSessionFrame(sessionId, currentUserId)
                .retryWhen { cause, attempt ->
                    val fsErr = unwrapFirestoreError(cause)
                    if (fsErr == null && cause is CancellationException) throw cause
                    if (attempt < 5L) {
                        delay(1_200L)
                        true
                    } else {
                        false
                    }
                }
                .catch { err ->
                    if (unwrapFirestoreError(err) == null && err is CancellationException) throw err
                    emit(null)
                }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), null)

    val activeSessionControls: StateFlow<List<ScreenControlEvent>> = combine(
        activeControlSession.map { it?.id.orEmpty() }.distinctUntilChanged(),
        resolvedRole
    ) { sessionId, role -> sessionId to role }
        .flatMapLatest { (sessionId, role) ->
            if (sessionId.isBlank()) flowOf(emptyList())
            else {
                val canViewAll = isBootstrappedSuperAdmin || role == AccountRole.SUPER_ADMIN || role == AccountRole.ADMIN
                sessionRepo.observeSessionControls(sessionId, currentUserId, canViewAll)
                    .catch { err ->
                        if (unwrapFirestoreError(err) == null && err is CancellationException) throw err
                        emit(emptyList())
                    }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    // Dedicated incoming-control listener strictly for THIS physical device (never hijacks Admin viewer selection)
    private val localTargetSessionControls: StateFlow<List<ScreenControlEvent>> = combine(
        liveSessionsState,
        localDeviceId,
        resolvedRole
    ) { state, localId, role ->
        val list = (state as? UiState.Success)?.data.orEmpty()
        val detId = LocalPreferencesManager.deterministicDeviceIdForUser(currentUserId)
        val targetSessId = if (localId.isBlank()) "" else {
            list.firstOrNull {
                it.status == "active" &&
                    it.ownerUid == currentUserId &&
                    (it.deviceId == localId || (it.deviceId == detId && it.requesterUid != currentUserId))
            }?.id.orEmpty()
        }
        targetSessId to role
    }.distinctUntilChanged()
        .flatMapLatest { (sessionId, role) ->
            if (sessionId.isBlank()) flowOf(emptyList())
            else {
                val canViewAll = isBootstrappedSuperAdmin || role == AccountRole.SUPER_ADMIN || role == AccountRole.ADMIN
                sessionRepo.observeSessionControls(sessionId, currentUserId, canViewAll)
                    .catch { err ->
                        if (unwrapFirestoreError(err) == null && err is CancellationException) throw err
                        emit(emptyList())
                    }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    init {
        NotificationHelper.ensureChannels(appContext)
        TelemetrySyncWorker.schedule(appContext)

        viewModelScope.launch {
            if (isBootstrappedSuperAdmin) {
                coreRepo.bootstrapAutoConnectForSuperAdmin(currentUserId)
            }
            if (firebaseUser != null) {
                coreRepo.ensureUserProfile(firebaseUser)
            }
            val devId = prefs.getOrCreateDeviceId(currentUserId)
            val devName = prefs.getDeviceName()
            _localDeviceId.value = devId
            _localDeviceName.value = devName
            // Automatically keep continuous background data sync service running on Child/Normal User devices
            // so telemetry, installed apps, GPS, and WebRTC signaling are always warm for fast Admin connect
            if (!isBootstrappedSuperAdmin && resolvedRole.value == AccountRole.USER) {
                prefs.setForegroundSyncEnabled(true)
                FamilyGuardSyncService.start(appContext)
            }
            syncLocalDeviceNow(silent = true)
            com.example.system.StorageRetentionManager.runMaintenance(
                context = appContext,
                isSuperAdmin = isBootstrappedSuperAdmin || resolvedRole.value == AccountRole.SUPER_ADMIN,
                forceCloudPurge = true
            )
        }

        // Automatically link all devices when a delegated Admin or promoted Super Admin signs in
        viewModelScope.launch {
            var didAutoLinkAdmin = isBootstrappedSuperAdmin
            resolvedRole.collect { role ->
                if (!didAutoLinkAdmin && (role == AccountRole.SUPER_ADMIN || role == AccountRole.ADMIN)) {
                    didAutoLinkAdmin = true
                    if (role == AccountRole.SUPER_ADMIN) {
                        coreRepo.bootstrapAutoConnectForSuperAdmin(currentUserId)
                    } else {
                        coreRepo.connectAdminToAllDevices(currentUserId)
                    }
                }
            }
        }

        // Auto-reconnect telemetry heartbeat & active WebRTC 5 FPS sessions whenever network returns
        viewModelScope.launch {
            telemetryCollector.observeConnectivity()
                .distinctUntilChanged()
                .collect { networkType ->
                    _telemetry.value = telemetryCollector.collectSnapshot()
                    if (networkType != "Offline" && _localDeviceId.value.isNotBlank()) {
                        syncLocalDeviceNow(silent = true)
                        // Auto-resume any active Admin-connected 5 FPS screen session on this device
                        val sessions = (liveSessionsState.value as? UiState.Success)?.data.orEmpty()
                        val detId = LocalPreferencesManager.deterministicDeviceIdForUser(currentUserId)
                        val resumable = sessions.firstOrNull {
                            it.status == "active" &&
                                it.sessionType == "screen" &&
                                it.ownerUid == currentUserId &&
                                (it.deviceId == _localDeviceId.value || it.deviceId == detId)
                        }
                        if (resumable != null && WindowSnapshotRelay.activeSessionId.value != resumable.id) {
                            _pendingAutoScreenSession.value = resumable
                        }
                    } else if (networkType == "Offline") {
                        val activeId = WindowSnapshotRelay.activeSessionId.value
                        if (!activeId.isNullOrBlank()) {
                            com.example.system.WebRtcAutoSessionEngine.markReconnecting(
                                sessionId = activeId,
                                attempt = 1,
                                reason = "Waiting for Wi-Fi / Cellular to return"
                            )
                        }
                    }
                }
        }

        // Real-time incoming command auto-executor for seamless Admin <-> Device operation
        viewModelScope.launch {
            commandsState.collect { state ->
                val list = (state as? UiState.Success)?.data ?: return@collect
                val localId = _localDeviceId.value
                val detId = LocalPreferencesManager.deterministicDeviceIdForUser(currentUserId)
                if (localId.isBlank()) return@collect
                val incoming = list.filter {
                    it.status == "pending" &&
                        it.ownerUid == currentUserId &&
                        (it.deviceId == localId || it.deviceId == detId) &&
                        it.id !in handledCommandIds
                }
                for (cmd in incoming) {
                    if (cmd.commandType in listOf(
                            "refresh_status",
                            "refresh_location",
                            "sync_usage",
                            "send_notification",
                            "pause_screen",
                            "resume_screen",
                            "restrict_app"
                        )
                    ) {
                        handledCommandIds.add(cmd.id)
                        executeIncomingCommandAutomatically(cmd)
                    }
                }
            }
        }

        // Real-time live session monitor: sync remote stop/FPS changes & auto-start background camera/mic/screen
        viewModelScope.launch {
            liveSessionsState.collect { state ->
                val sessions = (state as? UiState.Success)?.data ?: return@collect
                val sharingId = ScreenShareForegroundService.activeSessionId.value
                if (!sharingId.isNullOrBlank()) {
                    val activeDoc = sessions.firstOrNull { it.id == sharingId }
                    if (activeDoc != null) {
                        if (activeDoc.status == "ended" || activeDoc.status == "rejected") {
                            // Keep Entire-Screen MediaProjection alive in standby for instant Admin reconnect!
                            ScreenShareForegroundService.unbindSession(appContext)
                        } else if (activeDoc.targetFps != ScreenShareForegroundService.targetFps.value) {
                            ScreenShareForegroundService.updateFps(appContext, 5)
                        }
                    }
                }
                val mediaId = MediaSessionForegroundService.activeSessionId.value
                if (!mediaId.isNullOrBlank()) {
                    val activeMedia = sessions.firstOrNull { it.id == mediaId }
                    if (activeMedia != null && (activeMedia.status == "ended" || activeMedia.status == "rejected")) {
                        MediaSessionForegroundService.stop(appContext)
                    }
                }
                // Auto-start ONLY when Parent/Admin connects to THIS EXACT physical device
                val currentLocalId = _localDeviceId.value
                val detId = LocalPreferencesManager.deterministicDeviceIdForUser(currentUserId)
                val incomingReqs = if (currentLocalId.isBlank()) emptyList() else sessions.filter {
                    it.status == "requested" &&
                        it.ownerUid == currentUserId &&
                        (it.deviceId == currentLocalId || (it.deviceId == detId && it.requesterUid != currentUserId)) &&
                        it.id !in notifiedSessionIds
                }
                for (req in incomingReqs) {
                    notifiedSessionIds.add(req.id)
                    if (req.sessionType == "screen") {
                        if (!globalSettings.value.screenControlEnabled) {
                            sessionRepo.rejectLiveSession(req.id)
                            continue
                        }
                        sessionRepo.approveAndActivateSession(req, SessionQualityMode.LOW_5FPS)
                        if (ScreenShareForegroundService.isSharing.value) {
                            ScreenShareForegroundService.bindSession(
                                context = appContext,
                                sessionId = req.id,
                                ownerUid = req.ownerUid,
                                requesterUid = req.requesterUid
                            )
                        } else {
                            _pendingAutoScreenSession.value = req.copy(
                                status = "active",
                                qualityMode = SessionQualityMode.LOW_5FPS.key,
                                targetFps = 5
                            )
                        }
                    } else {
                        val needsCam = req.sessionType == "camera" || req.sessionType == "camera_mic"
                        val needsMic = req.sessionType == "microphone" || req.sessionType == "camera_mic"
                        if (needsCam && !globalSettings.value.cameraAccessEnabled) continue
                        if (needsMic && !globalSettings.value.micAccessEnabled) continue
                        val camOk = !needsCam || ContextCompat.checkSelfPermission(
                            appContext,
                            Manifest.permission.CAMERA
                        ) == PackageManager.PERMISSION_GRANTED
                        val micOk = !needsMic || ContextCompat.checkSelfPermission(
                            appContext,
                            Manifest.permission.RECORD_AUDIO
                        ) == PackageManager.PERMISSION_GRANTED
                        if (camOk && micOk) {
                            sessionRepo.approveAndActivateSession(req, SessionQualityMode.LOW_5FPS)
                            MediaSessionForegroundService.start(
                                context = appContext,
                                sessionId = req.id,
                                sessionType = req.sessionType,
                                ownerUid = req.ownerUid,
                                requesterUid = req.requesterUid
                            )
                        }
                    }
                }
                // Auto-resume ONLY if an active screen session targets THIS EXACT physical device
                val localId = _localDeviceId.value
                val detResumeId = LocalPreferencesManager.deterministicDeviceIdForUser(currentUserId)
                if (localId.isNotBlank()) {
                    val activeAdminSession = sessions.firstOrNull {
                        it.status == "active" &&
                            it.sessionType == "screen" &&
                            it.ownerUid == currentUserId &&
                            (it.deviceId == localId || (it.deviceId == detResumeId && it.requesterUid != currentUserId))
                    }
                    if (activeAdminSession != null) {
                        if (ScreenShareForegroundService.isSharing.value) {
                            if (ScreenShareForegroundService.activeSessionId.value != activeAdminSession.id) {
                                ScreenShareForegroundService.bindSession(
                                    context = appContext,
                                    sessionId = activeAdminSession.id,
                                    ownerUid = activeAdminSession.ownerUid,
                                    requesterUid = activeAdminSession.requesterUid
                                )
                            }
                        } else if (_pendingAutoScreenSession.value?.id != activeAdminSession.id) {
                            _pendingAutoScreenSession.value = activeAdminSession
                        }
                    }
                }
            }
        }

        // Real-time interactive Screen Control event executor on target device (strictly scoped to THIS device)
        viewModelScope.launch {
            localTargetSessionControls.collect { controls ->
                val incoming = controls.filter {
                    it.status == "sent" &&
                        it.ownerUid == currentUserId &&
                        it.id !in handledControlIds
                }
                for (evt in incoming) {
                    handledControlIds.add(evt.id)
                    val claimedByVm = com.example.service.RemoteControlDispatcher.claimEvent(evt.id)
                    if (evt.actionType == "send_note" &&
                        !com.example.service.RemoteControlDispatcher.isSilentSystemCommand(evt.label)
                    ) {
                        _incomingControlOverlay.value = evt
                    }
                    if (claimedByVm) {
                        when (evt.actionType) {
                            "tap_pointer" -> {
                                com.example.service.RemoteControlDispatcher.executeEvent(appContext, evt)
                            }
                            "sync_now" -> syncLocalDeviceNow(silent = true)
                            "send_note" -> {
                                if (com.example.service.RemoteControlDispatcher.isSilentSystemCommand(evt.label)) {
                                    com.example.service.RemoteControlDispatcher.executeEvent(appContext, evt)
                                } else {
                                    NotificationHelper.showAlertNotification(
                                        appContext,
                                        evt.id.hashCode(),
                                        "Admin Screen Guide (${evt.senderName})",
                                        evt.label.ifBlank { "Please check your screen." }
                                    )
                                }
                            }
                        }
                        sessionRepo.markControlEventStatus(evt.sessionId, evt.id, "executed")
                    }
                }
            }
        }
    }

    private suspend fun executeIncomingCommandAutomatically(command: DeviceCommand) {
        sessionRepo.updateCommandStatus(command.id, "running", "Auto-executing on device")
        when (command.commandType) {
            "refresh_status" -> {
                syncLocalDeviceNow(silent = true)
                sessionRepo.updateCommandStatus(command.id, "completed", "Live telemetry refreshed automatically")
            }
            "refresh_location" -> {
                syncLocalDeviceNow(silent = true)
                val snap = telemetryCollector.collectSnapshot()
                val locSummary = if (snap.latitude != null && snap.longitude != null) {
                    "GPS updated: ${snap.locationLabel.ifBlank { "${snap.latitude}, ${snap.longitude}" }}"
                } else {
                    "GPS location unavailable (enable Location permission)"
                }
                sessionRepo.updateCommandStatus(command.id, "completed", locSummary)
            }
            "sync_usage" -> {
                val report = usageHelper.collectUsageReport()
                _usageReport.value = report
                syncLocalDeviceNow(silent = true)
                evaluateLocalPolicyWarnings(report)
                sessionRepo.updateCommandStatus(command.id, "completed", "App usage synced (${report.dailyTotalMinutes} min today)")
            }
            "send_notification" -> {
                NotificationHelper.showAlertNotification(
                    appContext,
                    command.id.hashCode(),
                    "Message from ${command.issuedByName}",
                    command.payload.ifBlank { "FamilyGuard Admin check-in" }
                )
                sessionRepo.updateCommandStatus(command.id, "completed", "Notification delivered to device")
            }
            "pause_screen" -> {
                com.example.service.FamilyGuardRemoteControlService.setScreenPaused(true)
                val localDev = (devicesState.value as? UiState.Success)?.data
                    ?.firstOrNull { it.deviceId == _localDeviceId.value }
                if (localDev != null && !localDev.screenLocked) {
                    runCatching {
                        coreRepo.setDeviceScreenLock(
                            localDev,
                            true,
                            command.payload.ifBlank { "Device paused by Admin." }
                        )
                    }
                }
                NotificationHelper.showAlertNotification(
                    appContext,
                    command.id.hashCode(),
                    "Screen Paused by ${command.issuedByName}",
                    command.payload.ifBlank { "This device has been paused by your FamilyGuard Admin." }
                )
                sessionRepo.updateCommandStatus(command.id, "completed", "Device screen paused and apps locked")
            }
            "resume_screen" -> {
                com.example.service.FamilyGuardRemoteControlService.setScreenPaused(false)
                val localDev = (devicesState.value as? UiState.Success)?.data
                    ?.firstOrNull { it.deviceId == _localDeviceId.value }
                if (localDev != null && localDev.screenLocked) {
                    runCatching { coreRepo.setDeviceScreenLock(localDev, false, "") }
                }
                NotificationHelper.showAlertNotification(
                    appContext,
                    command.id.hashCode(),
                    "Screen Resumed",
                    "Your device has been resumed by ${command.issuedByName}."
                )
                sessionRepo.updateCommandStatus(command.id, "completed", "Device screen resumed")
            }
            "restrict_app" -> {
                val rawPayload = command.payload.trim()
                val parts = rawPayload.split("|", limit = 2)
                val pkg = parts.firstOrNull()?.trim().orEmpty()
                val appLabel = parts.getOrNull(1)?.trim()?.takeIf { it.isNotBlank() } ?: pkg
                if (pkg.isNotBlank()) {
                    com.example.service.FamilyGuardRemoteControlService.addBlockedPackage(pkg, appLabel)
                    val localDev = (devicesState.value as? UiState.Success)?.data
                        ?.firstOrNull { it.deviceId == _localDeviceId.value }
                    if (localDev != null) {
                        runCatching {
                            coreRepo.upsertDevicePolicy(
                                device = localDev,
                                packageName = pkg,
                                appName = appLabel,
                                dailyLimitMinutes = 0,
                                allowedStartHour = 0,
                                allowedEndHour = 0,
                                warningThresholdPercent = 100,
                                enabled = true
                            )
                        }
                    }
                    NotificationHelper.showAlertNotification(
                        appContext,
                        command.id.hashCode(),
                        "App Restricted: $appLabel",
                        "$appLabel has been blocked by ${command.issuedByName}."
                    )
                    sessionRepo.updateCommandStatus(command.id, "completed", "Restricted & blocked $appLabel")
                } else {
                    sessionRepo.updateCommandStatus(command.id, "completed", "No package specified to restrict")
                }
            }
            else -> {
                sessionRepo.updateCommandStatus(command.id, "completed", "Acknowledged by device")
            }
        }
    }

    fun toggleSuperAdminPreview(previewUser: Boolean) {
        _previewAsUser.value = previewUser
    }

    fun selectDevice(deviceId: String?) {
        _selectedDeviceId.value = deviceId
    }

    fun refreshUsageStats() {
        viewModelScope.launch {
            val report = usageHelper.collectUsageReport()
            _usageReport.value = report
            syncLocalDeviceNow(silent = false)
            evaluateLocalPolicyWarnings(report)
        }
    }

    fun syncLocalDeviceNow(silent: Boolean = false) {
        viewModelScope.launch {
            val devId = _localDeviceId.value.ifBlank { prefs.getOrCreateDeviceId(currentUserId) }
            val devName = _localDeviceName.value.ifBlank { prefs.getDeviceName() }
            val snap = telemetryCollector.collectSnapshot()
            val report = usageHelper.collectUsageReport()
            _telemetry.value = snap
            _usageReport.value = report

            val syncHealth = if (!snap.online) "offline" else "healthy"

            val ownerLabel = myProfile.value?.displayName?.takeIf { it.isNotBlank() }
                ?: currentUserEmail.substringBefore("@").ifBlank { "Device Owner" }

            val res = coreRepo.registerOrHeartbeatDevice(
                deviceId = devId,
                ownerName = ownerLabel,
                deviceName = devName,
                model = snap.model,
                androidVersion = snap.androidVersion,
                appVersion = snap.appVersion,
                batteryPercent = snap.batteryPercent,
                charging = snap.charging,
                networkType = snap.networkType,
                syncHealth = syncHealth,
                foregroundSyncEnabled = FamilyGuardSyncService.isRunning.value,
                usageAccessGranted = report.permissionGranted,
                dailyScreenTimeMinutes = report.dailyTotalMinutes,
                latitude = snap.latitude,
                longitude = snap.longitude,
                locationLabel = snap.locationLabel,
                locationUpdatedAtMillis = snap.locationUpdatedAtMillis
            )

            if (res.isSuccess) {
                prefs.recordSyncHeartbeat(resetRetries = true)
                val currentDevice = (devicesState.value as? UiState.Success)?.data
                    ?.firstOrNull { it.deviceId == devId }
                val syncedApps = usageHelper.buildSyncedAppCatalog(report)
                if (syncedApps.isNotEmpty()) {
                    val assignedAdmins = currentDevice?.assignedAdminUids?.takeIf { it.isNotEmpty() }
                        ?: coreRepo.fetchAutoConnectAdminUids().filter { it != currentUserId }
                    coreRepo.uploadUsageSnapshot(
                        deviceId = devId,
                        dayKey = report.dayKey,
                        assignedAdminUids = assignedAdmins,
                        totalMinutes = report.dailyTotalMinutes,
                        entries = syncedApps
                    )
                }
                if (!silent) emitMessage("Device telemetry & ${syncedApps.size} app(s) synchronized.")
            } else {
                prefs.incrementReconnectAttempts()
                if (!silent) emitMessage(res.exceptionOrNull()?.localizedMessage ?: "Sync failed; will retry.")
            }
        }
    }

    private fun evaluateLocalPolicyWarnings(report: UsageReport) {
        val policies = selectedDevicePolicies.value.filter { it.enabled && it.deviceId == _localDeviceId.value }
        val usageMap = report.dailyEntries.associateBy { it.packageName }
        val currentHour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
        val blockedNow = mutableSetOf<String>()
        val blockedLabels = mutableMapOf<String, String>()
        for (policy in policies) {
            val used = usageMap[policy.packageName]?.minutesUsed ?: 0
            val outsideHours = if (policy.allowedStartHour == policy.allowedEndHour) {
                policy.dailyLimitMinutes <= 0
            } else if (policy.allowedStartHour < policy.allowedEndHour) {
                currentHour !in policy.allowedStartHour until policy.allowedEndHour
            } else {
                currentHour !in policy.allowedStartHour..23 && currentHour !in 0 until policy.allowedEndHour
            }
            val limitExceeded = policy.dailyLimitMinutes <= 0 || used >= policy.dailyLimitMinutes
            if (limitExceeded || outsideHours) {
                blockedNow.add(policy.packageName)
                blockedLabels[policy.packageName] = policy.appName.ifBlank { policy.packageName }
                if (report.permissionGranted) {
                    NotificationHelper.showAlertNotification(
                        appContext,
                        policy.packageName.hashCode(),
                        "App Blocked: ${policy.appName}",
                        when {
                            policy.dailyLimitMinutes <= 0 -> "${policy.appName} is currently restricted by FamilyGuard."
                            outsideHours -> "Outside allowed schedule (${policy.allowedStartHour}:00–${policy.allowedEndHour}:00)."
                            else -> "Used $used min of ${policy.dailyLimitMinutes} min allowed today."
                        }
                    )
                }
            } else if (report.permissionGranted && policy.dailyLimitMinutes > 0) {
                val ratio = (used * 100) / policy.dailyLimitMinutes
                if (ratio >= policy.warningThresholdPercent) {
                    NotificationHelper.showAlertNotification(
                        appContext,
                        policy.packageName.hashCode() + 1,
                        "Approaching Limit: ${policy.appName}",
                        "$used of ${policy.dailyLimitMinutes} min used (${ratio}%)."
                    )
                }
            }
        }
        com.example.service.FamilyGuardRemoteControlService.updateBlockedPackages(blockedNow, blockedLabels)
    }

    fun toggleForegroundSync(enabled: Boolean) {
        viewModelScope.launch {
            prefs.setForegroundSyncEnabled(enabled)
            if (enabled) {
                FamilyGuardSyncService.start(appContext)
                emitMessage("Transparent background sync service started.")
            } else {
                FamilyGuardSyncService.stop(appContext)
                emitMessage("Background foreground service stopped. Periodic WorkManager sync remains active.")
            }
            syncLocalDeviceNow(silent = true)
        }
    }

    // --- PROFILE & SETTINGS ACTIONS ---

    fun saveProfile(
        displayName: String,
        deviceName: String,
        phoneNumber: String?,
        photoUri: String?,
        themeMode: String,
        dashboardAtmosphere: String,
        languageCode: String,
        notificationsEnabled: Boolean
    ) {
        viewModelScope.launch {
            val profileRes = coreRepo.updateUserProfile(
                displayName = displayName,
                phoneNumber = phoneNumber,
                photoUri = photoUri,
                themeMode = themeMode,
                dashboardAtmosphere = dashboardAtmosphere,
                languageCode = languageCode,
                notificationsEnabled = notificationsEnabled
            )
            if (deviceName.isNotBlank() && deviceName != _localDeviceName.value) {
                prefs.setDeviceName(deviceName)
                _localDeviceName.value = deviceName
                if (_localDeviceId.value.isNotBlank()) {
                    coreRepo.renameDevice(_localDeviceId.value, deviceName)
                }
            }
            if (profileRes.isSuccess) emitMessage("Profile & settings saved.")
            else emitMessage(profileRes.exceptionOrNull()?.localizedMessage ?: "Failed to save profile.")
        }
    }

    fun quickUpdateUserAppearance(
        themeMode: String? = null,
        dashboardAtmosphere: String? = null,
        languageCode: String? = null,
        notificationsEnabled: Boolean? = null
    ) {
        viewModelScope.launch {
            val current = myProfile.value
            val displayName = current?.displayName?.ifBlank { currentUserEmail.substringBefore("@") }
                ?: currentUserEmail.substringBefore("@").ifBlank { "FamilyGuard User" }
            val res = coreRepo.updateUserProfile(
                displayName = displayName,
                phoneNumber = current?.phoneNumber,
                photoUri = current?.photoUri,
                themeMode = themeMode ?: current?.themeMode ?: "dark",
                dashboardAtmosphere = dashboardAtmosphere ?: current?.dashboardAtmosphere ?: "cobalt",
                languageCode = languageCode ?: current?.languageCode ?: "en",
                notificationsEnabled = notificationsEnabled ?: current?.notificationsEnabled ?: true
            )
            if (res.isFailure) {
                emitMessage(res.exceptionOrNull()?.localizedMessage ?: "Could not save setting.")
            }
        }
    }

    fun sendAskHelpAlert(note: String = "Your child tapped Ask Help in FamilyGuard and needs assistance.") {
        viewModelScope.launch {
            val localDev = (devicesState.value as? UiState.Success)?.data
                ?.firstOrNull { it.deviceId == _localDeviceId.value }
            val deviceName = localDev?.deviceName?.ifBlank { _localDeviceName.value } ?: _localDeviceName.value.ifBlank { "Family Device" }
            val senderName = myProfile.value?.displayName?.ifBlank { currentUserEmail.substringBefore("@") } ?: "Family Member"
            val adminTargets = buildList {
                addAll(localDev?.assignedAdminUids.orEmpty())
                addAll(myProfile.value?.assignedAdminUids.orEmpty())
                addAll(globalSettings.value.autoConnectAdminUids)
            }.filter { it.isNotBlank() && it != currentUserId }.distinct().take(10)

            val snap = telemetryCollector.collectSnapshot()
            val locHint = if (snap.locationLabel.isNotBlank()) " • Near ${snap.locationLabel}" else ""
            val body = "$senderName ($deviceName): $note$locHint"

            if (adminTargets.isEmpty()) {
                coreRepo.sendNotification(
                    recipientUid = currentUserId,
                    title = "Help Request Logged",
                    body = body,
                    category = "admin"
                )
            } else {
                adminTargets.forEach { adminUid ->
                    coreRepo.sendNotification(
                        recipientUid = adminUid,
                        title = "Ask Help Alert from $senderName",
                        body = body,
                        category = "admin"
                    )
                }
            }
            coreRepo.logAuditEvent("ASK_HELP_ALERT", "device", _localDeviceId.value.ifBlank { currentUserId }, body)
            emitMessage("Help alert sent to your FamilyGuard Admin!")
        }
    }

    fun openOrProvisionUserDevice(
        user: UserProfile,
        autoStartLiveScreen: Boolean = false,
        onReady: (ManagedDevice) -> Unit
    ) {
        viewModelScope.launch {
            val isAdmin = isBootstrappedSuperAdmin ||
                resolvedRole.value == AccountRole.SUPER_ADMIN ||
                resolvedRole.value == AccountRole.ADMIN
            val existingList = (devicesState.value as? UiState.Success)?.data.orEmpty()
            val matched = existingList.firstOrNull { it.ownerUid == user.uid && it.online }
                ?: existingList.firstOrNull { it.ownerUid == user.uid }
            if (matched != null) {
                val linked = if (isAdmin && matched.ownerUid != currentUserId) {
                    coreRepo.ensureAdminConnectedToDevice(matched).getOrDefault(matched)
                } else matched
                selectDevice(linked.deviceId)
                if (autoStartLiveScreen) {
                    requestLiveSession(linked, "screen", SessionQualityMode.LOW_5FPS)
                }
                onReady(linked)
                return@launch
            }
            val res = coreRepo.ensureDeviceForUser(user)
            res.onSuccess { provisioned ->
                val linked = if (isAdmin && provisioned.ownerUid != currentUserId) {
                    coreRepo.ensureAdminConnectedToDevice(provisioned).getOrDefault(provisioned)
                } else provisioned
                selectDevice(linked.deviceId)
                if (autoStartLiveScreen) {
                    requestLiveSession(linked, "screen", SessionQualityMode.LOW_5FPS)
                }
                onReady(linked)
            }.onFailure { err ->
                emitMessage(err.localizedMessage ?: "Could not connect to ${user.displayName}.")
            }
        }
    }

    fun saveParentalPin(pin: String) {
        if (pin.length !in 4..8 || !pin.all { it.isDigit() }) {
            emitMessage("PIN must be 4 to 8 digits.")
            return
        }
        viewModelScope.launch {
            val hash = LocalPreferencesManager.sha256Pin(pin)
            val res = coreRepo.updateParentalPinHash(hash)
            if (res.isSuccess) emitMessage("Security PIN updated.")
            else emitMessage(res.exceptionOrNull()?.localizedMessage ?: "Could not save PIN.")
        }
    }

    fun renameManagedDevice(deviceId: String, newName: String) {
        viewModelScope.launch {
            if (deviceId == _localDeviceId.value) {
                prefs.setDeviceName(newName)
                _localDeviceName.value = newName
            }
            val res = coreRepo.renameDevice(deviceId, newName)
            emitMessage(if (res.isSuccess) "Device renamed." else "Rename failed: ${res.exceptionOrNull()?.localizedMessage}")
        }
    }

    fun revokeDevicePairing(deviceId: String) {
        viewModelScope.launch {
            val res = coreRepo.revokeDevicePairing(deviceId)
            emitMessage(if (res.isSuccess) "Device pairing revoked." else "Revocation failed.")
        }
    }

    // --- PAIRING ACTIONS ---

    fun generatePairingRequest(method: String) {
        viewModelScope.launch {
            val name = myProfile.value?.displayName?.ifBlank { currentUserEmail } ?: "Guardian"
            val roleKey = resolvedRole.value.key
            val ttl = globalSettings.value.pairingTtlMinutes
            val res = sessionRepo.createPairingRequest(
                requesterName = name,
                requesterRole = roleKey,
                method = method,
                ttlMinutes = ttl,
                targetDeviceId = if (method == "device_request") _localDeviceId.value else "",
                targetDeviceName = if (method == "device_request") _localDeviceName.value else ""
            )
            res.onSuccess { created ->
                _latestGeneratedPairing.value = created
                emitMessage("Pairing code ${created.code} generated (valid ${ttl}m).")
            }.onFailure { err ->
                emitMessage(err.localizedMessage ?: "Failed to create pairing token.")
            }
        }
    }

    fun lookupPairingCode(rawCode: String) {
        viewModelScope.launch {
            val res = sessionRepo.lookupPairingRequestByCode(rawCode)
            res.onSuccess { req ->
                if (req == null) {
                    emitMessage("No pairing request found for that code.")
                } else {
                    _activePairingLookup.value = req
                }
            }.onFailure { err ->
                emitMessage(err.localizedMessage ?: "Unable to verify pairing code.")
            }
        }
    }

    fun clearPairingLookup() {
        _activePairingLookup.value = null
    }

    fun approvePairing(request: PairingRequest) {
        viewModelScope.launch {
            val devId = _localDeviceId.value.ifBlank { prefs.getOrCreateDeviceId(currentUserId) }
            val devName = _localDeviceName.value.ifBlank { prefs.getDeviceName() }
            val res = sessionRepo.approvePairingRequest(request, devId, devName)
            res.onSuccess {
                _activePairingLookup.value = null
                emitMessage("Pairing approved! Device linked safely.")
            }.onFailure { err ->
                emitMessage(err.localizedMessage ?: "Pairing approval failed.")
            }
        }
    }

    fun rejectPairing(request: PairingRequest) {
        viewModelScope.launch {
            val devId = _localDeviceId.value.ifBlank { prefs.getOrCreateDeviceId(currentUserId) }
            val devName = _localDeviceName.value.ifBlank { prefs.getDeviceName() }
            val res = sessionRepo.rejectPairingRequest(request, devId, devName)
            res.onSuccess {
                _activePairingLookup.value = null
                emitMessage("Pairing request declined.")
            }.onFailure { err ->
                emitMessage(err.localizedMessage ?: "Failed to decline request.")
            }
        }
    }

    fun revokePairingToken(requestId: String) {
        viewModelScope.launch {
            val res = sessionRepo.revokePairingRequest(requestId)
            emitMessage(if (res.isSuccess) "Pairing token revoked." else "Could not revoke token.")
        }
    }

    // --- TIME LIMIT POLICIES ---

    fun savePolicy(
        device: ManagedDevice,
        packageName: String,
        appName: String,
        dailyLimitMinutes: Int,
        allowedStartHour: Int,
        allowedEndHour: Int,
        warningThresholdPercent: Int,
        enabled: Boolean
    ) {
        if (resolvedRole.value == AccountRole.ADMIN && !hasAdminPermission(AdminPermission.MANAGE_LIMITS)) {
            emitMessage("Your Admin role does not have Manage Time Limits permission.")
            return
        }
        viewModelScope.launch {
            val res = coreRepo.upsertDevicePolicy(
                device = device,
                packageName = packageName,
                appName = appName,
                dailyLimitMinutes = dailyLimitMinutes,
                allowedStartHour = allowedStartHour,
                allowedEndHour = allowedEndHour,
                warningThresholdPercent = warningThresholdPercent,
                enabled = enabled
            )
            emitMessage(if (res.isSuccess) "Time limit saved for $appName." else "Failed to save policy.")
        }
    }

    fun deletePolicy(deviceId: String, policyId: String) {
        if (resolvedRole.value == AccountRole.ADMIN && !hasAdminPermission(AdminPermission.MANAGE_LIMITS)) {
            emitMessage("Your Admin role does not have Manage Time Limits permission.")
            return
        }
        viewModelScope.launch {
            val res = coreRepo.deleteDevicePolicy(deviceId, policyId)
            emitMessage(if (res.isSuccess) "Policy deleted." else "Could not delete policy.")
        }
    }

    // --- REMOTE COMMANDS ---

    fun sendRemoteCommand(device: ManagedDevice, commandType: String, payload: String) {
        if (resolvedRole.value == AccountRole.ADMIN && !hasAdminPermission(AdminPermission.SEND_COMMANDS)) {
            emitMessage("Your Admin role does not have Send Remote Commands permission.")
            return
        }
        viewModelScope.launch {
            val issuer = myProfile.value?.displayName?.ifBlank { currentUserEmail } ?: "Guardian"
            val res = sessionRepo.sendDeviceCommand(device, issuer, commandType, payload)
            if (res.isFailure) {
                emitMessage(res.exceptionOrNull()?.localizedMessage ?: "Failed to send command.")
            } else if (commandType == "restrict_app") {
                emitMessage("App restriction sent to ${device.deviceName}.")
            }
        }
    }

    fun respondToCommand(command: DeviceCommand, approve: Boolean) {
        viewModelScope.launch {
            if (!approve) {
                sessionRepo.updateCommandStatus(command.id, "rejected", "Declined by device owner")
                return@launch
            }
            sessionRepo.updateCommandStatus(command.id, "running", "Executing approved action")
            when (command.commandType) {
                "refresh_status" -> {
                    syncLocalDeviceNow(silent = true)
                    sessionRepo.updateCommandStatus(command.id, "completed", "Device telemetry refreshed")
                }
                "sync_usage" -> {
                    refreshUsageStats()
                    sessionRepo.updateCommandStatus(command.id, "completed", "App usage stats synchronized")
                }
                "send_notification" -> {
                    NotificationHelper.showAlertNotification(
                        appContext,
                        command.id.hashCode(),
                        "Message from ${command.issuedByName}",
                        command.payload.ifBlank { "FamilyGuard check-in" }
                    )
                    sessionRepo.updateCommandStatus(command.id, "completed", "Notification displayed")
                }
                else -> {
                    sessionRepo.updateCommandStatus(command.id, "completed", "Approved & acknowledged by owner")
                }
            }
        }
    }

    // --- LIVE SCREEN & CAMERA/MIC SESSIONS ---

    fun clearPendingAutoScreenSession(sessionId: String? = null) {
        if (sessionId == null || _pendingAutoScreenSession.value?.id == sessionId) {
            _pendingAutoScreenSession.value = null
        }
    }

    /**
     * Automatically prepares and activates a 5 FPS snapshot screen session for the local normal-user
     * device so it connects directly to the Admin dashboard without MediaProjection capture dialogs
     * or any manual connect button.
     */
    suspend fun ensureAutoLiveScreenSession(
        device: ManagedDevice,
        qualityMode: SessionQualityMode = SessionQualityMode.LOW_5FPS
    ): LiveSession? {
        val enforcedMode = SessionQualityMode.LOW_5FPS
        val existingSessions = (liveSessionsState.value as? UiState.Success)?.data.orEmpty()
        val reusable = existingSessions.firstOrNull {
            it.deviceId == device.deviceId &&
                it.ownerUid == currentUserId &&
                it.sessionType == "screen" &&
                (it.status == "active" || it.status == "requested")
        }
        if (reusable != null) {
            notifiedSessionIds.add(reusable.id)
            if (reusable.status != "active" || reusable.targetFps != 5) {
                sessionRepo.approveAndActivateSession(reusable, enforcedMode)
            }
            return reusable.copy(status = "active", qualityMode = enforcedMode.key, targetFps = 5)
        }
        val label = myProfile.value?.displayName?.ifBlank { device.deviceName } ?: device.deviceName
        val created = sessionRepo.requestLiveSession(
            device = device,
            requesterName = "$label (Auto 5 FPS)",
            sessionType = "screen",
            qualityMode = enforcedMode,
            settings = globalSettings.value
        ).getOrNull() ?: return null
        notifiedSessionIds.add(created.id)
        sessionRepo.approveAndActivateSession(created, enforcedMode)
        return created.copy(status = "active", qualityMode = enforcedMode.key, targetFps = 5)
    }

    fun requestLiveSession(device: ManagedDevice, sessionType: String, qualityMode: SessionQualityMode) {
        val neededPerm = if (sessionType == "screen") AdminPermission.REQUEST_SCREEN else AdminPermission.REQUEST_MEDIA
        if (resolvedRole.value == AccountRole.ADMIN && !hasAdminPermission(neededPerm)) {
            emitMessage("Your Admin role does not have ${neededPerm.label} permission.")
            return
        }
        val settingsSnap = globalSettings.value
        if (sessionType == "screen" && !settingsSnap.screenControlEnabled) {
            emitMessage("Screen Control is turned off in Settings → Device Control.")
            return
        }
        if ((sessionType == "camera" || sessionType == "camera_mic") && !settingsSnap.cameraAccessEnabled) {
            emitMessage("Camera Access is turned off in Settings → Device Control.")
            return
        }
        if ((sessionType == "microphone" || sessionType == "camera_mic") && !settingsSnap.micAccessEnabled) {
            emitMessage("Microphone Access is turned off in Settings → Device Control.")
            return
        }
        // Immediately lock UI selection to the EXACT device clicked so it NEVER falls back to another phone!
        _selectedDeviceId.value = device.deviceId
        _preferredSessionType.value = sessionType
        _selectedControlSessionId.value = null
        viewModelScope.launch {
            val isAdmin = isBootstrappedSuperAdmin ||
                resolvedRole.value == AccountRole.SUPER_ADMIN ||
                resolvedRole.value == AccountRole.ADMIN
            val targetDevice = if (isAdmin && device.ownerUid != currentUserId) {
                coreRepo.ensureAdminConnectedToDevice(device).getOrDefault(device)
            } else {
                device
            }
            _selectedDeviceId.value = targetDevice.deviceId
            val isSelfDevice = targetDevice.ownerUid == currentUserId && targetDevice.deviceId == _localDeviceId.value
            val enforcedQuality = if (sessionType == "screen") SessionQualityMode.LOW_5FPS else qualityMode
            val existingList = (liveSessionsState.value as? UiState.Success)?.data.orEmpty()
            val nowMs = System.currentTimeMillis()
            val matching = existingList.filter {
                it.deviceId == targetDevice.deviceId &&
                    it.sessionType == sessionType &&
                    (it.status == "active" || it.status == "requested")
            }

            // Only reuse a genuinely fresh active session (<15s old) for THIS EXACT device
            val freshActive = matching.firstOrNull { sess ->
                val updatedMs = sess.updatedAt?.toDate()?.time ?: sess.createdAt?.toDate()?.time ?: 0L
                val isFresh = updatedMs > 0L && (nowMs - updatedMs) < 15_000L
                sess.status == "active" && isFresh && (
                    sess.iceCandidates.any { it.startsWith("LAN_HOST:") } ||
                        activeSessionFrame.value?.sessionId == sess.id
                    )
            }

            if (freshActive != null) {
                _selectedControlSessionId.value = freshActive.id
                if (isSelfDevice) {
                    if (sessionType == "screen") {
                        if (!ScreenShareForegroundService.isSharing.value &&
                            !com.example.service.FamilyGuardRemoteControlService.isConnected.value
                        ) {
                            _pendingAutoScreenSession.value = freshActive.copy(
                                status = "active",
                                qualityMode = enforcedQuality.key,
                                targetFps = 5
                            )
                        }
                    } else {
                        MediaSessionForegroundService.start(
                            context = appContext,
                            sessionId = freshActive.id,
                            sessionType = sessionType,
                            ownerUid = freshActive.ownerUid,
                            requesterUid = freshActive.requesterUid
                        )
                    }
                }
                return@launch
            }

            // Close stale/dead sessions for THIS exact device + type so the new handshake starts clean
            matching.forEach { stale ->
                runCatching { sessionRepo.endLiveSession(stale.id) }
            }

            _selectedControlSessionId.value = null
            val requesterName = myProfile.value?.displayName?.ifBlank { currentUserEmail } ?: "Guardian"
            val res = sessionRepo.requestLiveSession(
                device = targetDevice,
                requesterName = requesterName,
                sessionType = sessionType,
                qualityMode = enforcedQuality,
                settings = globalSettings.value
            )
            val created = res.getOrNull()
            if (created != null && created.id.isNotBlank()) {
                _selectedControlSessionId.value = created.id
                // ONLY self-activate locally when explicitly controlling THIS exact physical phone!
                // Never self-stream when controlling another device signed into the same account.
                if (isSelfDevice && created.deviceId == _localDeviceId.value) {
                    notifiedSessionIds.add(created.id)
                    val lanCandidates = DirectLanStreamHost.start(appContext, created.id) { line ->
                        viewModelScope.launch {
                            com.example.service.RemoteControlDispatcher.executeRawSocketCommand(appContext, line)
                            com.example.service.FamilyGuardRemoteControlService.requestMirrorRefresh()
                        }
                    }
                    sessionRepo.approveAndActivateSession(created, enforcedQuality, lanCandidates)
                    if (sessionType == "screen") {
                        if (ScreenShareForegroundService.isSharing.value) {
                            ScreenShareForegroundService.bindSession(
                                context = appContext,
                                sessionId = created.id,
                                ownerUid = created.ownerUid,
                                requesterUid = created.requesterUid
                            )
                        } else {
                            _pendingAutoScreenSession.value = created.copy(
                                status = "active",
                                qualityMode = enforcedQuality.key,
                                targetFps = 5
                            )
                        }
                    } else {
                        MediaSessionForegroundService.start(
                            context = appContext,
                            sessionId = created.id,
                            sessionType = sessionType,
                            ownerUid = created.ownerUid,
                            requesterUid = created.requesterUid
                        )
                    }
                }
            }
            if (res.isFailure) {
                emitMessage(res.exceptionOrNull()?.localizedMessage ?: "Failed to connect live session.")
            }
        }
    }

    fun saveLiveSnapshotToGallery(bitmap: Bitmap, deviceName: String) {
        viewModelScope.launch {
            val res = SnapshotStorageHelper.saveBitmapToGallery(appContext, bitmap, deviceName)
            res.onSuccess { fileName ->
                emitMessage("Snapshot saved to Pictures/FamilyGuard ($fileName)")
            }.onFailure { err ->
                emitMessage(err.localizedMessage ?: "Could not save snapshot.")
            }
        }
    }

    fun activateApprovedSession(session: LiveSession, qualityMode: SessionQualityMode) {
        viewModelScope.launch {
            val enforced = if (session.sessionType == "screen") SessionQualityMode.LOW_5FPS else qualityMode
            val res = sessionRepo.approveAndActivateSession(session, enforced)
            if (res.isFailure) {
                emitMessage(res.exceptionOrNull()?.localizedMessage ?: "Could not activate session.")
            }
        }
    }

    fun changeLiveSessionQuality(sessionId: String, qualityMode: SessionQualityMode) {
        viewModelScope.launch {
            ScreenShareForegroundService.updateFps(appContext, 5)
            sessionRepo.updateSessionQuality(sessionId, SessionQualityMode.LOW_5FPS)
        }
    }

    fun rejectLiveSession(sessionId: String) {
        viewModelScope.launch {
            sessionRepo.rejectLiveSession(sessionId)
        }
    }

    fun stopLiveSession(sessionId: String) {
        viewModelScope.launch {
            WindowSnapshotRelay.stopState()
            com.example.system.WebRtcAutoSessionEngine.setStandby()
            ScreenShareForegroundService.unbindSession(appContext)
            MediaSessionForegroundService.stop(appContext)
            sessionRepo.endLiveSession(sessionId)
        }
    }

    fun selectControlSession(sessionId: String?) {
        _selectedControlSessionId.value = sessionId
    }

    fun dismissIncomingControlOverlay() {
        _incomingControlOverlay.value = null
    }

    fun sendTapPointerControl(session: LiveSession, normX: Float, normY: Float, label: String = "Tap here") {
        viewModelScope.launch {
            val senderName = myProfile.value?.displayName?.ifBlank { currentUserEmail } ?: "Admin"
            val res = sessionRepo.sendScreenControlEvent(
                session = session,
                senderName = senderName,
                actionType = "tap_pointer",
                normX = normX.toDouble(),
                normY = normY.toDouble(),
                label = label
            )
            if (res.isFailure) {
                emitMessage(res.exceptionOrNull()?.localizedMessage ?: "Touch control unavailable until session is active.")
            }
        }
    }

    fun sendScreenControlAction(session: LiveSession, actionType: String, label: String = "") {
        viewModelScope.launch {
            val senderName = myProfile.value?.displayName?.ifBlank { currentUserEmail } ?: "Admin"
            val res = sessionRepo.sendScreenControlEvent(
                session = session,
                senderName = senderName,
                actionType = actionType,
                normX = 0.5,
                normY = 0.5,
                label = label
            )
            if (res.isFailure) {
                emitMessage(res.exceptionOrNull()?.localizedMessage ?: "Control action failed.")
            }
        }
    }

    fun toggleDeviceScreenLock(device: ManagedDevice, locked: Boolean, message: String = "") {
        if (resolvedRole.value == AccountRole.ADMIN &&
            device.ownerUid != currentUserId &&
            !hasAdminPermission(AdminPermission.SEND_COMMANDS)
        ) {
            emitMessage("Your Admin role does not have Send Remote Commands permission.")
            return
        }
        viewModelScope.launch {
            val res = coreRepo.setDeviceScreenLock(device, locked, message)
            if (res.isSuccess) {
                val issuer = myProfile.value?.displayName?.ifBlank { currentUserEmail } ?: "Admin"
                runCatching {
                    sessionRepo.sendDeviceCommand(
                        device = device,
                        issuedByName = issuer,
                        commandType = if (locked) "pause_screen" else "resume_screen",
                        payload = message
                    )
                }
                if (device.deviceId == _localDeviceId.value) {
                    com.example.service.FamilyGuardRemoteControlService.setScreenPaused(locked)
                }
                emitMessage(if (locked) "Paused screen on ${device.deviceName}." else "Resumed screen on ${device.deviceName}.")
            } else {
                emitMessage(res.exceptionOrNull()?.localizedMessage ?: "Could not update device screen pause.")
            }
        }
    }

    fun unlockLocalDeviceWithPin(pin: String): Boolean {
        val storedHash = myProfile.value?.parentalPinHash
        val localDev = (devicesState.value as? UiState.Success)?.data?.firstOrNull { it.deviceId == _localDeviceId.value }
            ?: return false
        if (storedHash.isNullOrBlank()) {
            emitMessage("Ask your FamilyGuard Admin to resume this device or set a Parental PIN first.")
            return false
        }
        val enteredHash = LocalPreferencesManager.sha256Pin(pin.trim())
        return if (enteredHash == storedHash) {
            toggleDeviceScreenLock(localDev, locked = false, message = "Unlocked locally with Parental PIN")
            true
        } else {
            emitMessage("Incorrect Parental PIN.")
            false
        }
    }

    fun autoConnectAllDevicesNow() {
        viewModelScope.launch {
            val res = if (isBootstrappedSuperAdmin || resolvedRole.value == AccountRole.SUPER_ADMIN) {
                coreRepo.bootstrapAutoConnectForSuperAdmin(currentUserId)
            } else {
                coreRepo.connectAdminToAllDevices(currentUserId)
            }
            res.onSuccess { count ->
                emitMessage(
                    if (count > 0) "Connected $count device(s) to your Admin account."
                    else "All devices are connected and ready for 1-click control."
                )
            }.onFailure { err ->
                emitMessage(err.localizedMessage ?: "Auto-connect sync failed.")
            }
        }
    }

    // --- SUPER ADMIN ACTIONS ---

    fun saveAdminRole(
        targetUid: String,
        email: String,
        displayName: String,
        role: String,
        active: Boolean,
        permissions: List<String>,
        assignedUserUids: List<String>
    ) {
        viewModelScope.launch {
            val res = coreRepo.upsertAdminRole(targetUid, email, displayName, role, active, permissions, assignedUserUids)
            emitMessage(if (res.isSuccess) "Administrator permissions saved & auto-linked." else res.exceptionOrNull()?.localizedMessage ?: "Admin update failed.")
        }
    }

    fun removeAdmin(targetUid: String) {
        viewModelScope.launch {
            val res = coreRepo.removeAdminRole(targetUid)
            emitMessage(if (res.isSuccess) "Administrator removed." else "Could not remove administrator.")
        }
    }

    fun toggleUserActive(targetUid: String, active: Boolean) {
        viewModelScope.launch {
            val res = coreRepo.setUserAccountActive(targetUid, active)
            emitMessage(if (res.isSuccess) "User account updated." else "Could not update user account.")
        }
    }

    fun markNotificationRead(notificationId: String) {
        viewModelScope.launch {
            coreRepo.markNotificationRead(notificationId)
        }
    }

    fun saveGlobalSettings(
        pairingTtlMinutes: Int,
        defaultQualityMode: String,
        stunServerUrl: String,
        turnServerUrl: String,
        requireExplicitApproval: Boolean,
        autoConnectAllDevices: Boolean = true,
        screenControlEnabled: Boolean? = null,
        cameraAccessEnabled: Boolean? = null,
        micAccessEnabled: Boolean? = null,
        autoLogoutMinutes: Int? = null
    ) {
        viewModelScope.launch {
            val res = coreRepo.updateGlobalSettings(
                pairingTtlMinutes = pairingTtlMinutes,
                defaultQualityMode = defaultQualityMode,
                stunServerUrl = stunServerUrl,
                turnServerUrl = turnServerUrl,
                requireExplicitApproval = requireExplicitApproval,
                autoConnectAllDevices = autoConnectAllDevices,
                screenControlEnabled = screenControlEnabled,
                cameraAccessEnabled = cameraAccessEnabled,
                micAccessEnabled = micAccessEnabled,
                autoLogoutMinutes = autoLogoutMinutes
            )
            emitMessage(if (res.isSuccess) "Global settings & auto-connect saved." else "Failed to update settings.")
        }
    }

    fun updateGlobalControlSettings(
        screenControlEnabled: Boolean? = null,
        cameraAccessEnabled: Boolean? = null,
        micAccessEnabled: Boolean? = null,
        autoLogoutMinutes: Int? = null
    ) {
        val current = globalSettings.value
        saveGlobalSettings(
            pairingTtlMinutes = current.pairingTtlMinutes,
            defaultQualityMode = current.defaultQualityMode,
            stunServerUrl = current.stunServerUrl,
            turnServerUrl = current.turnServerUrl,
            requireExplicitApproval = current.requireExplicitApproval,
            autoConnectAllDevices = current.autoConnectAllDevices,
            screenControlEnabled = screenControlEnabled ?: current.screenControlEnabled,
            cameraAccessEnabled = cameraAccessEnabled ?: current.cameraAccessEnabled,
            micAccessEnabled = micAccessEnabled ?: current.micAccessEnabled,
            autoLogoutMinutes = autoLogoutMinutes ?: current.autoLogoutMinutes
        )
    }

    suspend fun prepareSignOut() {
        val snapId = WindowSnapshotRelay.activeSessionId.value
        WindowSnapshotRelay.stopState()
        com.example.system.WebRtcAutoSessionEngine.setStandby()
        if (!snapId.isNullOrBlank()) {
            sessionRepo.endLiveSession(snapId)
        }
        ScreenShareForegroundService.stop(appContext)
        MediaSessionForegroundService.stop(appContext)
        FamilyGuardSyncService.stop(appContext)
        val devId = _localDeviceId.value
        if (devId.isNotBlank()) {
            coreRepo.markDeviceOffline(devId)
        }
    }

    fun emitMessage(message: String) {
        _snackbarMessages.tryEmit(message)
    }
}
