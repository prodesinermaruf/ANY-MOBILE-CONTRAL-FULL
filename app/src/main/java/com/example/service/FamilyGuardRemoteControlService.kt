package com.example.service

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.app.KeyguardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.text.TextPaint
import android.text.TextUtils
import android.util.Base64
import android.util.DisplayMetrics
import android.util.Log
import android.view.Display
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.core.content.ContextCompat
import com.example.R
import com.example.data.FamilyGuardRepository
import com.example.data.LocalPreferencesManager
import com.example.data.PairingAndSessionRepository
import com.example.data.model.DevicePolicy
import com.example.data.model.LiveSession
import com.example.data.model.ScreenControlEvent
import com.example.data.model.SessionQualityMode
import com.example.system.DirectLanStreamHost
import com.example.system.HapticFeedbackHelper
import com.example.system.NotificationHelper
import com.example.system.OptionalSupabaseRelay
import com.example.system.UsageStatsHelper
import com.example.system.WebRtcAutoSessionEngine
import com.example.system.WindowSnapshotRelay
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
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.lang.ref.WeakReference
import java.util.Collections
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.resume
import kotlin.math.roundToInt

private const val REMOTE_TAG = "FGRemoteControl"

@Suppress("DEPRECATION")
internal fun wakeDeviceScreen(context: Context) {
    runCatching {
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
        if (!powerManager.isInteractive) {
            val wakeLock = powerManager.newWakeLock(
                PowerManager.SCREEN_BRIGHT_WAKE_LOCK or
                    PowerManager.ACQUIRE_CAUSES_WAKEUP or
                    PowerManager.ON_AFTER_RELEASE,
                "FamilyGuard:RemoteWakeScreen"
            )
            wakeLock.acquire(4_000L)
        }
    }
}

private data class A11yNodeVisual(
    val bounds: Rect,
    val label: String?,
    val isClickable: Boolean,
    val isEditable: Boolean,
    val depth: Int
)

private sealed interface MirrorCaptureResult {
    data class Jpeg(val jpegBytes: ByteArray, val width: Int, val height: Int, val source: String) : MirrorCaptureResult
    data object Throttled : MirrorCaptureResult
    data object Unavailable : MirrorCaptureResult
}

/**
 * Wifi_link-grade AccessibilityService providing:
 * 1. Always-On All-Apps Background Screen Mirror (zero MediaProjection dialog required):
 *    - Uses Android 11+ takeScreenshot(Display.DEFAULT_DISPLAY) with event-driven & post-input
 *      instant refresh (Channel.CONFLATED) so taps/swipes/app switches appear immediately.
 *    - Automatically renders an interactive Window-Tree layout frame if the screen is off,
 *      black, or showing a FLAG_SECURE window (no blank black screen!).
 * 2. Complete Remote Device Control across ALL apps:
 *    - Direct Tap, Long-Press (580ms), Smooth Drag/Swipe/Scroll
 *    - Remote Keyboard Text Input (ACTION_SET_TEXT), Backspace, IME Enter
 *    - System Actions: Back, Home, Recents, Notifications Shade, Wake Screen, Lock Screen,
 *      Volume Up/Down, Power Dialog, and Live Camera Flip.
 */
