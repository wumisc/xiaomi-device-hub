package io.github.wumisc.midevice.transport.miio

import io.github.wumisc.midevice.model.Device
import io.github.wumisc.midevice.model.DeviceCommand
import io.github.wumisc.midevice.model.DeviceReducer

data class MiioCall(val method: String, val params: List<Any?>)

/**
 * 设备指令 -> miIO 方法映射。
 *
 * `miIO.info`、`set_power`、`set_volume`、`set_bright` 是 miIO 生态较通用的方法；
 * `set_channel` / `set_mute` / `set_playing` 在不同电视/音箱固件上名称不一，
 * 真机联调阶段需要按具体型号（miIO.info 返回的 model）在此表按型号覆盖。
 */
object MiioCommandMapper {
    fun map(device: Device, command: DeviceCommand): MiioCall? = when (command) {
        is DeviceCommand.SetPower -> MiioCall("set_power", listOf(if (command.on) "on" else "off"))
        is DeviceCommand.SetVolume -> MiioCall("set_volume", listOf(command.value.coerceIn(0, 100)))
        DeviceCommand.VolumeUp -> MiioCall(
            "set_volume",
            listOf((device.volume + DeviceReducer.VOLUME_STEP).coerceAtMost(DeviceReducer.MAX_VOLUME)),
        )
        DeviceCommand.VolumeDown -> MiioCall(
            "set_volume",
            listOf((device.volume - DeviceReducer.VOLUME_STEP).coerceAtLeast(0)),
        )
        DeviceCommand.ToggleMute -> MiioCall("set_mute", listOf(!device.muted))
        is DeviceCommand.SetChannel -> MiioCall("set_channel", listOf(command.value.coerceIn(1, 9999)))
        DeviceCommand.ChannelUp -> MiioCall("set_channel", listOf((device.channel + 1).coerceAtMost(9999)))
        DeviceCommand.ChannelDown -> MiioCall("set_channel", listOf((device.channel - 1).coerceAtLeast(1)))
        DeviceCommand.TogglePlay -> MiioCall("set_playing", listOf(!device.playing))
        is DeviceCommand.SetBrightness -> MiioCall("set_bright", listOf(command.value.coerceIn(0, 100)))
        DeviceCommand.Refresh -> MiioCall("miIO.info", emptyList())
    }
}