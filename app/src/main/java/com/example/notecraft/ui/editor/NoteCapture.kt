package com.example.notecraft.ui.editor

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import java.io.File
import java.util.UUID
import com.example.notecraft.data.sync.photoDirectory

@Composable
internal fun rememberCapture(vm: NoteEditorViewModel): () -> Unit {
    val context = LocalContext.current
    var pending by rememberSaveable { mutableStateOf<String?>(null) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        pending?.let { name ->
            val file = File(context.cacheDir, "capture/$name")
            if (ok) vm.attachPhoto(context.applicationContext, file) else file.delete()
        }
        pending = null
    }
    val launchCamera: () -> Unit = {
        vm.saveThen {
            val file = File(context.cacheDir, "capture/${UUID.randomUUID()}.jpg")
            runCatching {
                file.parentFile!!.mkdirs()
                file.createNewFile()
                pending = file.name
                camera.launch(FileProvider.getUriForFile(context, context.packageName + ".capture", file))
            }.onFailure {
                pending = null
                file.delete()
                Toast.makeText(context, "Không mở được máy ảnh", Toast.LENGTH_LONG).show()
            }
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        if (allowed) launchCamera()
        else Toast.makeText(context, "Cần quyền máy ảnh để chụp ảnh ghi chú", Toast.LENGTH_SHORT).show()
    }
    return {
        if (context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            launchCamera()
        } else permission.launch(Manifest.permission.CAMERA)
    }
}

// Limit memory and remove camera metadata (including GPS) before storing the attachment.
internal fun storePhoto(context: Context, owner: String, source: File): String {
    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(source.path, opts)
    require(opts.outWidth > 0 && opts.outHeight > 0)
    opts.inSampleSize = 1
    while (maxOf(opts.outWidth, opts.outHeight) / opts.inSampleSize > 3072) opts.inSampleSize *= 2
    opts.inJustDecodeBounds = false
    val exif = ExifInterface(source)
    val image = requireNotNull(BitmapFactory.decodeFile(source.path, opts))
    val transform = Matrix().apply {
        when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
            ExifInterface.ORIENTATION_ROTATE_90 -> postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { postRotate(90f); postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_TRANSVERSE -> { postRotate(90f); postScale(1f, -1f) }
        }
    }
    val upright = Bitmap.createBitmap(image, 0, 0, image.width, image.height, transform, true)
    if (image !== upright) image.recycle()
    val dest = File(photoDirectory(context, owner), source.name)
    try {
        dest.parentFile!!.mkdirs()
        dest.outputStream().use { check(upright.compress(Bitmap.CompressFormat.JPEG, 91, it)) }
        return "![Ảnh chụp](photos/${dest.name})"
    } catch (e: Exception) {
        dest.delete()
        throw e
    } finally {
        upright.recycle()
    }
}