class FamilyGuardRemoteControlService : AccessibilityService() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val screenshotExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "FamilyGuardA11yMirror").apply { isDaemon = true }
    }
    private val refreshSignals = Channel<Unit>(Channel.CONFLATED)
    private val lastWindowNotifyMs = AtomicLong(0L)
    private val adaptiveIntervalMs = AtomicLong(85L)
    private val captureInFlight = AtomicBoolean(false)

    @Volatile private var streamMode: String = "FAST_60"
    @Volatile private var targetStreamFps: Int = 60
    @Volatile private var forceNextFirestoreUpload: Boolean = false

    // Live continuous touch state machine (accessed strictly on mainHandler so strokes NEVER collide!)
    private var activeLiveStroke: GestureDescription.StrokeDescription? = null
    private var liveGestureInFlight: Boolean = false
    private val pendingLivePoints = ArrayDeque<Pair<Float, Float>>()
    private val recordedLiveTrail = mutableListOf<Pair<Float, Float>>()
    private var pendingLiveTouchUp: Pair<Float, Float>? = null
    private var liveTouchDownX: Float = 0f
    private var liveTouchDownY: Float = 0f
    private var liveTouchLastX: Float = 0f
    private var liveTouchLastY: Float = 0f
    private var liveTouchDownMs: Long = 0L
    private var liveTouchMoved: Boolean = false
    private var liveTouchCompletedViaContinue: Boolean = false

    private var reusableScaledBitmap: Bitmap? = null
    private var reusableTreeBitmap: Bitmap? = null
    private val reusableBaos = ByteArrayOutputStream(64 * 1024)
    private val fastScalePaint = Paint().apply { isFilterBitmap = false }

    private var serviceScope: CoroutineScope? = null
    private var authStateListener: FirebaseAuth.AuthStateListener? = null
    private var sessionListener: ListenerRegistration? = null
    private var controlsListener: ListenerRegistration? = null
    private var policiesListener: ListenerRegistration? = null
    private var deviceListener: ListenerRegistration? = null
    private var usageRefreshJob: Job? = null
    private var observedUid: String? = null
    private var observedControlSessionId: String? = null
    @Volatile private var lastBlockKickMs: Long = 0L
    @Volatile private var cachedPolicies: List<DevicePolicy> = emptyList()
    @Volatile private var cachedDailyUsageMinutes: Map<String, Int> = emptyMap()

    private var mirrorLoopJob: Job? = null
    private var postInputRefreshJob: Job? = null
    private var activeShotSessionId: String? = null
    private var shotSeq: Long = 0L
    @Volatile private var lastFirestoreUploadMs: Long = 0L

    private val inFlightSessionIds = Collections.synchronizedSet(mutableSetOf<String>())

    override fun onServiceConnected() {
        super.onServiceConnected()
        instanceRef = WeakReference(this)
        _isConnected.value = true
        Log.d(REMOTE_TAG, "FamilyGuardRemoteControlService connected")
        startCloudListeners()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        when (event.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                val pkg = event.packageName?.toString().orEmpty()
                if (pkg.isNotBlank()) {
                    enforceAppBlockingAndPause(pkg)
                }
                notifyWindowUpdated()
            }
            AccessibilityEvent.TYPE_WINDOWS_CHANGED,
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED,
            AccessibilityEvent.TYPE_VIEW_SCROLLED,
            AccessibilityEvent.TYPE_VIEW_CLICKED -> {
                notifyWindowUpdated()
            }
        }
    }

    private fun isExemptSystemPackage(pkg: String): Boolean {
        if (pkg.isBlank() || pkg == packageName) return true
        return pkg == "com.android.systemui" ||
            pkg == "android" ||
            pkg.contains("launcher", ignoreCase = true) ||
            pkg.contains("inputmethod", ignoreCase = true) ||
            pkg.contains("keyboard", ignoreCase = true) ||
            pkg.contains("gboard", ignoreCase = true) ||
            pkg == "com.android.permissioncontroller" ||
            pkg == "com.google.android.permissioncontroller" ||
            pkg == "com.android.dialer" ||
            pkg == "com.google.android.dialer" ||
            pkg == "com.android.incallui"
    }

    private fun enforceAppBlockingAndPause(foregroundPkg: String) {
        if (isExemptSystemPackage(foregroundPkg)) return
        val now = System.currentTimeMillis()
        if (now - lastBlockKickMs < 1_200L) return

        // 1. Device-wide Screen Pause lock (kicks out of all apps from Home screen until resumed)
        if (_isScreenPaused.value) {
            lastBlockKickMs = now
            performGlobalAction(GLOBAL_ACTION_HOME)
            NotificationHelper.showAlertNotification(
                applicationContext,
                9101,
                "Device Paused by FamilyGuard",
                "Apps are locked until your Parent/Admin resumes this device."
            )
            return
        }

        // 2. Per-app Daily Limit / Allowed Hours / Instant Restrict enforcement from Phone Home Screen
        val explicitlyBlocked = synchronized(blockedPackages) { foregroundPkg in blockedPackages }
        val policyBlockedLabel: String? = if (explicitlyBlocked) {
            synchronized(blockedPackageLabels) { blockedPackageLabels[foregroundPkg] } ?: foregroundPkg
        } else {
            val policy = cachedPolicies.firstOrNull { it.enabled && it.packageName == foregroundPkg }
            if (policy != null) {
                val hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
                val outsideHours = if (policy.allowedStartHour == policy.allowedEndHour) {
                    policy.dailyLimitMinutes <= 0
                } else if (policy.allowedStartHour < policy.allowedEndHour) {
                    hour !in policy.allowedStartHour until policy.allowedEndHour
                } else {
                    hour !in policy.allowedStartHour..23 && hour !in 0 until policy.allowedEndHour
                }
                val usedMin = cachedDailyUsageMinutes[foregroundPkg] ?: 0
                if (policy.dailyLimitMinutes <= 0 || usedMin >= policy.dailyLimitMinutes || outsideHours) {
                    policy.appName.ifBlank { foregroundPkg }
                } else null
            } else null
        }

        if (policyBlockedLabel != null) {
            lastBlockKickMs = now
            performGlobalAction(GLOBAL_ACTION_HOME)
            NotificationHelper.showAlertNotification(
                applicationContext,
                foregroundPkg.hashCode(),
                "App Blocked: $policyBlockedLabel",
                "$policyBlockedLabel has reached its daily limit or is restricted by FamilyGuard."
            )
        }
    }

    override fun onInterrupt() {
        // No-op
    }

    override fun onUnbind(intent: Intent?): Boolean {
        teardownCloudListeners()
        _isConnected.value = false
        instanceRef = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        teardownCloudListeners()
        mainHandler.removeCallbacksAndMessages(null)
        reusableScaledBitmap?.let { if (!it.isRecycled) it.recycle() }
        reusableScaledBitmap = null
        reusableTreeBitmap?.let { if (!it.isRecycled) it.recycle() }
        reusableTreeBitmap = null
        runCatching { screenshotExecutor.shutdownNow() }
        _isConnected.value = false
        instanceRef = null
        super.onDestroy()
    }

    private fun notifyWindowUpdated() {
        if (activeShotSessionId == null) return
        val now = System.currentTimeMillis()
        val prev = lastWindowNotifyMs.get()
        if (now - prev >= 45L && lastWindowNotifyMs.compareAndSet(prev, now)) {
            refreshSignals.trySend(Unit)
        }
    }

    fun triggerImmediateFrameRefresh() {
        if (activeShotSessionId == null) return
        forceNextFirestoreUpload = true
        postInputRefreshJob?.cancel()
        postInputRefreshJob = serviceScope?.launch {
            delay(20L)
            refreshSignals.trySend(Unit)
            delay(130L)
            forceNextFirestoreUpload = true
            refreshSignals.trySend(Unit)
        }
    }

    fun applyStreamProfile(mode: String, fps: Int) {
        val cleanMode = mode.uppercase().takeIf { it in setOf("FAST_60", "FAST_UI", "HD") } ?: "FAST_60"
        val cleanFps = fps.coerceIn(1, 60)
        streamMode = cleanMode
        targetStreamFps = cleanFps
        val floorMs = if (cleanMode == "FAST_UI") 32L else 60L
        val targetMs = (1000L / cleanFps).coerceIn(floorMs, 300L)
        adaptiveIntervalMs.set(targetMs)
        WindowSnapshotRelay.updateTargetFps(cleanFps)
        ScreenShareForegroundService.updateStreamProfile(applicationContext, cleanMode, cleanFps)
        triggerImmediateFrameRefresh()
    }

    private fun startCloudListeners() {
        teardownCloudListeners()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        serviceScope = scope

        val auth = Firebase.auth
        val listener = FirebaseAuth.AuthStateListener { firebaseAuth ->
            val uid = firebaseAuth.currentUser?.uid
            if (uid.isNullOrBlank()) {
                detachFirestoreListeners()
            } else if (uid != observedUid) {
                attachFirestoreListeners(uid, scope)
            }
        }
        authStateListener = listener
        auth.addAuthStateListener(listener)

        auth.currentUser?.uid?.let { uid ->
            attachFirestoreListeners(uid, scope)
        }
    }

    private fun attachFirestoreListeners(uid: String, scope: CoroutineScope) {
        detachFirestoreListeners()
        observedUid = uid

        val db = runCatching {
            FirebaseFirestore.getInstance(getString(R.string.firestore_database_id))
        }.getOrNull() ?: return

        val prefs = LocalPreferencesManager(applicationContext)
        val coreRepo = FamilyGuardRepository(applicationContext)
        val sessionRepo = PairingAndSessionRepository(coreRepo)

        scope.launch {
            val deviceId = prefs.getOrCreateDeviceId(uid)
            val detId = LocalPreferencesManager.deterministicDeviceIdForUser(uid)

            runCatching {
                if (!FamilyGuardSyncService.isRunning.value) {
                    FamilyGuardSyncService.start(applicationContext)
                }
            }

            val usageHelper = UsageStatsHelper(applicationContext)
            cachedDailyUsageMinutes = runCatching { usageHelper.queryDailyUsageMinutesMap() }.getOrDefault(emptyMap())
            usageRefreshJob?.cancel()
            usageRefreshJob = scope.launch {
                while (isActive) {
                    delay(25_000L)
                    cachedDailyUsageMinutes = runCatching { usageHelper.queryDailyUsageMinutesMap() }.getOrDefault(cachedDailyUsageMinutes)
                }
            }

            deviceListener?.remove()
            deviceListener = db.collection("devices").document(deviceId)
                .addSnapshotListener { snap, err ->
                    if (err != null || snap == null || !snap.exists()) return@addSnapshotListener
                    val locked = snap.getBoolean("screenLocked") == true
                    if (_isScreenPaused.value != locked) {
                        _isScreenPaused.value = locked
                    }
                }

            policiesListener?.remove()
            policiesListener = db.collection("devices").document(deviceId)
                .collection("policies")
                .addSnapshotListener { snap, err ->
                    if (err != null || snap == null) return@addSnapshotListener
                    val list = snap.toObjects(DevicePolicy::class.java)
                    cachedPolicies = list
                    val instantBlocked = list.filter { it.enabled && it.dailyLimitMinutes <= 0 }
                    updateBlockedPackages(
                        instantBlocked.map { it.packageName }.toSet(),
                        instantBlocked.associate { it.packageName to it.appName.ifBlank { it.packageName } }
                    )
                    scope.launch {
                        cachedDailyUsageMinutes = runCatching { usageHelper.queryDailyUsageMinutesMap() }.getOrDefault(cachedDailyUsageMinutes)
                    }
                }

            sessionListener?.remove()
            sessionListener = db.collection("liveSessions")
                .whereEqualTo("ownerUid", uid)
                .addSnapshotListener { snap, err ->
                    if (err != null || snap == null) return@addSnapshotListener
                    val allOwned = snap.toObjects(LiveSession::class.java)
                    // STRICT per-device filter: NEVER hijack another phone's session!
                    val matching = allOwned.filter {
                        it.deviceId == deviceId || (it.deviceId == detId && it.requesterUid != uid)
                    }

                    // 1. Auto-activate newly requested sessions (Screen, Camera, Mic, Camera+Mic)
                    val requested = matching.filter {
                        it.status == "requested" && it.id !in inFlightSessionIds
                    }
                    for (req in requested) {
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
                                            triggerImmediateFrameRefresh()
                                        }
                                        sessionRepo.approveAndActivateSession(
                                            session = req,
                                            qualityMode = SessionQualityMode.LOW_5FPS,
                                            extraIceCandidates = lanCandidates
                                        )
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

                    // 2. Always-On All-Apps Screen Mirror: MediaProjection if running, else Wifi_link A11y Mirror!
                    val activeScreen = matching
                        .filter { it.status == "active" && it.sessionType == "screen" }
                        .maxByOrNull { it.updatedAt?.toDate()?.time ?: 0L }

                    if (activeScreen != null) {
                        if (ScreenShareForegroundService.isSharing.value) {
                            stopAccessibilityScreenStream()
                            if (ScreenShareForegroundService.activeSessionId.value != activeScreen.id) {
                                ScreenShareForegroundService.bindSession(
                                    context = applicationContext,
                                    sessionId = activeScreen.id,
                                    ownerUid = activeScreen.ownerUid,
                                    requesterUid = activeScreen.requesterUid
                                )
                            }
                        } else {
                            startAccessibilityScreenStream(
                                db = db,
                                sessionId = activeScreen.id,
                                ownerUid = activeScreen.ownerUid,
                                requesterUid = activeScreen.requesterUid,
                                scope = scope
                            )
                        }
                    } else {
                        stopAccessibilityScreenStream()
                    }

                    // 3. Keep Camera / Mic background stream running for active media sessions
                    val activeMedia = matching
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
                    }

                    // 4. Listen for real-time remote touch, swipe, keyboard, & system actions
                    val controlSession = activeScreen ?: activeMedia
                    if (controlSession != null) {
                        attachControlsListener(db, controlSession.id, uid, scope, sessionRepo)
                    } else {
                        controlsListener?.remove()
                        controlsListener = null
                        observedControlSessionId = null
                    }
                }
        }
    }

    private fun attachControlsListener(
        db: FirebaseFirestore,
        sessionId: String,
        ownerUid: String,
        scope: CoroutineScope,
        sessionRepo: PairingAndSessionRepository
    ) {
        if (observedControlSessionId == sessionId && controlsListener != null) return
        controlsListener?.remove()
        observedControlSessionId = sessionId
        controlsListener = db.collection("liveSessions")
            .document(sessionId)
            .collection("controls")
            .whereEqualTo("ownerUid", ownerUid)
            .addSnapshotListener { snap, err ->
                if (err != null || snap == null) return@addSnapshotListener
                val incoming = snap.toObjects(ScreenControlEvent::class.java)
                    .filter { it.status == "sent" }
                for (evt in incoming) {
                    if (!RemoteControlDispatcher.claimEvent(evt.id)) continue
                    scope.launch {
                        when (evt.actionType) {
                            "tap_pointer" -> {
                                RemoteControlDispatcher.executeEvent(applicationContext, evt)
                                triggerImmediateFrameRefresh()
                            }
                            "sync_now" -> {
                                refreshSignals.trySend(Unit)
                            }
                            "send_note" -> {
                                if (RemoteControlDispatcher.isSilentSystemCommand(evt.label)) {
                                    RemoteControlDispatcher.executeEvent(applicationContext, evt)
                                    triggerImmediateFrameRefresh()
                                } else {
                                    NotificationHelper.showAlertNotification(
                                        applicationContext,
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

    /**
     * Event-driven Wifi_link-style All-Apps Screen Mirror loop (zero MediaProjection prompt!).
     */
    private fun startAccessibilityScreenStream(
        db: FirebaseFirestore,
        sessionId: String,
        ownerUid: String,
        requesterUid: String,
        scope: CoroutineScope
    ) {
        if (activeShotSessionId == sessionId && mirrorLoopJob?.isActive == true) return
        stopAccessibilityScreenStream()

        activeShotSessionId = sessionId
        shotSeq = 0L
        lastFirestoreUploadMs = 0L
        val initFloor = if (streamMode == "FAST_UI") 32L else 60L
        adaptiveIntervalMs.set((1000L / targetStreamFps.coerceIn(1, 60)).coerceIn(initFloor, 260L))
        _isAccessibilityScreenStreaming.value = true
        _activeAccessibilitySessionId.value = sessionId
        DirectLanStreamHost.start(applicationContext, sessionId) { line ->
            RemoteControlDispatcher.executeRawSocketCommandSync(applicationContext, line)
            triggerImmediateFrameRefresh()
        }
        refreshSignals.trySend(Unit)

        mirrorLoopJob = scope.launch {
            while (isActive && activeShotSessionId == sessionId) {
                val cycleStart = System.currentTimeMillis()
                if (ScreenShareForegroundService.isSharing.value) {
                    ScreenShareForegroundService.bindSession(
                        context = applicationContext,
                        sessionId = sessionId,
                        ownerUid = ownerUid,
                        requesterUid = requesterUid
                    )
                    break
                }

                if (captureInFlight.compareAndSet(false, true)) {
                    try {
                        val outcome = withTimeoutOrNull(2_000L) {
                            suspendCancellableCoroutine<MirrorCaptureResult> { cont ->
                                captureMirrorFrame { res ->
                                    if (cont.isActive) cont.resume(res)
                                }
                            }
                        } ?: MirrorCaptureResult.Unavailable

                        when (outcome) {
                            is MirrorCaptureResult.Jpeg -> {
                                val minFloor = when {
                                    streamMode == "FAST_UI" -> 32L
                                    DirectLanStreamHost.connectedPeerCount.value > 0 ->
                                        (1000L / targetStreamFps.coerceIn(1, 60)).coerceAtLeast(55L)
                                    else -> 130L
                                }
                                val curr = adaptiveIntervalMs.get()
                                if (curr > minFloor) {
                                    adaptiveIntervalMs.set((curr - 20L).coerceAtLeast(minFloor))
                                }
                                uploadMirrorFrame(
                                    db = db,
                                    sessionId = sessionId,
                                    ownerUid = ownerUid,
                                    requesterUid = requesterUid,
                                    jpegBytes = outcome.jpegBytes,
                                    width = outcome.width,
                                    height = outcome.height,
                                    source = outcome.source
                                )
                            }
                            MirrorCaptureResult.Throttled -> {
                                // Smoothly adapt for Android 11/12 OEM screenshot rate limits
                                val next = (adaptiveIntervalMs.get() + 120L).coerceAtMost(950L)
                                adaptiveIntervalMs.set(next)
                            }
                            MirrorCaptureResult.Unavailable -> {
                                val next = (adaptiveIntervalMs.get() + 80L).coerceAtMost(700L)
                                adaptiveIntervalMs.set(next)
                            }
                        }
                    } finally {
                        captureInFlight.set(false)
                    }
                }

                val elapsed = System.currentTimeMillis() - cycleStart
                val waitMs = (adaptiveIntervalMs.get() - elapsed).coerceAtLeast(16L)
                withTimeoutOrNull(waitMs) {
                    refreshSignals.receive()
                }
            }
            if (activeShotSessionId == sessionId) {
                _isAccessibilityScreenStreaming.value = false
                _activeAccessibilitySessionId.value = null
                activeShotSessionId = null
            }
        }
    }

    private fun uploadMirrorFrame(
        db: FirebaseFirestore,
        sessionId: String,
        ownerUid: String,
        requesterUid: String,
        jpegBytes: ByteArray,
        width: Int,
        height: Int,
        source: String
    ) {
        if (jpegBytes.isEmpty()) return
        val seq = ++shotSeq
        val estFps = (1000L / adaptiveIntervalMs.get().coerceAtLeast(16L)).toInt().coerceIn(1, 60)

        // 1. Instant Direct LAN binary push (Wifi_link full speed on same Wi-Fi/hotspot)
        DirectLanStreamHost.broadcastJpegBytes(jpegBytes)

        // 2. Optional TLS 1.3 Supabase Storage relay if configured via Secrets
        if (OptionalSupabaseRelay.isConfigured()) {
            OptionalSupabaseRelay.uploadFrameSync(sessionId, jpegBytes)
        }

        // 3. Adaptive Cloud Firestore fallback (responds dynamically to FPS pill & touch bursts)
        val now = System.currentTimeMillis()
        val desiredCloudGap = when {
            forceNextFirestoreUpload -> 95L
            targetStreamFps >= 45 -> 115L
            targetStreamFps >= 20 -> 150L
            targetStreamFps >= 10 -> 200L
            else -> 320L
        }
        if (now - lastFirestoreUploadMs < desiredCloudGap && seq > 1L) return
        val encoded = Base64.encodeToString(jpegBytes, Base64.NO_WRAP)
        if (encoded.length > 175_000) return
        lastFirestoreUploadMs = now
        forceNextFirestoreUpload = false

        val payload = mapOf(
            "sessionId" to sessionId,
            "ownerUid" to ownerUid,
            "requesterUid" to requesterUid,
            "frameBase64" to encoded,
            "width" to width,
            "height" to height,
            "frameSeq" to seq,
            "fps" to estFps,
            "updatedAt" to FieldValue.serverTimestamp()
        )
        db.collection("liveSessions").document(sessionId)
            .collection("frames").document("latest")
            .set(payload)
            .addOnSuccessListener {
                WebRtcAutoSessionEngine.markConnected(
                    sessionId = sessionId,
                    iceCount = WebRtcAutoSessionEngine.telemetry.value.gatheredIceCount.coerceAtLeast(2),
                    summary = "All-Apps Live Mirror ($source • ${estFps} FPS)"
                )
            }
            .addOnFailureListener { err ->
                Log.w(REMOTE_TAG, "Mirror frame upload failed for $sessionId: ${err.message}")
            }
    }

    private fun captureMirrorFrame(onResult: (MirrorCaptureResult) -> Unit) {
        val (screenW, screenH) = screenDimensionsPx().let { it.first.toInt() to it.second.toInt() }
        val powerManager = getSystemService(Context.POWER_SERVICE) as? PowerManager
        val keyguardManager = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        val isInteractive = powerManager?.isInteractive ?: true
        val isLocked = keyguardManager?.isKeyguardLocked ?: false

        if (!isInteractive || streamMode == "FAST_UI") {
            screenshotExecutor.execute {
                onResult(
                    buildWindowTreeFallback(
                        screenW,
                        screenH,
                        isSecure = isLocked,
                        isScreenOff = !isInteractive
                    )
                )
            }
            return
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching {
                takeScreenshot(
                    Display.DEFAULT_DISPLAY,
                    screenshotExecutor,
                    object : TakeScreenshotCallback {
                        override fun onSuccess(screenshot: ScreenshotResult) {
                            val outcome = runCatching {
                                val hb = screenshot.hardwareBuffer
                                val cs = screenshot.colorSpace
                                val hwBmp = Bitmap.wrapHardwareBuffer(hb, cs)
                                val softBmp = hwBmp?.copy(Bitmap.Config.ARGB_8888, false)
                                hwBmp?.recycle()
                                hb.close()

                                if (softBmp == null) {
                                    return@runCatching buildWindowTreeFallback(screenW, screenH, isSecure = isLocked, isScreenOff = false)
                                }

                                val targetW = if (streamMode == "HD") 520 else 360
                                val scale = (targetW.toFloat() / softBmp.width.toFloat()).coerceAtMost(1f)
                                val dstW = (softBmp.width * scale).roundToInt().coerceIn(180, 560)
                                val dstH = (softBmp.height * scale).roundToInt().coerceIn(240, 1080)

                                val targetBitmap = reusableScaledBitmap?.takeIf {
                                    !it.isRecycled && it.width == dstW && it.height == dstH
                                } ?: run {
                                    reusableScaledBitmap?.let { if (!it.isRecycled) it.recycle() }
                                    Bitmap.createBitmap(dstW, dstH, Bitmap.Config.RGB_565).also {
                                        reusableScaledBitmap = it
                                    }
                                }
                                Canvas(targetBitmap).drawBitmap(
                                    softBmp,
                                    Rect(0, 0, softBmp.width, softBmp.height),
                                    Rect(0, 0, dstW, dstH),
                                    fastScalePaint
                                )
                                softBmp.recycle()

                                if (isBitmapMostlyBlack(targetBitmap)) {
                                    return@runCatching buildWindowTreeFallback(screenW, screenH, isSecure = isLocked, isScreenOff = false)
                                }

                                encodeBitmapResult(targetBitmap, if (streamMode == "HD") "HD Pixel" else "Fast 60 Pixel")
                            }.getOrElse {
                                buildWindowTreeFallback(screenW, screenH, isSecure = isLocked, isScreenOff = false)
                            }
                            onResult(outcome)
                        }

                        override fun onFailure(errorCode: Int) {
                            if (errorCode == ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT) {
                                onResult(MirrorCaptureResult.Throttled)
                            } else {
                                val isSecure = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
                                    errorCode == ERROR_TAKE_SCREENSHOT_SECURE_WINDOW
                                onResult(buildWindowTreeFallback(screenW, screenH, isSecure = isSecure || isLocked, isScreenOff = false))
                            }
                        }
                    }
                )
            }.onFailure {
                onResult(buildWindowTreeFallback(screenW, screenH, isSecure = isLocked, isScreenOff = false))
            }
        } else {
            screenshotExecutor.execute {
                onResult(buildWindowTreeFallback(screenW, screenH, isSecure = isLocked, isScreenOff = false))
            }
        }
    }

    private fun encodeBitmapResult(bitmap: Bitmap, source: String): MirrorCaptureResult {
        val jpegQuality = when (streamMode) {
            "HD" -> 68
            "FAST_UI" -> 42
            else -> 48
        }
        reusableBaos.reset()
        bitmap.compress(Bitmap.CompressFormat.JPEG, jpegQuality, reusableBaos)
        var bytes = reusableBaos.toByteArray()
        if (bytes.size > 120_000) {
            reusableBaos.reset()
            bitmap.compress(Bitmap.CompressFormat.JPEG, 34, reusableBaos)
            bytes = reusableBaos.toByteArray()
        }
        return if (bytes.isNotEmpty() && bytes.size <= 130_000) {
            MirrorCaptureResult.Jpeg(bytes, bitmap.width, bitmap.height, source)
        } else {
            MirrorCaptureResult.Unavailable
        }
    }

    private fun isBitmapMostlyBlack(bitmap: Bitmap): Boolean {
        val w = bitmap.width
        val h = bitmap.height
        if (w < 4 || h < 4) return true
        val stepX = (w / 8).coerceAtLeast(1)
        val stepY = (h / 8).coerceAtLeast(1)
        var y = stepY / 2
        while (y < h) {
            var x = stepX / 2
            while (x < w) {
                val c = bitmap.getPixel(x, y)
                if (maxOf(Color.red(c), Color.green(c), Color.blue(c)) > 4) return false
                x += stepX
            }
            y += stepY
        }
        return true
    }

    /**
     * Wifi_link-style Interactive Window-Tree fallback renderer so Admin never sees a dead black
     * screen when the child's display is off, locked, or showing a FLAG_SECURE screen.
     */
    private fun buildWindowTreeFallback(
        screenW: Int,
        screenH: Int,
        isSecure: Boolean,
        isScreenOff: Boolean
    ): MirrorCaptureResult {
        return runCatching {
            val collected = mutableListOf<A11yNodeVisual>()
            val roots = mutableListOf<AccessibilityNodeInfo>()
            runCatching {
                windows?.sortedBy { it.layer }?.forEach { win -> win.root?.let { roots += it } }
            }
            if (roots.isEmpty()) {
                runCatching { rootInActiveWindow }.getOrNull()?.let { roots += it }
            }
            val pkgLabel = roots.lastOrNull()?.packageName?.toString()
            for (root in roots) {
                collectNodeVisuals(root, 0, collected)
            }

            val safeW = screenW.coerceAtLeast(360)
            val safeH = screenH.coerceAtLeast(640)
            val dstW = 360
            val dstH = (dstW.toFloat() * safeH.toFloat() / safeW.toFloat()).roundToInt().coerceIn(480, 860)
            val scaleX = dstW.toFloat() / safeW.toFloat()
            val scaleY = dstH.toFloat() / safeH.toFloat()

            val bmp = reusableTreeBitmap?.takeIf { !it.isRecycled && it.width == dstW && it.height == dstH }
                ?: run {
                    reusableTreeBitmap?.let { if (!it.isRecycled) it.recycle() }
                    Bitmap.createBitmap(dstW, dstH, Bitmap.Config.RGB_565).also { reusableTreeBitmap = it }
                }

            val canvas = Canvas(bmp)
            canvas.drawColor(Color.parseColor("#0B1117"))

            val clickFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = Color.parseColor("#FF14202E") }
            val clickStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.2f; color = Color.parseColor("#5564748B") }
            val editFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = Color.parseColor("#FF172536") }
            val editStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.5f; color = Color.parseColor("#9938BDF8") }
            val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#F1F5F9")
                textSize = 13f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
            }

            for (node in collected) {
                val left = (node.bounds.left * scaleX).coerceIn(0f, dstW.toFloat())
                val top = (node.bounds.top * scaleY).coerceIn(0f, dstH.toFloat())
                val right = (node.bounds.right * scaleX).coerceIn(0f, dstW.toFloat())
                val bottom = (node.bounds.bottom * scaleY).coerceIn(0f, dstH.toFloat())
                val w = right - left
                val h = bottom - top
                if (w < 4f || h < 4f) continue
                val rect = RectF(left, top, right, bottom)
                val radius = (minOf(w, h) * 0.14f).coerceIn(4f, 14f)
                when {
                    node.isEditable -> {
                        canvas.drawRoundRect(rect, radius, radius, editFill)
                        canvas.drawRoundRect(rect, radius, radius, editStroke)
                    }
                    node.isClickable -> {
                        canvas.drawRoundRect(rect, radius, radius, clickFill)
                        canvas.drawRoundRect(rect, radius, radius, clickStroke)
                    }
                }
                val txt = node.label?.trim()
                if (!txt.isNullOrBlank() && w > 18f && h > 12f) {
                    val ellipsized = TextUtils.ellipsize(txt, textPaint, (w - 8f).coerceAtLeast(10f), TextUtils.TruncateAt.END).toString()
                    canvas.drawText(ellipsized, left + 4f, top + (h / 2f) + 4f, textPaint)
                }
            }

            val bannerBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                color = if (isScreenOff || isSecure) Color.parseColor("#CC7C2D12") else Color.parseColor("#CC0F172A")
            }
            val bannerText = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (isScreenOff || isSecure) Color.parseColor("#FED7AA") else Color.parseColor("#38BDF8")
                textSize = 13f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            }
            val statusLine = when {
                isScreenOff -> "Screen Asleep • Tap Wake Screen in Tools"
                isSecure -> "Protected / Lock Screen • Touch Control Ready"
                else -> "UI Mirror • ${pkgLabel?.substringAfterLast('.') ?: "Android"}"
            }
            canvas.drawRect(0f, 0f, dstW.toFloat(), 32f, bannerBg)
            canvas.drawText(statusLine, 10f, 21f, bannerText)

            encodeBitmapResult(bmp, if (isScreenOff) "Screen Off" else if (isSecure) "Protected UI" else "UI Tree")
        }.getOrElse {
            MirrorCaptureResult.Unavailable
        }
    }

    private fun collectNodeVisuals(node: AccessibilityNodeInfo, depth: Int, out: MutableList<A11yNodeVisual>) {
        if (out.size >= 140 || depth > 12) return
        if (node.isVisibleToUser) {
            val rect = Rect()
            node.getBoundsInScreen(rect)
            if (rect.width() > 2 && rect.height() > 2) {
                val label = node.text?.toString()?.takeIf { it.isNotBlank() }
                    ?: node.contentDescription?.toString()?.takeIf { it.isNotBlank() }
                    ?: if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        node.hintText?.toString()?.takeIf { it.isNotBlank() }
                    } else null
                if (label != null || node.isClickable || node.isEditable) {
                    out += A11yNodeVisual(rect, label, node.isClickable, node.isEditable, depth)
                }
            }
        }
        val childCount = node.childCount.coerceAtMost(20)
        for (i in 0 until childCount) {
            val child = node.getChild(i) ?: continue
            collectNodeVisuals(child, depth + 1, out)
        }
    }

    private fun stopAccessibilityScreenStream() {
        mirrorLoopJob?.cancel()
        mirrorLoopJob = null
        postInputRefreshJob?.cancel()
        postInputRefreshJob = null
        activeShotSessionId = null
        captureInFlight.set(false)
        _isAccessibilityScreenStreaming.value = false
        _activeAccessibilitySessionId.value = null
        if (!MediaSessionForegroundService.isActive.value && !ScreenShareForegroundService.isSharing.value) {
            DirectLanStreamHost.stop()
        }
    }

    private fun detachFirestoreListeners() {
        stopAccessibilityScreenStream()
        usageRefreshJob?.cancel()
        usageRefreshJob = null
        deviceListener?.remove()
        deviceListener = null
        sessionListener?.remove()
        sessionListener = null
        controlsListener?.remove()
        controlsListener = null
        policiesListener?.remove()
        policiesListener = null
        observedControlSessionId = null
        observedUid = null
    }

    private fun teardownCloudListeners() {
        detachFirestoreListeners()
        authStateListener?.let { Firebase.auth.removeAuthStateListener(it) }
        authStateListener = null
        serviceScope?.cancel()
        serviceScope = null
    }

    private fun screenDimensionsPx(): Pair<Float, Float> {
        return try {
            val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val bounds = wm.maximumWindowMetrics.bounds
                bounds.width().toFloat().coerceAtLeast(1f) to bounds.height().toFloat().coerceAtLeast(1f)
            } else {
                val dm = DisplayMetrics()
                @Suppress("DEPRECATION")
                wm.defaultDisplay.getRealMetrics(dm)
                dm.widthPixels.toFloat().coerceAtLeast(1f) to dm.heightPixels.toFloat().coerceAtLeast(1f)
            }
        } catch (_: Exception) {
            val dm = resources.displayMetrics
            dm.widthPixels.toFloat().coerceAtLeast(1f) to dm.heightPixels.toFloat().coerceAtLeast(1f)
        }
    }

    fun executeTouchDown(normX: Float, normY: Float): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return false
        val (w, h) = screenDimensionsPx()
        val px = (normX.coerceIn(0.005f, 0.995f) * w)
        val py = (normY.coerceIn(0.005f, 0.995f) * h)
        mainHandler.post {
            try {
                pendingLivePoints.clear()
                recordedLiveTrail.clear()
                pendingLiveTouchUp = null
                liveTouchDownX = px
                liveTouchDownY = py
                liveTouchLastX = px
                liveTouchLastY = py
                liveTouchDownMs = System.currentTimeMillis()
                liveTouchMoved = false
                liveTouchCompletedViaContinue = false
                recordedLiveTrail.add(px to py)

                // Cleanly end any orphaned continuous stroke before beginning a fresh touch
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && activeLiveStroke != null && !liveGestureInFlight) {
                    val prev = activeLiveStroke
                    activeLiveStroke = null
                    runCatching {
                        val endPath = Path().apply { moveTo(liveTouchLastX, liveTouchLastY) }
                        val endStroke = prev!!.continueStroke(endPath, 0L, 12L, false)
                        dispatchGesture(GestureDescription.Builder().addStroke(endStroke).build(), null, mainHandler)
                    }
                } else {
                    activeLiveStroke = null
                    liveGestureInFlight = false
                }

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    val path = Path().apply { moveTo(px, py) }
                    val stroke = GestureDescription.StrokeDescription(path, 0L, 20L, true)
                    activeLiveStroke = stroke
                    liveGestureInFlight = true
                    val accepted = dispatchGesture(
                        GestureDescription.Builder().addStroke(stroke).build(),
                        object : GestureResultCallback() {
                            override fun onCompleted(gestureDescription: GestureDescription?) {
                                if (activeLiveStroke === stroke) {
                                    liveGestureInFlight = false
                                    liveTouchCompletedViaContinue = true
                                    drainNextLiveTouchSegment(w, h)
                                }
                            }

                            override fun onCancelled(gestureDescription: GestureDescription?) {
                                if (activeLiveStroke === stroke) {
                                    activeLiveStroke = null
                                    liveGestureInFlight = false
                                }
                            }
                        },
                        mainHandler
                    )
                    if (!accepted) {
                        activeLiveStroke = null
                        liveGestureInFlight = false
                    }
                }
            } catch (e: Exception) {
                activeLiveStroke = null
                liveGestureInFlight = false
                Log.w(REMOTE_TAG, "Live touch DOWN failed: ${e.message}")
            }
        }
        return true
    }

    fun executeTouchMove(normX: Float, normY: Float): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return false
        val (w, h) = screenDimensionsPx()
        val px = (normX.coerceIn(0.005f, 0.995f) * w)
        val py = (normY.coerceIn(0.005f, 0.995f) * h)
        mainHandler.post {
            val dx = px - liveTouchLastX
            val dy = py - liveTouchLastY
            if (dx * dx + dy * dy < 6f) return@post
            liveTouchMoved = true
            if (recordedLiveTrail.size < 48) {
                recordedLiveTrail.add(px to py)
            }
            if (pendingLivePoints.size >= 16) {
                pendingLivePoints.removeFirst()
            }
            pendingLivePoints.addLast(px to py)
            if (!liveGestureInFlight && activeLiveStroke != null) {
                drainNextLiveTouchSegment(w, h)
            }
        }
        return true
    }

    fun executeTouchUp(normX: Float, normY: Float): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return false
        val (w, h) = screenDimensionsPx()
        val px = (normX.coerceIn(0.005f, 0.995f) * w)
        val py = (normY.coerceIn(0.005f, 0.995f) * h)
        mainHandler.post {
            pendingLiveTouchUp = px to py
            if (!liveGestureInFlight) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && activeLiveStroke != null) {
                    drainNextLiveTouchSegment(w, h)
                } else if (!liveTouchCompletedViaContinue || liveTouchMoved) {
                    // Seamless rock-solid atomic fallback if continuous stroke wasn't active or was cancelled
                    dispatchAtomicRecordedGesture(px, py, w, h)
                }
            }
        }
        return true
    }

    private fun drainNextLiveTouchSegment(w: Float, h: Float) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val prev = activeLiveStroke ?: return
        if (liveGestureInFlight) return

        val upTarget = pendingLiveTouchUp
        if (upTarget != null) {
            pendingLiveTouchUp = null
            activeLiveStroke = null
            val path = Path().apply {
                moveTo(liveTouchLastX, liveTouchLastY)
                while (pendingLivePoints.isNotEmpty()) {
                    val pt = pendingLivePoints.removeFirst()
                    lineTo(pt.first, pt.second)
                    liveTouchLastX = pt.first
                    liveTouchLastY = pt.second
                }
                lineTo(upTarget.first, upTarget.second)
                liveTouchLastX = upTarget.first
                liveTouchLastY = upTarget.second
            }
            runCatching {
                val finishStroke = prev.continueStroke(path, 0L, 18L, false)
                val accepted = dispatchGesture(
                    GestureDescription.Builder().addStroke(finishStroke).build(),
                    object : GestureResultCallback() {
                        override fun onCompleted(gestureDescription: GestureDescription?) {
                            triggerImmediateFrameRefresh()
                        }
                    },
                    mainHandler
                )
                if (!accepted) {
                    dispatchAtomicRecordedGesture(upTarget.first, upTarget.second, w, h)
                }
            }.onFailure {
                dispatchAtomicRecordedGesture(upTarget.first, upTarget.second, w, h)
            }
            return
        }

        if (pendingLivePoints.isNotEmpty()) {
            val path = Path().apply {
                moveTo(liveTouchLastX, liveTouchLastY)
                while (pendingLivePoints.isNotEmpty()) {
                    val pt = pendingLivePoints.removeFirst()
                    lineTo(pt.first, pt.second)
                    liveTouchLastX = pt.first
                    liveTouchLastY = pt.second
                }
            }
            runCatching {
                val nextStroke = prev.continueStroke(path, 0L, 26L, true)
                activeLiveStroke = nextStroke
                liveGestureInFlight = true
                val accepted = dispatchGesture(
                    GestureDescription.Builder().addStroke(nextStroke).build(),
                    object : GestureResultCallback() {
                        override fun onCompleted(gestureDescription: GestureDescription?) {
                            if (activeLiveStroke === nextStroke) {
                                liveGestureInFlight = false
                                notifyWindowUpdated()
                                drainNextLiveTouchSegment(w, h)
                            }
                        }

                        override fun onCancelled(gestureDescription: GestureDescription?) {
                            if (activeLiveStroke === nextStroke) {
                                activeLiveStroke = null
                                liveGestureInFlight = false
                            }
                        }
                    },
                    mainHandler
                )
                if (!accepted) {
                    activeLiveStroke = null
                    liveGestureInFlight = false
                }
            }.onFailure {
                activeLiveStroke = null
                liveGestureInFlight = false
            }
        }
    }

    private fun dispatchAtomicRecordedGesture(endX: Float, endY: Float, w: Float, h: Float) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return
        val held = (System.currentTimeMillis() - liveTouchDownMs).coerceIn(40L, 900L)
        val dx = endX - liveTouchDownX
        val dy = endY - liveTouchDownY
        val moved = liveTouchMoved || (dx * dx + dy * dy > 160f)
        val path = Path().apply {
            moveTo(liveTouchDownX, liveTouchDownY)
            if (moved) {
                for (pt in recordedLiveTrail.drop(1)) {
                    lineTo(pt.first, pt.second)
                }
                lineTo(endX, endY)
            }
        }
        val dur = if (moved) held.coerceIn(75L, 750L) else if (held >= 420L) 540L else 45L
        runCatching {
            val stroke = GestureDescription.StrokeDescription(path, 0L, dur)
            dispatchGesture(
                GestureDescription.Builder().addStroke(stroke).build(),
                object : GestureResultCallback() {
                    override fun onCompleted(gestureDescription: GestureDescription?) {
                        triggerImmediateFrameRefresh()
                    }
                },
                mainHandler
            )
        }
        pendingLivePoints.clear()
        recordedLiveTrail.clear()
        pendingLiveTouchUp = null
    }

    fun executePolySwipe(points: List<Pair<Float, Float>>, durationMs: Long): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N || points.size < 2) return false
        val (w, h) = screenDimensionsPx()
        val safeDuration = durationMs.coerceIn(65L, 950L)
        mainHandler.post {
            try {
                val path = Path().apply {
                    val p0 = points.first()
                    moveTo(p0.first.coerceIn(0.005f, 0.995f) * w, p0.second.coerceIn(0.005f, 0.995f) * h)
                    for (pt in points.drop(1)) {
                        lineTo(pt.first.coerceIn(0.005f, 0.995f) * w, pt.second.coerceIn(0.005f, 0.995f) * h)
                    }
                }
                val stroke = GestureDescription.StrokeDescription(path, 0L, safeDuration)
                dispatchGesture(
                    GestureDescription.Builder().addStroke(stroke).build(),
                    object : GestureResultCallback() {
                        override fun onCompleted(gestureDescription: GestureDescription?) {
                            triggerImmediateFrameRefresh()
                        }
                    },
                    mainHandler
                )
            } catch (e: Exception) {
                Log.w(REMOTE_TAG, "Dynamic poly-swipe dispatch failed: ${e.message}")
            }
        }
        return true
    }

    fun executeTap(normX: Float, normY: Float, longPress: Boolean = false): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return false
        val (w, h) = screenDimensionsPx()
        val px = (normX.coerceIn(0.005f, 0.995f) * w)
        val py = (normY.coerceIn(0.005f, 0.995f) * h)
        val duration = if (longPress) 540L else 45L
        mainHandler.post {
            try {
                val path = Path().apply { moveTo(px, py) }
                val stroke = GestureDescription.StrokeDescription(path, 0L, duration)
                val gesture = GestureDescription.Builder().addStroke(stroke).build()
                dispatchGesture(
                    gesture,
                    object : GestureResultCallback() {
                        override fun onCompleted(gestureDescription: GestureDescription?) {
                            triggerImmediateFrameRefresh()
                        }
                        override fun onCancelled(gestureDescription: GestureDescription?) {
                            Log.w(REMOTE_TAG, "Tap gesture cancelled at ($px, $py)")
                        }
                    },
                    mainHandler
                )
            } catch (e: Exception) {
                Log.w(REMOTE_TAG, "Global tap dispatch failed: ${e.message}")
            }
        }
        return true
    }

    fun executeSwipe(
        startNormX: Float,
        startNormY: Float,
        endNormX: Float,
        endNormY: Float,
        durationMs: Long
    ): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return false
        val (w, h) = screenDimensionsPx()
        val sx = (startNormX.coerceIn(0.01f, 0.99f) * w)
        val sy = (startNormY.coerceIn(0.01f, 0.99f) * h)
        val ex = (endNormX.coerceIn(0.01f, 0.99f) * w)
        val ey = (endNormY.coerceIn(0.01f, 0.99f) * h)
        val safeDuration = durationMs.coerceIn(55L, 950L)
        mainHandler.post {
            try {
                val path = Path().apply {
                    moveTo(sx, sy)
                    lineTo(ex, ey)
                }
                val stroke = GestureDescription.StrokeDescription(path, 0L, safeDuration)
                val gesture = GestureDescription.Builder().addStroke(stroke).build()
                dispatchGesture(
                    gesture,
                    object : GestureResultCallback() {
                        override fun onCompleted(gestureDescription: GestureDescription?) {
                            triggerImmediateFrameRefresh()
                        }
                    },
                    mainHandler
                )
            } catch (e: Exception) {
                Log.w(REMOTE_TAG, "Global swipe dispatch failed: ${e.message}")
            }
        }
        return true
    }

    fun executeTextInput(text: String): Boolean {
        mainHandler.post {
            runCatching {
                val focus = rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
                if (focus != null && focus.isEditable) {
                    val existing = focus.text?.toString().orEmpty()
                    val updated = if (text == "\b") existing.dropLast(1) else existing + text
                    val args = Bundle().apply {
                        putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, updated)
                    }
                    focus.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
                    triggerImmediateFrameRefresh()
                }
            }
        }
        return true
    }

    fun executeImeEnter(): Boolean {
        mainHandler.post {
            runCatching {
                val focus = rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
                if (focus != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    focus.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
                    triggerImmediateFrameRefresh()
                }
            }
        }
        return true
    }

    fun executeSystemAction(actionId: Int): Boolean {
        mainHandler.post {
            runCatching {
                performGlobalAction(actionId)
                triggerImmediateFrameRefresh()
            }
        }
        return true
    }

    fun executeVolumeAdjust(direction: Int): Boolean {
        mainHandler.post {
            runCatching {
                val am = getSystemService(AUDIO_SERVICE) as? AudioManager
                am?.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, AudioManager.FLAG_SHOW_UI)
                triggerImmediateFrameRefresh()
            }
        }
        return true
    }

    fun executeMuteToggle(): Boolean {
        mainHandler.post {
            runCatching {
                val am = getSystemService(AUDIO_SERVICE) as? AudioManager
                val dir = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    AudioManager.ADJUST_TOGGLE_MUTE
                } else {
                    AudioManager.ADJUST_LOWER
                }
                am?.adjustStreamVolume(AudioManager.STREAM_MUSIC, dir, AudioManager.FLAG_SHOW_UI)
                triggerImmediateFrameRefresh()
            }
        }
        return true
    }

    companion object {
        @Volatile
        private var instanceRef: WeakReference<FamilyGuardRemoteControlService>? = null

        private val _isConnected = MutableStateFlow(false)
        val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

        private val _isAccessibilityScreenStreaming = MutableStateFlow(false)
        val isAccessibilityScreenStreaming: StateFlow<Boolean> = _isAccessibilityScreenStreaming.asStateFlow()

        private val _activeAccessibilitySessionId = MutableStateFlow<String?>(null)
        val activeAccessibilitySessionId: StateFlow<String?> = _activeAccessibilitySessionId.asStateFlow()

        private val _isScreenPaused = MutableStateFlow(false)
        val isScreenPaused: StateFlow<Boolean> = _isScreenPaused.asStateFlow()

        private val blockedPackages: MutableSet<String> = Collections.synchronizedSet(mutableSetOf())
        private val blockedPackageLabels: MutableMap<String, String> = Collections.synchronizedMap(mutableMapOf())

        fun setScreenPaused(paused: Boolean) {
            _isScreenPaused.value = paused
            if (paused) {
                instanceRef?.get()?.performGlobalAction(GLOBAL_ACTION_HOME)
            }
        }

        fun updateBlockedPackages(packages: Set<String>, labels: Map<String, String> = emptyMap()) {
            synchronized(blockedPackages) {
                blockedPackages.clear()
                blockedPackages.addAll(packages)
            }
            synchronized(blockedPackageLabels) {
                blockedPackageLabels.clear()
                blockedPackageLabels.putAll(labels)
            }
        }

        fun addBlockedPackage(packageName: String, label: String = packageName) {
            if (packageName.isBlank()) return
            synchronized(blockedPackages) { blockedPackages.add(packageName) }
            synchronized(blockedPackageLabels) { blockedPackageLabels[packageName] = label.ifBlank { packageName } }
            val svc = instanceRef?.get()
            if (svc != null) {
                val activePkg = runCatching { svc.rootInActiveWindow?.packageName?.toString() }.getOrNull()
                if (activePkg == packageName) {
                    svc.performGlobalAction(GLOBAL_ACTION_HOME)
                }
            }
        }

        fun isEnabledInSettings(context: Context): Boolean {
            if (_isConnected.value && instanceRef?.get() != null) return true
            return try {
                val enabled = Settings.Secure.getString(
                    context.contentResolver,
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
                ).orEmpty()
                val expected = ComponentName(context, FamilyGuardRemoteControlService::class.java).flattenToString()
                val shortExpected = ComponentName(context, FamilyGuardRemoteControlService::class.java).flattenToShortString()
                enabled.contains(expected, ignoreCase = true) || enabled.contains(shortExpected, ignoreCase = true)
            } catch (_: Exception) {
                false
            }
        }

        fun openAccessibilitySettings(context: Context) {
            runCatching {
                val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
            }
        }

        fun performTouchDown(normX: Float, normY: Float): Boolean =
            instanceRef?.get()?.executeTouchDown(normX, normY) == true

        fun performTouchMove(normX: Float, normY: Float): Boolean =
            instanceRef?.get()?.executeTouchMove(normX, normY) == true

        fun performTouchUp(normX: Float, normY: Float): Boolean =
            instanceRef?.get()?.executeTouchUp(normX, normY) == true

        fun performPolySwipe(points: List<Pair<Float, Float>>, durationMs: Long): Boolean =
            instanceRef?.get()?.executePolySwipe(points, durationMs) == true

        fun performTap(normX: Float, normY: Float, longPress: Boolean = false): Boolean =
            instanceRef?.get()?.executeTap(normX, normY, longPress) == true

        fun performSwipe(
            startNormX: Float,
            startNormY: Float,
            endNormX: Float,
            endNormY: Float,
            durationMs: Long
        ): Boolean = instanceRef?.get()?.executeSwipe(startNormX, startNormY, endNormX, endNormY, durationMs) == true

        fun performBack(): Boolean = instanceRef?.get()?.executeSystemAction(GLOBAL_ACTION_BACK) == true
        fun performHome(): Boolean = instanceRef?.get()?.executeSystemAction(GLOBAL_ACTION_HOME) == true
        fun performRecents(): Boolean = instanceRef?.get()?.executeSystemAction(GLOBAL_ACTION_RECENTS) == true
        fun performNotifications(): Boolean = instanceRef?.get()?.executeSystemAction(GLOBAL_ACTION_NOTIFICATIONS) == true
        fun performPowerDialog(): Boolean = instanceRef?.get()?.executeSystemAction(GLOBAL_ACTION_POWER_DIALOG) == true
        fun performLockScreen(): Boolean = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            instanceRef?.get()?.executeSystemAction(GLOBAL_ACTION_LOCK_SCREEN) == true
        } else false
        fun performVolumeUp(): Boolean = instanceRef?.get()?.executeVolumeAdjust(AudioManager.ADJUST_RAISE) == true
        fun performVolumeDown(): Boolean = instanceRef?.get()?.executeVolumeAdjust(AudioManager.ADJUST_LOWER) == true
        fun performMuteToggle(): Boolean = instanceRef?.get()?.executeMuteToggle() == true
        fun performTextInput(text: String): Boolean = instanceRef?.get()?.executeTextInput(text) == true
        fun performImeEnter(): Boolean = instanceRef?.get()?.executeImeEnter() == true
        fun setStreamProfile(context: Context, mode: String, fps: Int): Boolean {
            WindowSnapshotRelay.updateTargetFps(fps)
            val svc = instanceRef?.get()
            if (svc != null) {
                svc.applyStreamProfile(mode, fps)
            } else {
                ScreenShareForegroundService.updateStreamProfile(context, mode, fps)
            }
            return true
        }
        fun requestMirrorRefresh() { instanceRef?.get()?.triggerImmediateFrameRefresh() }
    }
}

