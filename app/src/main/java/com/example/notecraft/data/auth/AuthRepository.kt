package com.example.notecraft.data.auth

import android.app.Activity
import android.content.Context
import androidx.core.content.edit
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import com.example.notecraft.R
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Tài khoản đang đăng nhập. [uid] do máy chủ NoteCraft cấp, dạng "google:<sub>". */
data class AppUser(
    val uid: String,
    val name: String?,
    val email: String?,
    val photoUrl: String?,
    val createdAt: Long?,
    val lastLogin: Long?,
)

/** Phiên đăng nhập máy chủ cấp: access token ngắn hạn + refresh token xoay vòng. */
data class SessionTokens(
    val accessToken: String,
    val accessExpiresAt: Long,
    val refreshToken: String,
)

/**
 * Lưu tài khoản và phiên đăng nhập của NoteCraft (không dùng Firebase).
 * - [googleIdToken]: lấy Google ID token bằng Credential Manager để gửi lên máy chủ.
 * - Máy chủ kiểm tra token với Google rồi cấp [SessionTokens]; ServerClient tự làm mới khi hết hạn.
 * Token nằm trong SharedPreferences riêng của app (sandbox, không sao lưu ra ngoài).
 */
class AuthRepository(private val context: Context) {

    private val prefs = context.getSharedPreferences("auth", Context.MODE_PRIVATE)

    private val _user = MutableStateFlow(readUser())
    val user: StateFlow<AppUser?> = _user

    /** uid hiện tại, chuỗi rỗng nếu chưa đăng nhập. */
    val uid: String get() = _user.value?.uid ?: ""

    /** Người dùng đã chọn "Dùng không cần tài khoản" ở màn hình đăng nhập. */
    var guestChosen: Boolean
        get() = prefs.getBoolean("guest", false)
        set(value) = prefs.edit { putBoolean("guest", value) }

    /** Lấy Google ID token (audience = Web client ID của máy chủ). */
    suspend fun googleIdToken(activity: Activity): String {
        val option = GetSignInWithGoogleOption.Builder(context.getString(R.string.google_web_client_id)).build()
        val request = GetCredentialRequest.Builder().addCredentialOption(option).build()
        val credential = CredentialManager.create(activity).getCredential(activity, request).credential
        if (credential !is CustomCredential ||
            credential.type != GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
        ) {
            error("Không nhận được tài khoản Google")
        }
        return GoogleIdTokenCredential.createFrom(credential.data).idToken
    }

    /** Lưu kết quả đăng nhập (gọi sau khi máy chủ nhận Google ID token). */
    @Synchronized
    fun saveSignIn(user: AppUser, tokens: SessionTokens) {
        prefs.edit(commit = true) {
            putString("uid", user.uid)
            putString("name", user.name)
            putString("email", user.email)
            putString("photo", user.photoUrl)
            putLong("created", user.createdAt ?: 0)
            putLong("lastLogin", user.lastLogin ?: 0)
            putTokens(tokens)
        }
        _user.value = user
    }

    /** Cập nhật tên hiển thị sau khi đổi trên máy chủ. */
    fun updateUser(user: AppUser) {
        if (user.uid != uid) return
        prefs.edit { putString("name", user.name); putString("email", user.email); putString("photo", user.photoUrl) }
        _user.value = user
    }

    @Synchronized
    fun tokens(expectedUid: String = uid): SessionTokens? {
        if (expectedUid.isEmpty() || expectedUid != uid) return null
        val access = prefs.getString("access", null) ?: return null
        val refresh = prefs.getString("refresh", null) ?: return null
        return SessionTokens(access, prefs.getLong("accessExp", 0), refresh)
    }

    /** Lưu token mới sau khi làm mới; bỏ qua nếu tài khoản đã đổi trong lúc chờ. */
    @Synchronized
    fun saveTokens(expectedUid: String, tokens: SessionTokens) {
        if (expectedUid != uid) return
        prefs.edit(commit = true) { putTokens(tokens) }
    }

    suspend fun signOut() {
        synchronized(this) {
            prefs.edit(commit = true) {
                listOf("uid", "name", "email", "photo", "created", "lastLogin", "access", "accessExp", "refresh")
                    .forEach(::remove)
                putBoolean("guest", false)
            }
            _user.value = null
        }
        runCatching { CredentialManager.create(context).clearCredentialState(ClearCredentialStateRequest()) }
    }

    private fun android.content.SharedPreferences.Editor.putTokens(tokens: SessionTokens) {
        putString("access", tokens.accessToken)
        putLong("accessExp", tokens.accessExpiresAt)
        putString("refresh", tokens.refreshToken)
    }

    private fun readUser(): AppUser? {
        val id = prefs.getString("uid", null)?.takeIf { it.isNotEmpty() } ?: return null
        return AppUser(
            id, prefs.getString("name", null), prefs.getString("email", null), prefs.getString("photo", null),
            prefs.getLong("created", 0).takeIf { it > 0 }, prefs.getLong("lastLogin", 0).takeIf { it > 0 },
        )
    }
}
