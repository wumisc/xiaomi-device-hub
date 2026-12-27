package io.github.wumisc.midevice.data

import io.github.wumisc.midevice.model.Device
import io.github.wumisc.midevice.model.DeviceCommand
import io.github.wumisc.midevice.model.DeviceKind
import io.github.wumisc.midevice.transport.DeviceTransport
import io.github.wumisc.midevice.transport.TransportResult
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Collections

@OptIn(ExperimentalCoroutinesApi::class)
class DeviceHealthMonitorTest {

    @Test
    fun monitorProbesOnlyRealDevicesMarksOfflineAndRecovers() = runTest {
        var reachable = false
        val calls = Collections.synchronizedList(mutableListOf<String>())
        val transport = object : DeviceTransport {
            override suspend fun send(device: Device, command: DeviceCommand): TransportResult =
                TransportResult.Ok("ok")

            override suspend fun probe(device: Device): TransportResult {
                calls += device.id
                return if (reachable) TransportResult.Ok("ok") else TransportResult.Failure("timeout")
            }
        }
        val repo = DeviceRepository(transportFor = { transport })
        val demo = DemoDevices.seed().first()
        val real = Device(
            id = "real-1",
            name = "真实电视",
            room = "客厅",
            kind = DeviceKind.TV,
            host = "127.0.0.1",
            token = "00112233445566778899aabbccddeeff",
            demo = false,
        )
        repo.setDevices(listOf(demo, real))

        val monitor = DeviceHealthMonitor(
            repository = repo,
            scope = backgroundScope,
            intervalMs = 1000L,
            initialDelayMs = 200L,
        )
        monitor.start()

        advanceTimeBy(250L)
        runCurrent()
        assertFalse(repo.devices.value.first { it.id == "real-1" }.online)
        assertTrue(repo.devices.value.first { it.id == demo.id }.online)
        assertEquals(listOf("real-1"), calls)

        reachable = true
        advanceTimeBy(1000L)
        runCurrent()
        assertTrue(repo.devices.value.first { it.id == "real-1" }.online)
        assertEquals(listOf("real-1", "real-1"), calls)

        monitor.stop()
        advanceTimeBy(3000L)
        runCurrent()
        assertEquals(2, calls.size)
    }

    @Test
    fun probeAllSkipsWhenNoRealDevices() = runTest {
        var calls = 0
        val transport = object : DeviceTransport {
            override suspend fun send(device: Device, command: DeviceCommand): TransportResult =
                TransportResult.Ok("ok")

            override suspend fun probe(device: Device): TransportResult {
                calls++
                return TransportResult.Ok("ok")
            }
        }
        val repo = DeviceRepository(transportFor = { transport })
        repo.setDevices(DemoDevices.seed())
        val monitor = DeviceHealthMonitor(repo, backgroundScope, intervalMs = 100L, initialDelayMs = 0L)
        monitor.probeAll()
        assertEquals(0, calls)
    }
}