/**
 * Shared real-time remote control event dispatcher (Wifi_link command set) used by
 * FamilyGuardRemoteControlService, FamilyGuardSyncService, and FamilyGuardViewModel.
 */
object RemoteControlDispatcher {
    const val CMD_BACK = "__CMD_BACK__"
    const val CMD_HOME = "__CMD_HOME__"
    const val CMD_RECENTS = "__CMD_RECENTS__"
    const val CMD_NOTIFICATIONS = "__CMD_NOTIF__"
    const val CMD_WAKE_SCREEN = "__CMD_WAKE__"
    const val CMD_LOCK_SCREEN = "__CMD_LOCK__"
    const val CMD_POWER_DIALOG = "__CMD_POWER__"
    const val CMD_VOL_UP = "__CMD_VOL_UP__"
    const val CMD_VOL_DOWN = "__CMD_VOL_DOWN__"
    const val CMD_MUTE = "__CMD_MUTE__"
    const val CMD_SWITCH_CAMERA = "__CMD_SWITCH_CAM__"
    const val CMD_KEY_DEL = "__CMD_KEY_DEL__"
    const val CMD_KEY_ENTER = "__CMD_KEY_ENTER__"
    const val CMD_REFRESH_FRAME = "__CMD_REFRESH__"
    const val CMD_LONG_PRESS = "__LONG_PRESS__"
    const val CMD_TOUCH_DOWN = "__TD__"
    const val CMD_TOUCH_MOVE = "__TM__"
    const val CMD_TOUCH_UP = "__TU__"
    const val CMD_STREAM_MODE_PREFIX = "__MODE__:"
    const val POLY_SWIPE_PREFIX = "__POLY__:"
    const val SWIPE_PREFIX = "__SWIPE__:"
    const val TEXT_PREFIX = "__TEXT__:"

