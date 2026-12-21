package io.github.wumisc.midevice.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class DeviceReducerTest {

    private fun tv(power: Boolean = true, volume: Int = 30, channel: Int = 1) = Device(
        id = "tv", name = "电视", room = "客厅", kind = DeviceKind.TV,
        power = power, volume = volume, channel = channel, updatedAt = 1L,
    )

    @Test
    fun powerOffStopsPlaybackAndPowerOnKeepsItStopped() {
        val playing = tv().copy(playing = true)
        val off = DeviceReducer.reduce(playing, DeviceCommand.SetPower(false), now = 10L)
        assertFalse(off.power)
        assertFalse(off.playing)
        assertEquals(10L, off.updatedAt)

        val on = DeviceReducer.reduce(off, DeviceCommand.SetPower(true), now = 20L)
        assertTrue(on.power)
        assertFalse(on.playing)
        assertEquals(20L, on.updatedAt)
    }

    @Test
    fun redundantCommandReturnsSameInstance() {
        val device = tv(power = true, volume = 100)
        assertSame(device, DeviceReducer.reduce(device, DeviceCommand.SetPower(true), now = 99L))
        assertSame(device, DeviceReducer.reduce(device, DeviceCommand.ChannelDown, now = 99L))
        assertSame(device, DeviceReducer.reduce(device, DeviceCommand.SetVolume(150), now = 99L))
    }

    @Test
    fun volumeAndBrightnessAreClamped() {
        val d = tv(volume = 95)
        assertEquals(100, DeviceReducer.reduce(d, DeviceCommand.VolumeUp, 2L).volume)
        assertEquals(100, DeviceReducer.reduce(d, DeviceCommand.VolumeUp, 2L).let { DeviceReducer.reduce(it, DeviceCommand.VolumeUp, 2L) }.volume)
        assertEquals(0, DeviceReducer.reduce(d.copy(volume = 3), DeviceCommand.VolumeDown, 2L).volume)
        assertEquals(100, DeviceReducer.reduce(d, DeviceCommand.SetVolume(1000), 2L).volume)
        assertEquals(0, DeviceReducer.reduce(d, DeviceCommand.SetVolume(-5), 2L).volume)

        val light = Device(id = "l", name = "灯", room = "厅", kind = DeviceKind.LIGHT, brightness = 50)
        assertEquals(100, DeviceReducer.reduce(light, DeviceCommand.SetBrightness(999), 3L).brightness)
        assertEquals(0, DeviceReducer.reduce(light, DeviceCommand.SetBrightness(-1), 3L).brightness)
    }

    @Test
    fun channelIsClamped() {
        val d = tv(channel = 1)
        assertEquals(1, DeviceReducer.reduce(d, DeviceCommand.ChannelDown, 4L).channel)
        assertEquals(2, DeviceReducer.reduce(d, DeviceCommand.ChannelUp, 4L).channel)
        assertEquals(9999, DeviceReducer.reduce(d.copy(channel = 9999), DeviceCommand.ChannelUp, 4L).channel)
        assertEquals(1, DeviceReducer.reduce(d, DeviceCommand.SetChannel(0), 4L).channel)
        assertEquals(9999, DeviceReducer.reduce(d, DeviceCommand.SetChannel(100000), 4L).channel)
    }

    @Test
    fun muteAndPlayRespectCapabilitiesAndPower() {
        val d = tv(power = true)
        assertTrue(DeviceReducer.reduce(d, DeviceCommand.ToggleMute, 5L).muted)
        assertTrue(DeviceReducer.reduce(d, DeviceCommand.TogglePlay, 5L).playing)
        val off = d.copy(power = false)
        assertSame(off, DeviceReducer.reduce(off, DeviceCommand.TogglePlay, 5L))
        // 静音不依赖开机状态，关机时也允许切换
        assertTrue(DeviceReducer.reduce(off, DeviceCommand.ToggleMute, 5L).muted)
    }

    @Test
    fun unsupportedCommandsAreIgnored() {
        val socket = Device(id = "s", name = "插座", room = "书房", kind = DeviceKind.SOCKET)
        assertFalse(DeviceReducer.supports(socket, DeviceCommand.SetVolume(10)))
        assertSame(socket, DeviceReducer.reduce(socket, DeviceCommand.SetVolume(10), 5L))
        val light = Device(id = "l", name = "灯", room = "厅", kind = DeviceKind.LIGHT)
        assertSame(light, DeviceReducer.reduce(light, DeviceCommand.TogglePlay, 5L))
        assertSame(light, DeviceReducer.reduce(light, DeviceCommand.ChannelUp, 5L))
    }

    @Test
    fun offlineDeviceOnlyAcceptsRefresh() {
        val offline = tv().copy(online = false, updatedAt = 1L)
        assertSame(offline, DeviceReducer.reduce(offline, DeviceCommand.SetPower(false), 50L))
        assertSame(offline, DeviceReducer.reduce(offline, DeviceCommand.VolumeUp, 50L))
        val refreshed = DeviceReducer.reduce(offline, DeviceCommand.Refresh, 50L)
        assertEquals(50L, refreshed.updatedAt)
        assertFalse(refreshed.online)
    }

    @Test
    fun refreshKeepsStateAndUpdatesTimestamp() {
        val d = tv()
        val refreshed = DeviceReducer.reduce(d, DeviceCommand.Refresh, 77L)
        assertEquals(77L, refreshed.updatedAt)
        assertEquals(d.copy(updatedAt = 77L), refreshed)
        assertEquals(refreshed, DeviceReducer.reduce(refreshed, DeviceCommand.Refresh, 77L))
    }

    @Test
    fun statusTextVariants() {
        assertEquals("离线", tv().copy(online = false).statusText())
        assertEquals("已关闭", tv(power = false).statusText())
        assertEquals("频道 3 · 音量 20", tv(volume = 20, channel = 3).statusText())
        assertEquals("频道 3 · 静音", tv(channel = 3).copy(muted = true).statusText())
        assertEquals("播放中 · 音量 30", DeviceReducer.reduce(Device(id = "s", name = "音箱", room = "厅", kind = DeviceKind.SPEAKER).copy(volume = 30), DeviceCommand.TogglePlay, 1L).statusText())
        assertEquals("亮度 80%", Device(id = "l", name = "灯", room = "厅", kind = DeviceKind.LIGHT).statusText())
        assertEquals("已开启", Device(id = "p", name = "插座", room = "厅", kind = DeviceKind.SOCKET).statusText())
    }

    @Test
    fun randomCommandSequenceMaintainsInvariants() {
        val random = Random(20261221)
        val commands: List<() -> DeviceCommand> = listOf(
            { DeviceCommand.SetPower(random.nextBoolean()) },
            { DeviceCommand.SetVolume(random.nextInt(-50, 150)) },
            { DeviceCommand.VolumeUp },
            { DeviceCommand.VolumeDown },
            { DeviceCommand.ToggleMute },
            { DeviceCommand.SetChannel(random.nextInt(-10, 20000)) },
            { DeviceCommand.ChannelUp },
            { DeviceCommand.ChannelDown },
            { DeviceCommand.TogglePlay },
            { DeviceCommand.SetBrightness(random.nextInt(-10, 200)) },
            { DeviceCommand.Refresh },
        )
        val kinds = DeviceKind.entries
        repeat(200) { round ->
            val initialPower = random.nextBoolean()
            var device = Device(
                id = "d$round", name = "设备", room = "房间", kind = kinds[round % kinds.size],
                online = random.nextBoolean(), power = initialPower,
                volume = random.nextInt(0, 101), channel = random.nextInt(1, 100),
                brightness = random.nextInt(0, 101),
                playing = if (initialPower) random.nextBoolean() else false,
                muted = random.nextBoolean(),
            )
            repeat(40) { step ->
                val command = commands[random.nextInt(commands.size)]()
                val before = device
                val after = DeviceReducer.reduce(device, command, now = (step + 1).toLong())
                assertTrue(after.volume in 0..100)
                assertTrue(after.brightness in 0..100)
                assertTrue(after.channel in 1..9999)
                if (!before.power) assertFalse(after.playing)
                if (!before.online && command != DeviceCommand.Refresh) assertEquals(before, after)
                if (!DeviceReducer.supports(before, command)) assertEquals(before, after)
                device = after
            }
        }
    }
}