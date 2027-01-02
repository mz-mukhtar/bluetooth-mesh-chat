package org.offlinemesh.chat

import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.google.zxing.qrcode.QRCodeWriter
import java.util.concurrent.Executors

internal fun qrPixels(text: String, size: Int): IntArray {
    val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size)
    return IntArray(size * size) { if (matrix[it % size, it / size]) -16777216 else -1 }
}

@Composable
internal fun Scanner(modifier: Modifier, done: (String?) -> Unit) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current
    val preview = remember { PreviewView(context) }
    AndroidView({ preview }, modifier)
    DisposableEffect(lifecycle) {
        val future = ProcessCameraProvider.getInstance(context)
        val executor = Executors.newSingleThreadExecutor()
        val analysis = ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
        val cameraPreview = Preview.Builder().build().also { it.setSurfaceProvider(preview.surfaceProvider) }
        var active = true
        var provider: ProcessCameraProvider? = null
        fun finish(result: String?) {
            if (active) {
                active = false
                done(result)
            }
        }
        future.addListener({
            if (active) {
                try {
                    val cameras = future.get()
                    provider = cameras
                    analysis.setAnalyzer(executor) { image ->
                        try {
                            val y = image.planes[0]
                            val length = y.buffer.remaining()
                            if (length > 4_194_304 || y.pixelStride != 1) return@setAnalyzer
                            val pixels = ByteArray(length).also { y.buffer.get(it) }
                            val source = PlanarYUVLuminanceSource(
                                pixels, y.rowStride, image.height, 0, 0, image.width, image.height, false,
                            )
                            val qr = runCatching { QRCodeReader().decode(BinaryBitmap(HybridBinarizer(source))).text }
                                .getOrNull() ?: return@setAnalyzer
                            context.mainExecutor.execute { finish(qr) }
                        } finally {
                            image.close()
                        }
                    }
                    cameras.bindToLifecycle(lifecycle, CameraSelector.DEFAULT_BACK_CAMERA, cameraPreview, analysis)
                } catch (_: Exception) {
                    finish(null)
                }
            }
        }, context.mainExecutor)
        onDispose {
            active = false
            analysis.clearAnalyzer()
            provider?.unbind(cameraPreview, analysis)
            executor.shutdown()
        }
    }
}
