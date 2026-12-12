package com.example.notecraft.data.remote

/** Chỉ dò UDP nếu địa chỉ đã biết và hotspot đều không dùng được. */
internal suspend fun chooseServer(
    saved: String,
    discover: suspend () -> String?,
    reachable: suspend (String) -> Boolean,
): String? {
    val known = linkedSetOf(saved, ServerConfig.HOTSPOT).filter { it.isNotBlank() }
    for (url in known) if (reachable(url)) return url
    val found = discover() ?: return null
    return found.takeIf { it !in known && reachable(it) }
}
