package com.example.system

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Base64
import android.util.Log
import android.view.MotionEvent
import android.view.PixelCopy
import androidx.activity.ComponentActivity
import com.example.R
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.lang.ref.WeakReference
import kotlin.coroutines.coroutineContext
import kotlin.coroutines.resume
import kotlin.math.roundToInt

private const val SNAPSHOT_TAG = "WindowSnapshotRelay"

/**
 * Automatic 5 FPS window snapshot capture & cloud relay that shares the current app screen
 * WITHOUT requiring Android MediaProjection continuous screen-capture streaming dialogs,
 * plus real synthetic touch & navigation dispatch onto the host window for remote control.
 */
object WindowSnapshotRelay {

    const val FIXED_FPS = 5
    private const val FRAME_INTERVAL_MS = 200L // 5 frames per second

    @Volatile
    private var dynamicTargetFps: Int = 60

    fun updateTargetFps(fps: Int) {
        dynamicTargetFps = fps.coerceIn(3, 60)
    }

    private val _isSharing = MutableStateFlow(false)
    val isSharing: StateFlow<Boolean> = _isSharing.asStateFlow()

    private val _activeSessionId = MutableStateFlow<String?>(null)
    val activeSessionId: StateFlow<String?> = _activeSessionId.asStateFlow()

    private val _capturedFrameCount = MutableStateFlow(0L)
    val capturedFrameCount: StateFlow<Long> = _capturedFrameCount.asStateFlow()

    private val _uploadedFrameCount = MutableStateFlow(0L)
    val uploadedFrameCount: StateFlow<Long> = _uploadedFrameCount.asStateFlow()

    private val _latestPreviewFrame = MutableStateFlow<Bitmap?>(null)
    val latestPreviewFrame: StateFlow<Bitmap?> = _latestPreviewFrame.asStateFlow()

    @Volatile
    private var hostActivityRef: WeakReference<Activity>? = null

    fun attachHostActivity(activity: Activity) {
        hostActivityRef = WeakReference(activity)
    }

    fun detachHostActivity(activity: Activity) {
        if (hostActivityRef?.get() === activity) {
            hostActivityRef = null
        }
    }

    fun stopState() {
        _isSharing.value = false
        _activeSessionId.value = null
        _latestPreviewFrame.value = null
    }

    @Volatile
    private var activeTouchDownTime: Long = 0L

