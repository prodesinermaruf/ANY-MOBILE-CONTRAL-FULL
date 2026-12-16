package com.example.ui.screens

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.projection.MediaProjectionManager
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.automirrored.rounded.ScreenShare
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.automirrored.rounded.VolumeDown
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DragIndicator
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.KeyboardReturn
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Message
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.ui.draw.alpha
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.model.LiveSession
import com.example.data.model.LiveSessionFrame
import com.example.data.model.ManagedDevice
import com.example.data.model.ScreenControlEvent
import com.example.data.model.SessionQualityMode
import com.example.data.model.UiState
import com.example.service.AUDIO_FRAME_PREFIX
import com.example.service.LiveRemoteAudioPlayer
import com.example.service.MediaSessionForegroundService
import com.example.service.RemoteControlDispatcher
import com.example.service.ScreenShareForegroundService
import com.example.system.DirectLanStreamClient
import com.example.system.DirectLanStreamHost
import com.example.system.LiveTransportMode
import com.example.system.OptionalSupabaseRelay
import com.example.system.WebRtcAutoSessionEngine
import com.example.system.WebRtcLinkState
import com.example.system.WindowSnapshotRelay
import com.example.ui.components.NeonActionTile
import com.example.ui.components.NeonGlassCard
import com.example.ui.components.StatusPill
import com.example.ui.theme.LocalTelemetryColors
import com.example.ui.theme.NeonBlueEnd
import com.example.ui.theme.NeonBlueStart
import com.example.ui.theme.NeonCrimsonStart
import com.example.ui.theme.NeonEmeraldEnd
import com.example.ui.theme.NeonEmeraldStart
import com.example.ui.theme.NeonOrangeStart
import com.example.ui.theme.NeonPurpleEnd
import com.example.ui.theme.NeonPurpleStart
import com.example.ui.theme.NeonTealEnd
import com.example.ui.theme.NeonTealStart
import com.example.ui.theme.ShieldEmeraldDark
import kotlinx.coroutines.delay
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

private data class BitmapViewportRect(
    val offsetX: Float,
    val offsetY: Float,
    val width: Float,
    val height: Float
)

private fun computeBitmapViewportRect(
    viewport: IntSize,
    bitmap: Bitmap?,
    fillScreen: Boolean
): BitmapViewportRect {
    val vw = viewport.width.toFloat().coerceAtLeast(1f)
    val vh = viewport.height.toFloat().coerceAtLeast(1f)
    if (bitmap == null || bitmap.width <= 0 || bitmap.height <= 0) {
        return BitmapViewportRect(0f, 0f, vw, vh)
    }
    val bw = bitmap.width.toFloat()
    val bh = bitmap.height.toFloat()
    val scale = if (fillScreen) max(vw / bw, vh / bh) else min(vw / bw, vh / bh)
    val renderW = (bw * scale).coerceAtLeast(1f)
    val renderH = (bh * scale).coerceAtLeast(1f)
    return BitmapViewportRect(
        offsetX = (vw - renderW) / 2f,
        offsetY = (vh - renderH) / 2f,
        width = renderW,
        height = renderH
    )
}

