package com.example.notecraft.data.remote

import com.google.gson.Gson
import com.example.notecraft.data.auth.AuthRepository
import com.example.notecraft.data.auth.SessionTokens
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.net.InetAddress
import kotlinx.coroutines.CancellationException
import okhttp3.OkHttpClient
import retrofit2.HttpException
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Lỗi đã đổi sang câu tiếng Việt để hiện thẳng lên giao diện. */
class AiException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** One verified HTTPS transport shared by AI and data requests. */
class ServerClient(private val config: ServerConfig, private val auth: AuthRepository) {

    private val client = OkHttpClient.Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(130, TimeUnit.SECONDS)     // Gemini có thể trả lời chậm (server chờ tối đa 120 giây)
        .build()

    private var cached: Pair<String, BackendApi>? = null

    /** Tạo lại Retrofit khi địa chỉ máy chủ thay đổi. */
    @Synchronized
    private fun api(url: String): BackendApi {
        if (url.isBlank()) throw AiException("Địa chỉ máy chủ trống.")
        cached?.let { (u, api) -> if (u == url) return api }
        val api = try {
            val address = url.toHttpUrl()
            require(address.isHttps && address.username.isEmpty() && address.password.isEmpty())
            require(address.encodedPath == "/" && address.query == null && address.fragment == null)
            val (target, http) = if (ServerConfig.isIpAddress(address.host)) {
                // Máy chủ LAN: IP thay đổi theo hotspot. TLS vẫn xác minh tên và chứng chỉ đã ghim của laptop
                // (network_security_config.xml, tên notecraft.invalid).
                address.newBuilder().host("notecraft.invalid").build() to client.newBuilder()
                    .proxy(java.net.Proxy.NO_PROXY)
                    .dns(object : okhttp3.Dns {
                        override fun lookup(hostname: String) = InetAddress.getAllByName(address.host).toList()
                    })
                    .connectionPool(okhttp3.ConnectionPool())
                    .build()
            } else {
                // Máy chủ công khai theo tên miền: DNS và chứng chỉ CA thông thường của hệ thống.
                address to client
            }
            Retrofit.Builder()
                .baseUrl(target)
                .client(http)
                .addConverterFactory(GsonConverterFactory.create())
                .build()
                .create(BackendApi::class.java)
        } catch (e: IllegalArgumentException) {
            throw AiException("Địa chỉ máy chủ không hợp lệ: $url")
        }
        cached = url to api
        return api
    }

    suspend fun health(url: String? = null): HealthResponse = call { api(ServerConfig.normalize(url ?: config.url.value)).health() }

    suspend fun connect(uid: String = auth.uid): Session {
        val url = discover() ?: throw AiException(
            "Chưa kết nối được máy chủ NoteCraft. Kiểm tra máy chủ và kết nối mạng."
        )
        if (uid != auth.uid) throw AiException("Tài khoản đã thay đổi.")
        return Session(uid, api(url))
    }

    /** Đổi Google ID token lấy phiên đăng nhập NoteCraft (chưa cần token). */
    suspend fun login(idToken: String, deviceName: String?): LoginResponse {
        val url = discover() ?: throw AiException("Chưa kết nối được máy chủ NoteCraft. Kiểm tra máy chủ và kết nối mạng.")
        return call { api(url).loginGoogle(GoogleLogin(idToken, deviceName)) }
    }

    /** Gửi mã đăng nhập tới email. Lỗi trả về dạng [EmailReply], không ném ra. */
    suspend fun emailStart(email: String): EmailReply<EmailStarted> = emailCall { it.emailStart(EmailStart(email)) }

    /** Đổi mã 6 số lấy phiên đăng nhập NoteCraft. */
    suspend fun emailVerify(email: String, code: String, deviceName: String?): EmailReply<LoginResponse> =
        emailCall { it.emailVerify(EmailVerify(email, code, deviceName)) }

    private suspend fun <T> emailCall(request: suspend (BackendApi) -> T): EmailReply<T> {
        val url = try {
            discover()
        } catch (e: AiException) {
            return EmailReply.Problem(0, null, e.message)
        } ?: return EmailReply.Problem(0, null, NO_SERVER)
        return try {
            EmailReply.Ok(request(api(url)))
        } catch (e: CancellationException) {
            throw e
        } catch (e: HttpException) {
            val problem = runCatching {
                Gson().fromJson(e.response()?.errorBody()?.string(), EmailProblem::class.java)
            }.getOrNull()
            EmailReply.Problem(e.code(), problem?.code, problem?.error, problem?.attemptsLeft, problem?.retryAfterSec)
        } catch (e: javax.net.ssl.SSLException) {
            EmailReply.Problem(0, null, "Không xác minh được máy chủ HTTPS. Kiểm tra chứng chỉ và phiên bản ứng dụng.")
        } catch (_: IOException) {
            EmailReply.Offline
        } catch (e: AiException) {
            EmailReply.Problem(0, null, e.message)
        }
    }

    /** Chỉ một lần làm mới token tại một thời điểm: refresh token xoay vòng nên dùng 2 lần sẽ bị thu hồi. */
    private val refreshLock = Mutex()

