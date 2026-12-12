package com.example.notecraft.data.remote

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.SocketTimeoutException

/**
 * Tự tìm máy chủ NoteCraft trong cùng mạng hotspot/Wi-Fi.
 *
 * Gửi gói UDP "NOTECRAFT_DISCOVER" tới địa chỉ broadcast của MỌI card mạng
 * (gồm cả card phát hotspot khi điện thoại là bên phát), rồi chờ máy chủ trả lời.
 * Máy chủ trả {"name":"NoteCraft","port":3000}; địa chỉ IP lấy từ gói trả lời.
 */
object ServerDiscovery {
    private const val PORT = 41234
    private const val MAGIC = "NOTECRAFT_DISCOVER"

    /** Trả về "https://IP:port" hoặc null nếu không tìm thấy trong [timeoutMs]. */
    suspend fun find(timeoutMs: Int = 2500): String? = withContext(Dispatchers.IO) {
        DatagramSocket().use { socket ->
            socket.broadcast = true
            socket.soTimeout = timeoutMs
            val data = MAGIC.toByteArray()
            for (target in broadcastAddresses()) {
                runCatching { socket.send(DatagramPacket(data, data.size, target, PORT)) }
            }

            val buffer = ByteArray(512)
            val deadline = System.currentTimeMillis() + timeoutMs
            while (System.currentTimeMillis() < deadline) {
                val packet = DatagramPacket(buffer, buffer.size)
                try {
                    socket.receive(packet)
                } catch (e: SocketTimeoutException) {
                    return@withContext null
                }
                val json = runCatching { JSONObject(String(packet.data, 0, packet.length)) }.getOrNull() ?: continue
                if (json.optString("name") != "NoteCraft") continue
                val port = json.optInt("port", ServerConfig.DEFAULT_PORT)
                if (port !in 1..65535) continue
                return@withContext "https://${packet.address.hostAddress}:$port"
            }
            null
        }
    }

    private fun broadcastAddresses(): Set<InetAddress> {
        val result = linkedSetOf<InetAddress>()
        runCatching {
            for (nif in NetworkInterface.getNetworkInterfaces()) {
                if (!nif.isUp || nif.isLoopback) continue
                for (addr in nif.interfaceAddresses) {
                    if (addr.address is Inet4Address) addr.broadcast?.let(result::add)
                }
            }
        }
        result += InetAddress.getByName("255.255.255.255")
        return result
    }
}
