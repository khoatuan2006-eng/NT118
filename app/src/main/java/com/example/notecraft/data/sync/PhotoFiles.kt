package com.example.notecraft.data.sync

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID

internal const val PHOTO_LIMIT = 800 * 1024
private val attachment = Regex("""!\[[^\]\r\n]*]\(photos/([0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}\.jpg)\)""")

internal fun photoNames(notes: List<String>): Set<String> =
    notes.asSequence().flatMap { attachment.findAll(it) }.map { it.groupValues[1] }.toSet()

internal fun photoDirectory(context: Context, uid: String) =
    File(context.filesDir, "photos/" + UUID.nameUUIDFromBytes(uid.toByteArray()))

internal fun File.savePhoto(bytes: ByteArray) {
    val dir = requireNotNull(parentFile)
    dir.mkdirs()
    val temp = File.createTempFile("incoming", ".tmp", dir)
    try {
        temp.writeBytes(bytes)
        check(length() == 0L && temp.renameTo(this))
    } finally {
        temp.delete()
    }
}

internal fun validateJpeg(bytes: ByteArray) {
    require(bytes.size in 1..PHOTO_LIMIT)
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    require(bounds.outMimeType == "image/jpeg" && bounds.outWidth in 1..4096 && bounds.outHeight in 1..4096)
}

// NoteCapture already rotates the image and strips EXIF. Only compress the upload copy.
internal fun cloudPhoto(source: File): ByteArray {
    if (source.length() <= PHOTO_LIMIT) return source.readBytes().also(::validateJpeg)
    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(source.path, opts)
    require(opts.outMimeType == "image/jpeg")
    opts.inSampleSize = 1
    while (maxOf(opts.outWidth, opts.outHeight) / opts.inSampleSize > 2560) opts.inSampleSize *= 2
    opts.inJustDecodeBounds = false
    opts.inPreferredConfig = Bitmap.Config.RGB_565
    var image = requireNotNull(BitmapFactory.decodeFile(source.path, opts))
    try {
        while (true) {
            for (quality in listOf(88, 76, 64)) {
                val buffer = ByteArrayOutputStream()
                check(image.compress(Bitmap.CompressFormat.JPEG, quality, buffer))
                if (buffer.size() <= PHOTO_LIMIT) return buffer.toByteArray()
            }
            check(maxOf(image.width, image.height) > 512)
            val scaled = Bitmap.createScaledBitmap(image, maxOf(1, image.width*3/4), maxOf(1, image.height*3/4), true)
            image.recycle()
            image = scaled
        }
    } finally {
        image.recycle()
    }
}

/** Chuyển ảnh của các tài khoản [owners] sang thư mục ảnh của [to] (dùng khi nâng cấp DB v4). */
internal fun movePhotos(context: Context, owners: List<String>, to: String) {
    val target = photoDirectory(context, to)
    for (owner in owners) {
        val source = photoDirectory(context, owner)
        for (file in source.listFiles().orEmpty()) {
            val dest = target.resolve(file.name)
            if (dest.length() == 0L) runCatching { dest.savePhoto(file.readBytes()) }
        }
    }
}
