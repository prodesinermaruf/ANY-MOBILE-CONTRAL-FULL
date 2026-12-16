package com.example.service

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.YuvImage
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.Image
import android.media.ImageReader
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.util.Base64
import android.util.Log
import android.util.Size
import androidx.core.content.ContextCompat
import com.example.R
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

private const val MEDIA_ENGINE_TAG = "LiveMediaEngine"

const val AUDIO_FRAME_PREFIX = "FG_AUDIO_8K:"

/**
 * Hardware-validated background Camera2 live streamer (Wifi_link HostCameraStreamer architecture).
 * Works inside a Foreground Service or AccessibilityService without any Activity.
 * Uses Android P+ SessionConfiguration, wakes screen briefly if asleep (prevents ERROR_CAMERA_DISABLED),
 * and streams YUV_420_888 repeating preview frames rotated upright at ~5 FPS.
 */
class BackgroundCamera2Streamer(
    private val context: Context,
    private val sessionId: String,
    private val ownerUid: String,
    private val requesterUid: String,
    initialUseFront: Boolean = false
) {
    private var useFrontCamera: Boolean = initialUseFront
    private var cameraThread: HandlerThread? = null
    private var cameraHandler: Handler? = null
    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var imageReader: ImageReader? = null
    private var sensorOrientation: Int = 90
    private var isFrontFacingActual: Boolean = initialUseFront
    private var scope: CoroutineScope? = null
    private val isUploading = AtomicBoolean(false)
    @Volatile private var lastPushMillis: Long = 0L
    @Volatile private var lastFirestorePushMillis: Long = 0L
    @Volatile private var warmupFramesSeen: Int = 0
    private var frameSeq: Long = 0L
    @Volatile private var stopped: Boolean = false

    private val sessionExecutor = Executor { runnable ->
        cameraHandler?.post(runnable) ?: runnable.run()
    }

    private val db: FirebaseFirestore? by lazy {
        runCatching {
            FirebaseFirestore.getInstance(context.getString(R.string.firestore_database_id))
        }.getOrNull()
    }

    fun start() {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            _lastCameraStatus.value = "Camera permission missing on child device"
            Log.w(MEDIA_ENGINE_TAG, "CAMERA permission missing; cannot start background camera stream.")
            return
        }
        stopped = false
        warmupFramesSeen = 0
        _lastCameraStatus.value = "Opening camera…"
        wakeDeviceScreen(context)
        val thread = HandlerThread("FGCamera2Live").apply { start() }
        cameraThread = thread
        cameraHandler = Handler(thread.looper)
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        openSelectedCamera()
    }

    fun flipCamera() {
        if (stopped) return
        useFrontCamera = !useFrontCamera
        warmupFramesSeen = 0
        closeCameraOnly()
        openSelectedCamera()
    }

    private fun pickSupportedYuvSize(chars: CameraCharacteristics): Size {
        val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        val sizes = map?.getOutputSizes(ImageFormat.YUV_420_888).orEmpty()
        if (sizes.isEmpty()) return Size(640, 480)
        val candidates = sizes.filter { it.width in 320..960 && it.height in 240..720 }
        if (candidates.isNotEmpty()) {
            return candidates.minByOrNull { abs(it.width - 640) + abs(it.height - 480) } ?: candidates.first()
        }
        return sizes.minByOrNull { it.width * it.height } ?: Size(640, 480)
    }

    @SuppressLint("MissingPermission")
    private fun openSelectedCamera() {
        val handler = cameraHandler ?: return
        try {
            val manager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val desiredFacing = if (useFrontCamera) {
                CameraCharacteristics.LENS_FACING_FRONT
            } else {
                CameraCharacteristics.LENS_FACING_BACK
            }
            val cameraId = manager.cameraIdList.firstOrNull { id ->
                manager.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING) == desiredFacing
            } ?: manager.cameraIdList.firstOrNull() ?: return

            val chars = manager.getCameraCharacteristics(cameraId)
            sensorOrientation = chars.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90
            isFrontFacingActual = chars.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_FRONT
            val chosenSize = pickSupportedYuvSize(chars)

            val reader = ImageReader.newInstance(chosenSize.width, chosenSize.height, ImageFormat.YUV_420_888, 3)
            imageReader = reader
            reader.setOnImageAvailableListener({ r ->
                val img = try {
                    r.acquireLatestImage()
                } catch (_: Exception) {
                    null
                } ?: return@setOnImageAvailableListener

                try {
                    warmupFramesSeen++
                    val now = System.currentTimeMillis()
                    if (!stopped && warmupFramesSeen >= 2 && now - lastPushMillis >= 190L && isUploading.compareAndSet(false, true)) {
                        val nv21 = yuv420888ToNv21(img)
                        val w = img.width
                        val h = img.height
                        lastPushMillis = now
                        scope?.launch {
                            processAndUploadNv21(nv21, w, h)
                        } ?: isUploading.set(false)
                    }
                } catch (e: Exception) {
                    Log.w(MEDIA_ENGINE_TAG, "YUV frame read error: ${e.message}")
                    isUploading.set(false)
                } finally {
                    runCatching { img.close() }
                }
            }, handler)

            manager.openCamera(cameraId, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    if (stopped) {
                        camera.close()
                        return
                    }
                    cameraDevice = camera
                    _lastCameraStatus.value = "Camera opened (${chosenSize.width}x${chosenSize.height})"
                    startRepeatingSession(camera, reader, handler)
                }

                override fun onDisconnected(camera: CameraDevice) {
                    _lastCameraStatus.value = "Camera disconnected"
                    camera.close()
                    if (cameraDevice === camera) cameraDevice = null
                }

                override fun onError(camera: CameraDevice, error: Int) {
                    _lastCameraStatus.value = "Camera error $error"
                    Log.w(MEDIA_ENGINE_TAG, "Camera2 error $error")
                    camera.close()
                    if (cameraDevice === camera) cameraDevice = null
                }
            }, handler)
        } catch (e: Exception) {
            _lastCameraStatus.value = "Camera open failed: ${e.message}"
            Log.e(MEDIA_ENGINE_TAG, "Failed to open Camera2: ${e.message}")
        }
    }

    private fun startRepeatingSession(camera: CameraDevice, reader: ImageReader, handler: Handler) {
        val surface = reader.surface
        val stateCallback = object : CameraCaptureSession.StateCallback() {
            override fun onConfigured(session: CameraCaptureSession) {
                if (stopped || cameraDevice !== camera) {
                    runCatching { session.close() }
                    return
                }
                captureSession = session
                try {
                    val reqBuilder = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                        addTarget(surface)
                        set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO)
                        set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO)
                        set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
                        set(CaptureRequest.CONTROL_AWB_MODE, CaptureRequest.CONTROL_AWB_MODE_AUTO)
                    }
                    session.setRepeatingRequest(reqBuilder.build(), null, handler)
                    _lastCameraStatus.value = "Streaming 5 FPS"
                } catch (e: Exception) {
                    _lastCameraStatus.value = "Camera preview request failed: ${e.message}"
                    Log.w(MEDIA_ENGINE_TAG, "setRepeatingRequest failed: ${e.message}")
                }
            }

            override fun onConfigureFailed(session: CameraCaptureSession) {
                _lastCameraStatus.value = "Camera session configure failed"
                Log.w(MEDIA_ENGINE_TAG, "Camera2 session configure failed")
            }
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val config = SessionConfiguration(
                    SessionConfiguration.SESSION_REGULAR,
                    listOf(OutputConfiguration(surface)),
                    sessionExecutor,
                    stateCallback
                )
                camera.createCaptureSession(config)
            } else {
                @Suppress("DEPRECATION")
                camera.createCaptureSession(listOf(surface), stateCallback, handler)
            }
        } catch (e: Exception) {
            _lastCameraStatus.value = "Camera session error: ${e.message}"
            Log.e(MEDIA_ENGINE_TAG, "createCaptureSession failed: ${e.message}")
        }
    }

    /**
     * Direct indexed YUV_420_888 -> NV21 conversion (exact Wifi_link algorithm for Qualcomm/MediaTek/Xiaomi HALs).
     */
    private fun yuv420888ToNv21(image: Image): ByteArray {
        val width = image.width
        val height = image.height
        val ySize = width * height
        val nv21 = ByteArray(ySize + ySize / 2)

        val yPlane = image.planes[0]
        val uPlane = image.planes[1]
        val vPlane = image.planes[2]

        val yBuf = yPlane.buffer
        val uBuf = uPlane.buffer
        val vBuf = vPlane.buffer

        val yRowStride = yPlane.rowStride
        val yPixelStride = yPlane.pixelStride
        var outPos = 0
        if (yPixelStride == 1 && yRowStride == width) {
            yBuf.get(nv21, 0, ySize)
            outPos = ySize
        } else {
            for (row in 0 until height) {
                val rowOffset = row * yRowStride
                for (col in 0 until width) {
                    val idx = rowOffset + col * yPixelStride
                    if (idx < yBuf.limit()) {
                        nv21[outPos++] = yBuf.get(idx)
                    }
                }
            }
        }

        val chromaHeight = height / 2
        val chromaWidth = width / 2
        val uRowStride = uPlane.rowStride
        val vRowStride = vPlane.rowStride
        val uPixelStride = uPlane.pixelStride
        val vPixelStride = vPlane.pixelStride

        for (row in 0 until chromaHeight) {
            val uRowOffset = row * uRowStride
            val vRowOffset = row * vRowStride
            for (col in 0 until chromaWidth) {
                val vIdx = vRowOffset + col * vPixelStride
                val uIdx = uRowOffset + col * uPixelStride
                if (outPos + 1 < nv21.size && vIdx < vBuf.limit() && uIdx < uBuf.limit()) {
                    nv21[outPos++] = vBuf.get(vIdx)
                    nv21[outPos++] = uBuf.get(uIdx)
                }
            }
        }
        return nv21
    }

    private fun processAndUploadNv21(nv21: ByteArray, width: Int, height: Int) {
        val firestore = db
        if (firestore == null || stopped) {
            isUploading.set(false)
            return
        }
        try {
            val yuvImage = YuvImage(nv21, ImageFormat.NV21, width, height, null)
            val rawJpegOut = ByteArrayOutputStream()
            yuvImage.compressToJpeg(Rect(0, 0, width, height), 75, rawJpegOut)
            val rawJpeg = rawJpegOut.toByteArray()

            val decoded = BitmapFactory.decodeByteArray(rawJpeg, 0, rawJpeg.size)
            if (decoded == null) {
                isUploading.set(false)
                return
            }

            val matrix = Matrix().apply {
                if (sensorOrientation != 0) postRotate(sensorOrientation.toFloat())
                if (isFrontFacingActual) postScale(-1f, 1f)
            }
            val rotated = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
            if (rotated !== decoded) decoded.recycle()

            val targetW = 360
            val scale = (targetW.toFloat() / rotated.width.toFloat()).coerceAtMost(1f)
            val w = (rotated.width * scale).roundToInt().coerceIn(160, 480)
            val h = (rotated.height * scale).roundToInt().coerceIn(160, 860)
            val finalBmp = if (w != rotated.width || h != rotated.height) {
                Bitmap.createScaledBitmap(rotated, w, h, true).also { rotated.recycle() }
            } else {
                rotated
            }

            val baos = ByteArrayOutputStream()
            finalBmp.compress(Bitmap.CompressFormat.JPEG, 58, baos)
            var jpegBytes = baos.toByteArray()
            if (jpegBytes.size > 120_000) {
                baos.reset()
                finalBmp.compress(Bitmap.CompressFormat.JPEG, 38, baos)
                jpegBytes = baos.toByteArray()
            }
            val outW = finalBmp.width
            val outH = finalBmp.height
            finalBmp.recycle()

            // 1. Direct LAN TCP broadcast at full speed (zero Base64, zero Firestore limit)
            com.example.system.DirectLanStreamHost.broadcastJpegBytes(jpegBytes)
            // 2. Optional Supabase TLS 1.3 Storage relay if user configured Secrets
            if (com.example.system.OptionalSupabaseRelay.isConfigured()) {
                com.example.system.OptionalSupabaseRelay.uploadFrameSync(sessionId, jpegBytes)
            }

            // 3. Throttled Firestore Cloud Relay (~450ms interval to avoid 1-write/sec single-doc contention)
            val nowMs = System.currentTimeMillis()
            if (nowMs - lastFirestorePushMillis < 450L) {
                isUploading.set(false)
                return
            }
            lastFirestorePushMillis = nowMs

            val encoded = Base64.encodeToString(jpegBytes, Base64.NO_WRAP)
            if (encoded.length > 175_000) {
                isUploading.set(false)
                return
            }

            val seq = ++frameSeq
            val payload = mapOf(
                "sessionId" to sessionId,
                "ownerUid" to ownerUid,
                "requesterUid" to requesterUid,
                "frameBase64" to encoded,
                "width" to outW,
                "height" to outH,
                "frameSeq" to seq,
                "fps" to 5,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            firestore.collection("liveSessions").document(sessionId)
                .collection("frames").document("latest")
                .set(payload)
                .addOnCompleteListener { task ->
                    if (!task.isSuccessful) {
                        Log.w(MEDIA_ENGINE_TAG, "Camera frame Firestore write error: ${task.exception?.message}")
                    }
                    isUploading.set(false)
                }
        } catch (e: Exception) {
            Log.w(MEDIA_ENGINE_TAG, "Camera upload failed: ${e.message}")
            isUploading.set(false)
        }
    }

    private fun closeCameraOnly() {
        runCatching { captureSession?.stopRepeating() }
        runCatching { captureSession?.close() }
        captureSession = null
        runCatching { cameraDevice?.close() }
        cameraDevice = null
        runCatching { imageReader?.close() }
        imageReader = null
    }

    fun stop() {
        stopped = true
        closeCameraOnly()
        scope?.cancel()
        scope = null
        runCatching { cameraThread?.quitSafely() }
        cameraThread = null
        cameraHandler = null
        isUploading.set(false)
        _lastCameraStatus.value = "Idle"
    }

    companion object {
        private val _lastCameraStatus = MutableStateFlow("Idle")
        val lastCameraStatus: StateFlow<String> = _lastCameraStatus.asStateFlow()
    }
}

