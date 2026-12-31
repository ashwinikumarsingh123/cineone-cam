package com.cineone.camera.camera

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import android.util.Range
import java.io.FileDescriptor

data class SlowMoProfile(
    val width: Int,
    val height: Int,
    val fps: Int,
    val fpsRange: Range<Int>
) {
    val shortRes: String
        get() = when {
            height >= 1080 || width >= 1920 -> "1080p"
            else -> "720p"
        }

    val label: String get() = "$shortRes $fps"
    val slowdownMultiplier: Int get() = (fps / 30).coerceAtLeast(1)
}

object SlowMoRecorder {

    fun buildMediaRecorder(
        context: Context,
        outputFd: FileDescriptor,
        profile: SlowMoProfile,
        orientationHint: Int
    ): MediaRecorder {
        val recorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(context)
        } else {
            @Suppress("DEPRECATION")
            MediaRecorder()
        }

        val bitrate = if (profile.width >= 1920 || profile.height >= 1080) {
            60_000_000
        } else {
            40_000_000
        }

        return try {
            recorder.apply {
                setVideoSource(MediaRecorder.VideoSource.SURFACE)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setOutputFile(outputFd)
                setVideoEncodingBitRate(bitrate)
                setVideoFrameRate(30)
                setCaptureRate(profile.fps.toDouble())
                setVideoSize(profile.width, profile.height)
                setVideoEncoder(MediaRecorder.VideoEncoder.HEVC)
                setOrientationHint(orientationHint)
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
}