    private val dispatchedEventIds: MutableSet<String> = Collections.synchronizedSet(mutableSetOf())
    private val fallbackScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    fun isSilentSystemCommand(label: String): Boolean {
        return label == CMD_BACK ||
            label == CMD_HOME ||
            label == CMD_RECENTS ||
            label == CMD_NOTIFICATIONS ||
            label == CMD_WAKE_SCREEN ||
            label == CMD_LOCK_SCREEN ||
            label == CMD_POWER_DIALOG ||
            label == CMD_VOL_UP ||
            label == CMD_VOL_DOWN ||
            label == CMD_MUTE ||
            label == CMD_SWITCH_CAMERA ||
            label == CMD_KEY_DEL ||
            label == CMD_KEY_ENTER ||
            label == CMD_REFRESH_FRAME ||
            label == CMD_LONG_PRESS ||
            label == CMD_TOUCH_DOWN ||
            label == CMD_TOUCH_MOVE ||
            label == CMD_TOUCH_UP ||
            label.startsWith(CMD_STREAM_MODE_PREFIX) ||
            label.startsWith(POLY_SWIPE_PREFIX) ||
            label.startsWith(SWIPE_PREFIX) ||
            label.startsWith(TEXT_PREFIX)
    }

    fun formatStreamModeCommand(mode: String, fps: Int): String = "$CMD_STREAM_MODE_PREFIX$mode:${fps.coerceIn(1, 60)}"

