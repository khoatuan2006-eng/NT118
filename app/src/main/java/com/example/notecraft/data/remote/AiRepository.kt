package com.example.notecraft.data.remote

import com.google.gson.Gson
import com.example.notecraft.data.auth.AuthRepository
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.net.InetAddress
import kotlinx.coroutines.CancellationException
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.HttpException
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Lỗi đã đổi sang câu tiếng Việt để hiện thẳng lên giao diện. */
class AiException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * Nơi duy nhất app gọi máy chủ AI (Repository pattern).
 * App -> Retrofit/OkHttp -> máy chủ Node.js trên laptop -> Gemini.
 * Khóa Gemini nằm trên máy chủ, không nằm trong APK.
 */
class AiRepository(private val config: ServerConfig, private val auth: AuthRepository) {

    private val client = OkHttpClient.Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(130, TimeUnit.SECONDS)     // Gemini có thể trả lời chậm (server chờ tối đa 120 giây)
        .addInterceptor(HttpLoggingInterceptor().apply { level = HttpLoggingInterceptor.Level.BASIC })
        .build()

    private var cached: Pair<String, AiApi>? = null

    /** Tạo lại Retrofit khi địa chỉ máy chủ thay đổi. */
    @Synchronized
    private fun api(url: String): AiApi {
        if (url.isBlank()) throw AiException("Địa chỉ máy chủ trống.")
        cached?.let { (u, api) -> if (u == url) return api }
        val api = try {
            val address = url.toHttpUrl()
            require(address.isHttps && address.username.isEmpty() && address.password.isEmpty())
            require(address.encodedPath == "/" && address.query == null && address.fragment == null)
            // IP thay đổi theo hotspot. TLS vẫn xác minh tên và chứng chỉ đã ghim của laptop.
            val target = address.newBuilder().host("notecraft.invalid").build()
            val lanClient = client.newBuilder()
                .proxy(java.net.Proxy.NO_PROXY)
                .dns(object : okhttp3.Dns {
                    override fun lookup(hostname: String) = InetAddress.getAllByName(address.host).toList()
                })
                .connectionPool(okhttp3.ConnectionPool())
                .build()
            Retrofit.Builder()
                .baseUrl(target)
                .client(lanClient)
                .addConverterFactory(GsonConverterFactory.create())
                .build()
                .create(AiApi::class.java)
        } catch (e: IllegalArgumentException) {
            throw AiException("Địa chỉ máy chủ không hợp lệ: $url")
        }
        cached = url to api
        return api
    }

    suspend fun health(url: String = config.url.value): HealthResponse = call { api(ServerConfig.normalize(url)).health() }

    private suspend fun authorized(request: suspend (AiApi, String?) -> String?): String = call {
        val uid = auth.uid
        // Chỉ thử lại bước tìm đường bằng GET. Không gửi trùng nội dung ghi chú.
        val url = discover() ?: throw AiException(
            "Chưa kết nối được máy chủ AI. Hãy kiểm tra laptop đang chạy NoteCraft và hai máy cùng Wi-Fi."
        )
        if (uid != auth.uid) throw AiException("Tài khoản đã thay đổi.")
        val endpoint = api(url)
        suspend fun bearer(refresh: Boolean): String? {
            if (uid.isEmpty()) return null
            if (uid != auth.uid) throw AiException("Tài khoản đã thay đổi.")
            val token = try {
                auth.idToken(refresh)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                throw AiException("Không xác thực được tài khoản. Kiểm tra mạng và đăng nhập lại.")
            }
            if (token.isNullOrBlank() || uid != auth.uid) throw AiException("Vui lòng đăng nhập lại.")
            return "Bearer $token"
        }
        val result = try {
            request(endpoint, bearer(false))
        } catch (e: HttpException) {
            if (e.code() != 401 || uid.isEmpty()) throw e
            request(endpoint, bearer(true))
        }
        if (auth.uid != uid) throw AiException("Tài khoản đã thay đổi.")
        result.orEmptyReply()
    }

    suspend fun chat(message: String, history: List<Turn>, note: NoteContext?): String =
        authorized { api, token -> api.chat(token, ChatRequest(message, history, note)).reply }

    suspend fun summarize(title: String, content: String): String =
        authorized { api, token -> api.summarize(token, SummarizeRequest(title, content)).summary }

    suspend fun explain(latex: String, context: String?): String =
        authorized { api, token -> api.explain(token, ExplainRequest(latex, context)).explanation }

    suspend fun check(latex: String, uncertain: List<String>): String =
        authorized { api, token -> api.check(token, CheckRequest(latex, uncertain.take(60))).corrected }

    /** Xác minh máy chủ qua HTTPS trước khi gửi yêu cầu AI, kể cả khi đổi mạng. */
    suspend fun discover(): String? {
        var tlsFailed = false
        val url = chooseServer(
            saved = config.url.value,
            discover = { try { ServerDiscovery.find() } catch (_: IOException) { null } },
            reachable = { candidate ->
                try {
                    val response = health(candidate)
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

    private suspend fun <T> call(block: suspend () -> T): T = try {
        block()
    } catch (e: AiException) {
        throw e
    } catch (e: HttpException) {
        val body = e.response()?.errorBody()?.string()
        val message = runCatching { Gson().fromJson(body, ErrorResponse::class.java)?.error }.getOrNull()
        throw AiException(message ?: "Máy chủ báo lỗi HTTP ${e.code()}")
    } catch (e: javax.net.ssl.SSLException) {
        throw AiException("Không xác minh được máy chủ HTTPS. Kiểm tra chứng chỉ và phiên bản ứng dụng.", e)
    } catch (e: IOException) {
        throw AiException(
            "Không kết nối được máy chủ ${config.url.value}. Kiểm tra laptop đã chạy server, " +
                "điện thoại và laptop chung hotspot, và đã mở firewall."
        )
    }

    private fun String?.orEmptyReply(): String =
        if (isNullOrBlank()) throw AiException("Máy chủ trả về câu trả lời rỗng") else this
}
