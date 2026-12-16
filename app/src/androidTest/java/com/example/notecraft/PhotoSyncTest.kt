package com.example.notecraft

import android.graphics.Bitmap
import androidx.test.platform.app.InstrumentationRegistry
import com.example.notecraft.data.sync.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.util.UUID
import kotlin.random.Random

class PhotoSyncTest {
    @Test fun roundTrip() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val owner = UUID.randomUUID().toString()
        val file = "${UUID.randomUUID()}.jpg"
        val dir = photoDirectory(context, owner)
        dir.mkdirs()
        val local = dir.resolve(file)
        val saved = mutableMapOf<String, ByteArray>()
        var reads = 0
        val remote = object : PhotoStore {
            override suspend fun get(name: String): ByteArray? {
                reads++
                return saved[name]
            }

            override suspend fun put(name: String, bytes: ByteArray) {
                check(name !in saved)
                saved[name] = bytes
            }
        }
        val media = PhotoBackup(context)
        try {
            val random = Random(7)
            val bitmap = Bitmap.createBitmap(IntArray(1600 * 1200) { random.nextInt() or -16777216 },
                1600, 1200, Bitmap.Config.ARGB_8888)
            local.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it) }
            bitmap.recycle()
            val original = local.length()
            assertTrue(original > PHOTO_LIMIT)
            assertEquals(PhotoStatus(1, 1), media.sync(owner, remote, setOf(file)) { true })
            val cloud = saved.getValue(file)
            assertTrue(cloud.size <= PHOTO_LIMIT)
            assertEquals(original, local.length())
            media.sync(owner, remote, setOf(file)) { true }
            assertEquals(1, reads)
            check(local.delete())
            media.sync(owner, remote, setOf(file)) { true }
            assertArrayEquals(cloud, local.readBytes())
            assertNotNull(media.sync(owner, remote, setOf("${UUID.randomUUID()}.jpg")) { true }.issue)
        } finally {
            local.delete()
            dir.delete()
            context.getSharedPreferences("uploaded_photos", 0).edit().remove("$owner/$file").apply()
        }
    }
}