    fun formatPolySwipeLabel(points: List<Pair<Float, Float>>, durationMs: Long = 220L): String {
        val sampled = if (points.size <= 10) {
            points
        } else {
            val step = (points.size - 1).toFloat() / 9f
            (0..9).map { i -> points[(i * step).roundToInt().coerceIn(0, points.lastIndex)] }
        }
        val coords = sampled.joinToString(";") { (x, y) ->
            String.format(java.util.Locale.US, "%.3f,%.3f", x.coerceIn(0.005f, 0.995f), y.coerceIn(0.005f, 0.995f))
        }
        return "$POLY_SWIPE_PREFIX$coords:${durationMs.coerceIn(65L, 950L)}".take(198)
    }

    fun formatSwipeLabel(endNormX: Float, endNormY: Float, durationMs: Long = 220L): String {
        val ex = String.format(java.util.Locale.US, "%.4f", endNormX.coerceIn(0.005f, 0.995f))
        val ey = String.format(java.util.Locale.US, "%.4f", endNormY.coerceIn(0.005f, 0.995f))
        return "$SWIPE_PREFIX$ex:$ey:${durationMs.coerceIn(55L, 950L)}"
    }

    fun formatTextLabel(text: String): String = "$TEXT_PREFIX${text.take(180)}"

