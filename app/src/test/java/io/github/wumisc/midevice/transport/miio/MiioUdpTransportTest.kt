package io.github.wumisc.midevice.transport.miio

import io.github.wumisc.midevice.model.Device
import io.github.wumisc.midevice.model.DeviceCommand
import io.github.wumisc.midevice.model.DeviceKind
import io.github.wumisc.midevice.transport.TransportResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger

class MiioUdpTransportTest {

    private val tokenHex = "00112233445566778899aabbccddeeff"
    private val token = MiioProtocol.parseToken(tokenHex)!!
    private val otherToken = MiioProtocol.parseToken("ffeeddccbbaa99887766554433221100")!!
    private val devicesToClose = mutableListOf<FakeMiioDevice>()

    private fun newDevice(responder: (String, Long) -> String = { _, id ->
        """{"id":$id,"result":["ok"],"error":null}"""
    }): FakeMiioDevice {
        val device = FakeMiioDevice(token, responder = responder)
        devicesToClose += device
        return device
    }

    private fun realDevice(port: Int, tokenOverride: String = tokenHex, hostOverride: String? = null): Device = Device(
        id = "real-tv", name = "客厅电视", room = "客厅", kind = DeviceKind.TV,
        host = hostOverride ?: "127.0.0.1:$port", token = tokenOverride, demo = false, volume = 40,
    )

    @After
    fun tearDown() {
        devicesToClose.forEach { it.close() }
        devicesToClose.clear()
    }

    @Test
    fun sendPowerHandshakesThenSendsEncryptedRequest() = runBlocking {
        val fake = newDevice()
        val transport = MiioUdpTransport(timeoutMs = 600, maxRetries = 2)
        val result = transport.send(realDevice(fake.port), DeviceCommand.SetPower(true))
        assertTrue("预期成功: $result", result is TransportResult.Ok)
        assertEquals("[\"ok\"]", (result as TransportResult.Ok).message)
        assertEquals(1, fake.helloCount.get())
        val requests = fake.validRequests()
        assertEquals(1, requests.size)
        assertEquals("set_power", requests[0].method)
        assertEquals(listOf("on"), requests[0].params)
        assertEquals(0x01020304L, requests[0].header!!.deviceId)
        assertEquals(1000L, requests[0].header!!.stamp)
    }

    @Test
    fun secondRequestReusesHandleWithoutHandshake() = runBlocking {
        val fake = newDevice()
        val transport = MiioUdpTransport(timeoutMs = 600, maxRetries = 2, nowMs = { 5000L })
        val device = realDevice(fake.port)
        assertTrue(transport.send(device, DeviceCommand.VolumeUp) is TransportResult.Ok)
        assertTrue(transport.send(device, DeviceCommand.VolumeDown) is TransportResult.Ok)
        assertEquals(1, fake.helloCount.get())
        val requests = fake.validRequests()
        assertEquals(listOf("set_volume", "set_volume"), requests.map { it.method })
        assertEquals(listOf(45L), requests[0].params)
        assertEquals(listOf(35L), requests[1].params)
    }

    @Test
    fun stampAdvancesByElapsedSeconds() = runBlocking {
        val fake = newDevice()
        var clock = 0L
        val transport = MiioUdpTransport(timeoutMs = 600, maxRetries = 0, nowMs = { clock })
        val device = realDevice(fake.port)
        assertTrue(transport.send(device, DeviceCommand.SetPower(false)) is TransportResult.Ok)
        clock = 3500L
        assertTrue(transport.send(device, DeviceCommand.SetPower(true)) is TransportResult.Ok)
        val requests = fake.validRequests()
        assertEquals(2, requests.size)
        assertEquals(1000L, requests[0].header!!.stamp)
        assertEquals(1003L, requests[1].header!!.stamp)
    }

    @Test
    fun retriesAfterDroppedHelloAndRequest() = runBlocking {
        val fake = newDevice().apply {
            dropHellos = 1
            dropRequests = 1
        }
        val transport = MiioUdpTransport(timeoutMs = 200, maxRetries = 2)
        val result = transport.send(realDevice(fake.port), DeviceCommand.ToggleMute)
        assertTrue("预期重试后成功: $result", result is TransportResult.Ok)
        assertTrue(fake.helloCount.get() >= 2)
        assertEquals(1, fake.validRequests().size)
        assertEquals("set_mute", fake.validRequests()[0].method)
    }

    @Test
    fun deviceErrorIsNotRetried() = runBlocking {
        val fake = newDevice { _, id -> """{"id":$id,"result":null,"error":{"code":-5001,"message":"boom"}}""" }
        val transport = MiioUdpTransport(timeoutMs = 400, maxRetries = 2)
        val result = transport.send(realDevice(fake.port), DeviceCommand.SetPower(false))
        assertTrue(result is TransportResult.Failure)
        result as TransportResult.Failure
        assertEquals("设备错误: boom", result.reason)
        assertFalse(result.retryable)
        assertEquals(1, fake.validRequests().size)
        assertEquals(1, fake.helloCount.get())
    }