/**
 * Real background Microphone Audio streamer (8 kHz mono 16-bit PCM compressed with GZIP).
 * Pushes 600ms live audio chunks to liveSessions/{sessionId}/frames/latest with FG_AUDIO_8K: prefix.
 */
class BackgroundMicAudioStreamer(
    private val context: Context,
    private val sessionId: String,
    private val ownerUid: String,
    private val requesterUid: String
) {
    private var scope: CoroutineScope? = null
    private var audioRecord: AudioRecord? = null
    @Volatile private var stopped: Boolean = false
    private var chunkSeq: Long = 0L

    private val db: FirebaseFirestore? by lazy {
        runCatching {
            FirebaseFirestore.getInstance(context.getString(R.string.firestore_database_id))
        }.getOrNull()
    }

    @SuppressLint("MissingPermission")
    fun start() {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            Log.w(MEDIA_ENGINE_TAG, "RECORD_AUDIO permission missing; cannot start mic stream.")
            return
        }
        stopped = false
        val sampleRate = 8000
        val chunkSamples = 4800 // 600ms of 8kHz mono audio
        val chunkBytes = chunkSamples * 2
        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(chunkBytes)

        val recorder = try {
            AudioRecord(
                MediaRecorder.AudioSource.MIC,
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBuf * 2
            )
        } catch (e: Exception) {
            Log.e(MEDIA_ENGINE_TAG, "AudioRecord init failed: ${e.message}")
            return
        }
        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            return
        }
        audioRecord = recorder
        recorder.startRecording()

        val s = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope = s
        s.launch {
            val pcmBuf = ByteArray(chunkBytes)
            while (isActive && !stopped) {
                var offset = 0
                while (offset < chunkBytes && isActive && !stopped) {
                    val read = recorder.read(pcmBuf, offset, chunkBytes - offset)
                    if (read > 0) {
                        offset += read
                    } else {
                        delay(20L)
                    }
                }
                if (stopped || offset <= 0) break

                val gzipBytes = runCatching {
                    val baos = ByteArrayOutputStream()
                    GZIPOutputStream(baos).use { gz -> gz.write(pcmBuf, 0, offset) }
                    baos.toByteArray()
                }.getOrNull() ?: continue

                com.example.system.DirectLanStreamHost.broadcastAudioGzip(gzipBytes)

                val gzipped = AUDIO_FRAME_PREFIX + Base64.encodeToString(gzipBytes, Base64.NO_WRAP)
                if (gzipped.length > 175_000) continue
                val firestore = db ?: continue
                val seq = ++chunkSeq
                val payload = mapOf(
                    "sessionId" to sessionId,
                    "ownerUid" to ownerUid,
                    "requesterUid" to requesterUid,
                    "frameBase64" to gzipped,
                    "width" to 1,
                    "height" to 1,
                    "frameSeq" to seq,
                    "fps" to 2,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                runCatching {
                    firestore.collection("liveSessions").document(sessionId)
                        .collection("frames").document("latest")
                        .set(payload)
                }
            }
        }
    }

    fun stop() {
        stopped = true
        scope?.cancel()
        scope = null
        runCatching { audioRecord?.stop() }
        runCatching { audioRecord?.release() }
        audioRecord = null
    }
}

