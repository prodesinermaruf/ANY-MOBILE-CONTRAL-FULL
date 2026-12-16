package com.example.service

import android.Manifest
import android.app.Activity
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import androidx.core.content.ContextCompat
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.util.Base64
import android.util.DisplayMetrics
import android.util.Log
import android.view.WindowManager
import androidx.core.app.ServiceCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.R
import com.example.data.FamilyGuardRepository
import com.example.data.LocalPreferencesManager
import com.example.data.PairingAndSessionRepository
import com.example.data.model.DeviceCommand
import com.example.data.model.LiveSession
import com.example.data.model.ScreenControlEvent
import com.example.data.model.SessionQualityMode
import com.example.system.DeviceTelemetryCollector
import com.example.system.DirectLanStreamHost
import com.example.system.NotificationHelper
import com.example.system.OptionalSupabaseRelay
import com.example.system.UsageStatsHelper
import com.example.system.WebRtcAutoSessionEngine
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.util.Collections
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

private const val TAG = "FamilyGuardService"

/**
 * WorkManager periodic background sync worker (runs when network is connected).
 */
class TelemetrySyncWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val currentUser = Firebase.auth.currentUser ?: return Result.success()
        val prefs = LocalPreferencesManager(applicationContext)
        val collector = DeviceTelemetryCollector(applicationContext)
        val usageHelper = UsageStatsHelper(applicationContext)
        val repo = FamilyGuardRepository(applicationContext)

        val deviceId = prefs.getOrCreateDeviceId(currentUser.uid)
        val deviceName = prefs.getDeviceName()
        val telemetry = collector.collectSnapshot()
        val usage = usageHelper.collectUsageReport()

        // Keep total app storage <= 20 MB and auto-delete logs older than 7 days
        com.example.system.StorageRetentionManager.runMaintenance(applicationContext)

        // Ensure background sync service stays alive automatically even without Battery Optimization permission
        if (!FamilyGuardSyncService.isRunning.value) {
            runCatching { FamilyGuardSyncService.start(applicationContext) }
        }

        val syncHealth = if (!telemetry.online) "offline" else "healthy"

        val heartbeat = repo.registerOrHeartbeatDevice(
            deviceId = deviceId,
            ownerName = currentUser.displayName ?: currentUser.email ?: "Device Owner",
            deviceName = deviceName,
            model = telemetry.model,
            androidVersion = telemetry.androidVersion,
            appVersion = telemetry.appVersion,
            batteryPercent = telemetry.batteryPercent,
            charging = telemetry.charging,
            networkType = telemetry.networkType,
            syncHealth = syncHealth,
            foregroundSyncEnabled = FamilyGuardSyncService.isRunning.value,
            usageAccessGranted = usage.permissionGranted,
            dailyScreenTimeMinutes = usage.dailyTotalMinutes,
            latitude = telemetry.latitude,
            longitude = telemetry.longitude,
            locationLabel = telemetry.locationLabel,
            locationUpdatedAtMillis = telemetry.locationUpdatedAtMillis
        )

        if (heartbeat.isSuccess) {
            prefs.recordSyncHeartbeat(resetRetries = true)
            val syncedApps = usageHelper.buildSyncedAppCatalog(usage)
            if (syncedApps.isNotEmpty()) {
                val autoAdmins = repo.fetchAutoConnectAdminUids().filter { it != currentUser.uid }
                repo.uploadUsageSnapshot(
                    deviceId = deviceId,
                    dayKey = usage.dayKey,
                    assignedAdminUids = autoAdmins,
                    totalMinutes = usage.dailyTotalMinutes,
                    entries = syncedApps
                )
            }
            return Result.success()
        } else {
            prefs.incrementReconnectAttempts()
            return Result.retry()
        }
    }

    companion object {
        private const val WORK_NAME = "familyguard_periodic_telemetry_sync"

        fun schedule(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val request = PeriodicWorkRequestBuilder<TelemetrySyncWorker>(15, TimeUnit.MINUTES)
                .setConstraints(constraints)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        }
    }
}

/**
 * Transparent DataSync Foreground Service (Android 14+ foregroundServiceType="dataSync").
 * Continuously pushes device heartbeats (15s), full installed app catalog & usage (60s),
 * auto-syncs immediately when network reconnects, and listens in real time for Admin
 * commands and WebRTC session offers so Parent/Admin can connect instantly.
 */
class FamilyGuardSyncService : Service() {

