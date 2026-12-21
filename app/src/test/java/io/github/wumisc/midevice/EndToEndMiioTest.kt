package io.github.wumisc.midevice

import io.github.wumisc.midevice.data.DeviceRepository
import io.github.wumisc.midevice.model.Device
import io.github.wumisc.midevice.model.DeviceCommand
import io.github.wumisc.midevice.model.DeviceKind
import io.github.wumisc.midevice.model.DeviceReducer
import io.github.wumisc.midevice.transport.TransportResult
import io.github.wumisc.midevice.transport.miio.FakeMiioDevice
import io.github.wumisc.midevice.transport.miio.MiioProtocol
import io.github.wumisc.midevice.transport.miio.MiioUdpTransport
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.DatagramSocket
import java.net.InetAddress
import kotlin.random.Random

/**
 * 端到端集成测试：DeviceRepository（乐观更新/回滚） -> MiioUdpTransport -> 真实本机回环 UDP -> FakeMiioDevice。
 * 覆盖真实 socket 收发、握手、加密/解密、错误响应回滚与静默端口超时。
 */
class EndToEndMiioTest {

    private val tokenHex = "00112233445566778899aabbccddeeff"
    private val token = MiioProtocol.parseToken(tokenHex)!!

    @Test
    fun repositoryOverLoopbackUdpAppliesAndRollsBack() = runBlocking {
        val failMode = java.util.concurrent.atomic.AtomicBoolean(false)
        val fake = FakeMiioDevice(token) { _, id ->
            if (failMode.get()) """{"id":$id,"result":null,"error":{"code":-1,"message":"device busy"}}"""
            else """{"id":$id,"result":["ok"],"error":null}"""
        }
        try {
            val transport = MiioUdpTransport(timeoutMs = 600, maxRetries = 1)
            val repo = DeviceRepository(transportFor = { transport }, now = { 1000L })
            val device = Device(
                id = "tv-1", name = "客厅电视", room = "客厅", kind = DeviceKind.TV,
                host = "127.0.0.1:${fake.port}", token = tokenHex, demo = false,
                power = true, volume = 30, updatedAt = 1L,
            )
            repo.setDevices(listOf(device))

            assertTrue(repo.execute("tv-1", DeviceCommand.SetPower(false)) is TransportResult.Ok)
            val off = repo.devices.value.single()
            assertFalse(off.power)
            assertFalse(off.playing)
            assertEquals("set_power", fake.validRequests().last().method)
            assertEquals(listOf("off"), fake.validRequests().last().params)

            assertTrue(repo.execute("tv-1", DeviceCommand.SetVolume(65)) is TransportResult.Ok)
            assertEquals(65, repo.devices.value.single().volume)
            assertEquals(listOf(65L), fake.validRequests().last().params)

            failMode.set(true)
            val before = repo.devices.value.single()
            val failed = repo.execute("tv-1", DeviceCommand.VolumeUp)
            assertTrue(failed is TransportResult.Failure)
            assertEquals("设备错误: device busy", (failed as TransportResult.Failure).reason)
            assertEquals(before, repo.devices.value.single())

            failMode.set(false)
            assertTrue(repo.execute("tv-1", DeviceCommand.VolumeUp) is TransportResult.Ok)
            assertEquals(70, repo.devices.value.single().volume)
        } finally {
            fake.close()
        }
    }

    @Test
    fun silentUdpPortTimesOutAndRollsBack() = runBlocking {
        val silent = DatagramSocket(0, InetAddress.getByName("127.0.0.1"))
        try {
            val transport = MiioUdpTransport(timeoutMs = 80, maxRetries = 1)
            val repo = DeviceRepository(transportFor = { transport }, now = { 5L })
            val device = Device(
                id = "tv-silent", name = "离线电视", room = "客厅", kind = DeviceKind.TV,
                host = "127.0.0.1:${silent.localPort}", token = tokenHex, demo = false,
                power = true, volume = 30, updatedAt = 1L,
            )
            repo.setDevices(listOf(device))
            val start = System.currentTimeMillis()
            val result = repo.execute("tv-silent", DeviceCommand.SetVolume(80))
            val elapsed = System.currentTimeMillis() - start
            assertTrue(result is TransportResult.Failure)
            assertEquals(device, repo.devices.value.single())
            assertTrue("超时耗时异常: ${elapsed}ms", elapsed < 3000)
        } finally {
            silent.close()
        }
    }

    @Test
    fun hundredCommandsOverLoopbackStayConsistent() = runBlocking {
        val fake = FakeMiioDevice(token)
        try {
            val transport = MiioUdpTransport(timeoutMs = 600, maxRetries = 1)
            val repo = DeviceRepository(transportFor = { transport }, now = { 1234L })
            var expected = Device(
                id = "e2e-tv", name = "电视", room = "客厅", kind = DeviceKind.TV,
                host = "127.0.0.1:${fake.port}", token = tokenHex, demo = false,
                power = true, volume = 30, channel = 1, updatedAt = 1L,
            )
            repo.setDevices(listOf(expected))

            val random = Random(2026)
            val commands = listOf<() -> DeviceCommand>(
                { DeviceCommand.SetPower(random.nextBoolean()) },
                { DeviceCommand.SetVolume(random.nextInt(0, 101)) },
                { DeviceCommand.VolumeUp },
                { DeviceCommand.VolumeDown },
                { DeviceCommand.ToggleMute },
                { DeviceCommand.SetChannel(random.nextInt(1, 30)) },
                { DeviceCommand.ChannelUp },
                { DeviceCommand.ChannelDown },
                { DeviceCommand.TogglePlay },
                { DeviceCommand.Refresh },
            )
            repeat(100) { step ->
                val command = commands[random.nextInt(commands.size)]()
                val result = repo.execute("e2e-tv", command)
                assertTrue("第 $step 步失败: $result", result is TransportResult.Ok)
                expected = DeviceReducer.reduce(expected, command, 1234L)
                    .copy(online = true, updatedAt = 1234L)
                assertEquals("第 $step 步状态不一致", expected, repo.devices.value.single())
            }
            assertEquals(100, fake.validRequests().size)
            assertTrue(fake.helloCount.get() in 1..3)
        } finally {
            fake.close()
        }
    }
}