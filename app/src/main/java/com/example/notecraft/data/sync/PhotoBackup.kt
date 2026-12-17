package com.example.notecraft.data.sync

import android.content.Context
import androidx.core.content.edit
import com.example.notecraft.data.remote.AiException
import com.example.notecraft.data.remote.ServerClient
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import retrofit2.HttpException
import kotlinx.coroutines.CancellationException

internal interface PhotoStore {
    suspend fun get(name: String): ByteArray?
    suspend fun put(name: String, bytes: ByteArray)
}

internal class ServerPhotos(private val server: ServerClient.Session) : PhotoStore {
    override suspend fun get(name: String): ByteArray? = server.data { api, token ->
        val result = api.photo(token, name)
        when {
            result.code() == 404 -> { result.errorBody()?.close(); null }
            !result.isSuccessful -> throw HttpException(result)
            else -> checkNotNull(result.body()).use { it.bytes() }
        }
    }

    override suspend fun put(name: String, bytes: ByteArray) {
        val body = bytes.toRequestBody("image/jpeg".toMediaType())
        val uploaded = server.data { api, token -> api.upload(token, name, body) }
        check(uploaded.name == name)
    }
}

data class PhotoStatus(val total: Int, val synced: Int, val issue: String? = null)

internal class PhotoBackup(private val context: Context) {
    private val confirmed = context.getSharedPreferences("uploaded_photos", Context.MODE_PRIVATE)

    // Called on Dispatchers.IO. IDs are immutable. Only fetch unconfirmed or locally missing photos.
    suspend fun sync(uid: String, store: PhotoStore, names: Set<String>, active: () -> Boolean): PhotoStatus {
        val dir = photoDirectory(context, uid)
        val pending = names.filter { dir.resolve(it).length() == 0L || !confirmed.getBoolean("$uid/$it", false) }
        var synced = names.size - pending.size
        var issue: String? = null
        for (name in pending) {
            if (!active()) throw CancellationException()
            val file = dir.resolve(name)
            try {
                val remote = store.get(name)
                if (!active()) throw CancellationException()
                when {
                    remote != null -> {
                        validateJpeg(remote)
                        if (file.length() == 0L) file.savePhoto(remote)
                    }
                    file.length() > 0 -> {
                        val bytes = cloudPhoto(file)
                        if (!active()) throw CancellationException()
                        store.put(name, bytes)
                    }
                    else -> {
                        issue = "Hãy đồng bộ từ thiết bị còn giữ ảnh gốc."
                        continue
                    }
                }
                confirmed.edit { putBoolean("$uid/$name", true) }
                synced++
            } catch (e: CancellationException) {
                throw e
            } catch (e: AiException) {
                issue = e.message ?: "Chưa đồng bộ được ảnh."
                break
            } catch (_: Exception) {
                issue = "Không đọc hoặc lưu được một số ảnh."
            }
        }
        return PhotoStatus(names.size, synced, issue)
    }
}
