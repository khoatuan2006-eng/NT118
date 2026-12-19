package com.example.notecraft.data.sync

import android.content.Context
import androidx.core.content.edit
import com.example.notecraft.data.remote.AiException
import com.example.notecraft.data.remote.ServerClient
import kotlinx.coroutines.CancellationException
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import retrofit2.HttpException

internal interface AudioStore {
    suspend fun get(name: String): ByteArray?
    suspend fun put(name: String, bytes: ByteArray)
    suspend fun delete(name: String)
}

internal class ServerAudio(private val server: ServerClient.Session) : AudioStore {
    override suspend fun get(name: String): ByteArray? = server.data { api, token ->
        val result = api.audio(token, name)
        when {
            result.code() == 404 -> { result.errorBody()?.close(); null }
            !result.isSuccessful -> throw HttpException(result)
            else -> checkNotNull(result.body()).use { it.bytes() }
        }
    }

    override suspend fun put(name: String, bytes: ByteArray) {
        val uploaded = server.data { api, token -> api.uploadAudio(token, name, bytes.toRequestBody("audio/mp4".toMediaType())) }
        check(uploaded.name == name)
    }

    override suspend fun delete(name: String) {
        server.data { api, token ->
            val result = api.deleteAudio(token, name)
            if (!result.isSuccessful && result.code() != 404) throw HttpException(result)
        }
    }
}

/**
 * Giống PhotoBackup: tải lên bản ghi chưa có trên máy chủ, tải về bản ghi máy này còn thiếu.
 * Sau đó dọn các file không còn ghi chú nào (kể cả thùng rác) trỏ tới, trên máy và trên máy chủ.
 */
internal class AudioBackup(private val context: Context) {
    private val confirmed = context.getSharedPreferences("uploaded_audio", Context.MODE_PRIVATE)

    suspend fun sync(uid: String, store: AudioStore, names: Set<String>, active: () -> Boolean): PhotoStatus {
        val dir = audioDirectory(context, uid)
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
                        validateM4a(remote)
                        if (file.length() == 0L) file.savePhoto(remote)
                    }
                    file.length() > 0 -> {
                        val bytes = file.readBytes().also(::validateM4a)
                        store.put(name, bytes)
                    }
                    else -> {
                        issue = "Hãy đồng bộ từ thiết bị đã ghi âm."
                        continue
                    }
                }
                confirmed.edit { putBoolean("$uid/$name", true) }
                synced++
            } catch (e: CancellationException) {
                throw e
            } catch (e: AiException) {
                issue = e.message ?: "Chưa đồng bộ được ghi âm."
                break
            } catch (_: Exception) {
                issue = "Không đọc hoặc lưu được một số bản ghi âm."
            }
        }
        if (issue == null) cleanUp(uid, store, names, active)
        return PhotoStatus(names.size, synced, issue)
    }

    /** Xóa bản ghi mồ côi đã cũ hơn [minAgeMs] (để không đụng bản vừa gỡ khỏi ghi chú rồi hoàn tác). */
    private suspend fun cleanUp(uid: String, store: AudioStore, names: Set<String>, active: () -> Boolean,
                                minAgeMs: Long = 24 * 60 * 60 * 1000L) {
        val cutoff = System.currentTimeMillis() - minAgeMs
        for (file in audioDirectory(context, uid).listFiles().orEmpty()) {
            if (!active()) return
            if (file.name in names || !audioPath.matches("audio/" + file.name) || file.lastModified() > cutoff) continue
            try {
                if (confirmed.getBoolean("$uid/${file.name}", false)) store.delete(file.name)
                file.delete()
                confirmed.edit { remove("$uid/${file.name}") }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                return
            }
        }
    }
}
