package io.github.wumisc.midevice.transport.miio

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.DatagramSocket
import java.net.InetAddress

class MiioDiscoveryTest {

    private val token = MiioProtocol.parseToken("00112233445566778899aabbccddeeff")!!

    @Test
    fun discoversFakeMiioDeviceOnLoopback() = runBlocking {
        val fake = FakeMiioDevice(token, deviceId = 0x12345678L, serverStamp = 777L)
        try {
            val result = MiioDiscovery(
                timeoutMs = 350L,
                targetHost = "127.0.0.1",
                targetPort = fake.port,
                includeInterfaceBroadcasts = false,
            ).discover()
            assertNull(result.error)
            assertEquals(1, result.devices.size)
            val found = result.devices.single()
            assertEquals(0x12345678L, found.deviceId)
            assertEquals("127.0.0.1:${fake.port}", found.host)
            assertEquals(777L, found.stamp)
            assertTrue(fake.helloCount.get() >= 1)
        } finally {
            fake.close()
        }
    }

    @Test
    fun silentPortReturnsEmptyWithinTimeout() = runBlocking {
        val silent = DatagramSocket(0, InetAddress.getByName("127.0.0.1"))
        try {
            val start = System.currentTimeMillis()
            val result = MiioDiscovery(
                timeoutMs = 250L,
                targetHost = "127.0.0.1",
                targetPort = silent.localPort,
                includeInterfaceBroadcasts = false,
            ).discover()
            val elapsed = System.currentTimeMillis() - start
            assertNull(result.error)
            assertTrue(result.devices.isEmpty())
            assertTrue("发现超时耗时异常: ${elapsed}ms", elapsed < 2000L)
        } finally {
            silent.close()
        }
    }
}