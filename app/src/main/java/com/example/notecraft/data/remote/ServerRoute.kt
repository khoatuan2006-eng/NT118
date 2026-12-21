package com.example.notecraft.data.remote

/**
 * Thử lần lượt: địa chỉ đã lưu, máy chủ công khai đóng gói sẵn ([preset]), hotspot.
 * Chỉ dò UDP trong mạng LAN nếu tất cả đều không dùng được.
 */
internal suspend fun chooseServer(
    saved: String,
    preset: String,
    discover: suspend () -> String?,
    reachable: suspend (String) -> Boolean,
): String? {
    val known = linkedSetOf(saved, preset, ServerConfig.HOTSPOT).filter { it.isNotBlank() }
    for (url in known) if (reachable(url)) return url
    val found = discover() ?: return null
    return found.takeIf { it !in known && reachable(it) }
}
