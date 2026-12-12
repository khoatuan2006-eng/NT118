package com.example.notecraft.data.remote

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Lưu địa chỉ máy chủ (laptop) mà app gọi tới, ví dụ https://192.168.137.1:3000 */
class ServerConfig(context: Context) {
    private val prefs = context.getSharedPreferences("server", Context.MODE_PRIVATE)

    private val _url = MutableStateFlow(normalize(prefs.getString(KEY, "").orEmpty()).ifBlank { HOTSPOT })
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

        /**
         * Chuẩn hóa địa chỉ người dùng gõ:
         * "192.168.137.1" -> "https://192.168.137.1:3000", bỏ dấu / ở cuối.
         */
        fun normalize(input: String): String {
            var s = input.trim().trimEnd('/')
            if (s.isEmpty()) return ""
            s = "https://" + s.removePrefix("http://").removePrefix("https://")
            val hostPart = s.substringAfter("://").substringBefore('/')
            if (!hostPart.contains(':')) {
                val scheme = s.substringBefore("://")
                val rest = s.substringAfter("://").removePrefix(hostPart)
                s = "$scheme://$hostPart:$DEFAULT_PORT$rest"
            }
            return s
        }
    }
}