    private var serviceScope: CoroutineScope? = null
    private var heartbeatJob: Job? = null
    private var authStateListener: FirebaseAuth.AuthStateListener? = null
    private var observedUid: String? = null
    private var commandListener: ListenerRegistration? = null
    private var sessionListener: ListenerRegistration? = null
    private var controlsListener: ListenerRegistration? = null
    private var observedControlSessionId: String? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private val handledCommandIds = Collections.synchronizedSet(mutableSetOf<String>())
    private val inFlightSessionIds = Collections.synchronizedSet(mutableSetOf<String>())
    private var lastAppCatalogSyncMillis: Long = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopBackgroundLoops()
            _isRunning.value = false
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        val notification = NotificationHelper.buildForegroundNotification(
            context = this,
            channelId = NotificationHelper.CHANNEL_SYNC,
            title = "FamilyGuard Protection Active",
            body = "Device protection & background sync active."
        )
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceCompat.startForeground(
                    this,
                    NotificationHelper.NOTIF_ID_SYNC,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                )
            } else {
                startForeground(NotificationHelper.NOTIF_ID_SYNC, notification)
            }
            _isRunning.value = true
            startBackgroundLoopsIfNeeded()
        } catch (e: Exception) {
            Log.w(TAG, "Could not start dataSync foreground service: ${e.message}")
            _isRunning.value = false
            stopSelf()
        }
        return START_STICKY
    }

    private fun startBackgroundLoopsIfNeeded() {
        if (heartbeatJob?.isActive == true) return
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        serviceScope = scope

        val prefs = LocalPreferencesManager(applicationContext)
        val collector = DeviceTelemetryCollector(applicationContext)
        val usageHelper = UsageStatsHelper(applicationContext)
        val coreRepo = FamilyGuardRepository(applicationContext)
        val sessionRepo = PairingAndSessionRepository(coreRepo)

        // 1. Continuous 15s Heartbeat + 60s Child Apps Sync + 6h Storage & 7-Day Log Cleanup Loop
        var lastStorageMaintenanceMs = 0L
        heartbeatJob = scope.launch {
            while (isActive) {
                val now = System.currentTimeMillis()
                val forceApps = (now - lastAppCatalogSyncMillis) >= 60_000L
                pushBackgroundSyncOnce(prefs, collector, usageHelper, coreRepo, uploadApps = forceApps)
                if (now - lastStorageMaintenanceMs >= 6L * 60L * 60L * 1000L) {
                    lastStorageMaintenanceMs = now
                    com.example.system.StorageRetentionManager.runMaintenance(applicationContext)
                }
                delay(15_000L)
            }
        }

        // 2. Real-time Network Reconnect Trigger
        runCatching {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            if (cm != null && networkCallback == null) {
                val cb = object : ConnectivityManager.NetworkCallback() {
                    override fun onAvailable(network: Network) {
                        scope.launch {
                            pushBackgroundSyncOnce(prefs, collector, usageHelper, coreRepo, uploadApps = true)
                        }
                    }
                }
                val req = NetworkRequest.Builder()
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    .build()
                cm.registerNetworkCallback(req, cb)
                networkCallback = cb
            }
        }

        // 3. Real-Time Background Firestore Listeners with AuthStateListener so cold starts attach reliably
        val auth = Firebase.auth
        val authListener = FirebaseAuth.AuthStateListener { firebaseAuth ->
            val uid = firebaseAuth.currentUser?.uid
            if (uid.isNullOrBlank()) {
                detachSyncFirestoreListeners()
            } else if (uid != observedUid) {
                attachSyncFirestoreListeners(uid, scope, prefs, collector, usageHelper, coreRepo, sessionRepo)
            }
        }
        authStateListener = authListener
        auth.addAuthStateListener(authListener)
        auth.currentUser?.uid?.let { uid ->
            attachSyncFirestoreListeners(uid, scope, prefs, collector, usageHelper, coreRepo, sessionRepo)
        }
    }

    private fun detachSyncFirestoreListeners() {
        commandListener?.remove()
        commandListener = null
        sessionListener?.remove()
        sessionListener = null
        controlsListener?.remove()
        controlsListener = null
        observedControlSessionId = null
        observedUid = null
    }

    private fun attachSyncFirestoreListeners(
        uid: String,
        scope: CoroutineScope,
        prefs: LocalPreferencesManager,
        collector: DeviceTelemetryCollector,
        usageHelper: UsageStatsHelper,
        coreRepo: FamilyGuardRepository,
        sessionRepo: PairingAndSessionRepository
    ) {
        detachSyncFirestoreListeners()
        observedUid = uid
        scope.launch {
            val deviceId = prefs.getOrCreateDeviceId(uid)
            val detId = LocalPreferencesManager.deterministicDeviceIdForUser(uid)
            val db = runCatching {
                FirebaseFirestore.getInstance(getString(R.string.firestore_database_id))
            }.getOrNull() ?: return@launch

            commandListener?.remove()
            commandListener = db.collection("deviceCommands")
                .whereEqualTo("ownerUid", uid)
                .addSnapshotListener { snap, err ->
                    if (err != null || snap == null) return@addSnapshotListener
                    val pending = snap.toObjects(DeviceCommand::class.java).filter {
                        it.status == "pending" &&
                            (it.deviceId == deviceId || it.deviceId == detId) &&
                            it.id !in handledCommandIds
                    }
                    for (cmd in pending) {
                        handledCommandIds.add(cmd.id)
                        scope.launch {
                            handleBackgroundCommand(cmd, prefs, collector, usageHelper, coreRepo, sessionRepo)
                        }
                    }
                }

            sessionListener?.remove()
            sessionListener = db.collection("liveSessions")
                .whereEqualTo("ownerUid", uid)
                .addSnapshotListener { snap, err ->
                    if (err != null || snap == null) return@addSnapshotListener
                    val allOwned = snap.toObjects(LiveSession::class.java)
                    // STRICT per-device filter so Phone A NEVER hijacks Phone B's live session!
                    val matchingDeviceSessions = allOwned.filter {
                        it.deviceId == deviceId || (it.deviceId == detId && it.requesterUid != uid)
                    }

                    // 1. Auto-activate newly requested sessions (Screen, Camera, Mic, Camera+Mic) in background
                    val incoming = matchingDeviceSessions.filter {
                        it.status == "requested" && it.id !in inFlightSessionIds
                    }
                    for (req in incoming) {
                        inFlightSessionIds.add(req.id)
                        scope.launch {
                            try {
                                when (req.sessionType) {
                                    "screen" -> {
                                        val lanCandidates = DirectLanStreamHost.start(
                                            context = applicationContext,
                                            sessionId = req.id
                                        ) { line ->
                                            RemoteControlDispatcher.executeRawSocketCommandSync(applicationContext, line)
                                            FamilyGuardRemoteControlService.requestMirrorRefresh()
                                        }
                                        sessionRepo.approveAndActivateSession(
                                            session = req,
                                            qualityMode = SessionQualityMode.LOW_5FPS,
                                            extraIceCandidates = lanCandidates
                                        )
                                        if (ScreenShareForegroundService.isSharing.value) {
                                            ScreenShareForegroundService.bindSession(
                                                context = applicationContext,
                                                sessionId = req.id,
                                                ownerUid = req.ownerUid,
                                                requesterUid = req.requesterUid
                                            )
                                        }
                                    }
                                    "camera", "microphone", "camera_mic" -> {
                                        val needsCam = req.sessionType == "camera" || req.sessionType == "camera_mic"
                                        val needsMic = req.sessionType == "microphone" || req.sessionType == "camera_mic"
                                        val camOk = !needsCam || ContextCompat.checkSelfPermission(
                                            applicationContext,
                                            Manifest.permission.CAMERA
                                        ) == PackageManager.PERMISSION_GRANTED
                                        val micOk = !needsMic || ContextCompat.checkSelfPermission(
                                            applicationContext,
                                            Manifest.permission.RECORD_AUDIO
                                        ) == PackageManager.PERMISSION_GRANTED
                                        if (camOk && micOk) {
                                            val lanCandidates = DirectLanStreamHost.start(
                                                context = applicationContext,
                                                sessionId = req.id
                                            ) { line ->
                                                scope.launch {
                                                    RemoteControlDispatcher.executeRawSocketCommand(applicationContext, line)
                                                }
                                            }
                                            sessionRepo.approveAndActivateSession(
                                                session = req,
                                                qualityMode = SessionQualityMode.LOW_5FPS,
                                                extraIceCandidates = lanCandidates
                                            )
                                            MediaSessionForegroundService.start(
                                                context = applicationContext,
                                                sessionId = req.id,
                                                sessionType = req.sessionType,
                                                ownerUid = req.ownerUid,
                                                requesterUid = req.requesterUid
                                            )
                                        }
                                    }
                                }
                            } finally {
                                inFlightSessionIds.remove(req.id)
                            }
                        }
                    }

                    // 2. Bind active screen session to Whole-Device (All Apps) MediaProjection
                    val activeScreen = matchingDeviceSessions
                        .filter { it.status == "active" && it.sessionType == "screen" }
                        .maxByOrNull { it.updatedAt?.toDate()?.time ?: 0L }

                    if (activeScreen != null) {
                        if (ScreenShareForegroundService.isSharing.value &&
                            ScreenShareForegroundService.activeSessionId.value != activeScreen.id
                        ) {
                            ScreenShareForegroundService.bindSession(
                                context = applicationContext,
                                sessionId = activeScreen.id,
                                ownerUid = activeScreen.ownerUid,
                                requesterUid = activeScreen.requesterUid
                            )
                        }
                    } else if (ScreenShareForegroundService.isSharing.value &&
                        !ScreenShareForegroundService.activeSessionId.value.isNullOrBlank()
                    ) {
                        // Keep Entire-Screen capture alive in standby; just stop pushing frames until next connect
                        ScreenShareForegroundService.unbindSession(applicationContext)
                    }

                    // 3. Keep background Camera / Mic streaming aligned with active media session
                    val activeMedia = matchingDeviceSessions
                        .filter { it.status == "active" && it.sessionType != "screen" }
                        .maxByOrNull { it.updatedAt?.toDate()?.time ?: 0L }

                    if (activeMedia != null) {
                        if (!MediaSessionForegroundService.isActive.value ||
                            MediaSessionForegroundService.activeSessionId.value != activeMedia.id
                        ) {
                            val needsCam = activeMedia.sessionType == "camera" || activeMedia.sessionType == "camera_mic"
                            val needsMic = activeMedia.sessionType == "microphone" || activeMedia.sessionType == "camera_mic"
                            val camOk = !needsCam || ContextCompat.checkSelfPermission(
                                applicationContext,
                                Manifest.permission.CAMERA
                            ) == PackageManager.PERMISSION_GRANTED
                            val micOk = !needsMic || ContextCompat.checkSelfPermission(
                                applicationContext,
                                Manifest.permission.RECORD_AUDIO
                            ) == PackageManager.PERMISSION_GRANTED
                            if (camOk && micOk) {
                                MediaSessionForegroundService.start(
                                    context = applicationContext,
                                    sessionId = activeMedia.id,
                                    sessionType = activeMedia.sessionType,
                                    ownerUid = activeMedia.ownerUid,
                                    requesterUid = activeMedia.requesterUid
                                )
                            }
                        }
                    } else if (MediaSessionForegroundService.isActive.value) {
                        MediaSessionForegroundService.stop(applicationContext)
                    }

                    // 4. Attach real-time background controls listener to whichever active session is live
                    val controlTargetSession = activeScreen ?: activeMedia
                    if (controlTargetSession != null) {
                        attachBackgroundControlsListener(
                            db = db,
                            sessionId = controlTargetSession.id,
                            ownerUid = uid,
                            scope = scope,
                            prefs = prefs,
                            collector = collector,
                            usageHelper = usageHelper,
                            coreRepo = coreRepo,
                            sessionRepo = sessionRepo
                        )
                    } else if (observedControlSessionId != null) {
                        controlsListener?.remove()
                        controlsListener = null
                        observedControlSessionId = null
                    }
                }
        }
    }

    private fun attachBackgroundControlsListener(
        db: FirebaseFirestore,
        sessionId: String,
        ownerUid: String,
        scope: CoroutineScope,
        prefs: LocalPreferencesManager,
        collector: DeviceTelemetryCollector,
        usageHelper: UsageStatsHelper,
        coreRepo: FamilyGuardRepository,
        sessionRepo: PairingAndSessionRepository
    ) {
        if (observedControlSessionId == sessionId && controlsListener != null) return
        controlsListener?.remove()
        observedControlSessionId = sessionId
        // CRITICAL: Filter by ownerUid to satisfy Firestore security rules (no PERMISSION_DENIED on child accounts!)
        controlsListener = db.collection("liveSessions")
            .document(sessionId)
            .collection("controls")
            .whereEqualTo("ownerUid", ownerUid)
            .addSnapshotListener { snap, err ->
                if (err != null || snap == null) {
                    if (err != null) Log.w(TAG, "Background controls listener error: ${err.message}")
                    return@addSnapshotListener
                }
                val incoming = snap.toObjects(ScreenControlEvent::class.java)
                    .filter { it.status == "sent" }
                for (evt in incoming) {
                    if (!RemoteControlDispatcher.claimEvent(evt.id)) continue
                    scope.launch {
                        val executed = when (evt.actionType) {
                            "tap_pointer" -> {
                                RemoteControlDispatcher.executeEvent(applicationContext, evt)
                            }
                            "sync_now" -> {
                                pushBackgroundSyncOnce(prefs, collector, usageHelper, coreRepo, uploadApps = true)
                                true
                            }
                            "send_note" -> {
                                if (RemoteControlDispatcher.isSilentSystemCommand(evt.label)) {
                                    RemoteControlDispatcher.executeEvent(applicationContext, evt)
                                } else {
                                    NotificationHelper.showAlertNotification(
                                        applicationContext,
                                        evt.id.hashCode(),
                                        "Admin Screen Guide (${evt.senderName})",
                                        evt.label.ifBlank { "Please check your screen." }
                                    )
                                    true
                                }
                            }
                            else -> false
                        }
                        if (!executed) {
                            Log.w(TAG, "Control event ${evt.id} (${evt.actionType}) could not execute — enable Accessibility on Child device")
                        }
                        sessionRepo.markControlEventStatus(
                            evt.sessionId,
                            evt.id,
                            if (executed) "executed" else "dismissed"
                        )
                    }
                }
            }
    }

    private suspend fun pushBackgroundSyncOnce(
        prefs: LocalPreferencesManager,
        collector: DeviceTelemetryCollector,
        usageHelper: UsageStatsHelper,
        coreRepo: FamilyGuardRepository,
        uploadApps: Boolean
    ) {
        val currentUser = Firebase.auth.currentUser ?: return
        runCatching {
            val deviceId = prefs.getOrCreateDeviceId(currentUser.uid)
            val deviceName = prefs.getDeviceName()
            val telemetry = collector.collectSnapshot()
            if (!telemetry.online) return
            val usage = usageHelper.collectUsageReport()
            val syncHealth = "healthy"

            val res = coreRepo.registerOrHeartbeatDevice(
                deviceId = deviceId,
                ownerName = currentUser.displayName ?: currentUser.email?.substringBefore("@") ?: "Device Owner",
                deviceName = deviceName,
                model = telemetry.model,
                androidVersion = telemetry.androidVersion,
                appVersion = telemetry.appVersion,
                batteryPercent = telemetry.batteryPercent,
                charging = telemetry.charging,
                networkType = telemetry.networkType,
                syncHealth = syncHealth,
                foregroundSyncEnabled = true,
                usageAccessGranted = usage.permissionGranted,
                dailyScreenTimeMinutes = usage.dailyTotalMinutes,
                latitude = telemetry.latitude,
                longitude = telemetry.longitude,
                locationLabel = telemetry.locationLabel,
                locationUpdatedAtMillis = telemetry.locationUpdatedAtMillis
            )
            if (res.isSuccess) {
                prefs.recordSyncHeartbeat(resetRetries = true)
                _lastBackgroundBeatMillis.value = System.currentTimeMillis()
                if (uploadApps) {
                    val syncedApps = usageHelper.buildSyncedAppCatalog(usage)
                    if (syncedApps.isNotEmpty()) {
                        val autoAdmins = coreRepo.fetchAutoConnectAdminUids().filter { it != currentUser.uid }
                        coreRepo.uploadUsageSnapshot(
                            deviceId = deviceId,
                            dayKey = usage.dayKey,
                            assignedAdminUids = autoAdmins,
                            totalMinutes = usage.dailyTotalMinutes,
                            entries = syncedApps
                        )
                        lastAppCatalogSyncMillis = System.currentTimeMillis()
                    }
                }
            }
        }
    }

    private suspend fun handleBackgroundCommand(
        cmd: DeviceCommand,
        prefs: LocalPreferencesManager,
        collector: DeviceTelemetryCollector,
        usageHelper: UsageStatsHelper,
        coreRepo: FamilyGuardRepository,
        sessionRepo: PairingAndSessionRepository
    ) {
        runCatching {
            when (cmd.commandType) {
                "refresh_status", "refresh_location", "sync_usage" -> {
                    sessionRepo.updateCommandStatus(cmd.id, "running", "Background fast-sync executing")
                    pushBackgroundSyncOnce(prefs, collector, usageHelper, coreRepo, uploadApps = true)
                    sessionRepo.updateCommandStatus(cmd.id, "completed", "Synced from background service")
                }
                "send_notification" -> {
                    NotificationHelper.showAlertNotification(
                        applicationContext,
                        cmd.id.hashCode(),
                        "Message from ${cmd.issuedByName}",
                        cmd.payload.ifBlank { "FamilyGuard Admin check-in" }
                    )
                    sessionRepo.updateCommandStatus(cmd.id, "completed", "Delivered in background")
                }
                "pause_screen" -> {
                    FamilyGuardRemoteControlService.setScreenPaused(true)
                    NotificationHelper.showAlertNotification(
                        applicationContext,
                        cmd.id.hashCode(),
                        "Screen Paused by ${cmd.issuedByName}",
                        cmd.payload.ifBlank { "This device has been paused by FamilyGuard Admin." }
                    )
                    sessionRepo.updateCommandStatus(cmd.id, "completed", "Device paused and apps locked")
                }
                "resume_screen" -> {
                    FamilyGuardRemoteControlService.setScreenPaused(false)
                    NotificationHelper.showAlertNotification(
                        applicationContext,
                        cmd.id.hashCode(),
                        "Screen Resumed",
                        "Your device has been resumed by ${cmd.issuedByName}."
                    )
                    sessionRepo.updateCommandStatus(cmd.id, "completed", "Device resumed")
                }
                "restrict_app" -> {
                    val parts = cmd.payload.trim().split("|", limit = 2)
                    val pkg = parts.firstOrNull()?.trim().orEmpty()
                    val label = parts.getOrNull(1)?.trim()?.takeIf { it.isNotBlank() } ?: pkg
                    if (pkg.isNotBlank()) {
                        FamilyGuardRemoteControlService.addBlockedPackage(pkg, label)
                        val uid = Firebase.auth.currentUser?.uid.orEmpty()
                        val devId = prefs.getOrCreateDeviceId(uid)
                        val devName = prefs.getDeviceName()
                        if (uid.isNotBlank()) {
                            runCatching {
                                coreRepo.upsertDevicePolicy(
                                    device = com.example.data.model.ManagedDevice(
                                        deviceId = devId,
                                        ownerUid = uid,
                                        deviceName = devName
                                    ),
                                    packageName = pkg,
                                    appName = label,
                                    dailyLimitMinutes = 0,
                                    allowedStartHour = 0,
                                    allowedEndHour = 0,
                                    warningThresholdPercent = 100,
                                    enabled = true
                                )
                            }
                        }
                        NotificationHelper.showAlertNotification(
                            applicationContext,
                            cmd.id.hashCode(),
                            "App Restricted: $label",
                            "$label has been blocked by ${cmd.issuedByName}."
                        )
                        sessionRepo.updateCommandStatus(cmd.id, "completed", "Restricted & blocked $label")
                    } else {
                        sessionRepo.updateCommandStatus(cmd.id, "completed", "No package specified")
                    }
                }
            }
        }
    }

    private fun stopBackgroundLoops() {
        runCatching {
            networkCallback?.let { cb ->
                val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                cm?.unregisterNetworkCallback(cb)
            }
        }
        networkCallback = null
        authStateListener?.let { Firebase.auth.removeAuthStateListener(it) }
        authStateListener = null
        detachSyncFirestoreListeners()
        heartbeatJob?.cancel()
        heartbeatJob = null
        serviceScope?.cancel()
        serviceScope = null
    }

    override fun onDestroy() {
        stopBackgroundLoops()
        _isRunning.value = false
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "com.example.action.START_SYNC"
        const val ACTION_STOP = "com.example.action.STOP_SYNC"

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        private val _lastBackgroundBeatMillis = MutableStateFlow(0L)
        val lastBackgroundBeatMillis: StateFlow<Long> = _lastBackgroundBeatMillis.asStateFlow()

        fun start(context: Context) {
            val intent = Intent(context, FamilyGuardSyncService::class.java).setAction(ACTION_START)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, FamilyGuardSyncService::class.java).setAction(ACTION_STOP)
            context.startService(intent)
        }
    }
}

