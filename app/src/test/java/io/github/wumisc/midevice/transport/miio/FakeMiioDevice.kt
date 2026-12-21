package io.github.wumisc.midevice.transport.miio

import java.io.Closeable
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger

/** 本地回环 UDP 假 miIO 设备：完整走 hello -> 校验和/解密 -> 加密响应。 */
internal class FakeMiioDevice(
    val token: ByteArray,
    val deviceId: Long = 0x01020304L,
    val serverStamp: Long = 1000L,
    private val responder: (method: String, id: Long) -> String = { _, id ->
        """{"id":$id,"result":["ok"],"error":null}"""
    },
) : Closeable {
    data class Received(
        val valid: Boolean,
        val method: String?,
        val params: List<*>?,
        val header: MiioHeader?,
        val rawSize: Int,
    )

    private val socket = DatagramSocket(0, InetAddress.getByName("127.0.0.1"))
    val port: Int get() = socket.localPort
    val received: MutableList<Received> = Collections.synchronizedList(mutableListOf())
    val helloCount = AtomicInteger(0)
    @Volatile var dropHellos = 0
    @Volatile var dropRequests = 0
    @Volatile var silent = false
    private val droppedHellos = AtomicInteger(0)
    private val droppedRequests = AtomicInteger(0)
    @Volatile private var running = true

    private val worker = Thread({
        socket.soTimeout = 50
        while (running) {
            val buffer = ByteArray(4096)
            val packet = DatagramPacket(buffer, buffer.size)
            try {
                socket.receive(packet)
            } catch (e: SocketTimeoutException) {
                continue
            } catch (e: Exception) {
                if (running) received.add(Received(false, null, null, null, -1))
                break
            }
            if (silent) continue
            val bytes = buffer.copyOf(packet.length)
            val header = MiioProtocol.parseHeader(bytes)
            if (header == null) {
                received.add(Received(false, null, null, null, bytes.size))
                continue
            }
            val address = packet.address
            val replyPort = packet.port
            if (header.unknown == 0xffffffffL && header.length == 32) {
                helloCount.incrementAndGet()
                if (droppedHellos.getAndIncrement() < dropHellos) continue
                val reply = helloReply()
                socket.send(DatagramPacket(reply, reply.size, address, replyPort))
                continue
            }
            if (droppedRequests.getAndIncrement() < dropRequests) continue
            val decoded = MiioProtocol.decodeResponse(token, bytes)
            if (decoded !is MiioDecodeResult.Ok) {
                received.add(Received(false, null, null, header, bytes.size))
                continue
            }
            val map = decoded.json as? Map<*, *>
            val id = (map?.get("id") as? Number)?.toLong() ?: 0L
            val method = map?.get("method") as? String
            val params = map?.get("params") as? List<*>
            received.add(Received(true, method, params, decoded.header, bytes.size))
            if (method == null) continue
            val replyJson = responder(method, id)
            val replyPacket = MiioProtocol.encodeRequest(token, deviceId, header.stamp, replyJson)
            socket.send(DatagramPacket(replyPacket, replyPacket.size, address, replyPort))
        }
    }, "fake-miio-device").apply {
        isDaemon = true
        start()
    }

    private fun helloReply(): ByteArray {
        val buffer = ByteArray(32)
        val bb = ByteBuffer.wrap(buffer)
        bb.putShort(0x2131.toShort())
        bb.putShort(32)
        bb.putInt(0)
        bb.putInt(deviceId.toInt())
        bb.putInt(serverStamp.toInt())
        return buffer
    }

    fun validRequests(): List<Received> = synchronized(received) { received.filter { it.valid } }

    override fun close() {
        running = false
        socket.close()
        worker.join(1000)
    }
}
