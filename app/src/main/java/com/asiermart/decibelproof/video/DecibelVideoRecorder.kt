package com.asiermart.decibelproof.video

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.YuvImage
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.media.Image
import android.media.ImageReader
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.view.Surface
import com.asiermart.decibelproof.dsp.AcousticSnapshot
import com.asiermart.decibelproof.recording.Sha256Integrity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

data class VideoHudResult(
    val file: File,
    val sha256: String?,
    val durationMs: Long
)

data class VideoRecorderState(
    val isRecording: Boolean = false,
    val elapsedMs: Long = 0L,
    val previewFrame: Bitmap? = null,
    val lastResult: VideoHudResult? = null,
    val error: String? = null
)

/**
 * 100% native Android SDK (`Camera2` + `MediaCodec` H.264 + `MediaMuxer`) video evidence recorder
 * with a live burned-in acoustic HUD (dBA/dBC reading, Lmax, timestamp, calibration offset).
 *
 * Uses zero third-party `.so` libraries so the AAB stays ultra-small and 16 kB compliant.
 */
class DecibelVideoRecorder(
    private val context: Context,
    private val snapshotProvider: () -> AcousticSnapshot
) {
    private val _state = MutableStateFlow(VideoRecorderState())
    val state: StateFlow<VideoRecorderState> = _state.asStateFlow()

    private val isRecordingFlag = AtomicBoolean(false)
    private var bgThread: HandlerThread? = null
    private var bgHandler: Handler? = null
    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var imageReader: ImageReader? = null

    private var encoder: MediaCodec? = null
    private var inputSurface: Surface? = null
    private var muxer: MediaMuxer? = null
    private var videoTrackIndex: Int = -1
    private var muxerStarted: Boolean = false

    private var outputFile: File? = null
    private var startedAtMs: Long = 0L
    private var sensorOrientation: Int = 90
    private var lastFrameEncodedMs: Long = 0L

    private val bufferInfo = MediaCodec.BufferInfo()
    private val timeFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)

    @SuppressLint("MissingPermission")
    fun startRecording(): Boolean {
        if (!isRecordingFlag.compareAndSet(false, true)) return false

        val videosDir = File(context.filesDir, "videos").apply { mkdirs() }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val outFile = File(videosDir, "DecibelProof_Video_$stamp.mp4")
        outputFile = outFile
        startedAtMs = System.currentTimeMillis()
        lastFrameEncodedMs = 0L

        val thread = HandlerThread("DecibelProof-VideoHud").apply { start() }
        bgThread = thread
        val handler = Handler(thread.looper)
        bgHandler = handler

        try {
            setupEncoderAndMuxer(outFile)
            openBackCamera(handler)
            _state.value = VideoRecorderState(isRecording = true, elapsedMs = 0L)
            return true
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to start video HUD recording", t)
            stopRecordingInternal(errorMessage = t.message ?: "Camera error")
            return false
        }
    }

    fun stopRecording() {
        if (!isRecordingFlag.get()) return
        stopRecordingInternal(errorMessage = null)
    }

    private fun setupEncoderAndMuxer(outFile: File) {
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, VIDEO_WIDTH, VIDEO_HEIGHT).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, 2_000_000)
            setInteger(MediaFormat.KEY_FRAME_RATE, TARGET_FPS)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        inputSurface = codec.createInputSurface()
        codec.start()
        encoder = codec

        muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        videoTrackIndex = -1
        muxerStarted = false
    }

    @SuppressLint("MissingPermission")
    private fun openBackCamera(handler: Handler) {
        val cm = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val cameraId = cm.cameraIdList.firstOrNull { id ->
            val chars = cm.getCameraCharacteristics(id)
            chars.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
        } ?: cm.cameraIdList.firstOrNull() ?: error("No camera available")

        val chars = cm.getCameraCharacteristics(cameraId)
        sensorOrientation = chars.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90

        val reader = ImageReader.newInstance(640, 480, ImageFormat.YUV_420_888, 2)
        reader.setOnImageAvailableListener({ r ->
            val image = r.acquireLatestImage() ?: return@setOnImageAvailableListener
            try {
                if (isRecordingFlag.get()) {
                    handleCameraFrame(image)
                }
            } finally {
                image.close()
            }
        }, handler)
        imageReader = reader

        cm.openCamera(cameraId, object : CameraDevice.StateCallback() {
            override fun onOpened(camera: CameraDevice) {
                cameraDevice = camera
                createCaptureSession(camera, reader.surface, handler)
            }

            override fun onDisconnected(camera: CameraDevice) {
                camera.close()
                stopRecordingInternal(errorMessage = "Camera disconnected")
            }

            override fun onError(camera: CameraDevice, error: Int) {
                camera.close()
                stopRecordingInternal(errorMessage = "Camera error ($error)")
            }
        }, handler)
    }

    @Suppress("DEPRECATION")
    private fun createCaptureSession(camera: CameraDevice, readerSurface: Surface, handler: Handler) {
        runCatching {
            val req = camera.createCaptureRequest(CameraDevice.TEMPLATE_RECORD).apply {
                addTarget(readerSurface)
            }
            camera.createCaptureSession(
                listOf(readerSurface),
                object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(session: CameraCaptureSession) {
                        if (!isRecordingFlag.get()) return
                        captureSession = session
                        runCatching { session.setRepeatingRequest(req.build(), null, handler) }
                    }

                    override fun onConfigureFailed(session: CameraCaptureSession) {
                        stopRecordingInternal(errorMessage = "Camera session failed")
                    }
                },
                handler
            )
        }.onFailure {
            stopRecordingInternal(errorMessage = it.message ?: "Session error")
        }
    }

    private fun handleCameraFrame(image: Image) {
        val now = System.currentTimeMillis()
        if (now - lastFrameEncodedMs < (1000L / TARGET_FPS)) return
        lastFrameEncodedMs = now

        val surface = inputSurface ?: return
        val rawBmp = yuvToRotatedBitmap(image, sensorOrientation) ?: return
        val snap = snapshotProvider()

        runCatching {
            val canvas = surface.lockHardwareCanvas()
            try {
                drawFrameWithAcousticHud(canvas, rawBmp, snap, now)
            } finally {
                surface.unlockCanvasAndPost(canvas)
            }
            drainEncoder(endOfStream = false)
        }

        val elapsed = (now - startedAtMs).coerceAtLeast(0L)
        _state.value = _state.value.copy(
            isRecording = true,
            elapsedMs = elapsed,
            previewFrame = rawBmp
        )
    }

    private fun drawFrameWithAcousticHud(
        canvas: Canvas,
        cameraFrame: Bitmap,
        snap: AcousticSnapshot,
        timestampMs: Long
    ) {
        val dst = Rect(0, 0, canvas.width, canvas.height)
        canvas.drawBitmap(cameraFrame, null, dst, null)

        // Forensic HUD overlay bar at bottom
        val hudHeight = 168f
        val hudTop = canvas.height - hudHeight
        val bgPaint = Paint().apply { color = Color.argb(205, 11, 16, 27) }
        canvas.drawRect(0f, hudTop, canvas.width.toFloat(), canvas.height.toFloat(), bgPaint)

        val accentColor = when {
            snap.currentDb >= 70.0 -> Color.parseColor("#FF4D6A")
            snap.currentDb >= 55.0 -> Color.parseColor("#FFB020")
            else -> Color.parseColor("#00E5C3")
        }
        val accentPaint = Paint().apply { color = accentColor }
        canvas.drawRect(0f, hudTop, canvas.width.toFloat(), hudTop + 6f, accentPaint)

        val dbPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accentColor
            textSize = 74f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val unitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 24f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val metaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#CBD5E1")
            textSize = 22f
            typeface = Typeface.MONOSPACE
        }

        val dbText = String.format(Locale.US, "%.1f", snap.currentDb)
        canvas.drawText(dbText, 28f, hudTop + 90f, dbPaint)
        canvas.drawText("${snap.weightingMode.label} (${snap.timeWeighting.label})", 215f, hudTop + 62f, unitPaint)
        canvas.drawText(
            String.format(Locale.US, "Lmax %.1f  |  Leq %.1f dB", snap.lMax, snap.lEq),
            215f,
            hudTop + 96f,
            metaPaint
        )
        canvas.drawText(
            "DECIBELPROOF  •  ${timeFormat.format(Date(timestampMs))}  •  Cal ${String.format(Locale.US, "%+.1f dB", snap.calibrationOffsetDb)}",
            28f,
            hudTop + 142f,
            metaPaint
        )

        // Top REC badge
        val badgePaint = Paint().apply { color = Color.argb(190, 185, 28, 28) }
        canvas.drawRoundRect(RectF(24f, 24f, 182f, 68f), 10f, 10f, badgePaint)
        canvas.drawText("● REC dBA", 38f, 54f, unitPaint)
    }

    private fun drainEncoder(endOfStream: Boolean) {
        val codec = encoder ?: return
        val m = muxer ?: return
        if (endOfStream) {
            runCatching { codec.signalEndOfInputStream() }
        }
        var retries = 0
        while (true) {
            val outIdx = codec.dequeueOutputBuffer(bufferInfo, if (endOfStream) 10_000L else 0L)
            when {
                outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    if (!endOfStream || ++retries >= 40) break
                }
                outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    if (!muxerStarted) {
                        videoTrackIndex = m.addTrack(codec.outputFormat)
                        m.start()
                        muxerStarted = true
                    }
                }
                outIdx >= 0 -> {
                    val buf = codec.getOutputBuffer(outIdx)
                    val isConfig = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                    if (!isConfig && buf != null && bufferInfo.size > 0 && muxerStarted) {
                        buf.position(bufferInfo.offset)
                        buf.limit(bufferInfo.offset + bufferInfo.size)
                        m.writeSampleData(videoTrackIndex, buf, bufferInfo)
                    }
                    val eos = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                    codec.releaseOutputBuffer(outIdx, false)
                    if (eos) break
                }
                else -> break
            }
        }
    }

    private fun stopRecordingInternal(errorMessage: String?) {
        val wasRecording = isRecordingFlag.getAndSet(false)
        val durationMs = if (startedAtMs > 0L) (System.currentTimeMillis() - startedAtMs).coerceAtLeast(0L) else 0L

        runCatching { captureSession?.close() }
        captureSession = null
        runCatching { cameraDevice?.close() }
        cameraDevice = null
        runCatching { imageReader?.close() }
        imageReader = null

        if (wasRecording) {
            runCatching { drainEncoder(endOfStream = true) }
        }
        runCatching { encoder?.stop() }
        runCatching { encoder?.release() }
        encoder = null
        runCatching { inputSurface?.release() }
        inputSurface = null

        if (muxerStarted) {
            runCatching { muxer?.stop() }
        }
        runCatching { muxer?.release() }
        muxer = null
        muxerStarted = false

        runCatching { bgThread?.quitSafely() }
        bgThread = null
        bgHandler = null

        val file = outputFile
        val result = if (errorMessage == null && file != null && file.exists() && file.length() > 0L) {
            VideoHudResult(
                file = file,
                sha256 = Sha256Integrity.computeHex(file),
                durationMs = durationMs
            )
        } else {
            file?.delete()
            null
        }

        _state.value = VideoRecorderState(
            isRecording = false,
            elapsedMs = 0L,
            previewFrame = null,
            lastResult = result,
            error = errorMessage
        )
    }

    private fun yuvToRotatedBitmap(image: Image, rotationDegrees: Int): Bitmap? {
        return runCatching {
            val yPlane = image.planes[0].buffer
            val uPlane = image.planes[1].buffer
            val vPlane = image.planes[2].buffer

            val ySize = yPlane.remaining()
            val uSize = uPlane.remaining()
            val vSize = vPlane.remaining()
            val nv21 = ByteArray(ySize + uSize + vSize)

            yPlane.get(nv21, 0, ySize)
            vPlane.get(nv21, ySize, vSize)
            uPlane.get(nv21, ySize + vSize, uSize)

            val yuv = YuvImage(nv21, ImageFormat.NV21, image.width, image.height, null)
            val out = ByteArrayOutputStream()
            yuv.compressToJpeg(Rect(0, 0, image.width, image.height), 80, out)
            val jpegBytes = out.toByteArray()
            val raw = BitmapFactory.decodeByteArray(jpegBytes, 0, jpegBytes.size) ?: return null

            if (rotationDegrees == 0) return raw
            val matrix = Matrix().apply { postRotate(rotationDegrees.toFloat()) }
            val rotated = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true)
            raw.recycle()
            rotated
        }.getOrNull()
    }

    companion object {
        private const val TAG = "DecibelVideoRecorder"
        private const val VIDEO_WIDTH = 720
        private const val VIDEO_HEIGHT = 1280
        private const val TARGET_FPS = 12
    }
}
