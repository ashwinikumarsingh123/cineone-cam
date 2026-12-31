package com.cineone.camera.camera

import android.content.Context
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.params.DynamicRangeProfiles
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaRecorder
import android.os.Build
import android.util.Range
import android.util.Size

enum class VideoCodecType(val label: String, val mimeType: String) {
    H264("H.264", "video/avc"),
    HEVC("HEVC", "video/hevc"),
    AV1("AV1", "video/av01")
}

data class VideoResolution(
    val width: Int,
    val height: Int,
    val label: String,
    val supportedFps: List<Int>
) {
    val shortLabel: String get() = label
}

data class LensInfo(
    val cameraId: String,
    val lensFacing: Int,
    val displayLabel: String,
    val focalLengthMm: Float,
    val zoomEquivalent: Float,
    val hasFlash: Boolean,
    val hardwareLevel: String,
    val supportsManualSensor: Boolean,
    val supportsRaw: Boolean,
    val supportsManualFocus: Boolean,
    val isoRange: Range<Int>?,
    val exposureTimeRangeNs: Range<Long>?,
    val minFocusDistance: Float,
    val aeCompensationRange: Range<Int>,
    val aeCompensationStep: Float,
    val zoomRatioRange: Range<Float>,
    val supportsHlg10: Boolean,
    val supportsHdr10: Boolean,
    val supportsOis: Boolean,
    val supportsEis: Boolean,
    val supportedVideoResolutions: List<VideoResolution>,
    val supportedSlowMoProfiles: List<SlowMoProfile>,
    val supportedPhotoSizes: List<Size>
)

data class DeviceCapabilities(
    val rearLenses: List<LensInfo>,
    val frontLenses: List<LensInfo>,
    val availableCodecs: List<VideoCodecType>,
    val allCameraIds: List<String>,
    val hevc10BitProfiles: List<String> = emptyList(),
    val supportsEncoderMain10: Boolean = false,
    val supportsEncoderHdr10: Boolean = false
)

object CameraCapabilities {

    fun probe(context: Context): DeviceCapabilities {
        val manager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val cameraIds = try {
            manager.cameraIdList.toList()
        } catch (_: Exception) {
            emptyList()
        }

        val rearLenses = mutableListOf<LensInfo>()
        val frontLenses = mutableListOf<LensInfo>()

        val rearFocalLengths = mutableListOf<Pair<String, Float>>()
        cameraIds.forEach { id ->
            try {
                val chars = manager.getCameraCharacteristics(id)
                val facing = chars.get(CameraCharacteristics.LENS_FACING) ?: return@forEach
                val focals = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
                val focal = focals?.firstOrNull() ?: 4.0f
                if (facing == CameraCharacteristics.LENS_FACING_BACK) {
                    rearFocalLengths.add(id to focal)
                }
            } catch (_: Exception) {
            }
        }

        // Choose the most common/mid rear focal length as 1x baseline
        val baselineFocal = rearFocalLengths
            .map { it.second }
            .sorted()
            .let { list ->
                if (list.isEmpty()) 4.5f
                else if (list.size == 1) list[0]
                else list[list.size / 2]
            }

        val seenLabels = mutableSetOf<String>()

        for (id in cameraIds) {
            try {
                val chars = manager.getCameraCharacteristics(id)
                val facing = chars.get(CameraCharacteristics.LENS_FACING) ?: continue
                val info = buildLensInfo(id, chars, facing, baselineFocal)
                if (facing == CameraCharacteristics.LENS_FACING_BACK) {
                    if (seenLabels.add(info.displayLabel) || rearLenses.isEmpty()) {
                        rearLenses.add(info)
                    }
                } else if (facing == CameraCharacteristics.LENS_FACING_FRONT) {
                    frontLenses.add(info)
                }
            } catch (_: Exception) {
            }
        }

        rearLenses.sortBy { it.zoomEquivalent }

        val availableCodecs = detectVideoCodecs()
        val (hevc10BitProfiles, supportsMain10, supportsHdr10) = detectHevc10BitProfiles()

        return DeviceCapabilities(
            rearLenses = rearLenses,
            frontLenses = frontLenses,
            availableCodecs = availableCodecs,
            allCameraIds = cameraIds,
            hevc10BitProfiles = hevc10BitProfiles,
            supportsEncoderMain10 = supportsMain10,
            supportsEncoderHdr10 = supportsHdr10
        )
    }

