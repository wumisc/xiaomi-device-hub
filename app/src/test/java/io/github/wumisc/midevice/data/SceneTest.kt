package io.github.wumisc.midevice.data

import io.github.wumisc.midevice.model.Device
import io.github.wumisc.midevice.model.DeviceCommand
import io.github.wumisc.midevice.model.DeviceKind
import io.github.wumisc.midevice.model.DeviceScene
import io.github.wumisc.midevice.model.SceneAction
import io.github.wumisc.midevice.model.SceneTemplates
import io.github.wumisc.midevice.transport.DeviceTransport
import io.github.wumisc.midevice.transport.TransportResult
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger

class SceneTest {

    private class FakeTransport(
        private val handler: suspend (Device, DeviceCommand) -> TransportResult,
    ) : DeviceTransport {
        val calls: MutableList<Pair<Device, DeviceCommand>> = Collections.synchronizedList(mutableListOf())
        private val active = AtomicInteger(0)
        val maxActive = AtomicInteger(0)

        override suspend fun send(device: Device, command: DeviceCommand): TransportResult {
            val nowActive = active.incrementAndGet()
            maxActive.updateAndGet { maxOf(it, nowActive) }
            calls.add(device to command)
            return try {
                handler(device, command)
            } finally {
                active.decrementAndGet()
            }
        }

        override suspend fun probe(device: Device): TransportResult = send(device, DeviceCommand.Refresh)
    }

    private fun tv(id: String) = Device(
        id = id, name = "电视-$id", room = "客厅", kind = DeviceKind.TV,
        power = true, volume = 30, channel = 1, demo = false, updatedAt = 1L,
    )

    private fun light(id: String) = Device(
        id = id, name = "灯-$id", room = "客厅", kind = DeviceKind.LIGHT,
        power = true, brightness = 80, demo = false, updatedAt = 1L,
    )

    @Test
    fun templatesGenerateExpectedDynamicScenes() {
        val devices = DemoDevices.seed()
        val scenes = SceneTemplates.build(devices).associateBy { it.id }

        val home = scenes.getValue("home")
        assertEquals(listOf("demo-light-living", "demo-ac-bedroom", "demo-socket-study"), home.actions.map { it.deviceId })
        assertTrue(home.actions.all { it.command == DeviceCommand.SetPower(true) })

        val away = scenes.getValue("away")
        assertEquals(devices.size, away.actions.size)
        assertTrue(away.actions.all { it.command == DeviceCommand.SetPower(false) })

        val cinema = scenes.getValue("cinema")
        val tvLiving = cinema.actions.filter { it.deviceId == "demo-tv-living" }
        assertEquals(
            listOf(DeviceCommand.SetPower(true), DeviceCommand.SetVolume(25)),
            tvLiving.map { it.command },
        )
        val lightLiving = cinema.actions.filter { it.deviceId == "demo-light-living" }
        assertEquals(
            listOf(DeviceCommand.SetPower(true), DeviceCommand.SetBrightness(20)),
            lightLiving.map { it.command },
        )
        assertTrue(cinema.actions.none { it.deviceId == "demo-ac-bedroom" })
        assertTrue("影院场景只控制客厅电视/灯", cinema.actions.none { it.deviceId == "demo-tv-bedroom" })
        assertEquals(4, cinema.actions.size)
    }

    @Test
    fun parallelSceneRunsDevicesConcurrentlyAndSummarizesFailures() = runTest {
        val transport = FakeTransport { device, _ ->
            kotlinx.coroutines.delay(20)
            if (device.id == "tv2") TransportResult.Failure("模拟超时")
            else TransportResult.Ok("ok")
        }
        val repo = DeviceRepository(transportFor = { transport }, now = { 100L })
        val devices = listOf(tv("tv1"), tv("tv2"), light("light1"))
        repo.setDevices(devices)
        val scene = DeviceScene(
            id = "test",
            name = "测试场景",
            glyph = "🧪",
            actions = listOf(
                SceneAction("tv1", DeviceCommand.SetPower(false)),
                SceneAction("tv2", DeviceCommand.SetPower(false)),
                SceneAction("light1", DeviceCommand.SetBrightness(20)),
            ),
        )

        val result = repo.executeScene(scene, parallel = true)
        assertEquals(2, result.succeeded)
        assertEquals(1, result.failed.size)
        assertEquals("tv2", result.failed.single().deviceId)
        assertEquals("电视-tv2", result.failed.single().deviceName)
        assertEquals("模拟超时", result.failed.single().reason)
        assertTrue(result.summary().contains("完成 2/3"))
        assertTrue(transport.maxActive.get() >= 2)

        val byId = repo.devices.value.associateBy { it.id }
        assertFalse(byId.getValue("tv1").power)
        assertTrue("失败设备必须回滚", byId.getValue("tv2").power)
        assertEquals(20, byId.getValue("light1").brightness)
    }

    @Test
    fun sequentialSceneRunsOneDeviceAtATime() = runTest {
        val transport = FakeTransport { _, _ ->
            kotlinx.coroutines.delay(10)
            TransportResult.Ok("ok")
        }
        val repo = DeviceRepository(transportFor = { transport }, now = { 1L })
        repo.setDevices(listOf(tv("tv1"), tv("tv2"), light("light1")))
        val scene = DeviceScene(
            id = "seq",
            name = "串行场景",
            glyph = "1",
            actions = listOf(
                SceneAction("tv1", DeviceCommand.SetPower(false)),
                SceneAction("tv2", DeviceCommand.SetPower(false)),
                SceneAction("light1", DeviceCommand.SetPower(false)),
            ),
        )
        val result = repo.executeScene(scene, parallel = false)
        assertTrue(result.allSucceeded)
        assertEquals(3, result.succeeded)
        assertEquals(1, transport.maxActive.get())
    }

    @Test
    fun multipleActionsForSameDeviceKeepOrder() = runTest {
        val transport = FakeTransport { _, _ -> TransportResult.Ok("ok") }
        val repo = DeviceRepository(transportFor = { transport }, now = { 1L })
        repo.setDevices(listOf(tv("tv1")))
        val scene = DeviceScene(
            id = "multi",
            name = "影院",
            glyph = "🎬",
            actions = listOf(
                SceneAction("tv1", DeviceCommand.SetPower(true)),
                SceneAction("tv1", DeviceCommand.SetVolume(25)),
            ),
        )
        val result = repo.executeScene(scene, parallel = true)
        assertEquals(2, result.succeeded)
        assertEquals(
            listOf(DeviceCommand.SetPower(true), DeviceCommand.SetVolume(25)),
            transport.calls.map { it.second },
        )
        assertEquals(25, repo.devices.value.single().volume)
    }

    @Test
    fun missingDeviceIsReportedAsFailure() = runTest {
        val transport = FakeTransport { _, _ -> TransportResult.Ok("ok") }
        val repo = DeviceRepository(transportFor = { transport }, now = { 1L })
        val scene = DeviceScene(
            id = "missing",
            name = "空场景",
            glyph = "?",
            actions = listOf(SceneAction("ghost", DeviceCommand.SetPower(false))),
        )
        val result = repo.executeScene(scene)
        assertFalse(result.allSucceeded)
        assertEquals("ghost", result.failed.single().deviceName)
        assertEquals("设备不存在", result.failed.single().reason)
        assertEquals(0, transport.calls.size)
    }
}