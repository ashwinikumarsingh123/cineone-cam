package com.cineone.camera.camera

import android.media.MediaCodec
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.FileDescriptor
import java.nio.ByteBuffer
import java.util.ArrayDeque

/**
 * Lightweight circular ring buffer holding the last ~2.0 seconds of encoded video samples
 * for Motion Photo sidecar MP4 saving without overhead during video recording.
 */
class MotionPhotoRecorder(private val maxDurationUs: Long = 2_000_000L) {

    private data class Sample(
        val data: ByteArray,
        val info: MediaCodec.BufferInfo
    )

    private val ringBuffer = ArrayDeque<Sample>()
    private val lock = Any()
    private var videoFormat: MediaFormat? = null

    fun setFormat(format: MediaFormat) {
        synchronized(lock) {
            videoFormat = format
        }
    }

    fun pushSample(buffer: ByteBuffer, info: MediaCodec.BufferInfo) {
        if (info.size <= 0) return
        val bytes = ByteArray(info.size)
        buffer.position(info.offset)
        buffer.get(bytes)

        val copyInfo = MediaCodec.BufferInfo().apply {
            set(0, info.size, info.presentationTimeUs, info.flags)
        }

        synchronized(lock) {
            ringBuffer.addLast(Sample(bytes, copyInfo))
            val latestPts = info.presentationTimeUs
            while (ringBuffer.isNotEmpty() && latestPts - ringBuffer.first().info.presentationTimeUs > maxDurationUs) {
                ringBuffer.removeFirst()
            }
        }
    }

    fun flushToMp4(outputFd: FileDescriptor, orientationHint: Int = 90): Boolean {
        val snapshot: List<Sample>
        val fmt: MediaFormat?
        synchronized(lock) {
            fmt = videoFormat
            snapshot = ringBuffer.toList()
        }
        if (fmt == null || snapshot.isEmpty()) return false

        var muxer: MediaMuxer? = null
        return try {
            muxer = MediaMuxer(outputFd, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4).apply {
                setOrientationHint(orientationHint)
            }
            val trackIndex = muxer.addTrack(fmt)
            muxer.start()

            val firstPts = snapshot.first().info.presentationTimeUs
            for (sample in snapshot) {
                val buf = ByteBuffer.wrap(sample.data)
                val info = MediaCodec.BufferInfo().apply {
                    set(
                        0,
                        sample.info.size,
                        (sample.info.presentationTimeUs - firstPts).coerceAtLeast(0L),
                        sample.info.flags
                    )
                }
                muxer.writeSampleData(trackIndex, buf, info)
            }
            muxer.stop()
            true
        } catch (_: Exception) {
            false
        } finally {
            try {
                muxer?.release()
            } catch (_: Exception) {
            }
        }
    }

    fun clear() {
        synchronized(lock) {
            ringBuffer.clear()
        }
    }
}