    fun claimEvent(eventId: String): Boolean {
        if (eventId.isBlank()) return false
        if (dispatchedEventIds.size > 500) {
            dispatchedEventIds.clear()
        }
        return dispatchedEventIds.add(eventId)
    }

    fun executeRawSocketCommandSync(context: Context, line: String): Boolean {
        val parts = line.split("|", limit = 4)
        if (parts.size < 4) return false
        val evt = ScreenControlEvent(
            id = "lan_${System.nanoTime()}",
            actionType = parts[0],
            normX = parts[1].toDoubleOrNull() ?: 0.5,
            normY = parts[2].toDoubleOrNull() ?: 0.5,
            label = parts[3]
        )
        return executeEventSync(context, evt)
    }

    suspend fun executeRawSocketCommand(context: Context, line: String): Boolean =
        executeRawSocketCommandSync(context, line)

    suspend fun executeEvent(context: Context, evt: ScreenControlEvent): Boolean =
        executeEventSync(context, evt)

    fun executeEventSync(context: Context, evt: ScreenControlEvent): Boolean {
        val handled = when (evt.actionType) {
            "tap_pointer" -> {
                when {
                    evt.label == CMD_TOUCH_DOWN -> {
                        val a11yOk = FamilyGuardRemoteControlService.performTouchDown(
                            normX = evt.normX.toFloat(),
                            normY = evt.normY.toFloat()
                        )
                        if (!a11yOk) {
                            fallbackScope.launch {
                                WindowSnapshotRelay.dispatchRemoteTouchDown(
                                    context,
                                    evt.normX.toFloat(),
                                    evt.normY.toFloat()
                                )
                            }
                        }
                        true
                    }
                    evt.label == CMD_TOUCH_MOVE -> {
                        val a11yOk = FamilyGuardRemoteControlService.performTouchMove(
                            normX = evt.normX.toFloat(),
                            normY = evt.normY.toFloat()
                        )
                        if (!a11yOk) {
                            fallbackScope.launch {
                                WindowSnapshotRelay.dispatchRemoteTouchMove(
                                    context,
                                    evt.normX.toFloat(),
                                    evt.normY.toFloat()
                                )
                            }
                        }
                        true
                    }
                    evt.label == CMD_TOUCH_UP -> {
                        val a11yOk = FamilyGuardRemoteControlService.performTouchUp(
                            normX = evt.normX.toFloat(),
                            normY = evt.normY.toFloat()
                        )
                        if (!a11yOk) {
                            fallbackScope.launch {
                                WindowSnapshotRelay.dispatchRemoteTouchUp(
                                    context,
                                    evt.normX.toFloat(),
                                    evt.normY.toFloat()
                                )
                            }
                        }
                        true
                    }
                    evt.label.startsWith(POLY_SWIPE_PREFIX) -> {
                        val body = evt.label.removePrefix(POLY_SWIPE_PREFIX)
                        val durSplit = body.lastIndexOf(':')
                        val coordPart = if (durSplit > 0) body.substring(0, durSplit) else body
                        val dur = if (durSplit > 0) body.substring(durSplit + 1).toLongOrNull() ?: 220L else 220L
                        val pts = coordPart.split(";").mapNotNull { seg ->
                            val xy = seg.split(",")
                            val x = xy.getOrNull(0)?.toFloatOrNull()
                            val y = xy.getOrNull(1)?.toFloatOrNull()
                            if (x != null && y != null) x to y else null
                        }
                        if (pts.size >= 2) {
                            val a11yOk = FamilyGuardRemoteControlService.performPolySwipe(pts, dur)
                            if (!a11yOk) {
                                fallbackScope.launch {
                                    WindowSnapshotRelay.dispatchRemotePolySwipe(context, pts, dur)
                                }
                            }
                            true
                        } else false
                    }
                    evt.label.startsWith(SWIPE_PREFIX) -> {
                        val parts = evt.label.removePrefix(SWIPE_PREFIX).split(":")
                        val endX = parts.getOrNull(0)?.toFloatOrNull() ?: evt.normX.toFloat()
                        val endY = parts.getOrNull(1)?.toFloatOrNull() ?: evt.normY.toFloat()
                        val dur = parts.getOrNull(2)?.toLongOrNull() ?: 200L
                        val a11yOk = FamilyGuardRemoteControlService.performSwipe(
                            startNormX = evt.normX.toFloat(),
                            startNormY = evt.normY.toFloat(),
                            endNormX = endX,
                            endNormY = endY,
                            durationMs = dur
                        )
                        if (!a11yOk) {
                            fallbackScope.launch {
                                WindowSnapshotRelay.dispatchRemoteSwipe(
                                    context = context,
                                    startNormX = evt.normX.toFloat(),
                                    startNormY = evt.normY.toFloat(),
                                    endNormX = endX,
                                    endNormY = endY,
                                    durationMs = dur
                                )
                            }
                        }
                        true
                    }
                    else -> {
                        val isLongPress = evt.label == CMD_LONG_PRESS
                        val a11yOk = FamilyGuardRemoteControlService.performTap(
                            normX = evt.normX.toFloat(),
                            normY = evt.normY.toFloat(),
                            longPress = isLongPress
                        )
                        if (!a11yOk) {
                            fallbackScope.launch {
                                WindowSnapshotRelay.dispatchRemoteTap(
                                    context = context,
                                    normX = evt.normX.toFloat(),
                                    normY = evt.normY.toFloat()
                                )
                            }
                        }
                        true
                    }
                }
            }
            "send_note" -> {
                when {
                    evt.label == CMD_BACK -> {
                        val a11yOk = FamilyGuardRemoteControlService.performBack()
                        if (!a11yOk) {
                            fallbackScope.launch { WindowSnapshotRelay.dispatchRemoteBack(context) }
                        }
                        true
                    }
                    evt.label == CMD_HOME -> FamilyGuardRemoteControlService.performHome()
                    evt.label == CMD_RECENTS -> FamilyGuardRemoteControlService.performRecents()
                    evt.label == CMD_NOTIFICATIONS -> FamilyGuardRemoteControlService.performNotifications()
                    evt.label == CMD_WAKE_SCREEN -> {
                        wakeDeviceScreen(context)
                        FamilyGuardRemoteControlService.requestMirrorRefresh()
                        true
                    }
                    evt.label == CMD_LOCK_SCREEN -> FamilyGuardRemoteControlService.performLockScreen()
                    evt.label == CMD_POWER_DIALOG -> FamilyGuardRemoteControlService.performPowerDialog()
                    evt.label == CMD_VOL_UP -> FamilyGuardRemoteControlService.performVolumeUp()
                    evt.label == CMD_VOL_DOWN -> FamilyGuardRemoteControlService.performVolumeDown()
                    evt.label == CMD_MUTE -> FamilyGuardRemoteControlService.performMuteToggle()
                    evt.label == CMD_KEY_DEL -> FamilyGuardRemoteControlService.performTextInput("\b")
                    evt.label == CMD_KEY_ENTER -> FamilyGuardRemoteControlService.performImeEnter()
                    evt.label == CMD_REFRESH_FRAME -> {
                        FamilyGuardRemoteControlService.requestMirrorRefresh()
                        true
                    }
                    evt.label == CMD_SWITCH_CAMERA -> {
                        MediaSessionForegroundService.switchCamera(context)
                        true
                    }
                    evt.label.startsWith(CMD_STREAM_MODE_PREFIX) -> {
                        val parts = evt.label.removePrefix(CMD_STREAM_MODE_PREFIX).split(":")
                        val mode = parts.getOrNull(0).orEmpty().ifBlank { "FAST_60" }
                        val fps = parts.getOrNull(1)?.toIntOrNull() ?: 60
                        FamilyGuardRemoteControlService.setStreamProfile(context, mode, fps)
                    }
                    evt.label.startsWith(TEXT_PREFIX) -> {
                        val payload = evt.label.removePrefix(TEXT_PREFIX)
                        FamilyGuardRemoteControlService.performTextInput(payload)
                    }
                    else -> true
                }
            }
            else -> false
        }
        if (handled && evt.actionType == "tap_pointer" && evt.label != CMD_TOUCH_MOVE && evt.label != CMD_TOUCH_UP) {
            HapticFeedbackHelper.pulseControlTap(context, durationMs = 10L)
        }
        return handled
    }
}
