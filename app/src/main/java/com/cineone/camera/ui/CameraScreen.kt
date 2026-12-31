package com.cineone.camera.ui

import android.graphics.SurfaceTexture
import android.view.TextureView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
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
import com.cineone.camera.camera.MediaStoreHelper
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
import kotlinx.coroutines.delay
import java.util.Locale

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
    var focusRingPos by remember { mutableStateOf<Offset?>(null) }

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
            }
        )
    }

    // Re-open camera whenever active lens or preview surface changes
    LaunchedEffect(state.activeLens?.cameraId, previewSurface) {
        val lens = state.activeLens
        val surface = previewSurface
        if (lens != null && surface != null && surface.isValid) {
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
            isVideo = state.mode != CameraMode.PHOTO
        )
    }

    // Hide tap-to-focus ring after 3 seconds
    LaunchedEffect(focusRingPos) {
        if (focusRingPos != null) {
            delay(3000)
            focusRingPos = null
        }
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
                        surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                            override fun onSurfaceTextureAvailable(
                                surfaceTexture: SurfaceTexture,
                                width: Int,
                                height: Int
                            ) {
                                previewSurface = android.view.Surface(surfaceTexture)
                            }

                            override fun onSurfaceTextureSizeChanged(
                                surfaceTexture: SurfaceTexture,
                                width: Int,
                                height: Int
                            ) = Unit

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
                    .pointerInput(Unit) {
                        detectTapGestures { offset ->
                            focusRingPos = offset
                            val normX = offset.x / size.width.coerceAtLeast(1)
                            val normY = offset.y / size.height.coerceAtLeast(1)
                            controller.triggerTapToFocus(normX, normY)
                        }
                    }
            )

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

            // Tap-to-focus yellow ring
            focusRingPos?.let { pos ->
                Box(
                    modifier = Modifier
                        .offset { IntOffset((pos.x - 32.dp.toPx()).toInt(), (pos.y - 32.dp.toPx()).toInt()) }
                        .size(64.dp)
                        .border(2.dp, CineYellow, CircleShape)
                )
            }

            // Top Quick-Settings Bar
            TopQuickBar(
                lens = state.activeLens,
                flashMode = state.flashMode,
                selectedResolution = state.selectedResolution,
                selectedFps = state.selectedFps,
                selectedCodec = state.selectedCodec,
                isRecording = state.isRecording,
                onSettingsClick = {
                    soundPlayer.playUiClick(view)
                    viewModel.setShowSettingsSheet(true)
                },
                onFlashClick = {
                    soundPlayer.playUiClick(view)
                    viewModel.cycleFlash()
                },
                onSelectResolutionFps = { res, fps ->
                    soundPlayer.playUiClick(view)
                    viewModel.selectResolutionAndFps(res, fps)
                },
                onCodecClick = {
                    soundPlayer.playUiClick(view)
                    viewModel.cycleCodec()
                },
                onHdrClick = {
                    soundPlayer.playUiClick(view)
                    val supportsEncoder10Bit = state.capabilities?.supportsEncoderHdr10 == true ||
                        state.capabilities?.supportsEncoderMain10 == true
                    val supportsCamera2Hdr = (state.activeLens?.supportsHlg10 == true) ||
                        (state.activeLens?.supportsHdr10 == true)
                    if (supportsEncoder10Bit || supportsCamera2Hdr) {
                        val next = !state.hdr10BitEnabled
                        viewModel.setHdr10BitEnabled(next)
                        viewModel.setStatusMessage(
                            if (next) "10-bit HDR10 (HEVC Encoder) enabled"
                            else "Standard 8-bit SDR enabled"
                        )
                    } else {
                        viewModel.setStatusMessage("10-bit HDR restricted by device Camera2 firmware")
                    }
                },
                modifier = Modifier.align(Alignment.TopCenter)
            )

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
                val timerText = String.format(Locale.US, "%02d:%02d", mins, secs)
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

            // Bottom floating stack inside viewfinder: Lens pills + Pro control strip
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(bottom = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (!state.isFrontCamera) {
                    LensSelectorPills(
                        lenses = state.capabilities?.rearLenses.orEmpty(),
                        activeLens = state.activeLens,
                        onSelectLens = { lens ->
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            viewModel.selectLens(lens)
                        }
                    )
                    Spacer(modifier = Modifier.height(8.dp))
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
        }

        // Bottom Camera Deck
        BottomCameraDeck(
            mode = state.mode,
            isRecording = state.isRecording,
            onSelectMode = { mode ->
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                viewModel.setMode(mode)
            },
            onShutterClick = {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                if (state.mode == CameraMode.PHOTO) {
                    soundPlayer.playShutterClick()
                    controller.takePhoto()
                } else {
                    if (state.isRecording) {
                        soundPlayer.playStopRecording()
                        controller.stopRecording()
                        viewModel.stopRecordingState()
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
            onHdr10BitChange = { viewModel.setHdr10BitEnabled(it) },
            onSelectHdrColorMode = { viewModel.setHdrColorMode(it) }
        )
    }
}
