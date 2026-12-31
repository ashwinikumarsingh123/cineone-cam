package com.cineone.camera.camera

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaRecorder
import android.os.Build
import android.view.Surface
import java.io.FileDescriptor
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

class HdrVideoRecorder(
    private val outputFd: FileDescriptor,
    private val params: VideoRecordingParams
) {
    private var videoEncoder: MediaCodec? = null
    private var audioEncoder: MediaCodec? = null
    private var audioRecord: AudioRecord? = null
    private var muxer: MediaMuxer? = null

    private var inputSurface: Surface? = null
    private var videoTrackIndex = -1
    private var audioTrackIndex = -1
    private var muxerStarted = false
    private val muxerLock = Any()

    private val isRunning = AtomicBoolean(false)
    private var videoThread: Thread? = null
    private var audioThread: Thread? = null

    var activeProfileLabel: String = "HEVC 10-bit"
        private set

    fun prepare(): Surface {
        val bitrate = if (params.bitratePreset == VideoBitratePreset.AUTO) {
            VideoEncoderConfig.defaultBitrateFor(params.width, params.height, params.fps)
        } else {
            params.bitratePreset.bps
        }

        val candidates = buildList {
            if (params.supportsEncoderHdr10) {
                add(
                    Triple(
                        MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10,
                        MediaFormat.COLOR_TRANSFER_ST2084,
                        "HEVC 10-bit HDR10"
                    )
                )
            }
            if (params.supportsEncoderMain10 || params.supportsEncoderHdr10) {
                add(
                    Triple(
                        MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10,
                        MediaFormat.COLOR_TRANSFER_HLG,
                        "HEVC 10-bit HLG"
                    )
                )
            }
        }

        var lastError: Exception? = null
        var configuredCodec: MediaCodec? = null

        for ((profile, transfer, label) in candidates) {
            var codec: MediaCodec? = null
            try {
                codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_HEVC)
                val level = if (params.width >= 3840 && params.fps <= 30) {
                    MediaCodecInfo.CodecProfileLevel.HEVCMainTierLevel5
                } else {
                    MediaCodecInfo.CodecProfileLevel.HEVCMainTierLevel51
                }
                val format = MediaFormat.createVideoFormat(
                    MediaFormat.MIMETYPE_VIDEO_HEVC,
                    params.width,
                    params.height
                ).apply {
                    setInteger(
                        MediaFormat.KEY_COLOR_FORMAT,
                        MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface
                    )
                    setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
                    setInteger(MediaFormat.KEY_FRAME_RATE, params.fps)
                    setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
                    setInteger(MediaFormat.KEY_PROFILE, profile)
                    setInteger(MediaFormat.KEY_LEVEL, level)
                    setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT2020)
                    setInteger(MediaFormat.KEY_COLOR_TRANSFER, transfer)
                    setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED)
                }

                codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                inputSurface = codec.createInputSurface()
                codec.start()
                configuredCodec = codec
                activeProfileLabel = label
                break
            } catch (e: Exception) {
                lastError = e
                try {
                    codec?.release()
                } catch (_: Exception) {
                }
            }
        }

        if (configuredCodec == null || inputSurface == null) {
            throw lastError ?: IllegalStateException("No 10-bit HEVC encoder profile accepted")
        }

        videoEncoder = configuredCodec
        muxer = MediaMuxer(outputFd, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4).apply {
            setOrientationHint(params.orientationHint)
        }

        if (params.audioEnabled) {
            prepareAudio()
        }

        return inputSurface!!
    }

    @SuppressLint("MissingPermission")
    private fun prepareAudio() {
        val sampleRate = 48_000
        val channelConfig = AudioFormat.CHANNEL_IN_STEREO
        val encoding = AudioFormat.ENCODING_PCM_16BIT
        val minBufSize = AudioRecord.getMinBufferSize(sampleRate, channelConfig, encoding)
            .coerceAtLeast(4096)

        val audioFormat = MediaFormat.createAudioFormat(
            MediaFormat.MIMETYPE_AUDIO_AAC,
            sampleRate,
            2
        ).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, params.audioBitratePreset.bps)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, minBufSize * 2)
        }

        val aCodec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        aCodec.configure(audioFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        aCodec.start()
        audioEncoder = aCodec

        val aRecord = AudioRecord(
            MediaRecorder.AudioSource.MIC,
            sampleRate,
            channelConfig,
            encoding,
            minBufSize * 2
        )
        audioRecord = aRecord
    }

    fun start() {
        if (isRunning.getAndSet(true)) return

        videoThread = thread(name = "CineOneHdrVideoDrain") {
            drainVideoLoop()
        }

        if (params.audioEnabled && audioRecord != null && audioEncoder != null) {
            try {
                audioRecord?.startRecording()
                audioThread = thread(name = "CineOneHdrAudioDrain") {
                    drainAudioLoop()
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun drainVideoLoop() {
        val encoder = videoEncoder ?: return
        val bufferInfo = MediaCodec.BufferInfo()

        while (isRunning.get()) {
            val status = try {
                encoder.dequeueOutputBuffer(bufferInfo, 10_000)
            } catch (_: Exception) {
                break
            }
            when {
                status == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    synchronized(muxerLock) {
                        val m = muxer ?: return
                        if (videoTrackIndex == -1) {
                            videoTrackIndex = m.addTrack(encoder.outputFormat)
                            maybeStartMuxerLocked(m)
                        }
                    }
                }
                status >= 0 -> {
                    val outBuf = encoder.getOutputBuffer(status)
                    if (outBuf != null && bufferInfo.size > 0 &&
                        (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0
                    ) {
                        synchronized(muxerLock) {
                            if (muxerStarted && videoTrackIndex >= 0) {
                                outBuf.position(bufferInfo.offset)
                                outBuf.limit(bufferInfo.offset + bufferInfo.size)
                                muxer?.writeSampleData(videoTrackIndex, outBuf, bufferInfo)
                            }
                        }
                    }
                    encoder.releaseOutputBuffer(status, false)
                    if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        break
                    }
                }
            }
        }
    }

    private fun drainAudioLoop() {
        val recorder = audioRecord ?: return
        val encoder = audioEncoder ?: return
        val bufferInfo = MediaCodec.BufferInfo()
        val pcmBuf = ByteArray(4096)
        val startNs = System.nanoTime()

        while (isRunning.get()) {
            val readBytes = recorder.read(pcmBuf, 0, pcmBuf.size)
            if (readBytes > 0) {
                val inIdx = try {
                    encoder.dequeueInputBuffer(10_000)
                } catch (_: Exception) {
                    break
                }
                if (inIdx >= 0) {
                    val inBuf = encoder.getInputBuffer(inIdx)
                    if (inBuf != null) {
                        inBuf.clear()
                        inBuf.put(pcmBuf, 0, readBytes)
                        val ptsUs = (System.nanoTime() - startNs) / 1000L
                        encoder.queueInputBuffer(inIdx, 0, readBytes, ptsUs, 0)
                    }
                }
            }

            while (true) {
                val outIdx = try {
                    encoder.dequeueOutputBuffer(bufferInfo, 0)
                } catch (_: Exception) {
                    return
                }
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        synchronized(muxerLock) {
                            val m = muxer ?: return
                            if (audioTrackIndex == -1) {
                                audioTrackIndex = m.addTrack(encoder.outputFormat)
                                maybeStartMuxerLocked(m)
                            }
                        }
                    }
                    outIdx >= 0 -> {
                        val outBuf = encoder.getOutputBuffer(outIdx)
                        if (outBuf != null && bufferInfo.size > 0 &&
                            (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0
                        ) {
                            synchronized(muxerLock) {
                                if (muxerStarted && audioTrackIndex >= 0) {
                                    outBuf.position(bufferInfo.offset)
                                    outBuf.limit(bufferInfo.offset + bufferInfo.size)
                                    muxer?.writeSampleData(audioTrackIndex, outBuf, bufferInfo)
                                }
                            }
                        }
                        encoder.releaseOutputBuffer(outIdx, false)
                    }
                    else -> break
                }
            }
        }
    }

    private fun maybeStartMuxerLocked(m: MediaMuxer) {
        if (muxerStarted) return
        val audioReady = !params.audioEnabled || audioEncoder == null || audioTrackIndex >= 0
        if (videoTrackIndex >= 0 && audioReady) {
            m.start()
            muxerStarted = true
        }
    }

    fun stop() {
        isRunning.set(false)
        try {
            videoEncoder?.signalEndOfInputStream()
        } catch (_: Exception) {
        }
        try {
            audioRecord?.stop()
        } catch (_: Exception) {
        }
        try {
            videoThread?.join(1500)
        } catch (_: Exception) {
        }
        try {
            audioThread?.join(1000)
        } catch (_: Exception) {
        }
        release()
    }

    fun release() {
        try {
            videoEncoder?.stop()
        } catch (_: Exception) {
        }
        try {
            videoEncoder?.release()
        } catch (_: Exception) {
        }
        videoEncoder = null

        try {
            audioEncoder?.stop()
        } catch (_: Exception) {
        }
        try {
            audioEncoder?.release()
        } catch (_: Exception) {
        }
        audioEncoder = null

        try {
            audioRecord?.release()
        } catch (_: Exception) {
        }
        audioRecord = null

        synchronized(muxerLock) {
            if (muxerStarted) {
                try {
                    muxer?.stop()
                } catch (_: Exception) {
                }
            }
            try {
                muxer?.release()
            } catch (_: Exception) {
            }
            muxer = null
            muxerStarted = false
            videoTrackIndex = -1
            audioTrackIndex = -1
        }

        try {
            inputSurface?.release()
        } catch (_: Exception) {
        }
        inputSurface = null
    }
}
