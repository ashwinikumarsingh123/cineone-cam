package com.cineone.camera.camera

import android.content.Context
import android.media.MediaCodecInfo
import android.media.MediaRecorder
import android.os.Build
import java.io.FileDescriptor

enum class VideoBitratePreset(val label: String, val bps: Int) {
    AUTO("Auto", 0),
    MBPS_15("15 Mbps", 15_000_000),
    MBPS_25("25 Mbps", 25_000_000),
    MBPS_50("50 Mbps", 50_000_000),
    MBPS_80("80 Mbps", 80_000_000),
    MBPS_100("100 Mbps", 100_000_000),
    MBPS_150("150 Mbps", 150_000_000)
}

enum class AudioBitratePreset(val label: String, val bps: Int) {
    KBPS_128("128 kbps", 128_000),
    KBPS_192("192 kbps", 192_000),
    KBPS_256("256 kbps", 256_000),
    KBPS_320("320 kbps", 320_000)
}

enum class HdrColorMode(val label: String, val shaderMode: Int) {
    HDR10_PQ("HDR10 PQ", GlHdrPipeline.MODE_BT2020_PQ),
    HLG("HLG", GlHdrPipeline.MODE_BT2020_HLG),
    CINE_LOG("CineLog", GlHdrPipeline.MODE_CINE_LOG)
}

data class VideoRecordingParams(
    val width: Int,
    val height: Int,
    val fps: Int,
    val codec: VideoCodecType,
    val bitratePreset: VideoBitratePreset,
    val audioEnabled: Boolean,
    val audioBitratePreset: AudioBitratePreset,
    val orientationHint: Int,
    val prefer10BitHdr: Boolean = false,
    val hdrColorMode: HdrColorMode = HdrColorMode.HDR10_PQ,
    val supportsEncoderHdr10: Boolean = false,
    val supportsEncoderMain10: Boolean = false,
    val filterType: Int = 0,
    val filterIntensity: Float = 0.8f,
    val aspectRatioLabel: String = "9:16",
    val hyperlapseFactor: Int = 1
)

object VideoEncoderConfig {

    fun buildMediaRecorder(
        context: Context,
        outputFd: FileDescriptor,
        params: VideoRecordingParams
    ): MediaRecorder {
        if (params.prefer10BitHdr && params.codec == VideoCodecType.HEVC) {
            val targetProfile = when {
                params.supportsEncoderHdr10 -> MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10
                params.supportsEncoderMain10 -> MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10
                else -> null
            }
            if (targetProfile != null) {
                try {
                    return createAndPrepare(
                        context = context,
                        outputFd = outputFd,
                        params = params,
                        hevcProfile = targetProfile
                    )
                } catch (_: Exception) {
                    // Gracefully fall back to standard 8-bit HEVC
                }
            }
        }

        return createAndPrepare(
            context = context,
            outputFd = outputFd,
            params = params,
            hevcProfile = null
        )
    }

    private fun createAndPrepare(
        context: Context,
        outputFd: FileDescriptor,
        params: VideoRecordingParams,
        hevcProfile: Int?
    ): MediaRecorder {
        val recorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(context)
        } else {
            @Suppress("DEPRECATION")
            MediaRecorder()
        }

        return try {
            recorder.apply {
                if (params.audioEnabled) {
                    setAudioSource(MediaRecorder.AudioSource.MIC)
                }
                setVideoSource(MediaRecorder.VideoSource.SURFACE)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setOutputFile(outputFd)

                val resolvedBitrate = if (params.bitratePreset == VideoBitratePreset.AUTO) {
                    defaultBitrateFor(params.width, params.height, params.fps)
                } else {
                    params.bitratePreset.bps
                }

                setVideoEncodingBitRate(resolvedBitrate)
                setVideoFrameRate(params.fps)
                setVideoSize(params.width, params.height)
                setVideoEncoder(mapVideoEncoder(params.codec))

                if (hevcProfile != null && params.codec == VideoCodecType.HEVC) {
                    setVideoEncodingProfileLevel(
                        hevcProfile,
                        MediaCodecInfo.CodecProfileLevel.HEVCMainTierLevel51
                    )
                }

                if (params.audioEnabled) {
                    setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                    setAudioSamplingRate(48_000)
                    setAudioEncodingBitRate(params.audioBitratePreset.bps)
                }

                setOrientationHint(params.orientationHint)
                prepare()
            }
            recorder
        } catch (e: Exception) {
            try {
                recorder.reset()
                recorder.release()
            } catch (_: Exception) {
            }
            throw e
        }
    }

    private fun mapVideoEncoder(codec: VideoCodecType): Int {
        return when (codec) {
            VideoCodecType.H264 -> MediaRecorder.VideoEncoder.H264
            VideoCodecType.HEVC -> MediaRecorder.VideoEncoder.HEVC
            VideoCodecType.AV1 -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    MediaRecorder.VideoEncoder.AV1
                } else {
                    MediaRecorder.VideoEncoder.HEVC
                }
            }
        }
    }

    fun defaultBitrateFor(width: Int, height: Int, fps: Int): Int {
        val pixels = width * height
        return when {
            pixels >= 3840 * 2160 && fps >= 60 -> 80_000_000
            pixels >= 3840 * 2160 -> 50_000_000
            fps >= 60 -> 30_000_000
            else -> 20_000_000
        }
    }

    fun formatBitrateLabel(params: VideoRecordingParams): String {
        val bps = if (params.bitratePreset == VideoBitratePreset.AUTO) {
            defaultBitrateFor(params.width, params.height, params.fps)
        } else {
            params.bitratePreset.bps
        }
        return "${bps / 1_000_000} Mbps"
    }
}