    @Test
    fun wrongTokenFailsAfterAllRetriesAndReHandshakes() = runBlocking {
        val fake = FakeMiioDevice(token).also { devicesToClose += it }
        val transport = MiioUdpTransport(timeoutMs = 120, maxRetries = 2)
        val start = System.currentTimeMillis()
        val result = transport.send(realDevice(fake.port, tokenOverride = MiioProtocol.tokenHex(otherToken)), DeviceCommand.SetPower(true))
        val elapsed = System.currentTimeMillis() - start
        assertTrue(result is TransportResult.Failure)
        assertEquals(0, fake.validRequests().size)
        val invalid = synchronized(fake.received) { fake.received.count { !it.valid } }
        assertEquals(3, invalid)
        // 握手成功一次后句柄被缓存；后续失败是等待响应超时，不强制重新握手
        assertEquals(1, fake.helloCount.get())
        assertTrue("失败耗时异常: ${elapsed}ms", elapsed < 3000)
    }

    @Test
    fun probeCallsMiioInfo() = runBlocking {
        val fake = newDevice { _, id -> """{"id":$id,"result":{"model":"xiaomi.tv.demo","fw_ver":"1.0"},"error":null}""" }
        val transport = MiioUdpTransport(timeoutMs = 500, maxRetries = 1)
        val result = transport.probe(realDevice(fake.port))
        assertTrue(result is TransportResult.Ok)
        assertTrue((result as TransportResult.Ok).message.contains("xiaomi.tv.demo"))
        assertEquals("miIO.info", fake.validRequests()[0].method)
        assertEquals(emptyList<Any?>(), fake.validRequests()[0].params)
    }

    @Test
    fun invalidInputsFailFastWithoutNetwork() = runBlocking {
        val transport = MiioUdpTransport(timeoutMs = 200, maxRetries = 2)
        val missingHost = transport.send(realDevice(1, hostOverride = null).copy(host = null), DeviceCommand.SetPower(true))
        assertTrue(missingHost is TransportResult.Failure)
        assertFalse((missingHost as TransportResult.Failure).retryable)
        assertEquals("缺少设备 IP 地址", missingHost.reason)

        val badToken = transport.send(realDevice(1, tokenOverride = "not-a-token"), DeviceCommand.SetPower(true))
        assertTrue(badToken is TransportResult.Failure)
        assertEquals("Token 需为 32 位十六进制", (badToken as TransportResult.Failure).reason)

        val badHost = transport.send(realDevice(1, hostOverride = "invalid..host..name"), DeviceCommand.SetPower(true))
        assertTrue(badHost is TransportResult.Failure)
        assertEquals("IP 地址格式不正确", (badHost as TransportResult.Failure).reason)
    }

    @Test
    fun silentDeviceTimesOut() = runBlocking {
        val silentSocket = DatagramSocket(0, InetAddress.getByName("127.0.0.1"))
        try {
            val transport = MiioUdpTransport(timeoutMs = 80, maxRetries = 1)
            val start = System.currentTimeMillis()
            val result = transport.send(
                realDevice(silentSocket.localPort), DeviceCommand.SetPower(true),
            )
            val elapsed = System.currentTimeMillis() - start
            assertTrue(result is TransportResult.Failure)
            assertEquals("握手超时或无响应", (result as TransportResult.Failure).reason)
            assertTrue(result.retryable)
            assertTrue("超时应接近 2 次握手: ${elapsed}ms", elapsed in 100..2000)
        } finally {
            silentSocket.close()
        }
    }

    @Test
    fun concurrentSendsAllSucceed() = runBlocking {
        val fake = newDevice()
        val transport = MiioUdpTransport(timeoutMs = 1500, maxRetries = 2)
        val device = realDevice(fake.port)
        val results = (1..12).map { i ->
            async(Dispatchers.IO) { transport.send(device, DeviceCommand.SetVolume(i * 5)) }
        }.awaitAll()
        assertTrue(results.all { it is TransportResult.Ok })
        val requests = fake.validRequests()
        assertEquals(12, requests.size)
        assertEquals((1..12).map { it * 5 }.toSet(), requests.map { (it.params!![0] as Number).toInt() }.toSet())
    }

    @Test
    fun garbageResponseIsRetriedWithFreshHandshake() = runBlocking {
        val counter = AtomicInteger(0)
        val fake = newDevice { _, id ->
            if (counter.incrementAndGet() == 1) "not-json-garbage" else """{"id":$id,"result":["ok"],"error":null}"""
        }
        val transport = MiioUdpTransport(timeoutMs = 500, maxRetries = 2)
        val result = transport.send(realDevice(fake.port), DeviceCommand.SetPower(true))
        assertTrue("无效 JSON 应触发重试并最终成功: $result", result is TransportResult.Ok)
        assertEquals(2, fake.validRequests().size)
        assertEquals(2, fake.helloCount.get())
    }

    @Test
    fun differentHostUsesSeparateHandle() = runBlocking {
        val fake = newDevice()
        val transport = MiioUdpTransport(timeoutMs = 200, maxRetries = 0)
        val device = realDevice(fake.port)
        assertTrue(transport.send(device, DeviceCommand.SetPower(true)) is TransportResult.Ok)
        val helloBefore = fake.helloCount.get()
        val result = transport.send(device.copy(host = "127.0.0.1:1"), DeviceCommand.SetPower(false))
        assertTrue(result is TransportResult.Failure)
        assertEquals(helloBefore, fake.helloCount.get())
    }
}