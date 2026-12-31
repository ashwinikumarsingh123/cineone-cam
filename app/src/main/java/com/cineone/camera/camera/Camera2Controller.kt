package com.cineone.camera.camera

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.ImageFormat
import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraConstrainedHighSpeedCaptureSession
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.params.ColorSpaceTransform
import android.hardware.camera2.params.MeteringRectangle
import android.hardware.camera2.params.RggbChannelVector
import android.media.ImageReader
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.ParcelFileDescriptor
import android.util.Log
import android.view.Surface
import android.view.WindowManager

enum class FlashMode {
    OFF, ON, AUTO, TORCH
}

data class ManualCameraControls(
    val iso: Int? = null,
    val shutterSpeedNs: Long? = null,
    val evIndex: Int = 0,
    val focusDistance: Float? = null,
    val whiteBalanceKelvin: Int? = null,
    val zoomRatio: Float = 1f,
    val flashMode: FlashMode = FlashMode.OFF,
    val stabilizationEnabled: Boolean = true
)

class Camera2Controller(
    private val context: Context,
    private val onPhotoSaved: (Uri) -> Unit,
    private val onVideoSaved: (Uri) -> Unit,
    private val onError: (String) -> Unit,
    private val isQrEnabled: () -> Boolean = { true },
    private val onQrDetected: (QrResult?) -> Unit = {}
) {
    private val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    private var backgroundThread: HandlerThread? = null
    private var backgroundHandler: Handler? = null

    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var previewSurface: Surface? = null
    private var previewRequestBuilder: CaptureRequest.Builder? = null
    private var imageReader: ImageReader? = null
    private var qrScanner: QrCodeScanner? = null

    private var mediaRecorder: MediaRecorder? = null
    private var hdrRecorder: HdrVideoRecorder? = null
    private var recordingPfd: ParcelFileDescriptor? = null
    private var recordingUri: Uri? = null
    private var isRecording = false

    private var activeLens: LensInfo? = null
    private var activeControls = ManualCameraControls()

    fun startBackgroundThread() {
        if (backgroundThread != null) return
        backgroundThread = HandlerThread("CineOneCameraBg").also {
            it.start()
            backgroundHandler = Handler(it.looper)
        }
    }

    fun stopBackgroundThread() {
        backgroundThread?.quitSafely()
        try {
            backgroundThread?.join(500)
        } catch (_: InterruptedException) {
        }
        backgroundThread = null
        backgroundHandler = null
    }

    fun chooseOptimalPreviewSize(lens: LensInfo, isPhotoMode: Boolean): android.util.Size {
        return try {
            val chars = cameraManager.getCameraCharacteristics(lens.cameraId)
            val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            val sizes = map?.getOutputSizes(SurfaceTexture::class.java)?.toList().orEmpty()
            val targetRatio = if (isPhotoMode) 4.0 / 3.0 else 16.0 / 9.0
            val candidates = sizes
                .filter { it.width <= 1920 && it.height <= 1080 }
                .filter {
                    val r = it.width.toDouble() / it.height.coerceAtLeast(1)
                    kotlin.math.abs(r - targetRatio) < 0.05
                }
                .sortedByDescending { it.width * it.height }
            candidates.firstOrNull()
                ?: sizes.firstOrNull { it.width == 1920 && it.height == 1080 }
                ?: sizes.firstOrNull { it.width == 1280 && it.height == 720 }
                ?: android.util.Size(1920, 1080)
        } catch (_: Exception) {
            android.util.Size(1920, 1080)
        }
    }

    @SuppressLint("MissingPermission")
    fun openCamera(lens: LensInfo, surface: Surface, controls: ManualCameraControls) {
        startBackgroundThread()
        closeCamera()

        activeLens = lens
        previewSurface = surface
        activeControls = controls

        val photoSize = lens.supportedPhotoSizes.firstOrNull()
        if (photoSize != null) {
            imageReader = ImageReader.newInstance(
                photoSize.width,
                photoSize.height,
                ImageFormat.JPEG,
                2
            ).apply {
                setOnImageAvailableListener({ reader ->
                    val image = reader.acquireLatestImage() ?: return@setOnImageAvailableListener
                    try {
                        val buffer = image.planes[0].buffer
                        val bytes = ByteArray(buffer.remaining())
                        buffer.get(bytes)
                        val uri = MediaStoreHelper.saveJpegBytes(context, bytes)
                        if (uri != null) {
                            onPhotoSaved(uri)
                        }
                    } finally {
                        image.close()
                    }
                }, backgroundHandler)
            }
        }

        try {
            qrScanner?.release()
            val scanner = QrCodeScanner(
                backgroundHandler = backgroundHandler,
                isEnabledProvider = isQrEnabled,
                isRecordingProvider = { isRecording },
                onQrDetected = onQrDetected
            )
            qrScanner = scanner

            cameraManager.openCamera(
                lens.cameraId,
                object : CameraDevice.StateCallback() {
                    override fun onOpened(camera: CameraDevice) {
                        cameraDevice = camera
                        createPreviewSession()
                    }

                    override fun onDisconnected(camera: CameraDevice) {
                        camera.close()
                        cameraDevice = null
                    }

                    override fun onError(camera: CameraDevice, error: Int) {
                        camera.close()
                        cameraDevice = null
                        onError("Camera error code: $error")
                    }
                },
                backgroundHandler
            )
        } catch (e: Exception) {
            onError(e.message ?: "Failed to open camera")
        }
    }

    private fun createPreviewSession() {
        val device = cameraDevice ?: return
        val surface = previewSurface ?: return
        val targets = mutableListOf(surface)
        imageReader?.surface?.let { targets.add(it) }
        qrScanner?.surface?.let { targets.add(it) }

        try {
            previewRequestBuilder = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                addTarget(surface)
                qrScanner?.surface?.let { addTarget(it) }
                applyControlsToBuilder(this, isVideo = false)
            }

            @Suppress("DEPRECATION")
            device.createCaptureSession(
                targets,
                object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(session: CameraCaptureSession) {
                        if (cameraDevice == null) return
                        captureSession = session
                        updateRepeatingRequest(isVideo = false)
                    }

                    override fun onConfigureFailed(session: CameraCaptureSession) {
                        onError("Failed to configure camera preview session")
                    }
                },
                backgroundHandler
            )
        } catch (e: Exception) {
            onError(e.message ?: "Preview session error")
        }
    }

    fun updateControls(controls: ManualCameraControls, isVideo: Boolean = isRecording) {
        activeControls = controls
        val builder = previewRequestBuilder ?: return
        applyControlsToBuilder(builder, isVideo)
        updateRepeatingRequest(isVideo)
    }

    fun updateFilter(filterType: Int, intensity: Float) {
        hdrRecorder?.updateFilter(filterType, intensity)
    }

    private fun applyControlsToBuilder(builder: CaptureRequest.Builder, isVideo: Boolean) {
        val lens = activeLens ?: return
        val controls = activeControls

        builder.set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO)

        // Exposure / Manual ISO & Shutter
        if (lens.supportsManualSensor && (controls.iso != null || controls.shutterSpeedNs != null)) {
            builder.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_OFF)
            val iso = (controls.iso ?: 200).let { v ->
                lens.isoRange?.clamp(v) ?: v
            }
            val shutter = (controls.shutterSpeedNs ?: 16_666_667L).let { v ->
                lens.exposureTimeRangeNs?.clamp(v) ?: v
            }
            builder.set(CaptureRequest.SENSOR_SENSITIVITY, iso)
            builder.set(CaptureRequest.SENSOR_EXPOSURE_TIME, shutter)
        } else {
            val aeMode = when (controls.flashMode) {
                FlashMode.ON -> if (isVideo) CaptureRequest.CONTROL_AE_MODE_ON else CaptureRequest.CONTROL_AE_MODE_ON_ALWAYS_FLASH
                FlashMode.AUTO -> if (isVideo) CaptureRequest.CONTROL_AE_MODE_ON else CaptureRequest.CONTROL_AE_MODE_ON_AUTO_FLASH
                else -> CaptureRequest.CONTROL_AE_MODE_ON
            }
            builder.set(CaptureRequest.CONTROL_AE_MODE, aeMode)
            val clampedEv = lens.aeCompensationRange.clamp(controls.evIndex)
            builder.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, clampedEv)
        }

        // Flash / Torch
        if (lens.hasFlash) {
            val flashMode = when {
                controls.flashMode == FlashMode.TORCH -> CaptureRequest.FLASH_MODE_TORCH
                isVideo && controls.flashMode == FlashMode.ON -> CaptureRequest.FLASH_MODE_TORCH
                controls.flashMode == FlashMode.ON -> CaptureRequest.FLASH_MODE_SINGLE
                else -> CaptureRequest.FLASH_MODE_OFF
            }
            builder.set(CaptureRequest.FLASH_MODE, flashMode)
        }

        // Focus
        if (lens.supportsManualFocus && controls.focusDistance != null) {
            builder.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_OFF)
            val clamped = controls.focusDistance.coerceIn(0f, lens.minFocusDistance)
            builder.set(CaptureRequest.LENS_FOCUS_DISTANCE, clamped)
        } else {
            builder.set(
                CaptureRequest.CONTROL_AF_MODE,
                if (isVideo) CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO
                else CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE
            )
        }

        // White Balance
        if (controls.whiteBalanceKelvin != null) {
            builder.set(CaptureRequest.CONTROL_AWB_MODE, CaptureRequest.CONTROL_AWB_MODE_OFF)
            builder.set(CaptureRequest.COLOR_CORRECTION_MODE, CaptureRequest.COLOR_CORRECTION_MODE_TRANSFORM_MATRIX)
            builder.set(CaptureRequest.COLOR_CORRECTION_GAINS, kelvinToRggb(controls.whiteBalanceKelvin))
            builder.set(
                CaptureRequest.COLOR_CORRECTION_TRANSFORM,
                ColorSpaceTransform(
                    intArrayOf(
                        1, 1, 0, 1, 0, 1,
                        0, 1, 1, 1, 0, 1,
                        0, 1, 0, 1, 1, 1
                    )
                )
            )
        } else {
            builder.set(CaptureRequest.CONTROL_AWB_MODE, CaptureRequest.CONTROL_AWB_MODE_AUTO)
        }

        // Stabilization: prefer hardware OIS exclusively so Samsung HAL doesn't drop it
        if (controls.stabilizationEnabled && lens.supportsOis) {
            builder.set(CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE, CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_ON)
            builder.set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE, CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_OFF)
            Log.d("Camera2Controller", "Stabilization active: OIS (EIS=OFF)")
        } else if (controls.stabilizationEnabled && lens.supportsEis && isVideo) {
            builder.set(CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE, CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_OFF)
            builder.set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE, CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_ON)
            Log.d("Camera2Controller", "Stabilization active: EIS (OIS=OFF)")
        } else {
            if (lens.supportsOis) {
                builder.set(CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE, CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_OFF)
            }
            builder.set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE, CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_OFF)
            Log.d("Camera2Controller", "Stabilization active: None")
        }

        // Zoom
        val clampedZoom = lens.zoomRatioRange.clamp(controls.zoomRatio)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            builder.set(CaptureRequest.CONTROL_ZOOM_RATIO, clampedZoom)
        } else {
            applyLegacyZoom(builder, clampedZoom)
        }
    }

    private fun applyLegacyZoom(builder: CaptureRequest.Builder, zoom: Float) {
        val lens = activeLens ?: return
        try {
            val chars = cameraManager.getCameraCharacteristics(lens.cameraId)
            val sensorRect = chars.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE) ?: return
            val cropW = (sensorRect.width() / zoom).toInt()
            val cropH = (sensorRect.height() / zoom).toInt()
            val left = (sensorRect.width() - cropW) / 2
            val top = (sensorRect.height() - cropH) / 2
            builder.set(CaptureRequest.SCALER_CROP_REGION, Rect(left, top, left + cropW, top + cropH))
        } catch (_: Exception) {
        }
    }

    private fun kelvinToRggb(kelvin: Int): RggbChannelVector {
        val t = kelvin.coerceIn(2300, 10000).toFloat()
        val rGain = (1.0f + (t - 5000f) / 6000f).coerceIn(0.8f, 2.2f)
        val bGain = (1.0f - (t - 5000f) / 6000f).coerceIn(0.8f, 2.2f)
        return RggbChannelVector(rGain, 1.0f, 1.0f, bGain)
    }

    private fun updateRepeatingRequest(isVideo: Boolean) {
        val session = captureSession ?: return
        val builder = previewRequestBuilder ?: return
        try {
            session.setRepeatingRequest(builder.build(), null, backgroundHandler)
        } catch (e: Exception) {
            onError(e.message ?: "Failed to update preview")
        }
    }

    fun triggerTapToFocus(normalizedX: Float, normalizedY: Float) {
        val lens = activeLens ?: return
        val session = captureSession ?: return
        val builder = previewRequestBuilder ?: return
        try {
            val chars = cameraManager.getCameraCharacteristics(lens.cameraId)
            val rect = chars.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE) ?: return
            val cx = (normalizedX.coerceIn(0f, 1f) * rect.width()).toInt()
            val cy = (normalizedY.coerceIn(0f, 1f) * rect.height()).toInt()
            val half = (minOf(rect.width(), rect.height()) * 0.08f).toInt()
            val meteringRect = MeteringRectangle(
                (cx - half).coerceAtLeast(0),
                (cy - half).coerceAtLeast(0),
                half * 2,
                half * 2,
                MeteringRectangle.METERING_WEIGHT_MAX
            )
            builder.set(CaptureRequest.CONTROL_AE_LOCK, false)
            builder.set(CaptureRequest.CONTROL_AF_REGIONS, arrayOf(meteringRect))
            builder.set(CaptureRequest.CONTROL_AE_REGIONS, arrayOf(meteringRect))
            builder.set(CaptureRequest.CONTROL_AF_TRIGGER, CaptureRequest.CONTROL_AF_TRIGGER_START)
            session.capture(builder.build(), null, backgroundHandler)
            builder.set(CaptureRequest.CONTROL_AF_TRIGGER, CaptureRequest.CONTROL_AF_TRIGGER_IDLE)
            session.setRepeatingRequest(builder.build(), null, backgroundHandler)
        } catch (_: Exception) {
        }
    }

    fun setAeAfLock(locked: Boolean, normalizedX: Float = 0.5f, normalizedY: Float = 0.5f) {
        val lens = activeLens ?: return
        val session = captureSession ?: return
        val builder = previewRequestBuilder ?: return
        try {
            if (locked) {
                val chars = cameraManager.getCameraCharacteristics(lens.cameraId)
                val rect = chars.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)
                if (rect != null) {
                    val cx = (normalizedX.coerceIn(0f, 1f) * rect.width()).toInt()
                    val cy = (normalizedY.coerceIn(0f, 1f) * rect.height()).toInt()
                    val half = (minOf(rect.width(), rect.height()) * 0.08f).toInt()
                    val meteringRect = MeteringRectangle(
                        (cx - half).coerceAtLeast(0),
                        (cy - half).coerceAtLeast(0),
                        half * 2,
                        half * 2,
                        MeteringRectangle.METERING_WEIGHT_MAX
                    )
                    builder.set(CaptureRequest.CONTROL_AF_REGIONS, arrayOf(meteringRect))
                    builder.set(CaptureRequest.CONTROL_AE_REGIONS, arrayOf(meteringRect))
                }
                builder.set(CaptureRequest.CONTROL_AE_LOCK, true)
                builder.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_OFF)
            } else {
                builder.set(CaptureRequest.CONTROL_AE_LOCK, false)
                builder.set(
                    CaptureRequest.CONTROL_AF_MODE,
                    if (isRecording) CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO
                    else CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE
                )
            }
            session.setRepeatingRequest(builder.build(), null, backgroundHandler)
        } catch (_: Exception) {
        }
    }

    fun takePhoto() {
        val device = cameraDevice ?: return
        val session = captureSession ?: return
        val reader = imageReader ?: return
        val lens = activeLens ?: return

        try {
            val captureBuilder = device.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                addTarget(reader.surface)
                applyControlsToBuilder(this, isVideo = false)
                val orientation = if (lens.lensFacing == CameraCharacteristics.LENS_FACING_FRONT) 270 else 90
                set(CaptureRequest.JPEG_ORIENTATION, orientation)
            }
            session.capture(captureBuilder.build(), null, backgroundHandler)
        } catch (e: Exception) {
            onError(e.message ?: "Photo capture failed")
        }
    }

    fun startRecording(
        params: VideoRecordingParams,
        onRecordingStarted: (String) -> Unit = {}
    ): Boolean {
        val device = cameraDevice ?: return false
        val preview = previewSurface ?: return false
        if (isRecording) return false

        return try {
            val uri = MediaStoreHelper.createVideoUri(context) ?: run {
                onError("Unable to create video file in MediaStore")
                return false
            }
            val pfd = context.contentResolver.openFileDescriptor(uri, "w") ?: run {
                MediaStoreHelper.deleteUriQuietly(context, uri)
                onError("Unable to open video output descriptor")
                return false
            }

            recordingUri = uri
            recordingPfd = pfd

            val wantsHdr = params.prefer10BitHdr &&
                params.codec == VideoCodecType.HEVC &&
                (params.supportsEncoderHdr10 || params.supportsEncoderMain10)

            var activeLabel = "${params.codec.label} 8-bit"
            val recordSurface: Surface

            if (wantsHdr) {
                var preparedHdr: HdrVideoRecorder? = null
                var hdrFailureReason: String? = null
                val orientationDegrees = try {
                    val chars = activeLens?.cameraId?.let { id ->
                        cameraManager.getCameraCharacteristics(id)
                    }
                    val sensorOrientation = chars?.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90
                    val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
                    @Suppress("DEPRECATION")
                    val displayRotationDeg = when (wm.defaultDisplay?.rotation) {
                        Surface.ROTATION_90 -> 90
                        Surface.ROTATION_180 -> 180
                        Surface.ROTATION_270 -> 270
                        else -> 0
                    }
                    val facing = chars?.get(CameraCharacteristics.LENS_FACING)
                    val computed = if (facing == CameraCharacteristics.LENS_FACING_FRONT) {
                        (sensorOrientation + displayRotationDeg) % 360
                    } else {
                        (sensorOrientation - displayRotationDeg + 360) % 360
                    }
                    Log.d("Camera2Controller", "HDR videoOrientationDegrees=$computed (sensor=$sensorOrientation, display=$displayRotationDeg)")
                    computed
                } catch (_: Exception) {
                    params.orientationHint
                }

                val hdrSurface = try {
                    val hdr = HdrVideoRecorder(
                        outputFd = pfd.fileDescriptor,
                        params = params,
                        videoOrientationDegrees = orientationDegrees,
                        onStatusUpdated = { status ->
                            onRecordingStarted(status)
                        }
                    )
                    val s = hdr.prepare()
                    preparedHdr = hdr
                    s
                } catch (e: Exception) {
                    hdrFailureReason = e.message?.take(60) ?: "encoder init failed"
                    null
                }

                if (hdrSurface != null && preparedHdr != null) {
                    hdrRecorder = preparedHdr
                    activeLabel = preparedHdr.activeProfileLabel
                    recordSurface = hdrSurface
                } else {
                    val fallbackParams = params.copy(prefer10BitHdr = false)
                    val recorder = VideoEncoderConfig.buildMediaRecorder(
                        context,
                        pfd.fileDescriptor,
                        fallbackParams
                    )
                    mediaRecorder = recorder
                    activeLabel = "HEVC 8-bit (fallback: $hdrFailureReason)"
                    recordSurface = recorder.surface
                }
            } else {
                val recorder = VideoEncoderConfig.buildMediaRecorder(context, pfd.fileDescriptor, params)
                mediaRecorder = recorder
                recordSurface = recorder.surface
            }

            val targets = listOf(preview, recordSurface)
            previewRequestBuilder = device.createCaptureRequest(CameraDevice.TEMPLATE_RECORD).apply {
                addTarget(preview)
                addTarget(recordSurface)
                applyControlsToBuilder(this, isVideo = true)
            }

            @Suppress("DEPRECATION")
            device.createCaptureSession(
                targets,
                object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(session: CameraCaptureSession) {
                        captureSession = session
                        try {
                            session.setRepeatingRequest(
                                previewRequestBuilder!!.build(),
                                null,
                                backgroundHandler
                            )
                            val activeHdr = hdrRecorder
                            if (activeHdr != null) {
                                activeHdr.start()
                            } else {
                                mediaRecorder?.start()
                            }
                            isRecording = true
                            onRecordingStarted(activeLabel)
                        } catch (e: Exception) {
                            onError(e.message ?: "Failed to start recording")
                            cleanupRecorder(deleteFile = true)
                        }
                    }

                    override fun onConfigureFailed(session: CameraCaptureSession) {
                        onError("Recording session configuration failed")
                        cleanupRecorder(deleteFile = true)
                    }
                },
                backgroundHandler
            )
            true
        } catch (e: Exception) {
            onError(e.message ?: "Unable to start video encoder")
            cleanupRecorder(deleteFile = true)
            false
        }
    }

    fun startSlowMoRecording(
        profile: SlowMoProfile,
        onRecordingStarted: (String) -> Unit = {}
    ): Boolean {
        val device = cameraDevice ?: return false
        val preview = previewSurface ?: return false
        if (isRecording) return false

        return try {
            val uri = MediaStoreHelper.createVideoUri(context) ?: run {
                onError("Unable to create slow-mo video file in MediaStore")
                return false
            }
            val pfd = context.contentResolver.openFileDescriptor(uri, "w") ?: run {
                MediaStoreHelper.deleteUriQuietly(context, uri)
                onError("Unable to open slow-mo output descriptor")
                return false
            }

            recordingUri = uri
            recordingPfd = pfd

            val orientationHint = try {
                val chars = activeLens?.cameraId?.let { id ->
                    cameraManager.getCameraCharacteristics(id)
                }
                val sensorOrientation = chars?.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90
                val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
                @Suppress("DEPRECATION")
                val displayRotationDeg = when (wm.defaultDisplay?.rotation) {
                    Surface.ROTATION_90 -> 90
                    Surface.ROTATION_180 -> 180
                    Surface.ROTATION_270 -> 270
                    else -> 0
                }
                val facing = chars?.get(CameraCharacteristics.LENS_FACING)
                if (facing == CameraCharacteristics.LENS_FACING_FRONT) {
                    (sensorOrientation + displayRotationDeg) % 360
                } else {
                    (sensorOrientation - displayRotationDeg + 360) % 360
                }
            } catch (_: Exception) {
                90
            }

            val recorder = SlowMoRecorder.buildMediaRecorder(
                context = context,
                outputFd = pfd.fileDescriptor,
                profile = profile,
                orientationHint = orientationHint
            )
            mediaRecorder = recorder
            val recordSurface = recorder.surface
            val targets = listOf(preview, recordSurface)

            @Suppress("DEPRECATION")
            device.createConstrainedHighSpeedCaptureSession(
                targets,
                object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(session: CameraCaptureSession) {
                        val hsSession = session as? CameraConstrainedHighSpeedCaptureSession ?: run {
                            onError("High-speed session unavailable")
                            cleanupRecorder(deleteFile = true)
                            return
                        }
                        captureSession = hsSession
                        try {
                            val builder = device.createCaptureRequest(CameraDevice.TEMPLATE_RECORD).apply {
                                addTarget(preview)
                                addTarget(recordSurface)
                                set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, profile.fpsRange)
                                set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO)
                            }
                            val requestList = hsSession.createHighSpeedRequestList(builder.build())
                            hsSession.setRepeatingBurst(requestList, null, backgroundHandler)
                            recorder.start()
                            isRecording = true
                            onRecordingStarted("SLOW-MO ${profile.fps}fps (${profile.slowdownMultiplier}x)")
                        } catch (e: Exception) {
                            onError(e.message ?: "Failed to start slow-mo recording")
                            cleanupRecorder(deleteFile = true)
                        }
                    }

                    override fun onConfigureFailed(session: CameraCaptureSession) {
                        onError("High-speed session configuration failed")
                        cleanupRecorder(deleteFile = true)
                    }
                },
                backgroundHandler
            )
            true
        } catch (e: Exception) {
            onError(e.message ?: "Unable to start slow-mo recorder")
            cleanupRecorder(deleteFile = true)
            false
        }
    }

    fun stopRecording() {
        if (!isRecording) return
        val savedUri = recordingUri
        try {
            captureSession?.stopRepeating()
        } catch (_: Exception) {
        }
        try {
            val activeHdr = hdrRecorder
            if (activeHdr != null) {
                activeHdr.stop()
            } else {
                mediaRecorder?.stop()
            }
        } catch (_: Exception) {
            MediaStoreHelper.deleteUriQuietly(context, savedUri)
        } finally {
            cleanupRecorder(deleteFile = false)
            if (savedUri != null) {
                MediaStoreHelper.markVideoReady(context, savedUri)
                onVideoSaved(savedUri)
            }
            if (cameraDevice != null && previewSurface != null) {
                createPreviewSession()
            }
        }
    }

    private fun cleanupRecorder(deleteFile: Boolean) {
        isRecording = false
        try {
            hdrRecorder?.release()
        } catch (_: Exception) {
        }
        hdrRecorder = null
        try {
            mediaRecorder?.reset()
            mediaRecorder?.release()
        } catch (_: Exception) {
        }
        mediaRecorder = null
        try {
            recordingPfd?.close()
        } catch (_: Exception) {
        }
        recordingPfd = null
        if (deleteFile) {
            MediaStoreHelper.deleteUriQuietly(context, recordingUri)
        }
        recordingUri = null
    }

    fun closeCamera() {
        if (isRecording) {
            stopRecording()
        }
        try {
            captureSession?.close()
        } catch (_: Exception) {
        }
        captureSession = null

        try {
            cameraDevice?.close()
        } catch (_: Exception) {
        }
        cameraDevice = null

        try {
            imageReader?.close()
        } catch (_: Exception) {
        }
        imageReader = null

        try {
            qrScanner?.release()
        } catch (_: Exception) {
        }
        qrScanner = null
    }
}
