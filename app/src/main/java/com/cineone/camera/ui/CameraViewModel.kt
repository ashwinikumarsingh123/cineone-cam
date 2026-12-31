package com.cineone.camera.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.cineone.camera.camera.AudioBitratePreset
import com.cineone.camera.camera.CameraCapabilities
import com.cineone.camera.camera.DeviceCapabilities
import com.cineone.camera.camera.FlashMode
import com.cineone.camera.camera.HdrColorMode
import com.cineone.camera.camera.LensInfo
import com.cineone.camera.camera.ManualCameraControls
import com.cineone.camera.camera.MediaStoreHelper
import com.cineone.camera.camera.VideoBitratePreset
import com.cineone.camera.camera.VideoCodecType
import com.cineone.camera.camera.VideoRecordingParams
import com.cineone.camera.camera.VideoResolution
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class CameraMode(val label: String) {
    PHOTO("PHOTO"),
    VIDEO("VIDEO"),
    PRO_VIDEO("PRO VIDEO")
}

enum class ProTab(val label: String) {
    ISO("ISO"),
    SPEED("SPEED"),
    EV("EV"),
    FOCUS("FOCUS"),
    WB("WB")
}

enum class CineFilter(val shaderId: Int, val label: String) {
    NONE(0, "Original"),
    CINE_TEAL_ORANGE(1, "Teal & Orange"),
    FILM_WARM(2, "Warm Film"),
    NOIR_BW(3, "Noir B&W"),
    MOODY_GREEN(4, "Moody"),
    VIVID_HDR(5, "Vivid")
}

data class CameraUiState(
    val capabilities: DeviceCapabilities? = null,
    val isFrontCamera: Boolean = false,
    val activeLens: LensInfo? = null,
    val mode: CameraMode = CameraMode.VIDEO,
    val isRecording: Boolean = false,
    val recordingSeconds: Int = 0,
    val activeRecordingLabel: String? = null,
    val flashMode: FlashMode = FlashMode.OFF,
    val selectedResolution: VideoResolution? = null,
    val selectedFps: Int = 30,
    val selectedCodec: VideoCodecType = VideoCodecType.HEVC,
    val videoBitrate: VideoBitratePreset = VideoBitratePreset.MBPS_50,
    val audioEnabled: Boolean = true,
    val audioBitrate: AudioBitratePreset = AudioBitratePreset.KBPS_256,
    val stabilizationEnabled: Boolean = true,
    val gridEnabled: Boolean = true,
    val focusPeakingEnabled: Boolean = false,
    val hdr10BitEnabled: Boolean = false,
    val hdrColorMode: HdrColorMode = HdrColorMode.HDR10_PQ,
    val selectedFilter: CineFilter = CineFilter.NONE,
    val filterIntensity: Float = 0.8f,
    val showFilterBar: Boolean = false,
    val zoomRatio: Float = 1f,
    val manualIso: Int? = null,
    val manualShutterNs: Long? = null,
    val evIndex: Int = 0,
    val manualFocusDistance: Float? = null,
    val manualWbKelvin: Int? = null,
    val activeProTab: ProTab? = null,
    val showSettingsSheet: Boolean = false,
    val showHdrTooltip: Boolean = false,
    val latestMediaUri: Uri? = null,
    val statusMessage: String? = null
) {
    val activeControls: ManualCameraControls
        get() = ManualCameraControls(
            iso = if (mode == CameraMode.PRO_VIDEO) manualIso else null,
            shutterSpeedNs = if (mode == CameraMode.PRO_VIDEO) manualShutterNs else null,
            evIndex = evIndex,
            focusDistance = if (mode == CameraMode.PRO_VIDEO) manualFocusDistance else null,
            whiteBalanceKelvin = if (mode == CameraMode.PRO_VIDEO) manualWbKelvin else null,
            zoomRatio = zoomRatio,
            flashMode = flashMode,
            stabilizationEnabled = stabilizationEnabled
        )

    fun toVideoRecordingParams(orientationHint: Int = 90): VideoRecordingParams {
        val res = selectedResolution ?: VideoResolution(1920, 1080, "FHD", listOf(30))
        return VideoRecordingParams(
            width = res.width,
            height = res.height,
            fps = selectedFps,
            codec = selectedCodec,
            bitratePreset = videoBitrate,
            audioEnabled = audioEnabled,
            audioBitratePreset = audioBitrate,
            orientationHint = orientationHint,
            prefer10BitHdr = hdr10BitEnabled,
            hdrColorMode = hdrColorMode,
            supportsEncoderHdr10 = capabilities?.supportsEncoderHdr10 == true,
            supportsEncoderMain10 = capabilities?.supportsEncoderMain10 == true,
            filterType = selectedFilter.shaderId,
            filterIntensity = filterIntensity
        )
    }
}