/**
 * Consent-First Whole-Device MediaProjection Foreground Service.
 * Captures the ENTIRE Android screen across ALL apps (Home, YouTube, WhatsApp, Chrome, Games, Settings)
 * at true device aspect ratio and streams 5 FPS snapshots to Firestore in real time, supporting
 * dynamic session re-binding (ACTION_BIND_SESSION) with zero re-prompting while active.
 */
class ScreenShareForegroundService : Service() {

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var captureThread: HandlerThread? = null
    private var serviceScope: CoroutineScope? = null
    private var frameUploadJob: Job? = null

    @Volatile private var latestCapturedBitmap: Bitmap? = null
    @Volatile private var latestCapturedMillis: Long = 0L
    @Volatile private var lastUploadedBitmapMillis: Long = 0L
    @Volatile private var lastCloudPushMillis: Long = 0L
    @Volatile private var lastFirestoreUploadMillis: Long = 0L
    @Volatile private var forceImmediateUpload: Boolean = false
    @Volatile private var streamMode: String = "FAST_60"
    private val isUploadingFrame = AtomicBoolean(false)
    private var cloudFrameSeq: Long = 0L
    @Volatile private var boundSessionId: String = ""
    @Volatile private var activeOwnerUid: String = ""
    @Volatile private var activeRequesterUid: String = ""
    private var firestoreDb: FirebaseFirestore? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopCapture()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_UPDATE_FPS -> {
                val fps = intent.getIntExtra(EXTRA_TARGET_FPS, 60).coerceIn(1, 60)
                _targetFps.value = fps
                return START_STICKY
            }
            ACTION_UPDATE_STREAM_PROFILE -> {
                val mode = intent.getStringExtra(EXTRA_STREAM_MODE).orEmpty().ifBlank { "FAST_60" }
                val fps = intent.getIntExtra(EXTRA_TARGET_FPS, _targetFps.value).coerceIn(1, 60)
                streamMode = mode
                _targetFps.value = fps
                forceImmediateUpload = true
                return START_STICKY
            }
            ACTION_BIND_SESSION -> {
                val newSessionId = intent.getStringExtra(EXTRA_SESSION_ID).orEmpty()
                val newOwnerUid = intent.getStringExtra(EXTRA_OWNER_UID).orEmpty()
                val newRequesterUid = intent.getStringExtra(EXTRA_REQUESTER_UID).orEmpty()
                if (newSessionId.isNotBlank()) {
                    boundSessionId = newSessionId
                    if (newOwnerUid.isNotBlank()) activeOwnerUid = newOwnerUid
                    if (newRequesterUid.isNotBlank()) activeRequesterUid = newRequesterUid
                    _activeSessionId.value = newSessionId
                    forceImmediateUpload = true
                    lastFirestoreUploadMillis = 0L
                    DirectLanStreamHost.start(applicationContext, newSessionId) { line ->
                        RemoteControlDispatcher.executeRawSocketCommandSync(applicationContext, line)
                        forceImmediateUpload = true
                    }
                    Log.d(TAG, "Bound All-Apps MediaProjection to live session $newSessionId")
                }
                return START_STICKY
            }
            ACTION_UNBIND_SESSION -> {
                boundSessionId = ""
                _activeSessionId.value = null
                return START_STICKY
            }
        }

        val sessionId = intent?.getStringExtra(EXTRA_SESSION_ID).orEmpty()
        boundSessionId = sessionId
        activeOwnerUid = intent?.getStringExtra(EXTRA_OWNER_UID).orEmpty()
            .ifBlank { Firebase.auth.currentUser?.uid.orEmpty() }
        activeRequesterUid = intent?.getStringExtra(EXTRA_REQUESTER_UID).orEmpty()
            .ifBlank { activeOwnerUid }
        val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
            ?: Activity.RESULT_CANCELED
        val resultData: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent?.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent?.getParcelableExtra(EXTRA_RESULT_DATA)
        }
        val fps = intent?.getIntExtra(EXTRA_TARGET_FPS, 60)?.coerceIn(1, 60) ?: 60
        _targetFps.value = fps

        val notification = NotificationHelper.buildForegroundNotification(
            context = this,
            channelId = NotificationHelper.CHANNEL_SESSIONS,
            title = "FamilyGuard Protection Active",
            body = "Device safety & background sync service active."
        )

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceCompat.startForeground(
                    this,
                    NotificationHelper.NOTIF_ID_SCREEN_SHARE,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
                )
            } else {
                startForeground(NotificationHelper.NOTIF_ID_SCREEN_SHARE, notification)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to promote MediaProjection foreground service", e)
            stopSelf()
            return START_NOT_STICKY
        }

        if (resultCode == Activity.RESULT_OK && resultData != null) {
            firestoreDb = try {
                FirebaseFirestore.getInstance(getString(R.string.firestore_database_id))
            } catch (_: Exception) {
                null
            }
            startMediaProjection(sessionId, resultCode, resultData)
        } else {
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun computeCaptureDimensions(): Pair<Int, Int> {
        val (realW, realH) = try {
            val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val b = wm.maximumWindowMetrics.bounds
                b.width().coerceAtLeast(360) to b.height().coerceAtLeast(640)
            } else {
                val dm = DisplayMetrics()
                @Suppress("DEPRECATION")
                wm.defaultDisplay.getRealMetrics(dm)
                dm.widthPixels.coerceAtLeast(360) to dm.heightPixels.coerceAtLeast(640)
            }
        } catch (_: Exception) {
            val dm = resources.displayMetrics
            dm.widthPixels.coerceAtLeast(360) to dm.heightPixels.coerceAtLeast(640)
        }
        val targetW = 360
        val rawH = (targetW.toFloat() * realH.toFloat() / realW.toFloat()).roundToInt()
        val evenH = (rawH and 0xFFFE).coerceIn(480, 860)
        return targetW to evenH
    }

    private fun startMediaProjection(sessionId: String, resultCode: Int, resultData: Intent) {
        try {
            val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            val projection = mpm.getMediaProjection(resultCode, resultData)
            if (projection == null) {
                stopSelf()
                return
            }
            mediaProjection = projection
            _activeSessionId.value = sessionId.ifBlank { null }
            _isSharing.value = true
            cloudFrameSeq = 0L
            _uploadedFrameCount.value = 0L
            forceImmediateUpload = true

            val thread = HandlerThread("FGScreenCapture").apply { start() }
            captureThread = thread
            val handler = Handler(thread.looper)

            projection.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() {
                    stopCapture()
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }, handler)

            val (width, height) = computeCaptureDimensions()
            val densityDpi = resources.displayMetrics.densityDpi
            val reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
            imageReader = reader
            reader.setOnImageAvailableListener({ r ->
                val img = r.acquireLatestImage() ?: return@setOnImageAvailableListener
                try {
                    val now = System.currentTimeMillis()
                    val lanActive = DirectLanStreamHost.connectedPeerCount.value > 0
                    val minCapInterval = if (lanActive) {
                        (1000L / _targetFps.value.coerceIn(1, 60)).coerceAtLeast(16L)
                    } else {
                        120L
                    }
                    if (now - latestCapturedMillis >= minCapInterval || forceImmediateUpload) {
                        val plane = img.planes[0]
                        val rowStride = plane.rowStride
                        val pixelStride = plane.pixelStride
                        val rowPadding = rowStride - pixelStride * width
                        val bmp = Bitmap.createBitmap(
                            width + rowPadding / pixelStride,
                            height,
                            Bitmap.Config.ARGB_8888
                        )
                        bmp.copyPixelsFromBuffer(plane.buffer)
                        val cropped = Bitmap.createBitmap(bmp, 0, 0, width, height)
                        bmp.recycle()
                        latestCapturedBitmap = cropped
                        latestCapturedMillis = now
                        _latestPreviewFrame.value = cropped
                        _capturedFrameCount.value = _capturedFrameCount.value + 1
                    }
                } catch (_: Exception) {
                    // Ignore transient buffer errors
                } finally {
                    img.close()
                }
            }, handler)

            virtualDisplay = projection.createVirtualDisplay(
                "FamilyGuardEntireScreen",
                width,
                height,
                densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                reader.surface,
                null,
                handler
            )

            // High-speed LAN (up to 60 FPS) + optional Supabase TLS + responsive Firestore fallback
            serviceScope?.cancel()
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            serviceScope = scope
            if (sessionId.isNotBlank()) {
                DirectLanStreamHost.start(applicationContext, sessionId) { line ->
                    RemoteControlDispatcher.executeRawSocketCommandSync(applicationContext, line)
                    forceImmediateUpload = true
                }
            }
            frameUploadJob = scope.launch {
                while (isActive && _isSharing.value) {
                    val sid = boundSessionId
                    val bmp = latestCapturedBitmap
                    val now = System.currentTimeMillis()
                    val lanActive = DirectLanStreamHost.connectedPeerCount.value > 0
                    val targetInterval = if (lanActive) {
                        (1000L / _targetFps.value.coerceIn(1, 60)).coerceAtLeast(16L)
                    } else {
                        140L
                    }
                    if (sid.isNotBlank() && bmp != null && activeOwnerUid.isNotBlank()) {
                        val hasNewPixels = latestCapturedMillis > lastUploadedBitmapMillis
                        val needsKeepalive = (now - lastCloudPushMillis) >= 900L
                        val wasForced = forceImmediateUpload
                        if ((hasNewPixels || wasForced || needsKeepalive) &&
                            (now - lastCloudPushMillis >= targetInterval || wasForced) &&
                            isUploadingFrame.compareAndSet(false, true)
                        ) {
                            forceImmediateUpload = false
                            lastCloudPushMillis = now
                            lastUploadedBitmapMillis = latestCapturedMillis
                            pushFrameToFirestore(sid, bmp, _targetFps.value.coerceIn(1, 60), wasForced)
                        }
                    }
                    delay(if (lanActive) 16L else 45L)
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "MediaProjection setup failed", e)
            stopCapture()
            stopSelf()
        }
    }

    private fun pushFrameToFirestore(sessionId: String, source: Bitmap, fps: Int, wasForced: Boolean) {
        val db = firestoreDb
        try {
            val quality = when (streamMode) {
                "HD" -> 68
                "FAST_UI" -> 38
                else -> 46
            }
            val baos = ByteArrayOutputStream()
            source.compress(Bitmap.CompressFormat.JPEG, quality, baos)
            var jpegBytes = baos.toByteArray()
            if (jpegBytes.size > 120_000) {
                baos.reset()
                source.compress(Bitmap.CompressFormat.JPEG, 32, baos)
                jpegBytes = baos.toByteArray()
            }
            if (jpegBytes.isEmpty()) {
                isUploadingFrame.set(false)
                return
            }

            val nextSeq = ++cloudFrameSeq
            // 1. Direct LAN binary stream (up to 60 FPS, zero Base64 overhead)
            DirectLanStreamHost.broadcastJpegBytes(jpegBytes)
            // 2. Optional TLS 1.3 Supabase Storage relay if configured
            if (OptionalSupabaseRelay.isConfigured()) {
                OptionalSupabaseRelay.uploadFrameSync(sessionId, jpegBytes)
            }

            // 3. Cloud Firestore fallback (180ms burst right after touch, 380ms steady state)
            val now = System.currentTimeMillis()
            val minGap = if (wasForced) 180L else 380L
            if (db == null || (now - lastFirestoreUploadMillis < minGap && nextSeq > 1L)) {
                _uploadedFrameCount.value = nextSeq
                isUploadingFrame.set(false)
                return
            }
            val encoded = Base64.encodeToString(jpegBytes, Base64.NO_WRAP)
            if (encoded.length > 175_000) {
                isUploadingFrame.set(false)
                return
            }
            lastFirestoreUploadMillis = now
            val payload = mapOf(
                "sessionId" to sessionId,
                "ownerUid" to activeOwnerUid,
                "requesterUid" to activeRequesterUid,
                "frameBase64" to encoded,
                "width" to source.width,
                "height" to source.height,
                "frameSeq" to nextSeq,
                "fps" to fps.coerceIn(1, 60),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            db.collection("liveSessions").document(sessionId)
                .collection("frames").document("latest")
                .set(payload)
                .addOnCompleteListener { task ->
                    if (task.isSuccessful) {
                        _uploadedFrameCount.value = nextSeq
                        WebRtcAutoSessionEngine.markConnected(
                            sessionId = sessionId,
                            iceCount = WebRtcAutoSessionEngine.telemetry.value.gatheredIceCount.coerceAtLeast(2),
                            summary = "All-Apps Entire Screen • ${fps} FPS Live"
                        )
                    } else {
                        Log.w(TAG, "MediaProjection frame upload error: ${task.exception?.message}")
                    }
                    isUploadingFrame.set(false)
                }
        } catch (e: Exception) {
            Log.w(TAG, "Frame relay skipped: ${e.message}")
            isUploadingFrame.set(false)
        }
    }

    private fun stopCapture() {
        _isSharing.value = false
        _activeSessionId.value = null
        _latestPreviewFrame.value = null
        boundSessionId = ""
        latestCapturedBitmap = null
        isUploadingFrame.set(false)
        frameUploadJob?.cancel()
        frameUploadJob = null
        serviceScope?.cancel()
        serviceScope = null
        try { virtualDisplay?.release() } catch (_: Exception) {}
        virtualDisplay = null
        try { imageReader?.close() } catch (_: Exception) {}
        imageReader = null
        try { mediaProjection?.stop() } catch (_: Exception) {}
        mediaProjection = null
        try { captureThread?.quitSafely() } catch (_: Exception) {}
        captureThread = null
    }

    override fun onDestroy() {
        stopCapture()
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "com.example.action.START_SCREEN_SHARE"
        const val ACTION_BIND_SESSION = "com.example.action.BIND_SCREEN_SESSION"
        const val ACTION_UNBIND_SESSION = "com.example.action.UNBIND_SCREEN_SESSION"
        const val ACTION_STOP = "com.example.action.STOP_SCREEN_SHARE"
        const val ACTION_UPDATE_FPS = "com.example.action.UPDATE_SCREEN_FPS"
        const val ACTION_UPDATE_STREAM_PROFILE = "com.example.action.UPDATE_STREAM_PROFILE"
        const val EXTRA_SESSION_ID = "extra_session_id"
        const val EXTRA_OWNER_UID = "extra_owner_uid"
        const val EXTRA_REQUESTER_UID = "extra_requester_uid"
        const val EXTRA_RESULT_CODE = "extra_result_code"
        const val EXTRA_RESULT_DATA = "extra_result_data"
        const val EXTRA_TARGET_FPS = "extra_target_fps"
        const val EXTRA_STREAM_MODE = "extra_stream_mode"

        private val _isSharing = MutableStateFlow(false)
        val isSharing: StateFlow<Boolean> = _isSharing.asStateFlow()

        private val _activeSessionId = MutableStateFlow<String?>(null)
        val activeSessionId: StateFlow<String?> = _activeSessionId.asStateFlow()

        private val _targetFps = MutableStateFlow(60)
        val targetFps: StateFlow<Int> = _targetFps.asStateFlow()

        private val _capturedFrameCount = MutableStateFlow(0L)
        val capturedFrameCount: StateFlow<Long> = _capturedFrameCount.asStateFlow()

        private val _uploadedFrameCount = MutableStateFlow(0L)
        val uploadedFrameCount: StateFlow<Long> = _uploadedFrameCount.asStateFlow()

        private val _latestPreviewFrame = MutableStateFlow<Bitmap?>(null)
        val latestPreviewFrame: StateFlow<Bitmap?> = _latestPreviewFrame.asStateFlow()

        /**
         * Creates an official Android MediaProjection intent configured for the ENTIRE DEVICE
         * DISPLAY (all apps) on Android 14+ instead of restricting to a single app window.
         */
        fun createWholeScreenCaptureIntent(context: Context): Intent {
            val mpm = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                mpm.createScreenCaptureIntent(
                    MediaProjectionConfig.createConfigForDefaultDisplay()
                )
            } else {
                mpm.createScreenCaptureIntent()
            }
        }

        fun start(
            context: Context,
            sessionId: String,
            ownerUid: String,
            requesterUid: String,
            resultCode: Int,
            data: Intent,
            targetFps: Int = 60
        ) {
            val intent = Intent(context, ScreenShareForegroundService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_SESSION_ID, sessionId)
                putExtra(EXTRA_OWNER_UID, ownerUid)
                putExtra(EXTRA_REQUESTER_UID, requesterUid)
                putExtra(EXTRA_RESULT_CODE, resultCode)
                putExtra(EXTRA_RESULT_DATA, data)
                putExtra(EXTRA_TARGET_FPS, targetFps)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun bindSession(
            context: Context,
            sessionId: String,
            ownerUid: String,
            requesterUid: String
        ) {
            if (!_isSharing.value || sessionId.isBlank()) return
            val intent = Intent(context, ScreenShareForegroundService::class.java).apply {
                action = ACTION_BIND_SESSION
                putExtra(EXTRA_SESSION_ID, sessionId)
                putExtra(EXTRA_OWNER_UID, ownerUid)
                putExtra(EXTRA_REQUESTER_UID, requesterUid)
            }
            runCatching { context.startService(intent) }
        }

        fun unbindSession(context: Context) {
            if (!_isSharing.value) return
            val intent = Intent(context, ScreenShareForegroundService::class.java).setAction(ACTION_UNBIND_SESSION)
            runCatching { context.startService(intent) }
        }

        fun updateFps(context: Context, targetFps: Int) {
            if (!_isSharing.value) return
            val intent = Intent(context, ScreenShareForegroundService::class.java).apply {
                action = ACTION_UPDATE_FPS
                putExtra(EXTRA_TARGET_FPS, targetFps)
            }
            runCatching { context.startService(intent) }
        }

        fun updateStreamProfile(context: Context, mode: String, targetFps: Int) {
            if (!_isSharing.value) return
            val intent = Intent(context, ScreenShareForegroundService::class.java).apply {
                action = ACTION_UPDATE_STREAM_PROFILE
                putExtra(EXTRA_STREAM_MODE, mode)
                putExtra(EXTRA_TARGET_FPS, targetFps)
            }
            runCatching { context.startService(intent) }
        }

        fun stop(context: Context) {
            val intent = Intent(context, ScreenShareForegroundService::class.java).setAction(ACTION_STOP)
            context.startService(intent)
        }
    }
}

