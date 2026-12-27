package io.github.wumisc.midevice.transport.miio

import io.github.wumisc.midevice.model.Device
import io.github.wumisc.midevice.model.DeviceCommand
import io.github.wumisc.midevice.model.DeviceKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class MiioCommandMapperTest {

    private val tv = Device(
        id = "tv", name = "电视", room = "客厅", kind = DeviceKind.TV,
        power = true, volume = 45, muted = false, channel = 3, playing = false,
    )

    @Test
    fun mapsPowerAndVolume() {
        assertEquals(MiioCall("set_power", listOf("on")), MiioCommandMapper.map(tv, DeviceCommand.SetPower(true)))
        assertEquals(MiioCall("set_power", listOf("off")), MiioCommandMapper.map(tv, DeviceCommand.SetPower(false)))
        assertEquals(MiioCall("set_volume", listOf(45)), MiioCommandMapper.map(tv, DeviceCommand.SetVolume(45)))
        assertEquals(MiioCall("set_volume", listOf(100)), MiioCommandMapper.map(tv, DeviceCommand.SetVolume(999)))
        assertEquals(MiioCall("set_volume", listOf(0)), MiioCommandMapper.map(tv, DeviceCommand.SetVolume(-10)))
        assertEquals(MiioCall("set_volume", listOf(50)), MiioCommandMapper.map(tv, DeviceCommand.VolumeUp))
        assertEquals(MiioCall("set_volume", listOf(40)), MiioCommandMapper.map(tv, DeviceCommand.VolumeDown))
        assertEquals(MiioCall("set_volume", listOf(100)), MiioCommandMapper.map(tv.copy(volume = 98), DeviceCommand.VolumeUp))
        assertEquals(MiioCall("set_volume", listOf(0)), MiioCommandMapper.map(tv.copy(volume = 2), DeviceCommand.VolumeDown))
    }

    @Test
    fun mapsMuteChannelPlayAndBrightness() {
        assertEquals(MiioCall("set_mute", listOf(true)), MiioCommandMapper.map(tv, DeviceCommand.ToggleMute))
        assertEquals(MiioCall("set_mute", listOf(false)), MiioCommandMapper.map(tv.copy(muted = true), DeviceCommand.ToggleMute))
        assertEquals(MiioCall("set_channel", listOf(8)), MiioCommandMapper.map(tv, DeviceCommand.SetChannel(8)))
        assertEquals(MiioCall("set_channel", listOf(1)), MiioCommandMapper.map(tv, DeviceCommand.SetChannel(0)))
        assertEquals(MiioCall("set_channel", listOf(4)), MiioCommandMapper.map(tv, DeviceCommand.ChannelUp))
        assertEquals(MiioCall("set_channel", listOf(2)), MiioCommandMapper.map(tv, DeviceCommand.ChannelDown))
        assertEquals(MiioCall("set_channel", listOf(1)), MiioCommandMapper.map(tv.copy(channel = 1), DeviceCommand.ChannelDown))
        assertEquals(MiioCall("set_playing", listOf(true)), MiioCommandMapper.map(tv, DeviceCommand.TogglePlay))
        assertEquals(MiioCall("set_playing", listOf(false)), MiioCommandMapper.map(tv.copy(playing = true), DeviceCommand.TogglePlay))
        assertEquals(MiioCall("set_bright", listOf(77)), MiioCommandMapper.map(tv, DeviceCommand.SetBrightness(77)))
        assertEquals(MiioCall("set_bright", listOf(100)), MiioCommandMapper.map(tv, DeviceCommand.SetBrightness(500)))
        assertEquals(MiioCall("miIO.info", emptyList<Any?>()), MiioCommandMapper.map(tv, DeviceCommand.Refresh))
    }

    @Test
    fun everyCommandHasMapping() {
        val commands = listOf(
            DeviceCommand.SetPower(true), DeviceCommand.SetVolume(10), DeviceCommand.VolumeUp,
            DeviceCommand.VolumeDown, DeviceCommand.ToggleMute, DeviceCommand.SetChannel(2),
            DeviceCommand.ChannelUp, DeviceCommand.ChannelDown, DeviceCommand.TogglePlay,
            DeviceCommand.SetBrightness(10), DeviceCommand.Refresh,
        )
        for (command in commands) {
            assertNotNull("缺少映射: $command", MiioCommandMapper.map(tv, command))
        }
    }

    @Test
    fun profileOverridesMethodsByModelAndFallsBackForUnknown() {
        val profile = MiioDeviceProfile(
            id = "test-profile",
            modelPatterns = listOf("MiTV-Master"),
            powerMethod = "set_power_v2",
            powerOnValue = "start",
            powerOffValue = "stop",
            volumeMethod = "set_volume_v2",
            muteMethod = "set_mute_v2",
            channelMethod = "set_channel_v2",
            playMethod = "set_play_v2",
            brightnessMethod = "set_bright_v2",
        )
        val matching = tv.copy(model = "xiaomi mitv-master 2026")
        assertEquals(
            MiioCall("set_power_v2", listOf("start")),
            MiioCommandMapper.map(matching, DeviceCommand.SetPower(true), listOf(profile)),
        )
        assertEquals(
            MiioCall("set_power_v2", listOf("stop")),
            MiioCommandMapper.map(matching, DeviceCommand.SetPower(false), listOf(profile)),
        )
        assertEquals(
            MiioCall("set_mute_v2", listOf(true)),
            MiioCommandMapper.map(matching, DeviceCommand.ToggleMute, listOf(profile)),
        )
        assertEquals(
            MiioCall("set_play_v2", listOf(true)),
            MiioCommandMapper.map(matching, DeviceCommand.TogglePlay, listOf(profile)),
        )

        val unknown = tv.copy(model = "unknown.model")
        assertNull(MiioCommandMapper.profileFor(unknown.model, listOf(profile)))
        assertEquals(
            MiioCall("set_power", listOf("on")),
            MiioCommandMapper.map(unknown, DeviceCommand.SetPower(true), listOf(profile)),
        )
        assertNull(MiioCommandMapper.profileFor("", listOf(profile)))
    }
}