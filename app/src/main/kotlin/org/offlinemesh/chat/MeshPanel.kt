package org.offlinemesh.chat

import android.Manifest
import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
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
internal fun MeshPanel(mesh: MeshSession) {
    val view by mesh.view.collectAsState()
    val data = view ?: return Text("Opening protected identity…")
    var showing by remember(mesh) { mutableStateOf(false) }
    var scanning by remember(mesh) { mutableStateOf(false) }
    var slot by remember(mesh) { mutableIntStateOf(1) }
    var candidate by remember(mesh) { mutableStateOf<Contact?>(null) }
    var warning by remember(mesh) { mutableStateOf("") }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        scanning = it
        warning = if (it) "" else "Camera access is required to scan a contact"
    }
    val pinned = data.pins[slot]
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Encrypted mesh · Relay ${if (mesh.relay) "on" else "off"}", style = MaterialTheme.typography.titleLarge)
        Text("Stop and restart to change relay mode. Routing IDs are visible to peers.")
        Text(data.summary)
        data.recent.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
        OutlinedButton({ showing = !showing }) { Text(if (showing) "Hide identity" else "Show my QR and fingerprint") }
        if (showing) {
            val image = remember(data.self) {
                Bitmap.createBitmap(qrPixels(data.self.qr, 720), 720, 720, Bitmap.Config.ARGB_8888).asImageBitmap()
            }
            Image(image, "Public contact QR", Modifier.fillMaxWidth().aspectRatio(1f))
            Text(data.self.id.fingerprint(), fontFamily = FontFamily.Monospace)
        }
        Text("Destination · Contact $slot")
        if (!scanning && candidate == null) {
            Row {
                for (number in 1..4) {
                    TextButton({ slot = number }, enabled = slot != number) { Text(number.toString()) }
                }
            }
            if (pinned != null) {
                Text("Verified · ${pinned.id.fingerprint()}", fontFamily = FontFamily.Monospace)
                Button({ mesh.fixture(slot, pinned.id) }) { Text("Send encrypted fixture") }
            }
            OutlinedButton({ camera.launch(Manifest.permission.CAMERA) }) {
                Text(if (pinned == null) "Scan contact QR" else "Scan replacement key")
            }
        }
        if (scanning) {
            Scanner { result ->
                scanning = false
                candidate = result
                warning = if (result == null) "Camera unavailable or invalid contact QR" else ""
            }
        }
        candidate?.let { contact ->
            Text("Compare the full fingerprint in person before confirming.")
            Text(contact.id.fingerprint(), fontFamily = FontFamily.Monospace)
            if (pinned != null) Text("Replace contact $slot · Previous fingerprint ${pinned.id.fingerprint()}")
            Button({
                mesh.pin(slot, contact, pinned?.id)
                candidate = null
            }) { Text(if (pinned == null) "Verify and pin" else "Re-verify and replace") }
        }
        if (scanning || candidate != null) {
            TextButton({ scanning = false; candidate = null }) { Text("Cancel") }
        }
        if (warning.isNotEmpty()) Text(warning, color = MaterialTheme.colorScheme.error)
    }
}

@Composable
internal fun Scanner(done: (Contact?) -> Unit) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current
    val preview = remember { PreviewView(context) }
    AndroidView({ preview }, Modifier.fillMaxWidth().height(280.dp))
    DisposableEffect(lifecycle) {
        val future = ProcessCameraProvider.getInstance(context)
        val executor = Executors.newSingleThreadExecutor()
        val analysis = ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
        val cameraPreview = Preview.Builder().build().also { it.setSurfaceProvider(preview.surfaceProvider) }
        var active = true
        var provider: ProcessCameraProvider? = null
        fun finish(result: Contact?) {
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
                            val contact = runCatching { Contact.parse(qr) }.getOrNull()
                            context.mainExecutor.execute { finish(contact) }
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