/**
 * Real-time AudioTrack player on Admin's phone for decoding and playing FG_AUDIO_8K: live mic chunks.
 */
class LiveRemoteAudioPlayer {
    private var audioTrack: AudioTrack? = null
    private var lastPlayedSeq: Long = -1L

    private fun ensureTrack(): AudioTrack? {
        audioTrack?.let { if (it.state == AudioTrack.STATE_INITIALIZED) return it }
        return try {
            val sampleRate = 8000
            val minBuf = AudioTrack.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(9600)
            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(minBuf * 2)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
            track.play()
            audioTrack = track
            track
        } catch (e: Exception) {
            Log.w(MEDIA_ENGINE_TAG, "AudioTrack init failed: ${e.message}")
            null
        }
    }

    /**
     * Decodes & plays an FG_AUDIO_8K chunk and returns normalized RMS audio level (0f..1f) for visualizer.
     */
    fun playChunkAndMeasureLevel(frameSeq: Long, frameBase64: String): Float {
        if (frameSeq == lastPlayedSeq || !frameBase64.startsWith(AUDIO_FRAME_PREFIX)) return 0f
        return try {
            val compressed = Base64.decode(frameBase64.removePrefix(AUDIO_FRAME_PREFIX), Base64.DEFAULT)
            playRawGzipChunkAndMeasureLevel(frameSeq, compressed)
        } catch (_: Exception) {
            0f
        }
    }

