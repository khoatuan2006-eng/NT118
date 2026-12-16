package com.example.notecraft.data.auth

import android.app.Activity
import android.content.Context
import androidx.core.content.edit
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.tasks.await

// Firebase Auth owns the profile, including the real account creation and sign-in times.
data class AppUser(
    val uid: String,
    val name: String?,
    val email: String?,
    val photoUrl: String?,
    val createdAt: Long?,
    val lastLogin: Long?,
)

/**
 * Đăng nhập Google bằng Credential Manager rồi đổi sang tài khoản Firebase.
 * Nếu project chưa có google-services.json thì [firebaseReady] = false
 * và app chạy ở chế độ không tài khoản.
 */
class AuthRepository(private val context: Context) {

    val firebaseReady: Boolean = FirebaseApp.getApps(context).isNotEmpty()
    private val auth: FirebaseAuth? = if (firebaseReady) FirebaseAuth.getInstance() else null
    private val prefs = context.getSharedPreferences("auth", Context.MODE_PRIVATE)

    private val _user = MutableStateFlow(auth?.currentUser?.toAppUser())
    val user: StateFlow<AppUser?> = _user

    /** uid hiện tại, chuỗi rỗng nếu chưa đăng nhập. */
    val uid: String get() = _user.value?.uid ?: ""

    /** Người dùng đã chọn "Dùng không cần tài khoản" ở màn hình đăng nhập. */
    var guestChosen: Boolean
        get() = prefs.getBoolean("guest", false)
        set(value) = prefs.edit { putBoolean("guest", value) }

    init {
        auth?.addAuthStateListener { _user.value = it.currentUser?.toAppUser() }
    }

    suspend fun signInWithGoogle(activity: Activity) {
        val firebaseAuth = auth
            ?: error("Chưa cấu hình Firebase: thiếu file app/google-services.json")

        // default_web_client_id do plugin google-services sinh ra từ google-services.json
        val clientIdRes = context.resources.getIdentifier("default_web_client_id", "string", context.packageName)
        if (clientIdRes == 0) {
            error("Thiếu Web client ID. Bật Google trong Firebase Authentication rồi tải lại google-services.json")
        }

        val option = GetSignInWithGoogleOption.Builder(context.getString(clientIdRes)).build()
        val request = GetCredentialRequest.Builder().addCredentialOption(option).build()
        val credential = CredentialManager.create(activity).getCredential(activity, request).credential

        if (credential !is CustomCredential ||
            credential.type != GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
        ) {
            error("Không nhận được tài khoản Google")
        }
        val idToken = GoogleIdTokenCredential.createFrom(credential.data).idToken
        firebaseAuth.signInWithCredential(GoogleAuthProvider.getCredential(idToken, null)).await()
        _user.value = firebaseAuth.currentUser?.toAppUser()
    }

    suspend fun idToken(forceRefresh: Boolean = false, expectedUid: String = uid): String? {
        val current = auth?.currentUser ?: return null
        if (current.uid != expectedUid) return null
        val token = current.getIdToken(forceRefresh).await().token
        return token?.takeIf { auth.currentUser?.uid == current.uid }
    }

    suspend fun signOut() {
        auth?.signOut()
        _user.value = null
        guestChosen = false
        runCatching { CredentialManager.create(context).clearCredentialState(ClearCredentialStateRequest()) }
    }

    private fun FirebaseUser.toAppUser() = AppUser(
        uid, displayName, email, photoUrl?.toString(),
        metadata?.creationTimestamp, metadata?.lastSignInTimestamp,
    )
}
