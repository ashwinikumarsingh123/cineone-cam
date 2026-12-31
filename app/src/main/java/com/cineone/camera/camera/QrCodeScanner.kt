package com.cineone.camera.camera

import android.graphics.ImageFormat
import android.media.ImageReader
import android.net.Uri
import android.os.Handler
import android.view.Surface
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import java.util.concurrent.atomic.AtomicBoolean

sealed class QrResult {
    data class UpiPayment(
        val rawUri: String,
        val payeeName: String?,
        val amount: String?
    ) : QrResult()

    data class WebUrl(
        val url: String,
        val domain: String
    ) : QrResult()

    data class PlainText(val text: String) : QrResult()
}

class QrCodeScanner(
    private val backgroundHandler: Handler?,
    private val isEnabledProvider: () -> Boolean,
    private val isRecordingProvider: () -> Boolean,
    private val onQrDetected: (QrResult?) -> Unit
) {
    private val options = BarcodeScannerOptions.Builder()
        .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
        .build()
    private val scanner = BarcodeScanning.getClient(options)
    private val isProcessing = AtomicBoolean(false)

    private val clearRunnable = Runnable {
        onQrDetected(null)
    }

    val imageReader: ImageReader = ImageReader.newInstance(
        1280,
        720,
        ImageFormat.YUV_420_888,
        2
    ).apply {
        setOnImageAvailableListener({ reader ->
            val image = try {
                reader.acquireLatestImage()
            } catch (_: Exception) {
                null
            } ?: return@setOnImageAvailableListener

            if (!isEnabledProvider() || isRecordingProvider() || !isProcessing.compareAndSet(false, true)) {
                image.close()
                return@setOnImageAvailableListener
            }

            try {
                val inputImage = InputImage.fromMediaImage(image, 90)
                scanner.process(inputImage)
                    .addOnSuccessListener { barcodes ->
                        val raw = barcodes.firstOrNull()?.rawValue?.trim()
                        if (!raw.isNullOrEmpty()) {
                            backgroundHandler?.removeCallbacks(clearRunnable)
                            onQrDetected(parseQr(raw))
                            backgroundHandler?.postDelayed(clearRunnable, 3500L)
                        }
                    }
                    .addOnCompleteListener {
                        image.close()
                        isProcessing.set(false)
                    }
            } catch (_: Exception) {
                image.close()
                isProcessing.set(false)
            }
        }, backgroundHandler)
    }

    val surface: Surface get() = imageReader.surface

    private fun parseQr(raw: String): QrResult {
        return when {
            raw.startsWith("upi://pay", ignoreCase = true) -> {
                val uri = try {
                    Uri.parse(raw)
                } catch (_: Exception) {
                    null
                }
                val pn = uri?.getQueryParameter("pn")
                val am = uri?.getQueryParameter("am")
                QrResult.UpiPayment(rawUri = raw, payeeName = pn, amount = am)
            }
            raw.startsWith("http://", ignoreCase = true) || raw.startsWith("https://", ignoreCase = true) -> {
                val domain = try {
                    Uri.parse(raw).host?.removePrefix("www.") ?: raw
                } catch (_: Exception) {
                    raw
                }
                QrResult.WebUrl(url = raw, domain = domain)
            }
            else -> QrResult.PlainText(raw)
        }
    }

    fun release() {
        backgroundHandler?.removeCallbacks(clearRunnable)
        try {
            imageReader.close()
        } catch (_: Exception) {
        }
        try {
            scanner.close()
        } catch (_: Exception) {
        }
    }
}
