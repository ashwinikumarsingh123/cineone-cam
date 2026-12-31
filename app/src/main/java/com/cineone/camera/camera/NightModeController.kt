package com.cineone.camera.camera

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.ByteArrayOutputStream

object NightModeController {

    /**
     * Averages a burst of JPEG frames pixel-by-pixel to reduce high-ISO sensor noise
     * when CameraX Vendor Night Extension is unavailable on the device.
     */
    fun stackBurstJpegs(frames: List<ByteArray>): ByteArray? {
        if (frames.isEmpty()) return null
        if (frames.size == 1) return frames.first()

        val bitmaps = frames.mapNotNull { bytes ->
            try {
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            } catch (_: Exception) {
                null
            }
        }
        if (bitmaps.isEmpty()) return frames.first()
        if (bitmaps.size == 1) {
            val out = compressBitmap(bitmaps.first())
            bitmaps.first().recycle()
            return out
        }

        val w = bitmaps.first().width
        val h = bitmaps.first().height
        val count = bitmaps.size
        val sumR = IntArray(w * h)
        val sumG = IntArray(w * h)
        val sumB = IntArray(w * h)
        val rowBuf = IntArray(w * h)

        for (bmp in bitmaps) {
            val scaled = if (bmp.width == w && bmp.height == h) bmp else Bitmap.createScaledBitmap(bmp, w, h, true)
            scaled.getPixels(rowBuf, 0, w, 0, 0, w, h)
            for (i in rowBuf.indices) {
                val p = rowBuf[i]
                sumR[i] += (p shr 16) and 0xFF
                sumG[i] += (p shr 8) and 0xFF
                sumB[i] += p and 0xFF
            }
            if (scaled !== bmp) scaled.recycle()
            bmp.recycle()
        }

        for (i in rowBuf.indices) {
            val r = (sumR[i] / count).coerceIn(0, 255)
            val g = (sumG[i] / count).coerceIn(0, 255)
            val b = (sumB[i] / count).coerceIn(0, 255)
            rowBuf[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }

        val result = Bitmap.createBitmap(rowBuf, w, h, Bitmap.Config.ARGB_8888)
        val outBytes = compressBitmap(result)
        result.recycle()
        return outBytes
    }

    private fun compressBitmap(bmp: Bitmap): ByteArray {
        val stream = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, 92, stream)
        return stream.toByteArray()
    }
}
