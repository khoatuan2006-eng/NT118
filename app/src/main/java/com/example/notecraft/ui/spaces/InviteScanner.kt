package com.example.notecraft.ui.spaces

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.ImageProxy
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.zxing.*
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

@Composable
internal fun InviteScanner(onCode: (String) -> Unit, onCancel: () -> Unit) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current
    val permission = Manifest.permission.CAMERA
    var granted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED)
    }
    var error by remember { mutableStateOf<String?>(null) }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        granted = it
        if (!it) error = "Cần quyền camera để quét QR. Bạn vẫn có thể nhập mã phòng."
    }
    LaunchedEffect(Unit) { if (!granted) request.launch(permission) }
    if (granted) {
        val view = remember(context) {
            PreviewView(context).apply { implementationMode = PreviewView.ImplementationMode.COMPATIBLE }
        }
        AndroidView(factory = { view }, modifier = Modifier.fillMaxWidth().aspectRatio(1f))
        val received by rememberUpdatedState(onCode)
        DisposableEffect(lifecycle, view) {
            val executor = Executors.newSingleThreadExecutor()
            val main = ContextCompat.getMainExecutor(context)
            val active = AtomicBoolean(true)
            var camera: LifecycleCameraController? = null
            val reader = QRCodeReader()
            var lastFrame = 0L
            val unavailable = "Không mở được camera. Hãy nhập mã phòng."
            runCatching {
                val controller = LifecycleCameraController(context)
                camera = controller
                controller.setEnabledUseCases(CameraController.IMAGE_ANALYSIS)
                controller.setImageAnalysisAnalyzer(executor) { frame ->
                    try {
                        val now = android.os.SystemClock.elapsedRealtime()
                        if (active.get() && now - lastFrame >= 180) {
                            lastFrame = now
                            val result = decodeFrame(frame, reader)
                            if (result != null) main.execute {
                                if (active.get()) {
                                    val code = SpaceInvite.parse(result)
                                    if (code == null) error = "QR không phải lời mời NoteCraft."
                                    else if (active.getAndSet(false)) received(code)
                                }
                            }
                        }
                    } finally {
                        frame.close()
                    }
                }
                view.controller = controller
                controller.bindToLifecycle(lifecycle)
                val ready = controller.initializationFuture
                ready.addListener({
                    if (active.get()) runCatching { ready.get() }.onFailure { error = unavailable }
                }, main)
            }.onFailure { error = unavailable }
            onDispose {
                active.set(false)
                camera?.clearImageAnalysisAnalyzer()
                view.controller = null
                camera?.unbind()
                executor.shutdown()
            }
        }
    }
    Text(error ?: "Đưa mã QR vào giữa khung hình", style = MaterialTheme.typography.bodyMedium)
    TextButton(onClick = onCancel) { Text("Nhập mã hoặc dán liên kết") }
}

// CameraX YUV 420 stores luminance in the first plane, with possible padding after each row.
private fun decodeFrame(frame: ImageProxy, reader: QRCodeReader): String? {
    val plane = frame.planes[0]
    val input = plane.buffer.duplicate()
    val data = ByteArray(frame.width * frame.height)
    for (y in 0 until frame.height) {
        input.position(y * plane.rowStride)
        input.get(data, y * frame.width, frame.width)
    }
    val source = PlanarYUVLuminanceSource(data, frame.width, frame.height, 0, 0, frame.width, frame.height, false)
    return try {
        reader.decode(BinaryBitmap(HybridBinarizer(source))).text
    } catch (_: ReaderException) {
        null
    } finally {
        reader.reset()
    }
}
