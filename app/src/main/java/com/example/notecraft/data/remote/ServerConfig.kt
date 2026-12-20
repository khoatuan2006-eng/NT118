package com.example.notecraft.data.remote

import android.content.Context
import androidx.core.content.edit
import com.example.notecraft.BuildConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Lưu địa chỉ máy chủ mà app gọi tới. Có hai loại:
 * - Máy chủ LAN (laptop qua hotspot), địa chỉ là IP, ví dụ https://192.168.137.1:3000:
 *   xác minh bằng chứng chỉ tự ký đã đóng gói trong app.
 * - Máy chủ công khai, địa chỉ là tên miền, ví dụ https://notecraft.example.com:
 *   xác minh bằng chứng chỉ CA thông thường của Android (Let's Encrypt, Cloudflare...).
 */
class ServerConfig(context: Context) {
    private val prefs = context.getSharedPreferences("server", Context.MODE_PRIVATE)

    private val _url = MutableStateFlow(
        normalize(prefs.getString(KEY, "").orEmpty()).ifBlank { PRESET.ifBlank { HOTSPOT } }
    )
    val url: StateFlow<String> = _url

    fun save(value: String) {
        val normalized = normalize(value)
        prefs.edit { putString(KEY, normalized) }
        _url.value = normalized
    }

    companion object {
        private const val KEY = "url"
        const val DEFAULT_PORT = 3000
        const val HOTSPOT = "https://192.168.137.1:3000"

        // Khai báo trước PRESET: PRESET gọi normalize() ngay khi khởi tạo companion.
        private val IPV4 = Regex("""^\d{1,3}(\.\d{1,3}){3}$""")

        /** Máy chủ công khai đóng gói sẵn khi build (gradle.properties: notecraft.serverUrl). Trống = không có. */
        val PRESET: String = normalize(BuildConfig.SERVER_URL)

        /** Host là địa chỉ IP (máy chủ LAN) chứ không phải tên miền. */
        fun isIpAddress(host: String): Boolean {
            val h = host.removePrefix("[").removeSuffix("]")
            return IPV4.matches(h) || h.contains(':')
        }

        /**
         * Chuẩn hóa địa chỉ người dùng gõ, bỏ dấu / ở cuối:
         * - "192.168.137.1" -> "https://192.168.137.1:3000" (IP không ghi cổng thì dùng cổng server LAN)
         * - "notecraft.example.com" -> "https://notecraft.example.com" (tên miền dùng cổng 443)
         */
        fun normalize(input: String): String {
            var s = input.trim().trimEnd('/')
            if (s.isEmpty()) return ""
            s = "https://" + s.removePrefix("http://").removePrefix("https://")
            val hostPart = s.substringAfter("://").substringBefore('/')
            val hasPort = if (hostPart.startsWith("[")) hostPart.contains("]:") else hostPart.contains(':')
            if (!hasPort && isIpAddress(hostPart)) {
                val rest = s.substringAfter("://").removePrefix(hostPart)
                s = "https://$hostPart:$DEFAULT_PORT$rest"
            }
            return s
        }
    }
}