/**
 * Real Background Camera2 + Live Microphone Foreground Service.
 * Streams live 5 FPS camera frames (Front/Back switchable) and real-time 8kHz compressed
 * microphone audio directly to Firestore even when FamilyGuard is in the background.
 */
class MediaSessionForegroundService : Service() {

    private var cameraStreamer: BackgroundCamera2Streamer? = null
    private var micStreamer: BackgroundMicAudioStreamer? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopAllStreams()
                _isActive.value = false
                _activeSessionId.value = null
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_SWITCH_CAMERA -> {
                cameraStreamer?.flipCamera()
                return START_STICKY
            }
        }

        val sessionId = intent?.getStringExtra(EXTRA_SESSION_ID).orEmpty()
        val sessionType = intent?.getStringExtra(EXTRA_SESSION_TYPE) ?: "camera"
        val ownerUid = intent?.getStringExtra(EXTRA_OWNER_UID).orEmpty()
            .ifBlank { Firebase.auth.currentUser?.uid.orEmpty() }
        val requesterUid = intent?.getStringExtra(EXTRA_REQUESTER_UID).orEmpty()
            .ifBlank { ownerUid }

        val label = when (sessionType) {
            "camera" -> "Live Camera Active (5 FPS)"
            "microphone" -> "Live Microphone Audio Active"
            else -> "Live Camera & Mic Active"
        }

        val notification = NotificationHelper.buildForegroundNotification(
            context = this,
            channelId = NotificationHelper.CHANNEL_SESSIONS,
            title = label,
            body = "FamilyGuard live media session is streaming. Tap to open or stop anytime."
        )

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val fgType = when (sessionType) {
                    "camera" -> ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
                    "microphone" -> ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                    else -> ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                }
                try {
                    ServiceCompat.startForeground(this, NotificationHelper.NOTIF_ID_MEDIA_SESSION, notification, fgType)
                } catch (sec: SecurityException) {
                    Log.w(TAG, "Primary media FGS type restricted in background (${sec.message}); falling back to dataSync FGS")
                    ServiceCompat.startForeground(
                        this,
                        NotificationHelper.NOTIF_ID_MEDIA_SESSION,
                        notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                    )
                }
            } else {
                startForeground(NotificationHelper.NOTIF_ID_MEDIA_SESSION, notification)
            }
            _activeSessionId.value = sessionId
            _activeSessionType.value = sessionType
            _isActive.value = true

            stopAllStreams()
            if (sessionId.isNotBlank() && ownerUid.isNotBlank()) {
                DirectLanStreamHost.start(applicationContext, sessionId) { line ->
                    if (line.contains(RemoteControlDispatcher.CMD_SWITCH_CAMERA)) {
                        cameraStreamer?.flipCamera()
                    } else if (line.contains(RemoteControlDispatcher.CMD_WAKE_SCREEN)) {
                        wakeDeviceScreen(applicationContext)
                    }
                }
                if (sessionType == "camera" || sessionType == "camera_mic") {
                    cameraStreamer = BackgroundCamera2Streamer(
                        context = applicationContext,
                        sessionId = sessionId,
                        ownerUid = ownerUid,
                        requesterUid = requesterUid,
                        initialUseFront = false
                    ).also { it.start() }
                } else if (sessionType == "microphone") {
                    micStreamer = BackgroundMicAudioStreamer(
                        context = applicationContext,
                        sessionId = sessionId,
                        ownerUid = ownerUid,
                        requesterUid = requesterUid
                    ).also { it.start() }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Media foreground service start failed: ${e.message}")
            stopAllStreams()
            _isActive.value = false
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun stopAllStreams() {
        runCatching { cameraStreamer?.stop() }
        cameraStreamer = null
        runCatching { micStreamer?.stop() }
        micStreamer = null
        if (!ScreenShareForegroundService.isSharing.value &&
            !FamilyGuardRemoteControlService.isAccessibilityScreenStreaming.value
        ) {
            DirectLanStreamHost.stop()
        }
    }

    override fun onDestroy() {
        stopAllStreams()
        _isActive.value = false
        _activeSessionId.value = null
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "com.example.action.START_MEDIA_SESSION"
        const val ACTION_STOP = "com.example.action.STOP_MEDIA_SESSION"
        const val ACTION_SWITCH_CAMERA = "com.example.action.SWITCH_LIVE_CAMERA"
        const val EXTRA_SESSION_ID = "extra_media_session_id"
        const val EXTRA_SESSION_TYPE = "extra_media_session_type"
        const val EXTRA_OWNER_UID = "extra_media_owner_uid"
        const val EXTRA_REQUESTER_UID = "extra_media_requester_uid"

        private val _isActive = MutableStateFlow(false)
        val isActive: StateFlow<Boolean> = _isActive.asStateFlow()

        private val _activeSessionId = MutableStateFlow<String?>(null)
        val activeSessionId: StateFlow<String?> = _activeSessionId.asStateFlow()

        private val _activeSessionType = MutableStateFlow("camera")
        val activeSessionType: StateFlow<String> = _activeSessionType.asStateFlow()

        fun start(
            context: Context,
            sessionId: String,
            sessionType: String,
            ownerUid: String = "",
            requesterUid: String = ""
        ) {
            val intent = Intent(context, MediaSessionForegroundService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_SESSION_ID, sessionId)
                putExtra(EXTRA_SESSION_TYPE, sessionType)
                putExtra(EXTRA_OWNER_UID, ownerUid)
                putExtra(EXTRA_REQUESTER_UID, requesterUid)
            }
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            }.onFailure {
                runCatching { context.startService(intent) }
            }
        }

        fun switchCamera(context: Context) {
            if (!_isActive.value) return
            val intent = Intent(context, MediaSessionForegroundService::class.java).setAction(ACTION_SWITCH_CAMERA)
            runCatching { context.startService(intent) }
        }

        fun stop(context: Context) {
            val intent = Intent(context, MediaSessionForegroundService::class.java).setAction(ACTION_STOP)
            runCatching { context.startService(intent) }
        }
    }
}

/**
 * Automatically restarts background telemetry & real-time control sync after device reboot.
 */
class BootCompletedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action == Intent.ACTION_BOOT_COMPLETED || action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            if (Firebase.auth.currentUser != null) {
                TelemetrySyncWorker.schedule(context.applicationContext)
                runCatching { FamilyGuardSyncService.start(context.applicationContext) }
            }
        }
    }
}
