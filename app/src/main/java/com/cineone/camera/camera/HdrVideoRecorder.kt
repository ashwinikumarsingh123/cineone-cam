package com.cineone.camera.camera

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaRecorder
import android.os.Build
import android.util.Log
import android.view.Surface
import java.io.FileDescriptor
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

class HdrVideoRecorder(
    private val outputFd: FileDescriptor,
    private val params: VideoRecordingParams,
    private val videoOrientationDegrees: Int = 90,
    private val onStatusUpdated: (String) -> Unit = {}
) {
    private var videoEncoder: MediaCodec? = null
    private var audioEncoder: MediaCodec? = null
    private var audioRecord: AudioRecord? = null
    private var muxer: MediaMuxer? = null

    private var inputSurface: Surface? = null
    private var glPipeline: GlHdrPipeline? = null
    private var videoTrackIndex = -1
    private var audioTrackIndex = -1
    private var muxerStarted = false
    private val muxerLock = Any()
    private var firstVideoPtsUs: Long = -1L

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
            when (params.hdrColorMode) {
                HdrColorMode.HDR10_PQ -> {
                    if (params.supportsEncoderHdr10) {
                        add(
                            Triple(
                                MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10,
                                MediaFormat.COLOR_TRANSFER_ST2084,
                                "HEVC 10-bit • HDR10"
                            )
                        )
                    }
                    if (params.supportsEncoderMain10 || params.supportsEncoderHdr10) {
                        add(
                            Triple(
                                MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10,
                                MediaFormat.COLOR_TRANSFER_ST2084,
                                "HEVC 10-bit • Main10"
                            )
                        )
                    }
                }
                HdrColorMode.HLG -> {
                    if (params.supportsEncoderMain10 || params.supportsEncoderHdr10) {
                        add(
                            Triple(
                                MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10,
                                MediaFormat.COLOR_TRANSFER_HLG,
                                "HEVC 10-bit • HLG"
                            )
                        )
                    }
                }
                HdrColorMode.CINE_LOG -> {
                    if (params.supportsEncoderMain10 || params.supportsEncoderHdr10) {
                        add(
                            Triple(
                                MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10,
                                MediaFormat.COLOR_TRANSFER_HLG,
                                "HEVC 10-bit • CineLog"
                            )
                        )
                    }
                }
            }
        }

        var lastError: Exception? = null
        var configuredCodec: MediaCodec? = null
        val encoderName = findBestHevc10BitEncoderName()

        val swapDimensions = videoOrientationDegrees == 90 || videoOrientationDegrees == 270
        val encoderWidth = if (swapDimensions) params.height else params.width
        val encoderHeight = if (swapDimensions) params.width else params.height

        for ((profile, transfer, label) in candidates) {
            var codec: MediaCodec? = null
            try {
                codec = if (encoderName != null) {
                    MediaCodec.createByCodecName(encoderName)
                } else {
                    MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_HEVC)
                }
                val level = if (maxOf(encoderWidth, encoderHeight) >= 3840 && params.fps <= 30) {
                    MediaCodecInfo.CodecProfileLevel.HEVCMainTierLevel5
                } else {
                    MediaCodecInfo.CodecProfileLevel.HEVCMainTierLevel51
                }
                val format = MediaFormat.createVideoFormat(
                    MediaFormat.MIMETYPE_VIDEO_HEVC,
                    encoderWidth,
                    encoderHeight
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
                    if (params.hdrColorMode == HdrColorMode.HDR10_PQ) {
                        val hdrStaticInfo = buildHdr10StaticInfo()
                        val hex = (0 until hdrStaticInfo.limit())
                            .joinToString(" ") { idx -> "%02X".format(hdrStaticInfo.get(idx)) }
                        Log.d("HdrVideoRecorder", "KEY_HDR_STATIC_INFO (25 bytes): $hex")
                        hdrStaticInfo.rewind()
                        setByteBuffer(MediaFormat.KEY_HDR_STATIC_INFO, hdrStaticInfo)
                    }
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
        Log.d(
            "HdrVideoRecorder",
            "Baking rotation=${videoOrientationDegrees}° into ${encoderWidth}x${encoderHeight}, MediaMuxer orientationHint=0"
        )
        muxer = MediaMuxer(outputFd, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4).apply {
            setOrientationHint(0)
        }

        if (params.audioEnabled && params.hyperlapseFactor <= 1) {
            prepareAudio()
        }

        val pipeline = GlHdrPipeline(
            outputSurface = inputSurface!!,
            cameraWidth = params.width,
            cameraHeight = params.height,
            encoderWidth = encoderWidth,
            encoderHeight = encoderHeight,
            colorMode = params.hdrColorMode.shaderMode,
            rotationDegrees = videoOrientationDegrees.toFloat(),
            filterType = params.filterType,
            filterIntensity = params.filterIntensity,
            hyperlapseFactor = params.hyperlapseFactor,
            targetFps = params.fps
        )
        glPipeline = pipeline
        val camSurface = pipeline.start()
        val eglTag = if (pipeline.isUsing10BitEgl) "EGL10" else "EGL8"
        activeProfileLabel = "$eglTag • $activeProfileLabel"
        onStatusUpdated(activeProfileLabel)
        return camSurface
    }

    private fun findBestHevc10BitEncoderName(): String? {
        return try {
            val list = MediaCodecList(MediaCodecList.REGULAR_CODECS)
            val hevcEncoders = list.codecInfos.filter { info ->
                info.isEncoder && info.supportedTypes.any {
                    it.equals(MediaFormat.MIMETYPE_VIDEO_HEVC, ignoreCase = true)
                }
            }
            // Prefer encoder advertising FEATURE_HdrEditing on API 33+
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val hdrEditing = hevcEncoders.firstOrNull { info ->
                    try {
                        info.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_HEVC)
                            .isFeatureSupported(MediaCodecInfo.CodecCapabilities.FEATURE_HdrEditing)
                    } catch (_: Exception) {
                        false
                    }
                }
                if (hdrEditing != null) return hdrEditing.name
            }
            // Otherwise prefer one with HEVCProfileMain10HDR10 / HEVCProfileMain10
            hevcEncoders.firstOrNull { info ->
                try {
                    val pls = info.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_HEVC).profileLevels
                    pls.any {
                        it.profile == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10 ||
                            it.profile == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10
                    }
                } catch (_: Exception) {
                    false
                }
            }?.name
        } catch (_: Exception) {
            null
        }
    }

    private fun buildHdr10StaticInfo(): ByteBuffer {
        // 25-byte SMPTE ST 2086 CTA-861.3 static metadata (BT.2020, D65, 0.0050-1000 cd/m^2, MaxCLL 1000, MaxFALL 400)
        return ByteBuffer.allocate(25).order(ByteOrder.LITTLE_ENDIAN).apply {
            put(0.toByte()) // Byte 0: Static Metadata Descriptor Type 1
            // Bytes 1..12: Display primaries in G, B, R order (units of 0.00002)
            putShort(8500.toShort())  // G x = 0.170
            putShort(39850.toShort()) // G y = 0.797
            putShort(6550.toShort())  // B x = 0.131
            putShort(2300.toShort())  // B y = 0.046
            putShort(35400.toShort()) // R x = 0.708
            putShort(14600.toShort()) // R y = 0.292
            // Bytes 13..16: White point D65
            putShort(15635.toShort()) // x = 0.3127
            putShort(16450.toShort()) // y = 0.3290
            // Bytes 17..18: Max mastering display luminance (cd/m^2)
            putShort(1000.toShort())
            // Bytes 19..20: Min mastering display luminance (units of 0.0001 cd/m^2 -> 50 = 0.0050 cd/m^2)
            putShort(50.toShort())
            // Bytes 21..22: MaxCLL
            putShort(1000.toShort())
            // Bytes 23..24: MaxFALL
            putShort(400.toShort())
            rewind()
        }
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

    fun updateFilter(filterType: Int, intensity: Float) {
        glPipeline?.filterType = filterType
        glPipeline?.filterIntensity = intensity.coerceIn(0f, 1f)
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
                            val outFormat = encoder.outputFormat
                            val eglTag = if (glPipeline?.isUsing10BitEgl == true) "EGL10" else "EGL8"
                            val actualProfile = if (outFormat.containsKey(MediaFormat.KEY_PROFILE)) {
                                when (outFormat.getInteger(MediaFormat.KEY_PROFILE)) {
                                    MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10 -> "Main10HDR10"
                                    MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10Plus -> "Main10HDR10+"
                                    MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10 -> "Main10"
                                    MediaCodecInfo.CodecProfileLevel.HEVCProfileMain -> "Main (downgraded)"
                                    else -> "Profile ${outFormat.getInteger(MediaFormat.KEY_PROFILE)}"
                                }
                            } else {
                                "Unknown"
                            }
                            activeProfileLabel = "$eglTag • $actualProfile"
                            onStatusUpdated(activeProfileLabel)
                            videoTrackIndex = m.addTrack(outFormat)
                            maybeStartMuxerLocked(m)
                        }
                    }
                }
                status >= 0 -> {
                    val outBuf = encoder.getOutputBuffer(status)
                    if (outBuf != null && bufferInfo.size > 0 &&
                        (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0
                    ) {
                        if (firstVideoPtsUs < 0L) {
                            firstVideoPtsUs = bufferInfo.presentationTimeUs
                        }
                        bufferInfo.presentationTimeUs =
                            (bufferInfo.presentationTimeUs - firstVideoPtsUs).coerceAtLeast(0L)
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
        val audioActive = params.audioEnabled && params.hyperlapseFactor <= 1 && audioEncoder != null
        val audioReady = !audioActive || audioTrackIndex >= 0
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
            glPipeline?.release()
        } catch (_: Exception) {
        }
        glPipeline = null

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
