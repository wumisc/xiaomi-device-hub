package io.github.wumisc.midevice.transport.miio

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.SocketTimeoutException

data class DiscoveredMiioDevice(
    val deviceId: Long,
    val host: String,
    val stamp: Long,
)

data class MiioDiscoveryResult(
    val devices: List<DiscoveredMiioDevice>,
    val error: String? = null,
)

/**
 * 局域网 miIO 设备发现：向 255.255.255.255 / 各网卡广播地址发送 32 字节 hello，
 * 收集回复头中的 deviceId、stamp 与来源 IP（拿不到 Token，添加设备仍需手动填 Token）。
 */
class MiioDiscovery(
    private val timeoutMs: Long = 3000L,
    private val targetHost: String = "255.255.255.255",
    private val targetPort: Int = MiioProtocol.DEFAULT_PORT,
    private val includeInterfaceBroadcasts: Boolean = true,
) {
    suspend fun discover(): MiioDiscoveryResult = withContext(Dispatchers.IO) {
        val targets = buildTargets()
        if (targets.isEmpty()) return@withContext MiioDiscoveryResult(emptyList(), "无可用网络目标")
        val hello = MiioProtocol.helloRequest()
        val found = LinkedHashMap<String, DiscoveredMiioDevice>()
        try {
            DatagramSocket(null).use { socket ->
                socket.reuseAddress = true
                socket.broadcast = true
                socket.bind(InetSocketAddress(0))
                for ((address, port) in targets) {
                    try {
                        socket.send(DatagramPacket(hello, hello.size, address, port))
                    } catch (_: Exception) {
                        // 某个网卡广播地址不可达时继续用其他目标
                    }
                }
                val deadline = System.currentTimeMillis() + timeoutMs
                while (true) {
                    val remaining = deadline - System.currentTimeMillis()
                    if (remaining <= 0) break
                    socket.soTimeout = remaining.coerceIn(1L, 250L).toInt()
                    val buffer = ByteArray(64)
                    val reply = DatagramPacket(buffer, buffer.size)
                    try {
                        socket.receive(reply)
                    } catch (_: SocketTimeoutException) {
                        continue
                    }
                    val header = MiioProtocol.parseHello(buffer.copyOf(reply.length)) ?: continue
                    val ip = reply.address?.hostAddress ?: continue
                    val host = if (targetPort == MiioProtocol.DEFAULT_PORT) ip else "$ip:$targetPort"
                    found["${header.deviceId}|$ip"] = DiscoveredMiioDevice(
                        deviceId = header.deviceId,
                        host = host,
                        stamp = header.stamp,
                    )
                }
            }
        } catch (e: Exception) {
            return@withContext MiioDiscoveryResult(
                found.values.toList(),
                "搜索失败: ${e.javaClass.simpleName}",
            )
        }
        MiioDiscoveryResult(found.values.toList())
    }

    private fun buildTargets(): List<Pair<InetAddress, Int>> {
        val result = LinkedHashMap<String, Pair<InetAddress, Int>>()
        fun add(host: String, port: Int) {
            try {
                val address = InetAddress.getByName(host)
                result["${address.hostAddress}:$port"] = address to port
            } catch (_: Exception) {
                // 忽略无法解析的广播目标
            }
        }
        add(targetHost, targetPort)
        if (includeInterfaceBroadcasts) {
            try {
                val interfaces = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
                for (nif in interfaces) {
                    try {
                        if (!nif.isUp || nif.isLoopback) continue
                        for (interfaceAddress in nif.interfaceAddresses) {
                            val broadcast = interfaceAddress.broadcast ?: continue
                            result["${broadcast.hostAddress}:$targetPort"] = broadcast to targetPort
                        }
                    } catch (_: Exception) {
                        // 单个网卡的地址读取失败不影响其他网卡
                    }
                }
            } catch (_: Exception) {
                // 某些平台读取网卡接口受限，保留广播目标即可
            }
        }
        return result.values.toList()
    }
}