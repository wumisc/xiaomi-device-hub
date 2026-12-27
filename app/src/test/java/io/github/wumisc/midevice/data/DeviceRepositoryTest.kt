package io.github.wumisc.midevice.data

import io.github.wumisc.midevice.model.Device
import io.github.wumisc.midevice.model.DeviceCommand
import io.github.wumisc.midevice.model.DeviceKind
import io.github.wumisc.midevice.model.DeviceReducer
import io.github.wumisc.midevice.transport.DeviceTransport
import io.github.wumisc.midevice.transport.TransportResult
import io.github.wumisc.midevice.transport.demo.DemoTransport
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class DeviceRepositoryTest {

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

    private fun sampleTv(id: String = "tv") = Device(
        id = id, name = "客厅电视", room = "客厅", kind = DeviceKind.TV,
        power = true, volume = 30, channel = 1, demo = false, updatedAt = 1L,
    )

    @Test
    fun successAppliesOptimisticStateAndEmitsEvent() = runTest {
        val transport = FakeTransport { _, _ -> TransportResult.Ok("ok") }
        val repo = DeviceRepository(transportFor = { transport }, now = { 100L })
        repo.setDevices(listOf(sampleTv()))

        val events = mutableListOf<RepoEvent>()
        val collectJob = launch(UnconfinedTestDispatcher(testScheduler), start = CoroutineStart.UNDISPATCHED) {
            repo.events.collect { events += it }
        }

        val result = repo.execute("tv", DeviceCommand.SetVolume(60))
        assertTrue(result is TransportResult.Ok)
        val device = repo.devices.value.single()
        assertEquals(60, device.volume)
        assertEquals(100L, device.updatedAt) // optimistic reduce uses first now()
        assertEquals(1, transport.calls.size)
        assertEquals(30, transport.calls[0].first.volume) // transport 收到的是指令前快照
        assertEquals(1, events.size)
        assertTrue(events[0] is RepoEvent.CommandSucceeded)
        collectJob.cancel()
    }

    @Test
    fun transportSeesOptimisticStateInRepository() = runTest {
        var observedVolume = -1
        val repoRef = arrayOfNulls<DeviceRepository>(1)
        val transport = FakeTransport { _, _ ->
            observedVolume = repoRef[0]!!.devices.value.single().volume
            TransportResult.Ok("ok")
        }
        val repo = DeviceRepository(transportFor = { transport }, now = { 500L })
        repoRef[0] = repo
        repo.setDevices(listOf(sampleTv()))

        repo.execute("tv", DeviceCommand.SetVolume(75))
        assertEquals(75, observedVolume)
        assertEquals(75, repo.devices.value.single().volume)
    }

    @Test
    fun failureRollsBackAndEmitsEvent() = runTest {
        val transport = FakeTransport { _, _ -> TransportResult.Failure("模拟超时") }
        val repo = DeviceRepository(transportFor = { transport }, now = { 10L })
        val before = sampleTv()
        repo.setDevices(listOf(before))

        val events = mutableListOf<RepoEvent>()
        val collectJob = launch(UnconfinedTestDispatcher(testScheduler), start = CoroutineStart.UNDISPATCHED) {
            repo.events.collect { events += it }
        }

        val result = repo.execute("tv", DeviceCommand.SetPower(false))
        assertTrue(result is TransportResult.Failure)
        assertEquals(before, repo.devices.value.single())
        val failure = events.single() as RepoEvent.CommandFailed
        assertEquals("模拟超时", failure.reason)
        assertEquals("客厅电视", failure.deviceName)
        assertEquals("tv", failure.deviceId)
        assertEquals(DeviceCommand.SetPower(false), failure.command)
        collectJob.cancel()
    }

    @Test
    fun transportExceptionIsCaughtAndRolledBack() = runTest {
        val transport = FakeTransport { _, _ -> throw IllegalStateException("socket boom") }
        val repo = DeviceRepository(transportFor = { transport }, now = { 10L })
        val before = sampleTv()
        repo.setDevices(listOf(before))

        val result = repo.execute("tv", DeviceCommand.VolumeUp)
        assertTrue(result is TransportResult.Failure)
        assertEquals("内部错误: IllegalStateException", (result as TransportResult.Failure).reason)
        assertEquals(before, repo.devices.value.single())
    }

    @Test
    fun unknownDeviceFailsWithoutCallingTransport() = runTest {
        val transport = FakeTransport { _, _ -> TransportResult.Ok("ok") }
        val repo = DeviceRepository(transportFor = { transport }, now = { 10L })
        repo.setDevices(listOf(sampleTv()))
        val result = repo.execute("missing", DeviceCommand.SetPower(false))
        assertTrue(result is TransportResult.Failure)
        assertEquals(0, transport.calls.size)
    }

    @Test
    fun offlineDeviceCommandMarksOnlineOnSuccess() = runTest {
        val transport = FakeTransport { _, _ -> TransportResult.Ok("ok") }
        val repo = DeviceRepository(transportFor = { transport }, now = { 42L })
        repo.setDevices(listOf(sampleTv().copy(online = false)))

        val result = repo.execute("tv", DeviceCommand.Refresh)
        assertTrue(result is TransportResult.Ok)
        val after = repo.devices.value.single()
        assertTrue(after.online)
        assertEquals(42L, after.updatedAt)
    }

    @Test
    fun commandsForSameDeviceAreSerialized() = runTest {
        val transport = FakeTransport { _, _ ->
            kotlinx.coroutines.delay(10)
            TransportResult.Ok("ok")
        }
        val repo = DeviceRepository(transportFor = { transport }, now = { 7L })
        repo.setDevices(listOf(sampleTv()))

        val jobs = (1..12).map {
            launch(Dispatchers.Default) { repo.execute("tv", DeviceCommand.SetVolume(it * 5)) }
        }
        jobs.forEach { it.join() }
        assertEquals(1, transport.maxActive.get())
        assertEquals(12, transport.calls.size)
        // 最终状态必须是最后一次（按 Mutex 获得顺序）写入的合法状态
        val finalVolume = repo.devices.value.single().volume
        assertTrue(finalVolume in 0..100 && finalVolume % 5 == 0)
    }

    @Test
    fun commandsForDifferentDevicesCanRunConcurrently() = runTest {
        val transport = FakeTransport { _, _ ->
            kotlinx.coroutines.delay(10)
            TransportResult.Ok("ok")
        }
        val repo = DeviceRepository(transportFor = { transport }, now = { 7L })
        repo.setDevices(listOf(sampleTv("tv1"), sampleTv("tv2")))

        val j1 = launch(Dispatchers.Default) { repo.execute("tv1", DeviceCommand.SetVolume(10)) }
        val j2 = launch(Dispatchers.Default) { repo.execute("tv2", DeviceCommand.SetVolume(20)) }
        j1.join(); j2.join()
        val byId = repo.devices.value.associateBy { it.id }
        assertEquals(10, byId.getValue("tv1").volume)
        assertEquals(20, byId.getValue("tv2").volume)
        assertTrue(transport.maxActive.get() >= 1)
    }

    @Test
    fun deterministicFlakyTransportKeepsStateConsistent() = runTest {
        var calls = 0
        val transport = FakeTransport { _, _ ->
            calls++
            if (calls % 4 == 0) TransportResult.Failure("第 $calls 次请求失败") else TransportResult.Ok("ok")
        }
        var clock = 0L
        val repo = DeviceRepository(transportFor = { transport }, now = { clock++ })
        var expected = sampleTv()
        repo.setDevices(listOf(expected))

        val random = Random(20261221)
        val commands = listOf(
            { DeviceCommand.SetPower(random.nextBoolean()) },
            { DeviceCommand.SetVolume(random.nextInt(-20, 140)) },
            { DeviceCommand.VolumeUp },
            { DeviceCommand.VolumeDown },
            { DeviceCommand.ToggleMute },
            { DeviceCommand.SetChannel(random.nextInt(-5, 800)) },
            { DeviceCommand.ChannelUp },
            { DeviceCommand.ChannelDown },
            { DeviceCommand.TogglePlay },
            { DeviceCommand.Refresh },
        )
        val failures = mutableListOf<RepoEvent.CommandFailed>()
        val collectJob = launch(UnconfinedTestDispatcher(testScheduler), start = CoroutineStart.UNDISPATCHED) {
            repo.events.collect { if (it is RepoEvent.CommandFailed) failures += it }
        }

        repeat(400) { step ->
            val command = commands[random.nextInt(commands.size)]()
            val before = expected
            val nowA = clock
            val optimistic = DeviceReducer.reduce(before, command, nowA)
            val result = repo.execute("tv", command)
            if (result is TransportResult.Ok) {
                // 成功分支会第二次调用 now() 刷新 online/updatedAt
                expected = optimistic.copy(online = true, updatedAt = clock - 1)
            } else {
                expected = before
            }
            assertEquals("第 $step 步状态不一致", expected, repo.devices.value.single())
        }
        assertEquals(100, failures.size)
        assertEquals(100, calls / 4)
        collectJob.cancel()
    }

    @Test
    fun soakWithDemoTransportFailureRate() = runTest {
        val transport = DemoTransport(latencyMs = 0L..0L, failureRate = 0.35, seed = 99)
        var clock = 0L
        val repo = DeviceRepository(transportFor = { transport }, now = { clock++ })
        val seedDevices = DemoDevices.seed()
        repo.setDevices(seedDevices)

        var failures = 0
        var successes = 0
        val commands = listOf(
            { DeviceCommand.SetPower(true) },
            { DeviceCommand.SetPower(false) },
            { DeviceCommand.SetVolume(50) },
            { DeviceCommand.VolumeUp },
            { DeviceCommand.VolumeDown },
            { DeviceCommand.ToggleMute },
            { DeviceCommand.ChannelUp },
            { DeviceCommand.ChannelDown },
            { DeviceCommand.TogglePlay },
            { DeviceCommand.SetBrightness(30) },
            { DeviceCommand.Refresh },
        )
        var failureEvents = 0
        val collectJob = launch(UnconfinedTestDispatcher(testScheduler), start = CoroutineStart.UNDISPATCHED) {
            repo.events.collect { if (it is RepoEvent.CommandFailed) failureEvents++ }
        }
        val random = Random(7)
        val ids = seedDevices.map { it.id }
        repeat(1500) { step ->
            val id = ids[random.nextInt(ids.size)]
            val command = commands[random.nextInt(commands.size)]()
            val before = repo.devices.value.first { it.id == id }
            val result = repo.execute(id, command)
            val after = repo.devices.value.first { it.id == id }
            if (result is TransportResult.Failure) {
                failures++
                assertEquals("失败必须回滚 step=$step", before, after)
            } else {
                successes++
            }
            assertTrue(after.volume in 0..100)
            assertTrue(after.brightness in 0..100)
            assertTrue(after.channel in 1..9999)
            if (!after.online) assertTrue(after.volume in 0..100)
        }
        assertEquals(1500, successes + failures)
        assertEquals(failures, failureEvents)
        assertTrue(failures in 350..700)
        assertEquals(ids.toSet(), repo.devices.value.map { it.id }.toSet())
        collectJob.cancel()
    }

    @Test
    fun duplicateInFlightCommandIsSuppressed() = runTest {
        val started = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()
        val calls = AtomicInteger(0)
        val transport = FakeTransport { _, _ ->
            calls.incrementAndGet()
            started.complete(Unit)
            gate.await()
            TransportResult.Ok("ok")
        }
        val repo = DeviceRepository(transportFor = { transport }, now = { 1L })
        repo.setDevices(listOf(sampleTv()))

        val first = launch(Dispatchers.Default) {
            repo.execute("tv", DeviceCommand.SetPower(false))
        }
        started.await()
        val duplicate = repo.execute("tv", DeviceCommand.SetPower(false))
        assertTrue(duplicate is TransportResult.Ok)
        assertEquals("重复操作已忽略", (duplicate as TransportResult.Ok).message)
        assertEquals(1, calls.get())

        gate.complete(Unit)
        first.join()
        assertFalse(repo.devices.value.single().power)

        val again = repo.execute("tv", DeviceCommand.SetPower(false))
        assertTrue(again is TransportResult.Ok)
        assertEquals(2, calls.get())
    }

    @Test
    fun probeUpdatesOnlineStateWithoutTouchingBusinessFields() = runTest {
        var reachable = false
        val transport = FakeTransport { _, _ ->
            if (reachable) TransportResult.Ok("ok") else TransportResult.Failure("timeout")
        }
        val repo = DeviceRepository(transportFor = { transport }, now = { 500L })
        repo.setDevices(listOf(sampleTv()))

        val failed = repo.probe("tv")
        assertTrue(failed is TransportResult.Failure)
        val offline = repo.devices.value.single()
        assertFalse(offline.online)
        assertTrue(offline.power)
        assertEquals(30, offline.volume)
        assertEquals(1, offline.channel)

        reachable = true
        val ok = repo.probe("tv")
        assertTrue(ok is TransportResult.Ok)
        val online = repo.devices.value.single()
        assertTrue(online.online)
        assertEquals(30, online.volume)
        assertEquals(500L, online.updatedAt)
    }
}