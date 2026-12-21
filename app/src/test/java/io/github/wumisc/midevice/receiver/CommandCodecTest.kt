package io.github.wumisc.midevice.receiver

import io.github.wumisc.midevice.model.DeviceCommand
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CommandCodecTest {

    @Test
    fun roundTripAllCommands() {
        val commands = listOf(
            DeviceCommand.SetPower(true),
            DeviceCommand.SetPower(false),
            DeviceCommand.SetVolume(0),
            DeviceCommand.SetVolume(35),
            DeviceCommand.SetVolume(100),
            DeviceCommand.VolumeUp,
            DeviceCommand.VolumeDown,
            DeviceCommand.ToggleMute,
            DeviceCommand.SetChannel(1),
            DeviceCommand.SetChannel(128),
            DeviceCommand.ChannelUp,
            DeviceCommand.ChannelDown,
            DeviceCommand.TogglePlay,
            DeviceCommand.SetBrightness(0),
            DeviceCommand.SetBrightness(73),
            DeviceCommand.SetBrightness(100),
            DeviceCommand.Refresh,
        )
        for (command in commands) {
            val spec = CommandCodec.encode(command)
            assertEquals("编码后无法还原: $command -> $spec", command, CommandCodec.decode(spec))
        }
    }

    @Test
    fun decodeClampsOutOfRangeNumbers() {
        assertEquals(DeviceCommand.SetVolume(100), CommandCodec.decode("VOLUME:999"))
        assertEquals(DeviceCommand.SetVolume(0), CommandCodec.decode("VOLUME:-20"))
        assertEquals(DeviceCommand.SetBrightness(100), CommandCodec.decode("BRIGHTNESS:101"))
        assertEquals(DeviceCommand.SetBrightness(0), CommandCodec.decode("BRIGHTNESS:-1"))
        assertEquals(DeviceCommand.SetChannel(1), CommandCodec.decode("CHANNEL:0"))
        assertEquals(DeviceCommand.SetPower(true), CommandCodec.decode("POWER:2"))
        assertEquals(DeviceCommand.SetPower(false), CommandCodec.decode("POWER:0"))
    }

    @Test
    fun decodeRejectsGarbage() {
        val invalid = listOf(
            "", " ", "power:1", "POWER", "POWER:", "POWER:abc", "VOLUME:", "VOLUME:1.5",
            "CHANNEL:seven", "UNKNOWN", "TOGGLE-MUTE",
        )
        for (spec in invalid) {
            assertNull("应拒绝: $spec", CommandCodec.decode(spec))
        }
    }
}