    private suspend fun refreshed(api: BackendApi, uid: String, stale: SessionTokens): SessionTokens = refreshLock.withLock {
        val current = auth.tokens(uid) ?: throw AiException("Vui lòng đăng nhập lại.")
        if (current.refreshToken != stale.refreshToken) return@withLock current // lần khác vừa làm mới xong
        val fresh = try {
            api.refresh(RefreshRequest(current.refreshToken))
        } catch (e: HttpException) {
            if (e.code() == 401) throw AiException("Phiên đăng nhập đã hết hạn. Hãy đăng nhập lại.", e)
            throw e
        }
        SessionTokens(fresh.accessToken, fresh.accessExpiresAt, fresh.refreshToken).also { auth.saveTokens(uid, it) }
    }

    inner class Session internal constructor(private val uid: String, private val endpoint: BackendApi) {
        suspend fun <T> data(request: suspend (BackendApi, String) -> T): T = send { api, token ->
            request(api, token ?: throw AiException("Vui lòng đăng nhập lại."))
        }

        /** Gửi kèm access token; sắp hết hạn hoặc bị 401 thì làm mới một lần rồi gửi lại. */
        internal suspend fun <T> send(request: suspend (BackendApi, String?) -> T): T = call {
            if (uid != auth.uid) throw AiException("Tài khoản đã thay đổi.")
            if (uid.isEmpty()) return@call request(endpoint, null)
            var tokens = auth.tokens(uid) ?: throw AiException("Vui lòng đăng nhập lại.")
            if (tokens.accessExpiresAt - 60_000 < System.currentTimeMillis()) tokens = refreshed(endpoint, uid, tokens)
            val result = try {
                request(endpoint, "Bearer ${tokens.accessToken}")
            } catch (e: HttpException) {
                if (e.code() != 401) throw e
                request(endpoint, "Bearer ${refreshed(endpoint, uid, tokens).accessToken}")
            }
            if (auth.uid != uid) throw AiException("Tài khoản đã thay đổi.")
            result
        }
    }

    /** Xác minh máy chủ qua HTTPS trước khi gửi yêu cầu, kể cả khi đổi mạng. */
    suspend fun discover(): String? {
        var tlsFailed = false
        val url = chooseServer(
            saved = config.url.value,
            preset = ServerConfig.PRESET,
            discover = { try { ServerDiscovery.find() } catch (_: IOException) { null } },
            reachable = { candidate ->
                try {
                    val response = call { api(candidate).ping() }
                    response.ok == true && response.name == "NoteCraft"
                } catch (e: AiException) {
                    if (e.cause is javax.net.ssl.SSLException) tlsFailed = true
                    false
                }
            },
        )
        if (url != null && url != config.url.value) config.save(url)
        if (url == null && tlsFailed) {
            throw AiException("Không xác minh được HTTPS. Hãy kiểm tra phiên bản máy chủ và ứng dụng.")
        }
        return url
    }

    private companion object {
        const val NO_SERVER = "Chưa kết nối được máy chủ NoteCraft. Kiểm tra máy chủ và kết nối mạng."
    }

    private suspend fun <T> call(block: suspend () -> T): T = try {
        block()
    } catch (e: AiException) {
        throw e
    } catch (e: HttpException) {
        val body = e.response()?.errorBody()?.string()
        val message = runCatching { Gson().fromJson(body, ErrorResponse::class.java)?.error }.getOrNull()
        throw AiException(message ?: "Máy chủ báo lỗi HTTP ${e.code()}", e)
    } catch (e: javax.net.ssl.SSLException) {
        throw AiException("Không xác minh được máy chủ HTTPS. Kiểm tra chứng chỉ và phiên bản ứng dụng.", e)
    } catch (e: IOException) {
        val url = config.url.value
        val lan = runCatching { ServerConfig.isIpAddress(url.toHttpUrl().host) }.getOrDefault(true)
        throw AiException(
            if (lan) {
                "Không kết nối được máy chủ $url. Kiểm tra laptop đã chạy server, " +
                    "điện thoại và laptop chung hotspot, và đã mở firewall."
            } else {
                "Không kết nối được máy chủ $url. Kiểm tra kết nối Internet rồi thử lại."
            },
            e,
        )
    }
}

/** Kết quả gọi API đăng nhập bằng email: thành công, lỗi có mã từ máy chủ, hoặc không có mạng. */
sealed interface EmailReply<out T> {
    data class Ok<T>(val value: T) : EmailReply<T>
    /** [status] = 0 khi chưa tới được máy chủ. */
    data class Problem(
        val status: Int,
        val code: String?,
        val message: String?,
        val attemptsLeft: Int? = null,
        val retryAfterSec: Int? = null,
    ) : EmailReply<Nothing>
    data object Offline : EmailReply<Nothing>
}

/** Thân lỗi RFC 9457 của máy chủ, kèm các trường riêng của đăng nhập email. */
private data class EmailProblem(val code: String?, val error: String?, val attemptsLeft: Int?, val retryAfterSec: Int?)
