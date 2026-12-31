package com.cineone.camera.ui

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.net.Uri
import android.view.TextureView
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.LocalFlorist
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SlowMotionVideo
import androidx.compose.material.icons.rounded.Timelapse
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.cineone.camera.audio.CameraSoundPlayer
import com.cineone.camera.camera.Camera2Controller
import com.cineone.camera.camera.FlashMode
import com.cineone.camera.camera.MediaStoreHelper
import com.cineone.camera.camera.QrResult
import com.cineone.camera.camera.VideoEncoderConfig
import com.cineone.camera.ui.components.BottomCameraDeck
import com.cineone.camera.ui.components.LensSelectorPills
import com.cineone.camera.ui.components.ProControlStrip
import com.cineone.camera.ui.components.SettingsBottomSheet
import com.cineone.camera.ui.components.TopQuickBar
import com.cineone.camera.ui.theme.CineBlack
import com.cineone.camera.ui.theme.CineRed
import com.cineone.camera.ui.theme.CineTranslucentPill
import com.cineone.camera.ui.theme.CineWhite
import com.cineone.camera.ui.theme.CineYellow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun CameraScreen(
    viewModel: CameraViewModel,
    soundPlayer: CameraSoundPlayer
) {
    val state by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    val view = LocalView.current
    val haptics = LocalHapticFeedback.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var previewSurface by remember { mutableStateOf<android.view.Surface?>(null) }
    var previewTextureView by remember { mutableStateOf<TextureView?>(null) }
    var focusRingPos by remember { mutableStateOf<Offset?>(null) }
    var isAeAfLocked by remember { mutableStateOf(false) }
    var peakingBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var showMoreDrawer by remember { mutableStateOf(false) }

    val controller = remember {
        Camera2Controller(
            context = context,
            onPhotoSaved = { uri ->
                viewModel.setLatestMediaUri(uri)
                viewModel.setStatusMessage("Saved to DCIM/CineOne")
            },
            onVideoSaved = { uri ->
                viewModel.setLatestMediaUri(uri)
                viewModel.setStatusMessage("Video saved to DCIM/CineOne")
            },
            onError = { msg ->
                viewModel.setStatusMessage(msg)
            },
            isQrEnabled = { viewModel.uiState.value.scanQrEnabled },
            onQrDetected = { qr ->
                viewModel.setDetectedQr(qr)
            }
        )
    }

    // Re-open camera whenever active lens or preview surface changes
    LaunchedEffect(state.activeLens?.cameraId, previewSurface, state.mode) {
        val lens = state.activeLens
        val surface = previewSurface
        val tv = previewTextureView
        if (lens != null && surface != null && surface.isValid) {
            val previewSize = controller.chooseOptimalPreviewSize(
                lens = lens,
                isPhotoMode = state.mode.isPhotoMode
            )
            tv?.surfaceTexture?.setDefaultBufferSize(previewSize.width, previewSize.height)
            if (tv != null && tv.width > 0 && tv.height > 0) {
                applyCenterCropTransform(
                    textureView = tv,
                    viewWidth = tv.width,
                    viewHeight = tv.height,
                    bufferWidth = previewSize.width,
                    bufferHeight = previewSize.height
                )
            }
            controller.openCamera(lens, surface, state.activeControls)
        }
    }

    // Push live manual control updates to active Camera2 session
    LaunchedEffect(
        state.manualIso,
        state.manualShutterNs,
        state.evIndex,
        state.manualFocusDistance,
        state.manualWbKelvin,
        state.zoomRatio,
        state.flashMode,
        state.stabilizationEnabled,
        state.mode
    ) {
        controller.updateControls(
            state.activeControls,
            isVideo = state.mode.isVideoMode
        )
    }

    // Push live filter updates to GlHdrPipeline
    LaunchedEffect(state.selectedFilter, state.filterIntensity) {
        controller.updateFilter(state.selectedFilter.shaderId, state.filterIntensity)
    }

    // Hide tap-to-focus ring after 2 seconds (unless AE/AF locked)
    LaunchedEffect(focusRingPos, isAeAfLocked) {
        if (focusRingPos != null && !isAeAfLocked) {
            delay(2000)
            focusRingPos = null
        }
    }

    // Preview-only 3x3 Sobel focus peaking overlay (never burned into recorded MP4)
    LaunchedEffect(state.focusPeakingEnabled, previewTextureView) {
        if (!state.focusPeakingEnabled) {
            peakingBitmap = null
            return@LaunchedEffect
        }
        while (isActive && state.focusPeakingEnabled) {
            val tv = previewTextureView
            if (tv != null && tv.isAvailable && tv.width > 0 && tv.height > 0) {
                val sampleW = 160
                val sampleH = (160f * tv.height / tv.width).toInt().coerceIn(90, 320)
                val frame = try {
                    tv.getBitmap(sampleW, sampleH)
                } catch (_: Exception) {
                    null
                }
                if (frame != null) {
                    val edges = withContext(Dispatchers.Default) {
                        computeSobelPeakingBitmap(frame)
                    }
                    frame.recycle()
                    peakingBitmap = edges
                }
            }
            delay(90)
        }
        peakingBitmap = null
    }

    // Safe lifecycle teardown so stock Samsung Camera is never blocked
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> {
                    if (state.isRecording) {
                        controller.stopRecording()
                        viewModel.stopRecordingState()
                    }
                    controller.closeCamera()
                }
                Lifecycle.Event.ON_RESUME -> {
                    val lens = state.activeLens
                    val surface = previewSurface
                    if (lens != null && surface != null && surface.isValid) {
                        controller.openCamera(lens, surface, state.activeControls)
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            controller.closeCamera()
            controller.stopBackgroundThread()
            previewSurface?.release()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(CineBlack)
    ) {
        // Viewfinder + Floating Overlays
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(CineBlack)
        ) {
            AndroidView(
                factory = { ctx ->
                    TextureView(ctx).apply {
                        previewTextureView = this
                        surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                            override fun onSurfaceTextureAvailable(
                                surfaceTexture: SurfaceTexture,
                                width: Int,
                                height: Int
                            ) {
                                val lens = state.activeLens
                                if (lens != null) {
                                    val previewSize = controller.chooseOptimalPreviewSize(
                                        lens = lens,
                                        isPhotoMode = state.mode.isPhotoMode
                                    )
                                    surfaceTexture.setDefaultBufferSize(previewSize.width, previewSize.height)
                                    applyCenterCropTransform(this@apply, width, height, previewSize.width, previewSize.height)
                                }
                                previewSurface = android.view.Surface(surfaceTexture)
                            }

                            override fun onSurfaceTextureSizeChanged(
                                surfaceTexture: SurfaceTexture,
                                width: Int,
                                height: Int
                            ) {
                                val lens = state.activeLens
                                if (lens != null) {
                                    val previewSize = controller.chooseOptimalPreviewSize(
                                        lens = lens,
                                        isPhotoMode = state.mode.isPhotoMode
                                    )
                                    applyCenterCropTransform(this@apply, width, height, previewSize.width, previewSize.height)
                                }
                            }

                            override fun onSurfaceTextureDestroyed(surfaceTexture: SurfaceTexture): Boolean {
                                controller.closeCamera()
                                previewSurface?.release()
                                previewSurface = null
                                return true
                            }

                            override fun onSurfaceTextureUpdated(surfaceTexture: SurfaceTexture) = Unit
                        }
                    }
                },
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(state.activeLens) {
                        detectTransformGestures { _, _, zoomChange, _ ->
                            if (zoomChange != 1f) {
                                viewModel.setZoomRatio(state.zoomRatio * zoomChange)
                            }
                        }
                    }
                    .pointerInput(isAeAfLocked) {
                        detectTapGestures(
                            onTap = { offset ->
                                val normX = offset.x / size.width.coerceAtLeast(1)
                                val normY = offset.y / size.height.coerceAtLeast(1)
                                if (isAeAfLocked) {
                                    isAeAfLocked = false
                                    controller.setAeAfLock(false)
                                    focusRingPos = null
                                } else {
                                    focusRingPos = offset
                                    controller.triggerTapToFocus(normX, normY)
                                }
                            },
                            onLongPress = { offset ->
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                val normX = offset.x / size.width.coerceAtLeast(1)
                                val normY = offset.y / size.height.coerceAtLeast(1)
                                isAeAfLocked = true
                                focusRingPos = offset
                                controller.setAeAfLock(true, normX, normY)
                            }
                        )
                    }
            )

            // Preview-only Focus Peaking overlay (#FFD600 yellow edges)
            if (state.focusPeakingEnabled) {
                peakingBitmap?.let { bmp ->
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = null,
                        contentScale = ContentScale.FillBounds,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }

            // Optional 3x3 Rule-of-Thirds Grid
            if (state.gridEnabled) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val stroke = 1.5f
                    val gridColor = Color.White.copy(alpha = 0.25f)
                    drawLine(gridColor, Offset(size.width / 3f, 0f), Offset(size.width / 3f, size.height), stroke)
                    drawLine(gridColor, Offset(size.width * 2f / 3f, 0f), Offset(size.width * 2f / 3f, size.height), stroke)
                    drawLine(gridColor, Offset(0f, size.height / 3f), Offset(size.width, size.height / 3f), stroke)
                    drawLine(gridColor, Offset(0f, size.height * 2f / 3f), Offset(size.width, size.height * 2f / 3f), stroke)
                }
            }

            // Aspect ratio framing mask (keeps preview 1:1 unstretched; FULL covers entire screen)
            if (state.aspectRatio != AspectRatioMode.RATIO_FULL) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val targetHeight = when (state.aspectRatio) {
                        AspectRatioMode.RATIO_1_1 -> size.width
                        AspectRatioMode.RATIO_3_4 -> size.width * (4f / 3f)
                        AspectRatioMode.RATIO_9_16 -> size.width * (16f / 9f)
                        AspectRatioMode.RATIO_FULL -> size.height
                    }
                    val barHeight = ((size.height - targetHeight) / 2f).coerceAtLeast(0f)
                    if (barHeight > 0f) {
                        drawRect(color = Color.Black.copy(alpha = 0.85f), topLeft = Offset.Zero, size = androidx.compose.ui.geometry.Size(size.width, barHeight))
                        drawRect(color = Color.Black.copy(alpha = 0.85f), topLeft = Offset(0f, size.height - barHeight), size = androidx.compose.ui.geometry.Size(size.width, barHeight))
                    }
                }
            }

            // Tap-to-focus reticle + AE/AF Lock + vertical EV slider
            focusRingPos?.let { pos ->
                val range = state.activeLens?.aeCompensationRange
                val minEv = range?.lower ?: -6
                val maxEv = range?.upper ?: 6

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.offset {
                        IntOffset((pos.x - 32.dp.toPx()).toInt(), (pos.y - 32.dp.toPx()).toInt())
                    }
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(
                            modifier = Modifier
                                .size(64.dp)
                                .border(2.dp, CineYellow, if (isAeAfLocked) RoundedCornerShape(6.dp) else CircleShape)
                        )
                        if (isAeAfLocked) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "AE/AF LOCK",
                                color = CineBlack,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.ExtraBold,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(CineYellow)
                                    .padding(horizontal = 5.dp, vertical = 2.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.width(8.dp))

                    // Vertical EV drag slider
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(CineTranslucentPill)
                            .padding(horizontal = 4.dp, vertical = 6.dp)
                            .pointerInput(minEv, maxEv, state.evIndex) {
                                detectVerticalDragGestures { _, dragAmount ->
                                    val delta = (-dragAmount / 18f).roundToInt()
                                    if (delta != 0) {
                                        viewModel.setEvIndex((state.evIndex + delta).coerceIn(minEv, maxEv))
                                    }
                                }
                            }
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.WbSunny,
                            contentDescription = "EV",
                            tint = CineYellow,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        val evText = String.format(
                            Locale.US,
                            "%+.1f",
                            state.evIndex * (state.activeLens?.aeCompensationStep ?: 0.1f)
                        )
                        Text(
                            text = evText,
                            color = CineWhite,
                            fontSize = 9.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            // Ultra-minimal Top Status Bar (read-only badges, zero thumb-stretch buttons)
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 12.dp)
            ) {
                if (state.mode.isVideoMode) {
                    val resText = "${state.selectedResolution?.shortLabel ?: "FHD"} • ${state.selectedFps}"
                    Text(
                        text = resText,
                        color = CineWhite,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(CineTranslucentPill)
                            .padding(horizontal = 9.dp, vertical = 4.dp)
                    )
                    Text(
                        text = if (state.hdr10BitEnabled) "${state.selectedCodec.label} 10-bit" else state.selectedCodec.label,
                        color = if (state.hdr10BitEnabled) CineYellow else CineWhite,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(CineTranslucentPill)
                            .padding(horizontal = 9.dp, vertical = 4.dp)
                    )
                }
                if (state.flashMode != FlashMode.OFF) {
                    Icon(
                        imageVector = Icons.Rounded.FlashOn,
                        contentDescription = "Flash Active",
                        tint = CineYellow,
                        modifier = Modifier
                            .size(22.dp)
                            .clip(CircleShape)
                            .background(CineTranslucentPill)
                            .padding(3.dp)
                    )
                }
            }

            // Live Recording Timer Pill
            androidx.compose.animation.AnimatedVisibility(
                visible = state.isRecording,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 86.dp)
            ) {
                val mins = state.recordingSeconds / 60
                val secs = state.recordingSeconds % 60
                val timerText = if (state.mode == CameraMode.HYPERLAPSE) {
                    val outTotal = state.recordingSeconds / state.selectedHyperlapseSpeed.factor
                    val outMins = outTotal / 60
                    val outSecs = outTotal % 60
                    String.format(Locale.US, "%02d:%02d → %02d:%02d", mins, secs, outMins, outSecs)
                } else {
                    String.format(Locale.US, "%02d:%02d", mins, secs)
                }
                val bitrateText = VideoEncoderConfig.formatBitrateLabel(state.toVideoRecordingParams())
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .background(CineTranslucentPill)
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(CineRed)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "$timerText  ·  ${state.activeRecordingLabel ?: state.selectedCodec.label} · $bitrateText",
                        color = CineWhite,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            // Status toast message
            androidx.compose.animation.AnimatedVisibility(
                visible = state.statusMessage != null,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 24.dp)
            ) {
                Text(
                    text = state.statusMessage.orEmpty(),
                    color = CineWhite,
                    fontSize = 12.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(CineTranslucentPill)
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                )
            }

            // Bottom floating stack inside viewfinder: QR pill + Filter bar + Quick controls + Pro strip
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(bottom = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                val qr = state.detectedQr
                if (qr != null && !state.isRecording) {
                    val isUpi = qr is QrResult.UpiPayment
                    val pillText = when (qr) {
                        is QrResult.UpiPayment -> {
                            val parts = buildList {
                                add("Pay")
                                if (!qr.payeeName.isNullOrBlank()) add(qr.payeeName)
                                if (!qr.amount.isNullOrBlank()) add("₹${qr.amount}")
                            }
                            parts.joinToString(" · ")
                        }
                        is QrResult.WebUrl -> qr.domain
                        is QrResult.PlainText -> qr.text.take(28)
                    }
                    val pillIcon = when (qr) {
                        is QrResult.UpiPayment -> Icons.Rounded.QrCodeScanner
                        is QrResult.WebUrl -> Icons.Rounded.Link
                        is QrResult.PlainText -> Icons.Rounded.ContentCopy
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .clip(RoundedCornerShape(20.dp))
                            .background(if (isUpi) CineYellow else CineTranslucentPill)
                            .clickable {
                                soundPlayer.playUiClick(view)
                                when (qr) {
                                    is QrResult.UpiPayment -> {
                                        try {
                                            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(qr.rawUri))
                                            context.startActivity(Intent.createChooser(intent, "Pay with UPI"))
                                        } catch (_: ActivityNotFoundException) {
                                            viewModel.setStatusMessage("No UPI app installed")
                                        }
                                    }
                                    is QrResult.WebUrl -> {
                                        try {
                                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(qr.url)))
                                        } catch (_: ActivityNotFoundException) {
                                            viewModel.setStatusMessage("No browser app found")
                                        }
                                    }
                                    is QrResult.PlainText -> {
                                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                        cm.setPrimaryClip(ClipData.newPlainText("QR Code", qr.text))
                                        viewModel.setStatusMessage("Copied to clipboard")
                                    }
                                }
                            }
                            .padding(horizontal = 14.dp, vertical = 8.dp)
                    ) {
                        Icon(
                            imageVector = pillIcon,
                            contentDescription = null,
                            tint = if (isUpi) CineBlack else CineYellow,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = pillText,
                            color = if (isUpi) CineBlack else CineWhite,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                }
                if (state.showFilterBar) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 4.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(CineTranslucentPill)
                            .padding(vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        if (state.selectedFilter != CineFilter.NONE) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp)
                            ) {
                                Text(
                                    text = "${(state.filterIntensity * 100).toInt()}%",
                                    color = CineYellow,
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.width(38.dp)
                                )
                                Slider(
                                    value = state.filterIntensity,
                                    onValueChange = { viewModel.setFilterIntensity(it) },
                                    valueRange = 0f..1f,
                                    colors = SliderDefaults.colors(
                                        thumbColor = CineYellow,
                                        activeTrackColor = CineYellow,
                                        inactiveTrackColor = Color.White.copy(alpha = 0.25f)
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(24.dp)
                                )
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                        }
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp)
                        ) {
                            items(CineFilter.entries) { filter ->
                                val isSelected = filter == state.selectedFilter
                                Text(
                                    text = filter.label,
                                    color = if (isSelected) CineBlack else CineWhite,
                                    fontSize = 11.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(if (isSelected) CineYellow else Color.White.copy(alpha = 0.12f))
                                        .clickable {
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            viewModel.setSelectedFilter(filter)
                                        }
                                        .padding(horizontal = 12.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                }

                AnimatedContent(
                    targetState = state.showQuickMenu,
                    transitionSpec = { fadeIn() togetherWith fadeOut() },
                    label = "quickMenuSwitch"
                ) { expanded ->
                    if (!expanded) {
                        // Collapsed State: centered zoom pills + right-aligned 4-dot quick-menu button
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp)
                        ) {
                            if (!state.isFrontCamera) {
                                LensSelectorPills(
                                    lenses = state.capabilities?.rearLenses.orEmpty(),
                                    activeLens = state.activeLens,
                                    onSelectLens = { lens ->
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        viewModel.selectLens(lens)
                                    },
                                    modifier = Modifier.align(Alignment.Center)
                                )
                            }

                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .align(Alignment.CenterEnd)
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(CineTranslucentPill)
                                    .clickable {
                                        soundPlayer.playUiClick(view)
                                        viewModel.toggleQuickMenu()
                                    }
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Apps,
                                    contentDescription = "Quick Controls",
                                    tint = CineWhite,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    } else {
                        // Expanded State: scrollable one-handed quick-controls pill bar + X close button
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp)
                                .clip(RoundedCornerShape(24.dp))
                                .background(CineTranslucentPill)
                                .padding(horizontal = 8.dp, vertical = 6.dp)
                        ) {
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                item {
                                    QuickMenuChip(
                                        label = "Settings",
                                        active = false,
                                        onClick = {
                                            soundPlayer.playUiClick(view)
                                            viewModel.setShowSettingsSheet(true)
                                        }
                                    )
                                }
                                item {
                                    QuickMenuChip(
                                        label = "Flash: ${state.flashMode.name}",
                                        active = state.flashMode != FlashMode.OFF,
                                        onClick = {
                                            soundPlayer.playUiClick(view)
                                            viewModel.cycleFlash()
                                        }
                                    )
                                }
                                item {
                                    val res = state.selectedResolution
                                    QuickMenuChip(
                                        label = "${res?.shortLabel ?: "FHD"} ${state.selectedFps}",
                                        active = false,
                                        onClick = {
                                            soundPlayer.playUiClick(view)
                                            val list = state.activeLens?.supportedVideoResolutions.orEmpty()
                                            if (list.isNotEmpty()) {
                                                val idx = list.indexOfFirst { it.label == res?.label }.coerceAtLeast(0)
                                                val nextRes = list[(idx + 1) % list.size]
                                                val nextFps = nextRes.supportedFps.firstOrNull { it == state.selectedFps }
                                                    ?: nextRes.supportedFps.firstOrNull()
                                                    ?: 30
                                                viewModel.selectResolutionAndFps(nextRes, nextFps)
                                            }
                                        }
                                    )
                                }
                                item {
                                    QuickMenuChip(
                                        label = state.aspectRatio.label,
                                        active = state.aspectRatio != AspectRatioMode.RATIO_9_16,
                                        onClick = {
                                            soundPlayer.playUiClick(view)
                                            viewModel.cycleAspectRatio()
                                        }
                                    )
                                }
                                item {
                                    QuickMenuChip(
                                        label = if (state.hdr10BitEnabled) "10-bit HDR10" else "8-bit SDR",
                                        active = state.hdr10BitEnabled,
                                        onClick = {
                                            soundPlayer.playUiClick(view)
                                            val supported = state.capabilities?.supportsEncoderHdr10 == true ||
                                                state.capabilities?.supportsEncoderMain10 == true
                                            if (supported) {
                                                viewModel.setHdr10BitEnabled(!state.hdr10BitEnabled)
                                            } else {
                                                viewModel.setStatusMessage("10-bit HDR not supported by encoder")
                                            }
                                        }
                                    )
                                }
                                item {
                                    QuickMenuChip(
                                        label = state.selectedCodec.label,
                                        active = false,
                                        onClick = {
                                            soundPlayer.playUiClick(view)
                                            viewModel.cycleCodec()
                                        }
                                    )
                                }
                                if (state.mode == CameraMode.PHOTO) {
                                    item {
                                        QuickMenuChip(
                                            label = "Motion",
                                            active = state.motionPhotoEnabled,
                                            onClick = {
                                                soundPlayer.playUiClick(view)
                                                viewModel.setMotionPhotoEnabled(!state.motionPhotoEnabled)
                                            }
                                        )
                                    }
                                }
                                item {
                                    QuickMenuChip(
                                        label = "Filters",
                                        active = state.showFilterBar || state.selectedFilter != CineFilter.NONE,
                                        onClick = {
                                            soundPlayer.playUiClick(view)
                                            viewModel.toggleFilterBar()
                                        }
                                    )
                                }
                                item {
                                    QuickMenuChip(
                                        label = "Peaking",
                                        active = state.focusPeakingEnabled,
                                        onClick = {
                                            soundPlayer.playUiClick(view)
                                            viewModel.setFocusPeakingEnabled(!state.focusPeakingEnabled)
                                        }
                                    )
                                }
                                item {
                                    QuickMenuChip(
                                        label = "Stabilize",
                                        active = state.stabilizationEnabled,
                                        onClick = {
                                            soundPlayer.playUiClick(view)
                                            viewModel.setStabilizationEnabled(!state.stabilizationEnabled)
                                        }
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.width(6.dp))
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.16f))
                                    .clickable {
                                        soundPlayer.playUiClick(view)
                                        viewModel.toggleQuickMenu()
                                    }
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Close Quick Menu",
                                    tint = CineWhite,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))

                if (state.mode == CameraMode.HYPERLAPSE) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(18.dp))
                            .background(CineTranslucentPill)
                            .padding(horizontal = 8.dp, vertical = 5.dp)
                    ) {
                        HyperlapseSpeed.entries.forEach { speed ->
                            val selected = speed == state.selectedHyperlapseSpeed
                            Text(
                                text = speed.label,
                                color = if (selected) CineBlack else CineWhite,
                                fontSize = 11.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (selected) CineYellow else Color.Transparent)
                                    .clickable(enabled = !state.isRecording) {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        viewModel.setHyperlapseSpeed(speed)
                                    }
                                    .padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                }

                if (state.mode == CameraMode.SLOW_MOTION) {
                    val profiles = state.activeLens?.supportedSlowMoProfiles.orEmpty()
                    if (profiles.isEmpty()) {
                        Text(
                            text = "High-speed video not supported on this lens",
                            color = CineWhite,
                            fontSize = 11.sp,
                            modifier = Modifier
                                .clip(RoundedCornerShape(14.dp))
                                .background(CineTranslucentPill)
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    } else {
                        val activeProfile = state.selectedSlowMoProfile ?: profiles.first()
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(18.dp))
                                .background(CineTranslucentPill)
                                .padding(horizontal = 8.dp, vertical = 5.dp)
                        ) {
                            items(profiles) { profile ->
                                val selected = profile == activeProfile
                                Text(
                                    text = "${profile.label} (${profile.slowdownMultiplier}x)",
                                    color = if (selected) CineBlack else CineWhite,
                                    fontSize = 11.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(if (selected) CineYellow else Color.Transparent)
                                        .clickable(enabled = !state.isRecording) {
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            viewModel.setSlowMoProfile(profile)
                                        }
                                        .padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                }

                if (state.mode == CameraMode.MACRO) {
                    Text(
                        text = "Macro • Move close",
                        color = CineBlack,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(CineYellow)
                            .padding(horizontal = 12.dp, vertical = 5.dp)
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                }

                if (state.mode == CameraMode.NIGHT) {
                    Text(
                        text = "Night • Hold steady",
                        color = CineWhite,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(CineTranslucentPill)
                            .padding(horizontal = 12.dp, vertical = 5.dp)
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                }

                if (state.mode == CameraMode.PORTRAIT) {
                    val fStop = 8.0f - (state.portraitBlurLevel * 6.6f)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(CineTranslucentPill)
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = String.format(Locale.US, "f/%.1f", fStop),
                            color = CineYellow,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.width(42.dp)
                        )
                        Slider(
                            value = state.portraitBlurLevel,
                            onValueChange = { viewModel.setPortraitBlurLevel(it) },
                            valueRange = 0f..1f,
                            colors = SliderDefaults.colors(
                                thumbColor = CineYellow,
                                activeTrackColor = CineYellow,
                                inactiveTrackColor = Color.White.copy(alpha = 0.25f)
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .height(24.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                }

                if (state.mode == CameraMode.PRO_VIDEO) {
                    ProControlStrip(
                        lens = state.activeLens,
                        activeTab = state.activeProTab,
                        manualIso = state.manualIso,
                        manualShutterNs = state.manualShutterNs,
                        evIndex = state.evIndex,
                        manualFocusDistance = state.manualFocusDistance,
                        manualWbKelvin = state.manualWbKelvin,
                        onSelectTab = { viewModel.selectProTab(it) },
                        onIsoChange = { viewModel.setManualIso(it) },
                        onShutterChange = { viewModel.setManualShutterNs(it) },
                        onEvChange = { viewModel.setEvIndex(it) },
                        onFocusChange = { viewModel.setManualFocusDistance(it) },
                        onWbChange = { viewModel.setManualWbKelvin(it) }
                    )
                }
            }
            // One UI-style MORE drawer floating above the bottom mode dock
            androidx.compose.animation.AnimatedVisibility(
                visible = showMoreDrawer && !state.isRecording,
                enter = slideInVertically { it / 2 } + fadeIn(),
                exit = slideOutVertically { it / 2 } + fadeOut(),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                Row(
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(28.dp))
                        .background(Color(0xE6141416))
                        .border(1.dp, Color(0x1FFFFFFF), RoundedCornerShape(28.dp))
                        .padding(horizontal = 12.dp, vertical = 18.dp)
                ) {
                    MoreModeTile(
                        label = "Night",
                        icon = Icons.Rounded.Bedtime,
                        selected = state.mode == CameraMode.NIGHT,
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            viewModel.setMode(CameraMode.NIGHT)
                            showMoreDrawer = false
                        }
                    )
                    MoreModeTile(
                        label = "Macro",
                        icon = Icons.Rounded.LocalFlorist,
                        selected = state.mode == CameraMode.MACRO,
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            viewModel.setMode(CameraMode.MACRO)
                            showMoreDrawer = false
                        }
                    )
                    MoreModeTile(
                        label = "Slow Mo",
                        icon = Icons.Rounded.SlowMotionVideo,
                        selected = state.mode == CameraMode.SLOW_MOTION,
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            viewModel.setMode(CameraMode.SLOW_MOTION)
                            showMoreDrawer = false
                        }
                    )
                    MoreModeTile(
                        label = "Hyperlapse",
                        icon = Icons.Rounded.Timelapse,
                        selected = state.mode == CameraMode.HYPERLAPSE,
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            viewModel.setMode(CameraMode.HYPERLAPSE)
                            showMoreDrawer = false
                        }
                    )
                }
            }
        }

        // Bottom Camera Deck
        BottomCameraDeck(
            mode = state.mode,
            isRecording = state.isRecording,
            showMoreDrawer = showMoreDrawer,
            onSelectMode = { mode ->
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                showMoreDrawer = false
                viewModel.setMode(mode)
            },
            onToggleMore = {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                showMoreDrawer = !showMoreDrawer
            },
            onShutterClick = {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                if (state.mode.isPhotoMode) {
                    soundPlayer.playShutterClick()
                    controller.takePhoto()
                } else {
                    if (state.isRecording) {
                        soundPlayer.playStopRecording()
                        controller.stopRecording()
                        viewModel.stopRecordingState()
                    } else if (state.mode == CameraMode.SLOW_MOTION) {
                        val profiles = state.activeLens?.supportedSlowMoProfiles.orEmpty()
                        val profile = state.selectedSlowMoProfile ?: profiles.firstOrNull()
                        if (profile != null) {
                            soundPlayer.playStartRecording()
                            val started = controller.startSlowMoRecording(
                                profile = profile,
                                onRecordingStarted = { label ->
                                    viewModel.setActiveRecordingLabel(label)
                                }
                            )
                            if (started) {
                                viewModel.startRecordingState()
                            }
                        } else {
                            viewModel.setStatusMessage("High-speed video not supported on this lens")
                        }
                    } else {
                        soundPlayer.playStartRecording()
                        val started = controller.startRecording(
                            params = state.toVideoRecordingParams(),
                            onRecordingStarted = { label ->
                                viewModel.setActiveRecordingLabel(label)
                            }
                        )
                        if (started) {
                            viewModel.startRecordingState()
                        }
                    }
                }
            },
            onGalleryClick = {
                soundPlayer.playUiClick(view)
                MediaStoreHelper.openGallery(context, state.latestMediaUri)
            },
            onFlipClick = {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                soundPlayer.playUiClick(view)
                viewModel.flipCamera()
            }
        )
    }

    if (state.showSettingsSheet) {
        SettingsBottomSheet(
            state = state,
            onDismiss = { viewModel.setShowSettingsSheet(false) },
            onSelectCodec = { viewModel.selectCodec(it) },
            onSelectBitrate = { viewModel.setVideoBitrate(it) },
            onAudioEnabledChange = { viewModel.setAudioEnabled(it) },
            onSelectAudioBitrate = { viewModel.setAudioBitrate(it) },
            onStabilizationChange = { viewModel.setStabilizationEnabled(it) },
            onGridChange = { viewModel.setGridEnabled(it) },
            onFocusPeakingChange = { viewModel.setFocusPeakingEnabled(it) },
            onScanQrChange = { viewModel.setScanQrEnabled(it) },
            onHdr10BitChange = { viewModel.setHdr10BitEnabled(it) },
            onSelectHdrColorMode = { viewModel.setHdrColorMode(it) },
            onKeepModeChange = { viewModel.setKeepMode(it) },
            onKeepFiltersChange = { viewModel.setKeepFilters(it) },
            onKeepHdrCodecChange = { viewModel.setKeepHdrCodec(it) },
            onKeepGridStabChange = { viewModel.setKeepGridStab(it) }
        )
    }
}