class CameraViewModel(application: Application) : AndroidViewModel(application) {
    private val _uiState = MutableStateFlow(CameraUiState())
    val uiState: StateFlow<CameraUiState> = _uiState.asStateFlow()

    private var timerJob: Job? = null

    init {
        val caps = CameraCapabilities.probe(application)
        val defaultLens = caps.rearLenses.firstOrNull { it.displayLabel == "1x" }
            ?: caps.rearLenses.firstOrNull()
            ?: caps.frontLenses.firstOrNull()
        val defaultCodec = if (caps.availableCodecs.contains(VideoCodecType.HEVC)) {
            VideoCodecType.HEVC
        } else {
            caps.availableCodecs.firstOrNull() ?: VideoCodecType.H264
        }
        val defaultRes = defaultLens?.supportedVideoResolutions?.firstOrNull()
        val defaultFps = defaultRes?.supportedFps?.firstOrNull { it == 30 }
            ?: defaultRes?.supportedFps?.firstOrNull()
            ?: 30

        _uiState.update {
            it.copy(
                capabilities = caps,
                activeLens = defaultLens,
                selectedCodec = defaultCodec,
                selectedResolution = defaultRes,
                selectedFps = defaultFps,
                latestMediaUri = MediaStoreHelper.getLatestMediaUri(application)
            )
        }
    }

    fun setMode(mode: CameraMode) {
        if (_uiState.value.isRecording) return
        _uiState.update {
            it.copy(
                mode = mode,
                activeProTab = if (mode == CameraMode.PRO_VIDEO) it.activeProTab else null
            )
        }
    }

    fun selectLens(lens: LensInfo) {
        if (_uiState.value.isRecording) return
        val res = lens.supportedVideoResolutions.firstOrNull {
            it.label == _uiState.value.selectedResolution?.label
        } ?: lens.supportedVideoResolutions.firstOrNull()
        val fps = res?.supportedFps?.firstOrNull { it == _uiState.value.selectedFps }
            ?: res?.supportedFps?.firstOrNull()
            ?: 30
        _uiState.update {
            it.copy(
                activeLens = lens,
                isFrontCamera = lens == it.capabilities?.frontLenses?.firstOrNull(),
                selectedResolution = res,
                selectedFps = fps,
                zoomRatio = 1f,
                manualIso = null,
                manualShutterNs = null,
                manualFocusDistance = null,
                evIndex = 0
            )
        }
    }

    fun flipCamera() {
        if (_uiState.value.isRecording) return
        val caps = _uiState.value.capabilities ?: return
        val targetFront = !_uiState.value.isFrontCamera
        val nextLens = if (targetFront) {
            caps.frontLenses.firstOrNull()
        } else {
            caps.rearLenses.firstOrNull { it.displayLabel == "1x" } ?: caps.rearLenses.firstOrNull()
        } ?: return
        _uiState.update {
            it.copy(
                isFrontCamera = targetFront,
                activeLens = nextLens,
                selectedResolution = nextLens.supportedVideoResolutions.firstOrNull(),
                selectedFps = nextLens.supportedVideoResolutions.firstOrNull()?.supportedFps?.firstOrNull { f -> f == 30 } ?: 30,
                zoomRatio = 1f,
                flashMode = FlashMode.OFF
            )
        }
    }

    fun cycleFlash() {
        _uiState.update { state ->
            val next = if (state.mode == CameraMode.PHOTO) {
                when (state.flashMode) {
                    FlashMode.OFF -> FlashMode.ON
                    FlashMode.ON -> FlashMode.AUTO
                    else -> FlashMode.OFF
                }
            } else {
                when (state.flashMode) {
                    FlashMode.OFF -> FlashMode.TORCH
                    else -> FlashMode.OFF
                }
            }
            state.copy(flashMode = next)
        }
    }

    fun cycleCodec() {
        val available = _uiState.value.capabilities?.availableCodecs ?: return
        if (available.size <= 1) return
        _uiState.update { state ->
            val idx = available.indexOf(state.selectedCodec)
            val next = available[(idx + 1) % available.size]
            state.copy(selectedCodec = next)
        }
    }