    fun playRawGzipChunkAndMeasureLevel(frameSeq: Long, compressed: ByteArray): Float {
        if (frameSeq == lastPlayedSeq || compressed.isEmpty()) return 0f
        lastPlayedSeq = frameSeq
        return try {
            val pcm = GZIPInputStream(ByteArrayInputStream(compressed)).use { it.readBytes() }
            if (pcm.isEmpty()) return 0f
            ensureTrack()?.write(pcm, 0, pcm.size, AudioTrack.WRITE_NON_BLOCKING)

            var sumSq = 0.0
            val count = pcm.size / 2
            for (i in 0 until count) {
                val lo = pcm[i * 2].toInt() and 0xFF
                val hi = pcm[i * 2 + 1].toInt()
                val sample = (hi shl 8) or lo
                val norm = abs(sample) / 32768.0
                sumSq += norm * norm
            }
            val rms = if (count > 0) sqrt(sumSq / count).toFloat() else 0f
            (rms * 3.8f).coerceIn(0.05f, 1f)
        } catch (_: Exception) {
            0f
        }
    }

    fun release() {
        runCatching { audioTrack?.pause() }
        runCatching { audioTrack?.flush() }
        runCatching { audioTrack?.stop() }
        runCatching { audioTrack?.release() }
        audioTrack = null
        lastPlayedSeq = -1L
    }
}