@Composable
private fun QuickMenuChip(
    label: String,
    active: Boolean,
    onClick: () -> Unit
) {
    Text(
        text = label,
        color = if (active) CineBlack else CineWhite,
        fontSize = 11.sp,
        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .background(if (active) CineYellow else Color.White.copy(alpha = 0.14f))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp)
    )
}

@Composable
private fun MoreModeTile(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.clickable(onClick = onClick)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(52.dp)
                .clip(CircleShape)
                .background(if (selected) Color(0x28FFD600) else Color(0xFF1F1F23))
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (selected) CineYellow else CineWhite,
                modifier = Modifier.size(24.dp)
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = label,
            color = if (selected) CineYellow else CineWhite,
            fontSize = 11.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            softWrap = false
        )
    }
}

private fun computeSobelPeakingBitmap(src: Bitmap): Bitmap {
    val w = src.width
    val h = src.height
    val pixels = IntArray(w * h)
    src.getPixels(pixels, 0, w, 0, 0, w, h)

    val luma = IntArray(w * h)
    for (i in pixels.indices) {
        val p = pixels[i]
        val r = (p shr 16) and 0xFF
        val g = (p shr 8) and 0xFF
        val b = p and 0xFF
        luma[i] = (r * 77 + g * 150 + b * 29) shr 8
    }

    val outPixels = IntArray(w * h)
    val peakColor = 0xCCFFD600.toInt()
    val threshold = 110

    for (y in 1 until h - 1) {
        val row = y * w
        for (x in 1 until w - 1) {
            val idx = row + x
            val gx = -luma[idx - w - 1] + luma[idx - w + 1] -
                2 * luma[idx - 1] + 2 * luma[idx + 1] -
                luma[idx + w - 1] + luma[idx + w + 1]
            val gy = -luma[idx - w - 1] - 2 * luma[idx - w] - luma[idx - w + 1] +
                luma[idx + w - 1] + 2 * luma[idx + w] + luma[idx + w + 1]
            if (abs(gx) + abs(gy) > threshold) {
                outPixels[idx] = peakColor
            }
        }
    }

    return Bitmap.createBitmap(outPixels, w, h, Bitmap.Config.ARGB_8888)
}

private fun applyCenterCropTransform(
    textureView: TextureView,
    viewWidth: Int,
    viewHeight: Int,
    bufferWidth: Int,
    bufferHeight: Int
) {
    if (viewWidth <= 0 || viewHeight <= 0 || bufferWidth <= 0 || bufferHeight <= 0) return

    // In portrait UI, swap landscape Camera2 buffer dimensions to match portrait orientation
    val rotatedBufW = minOf(bufferWidth, bufferHeight).toFloat()
    val rotatedBufH = maxOf(bufferWidth, bufferHeight).toFloat()

    val viewAspect = viewWidth.toFloat() / viewHeight.toFloat()
    val bufAspect = rotatedBufW / rotatedBufH

    val scaleX: Float
    val scaleY: Float
    if (viewAspect > bufAspect) {
        scaleX = 1f
        scaleY = viewAspect / bufAspect
    } else {
        scaleX = bufAspect / viewAspect
        scaleY = 1f
    }

    val matrix = Matrix()
    matrix.setScale(scaleX, scaleY, viewWidth / 2f, viewHeight / 2f)
    textureView.setTransform(matrix)
}
