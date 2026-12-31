package com.cineone.camera.camera

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.Segmentation
import com.google.mlkit.vision.segmentation.selfie.SelfieSegmenterOptions
import java.io.ByteArrayOutputStream
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine

object PortraitBlurProcessor {

    private val segmenter by lazy {
        val options = SelfieSegmenterOptions.Builder()
            .setDetectorMode(SelfieSegmenterOptions.SINGLE_IMAGE_MODE)
            .build()
        Segmentation.getClient(options)
    }

    /**
     * Generates a subject confidence mask via ML Kit Selfie Segmentation and composites
     * the sharp foreground over a softly blurred background.
     *
     * @param blurStrength 0f (f/8.0, minimal blur) to 1f (f/1.4, strong bokeh)
     */
    suspend fun applyBokeh(jpegBytes: ByteArray, blurStrength: Float): ByteArray {
        val src = BitmapFactory.decodeByteArray(jpegBytes, 0, jpegBytes.size) ?: return jpegBytes
        val mask = runSegmentation(src) ?: run {
            src.recycle()
            return jpegBytes
        }

        val w = src.width
        val h = src.height
        val radius = (1 + (blurStrength.coerceIn(0f, 1f) * 8f)).toInt()
        val downScale = (radius / 2).coerceAtLeast(2)
        val smallW = (w / downScale).coerceAtLeast(1)
        val smallH = (h / downScale).coerceAtLeast(1)

        val small = Bitmap.createScaledBitmap(src, smallW, smallH, true)
        val blurred = Bitmap.createScaledBitmap(small, w, h, true)
        small.recycle()

        val srcPx = IntArray(w * h)
        val blurPx = IntArray(w * h)
        src.getPixels(srcPx, 0, w, 0, 0, w, h)
        blurred.getPixels(blurPx, 0, w, 0, 0, w, h)

        val maskW = mask.width
        val maskH = mask.height
        val maskBuf = mask.buffer
        maskBuf.rewind()
        val confidences = FloatArray(maskW * maskH)
        for (i in confidences.indices) {
            confidences[i] = maskBuf.float
        }

        val outPx = IntArray(w * h)
        for (y in 0 until h) {
            val my = (y * maskH / h).coerceIn(0, maskH - 1)
            val mRow = my * maskW
            val row = y * w
            for (x in 0 until w) {
                val mx = (x * maskW / w).coerceIn(0, maskW - 1)
                val alpha = confidences[mRow + mx].coerceIn(0f, 1f)
                val idx = row + x
                val fg = srcPx[idx]
                val bg = blurPx[idx]
                val r = (((fg shr 16) and 0xFF) * alpha + ((bg shr 16) and 0xFF) * (1f - alpha)).toInt()
                val g = (((fg shr 8) and 0xFF) * alpha + ((bg shr 8) and 0xFF) * (1f - alpha)).toInt()
                val b = ((fg and 0xFF) * alpha + (bg and 0xFF) * (1f - alpha)).toInt()
                outPx[idx] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }

        val result = Bitmap.createBitmap(outPx, w, h, Bitmap.Config.ARGB_8888)
        val stream = ByteArrayOutputStream()
        result.compress(Bitmap.CompressFormat.JPEG, 92, stream)

        src.recycle()
        blurred.recycle()
        result.recycle()
        return stream.toByteArray()
    }

    private suspend fun runSegmentation(bitmap: Bitmap) =
        suspendCancellableCoroutine { cont ->
            val image = InputImage.fromBitmap(bitmap, 0)
            segmenter.process(image)
                .addOnSuccessListener { mask ->
                    if (cont.isActive) cont.resume(mask)
                }
                .addOnFailureListener {
                    if (cont.isActive) cont.resume(null)
                }
        }
}
