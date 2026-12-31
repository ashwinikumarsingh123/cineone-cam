package com.cineone.camera.camera

import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.Matrix
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.view.Surface
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class GlHdrPipeline(
    private val outputSurface: Surface,
    private val cameraWidth: Int,
    private val cameraHeight: Int,
    private val encoderWidth: Int,
    private val encoderHeight: Int,
    private val colorMode: Int,
    private val rotationDegrees: Float = 0f,
    @Volatile var filterType: Int = 0,
    @Volatile var filterIntensity: Float = 0.8f,
    private val hyperlapseFactor: Int = 1,
    private val targetFps: Int = 30,
    private val cropScaleX: Float = 1f
) {
    private var glThread: HandlerThread? = null
    private var glHandler: Handler? = null

    private var eglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
    private var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE

    private var programId = 0
    private var oesTextureId = 0
    private var aPositionLoc = -1
    private var aTexCoordLoc = -1
    private var uMvpMatrixLoc = -1
    private var uTexMatrixLoc = -1
    private var uColorModeLoc = -1
    private var uFilterTypeLoc = -1
    private var uFilterIntensityLoc = -1
    private var uCropScaleXLoc = -1

    private var surfaceTexture: SurfaceTexture? = null
    var inputSurface: Surface? = null
        private set
    var isUsing10BitEgl: Boolean = false
        private set

    private val texMatrix = FloatArray(16)
    private val mvpMatrix = FloatArray(16)
    private var loggedFirstFrame = false
    private val released = AtomicBoolean(false)
    private var startTimestampNs: Long = -1L
    private var incomingFrameCount: Long = 0L
    private var encodedFrameCount: Long = 0L

    private val vertexCoords: FloatBuffer = floatArrayOf(
        -1f, -1f,
         1f, -1f,
        -1f,  1f,
         1f,  1f
    ).toFloatBuffer()

    private val texCoords: FloatBuffer = floatArrayOf(
        0f, 0f,
        1f, 0f,
        0f, 1f,
        1f, 1f
    ).toFloatBuffer()

    fun start(): Surface {
        startTimestampNs = -1L
        incomingFrameCount = 0L
        encodedFrameCount = 0L
        val thread = HandlerThread("GLHdrThread").also { it.start() }
        glThread = thread
        val handler = Handler(thread.looper)
        glHandler = handler

        val latch = CountDownLatch(1)
        var initError: Throwable? = null

        handler.post {
            try {
                initEgl()
                initGl()
                Matrix.setIdentityM(mvpMatrix, 0)
                Log.d(
                    "GlHdrPipeline",
                    "Init: camera=${cameraWidth}x${cameraHeight}, encoder=${encoderWidth}x${encoderHeight}, mvpRotation=0f (requested=$rotationDegrees)"
                )
                val st = SurfaceTexture(oesTextureId).apply {
                    setDefaultBufferSize(cameraWidth, cameraHeight)
                    setOnFrameAvailableListener({ renderFrame() }, handler)
                }
                surfaceTexture = st
                inputSurface = Surface(st)
            } catch (t: Throwable) {
                initError = t
            } finally {
                latch.countDown()
            }
        }

        latch.await(3, TimeUnit.SECONDS)
        initError?.let {
            release()
            throw it
        }
        return inputSurface ?: throw IllegalStateException("GlHdrPipeline failed to create input Surface")
    }

    private fun initEgl() {
        eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        if (eglDisplay == EGL14.EGL_NO_DISPLAY) {
            throw IllegalStateException("Unable to get EGL14 display")
        }
        val version = IntArray(2)
        if (!EGL14.eglInitialize(eglDisplay, version, 0, version, 1)) {
            throw IllegalStateException("Unable to initialize EGL14")
        }

        // Request true 10-bit RGBA_1010102 EGL config first for HDR10 hand-off
        val config = chooseEglConfig(10, 10, 10, 2, EGL_OPENGL_ES3_BIT_KHR)?.also {
            isUsing10BitEgl = true
        } ?: chooseEglConfig(8, 8, 8, 8, EGL_OPENGL_ES3_BIT_KHR)?.also {
            isUsing10BitEgl = false
        } ?: chooseEglConfig(8, 8, 8, 8, EGL14.EGL_OPENGL_ES2_BIT)?.also {
            isUsing10BitEgl = false
        } ?: throw IllegalStateException("No suitable EGL config found")

        val es3Attribs = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE)
        var ctx = EGL14.eglCreateContext(eglDisplay, config, EGL14.EGL_NO_CONTEXT, es3Attribs, 0)
        if (ctx == null || ctx == EGL14.EGL_NO_CONTEXT) {
            val es2Attribs = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE)
            ctx = EGL14.eglCreateContext(eglDisplay, config, EGL14.EGL_NO_CONTEXT, es2Attribs, 0)
        }
        if (ctx == null || ctx == EGL14.EGL_NO_CONTEXT) {
            throw IllegalStateException("Failed to create EGL context")
        }
        eglContext = ctx

        val surfaceAttribs = intArrayOf(EGL14.EGL_NONE)
        eglSurface = EGL14.eglCreateWindowSurface(eglDisplay, config, outputSurface, surfaceAttribs, 0)
        if (eglSurface == null || eglSurface == EGL14.EGL_NO_SURFACE) {
            throw IllegalStateException("Failed to create EGL window surface")
        }

        if (!EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)) {
            throw IllegalStateException("eglMakeCurrent failed")
        }
    }

    private fun chooseEglConfig(r: Int, g: Int, b: Int, a: Int, renderableType: Int): EGLConfig? {
        val attribs = intArrayOf(
            EGL14.EGL_RED_SIZE, r,
            EGL14.EGL_GREEN_SIZE, g,
            EGL14.EGL_BLUE_SIZE, b,
            EGL14.EGL_ALPHA_SIZE, a,
            EGL14.EGL_RENDERABLE_TYPE, renderableType,
            EGL_RECORDABLE_ANDROID, 1,
            EGL14.EGL_NONE
        )
        val configs = arrayOfNulls<EGLConfig>(1)
        val numConfigs = IntArray(1)
        val ok = EGL14.eglChooseConfig(eglDisplay, attribs, 0, configs, 0, configs.size, numConfigs, 0)
        return if (ok && numConfigs[0] > 0) configs[0] else null
    }

    private fun initGl() {
        val vertexShader = compileShader(GLES20.GL_VERTEX_SHADER, VERTEX_SHADER)
        val fragmentShader = compileShader(GLES20.GL_FRAGMENT_SHADER, FRAGMENT_SHADER)
        programId = GLES20.glCreateProgram().also { prog ->
            GLES20.glAttachShader(prog, vertexShader)
            GLES20.glAttachShader(prog, fragmentShader)
            GLES20.glLinkProgram(prog)
            val linkStatus = IntArray(1)
            GLES20.glGetProgramiv(prog, GLES20.GL_LINK_STATUS, linkStatus, 0)
            if (linkStatus[0] != GLES20.GL_TRUE) {
                val msg = GLES20.glGetProgramInfoLog(prog)
                GLES20.glDeleteProgram(prog)
                throw IllegalStateException("Shader link failed: $msg")
            }
        }
        GLES20.glDeleteShader(vertexShader)
        GLES20.glDeleteShader(fragmentShader)

        aPositionLoc = GLES20.glGetAttribLocation(programId, "aPosition")
        aTexCoordLoc = GLES20.glGetAttribLocation(programId, "aTexCoord")
        uMvpMatrixLoc = GLES20.glGetUniformLocation(programId, "uMvpMatrix")
        uTexMatrixLoc = GLES20.glGetUniformLocation(programId, "uTexMatrix")
        uColorModeLoc = GLES20.glGetUniformLocation(programId, "uColorMode")
        uFilterTypeLoc = GLES20.glGetUniformLocation(programId, "uFilterType")
        uFilterIntensityLoc = GLES20.glGetUniformLocation(programId, "uFilterIntensity")
        uCropScaleXLoc = GLES20.glGetUniformLocation(programId, "uCropScaleX")

        val textures = IntArray(1)
        GLES20.glGenTextures(1, textures, 0)
        oesTextureId = textures[0]
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTextureId)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
    }

    private fun compileShader(type: Int, source: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, source)
        GLES20.glCompileShader(shader)
        val compiled = IntArray(1)
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, compiled, 0)
        if (compiled[0] == 0) {
            val msg = GLES20.glGetShaderInfoLog(shader)
            GLES20.glDeleteShader(shader)
            throw IllegalStateException("Shader compile failed: $msg")
        }
        return shader
    }

    private fun renderFrame() {
        if (released.get()) return
        val st = surfaceTexture ?: return
        try {
            st.updateTexImage()
            st.getTransformMatrix(texMatrix)
            if (!loggedFirstFrame) {
                loggedFirstFrame = true
                Log.d("GlHdrPipeline", "First frame stMatrix=${texMatrix.joinToString(", ") { "%.3f".format(it) }}")
            }

            val presentationTimeNs = if (hyperlapseFactor > 1) {
                incomingFrameCount++
                if ((incomingFrameCount - 1L) % hyperlapseFactor != 0L) {
                    return
                }
                val frameDurationNs = 1_000_000_000L / targetFps.coerceAtLeast(1)
                val pts = encodedFrameCount * frameDurationNs
                encodedFrameCount++
                pts
            } else {
                val rawTs = st.timestamp
                if (startTimestampNs < 0L) {
                    startTimestampNs = rawTs
                }
                (rawTs - startTimestampNs).coerceAtLeast(0L)
            }
            EGLExt.eglPresentationTimeANDROID(eglDisplay, eglSurface, presentationTimeNs)

            GLES20.glViewport(0, 0, encoderWidth, encoderHeight)
            GLES20.glClearColor(0f, 0f, 0f, 1f)
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)

            GLES20.glUseProgram(programId)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTextureId)

            GLES20.glUniformMatrix4fv(uMvpMatrixLoc, 1, false, mvpMatrix, 0)
            GLES20.glUniformMatrix4fv(uTexMatrixLoc, 1, false, texMatrix, 0)
            GLES20.glUniform1i(uColorModeLoc, colorMode)
            GLES20.glUniform1i(uFilterTypeLoc, filterType)
            GLES20.glUniform1f(uFilterIntensityLoc, filterIntensity.coerceIn(0f, 1f))
            GLES20.glUniform1f(uCropScaleXLoc, cropScaleX.coerceIn(0.4f, 1f))

            GLES20.glEnableVertexAttribArray(aPositionLoc)
            GLES20.glVertexAttribPointer(aPositionLoc, 2, GLES20.GL_FLOAT, false, 0, vertexCoords)

            GLES20.glEnableVertexAttribArray(aTexCoordLoc)
            GLES20.glVertexAttribPointer(aTexCoordLoc, 2, GLES20.GL_FLOAT, false, 0, texCoords)

            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)

            GLES20.glDisableVertexAttribArray(aPositionLoc)
            GLES20.glDisableVertexAttribArray(aTexCoordLoc)

            EGL14.eglSwapBuffers(eglDisplay, eglSurface)
        } catch (_: Exception) {
        }
    }

    fun release() {
        if (released.getAndSet(true)) return
        val handler = glHandler
        val thread = glThread
        val latch = CountDownLatch(1)

        if (handler != null && thread != null && thread.isAlive) {
            handler.post {
                cleanupGlAndEgl()
                latch.countDown()
            }
            latch.await(1500, TimeUnit.MILLISECONDS)
        } else {
            cleanupGlAndEgl()
        }

        thread?.quitSafely()
        try {
            thread?.join(500)
        } catch (_: Exception) {
        }
        glThread = null
        glHandler = null
    }

    private fun cleanupGlAndEgl() {
        try {
            surfaceTexture?.setOnFrameAvailableListener(null)
            surfaceTexture?.release()
        } catch (_: Exception) {
        }
        surfaceTexture = null

        try {
            inputSurface?.release()
        } catch (_: Exception) {
        }
        inputSurface = null

        if (programId != 0) {
            GLES20.glDeleteProgram(programId)
            programId = 0
        }
        if (oesTextureId != 0) {
            GLES20.glDeleteTextures(1, intArrayOf(oesTextureId), 0)
            oesTextureId = 0
        }
        if (eglDisplay != EGL14.EGL_NO_DISPLAY) {
            EGL14.eglMakeCurrent(eglDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            if (eglSurface != EGL14.EGL_NO_SURFACE) {
                EGL14.eglDestroySurface(eglDisplay, eglSurface)
                eglSurface = EGL14.EGL_NO_SURFACE
            }
            if (eglContext != EGL14.EGL_NO_CONTEXT) {
                EGL14.eglDestroyContext(eglDisplay, eglContext)
                eglContext = EGL14.EGL_NO_CONTEXT
            }
            EGL14.eglTerminate(eglDisplay)
            eglDisplay = EGL14.EGL_NO_DISPLAY
        }
    }

    private fun FloatArray.toFloatBuffer(): FloatBuffer {
        return ByteBuffer.allocateDirect(size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .apply {
                put(this@toFloatBuffer)
                position(0)
            }
    }

    companion object {
        const val MODE_BT2020_PQ = 0
        const val MODE_BT2020_HLG = 1
        const val MODE_CINE_LOG = 2

        private const val EGL_RECORDABLE_ANDROID = 0x3142
        private const val EGL_OPENGL_ES3_BIT_KHR = 0x00000040

        private const val VERTEX_SHADER = """
            attribute vec4 aPosition;
            attribute vec4 aTexCoord;
            uniform mat4 uMvpMatrix;
            uniform mat4 uTexMatrix;
            varying vec2 vTexCoord;
            void main() {
                gl_Position = uMvpMatrix * aPosition;
                vTexCoord = (uTexMatrix * aTexCoord).xy;
            }
        """

        private const val FRAGMENT_SHADER = """
            #extension GL_OES_EGL_image_external : require
            precision highp float;
            varying vec2 vTexCoord;
            uniform samplerExternalOES sTexture;
            uniform int uColorMode;
            uniform int uFilterType;
            uniform float uFilterIntensity;
            uniform float uCropScaleX;

            vec3 srgbToLinear(vec3 c) {
                vec3 lo = c / 12.92;
                vec3 hi = pow((max(c, vec3(0.0)) + 0.055) / 1.055, vec3(2.4));
                return mix(lo, hi, step(vec3(0.04045), c));
            }

            vec3 applyCineFilter(vec3 lin, int type) {
                float luma = dot(lin, vec3(0.2126, 0.7152, 0.0722));
                if (type == 1) {
                    // CINE_TEAL_ORANGE: cool teal shadows, warm amber highlights, gentle S-curve
                    vec3 shadows = vec3(0.86, 1.02, 1.12);
                    vec3 highlights = vec3(1.12, 1.02, 0.88);
                    vec3 graded = lin * mix(shadows, highlights, smoothstep(0.08, 0.65, luma));
                    return clamp(graded * graded * 0.15 + graded * 0.90, 0.0, 1.0);
                } else if (type == 2) {
                    // FILM_WARM: golden warmth, slightly lifted blacks, softened highlights
                    vec3 warm = lin * vec3(1.10, 1.02, 0.88) + vec3(0.015, 0.010, 0.005);
                    return clamp(warm / (warm + vec3(0.12)) * 1.12, 0.0, 1.0);
                } else if (type == 3) {
                    // NOIR_BW: high-contrast monochrome Rec.709 luminance
                    float contrast = clamp((luma - 0.18) * 1.35 + 0.18, 0.0, 1.0);
                    return vec3(contrast);
                } else if (type == 4) {
                    // MOODY_GREEN: desaturated greens, muted highlights
                    vec3 desat = mix(vec3(luma), lin, 0.68);
                    return clamp(desat * vec3(0.94, 0.99, 0.93) * 0.95, 0.0, 1.0);
                } else if (type == 5) {
                    // VIVID_HDR: vibrance boost + clean micro-contrast
                    vec3 sat = mix(vec3(luma), lin, 1.24);
                    return clamp(sat * 1.04 - vec3(0.01), 0.0, 1.0);
                }
                return lin;
            }

            vec3 rec709ToBt2020(vec3 c) {
                mat3 m = mat3(
                    0.6274, 0.0691, 0.0164,
                    0.3293, 0.9195, 0.0880,
                    0.0433, 0.0113, 0.8956
                );
                return clamp(m * c, 0.0, 1.0);
            }

            vec3 encodePQ(vec3 linearBt2020) {
                // Scale SDR reference white (1.0) to 203 nits / 10000 nits peak
                vec3 y = clamp(linearBt2020 * (203.0 / 10000.0), 0.0, 1.0);
                const float m1 = 0.1593017578125;
                const float m2 = 78.84375;
                const float c1 = 0.8359375;
                const float c2 = 18.8515625;
                const float c3 = 18.6875;
                vec3 ym1 = pow(y, vec3(m1));
                return pow((c1 + c2 * ym1) / (1.0 + c3 * ym1), vec3(m2));
            }

            vec3 encodeHLG(vec3 c) {
                const float a = 0.17883277;
                const float b = 0.28466892;
                const float k = 0.55991073;
                vec3 e = clamp(c, 0.0, 1.0);
                vec3 lo = sqrt(3.0 * e);
                vec3 hi = a * log(max(12.0 * e - b, vec3(0.0001))) + k;
                return mix(lo, hi, step(vec3(1.0 / 12.0), e));
            }

            vec3 encodeCineLog(vec3 c) {
                // Soft highlight roll-off + gentle shadow lift for grading
                vec3 lifted = clamp(c, 0.0, 1.0) * 0.92 + 0.04;
                return clamp(log(lifted * 9.0 + 1.0) / log(10.0), 0.0, 1.0);
            }

            void main() {
                vec2 uv = vec2((vTexCoord.x - 0.5) * uCropScaleX + 0.5, vTexCoord.y);
                vec4 src = texture2D(sTexture, uv);
                vec3 lin709 = srgbToLinear(src.rgb);
                if (uFilterType > 0 && uFilterIntensity > 0.0) {
                    vec3 filtered = applyCineFilter(lin709, uFilterType);
                    lin709 = mix(lin709, filtered, clamp(uFilterIntensity, 0.0, 1.0));
                }
                vec3 lin2020 = rec709ToBt2020(lin709);
                vec3 outColor;
                if (uColorMode == 0) {
                    outColor = encodePQ(lin2020);
                } else if (uColorMode == 1) {
                    outColor = encodeHLG(lin2020);
                } else {
                    outColor = encodeCineLog(lin2020);
                }
                gl_FragColor = vec4(outColor, 1.0);
            }
        """
    }
}