@Composable
fun LiveSessionsScreen(
    currentUserId: String,
    devices: List<ManagedDevice>,
    sessionsState: UiState<List<LiveSession>>,
    activeControlSession: LiveSession?,
    activeSessionFrame: LiveSessionFrame?,
    activeSessionControls: List<ScreenControlEvent>,
    onSelectControlSession: (String?) -> Unit,
    onRequestSession: (ManagedDevice, String, SessionQualityMode) -> Unit,
    onApproveAndActivate: (LiveSession, SessionQualityMode) -> Unit,
    onChangeQuality: (String, SessionQualityMode) -> Unit,
    onSendTapPointer: (LiveSession, Float, Float, String) -> Unit,
    onSendControlAction: (LiveSession, String, String) -> Unit,
    onToggleDeviceScreenLock: (ManagedDevice, Boolean, String) -> Unit,
    onSaveSnapshot: (Bitmap, String) -> Unit = { _, _ -> },
    onRejectSession: (String) -> Unit,
    onStopSession: (String) -> Unit,
    onMessage: (String) -> Unit,
    onBack: () -> Unit = {}
) {
    val context = LocalContext.current
    val telemetry = LocalTelemetryColors.current

    val isMediaProjectionSharing by ScreenShareForegroundService.isSharing.collectAsStateWithLifecycle()
    val isSnapshotSharing by WindowSnapshotRelay.isSharing.collectAsStateWithLifecycle()
    val mpLatestBitmap by ScreenShareForegroundService.latestPreviewFrame.collectAsStateWithLifecycle()
    val mpSessionId by ScreenShareForegroundService.activeSessionId.collectAsStateWithLifecycle()
    val snapLatestBitmap by WindowSnapshotRelay.latestPreviewFrame.collectAsStateWithLifecycle()
    val snapSessionId by WindowSnapshotRelay.activeSessionId.collectAsStateWithLifecycle()

    val latestScreenBitmap = if (isSnapshotSharing) snapLatestBitmap else mpLatestBitmap
    val activeScreenSessionId = snapSessionId ?: mpSessionId

    val isMediaActive by MediaSessionForegroundService.isActive.collectAsStateWithLifecycle()
    val activeMediaType by MediaSessionForegroundService.activeSessionType.collectAsStateWithLifecycle()
    val webRtcTelemetry by WebRtcAutoSessionEngine.telemetry.collectAsStateWithLifecycle()

    var pendingScreenApproval by remember { mutableStateOf<Pair<LiveSession, SessionQualityMode>?>(null) }
    var pendingMediaApproval by remember { mutableStateOf<Pair<LiveSession, SessionQualityMode>?>(null) }
    var selectedDeviceIndex by remember { mutableIntStateOf(0) }
    var showHud by remember { mutableStateOf(true) }
    var fillScreen by remember { mutableStateOf(false) }
    var isViewOnly by remember { mutableStateOf(false) }
    var showKeyboardBar by remember { mutableStateOf(false) }
    var showPowerStrip by remember { mutableStateOf(false) }
    var remoteKeyInputText by remember { mutableStateOf("") }
    var showNoteDialog by remember { mutableStateOf(false) }
    var showSwitcherDialog by remember { mutableStateOf(false) }
    var guideNoteText by remember { mutableStateOf("") }
    var isTouchingRemote by remember { mutableStateOf(false) }
    var viewportSize by remember { mutableStateOf(IntSize.Zero) }

    // Stream mode ("FAST_60", "FAST_UI", "HD") and target FPS (60, 30, 15, 5)
    var streamMode by remember(activeControlSession?.id) { mutableStateOf("FAST_60") }
    var targetFps by remember(activeControlSession?.id) { mutableIntStateOf(60) }
    var dockOffsetY by remember { mutableFloatStateOf(0f) }

    // Ghost HUD auto-dims cleanly while touching the remote screen (exact Screenshot 3 behavior!)
    var lastHudInteractionMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var isHudIdle by remember { mutableStateOf(false) }
    val touchHud: () -> Unit = {
        lastHudInteractionMs = System.currentTimeMillis()
        isHudIdle = false
    }
    LaunchedEffect(lastHudInteractionMs, showKeyboardBar, showPowerStrip, showNoteDialog) {
        if (showKeyboardBar || showPowerStrip || showNoteDialog) {
            isHudIdle = false
        } else {
            delay(3200L)
            isHudIdle = true
        }
    }
    val hudAlpha by animateFloatAsState(
        targetValue = when {
            isTouchingRemote -> 0.25f
            isHudIdle -> 0.36f
            else -> 0.96f
        },
        animationSpec = tween(durationMillis = 160),
        label = "ghost_hud_alpha"
    )

    // Keep live display completely clean: no touch rings, balls, or swipe lines drawn on screen

    // Live Audio Player for remote Microphone sessions
    val audioPlayer = remember { LiveRemoteAudioPlayer() }
    var liveMicLevel by remember { mutableFloatStateOf(0.15f) }
    DisposableEffect(Unit) {
        onDispose { audioPlayer.release() }
    }
    LaunchedEffect(activeSessionFrame?.frameSeq, activeSessionFrame?.frameBase64) {
        val raw = activeSessionFrame?.frameBase64.orEmpty()
        if (raw.startsWith(AUDIO_FRAME_PREFIX)) {
            val lvl = audioPlayer.playChunkAndMeasureLevel(activeSessionFrame?.frameSeq ?: 0L, raw)
            if (lvl > 0f) liveMicLevel = lvl
        }
    }

    // Direct LAN TCP Binary Client (Wifi_link full speed + real RTT ping latency)
    val lanClient = remember(activeControlSession?.id) { DirectLanStreamClient() }
    val lanConnected by lanClient.isConnected.collectAsStateWithLifecycle()
    val lanBitmap by lanClient.latestBitmap.collectAsStateWithLifecycle()
    val lanFrameSeq by lanClient.frameSeq.collectAsStateWithLifecycle()
    val lanMeasuredFps by lanClient.measuredFps.collectAsStateWithLifecycle()
    val lanLatencyMs by lanClient.latencyMs.collectAsStateWithLifecycle()

    // Track real Cloud frame-arrival FPS & latency when over Internet relay
    var cloudMeasuredFps by remember(activeControlSession?.id) { mutableIntStateOf(0) }
    var cloudLatencyMs by remember(activeControlSession?.id) { mutableLongStateOf(0L) }
    var lastCloudFrameArrivedMs by remember(activeControlSession?.id) { mutableLongStateOf(0L) }
    LaunchedEffect(activeSessionFrame?.frameSeq) {
        val seq = activeSessionFrame?.frameSeq ?: return@LaunchedEffect
        if (seq > 0L) {
            val now = System.currentTimeMillis()
            val prev = lastCloudFrameArrivedMs
            lastCloudFrameArrivedMs = now
            if (prev > 0L) {
                val delta = (now - prev).coerceIn(16L, 2500L)
                cloudMeasuredFps = (1000L / delta).toInt().coerceIn(1, 60)
                cloudLatencyMs = (delta / 2L).coerceIn(25L, 999L)
            } else {
                cloudMeasuredFps = activeSessionFrame?.fps ?: 5
            }
        }
    }

    DisposableEffect(lanClient) {
        lanClient.setAudioChunkListener { seq, gzipBytes ->
            val lvl = audioPlayer.playRawGzipChunkAndMeasureLevel(seq, gzipBytes)
            if (lvl > 0f) liveMicLevel = lvl
        }
        onDispose {
            lanClient.setAudioChunkListener(null)
            lanClient.disconnect()
        }
    }

    LaunchedEffect(activeControlSession?.id, activeControlSession?.iceCandidates) {
        val sess = activeControlSession ?: return@LaunchedEffect
        val endpoints = DirectLanStreamHost.parseEndpointsFromCandidates(sess.iceCandidates)
        if (endpoints.isNotEmpty()) {
            lanClient.connect(sess.id, endpoints)
        }
    }

    // Optional TLS 1.3 Supabase Storage Frame Relay (cross-network fast frames when Secrets are set)
    var supabaseBitmap by remember(activeControlSession?.id) { mutableStateOf<Bitmap?>(null) }
    var supabaseSeq by remember(activeControlSession?.id) { mutableLongStateOf(0L) }
    LaunchedEffect(activeControlSession?.id, activeControlSession?.status, lanConnected) {
        val sess = activeControlSession ?: return@LaunchedEffect
        if (!OptionalSupabaseRelay.isConfigured() || lanConnected || sess.sessionType == "microphone") return@LaunchedEffect
        while (true) {
            val t0 = System.currentTimeMillis()
            val fetched = OptionalSupabaseRelay.fetchFrameBitmap(sess.id)
            if (fetched != null) {
                supabaseBitmap = fetched
                supabaseSeq += 1L
                cloudLatencyMs = (System.currentTimeMillis() - t0).coerceIn(12L, 999L)
            }
            delay(200L)
        }
    }

    // Decode live cloud-relayed JPEG frame strictly for the currently selected session
    val remoteFrameBitmap: Bitmap? = remember(
        activeControlSession?.id,
        activeSessionFrame?.sessionId,
        activeSessionFrame?.frameSeq,
        activeSessionFrame?.frameBase64
    ) {
        if (activeSessionFrame?.sessionId != activeControlSession?.id) return@remember null
        val raw = activeSessionFrame?.frameBase64.orEmpty()
        if (raw.isBlank() || raw.startsWith(AUDIO_FRAME_PREFIX)) null
        else try {
            val bytes = Base64.decode(raw, Base64.DEFAULT)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        } catch (_: Exception) {
            null
        }
    }

    val resolvedRemoteBitmap: Bitmap? = lanBitmap ?: supabaseBitmap ?: remoteFrameBitmap
    val activeTransportMode: LiveTransportMode = when {
        lanConnected && (lanBitmap != null || lanFrameSeq > 0L) -> LiveTransportMode.LAN_DIRECT
        supabaseBitmap != null -> LiveTransportMode.SUPABASE_TLS
        remoteFrameBitmap != null || activeSessionFrame != null -> LiveTransportMode.CLOUD_RELAY
        else -> LiveTransportMode.CONNECTING
    }

    // Track waiting seconds so we surface helpful Android 14/15 setup hints if stream stalls > 4s
    var waitingSeconds by remember(activeControlSession?.id) { mutableIntStateOf(0) }
    LaunchedEffect(activeControlSession?.id, resolvedRemoteBitmap != null, activeSessionFrame != null) {
        waitingSeconds = 0
        if (activeControlSession != null && resolvedRemoteBitmap == null && activeSessionFrame == null) {
            while (waitingSeconds < 30) {
                delay(1_000L)
                waitingSeconds += 1
            }
        }
    }

    fun dispatchTapOrSwipe(session: LiveSession, nx: Float, ny: Float, label: String) {
        if (!lanClient.sendDirectControl("tap_pointer", nx, ny, label)) {
            onSendTapPointer(session, nx, ny, label)
        }
    }

    fun dispatchControlCommand(session: LiveSession, actionType: String, label: String) {
        val canUseLan = actionType == "send_note" && RemoteControlDispatcher.isSilentSystemCommand(label)
        if (!canUseLan || !lanClient.sendDirectControl(actionType, 0.5f, 0.5f, label)) {
            onSendControlAction(session, actionType, label)
        }
    }

    val mediaProjectionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val pending = pendingScreenApproval
        pendingScreenApproval = null
        if (pending == null) return@rememberLauncherForActivityResult
        val (session, quality) = pending
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            ScreenShareForegroundService.start(
                context = context,
                sessionId = session.id,
                ownerUid = session.ownerUid,
                requesterUid = session.requesterUid,
                resultCode = result.resultCode,
                data = result.data!!,
                targetFps = quality.targetFps
            )
            onApproveAndActivate(session, quality)
        } else {
            onMessage("Screen capture consent cancelled.")
        }
    }

    val mediaPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val pending = pendingMediaApproval
        pendingMediaApproval = null
        if (pending == null) return@rememberLauncherForActivityResult
        val (session, quality) = pending
        val needsCam = session.sessionType == "camera" || session.sessionType == "camera_mic"
        val needsMic = session.sessionType == "microphone" || session.sessionType == "camera_mic"
        val camOk = !needsCam || (grants[Manifest.permission.CAMERA] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
        val micOk = !needsMic || (grants[Manifest.permission.RECORD_AUDIO] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)

        if (camOk && micOk) {
            MediaSessionForegroundService.start(
                context = context,
                sessionId = session.id,
                sessionType = session.sessionType,
                ownerUid = session.ownerUid,
                requesterUid = session.requesterUid
            )
            onApproveAndActivate(session, quality)
        } else {
            onMessage("Camera/Microphone permission denied.")
        }
    }

    val sessions = (sessionsState as? UiState.Success)?.data.orEmpty()
    val pendingApprovals = sessions.filter {
        it.status == "requested" && it.ownerUid == currentUserId && it.sessionType != "screen"
    }
    val activeSessions = sessions.filter { it.status == "active" || it.status == "requested" }

    val pulseTransition = rememberInfiniteTransition(label = "live_pulse")
    val pulseAlpha by pulseTransition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_alpha"
    )

    // ROOT FULL-SCREEN ZERO-SCROLL STAGE
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF030712))
    ) {
        if (activeControlSession != null) {
            val controlledDevice = devices.firstOrNull { it.deviceId == activeControlSession.deviceId }
            val isScreenMode = activeControlSession.sessionType == "screen"
            val displayBitmap = resolvedRemoteBitmap
                ?: if (activeScreenSessionId == activeControlSession.id) latestScreenBitmap else null

            // 1. EDGE-TO-EDGE INTERACTIVE FULL-SCREEN VIEWPORT (CLEAN ZERO-OVERLAY LIVE TOUCH & DYNAMIC DRAG)
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .onSizeChanged { viewportSize = it }
                    .pointerInput(
                        activeControlSession.id,
                        isScreenMode,
                        isViewOnly,
                        fillScreen,
                        lanConnected,
                        displayBitmap?.width,
                        displayBitmap?.height
                    ) {
                        if (isScreenMode && !isViewOnly) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = true)
                                val startPos = down.position
                                var currentPos = startPos
                                var lastSentPos = startPos
                                val startTime = System.currentTimeMillis()
                                var lastMoveSentMs = startTime
                                val tapSlopPx = 12.dp.toPx()
                                val moveStepPx = 3.dp.toPx()

                                // Auto-dim floating dock while touching — NO visual ball or line on screen
                                isTouchingRemote = true
                                if (showPowerStrip) showPowerStrip = false

                                val effectiveViewport = if (size.width > 0 && size.height > 0) size else viewportSize
                                val rect = computeBitmapViewportRect(effectiveViewport, displayBitmap, fillScreen)
                                val startNx = ((startPos.x - rect.offsetX) / rect.width).coerceIn(0.005f, 0.995f)
                                val startNy = ((startPos.y - rect.offsetY) / rect.height).coerceIn(0.005f, 0.995f)
                                val dynamicPath = mutableListOf(startNx to startNy)

                                // Stream real-time TOUCH_DOWN immediately when connected over Direct LAN
                                val liveStreamed = lanConnected && lanClient.sendDirectControl(
                                    "tap_pointer",
                                    startNx,
                                    startNy,
                                    RemoteControlDispatcher.CMD_TOUCH_DOWN
                                )

                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                    currentPos = change.position
                                    if (!change.pressed) break

                                    val now = System.currentTimeMillis()
                                    val stepDist = hypot(currentPos.x - lastSentPos.x, currentPos.y - lastSentPos.y)
                                    if (stepDist >= moveStepPx && now - lastMoveSentMs >= 20L) {
                                        val curNx = ((currentPos.x - rect.offsetX) / rect.width).coerceIn(0.005f, 0.995f)
                                        val curNy = ((currentPos.y - rect.offsetY) / rect.height).coerceIn(0.005f, 0.995f)
                                        dynamicPath.add(curNx to curNy)
                                        if (liveStreamed) {
                                            lanClient.sendDirectControl(
                                                "tap_pointer",
                                                curNx,
                                                curNy,
                                                RemoteControlDispatcher.CMD_TOUCH_MOVE
                                            )
                                        }
                                        lastSentPos = currentPos
                                        lastMoveSentMs = now
                                    }
                                }

                                isTouchingRemote = false

                                val endNx = ((currentPos.x - rect.offsetX) / rect.width).coerceIn(0.005f, 0.995f)
                                val endNy = ((currentPos.y - rect.offsetY) / rect.height).coerceIn(0.005f, 0.995f)
                                val lastPt = dynamicPath.lastOrNull()
                                if (lastPt == null ||
                                    hypot((endNx - lastPt.first).toDouble(), (endNy - lastPt.second).toDouble()) > 0.003
                                ) {
                                    dynamicPath.add(endNx to endNy)
                                }
                                val distPx = hypot(currentPos.x - startPos.x, currentPos.y - startPos.y)
                                val heldMs = System.currentTimeMillis() - startTime

                                if (liveStreamed) {
                                    lanClient.sendDirectControl(
                                        "tap_pointer",
                                        endNx,
                                        endNy,
                                        RemoteControlDispatcher.CMD_TOUCH_UP
                                    )
                                } else if (distPx < tapSlopPx) {
                                    val tapLabel = if (heldMs >= 420L) RemoteControlDispatcher.CMD_LONG_PRESS else "Touch"
                                    dispatchTapOrSwipe(activeControlSession, startNx, startNy, tapLabel)
                                } else {
                                    val durationMs = heldMs.coerceIn(60L, 1200L)
                                    val label = if (dynamicPath.size >= 3) {
                                        RemoteControlDispatcher.formatPolySwipeLabel(dynamicPath, durationMs)
                                    } else {
                                        RemoteControlDispatcher.formatSwipeLabel(endNx, endNy, durationMs)
                                    }
                                    dispatchTapOrSwipe(activeControlSession, startNx, startNy, label)
                                }
                            }
                        }
                    }
                    .testTag("live_screen_control_canvas"),
                contentAlignment = Alignment.Center
            ) {
                if (isScreenMode) {
                    if (displayBitmap != null) {
                        Image(
                            bitmap = displayBitmap.asImageBitmap(),
                            contentDescription = "Live full-screen remote view",
                            contentScale = if (fillScreen) ContentScale.Crop else ContentScale.Fit,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        // Sleek Full-Screen Connecting Radar (Zero Scroll)
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 32.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(96.dp)
                                    .clip(CircleShape)
                                    .background(
                                        Brush.radialGradient(
                                            listOf(NeonBlueStart.copy(alpha = 0.45f * pulseAlpha), Color.Transparent)
                                        )
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Surface(
                                    color = Color(0xFF0F172A),
                                    shape = CircleShape,
                                    border = BorderStroke(1.5.dp, NeonBlueStart.copy(alpha = 0.8f)),
                                    modifier = Modifier.size(64.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Rounded.ScreenShare,
                                            contentDescription = null,
                                            tint = Color(0xFF38BDF8),
                                            modifier = Modifier.size(30.dp)
                                        )
                                    }
                                }
                            }
                            Text(
                                text = activeControlSession.deviceName,
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                                textAlign = TextAlign.Center
                            )
                            StatusPill(
                                label = if (activeControlSession.status == "requested") {
                                    "CONNECTING LIVE DISPLAY…"
                                } else {
                                    "RECEIVING LIVE DISPLAY…"
                                },
                                dotColor = if (activeControlSession.status == "active") ShieldEmeraldDark else NeonOrangeStart
                            )
                            Text(
                                text = "Touch or drag anywhere for instant live remote control.",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFF94A3B8),
                                textAlign = TextAlign.Center
                            )
                            OutlinedButton(
                                onClick = {
                                    if (controlledDevice != null) {
                                        onRequestSession(controlledDevice, "screen", SessionQualityMode.LOW_5FPS)
                                    } else {
                                        onSendControlAction(activeControlSession, "sync_now", "Sync live frames")
                                        onChangeQuality(activeControlSession.id, SessionQualityMode.LOW_5FPS)
                                    }
                                },
                                border = BorderStroke(1.dp, NeonBlueStart.copy(alpha = 0.65f))
                            ) {
                                Icon(Icons.Rounded.Sync, contentDescription = null, modifier = Modifier.size(16.dp), tint = Color(0xFF38BDF8))
                                Spacer(Modifier.width(6.dp))
                                Text("Reconnect Live Stream", color = Color.White)
                            }
                            if (waitingSeconds >= 4) {
                                Surface(
                                    color = Color(0xCC1E293B),
                                    shape = RoundedCornerShape(14.dp),
                                    border = BorderStroke(1.dp, NeonOrangeStart.copy(alpha = 0.55f))
                                ) {
                                    Text(
                                        text = "On the Child phone, make sure Accessibility → FamilyGuard Remote Control is ON (Android 14/15: App Info → ⋮ → Allow restricted settings) and keep both phones online.",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color(0xFFFED7AA),
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                                    )
                                }
                            }
                        }
                    }

                    // Intentionally NO touch circles, balls, or swipe lines drawn on live screen!
                } else {
                    // FULL-SCREEN LIVE REMOTE CAMERA / MICROPHONE STAGE
                    val isCameraSession = activeControlSession.sessionType == "camera" || activeControlSession.sessionType == "camera_mic"
                    if (isCameraSession && resolvedRemoteBitmap != null) {
                        Image(
                            bitmap = resolvedRemoteBitmap.asImageBitmap(),
                            contentDescription = "Live remote camera feed",
                            contentScale = if (fillScreen) ContentScale.Crop else ContentScale.Fit,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        val isAudioReceiving = activeSessionFrame?.frameBase64?.startsWith(AUDIO_FRAME_PREFIX) == true ||
                            (lanConnected && activeControlSession.sessionType == "microphone")
                        val meterScale = if (isAudioReceiving) (0.75f + liveMicLevel * 0.65f) else pulseAlpha
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 32.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size((115 * meterScale).dp.coerceIn(92.dp, 156.dp))
                                    .clip(CircleShape)
                                    .background(
                                        Brush.radialGradient(
                                            listOf(
                                                (if (activeControlSession.sessionType == "microphone") NeonTealStart else NeonEmeraldStart)
                                                    .copy(alpha = 0.55f),
                                                Color.Transparent
                                            )
                                        )
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Surface(
                                    color = Color(0xFF0F172A),
                                    shape = CircleShape,
                                    border = BorderStroke(2.dp, ShieldEmeraldDark),
                                    modifier = Modifier.size(76.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = if (activeControlSession.sessionType == "microphone") Icons.Rounded.Mic else Icons.Rounded.Videocam,
                                            contentDescription = null,
                                            tint = ShieldEmeraldDark,
                                            modifier = Modifier.size(36.dp)
                                        )
                                    }
                                }
                            }
                            Text(
                                text = "${activeControlSession.sessionType.replace("_", " & ").replaceFirstChar { it.uppercase() }} Live",
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                            Text(
                                text = activeControlSession.deviceName,
                                style = MaterialTheme.typography.titleMedium,
                                color = Color(0xFF94A3B8)
                            )
                            StatusPill(
                                label = when {
                                    isAudioReceiving -> "LISTENING LIVE AUDIO • ${if (lanConnected) "LAN DIRECT" else "CHUNK #${activeSessionFrame?.frameSeq ?: 0}"}"
                                    activeControlSession.status == "active" -> "RECEIVING LIVE STREAM…"
                                    else -> "CONNECTING TO DEVICE…"
                                },
                                dotColor = if (isAudioReceiving || activeControlSession.status == "active") ShieldEmeraldDark else NeonOrangeStart
                            )
                            if (waitingSeconds >= 4 && !isAudioReceiving) {
                                Surface(
                                    color = Color(0xCC1E293B),
                                    shape = RoundedCornerShape(14.dp),
                                    border = BorderStroke(1.dp, NeonOrangeStart.copy(alpha = 0.55f))
                                ) {
                                    Text(
                                        text = "Make sure Camera & Microphone permissions are allowed on the Child phone. On Android 14/15, open FamilyGuard briefly on the Child phone if the OS restricted background camera startup.",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color(0xFFFED7AA),
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 2. COMPACT TOP-LEFT STATUS PILL (Exact Screenshot 2 & 3 Design: 🔒 Device • 25ms • 60fps)
            val displayLatencyMs = when {
                lanConnected && lanLatencyMs > 0L -> lanLatencyMs
                cloudLatencyMs > 0L -> cloudLatencyMs
                else -> 0L
            }
            val displayFps = when {
                lanConnected -> lanMeasuredFps
                activeSessionFrame != null -> cloudMeasuredFps.takeIf { it > 0 } ?: activeSessionFrame.fps
                else -> 0
            }
            val compactDeviceTitle = (controlledDevice?.model?.ifBlank { null }
                ?: activeControlSession.deviceName.ifBlank { "Remote Device" }).take(20)

            AnimatedVisibility(
                visible = showHud,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .statusBarsPadding()
                    .padding(start = 10.dp, top = 8.dp)
                    .alpha(hudAlpha)
            ) {
                Surface(
                    color = Color(0xD90E131F),
                    shape = RoundedCornerShape(999.dp),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
                    modifier = Modifier
                        .clickable {
                            touchHud()
                            showSwitcherDialog = true
                        }
                        .testTag("live_status_telemetry_pill")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Lock,
                            contentDescription = "Encrypted link",
                            tint = if (activeTransportMode == LiveTransportMode.LAN_DIRECT) Color(0xFF34D399) else Color(0xFF38BDF8),
                            modifier = Modifier.size(13.dp)
                        )
                        val latLabel = if (displayLatencyMs > 0L) "${displayLatencyMs}ms" else "--ms"
                        Text(
                            text = "$compactDeviceTitle  •  $latLabel  •  ${displayFps}fps",
                            color = Color(0xFFF1F5F9),
                            fontSize = 12.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // Minimal translucent corner toggle button when HUD is hidden (Exact Screenshot 1 Design!)
            AnimatedVisibility(
                visible = !showHud,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .navigationBarsPadding()
                    .padding(end = 18.dp, bottom = 58.dp)
            ) {
                Box(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(CircleShape)
                        .clickable {
                            showHud = true
                            touchHud()
                        }
                        .testTag("live_show_hud_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Surface(
                        color = Color(0x3D111623),
                        shape = CircleShape,
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.24f)),
                        modifier = Modifier.size(44.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Tune,
                                contentDescription = "Show display controls",
                                tint = Color.White.copy(alpha = 0.72f),
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }

            // 3. FLOATING VERTICALLY-DRAGGABLE 2-ROW DARK GLASS CONTROL DOCK + POWER STRIP (Exact Screenshots 2 & 3!)
            AnimatedVisibility(
                visible = showHud,
                enter = fadeIn() + slideInVertically { it / 2 },
                exit = fadeOut() + slideOutVertically { it / 2 },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 10.dp, vertical = 14.dp)
                    .offset { IntOffset(0, dockOffsetY.roundToInt()) }
                    .alpha(hudAlpha)
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // Expandable Remote Keyboard Bar
                    AnimatedVisibility(visible = showKeyboardBar && isScreenMode) {
                        Surface(
                            color = Color(0xEB111623),
                            shape = RoundedCornerShape(22.dp),
                            border = BorderStroke(1.dp, Color(0x6638BDF8)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                OutlinedTextField(
                                    value = remoteKeyInputText,
                                    onValueChange = {
                                        touchHud()
                                        remoteKeyInputText = it
                                    },
                                    placeholder = { Text("Type text on remote phone…", color = Color(0xFF94A3B8)) },
                                    singleLine = true,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("remote_keyboard_input")
                                )
                                IconButton(
                                    onClick = {
                                        touchHud()
                                        dispatchControlCommand(activeControlSession, "send_note", RemoteControlDispatcher.CMD_KEY_DEL)
                                    },
                                    modifier = Modifier.testTag("remote_keyboard_backspace")
                                ) {
                                    Icon(Icons.AutoMirrored.Rounded.Backspace, contentDescription = "Backspace", tint = Color(0xFFFCA5A5))
                                }
                                IconButton(
                                    onClick = {
                                        touchHud()
                                        dispatchControlCommand(activeControlSession, "send_note", RemoteControlDispatcher.CMD_KEY_ENTER)
                                    },
                                    modifier = Modifier.testTag("remote_keyboard_enter")
                                ) {
                                    Icon(Icons.Rounded.KeyboardReturn, contentDescription = "Enter", tint = Color(0xFF34D399))
                                }
                                IconButton(
                                    onClick = {
                                        touchHud()
                                        val txt = remoteKeyInputText
                                        if (txt.isNotEmpty()) {
                                            dispatchControlCommand(
                                                activeControlSession,
                                                "send_note",
                                                RemoteControlDispatcher.formatTextLabel(txt)
                                            )
                                            remoteKeyInputText = ""
                                        }
                                    },
                                    modifier = Modifier.testTag("remote_keyboard_send")
                                ) {
                                    Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = "Send text", tint = Color(0xFF38BDF8))
                                }
                            }
                        }
                    }

                    // Expandable Power Sub-Pill Bar: [☀ Wake] [🔒 Lock] [⏻ Power] (Exact Screenshot 2!)
                    AnimatedVisibility(visible = showPowerStrip) {
                        Surface(
                            color = Color(0xEB111623),
                            shape = RoundedCornerShape(22.dp),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.12f)),
                            modifier = Modifier.fillMaxWidth(0.86f)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 8.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                PowerActionPill(
                                    icon = Icons.Rounded.WbSunny,
                                    label = "Wake",
                                    iconTint = Color(0xFFFBBF24),
                                    testTag = "live_power_strip_wake",
                                    modifier = Modifier.weight(1f),
                                    onClick = {
                                        touchHud()
                                        dispatchControlCommand(activeControlSession, "send_note", RemoteControlDispatcher.CMD_WAKE_SCREEN)
                                    }
                                )
                                PowerActionPill(
                                    icon = Icons.Rounded.Lock,
                                    label = "Lock",
                                    iconTint = Color(0xFF38BDF8),
                                    testTag = "live_lock_device_button",
                                    modifier = Modifier.weight(1f),
                                    onClick = {
                                        touchHud()
                                        dispatchControlCommand(activeControlSession, "send_note", RemoteControlDispatcher.CMD_LOCK_SCREEN)
                                    }
                                )
                                PowerActionPill(
                                    icon = Icons.Rounded.PowerSettingsNew,
                                    label = "Power",
                                    iconTint = Color(0xFFF87171),
                                    testTag = "live_power_dialog_button",
                                    modifier = Modifier.weight(1f),
                                    onClick = {
                                        touchHud()
                                        dispatchControlCommand(activeControlSession, "send_note", RemoteControlDispatcher.CMD_POWER_DIALOG)
                                    }
                                )
                            }
                        }
                    }

                    // Main 2-Row Translucent Dark Glass Floating Dock (Exact Screenshots 2 & 3!)
                    Surface(
                        color = Color(0xEB111623),
                        shape = RoundedCornerShape(24.dp),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.12f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            // ROW 1: Drag Grip, Back, Home, Recents, Live Touch (cyan active), Keyboard, Info, Hide HUD, Close
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                // Vertical Drag Handle (slide dock anywhere on screen!)
                                Box(
                                    modifier = Modifier
                                        .size(width = 24.dp, height = 38.dp)
                                        .pointerInput(Unit) {
                                            detectVerticalDragGestures { change, dragAmount ->
                                                change.consume()
                                                touchHud()
                                                val maxUp = -(viewportSize.height * 0.62f).coerceAtLeast(240f)
                                                dockOffsetY = (dockOffsetY + dragAmount).coerceIn(maxUp, 12f)
                                            }
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.DragIndicator,
                                        contentDescription = "Drag control dock",
                                        tint = Color(0xFF64748B),
                                        modifier = Modifier.size(18.dp)
                                    )
                                }

                                if (isScreenMode) {
                                    HudCircleIconButton(
                                        icon = Icons.AutoMirrored.Rounded.ArrowBack,
                                        contentDescription = "Remote Back",
                                        testTag = "live_remote_back_button",
                                        onClick = {
                                            touchHud()
                                            dispatchControlCommand(activeControlSession, "send_note", RemoteControlDispatcher.CMD_BACK)
                                        }
                                    )
                                    HudCircleIconButton(
                                        icon = Icons.Rounded.Home,
                                        contentDescription = "Remote Home",
                                        testTag = "live_remote_home_button",
                                        onClick = {
                                            touchHud()
                                            dispatchControlCommand(activeControlSession, "send_note", RemoteControlDispatcher.CMD_HOME)
                                        }
                                    )
                                    HudCircleIconButton(
                                        icon = Icons.Rounded.ViewAgenda,
                                        contentDescription = "Remote Recents",
                                        testTag = "live_remote_recents_button",
                                        onClick = {
                                            touchHud()
                                            dispatchControlCommand(activeControlSession, "send_note", RemoteControlDispatcher.CMD_RECENTS)
                                        }
                                    )
                                    HudCircleIconButton(
                                        icon = Icons.Rounded.TouchApp,
                                        contentDescription = if (isViewOnly) "Enable live touch" else "Live touch active",
                                        active = !isViewOnly,
                                        iconTint = if (!isViewOnly) Color.White else Color(0xFF94A3B8),
                                        testTag = "live_toggle_view_only_button",
                                        onClick = {
                                            touchHud()
                                            isViewOnly = !isViewOnly
                                        }
                                    )
                                    HudCircleIconButton(
                                        icon = Icons.Rounded.Keyboard,
                                        contentDescription = "Remote keyboard",
                                        active = showKeyboardBar,
                                        testTag = "live_toggle_keyboard_button",
                                        onClick = {
                                            touchHud()
                                            showKeyboardBar = !showKeyboardBar
                                            if (showKeyboardBar) showPowerStrip = false
                                        }
                                    )
                                } else {
                                    HudCircleIconButton(
                                        icon = Icons.AutoMirrored.Rounded.ArrowBack,
                                        contentDescription = "Back",
                                        testTag = "live_fullscreen_back_button",
                                        onClick = {
                                            touchHud()
                                            onBack()
                                        }
                                    )
                                    if (activeControlSession.sessionType == "camera" || activeControlSession.sessionType == "camera_mic") {
                                        HudCircleIconButton(
                                            icon = Icons.Rounded.Cameraswitch,
                                            contentDescription = "Flip camera",
                                            active = true,
                                            testTag = "live_flip_camera_button",
                                            onClick = {
                                                touchHud()
                                                dispatchControlCommand(activeControlSession, "send_note", RemoteControlDispatcher.CMD_SWITCH_CAMERA)
                                            }
                                        )
                                    }
                                    HudCircleIconButton(
                                        icon = if (fillScreen) Icons.Rounded.AspectRatio else Icons.Rounded.Fullscreen,
                                        contentDescription = if (fillScreen) "Fit screen" else "Fill screen",
                                        active = fillScreen,
                                        testTag = "live_toggle_scale_button",
                                        onClick = {
                                            touchHud()
                                            fillScreen = !fillScreen
                                        }
                                    )
                                }

                                HudCircleIconButton(
                                    icon = Icons.Rounded.Info,
                                    contentDescription = "Device info & switcher",
                                    testTag = "live_device_info_button",
                                    onClick = {
                                        touchHud()
                                        showSwitcherDialog = true
                                    }
                                )
                                HudCircleIconButton(
                                    icon = Icons.Rounded.VisibilityOff,
                                    contentDescription = "Hide controls",
                                    testTag = "live_hide_hud_button",
                                    onClick = {
                                        showKeyboardBar = false
                                        showPowerStrip = false
                                        showHud = false
                                    }
                                )
                                HudCircleIconButton(
                                    icon = Icons.Rounded.Close,
                                    contentDescription = "End live session",
                                    iconTint = Color(0xFFF87171),
                                    containerColor = Color(0x2EF87171),
                                    borderColor = Color(0x55F87171),
                                    testTag = "stop_live_control_button",
                                    onClick = {
                                        onStopSession(activeControlSession.id)
                                        onBack()
                                    }
                                )
                            }

                            // ROW 2: Vol-, Mute, Vol+, Audio/Mic, Snapshot (Red Dot), Wake, Power Strip, Refresh, Mode Pill, FPS Pill
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                HudCircleIconButton(
                                    icon = Icons.AutoMirrored.Rounded.VolumeDown,
                                    contentDescription = "Volume down",
                                    sizeDp = 36,
                                    testTag = "live_vol_down_button",
                                    onClick = {
                                        touchHud()
                                        dispatchControlCommand(activeControlSession, "send_note", RemoteControlDispatcher.CMD_VOL_DOWN)
                                    }
                                )
                                HudCircleIconButton(
                                    icon = Icons.AutoMirrored.Rounded.VolumeOff,
                                    contentDescription = "Toggle mute",
                                    sizeDp = 36,
                                    testTag = "live_vol_mute_button",
                                    onClick = {
                                        touchHud()
                                        dispatchControlCommand(activeControlSession, "send_note", RemoteControlDispatcher.CMD_MUTE)
                                    }
                                )
                                HudCircleIconButton(
                                    icon = Icons.AutoMirrored.Rounded.VolumeUp,
                                    contentDescription = "Volume up",
                                    sizeDp = 36,
                                    testTag = "live_vol_up_button",
                                    onClick = {
                                        touchHud()
                                        dispatchControlCommand(activeControlSession, "send_note", RemoteControlDispatcher.CMD_VOL_UP)
                                    }
                                )
                                HudCircleIconButton(
                                    icon = Icons.Rounded.GraphicEq,
                                    contentDescription = "Live audio stream",
                                    sizeDp = 36,
                                    active = activeControlSession.sessionType == "microphone" || activeControlSession.sessionType == "camera_mic",
                                    testTag = "live_audio_toggle_button",
                                    onClick = {
                                        touchHud()
                                        if (controlledDevice != null) {
                                            val nextType = if (activeControlSession.sessionType == "microphone") "screen" else "microphone"
                                            onRequestSession(controlledDevice, nextType, SessionQualityMode.LOW_5FPS)
                                        } else {
                                            showNoteDialog = true
                                        }
                                    }
                                )
                                HudCircleIconButton(
                                    icon = Icons.Rounded.FiberManualRecord,
                                    contentDescription = "Save live snapshot",
                                    sizeDp = 36,
                                    iconTint = Color(0xFFEF4444),
                                    testTag = "live_save_snapshot_button",
                                    onClick = {
                                        touchHud()
                                        val bmpToSave = displayBitmap ?: resolvedRemoteBitmap
                                        if (bmpToSave != null) {
                                            onSaveSnapshot(bmpToSave, activeControlSession.deviceName)
                                        } else {
                                            onMessage("No live frame available yet to save.")
                                        }
                                    }
                                )
                                HudCircleIconButton(
                                    icon = Icons.Rounded.WbSunny,
                                    contentDescription = "Wake screen",
                                    sizeDp = 36,
                                    iconTint = Color(0xFFFBBF24),
                                    testTag = "live_wake_screen_button",
                                    onClick = {
                                        touchHud()
                                        dispatchControlCommand(activeControlSession, "send_note", RemoteControlDispatcher.CMD_WAKE_SCREEN)
                                    }
                                )
                                HudCircleIconButton(
                                    icon = Icons.Rounded.PowerSettingsNew,
                                    contentDescription = "Power menu",
                                    sizeDp = 36,
                                    active = showPowerStrip,
                                    iconTint = Color(0xFFF87171),
                                    testTag = "live_toggle_tools_button",
                                    onClick = {
                                        touchHud()
                                        showPowerStrip = !showPowerStrip
                                        if (showPowerStrip) showKeyboardBar = false
                                    }
                                )
                                HudCircleIconButton(
                                    icon = Icons.Rounded.Refresh,
                                    contentDescription = "Refresh live frame",
                                    sizeDp = 36,
                                    testTag = "live_refresh_frame_button",
                                    onClick = {
                                        touchHud()
                                        dispatchControlCommand(activeControlSession, "send_note", RemoteControlDispatcher.CMD_REFRESH_FRAME)
                                    }
                                )

                                // Stream Quality Mode Pill: Honest LAN vs Internet label
                                val modeLabel = when (streamMode) {
                                    "FAST_UI" -> if (lanConnected) "Fast UI" else "Net UI"
                                    "HD" -> "HD"
                                    else -> if (lanConnected) "LAN 60" else "Net Fast"
                                }
                                Box(
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .clip(RoundedCornerShape(999.dp))
                                        .clickable {
                                            touchHud()
                                            streamMode = when (streamMode) {
                                                "FAST_60" -> "FAST_UI"
                                                "FAST_UI" -> "HD"
                                                else -> "FAST_60"
                                            }
                                            dispatchControlCommand(
                                                activeControlSession,
                                                "send_note",
                                                RemoteControlDispatcher.formatStreamModeCommand(streamMode, targetFps)
                                            )
                                        }
                                        .testTag("live_stream_mode_pill"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Surface(
                                        color = Color(0x2938BDF8),
                                        shape = RoundedCornerShape(999.dp),
                                        border = BorderStroke(1.2.dp, Color(0xFF38BDF8)),
                                        modifier = Modifier.height(34.dp)
                                    ) {
                                        Box(
                                            contentAlignment = Alignment.Center,
                                            modifier = Modifier.padding(horizontal = 12.dp)
                                        ) {
                                            Text(
                                                text = modeLabel,
                                                color = Color(0xFF7DD3FC),
                                                fontSize = 12.sp,
                                                fontFamily = FontFamily.Monospace,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1
                                            )
                                        }
                                    }
                                }

                                // Honest Adaptive FPS Cap Pill: LAN (60/30/15/5) vs Internet Relay (10/8/5/3)
                                val effectiveDisplayFps = if (lanConnected) {
                                    targetFps
                                } else {
                                    when {
                                        targetFps >= 45 -> 10
                                        targetFps >= 20 -> 8
                                        targetFps >= 10 -> 5
                                        else -> 3
                                    }
                                }
                                val fpsPillLabel = if (lanConnected) {
                                    "LAN ${effectiveDisplayFps} FPS"
                                } else {
                                    "Net ${effectiveDisplayFps} FPS"
                                }
                                Box(
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .clip(RoundedCornerShape(999.dp))
                                        .clickable {
                                            touchHud()
                                            targetFps = if (lanConnected) {
                                                when (targetFps) {
                                                    60 -> 30
                                                    30 -> 15
                                                    15 -> 5
                                                    else -> 60
                                                }
                                            } else {
                                                when {
                                                    targetFps >= 45 -> 24
                                                    targetFps >= 20 -> 12
                                                    targetFps >= 10 -> 5
                                                    else -> 60
                                                }
                                            }
                                            dispatchControlCommand(
                                                activeControlSession,
                                                "send_note",
                                                RemoteControlDispatcher.formatStreamModeCommand(streamMode, targetFps)
                                            )
                                        }
                                        .testTag("live_fps_pill"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Surface(
                                        color = Color(0x2938BDF8),
                                        shape = RoundedCornerShape(999.dp),
                                        border = BorderStroke(1.2.dp, Color(0xFF38BDF8)),
                                        modifier = Modifier.height(34.dp)
                                    ) {
                                        Box(
                                            contentAlignment = Alignment.Center,
                                            modifier = Modifier.padding(horizontal = 11.dp)
                                        ) {
                                            Text(
                                                text = fpsPillLabel,
                                                color = Color(0xFF7DD3FC),
                                                fontSize = 12.sp,
                                                fontFamily = FontFamily.Monospace,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } else {
            // ZERO-SCROLL FULL-SCREEN LAUNCH COCKPIT (When no session is currently open)
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                // Top Bar
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Surface(
                            color = Color(0xFF131D38),
                            shape = CircleShape,
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f))
                        ) {
                            IconButton(onClick = onBack) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                    contentDescription = "Back",
                                    tint = Color.White
                                )
                            }
                        }
                        Column {
                            Text(
                                text = "Live 5 FPS Studio",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                            Text(
                                text = "Full-screen touch control & auto-reconnect",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(0xFF94A3B8)
                            )
                        }
                    }
                    StatusPill(
                        label = webRtcTelemetry.state.label,
                        dotColor = when (webRtcTelemetry.state) {
                            WebRtcLinkState.CONNECTED_5FPS -> ShieldEmeraldDark
                            WebRtcLinkState.RECONNECTING -> NeonOrangeStart
                            else -> NeonBlueStart
                        }
                    )
                }

                // Center Device & Launch Stage (Zero Scroll)
                val targetDevice = devices.getOrNull(selectedDeviceIndex.coerceIn(0, (devices.size - 1).coerceAtLeast(0)))
                NeonGlassCard(
                    borderColor = NeonBlueStart.copy(alpha = 0.55f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (targetDevice != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = targetDevice.deviceName.ifBlank { targetDevice.model },
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${targetDevice.androidVersion} • Battery ${targetDevice.batteryPercent}% • ${targetDevice.networkType}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color(0xFF94A3B8)
                                )
                            }
                            StatusPill(
                                label = if (targetDevice.online) "Online" else "Standby",
                                dotColor = if (targetDevice.online) ShieldEmeraldDark else NeonOrangeStart
                            )
                        }

                        if (devices.size > 1) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                devices.take(3).forEachIndexed { idx, dev ->
                                    FilterChip(
                                        selected = selectedDeviceIndex == idx,
                                        onClick = { selectedDeviceIndex = idx },
                                        label = {
                                            Text(
                                                dev.deviceName.take(12),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }

                        NeonActionTile(
                            title = "Open Full-Screen Live Control (5 FPS)",
                            icon = Icons.Rounded.TouchApp,
                            startColor = NeonBlueStart,
                            endColor = NeonPurpleEnd,
                            onClick = {
                                onRequestSession(targetDevice, "screen", SessionQualityMode.LOW_5FPS)
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("start_screen_control_button")
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            NeonActionTile(
                                title = "Camera Live",
                                icon = Icons.Rounded.CameraAlt,
                                startColor = NeonEmeraldStart,
                                endColor = NeonEmeraldEnd,
                                onClick = {
                                    onRequestSession(targetDevice, "camera", SessionQualityMode.LOW_5FPS)
                                },
                                modifier = Modifier.weight(1f)
                            )
                            NeonActionTile(
                                title = "Mic Live",
                                icon = Icons.Rounded.Mic,
                                startColor = NeonTealStart,
                                endColor = NeonTealEnd,
                                onClick = {
                                    onRequestSession(targetDevice, "microphone", SessionQualityMode.LOW_5FPS)
                                },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    } else {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ScreenShare,
                                contentDescription = null,
                                tint = NeonBlueStart,
                                modifier = Modifier.size(44.dp)
                            )
                            Text(
                                text = "No Connected Devices Yet",
                                style = MaterialTheme.typography.titleMedium,
                                color = Color.White
                            )
                            Text(
                                text = "Open any user card in Devices to launch full-screen 5 FPS control.",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFF94A3B8),
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }

                // Bottom Status Footer
                Surface(
                    color = Color(0xFF0E162B),
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.1f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "STUN WebRTC • Auto-Reconnect • 5 FPS",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color(0xFFCBD5E1)
                        )
                        Text(
                            text = "${activeSessions.size} Active",
                            style = MaterialTheme.typography.labelMedium,
                            color = ShieldEmeraldDark,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }

        // PENDING CAMERA / MIC APPROVAL MODAL OVERLAY (If child needs to grant camera/mic permission)
        if (pendingApprovals.isNotEmpty()) {
            val approvalSession = pendingApprovals.first()
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xAA000000))
                    .padding(20.dp),
                contentAlignment = Alignment.Center
            ) {
                NeonGlassCard(borderColor = NeonOrangeStart.copy(alpha = 0.8f)) {
                    Text(
                        text = "${approvalSession.sessionType.replace("_", " & ").replaceFirstChar { it.uppercase() }} Request",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                    Text(
                        text = "${approvalSession.requesterName} requested live ${approvalSession.sessionType.replace("_", " & ")} on ${approvalSession.deviceName}.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color(0xFFCBD5E1)
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = {
                                if (approvalSession.sessionType == "screen") {
                                    // Zero-popup 5 FPS activation (no MediaProjection system consent dialog)
                                    onApproveAndActivate(approvalSession, SessionQualityMode.LOW_5FPS)
                                } else {
                                    pendingMediaApproval = approvalSession to SessionQualityMode.LOW_5FPS
                                    val perms = mutableListOf<String>()
                                    if (approvalSession.sessionType == "camera" || approvalSession.sessionType == "camera_mic") {
                                        perms += Manifest.permission.CAMERA
                                    }
                                    if (approvalSession.sessionType == "microphone" || approvalSession.sessionType == "camera_mic") {
                                        perms += Manifest.permission.RECORD_AUDIO
                                    }
                                    mediaPermLauncher.launch(perms.toTypedArray())
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("approve_session_button_${approvalSession.id}")
                        ) {
                            Icon(Icons.Rounded.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Approve")
                        }
                        OutlinedButton(
                            onClick = { onRejectSession(approvalSession.id) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Decline")
                        }
                    }
                }
            }
        }
    }

    // Guide Note Dialog (On-Demand so main screen stays 100% full-screen & zero-scroll)
    if (showNoteDialog && activeControlSession != null) {
        AlertDialog(
            onDismissRequest = { showNoteDialog = false },
            title = { Text("Send On-Screen Guide") },
            text = {
                OutlinedTextField(
                    value = guideNoteText,
                    onValueChange = { guideNoteText = it },
                    label = { Text("Message for ${activeControlSession.deviceName}") },
                    placeholder = { Text("e.g., Close game & open study app") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val note = guideNoteText.trim().ifBlank { "Admin check-in: please look at your screen." }
                        onSendControlAction(activeControlSession, "send_note", note)
                        guideNoteText = ""
                        showNoteDialog = false
                    },
                    modifier = Modifier.testTag("send_screen_guide_button")
                ) {
                    Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Send")
                }
            },
            dismissButton = {
                TextButton(onClick = { showNoteDialog = false }) { Text("Cancel") }
            }
        )
    }

    // Device Info, Quick Settings & Live Device Switcher Dialog (Opened from ⓘ or top-left pill)
    if (showSwitcherDialog) {
        val currentControlled = activeControlSession?.let { sess ->
            devices.firstOrNull { it.deviceId == sess.deviceId }
        }
        AlertDialog(
            onDismissRequest = { showSwitcherDialog = false },
            title = { Text("Live Display Info & Devices") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (activeControlSession != null) {
                        val transportLine = when (activeTransportMode) {
                            LiveTransportMode.LAN_DIRECT -> "Direct LAN Socket • Instant Live Touch"
                            LiveTransportMode.SUPABASE_TLS -> "Supabase TLS 1.3 Relay"
                            LiveTransportMode.CLOUD_RELAY -> "Cloud Relay • Fast Post-Touch Burst"
                            LiveTransportMode.CONNECTING -> "Connecting…"
                        }
                        Text(
                            text = "${activeControlSession.deviceName} • $transportLine",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color(0xFF7DD3FC)
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    fillScreen = !fillScreen
                                    showSwitcherDialog = false
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("live_toggle_scale_button")
                            ) {
                                Icon(
                                    imageVector = if (fillScreen) Icons.Rounded.AspectRatio else Icons.Rounded.Fullscreen,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(if (fillScreen) "Fit" else "Fill")
                            }
                            OutlinedButton(
                                onClick = {
                                    showSwitcherDialog = false
                                    showNoteDialog = true
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("live_open_note_dialog_button")
                            ) {
                                Icon(Icons.Rounded.Message, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Note")
                            }
                        }
                        if (currentControlled != null) {
                            val isLocked = currentControlled.screenLocked
                            OutlinedButton(
                                onClick = {
                                    onToggleDeviceScreenLock(
                                        currentControlled,
                                        !isLocked,
                                        "Screen paused by Admin during live control."
                                    )
                                    showSwitcherDialog = false
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("live_pause_resume_device_button")
                            ) {
                                Icon(
                                    imageVector = if (isLocked) Icons.Rounded.LockOpen else Icons.Rounded.Lock,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(if (isLocked) "Resume Device Screen" else "Pause Device Screen")
                            }
                        }
                    }

                    devices.take(6).forEach { dev ->
                        val activeForDev = activeSessions.firstOrNull { it.deviceId == dev.deviceId }
                        Surface(
                            color = Color(0xFF131D38),
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(
                                1.dp,
                                if (activeForDev?.id == activeControlSession?.id) NeonBlueStart else Color.White.copy(alpha = 0.1f)
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    if (activeForDev != null) {
                                        onSelectControlSession(activeForDev.id)
                                    } else {
                                        onRequestSession(dev, "screen", SessionQualityMode.LOW_5FPS)
                                    }
                                    showSwitcherDialog = false
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = dev.deviceName.ifBlank { dev.model },
                                        style = MaterialTheme.typography.titleSmall,
                                        color = Color.White,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = if (activeForDev != null) "LIVE • Tap to view" else "Tap to connect live",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (activeForDev != null) ShieldEmeraldDark else Color(0xFF94A3B8)
                                    )
                                }
                                StatusPill(
                                    label = if (dev.online) "Online" else "Standby",
                                    dotColor = if (dev.online) ShieldEmeraldDark else NeonOrangeStart
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSwitcherDialog = false }) { Text("Close") }
            }
        )
    }
}

@Composable
private fun HudCircleIconButton(
    icon: ImageVector,
    contentDescription: String,
    testTag: String,
    sizeDp: Int = 38,
    active: Boolean = false,
    iconTint: Color = Color(0xFFE2E8F0),
    containerColor: Color? = null,
    borderColor: Color? = null,
    onClick: () -> Unit
) {
    val bg = containerColor ?: if (active) Color(0x3338BDF8) else Color(0xFF1A2233)
    val border = borderColor ?: if (active) Color(0xFF38BDF8) else Color.White.copy(alpha = 0.08f)
    Box(
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .clip(CircleShape)
            .clickable(onClick = onClick)
            .testTag(testTag),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            color = bg,
            shape = CircleShape,
            border = BorderStroke(if (active) 1.4.dp else 1.dp, border),
            modifier = Modifier.size(sizeDp.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = contentDescription,
                    tint = iconTint,
                    modifier = Modifier.size((sizeDp * 0.48f).dp)
                )
            }
        }
    }
}

@Composable
private fun PowerActionPill(
    icon: ImageVector,
    label: String,
    iconTint: Color,
    testTag: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        color = Color(0xFF1A2233),
        shape = RoundedCornerShape(999.dp),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(999.dp))
            .clickable(onClick = onClick)
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = iconTint,
                modifier = Modifier.size(16.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = label,
                color = Color(0xFFF1F5F9),
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun FullScreenCameraPreview() {
    val lifecycleOwner = LocalLifecycleOwner.current
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        AndroidView(
            factory = { ctx ->
                val previewView = PreviewView(ctx)
                val future = ProcessCameraProvider.getInstance(ctx)
                future.addListener({
                    try {
                        val provider = future.get()
                        val preview = Preview.Builder().build().also {
                            it.surfaceProvider = previewView.surfaceProvider
                        }
                        provider.unbindAll()
                        provider.bindToLifecycle(
                            lifecycleOwner,
                            CameraSelector.DEFAULT_FRONT_CAMERA,
                            preview
                        )
                    } catch (_: Exception) {}
                }, ContextCompat.getMainExecutor(ctx))
                previewView
            },
            modifier = Modifier.fillMaxSize()
        )
    }
}