    fun selectCodec(codec: VideoCodecType) {
        _uiState.update { it.copy(selectedCodec = codec) }
    }

    fun selectResolutionAndFps(res: VideoResolution, fps: Int) {
        _uiState.update { it.copy(selectedResolution = res, selectedFps = fps) }
    }

    fun setVideoBitrate(preset: VideoBitratePreset) {
        _uiState.update { it.copy(videoBitrate = preset) }
    }

    fun setAudioEnabled(enabled: Boolean) {
        _uiState.update { it.copy(audioEnabled = enabled) }
    }

    fun setAudioBitrate(preset: AudioBitratePreset) {
        _uiState.update { it.copy(audioBitrate = preset) }
    }

    fun setStabilizationEnabled(enabled: Boolean) {
        _uiState.update { it.copy(stabilizationEnabled = enabled) }
    }

    fun setGridEnabled(enabled: Boolean) {
        _uiState.update { it.copy(gridEnabled = enabled) }
    }

    fun setFocusPeakingEnabled(enabled: Boolean) {
        _uiState.update { it.copy(focusPeakingEnabled = enabled) }
    }

    fun setHdr10BitEnabled(enabled: Boolean) {
        _uiState.update { it.copy(hdr10BitEnabled = enabled) }
    }

    fun setHdrColorMode(mode: HdrColorMode) {
        _uiState.update { it.copy(hdrColorMode = mode) }
    }

    fun setSelectedFilter(filter: CineFilter) {
        _uiState.update { it.copy(selectedFilter = filter) }
    }

    fun setFilterIntensity(intensity: Float) {
        _uiState.update { it.copy(filterIntensity = intensity.coerceIn(0f, 1f)) }
    }

    fun toggleFilterBar() {
        _uiState.update { it.copy(showFilterBar = !it.showFilterBar) }
    }

    fun setZoomRatio(zoom: Float) {
        val range = _uiState.value.activeLens?.zoomRatioRange ?: return
        _uiState.update { it.copy(zoomRatio = zoom.coerceIn(range.lower, range.upper)) }
    }

    fun selectProTab(tab: ProTab) {
        _uiState.update { it.copy(activeProTab = if (it.activeProTab == tab) null else tab) }
    }

    fun setManualIso(iso: Int?) {
        _uiState.update { it.copy(manualIso = iso) }
    }

    fun setManualShutterNs(ns: Long?) {
        _uiState.update { it.copy(manualShutterNs = ns) }
    }

    fun setEvIndex(ev: Int) {
        val range = _uiState.value.activeLens?.aeCompensationRange ?: return
        _uiState.update { it.copy(evIndex = ev.coerceIn(range.lower, range.upper)) }
    }

    fun setManualFocusDistance(dist: Float?) {
        _uiState.update { it.copy(manualFocusDistance = dist) }
    }

    fun setManualWbKelvin(kelvin: Int?) {
        _uiState.update { it.copy(manualWbKelvin = kelvin) }
    }

    fun setShowSettingsSheet(show: Boolean) {
        _uiState.update { it.copy(showSettingsSheet = show) }
    }

    fun setShowHdrTooltip(show: Boolean) {
        _uiState.update { it.copy(showHdrTooltip = show) }
    }

    fun setLatestMediaUri(uri: Uri) {
        _uiState.update { it.copy(latestMediaUri = uri) }
    }

    fun setStatusMessage(msg: String?) {
        _uiState.update { it.copy(statusMessage = msg) }
        if (msg != null) {
            viewModelScope.launch {
                delay(2800)
                _uiState.update { if (it.statusMessage == msg) it.copy(statusMessage = null) else it }
            }
        }
    }

    fun startRecordingState(label: String? = null) {
        _uiState.update {
            it.copy(
                isRecording = true,
                recordingSeconds = 0,
                activeRecordingLabel = label
            )
        }
        timerJob?.cancel()
        timerJob = viewModelScope.launch {
            while (true) {
                delay(1000)
                _uiState.update { it.copy(recordingSeconds = it.recordingSeconds + 1) }
            }
        }
    }

    fun setActiveRecordingLabel(label: String) {
        _uiState.update { it.copy(activeRecordingLabel = label) }
    }

    fun stopRecordingState() {
        timerJob?.cancel()
        timerJob = null
        _uiState.update {
            it.copy(
                isRecording = false,
                recordingSeconds = 0,
                activeRecordingLabel = null
            )
        }
    }

    override fun onCleared() {
        timerJob?.cancel()
        super.onCleared()
    }
}
