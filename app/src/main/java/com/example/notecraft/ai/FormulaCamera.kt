package com.example.notecraft.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.UseCaseGroup
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Khung hướng dẫn: rộng 88% khung xem trước, tỉ lệ rộng:cao = 3.5:1, nằm giữa. */
private const val GUIDE_WIDTH = 0.88f
private const val GUIDE_RATIO = 3.5f

/** Giữ đối tượng chụp ảnh để nút "Chụp" bên ngoài gọi được. */
class CameraController {
    internal var capture: ImageCapture? = null
    internal var camera: Camera? = null
    var torchOn = false
        private set

    fun toggleTorch() {
        val cam = camera ?: return
        if (!cam.cameraInfo.hasFlashUnit()) return
        torchOn = !torchOn
        cam.cameraControl.enableTorch(torchOn)
    }

    /** Chụp, cắt theo vùng nhìn thấy và theo khung hướng dẫn, trả về Bitmap đã xoay đúng chiều. */
    fun takePicture(context: Context, onPicture: (Bitmap) -> Unit, onFail: (String) -> Unit) {
        val cap = capture ?: return onFail("Máy ảnh chưa sẵn sàng")
        cap.takePicture(ContextCompat.getMainExecutor(context), object : ImageCapture.OnImageCapturedCallback() {
            override fun onCaptureSuccess(image: ImageProxy) {
                try { onPicture(cropToGuide(image)) }
                catch (e: Exception) { onFail("Không xử lý được ảnh: ${e.message}") }
                finally { image.close() }
            }
            override fun onError(exception: ImageCaptureException) { onFail("Chụp ảnh lỗi: ${exception.message}") }
        })
    }

    private fun cropToGuide(image: ImageProxy): Bitmap {
        var bmp = image.toBitmap()
        // 1) Cắt theo vùng đang hiển thị trên màn hình (cropRect do ViewPort đặt), nếu toBitmap() chưa cắt
        val r = image.cropRect
        if (bmp.width == image.width && bmp.height == image.height &&
            (r.width() < bmp.width || r.height() < bmp.height)) {
            bmp = Bitmap.createBitmap(bmp, r.left, r.top, r.width(), r.height())
        }
        // 2) Xoay về đúng chiều người dùng nhìn
        val rot = image.imageInfo.rotationDegrees
        if (rot != 0) bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(rot.toFloat()) }, true)
        // 3) Cắt theo khung hướng dẫn, nới thêm một chút lề (bước chuẩn hóa sẽ tự cắt sát nét chữ)
        val gw = bmp.width * GUIDE_WIDTH * 1.04f
        val gh = bmp.width * GUIDE_WIDTH / GUIDE_RATIO * 1.25f
        val w = min(bmp.width.toFloat(), gw).roundToInt()
        val h = min(bmp.height.toFloat(), gh).roundToInt()
        val x = max(0, (bmp.width - w) / 2); val y = max(0, (bmp.height - h) / 2)
        return Bitmap.createBitmap(bmp, x, y, w, h)
    }
}

/** Xem trước camera (CameraX) với khung hướng dẫn đặt công thức vào. */
@Composable
fun FormulaCamera(controller: CameraController, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val previewView = remember {
        PreviewView(context).apply { scaleType = PreviewView.ScaleType.FILL_CENTER }
    }

    DisposableEffect(owner) {
        val future = ProcessCameraProvider.getInstance(context)
        var provider: ProcessCameraProvider? = null
        future.addListener({
            val p = future.get(); provider = p
            // post: đợi PreviewView có kích thước để lấy ViewPort (vùng thực sự nhìn thấy)
            previewView.post {
                val preview = Preview.Builder().build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
                val capture = ImageCapture.Builder()
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                    .build()
                val group = UseCaseGroup.Builder().addUseCase(preview).addUseCase(capture)
                previewView.viewPort?.let { group.setViewPort(it) }
                try {
                    p.unbindAll()
                    controller.camera = p.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, group.build())
                    controller.capture = capture
                } catch (_: Exception) {
                    controller.capture = null
                }
            }
        }, ContextCompat.getMainExecutor(context))
        onDispose {
            provider?.unbindAll()
            controller.capture = null; controller.camera = null
        }
    }

    Box(modifier.clip(MaterialTheme.shapes.large)) {
        AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())
        Canvas(Modifier.fillMaxSize()) {
            val gw = size.width * GUIDE_WIDTH
            val gh = gw / GUIDE_RATIO
            val topLeft = Offset((size.width - gw) / 2, (size.height - gh) / 2)
            val hole = Path().apply {
                addRoundRect(androidx.compose.ui.geometry.RoundRect(topLeft.x, topLeft.y, topLeft.x + gw, topLeft.y + gh, CornerRadius(12.dp.toPx())))
            }
            clipPath(hole, clipOp = ClipOp.Difference) { drawRect(Color(0x99000000)) }
            drawRoundRect(Color.White, topLeft, Size(gw, gh), CornerRadius(12.dp.toPx()), style = Stroke(2.dp.toPx()))
        }
        Text(
            "Đặt một công thức vào khung, giấy trắng, đủ sáng",
            color = Color.White,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.align(Alignment.BottomCenter).padding(10.dp),
        )
    }
}

/** Đọc ảnh từ thư viện, tự xoay theo EXIF, thu nhỏ cạnh dài về tối đa [maxSide]. */
fun loadBitmap(context: Context, uri: Uri, maxSide: Int = 2000): Bitmap =
    if (Build.VERSION.SDK_INT >= 28) {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { dec, info, _ ->
            dec.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val s = max(info.size.width, info.size.height).toFloat() / maxSide
            if (s > 1f) dec.setTargetSize((info.size.width / s).toInt(), (info.size.height / s).toInt())
        }
    } else {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri).use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        context.contentResolver.openInputStream(uri).use { BitmapFactory.decodeStream(it, null, opts) }
            ?: error("Không đọc được ảnh")
    }
