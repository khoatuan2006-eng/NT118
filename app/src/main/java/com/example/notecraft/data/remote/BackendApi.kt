package com.example.notecraft.data.remote

import com.example.notecraft.data.local.NoteEntity
import okhttp3.RequestBody
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query

interface BackendApi : AiApi {
    @GET("api/ping")
    suspend fun ping(): HealthResponse

    @GET("api/users/me")
    suspend fun profile(@Header("Authorization") token: String): Profile

    @PUT("api/users/me")
    suspend fun rename(@Header("Authorization") token: String, @Body body: ProfileName): Profile

    @POST("api/sync")
    suspend fun push(@Header("Authorization") token: String, @Body body: NoteChange): PushResult

    @GET("api/notes")
    suspend fun notes(
        @Header("Authorization") token: String,
        @Query("since") since: Long? = null,
        @Query("after") after: String? = null,
        @Query("seconds") seconds: Long? = null,
        @Query("nanos") nanos: Int? = null,
        @Query("limit") limit: Int = 20,
    ): NotePage

    @GET("api/images/{name}")
    suspend fun image(@Header("Authorization") token: String, @Path("name") name: String): Response<ResponseBody>

    @POST("api/images")
    suspend fun upload(
        @Header("Authorization") token: String,
        @Header("X-Image-Name") name: String,
        @Body jpeg: RequestBody,
    ): UploadedImage
}

data class Profile(val uid: String, val name: String?)
data class ProfileName(val name: String)
data class UploadedImage(val name: String)
data class NoteChange(val note: CloudNote, val baseHash: String)
data class PushResult(val note: CloudNote, val action: String)
data class NoteCursor(val after: String, val seconds: Long?, val nanos: Int?)
data class NotePage(val items: List<CloudNote>, val next: NoteCursor?, val readSeconds: Long)

// Local-only fields (UID, reminder, dirty state) never cross the wire.
data class CloudNote(
    val id: String, val title: String, val content: String, val category: String,
    val pinned: Boolean, val createdAt: Long, val updatedAt: Long, val isDeleted: Boolean,
) {
    constructor(n: NoteEntity) : this(n.id, n.title, n.content, n.category, n.pinned, n.createdAt, n.updatedAt, n.isDeleted)

    fun local(uid: String) = NoteEntity(
        id = id, userId = uid, title = title, content = content, category = category,
        pinned = pinned, createdAt = createdAt, updatedAt = updatedAt, isDeleted = isDeleted, dirty = false,
    )
}
