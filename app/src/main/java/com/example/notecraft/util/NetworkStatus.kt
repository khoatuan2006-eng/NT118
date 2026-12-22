package com.example.notecraft.util

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * Theo dõi máy có mạng hay không, để báo người dùng khi vừa mất mạng hoặc có mạng lại.
 *
 * Chỉ xét NET_CAPABILITY_INTERNET, không xét VALIDATED: Wi-Fi phát từ laptop (chế độ LAN, không có Internet)
 * vẫn nói chuyện được với máy chủ của nhóm, không được báo là "mất mạng".
 */
object NetworkStatus {
    /** Đổi mạng (Wi-Fi sang 4G) làm mạng mặc định mất rồi có lại trong chốc lát: chờ ổn định rồi mới báo. */
    const val SETTLE_MS = 2_000L

    /** Toast từ Android 12 chỉ hiện tối đa 2 dòng (phần dư bị cắt "…"): giữ thông báo dưới [MAX_TOAST_CHARS] ký tự. */
    const val MAX_TOAST_CHARS = 45

    const val OFFLINE_MESSAGE = "Đang ngoại tuyến. Ghi chú vẫn lưu trên máy."
    const val ONLINE_MESSAGE = "Đã có mạng trở lại."

    /** Thông báo khi trạng thái đổi từ [previous] sang [online]; null nếu chưa biết trạng thái trước hoặc không đổi. */
    fun message(previous: Boolean?, online: Boolean): String? = when {
        previous == null || previous == online -> null
        online -> ONLINE_MESSAGE
        else -> OFFLINE_MESSAGE
    }

    fun isOnline(context: Context): Boolean {
        val manager = context.getSystemService(ConnectivityManager::class.java) ?: return true
        return manager.getNetworkCapabilities(manager.activeNetwork).hasInternet()
    }

    /** true/false mỗi khi mạng mặc định đổi, đã lọc các lần chập chờn ngắn hơn [SETTLE_MS]. */
    @OptIn(FlowPreview::class)
    fun changes(context: Context): Flow<Boolean> = callbackFlow {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        if (manager == null) {
            trySend(true); awaitClose { }; return@callbackFlow
        }
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                trySend(manager.getNetworkCapabilities(network).hasInternet())
            }
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                trySend(caps.hasInternet())
            }
            // Khi đổi mạng, onLost của mạng cũ có thể đến SAU onAvailable của mạng mới: hỏi lại mạng đang dùng.
            override fun onLost(network: Network) {
                val active = manager.activeNetwork
                trySend(active != null && active != network && manager.getNetworkCapabilities(active).hasInternet())
            }
            override fun onUnavailable() { trySend(false) }
        }
        trySend(isOnline(context))
        manager.registerDefaultNetworkCallback(callback)
        awaitClose { manager.unregisterNetworkCallback(callback) }
    }.distinctUntilChanged().debounce(SETTLE_MS).distinctUntilChanged()

    private fun NetworkCapabilities?.hasInternet() =
        this?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
}