    /**
     * Dispatches live continuous touch DOWN/MOVE/UP directly onto the host Activity's decorView
     * when AccessibilityService is not yet enabled, so dynamic drag/scroll still works immediately.
     */
    suspend fun dispatchRemoteTouchDown(context: Context, normX: Float, normY: Float): Boolean =
        withContext(Dispatchers.Main) {
            val activity = context.findHostActivity() ?: return@withContext false
            if (activity.isFinishing || activity.isDestroyed) return@withContext false
            val decor = activity.window?.decorView ?: return@withContext false
            val w = decor.width
            val h = decor.height
            if (w <= 0 || h <= 0 || !decor.isAttachedToWindow) return@withContext false
            val px = normX.coerceIn(0.01f, 0.99f) * w
            val py = normY.coerceIn(0.01f, 0.99f) * h
            val now = SystemClock.uptimeMillis()
            activeTouchDownTime = now
            runCatching {
                val ev = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, px, py, 0)
                val ok = decor.dispatchTouchEvent(ev)
                ev.recycle()
                ok
            }.getOrDefault(false)
        }

    suspend fun dispatchRemoteTouchMove(context: Context, normX: Float, normY: Float): Boolean =
        withContext(Dispatchers.Main) {
            val activity = context.findHostActivity() ?: return@withContext false
            if (activity.isFinishing || activity.isDestroyed) return@withContext false
            val decor = activity.window?.decorView ?: return@withContext false
            val w = decor.width
            val h = decor.height
            if (w <= 0 || h <= 0 || !decor.isAttachedToWindow) return@withContext false
            val downTime = activeTouchDownTime.takeIf { it > 0L } ?: SystemClock.uptimeMillis().also { activeTouchDownTime = it }
            val px = normX.coerceIn(0.01f, 0.99f) * w
            val py = normY.coerceIn(0.01f, 0.99f) * h
            runCatching {
                val ev = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), MotionEvent.ACTION_MOVE, px, py, 0)
                val ok = decor.dispatchTouchEvent(ev)
                ev.recycle()
                ok
            }.getOrDefault(false)
        }

    suspend fun dispatchRemoteTouchUp(context: Context, normX: Float, normY: Float): Boolean =
        withContext(Dispatchers.Main) {
            val activity = context.findHostActivity() ?: return@withContext false
            if (activity.isFinishing || activity.isDestroyed) return@withContext false
            val decor = activity.window?.decorView ?: return@withContext false
            val w = decor.width
            val h = decor.height
            if (w <= 0 || h <= 0 || !decor.isAttachedToWindow) return@withContext false
            val downTime = activeTouchDownTime.takeIf { it > 0L } ?: SystemClock.uptimeMillis()
            activeTouchDownTime = 0L
            val px = normX.coerceIn(0.01f, 0.99f) * w
            val py = normY.coerceIn(0.01f, 0.99f) * h
            runCatching {
                val ev = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, px, py, 0)
                val ok = decor.dispatchTouchEvent(ev)
                ev.recycle()
                ok
            }.getOrDefault(false)
        }

    suspend fun dispatchRemotePolySwipe(
        context: Context,
        points: List<Pair<Float, Float>>,
        durationMs: Long = 220L
    ): Boolean = withContext(Dispatchers.Main) {
        if (points.size < 2) return@withContext false
        val activity = context.findHostActivity() ?: return@withContext false
        if (activity.isFinishing || activity.isDestroyed) return@withContext false
        val decor = activity.window?.decorView ?: return@withContext false
        val w = decor.width
        val h = decor.height
        if (w <= 0 || h <= 0 || !decor.isAttachedToWindow) return@withContext false

        val downTime = SystemClock.uptimeMillis()
        val first = points.first()
        val last = points.last()
        val segCount = (points.size - 1).coerceAtLeast(1)
        val stepDelay = (durationMs.coerceIn(70L, 850L) / segCount).coerceAtLeast(12L)

        return@withContext try {
            val downEv = MotionEvent.obtain(
                downTime,
                downTime,
                MotionEvent.ACTION_DOWN,
                first.first.coerceIn(0.01f, 0.99f) * w,
                first.second.coerceIn(0.01f, 0.99f) * h,
                0
            )
            decor.dispatchTouchEvent(downEv)
            downEv.recycle()

            for (i in 1 until points.size) {
                delay(stepDelay)
                val pt = points[i]
                val moveEv = MotionEvent.obtain(
                    downTime,
                    SystemClock.uptimeMillis(),
                    MotionEvent.ACTION_MOVE,
                    pt.first.coerceIn(0.01f, 0.99f) * w,
                    pt.second.coerceIn(0.01f, 0.99f) * h,
                    0
                )
                decor.dispatchTouchEvent(moveEv)
                moveEv.recycle()
            }

            val upEv = MotionEvent.obtain(
                downTime,
                SystemClock.uptimeMillis(),
                MotionEvent.ACTION_UP,
                last.first.coerceIn(0.01f, 0.99f) * w,
                last.second.coerceIn(0.01f, 0.99f) * h,
                0
            )
            val handled = decor.dispatchTouchEvent(upEv)
            upEv.recycle()
            handled
        } catch (e: Exception) {
            Log.w(SNAPSHOT_TAG, "Remote poly-swipe dispatch failed: ${e.message}")
            false
        }
    }

    /**
     * Dispatches a real synthetic Android touch tap (ACTION_DOWN -> ACTION_UP) directly onto
     * the child Activity's decorView at normalized coordinates [normX, normY] in 0..1.
     */
    suspend fun dispatchRemoteTap(context: Context, normX: Float, normY: Float): Boolean =
        withContext(Dispatchers.Main) {
            val activity = context.findHostActivity() ?: return@withContext false
            if (activity.isFinishing || activity.isDestroyed) return@withContext false
            val decor = activity.window?.decorView ?: return@withContext false
            val w = decor.width
            val h = decor.height
            if (w <= 0 || h <= 0 || !decor.isAttachedToWindow) return@withContext false

            val px = (normX.coerceIn(0.01f, 0.99f) * w)
            val py = (normY.coerceIn(0.01f, 0.99f) * h)
            val downTime = SystemClock.uptimeMillis()

            return@withContext try {
                val downEvent = MotionEvent.obtain(
                    downTime,
                    downTime,
                    MotionEvent.ACTION_DOWN,
                    px,
                    py,
                    0
                )
                decor.dispatchTouchEvent(downEvent)
                downEvent.recycle()

                delay(50L)

                val upEvent = MotionEvent.obtain(
                    downTime,
                    SystemClock.uptimeMillis(),
                    MotionEvent.ACTION_UP,
                    px,
                    py,
                    0
                )
                val handled = decor.dispatchTouchEvent(upEvent)
                upEvent.recycle()
                handled
            } catch (e: Exception) {
                Log.w(SNAPSHOT_TAG, "Remote tap dispatch failed: ${e.message}")
                false
            }
        }

    /**
     * Dispatches a synthetic swipe/scroll gesture onto the host Activity's decorView.
     */
    suspend fun dispatchRemoteSwipe(
        context: Context,
        startNormX: Float,
        startNormY: Float,
        endNormX: Float,
        endNormY: Float,
        durationMs: Long = 240L
    ): Boolean = withContext(Dispatchers.Main) {
        val activity = context.findHostActivity() ?: return@withContext false
        if (activity.isFinishing || activity.isDestroyed) return@withContext false
        val decor = activity.window?.decorView ?: return@withContext false
        val w = decor.width
        val h = decor.height
        if (w <= 0 || h <= 0 || !decor.isAttachedToWindow) return@withContext false

        val sx = startNormX.coerceIn(0.01f, 0.99f) * w
        val sy = startNormY.coerceIn(0.01f, 0.99f) * h
        val ex = endNormX.coerceIn(0.01f, 0.99f) * w
        val ey = endNormY.coerceIn(0.01f, 0.99f) * h
        val downTime = SystemClock.uptimeMillis()
        val steps = 8
        val stepDelay = (durationMs.coerceIn(100L, 700L) / steps).coerceAtLeast(12L)

        return@withContext try {
            val downEvent = MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, sx, sy, 0)
            decor.dispatchTouchEvent(downEvent)
            downEvent.recycle()

            for (i in 1..steps) {
                delay(stepDelay)
                val t = i.toFloat() / steps.toFloat()
                val mx = sx + (ex - sx) * t
                val my = sy + (ey - sy) * t
                val moveEvent = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), MotionEvent.ACTION_MOVE, mx, my, 0)
                decor.dispatchTouchEvent(moveEvent)
                moveEvent.recycle()
            }

            val upEvent = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, ex, ey, 0)
            val handled = decor.dispatchTouchEvent(upEvent)
            upEvent.recycle()
            handled
        } catch (e: Exception) {
            Log.w(SNAPSHOT_TAG, "Remote swipe dispatch failed: ${e.message}")
            false
        }
    }

    /**
     * Triggers a remote Back navigation press on the child Activity.
     */
    suspend fun dispatchRemoteBack(context: Context): Boolean = withContext(Dispatchers.Main) {
        val activity = context.findHostActivity() ?: return@withContext false
        if (activity.isFinishing || activity.isDestroyed) return@withContext false
        return@withContext try {
            if (activity is ComponentActivity) {
                activity.onBackPressedDispatcher.onBackPressed()
                true
            } else {
                false
            }
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Runs a cancellable 5 FPS snapshot capture loop bound to the calling Compose/ViewModel coroutine.
     * Captures the Activity's window via PixelCopy (API 26+) or View.draw fallback (API 24-25),
     * encodes crisp compact JPEG snapshots, and pushes them to Firestore at 5 FPS.
     */
    suspend fun runFiveFpsLoop(
        context: Context,
        sessionId: String,
        ownerUid: String,
        requesterUid: String
    ) {
        val activity = context.findHostActivity() ?: return
        val db = try {
            FirebaseFirestore.getInstance(context.applicationContext.getString(R.string.firestore_database_id))
        } catch (e: Exception) {
            Log.w(SNAPSHOT_TAG, "Firestore init failed: ${e.message}")
            return
        }

        val mainHandler = Handler(Looper.getMainLooper())
        var frameSeq = 0L
        var consecutiveErrors = 0
        var reconnectCycles = 0
        var lastFirestorePushMs = 0L
        _activeSessionId.value = sessionId
        _isSharing.value = true
        _capturedFrameCount.value = 0L
        _uploadedFrameCount.value = 0L

        DirectLanStreamHost.start(context.applicationContext, sessionId) { line ->
            com.example.service.RemoteControlDispatcher.executeRawSocketCommandSync(context.applicationContext, line)
        }

        try {
            while (coroutineContext.isActive && _activeSessionId.value == sessionId) {
                val loopStart = System.currentTimeMillis()
                val bitmap = captureActivitySnapshot(activity, mainHandler)
                if (bitmap != null) {
                    _capturedFrameCount.value = _capturedFrameCount.value + 1L
                    _latestPreviewFrame.value = bitmap

                    val jpegBytes = withContext(Dispatchers.Default) {
                        encodeSnapshotJpegBytes(bitmap)
                    }
                    if (jpegBytes != null && jpegBytes.isNotEmpty()) {
                        val nextSeq = ++frameSeq
                        // 1. Instant Direct LAN binary broadcast (zero MediaProjection dialog!)
                        DirectLanStreamHost.broadcastJpegBytes(jpegBytes)
                        // 2. Optional TLS 1.3 Supabase relay
                        if (OptionalSupabaseRelay.isConfigured()) {
                            OptionalSupabaseRelay.uploadFrameSync(sessionId, jpegBytes)
                        }
                        // 3. Adaptive Internet Cloud Firestore push (responds to FPS pill selection)
                        val now = System.currentTimeMillis()
                        val cloudGapMs = when {
                            dynamicTargetFps >= 45 -> 115L
                            dynamicTargetFps >= 20 -> 150L
                            dynamicTargetFps >= 10 -> 200L
                            else -> 320L
                        }
                        if (now - lastFirestorePushMs >= cloudGapMs || nextSeq == 1L) {
                            val encoded = Base64.encodeToString(jpegBytes, Base64.NO_WRAP)
                            if (encoded.length <= 175_000) {
                                lastFirestorePushMs = now
                                val payload = mapOf(
                                    "sessionId" to sessionId,
                                    "ownerUid" to ownerUid,
                                    "requesterUid" to requesterUid,
                                    "frameBase64" to encoded,
                                    "width" to bitmap.width,
                                    "height" to bitmap.height,
                                    "frameSeq" to nextSeq,
                                    "fps" to (1000L / cloudGapMs).toInt().coerceIn(3, 10),
                                    "updatedAt" to FieldValue.serverTimestamp()
                                )
                                try {
                                    db.collection("liveSessions").document(sessionId)
                                        .collection("frames").document("latest")
                                        .set(payload)
                                        .await()
                                    _uploadedFrameCount.value = nextSeq
                                    if (consecutiveErrors > 0) {
                                        consecutiveErrors = 0
                                        WebRtcAutoSessionEngine.markConnected(
                                            sessionId = sessionId,
                                            iceCount = WebRtcAutoSessionEngine.telemetry.value.gatheredIceCount.coerceAtLeast(2),
                                            summary = "Zero-Popup Live Screen Active"
                                        )
                                    }
                                } catch (ce: CancellationException) {
                                    throw ce
                                } catch (e: Exception) {
                                    consecutiveErrors++
                                    if (consecutiveErrors == 1 || consecutiveErrors % 5 == 0) {
                                        reconnectCycles++
                                        WebRtcAutoSessionEngine.markReconnecting(
                                            sessionId = sessionId,
                                            attempt = reconnectCycles,
                                            reason = "Network interrupted — retrying live relay"
                                        )
                                    }
                                    Log.w(SNAPSHOT_TAG, "Snapshot frame upload retry #$consecutiveErrors: ${e.message}")
                                    val backoffMs = (350L * consecutiveErrors.coerceAtMost(5))
                                    delay(backoffMs)
                                    continue
                                }
                            }
                        }
                    }
                }

                val elapsed = System.currentTimeMillis() - loopStart
                val targetMs = if (DirectLanStreamHost.connectedPeerCount.value > 0) {
                    (1000L / dynamicTargetFps.coerceIn(5, 60)).coerceIn(33L, 200L)
                } else {
                    when {
                        dynamicTargetFps >= 45 -> 115L
                        dynamicTargetFps >= 20 -> 150L
                        dynamicTargetFps >= 10 -> FRAME_INTERVAL_MS
                        else -> 320L
                    }
                }
                val remaining = (targetMs - elapsed).coerceAtLeast(16L)
                delay(remaining)
            }
        } finally {
            if (_activeSessionId.value == sessionId) {
                stopState()
            }
        }
    }

    private suspend fun captureActivitySnapshot(
        activity: Activity,
        mainHandler: Handler
    ): Bitmap? = withContext(Dispatchers.Main) {
        if (activity.isFinishing || activity.isDestroyed) return@withContext null
        val window = activity.window ?: return@withContext null
        val decor = window.decorView
        val srcW = decor.width
        val srcH = decor.height
        if (srcW <= 0 || srcH <= 0 || !decor.isAttachedToWindow) return@withContext null

        val maxWidth = 360
        val scale = (maxWidth.toFloat() / srcW.toFloat()).coerceAtMost(1f)
        val targetW = (srcW * scale).roundToInt().coerceIn(140, 420)
        val targetH = (srcH * scale).roundToInt().coerceIn(220, 860)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val bitmap = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
            val copied = suspendCancellableCoroutine<Boolean> { cont ->
                try {
                    PixelCopy.request(
                        window,
                        bitmap,
                        { resultCode ->
                            if (cont.isActive) {
                                cont.resume(resultCode == PixelCopy.SUCCESS)
                            }
                        },
                        mainHandler
                    )
                } catch (_: Exception) {
                    if (cont.isActive) cont.resume(false)
                }
            }
            if (copied) {
                return@withContext bitmap
            } else {
                bitmap.recycle()
            }
        }

        // Software Canvas fallback for API 24-25 or transient surface state
        return@withContext try {
            val fallback = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(fallback)
            canvas.scale(targetW.toFloat() / srcW.toFloat(), targetH.toFloat() / srcH.toFloat())
            decor.draw(canvas)
            fallback
        } catch (_: Exception) {
            null
        }
    }

    private fun encodeSnapshotJpegBytes(bitmap: Bitmap): ByteArray? {
        return try {
            val baos = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.JPEG, 52, baos)
            var bytes = baos.toByteArray()
            if (bytes.size > 120_000) {
                baos.reset()
                bitmap.compress(Bitmap.CompressFormat.JPEG, 34, baos)
                bytes = baos.toByteArray()
            }
            if (bytes.size > 130_000) null else bytes
        } catch (_: Exception) {
            null
        }
    }

    private fun Context.findHostActivity(): Activity? {
        var current: Context? = this
        while (current is ContextWrapper) {
            if (current is Activity) return current
            current = current.baseContext
        }
        return hostActivityRef?.get()?.takeIf { !it.isFinishing && !it.isDestroyed }
    }
}
