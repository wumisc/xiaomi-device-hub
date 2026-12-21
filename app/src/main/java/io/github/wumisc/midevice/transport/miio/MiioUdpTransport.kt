package io.github.wumisc.midevice.transport.miio

import io.github.wumisc.midevice.model.Device
import io.github.wumisc.midevice.model.DeviceCommand
import io.github.wumisc.midevice.transport.DeviceTransport
import io.github.wumisc.midevice.transport.TransportResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * 局域网 miIO UDP 传输实现：hello 握手 -> 加密请求 -> 校验/解密响应，带超时重试与句柄缓存。
 * 纯 java.net + 协程，不依赖 Android API，可在 JVM 单测里用本地回环 UDP 假设备做端到端测试。
 */
class MiioUdpTransport(
    private val timeoutMs: Int = 1500,
    private val maxRetries: Int = 2,
    private val nowMs: () -> Long = System::currentTimeMillis,
) : DeviceTransport {

    private data class Handle(
        val deviceId: Long,
        val stamp: Long,
        val stampAtMs: Long,
    )

    private val handles = ConcurrentHashMap<String, Handle>()
    private val idGenerator = AtomicLong(1)

    override suspend fun send(device: Device, command: DeviceCommand): TransportResult = withContext(Dispatchers.IO) {
        val host = device.host?.trim().orEmpty()
        if (host.isEmpty()) return@withContext TransportResult.Failure("缺少设备 IP 地址", retryable = false)
        val token = MiioProtocol.parseToken(device.token)
            ?: return@withContext TransportResult.Failure("Token 需为 32 位十六进制", retryable = false)
        val call = MiioCommandMapper.map(device, command)
            ?: return@withContext TransportResult.Failure("该设备不支持此指令", retryable = false)
        val target = resolveTarget(host)
            ?: return@withContext TransportResult.Failure("IP 地址格式不正确", retryable = false)

        val handleKey = "$host|${MiioProtocol.tokenHex(token)}"
        var lastError = "未知错误"
        var lastRetryable = true
        for (attempt in 0..maxRetries) {
            val result = exchange(target.first, target.second, token, call, handleKey)
            when (result) {
                is ExchangeResult.Success -> return@withContext TransportResult.Ok(result.message)
                is ExchangeResult.Failure -> {
                    lastError = result.reason
                    lastRetryable = result.retryable
                    if (result.invalidateHandle) handles.remove(handleKey)
                    if (!result.retryable) break
                }
            }
        }
        TransportResult.Failure(lastError, retryable = lastRetryable)
    }

    override suspend fun probe(device: Device): TransportResult = send(device, DeviceCommand.Refresh)

    private sealed interface ExchangeResult {
        data class Success(val message: String) : ExchangeResult
        data class Failure(val reason: String, val retryable: Boolean, val invalidateHandle: Boolean = false) : ExchangeResult
    }

    private fun exchange(
        address: InetAddress,
        port: Int,
        token: ByteArray,
        call: MiioCall,
        handleKey: String,
    ): ExchangeResult {
        DatagramSocket().use { socket ->
            socket.soTimeout = timeoutMs
            socket.connect(address, port)
            try {
                val handle = handles[handleKey] ?: handshake(socket, address, port, handleKey)
                    ?: return ExchangeResult.Failure("握手超时或无响应", retryable = true)

                val elapsedSeconds = ((nowMs() - handle.stampAtMs).coerceAtLeast(0L)) / 1000L
                val requestStamp = (handle.stamp + elapsedSeconds) and 0xffffffffL
                val requestId = idGenerator.getAndIncrement() and 0x7fffffffL
                val requestJson = MiioProtocol.buildRequestJson(requestId, call.method, call.params)
                val packet = MiioProtocol.encodeRequest(token, handle.deviceId, requestStamp, requestJson)
                socket.send(DatagramPacket(packet, packet.size, address, port))

                val deadline = nowMs() + timeoutMs
                repeat(3) {
                    val remaining = (deadline - nowMs()).toInt()
                    if (remaining <= 0) return ExchangeResult.Failure("等待响应超时", retryable = true)
                    socket.soTimeout = remaining.coerceAtLeast(1)
                    val buffer = ByteArray(MiioProtocol.MAX_PACKET_SIZE)
                    val response = DatagramPacket(buffer, buffer.size)
                    try {
                        socket.receive(response)
                    } catch (e: SocketTimeoutException) {
                        return ExchangeResult.Failure("等待响应超时", retryable = true)
                    }
                    val bytes = buffer.copyOf(response.length)
                    when (val decoded = MiioProtocol.decodeResponse(token, bytes)) {
                        is MiioDecodeResult.Invalid -> {
                            return ExchangeResult.Failure("响应无效: ${decoded.reason}", retryable = true, invalidateHandle = true)
                        }
                        is MiioDecodeResult.Ok -> {
                            val header = decoded.header
                            val newDeviceId = if (header.deviceId != 0L) header.deviceId else handle.deviceId
                            val newStamp = if (header.stamp > 0) header.stamp else requestStamp
                            handles[handleKey] = Handle(newDeviceId, newStamp, nowMs())
                            val callResult = MiioProtocol.extractCall(decoded.json)
                                ?: return ExchangeResult.Failure("响应格式异常", retryable = false)
                            if (callResult.id != null && callResult.id != requestId) {
                                // 不是本次请求的应答，继续等下一包
                                return@repeat
                            }
                            if (!callResult.isSuccess) {
                                val msg = callResult.errorMessage() ?: "设备返回错误"
                                return ExchangeResult.Failure("设备错误: $msg", retryable = false)
                            }
                            val message = callResult.result?.let { MiniJson.stringify(it) } ?: "ok"
                            return ExchangeResult.Success(message)
                        }
                    }
                }
                return ExchangeResult.Failure("未收到匹配的响应", retryable = true)
            } catch (e: Exception) {
                return ExchangeResult.Failure("网络异常: ${e.javaClass.simpleName}", retryable = true)
            }
        }
    }

    private fun handshake(
        socket: DatagramSocket,
        address: InetAddress,
        port: Int,
        handleKey: String,
    ): Handle? {
        val hello = MiioProtocol.helloRequest()
        socket.send(DatagramPacket(hello, hello.size, address, port))
        val deadline = nowMs() + timeoutMs
        repeat(3) {
            val remaining = (deadline - nowMs()).toInt()
            if (remaining <= 0) return null
            socket.soTimeout = remaining.coerceAtLeast(1)
            val buffer = ByteArray(64)
            val reply = DatagramPacket(buffer, buffer.size)
            try {
                socket.receive(reply)
            } catch (e: SocketTimeoutException) {
                return null
            }
            val header = MiioProtocol.parseHello(buffer.copyOf(reply.length)) ?: return@repeat
            val handle = Handle(header.deviceId, header.stamp, nowMs())
            handles[handleKey] = handle
            return handle
        }
        return null
    }

    private fun resolveTarget(host: String): Pair<InetAddress, Int>? {
        val trimmed = host.trim()
        if (trimmed.isEmpty()) return null
        var hostPart = trimmed
        var port = MiioProtocol.DEFAULT_PORT
        val colon = trimmed.lastIndexOf(':')
        if (colon > 0 && trimmed.indexOf(':') == colon) {
            val parsedPort = trimmed.substring(colon + 1).toIntOrNull()
            if (parsedPort != null && parsedPort in 1..65535) {
                hostPart = trimmed.substring(0, colon)
                port = parsedPort
            }
        }
        return try {
            InetAddress.getByName(hostPart) to port
        } catch (e: Exception) {
            null
        }
    }
}