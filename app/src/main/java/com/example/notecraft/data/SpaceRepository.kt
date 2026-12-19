package com.example.notecraft.data

import com.example.notecraft.data.auth.AuthRepository
import com.example.notecraft.data.remote.AiException
import com.example.notecraft.data.remote.CreateCommentRequest
import com.example.notecraft.data.remote.CreatePostRequest
import com.example.notecraft.data.remote.CreateReportRequest
import com.example.notecraft.data.remote.CreateSessionRequest
import com.example.notecraft.data.remote.CreateSpaceRequest
import com.example.notecraft.data.remote.ForkResponse
import com.example.notecraft.data.remote.JoinSpaceRequest
import com.example.notecraft.data.remote.PostCommentDto
import com.example.notecraft.data.remote.ServerClient
import com.example.notecraft.data.remote.SessionDetailResponse
import com.example.notecraft.data.remote.SessionSummary
import com.example.notecraft.data.remote.SpaceDetailResponse
import com.example.notecraft.data.remote.SpacePostDto
import com.example.notecraft.data.remote.SpaceSessionDto
import com.example.notecraft.data.remote.SpaceSummary
import com.example.notecraft.data.remote.UpdateMasterRequest
import com.example.notecraft.data.remote.UpdateSpaceRequest
import com.example.notecraft.data.remote.VoteResponse
import com.example.notecraft.data.sync.SyncManager
import retrofit2.HttpException

/**
 * Thao tác Phòng học / Phòng họp (Space -> Session -> Post -> Vote / Comment / Fork / Report).
 * Các thao tác này cần mạng. Riêng Fork sẽ gọi sync() ngay để bài vừa chép về xuất hiện trong Room.
 */
class SpaceRepository(
    private val auth: AuthRepository,
    private val client: ServerClient,
    private val sync: SyncManager,
) {
    val isSignedIn get() = auth.uid.isNotEmpty()
    val currentUid get() = auth.uid

    suspend fun listSpaces(): List<SpaceSummary> {
        requireAccount()
        return client.connect().data { api, token -> api.spaces(token) }.spaces
    }

    suspend fun createSpace(name: String, description: String = ""): SpaceSummary {
        requireAccount()
        val cleanName = name.trim()
        if (cleanName.isEmpty()) throw AiException("Nhập tên phòng.")
        return client.connect().data { api, token ->
            api.createSpace(token, CreateSpaceRequest(cleanName, description.trim()))
        }
    }

    suspend fun joinSpace(joinCode: String): SpaceSummary {
        requireAccount()
        val code = joinCode.trim().uppercase()
        if (code.length < 4) throw AiException("Mã phòng tối thiểu 4 ký tự.")
        return client.connect().data { api, token ->
            api.joinSpace(token, JoinSpaceRequest(code))
        }
    }

    suspend fun getSpace(spaceId: String): SpaceDetailResponse {
        requireAccount()
        return client.connect().data { api, token -> api.spaceDetail(token, spaceId) }
    }

    suspend fun updateSpace(spaceId: String, name: String? = null, description: String? = null, isArchived: Boolean? = null): SpaceSummary {
        requireAccount()
        return client.connect().data { api, token ->
            api.updateSpace(token, spaceId, UpdateSpaceRequest(name?.trim(), description?.trim(), isArchived))
        }
    }

    suspend fun removeMember(spaceId: String, userUid: String = "me") {
        requireAccount()
        client.connect().data { api, token ->
            val res = api.removeSpaceMember(token, spaceId, userUid)
            if (!res.isSuccessful && res.code() != 404) throw HttpException(res)
        }
    }

    suspend fun createSession(spaceId: String, title: String): SessionSummary {
        requireAccount()
        val clean = title.trim()
        if (clean.isEmpty()) throw AiException("Nhập tên buổi học hoặc cuộc họp.")
        return client.connect().data { api, token ->
            api.createSession(token, spaceId, CreateSessionRequest(clean))
        }
    }

    suspend fun getSession(sessionId: String): SessionDetailResponse {
        requireAccount()
        return client.connect().data { api, token -> api.sessionDetail(token, sessionId) }
    }

    suspend fun updateMaster(sessionId: String, masterMarkdown: String): SpaceSessionDto {
        requireAccount()
        return client.connect().data { api, token ->
            api.updateSessionMaster(token, sessionId, UpdateMasterRequest(masterMarkdown))
        }
    }

    suspend fun createPost(sessionId: String, title: String, content: String): SpacePostDto {
        requireAccount()
        val cleanContent = content.trim()
        if (cleanContent.isEmpty()) throw AiException("Nhập nội dung thẻ ghi chú.")
        return client.connect().data { api, token ->
            api.createPost(token, sessionId, CreatePostRequest(title.trim(), cleanContent))
        }
    }

    suspend fun deletePost(postId: String) {
        requireAccount()
        client.connect().data { api, token ->
            val res = api.deletePost(token, postId)
            if (!res.isSuccessful && res.code() != 404) throw HttpException(res)
        }
    }

    suspend fun toggleVote(postId: String): VoteResponse {
        requireAccount()
        return client.connect().data { api, token -> api.toggleVote(token, postId) }
    }

    suspend fun listComments(postId: String): List<PostCommentDto> {
        requireAccount()
        return client.connect().data { api, token -> api.postComments(token, postId) }.comments
    }

    suspend fun createComment(postId: String, content: String): PostCommentDto {
        requireAccount()
        val clean = content.trim()
        if (clean.isEmpty()) throw AiException("Nhập nội dung bình luận.")
        return client.connect().data { api, token ->
            api.createComment(token, postId, CreateCommentRequest(clean))
        }
    }

    /** Chép thẻ ghi chú về sổ cá nhân trên server rồi đồng bộ ngay để mở được trong Room. */
    suspend fun forkPost(postId: String): ForkResponse {
        requireAccount()
        val forked = client.connect().data { api, token -> api.forkPost(token, postId) }
        runCatching { sync.sync() }
        return forked
    }

    /** Chép bản tổng hợp chuẩn của buổi về sổ cá nhân rồi đồng bộ ngay. */
    suspend fun forkMaster(sessionId: String): ForkResponse {
        requireAccount()
        val forked = client.connect().data { api, token -> api.forkSessionMaster(token, sessionId) }
        runCatching { sync.sync() }
        return forked
    }

    suspend fun report(targetType: String, targetId: String, reason: String) {
        requireAccount()
        val clean = reason.trim()
        if (clean.length < 3) throw AiException("Hãy nhập lý do báo cáo (ít nhất 3 ký tự).")
        client.connect().data { api, token ->
            api.reportContent(token, CreateReportRequest(targetType, targetId, clean))
        }
    }

    private fun requireAccount() {
        if (auth.uid.isEmpty()) throw AiException("Hãy đăng nhập để dùng Phòng nhóm.")
    }
}