    private fun buildLensInfo(
        cameraId: String,
        chars: CameraCharacteristics,
        facing: Int,
        baselineFocal: Float
    ): LensInfo {
        val focal = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.firstOrNull() ?: baselineFocal
        val zoomEquiv = if (facing == CameraCharacteristics.LENS_FACING_BACK && baselineFocal > 0f) {
            (focal / baselineFocal).let { ratio ->
                when {
                    ratio < 0.75f -> 0.6f
                    ratio in 0.75f..1.4f -> 1.0f
                    ratio in 1.4f..2.5f -> 2.0f
                    else -> 3.0f
                }
            }
        } else {
            1.0f
        }
        val displayLabel = when (zoomEquiv) {
            0.6f -> "0.6x"
            1.0f -> "1x"
            2.0f -> "2x"
            else -> "${zoomEquiv.toInt()}x"
        }

        val hwLevel = when (chars.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL)) {
            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY -> "LEGACY"
            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED -> "LIMITED"
            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL -> "FULL"
            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_3 -> "LEVEL_3"
            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_EXTERNAL -> "EXTERNAL"
            else -> "UNKNOWN"
        }

        val capabilities = chars.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES) ?: IntArray(0)
        val supportsManualSensor = capabilities.contains(CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR)
        val supportsRaw = capabilities.contains(CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_RAW)
        val minFocusDistance = chars.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 0f
        val supportsManualFocus = minFocusDistance > 0f

        val isoRange = chars.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)
        val exposureTimeRange = chars.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)
        val aeRange = chars.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE) ?: Range(0, 0)
        val aeStep = chars.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_STEP)?.toFloat() ?: 0.1f

        val zoomRange = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            chars.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE) ?: Range(1f, 8f)
        } else {
            val maxDigital = chars.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM) ?: 4f
            Range(1f, maxDigital.coerceAtLeast(1f))
        }

        val (supportsHlg10, supportsHdr10) = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val profiles = chars.get(CameraCharacteristics.REQUEST_AVAILABLE_DYNAMIC_RANGE_PROFILES)
            val supported = profiles?.supportedProfiles ?: emptySet()
            Pair(
                supported.contains(DynamicRangeProfiles.HLG10),
                supported.contains(DynamicRangeProfiles.HDR10)
            )
        } else {
            Pair(false, false)
        }

        val oisModes = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION) ?: IntArray(0)
        val supportsOis = oisModes.contains(CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON)
        val eisModes = chars.get(CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES) ?: IntArray(0)
        val supportsEis = eisModes.contains(CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_ON)

        val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        val fpsRanges = chars.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES) ?: emptyArray()
        val availableFps = fpsRanges
            .map { it.upper }
            .distinct()
            .filter { it in listOf(24, 30, 60) }
            .sorted()
            .ifEmpty { listOf(30) }

        val videoSizes = map?.getOutputSizes(MediaRecorder::class.java)?.toList() ?: emptyList()
        val resolutions = mutableListOf<VideoResolution>()
        val candidates = listOf(
            Triple(3840, 2160, "4K"),
            Triple(1920, 1080, "FHD"),
            Triple(1280, 720, "HD")
        )
        for ((w, h, lbl) in candidates) {
            if (videoSizes.any { it.width == w && it.height == h }) {
                resolutions.add(VideoResolution(w, h, lbl, availableFps))
            }
        }
        if (resolutions.isEmpty()) {
            resolutions.add(VideoResolution(1920, 1080, "FHD", listOf(30)))
        }

        val slowMoProfiles = mutableListOf<SlowMoProfile>()
        try {
            val hsSizes = map?.highSpeedVideoSizes.orEmpty()
            for (size in hsSizes) {
                if (size.width > 1920 || size.height > 1080) continue
                val ranges = map?.getHighSpeedVideoFpsRangesFor(size).orEmpty()
                for (range in ranges) {
                    if (range.lower == range.upper && range.upper >= 120) {
                        slowMoProfiles.add(SlowMoProfile(size.width, size.height, range.upper, range))
                    }
                }
            }
        } catch (_: Exception) {
        }
        slowMoProfiles.sortWith(compareByDescending<SlowMoProfile> { it.width * it.height }.thenBy { it.fps })

        val photoSizes = map?.getOutputSizes(ImageFormat.JPEG)
            ?.sortedByDescending { it.width * it.height }
            ?: listOf(Size(1920, 1080))

        return LensInfo(
            cameraId = cameraId,
            lensFacing = facing,
            displayLabel = displayLabel,
            focalLengthMm = focal,
            zoomEquivalent = zoomEquiv,
            hasFlash = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true,
            hardwareLevel = hwLevel,
            supportsManualSensor = supportsManualSensor,
            supportsRaw = supportsRaw,
            supportsManualFocus = supportsManualFocus,
            isoRange = isoRange,
            exposureTimeRangeNs = exposureTimeRange,
            minFocusDistance = minFocusDistance,
            aeCompensationRange = aeRange,
            aeCompensationStep = aeStep,
            zoomRatioRange = zoomRange,
            supportsHlg10 = supportsHlg10,
            supportsHdr10 = supportsHdr10,
            supportsOis = supportsOis,
            supportsEis = supportsEis,
            supportedVideoResolutions = resolutions,
            supportedSlowMoProfiles = slowMoProfiles,
            supportedPhotoSizes = photoSizes
        )
    }

    private fun detectVideoCodecs(): List<VideoCodecType> {
        val found = mutableListOf<VideoCodecType>()
        try {
            val codecList = MediaCodecList(MediaCodecList.REGULAR_CODECS)
            val infos = codecList.codecInfos.filter { it.isEncoder }
            if (hasEncoderForMime(infos, VideoCodecType.H264.mimeType)) {
                found.add(VideoCodecType.H264)
            }
            if (hasEncoderForMime(infos, VideoCodecType.HEVC.mimeType)) {
                found.add(VideoCodecType.HEVC)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
                hasHardwareEncoderForMime(infos, VideoCodecType.AV1.mimeType)
            ) {
                found.add(VideoCodecType.AV1)
            }
        } catch (_: Exception) {
        }
        if (found.isEmpty()) {
            found.add(VideoCodecType.H264)
        }
        return found
    }

    private fun hasEncoderForMime(infos: List<MediaCodecInfo>, mime: String): Boolean {
        return infos.any { info ->
            info.supportedTypes.any { it.equals(mime, ignoreCase = true) }
        }
    }

    private fun hasHardwareEncoderForMime(infos: List<MediaCodecInfo>, mime: String): Boolean {
        return infos.any { info ->
            val supportsMime = info.supportedTypes.any { it.equals(mime, ignoreCase = true) }
            if (!supportsMime) return@any false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                info.isHardwareAccelerated
            } else {
                !info.name.startsWith("OMX.google.", ignoreCase = true)
            }
        }
    }

    private fun detectHevc10BitProfiles(): Triple<List<String>, Boolean, Boolean> {
        val found = linkedSetOf<String>()
        var hasMain10 = false
        var hasHdr10 = false
        try {
            val codecList = MediaCodecList(MediaCodecList.REGULAR_CODECS)
            val hevcEncoders = codecList.codecInfos.filter { info ->
                info.isEncoder && info.supportedTypes.any {
                    it.equals(VideoCodecType.HEVC.mimeType, ignoreCase = true)
                }
            }
            for (info in hevcEncoders) {
                val caps = try {
                    info.getCapabilitiesForType(VideoCodecType.HEVC.mimeType)
                } catch (_: Exception) {
                    continue
                }
                for (pl in caps.profileLevels) {
                    when (pl.profile) {
                        MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10 -> {
                            found.add("Main10")
                            hasMain10 = true
                        }
                        MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10 -> {
                            found.add("HDR10")
                            hasHdr10 = true
                        }
                        MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10Plus -> {
                            found.add("HDR10+")
                            hasHdr10 = true
                        }
                    }
                }
            }
        } catch (_: Exception) {
        }
        return Triple(found.toList(), hasMain10, hasHdr10)
    }
}
