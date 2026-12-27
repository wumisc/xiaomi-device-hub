package io.github.wumisc.midevice.transport.miio

import io.github.wumisc.midevice.model.Device
import io.github.wumisc.midevice.model.DeviceCommand
import io.github.wumisc.midevice.model.DeviceReducer

data class MiioCall(val method: String, val params: List<Any?>)

/**
 * 按 `miIO.info` 返回的 model 覆盖方法名/开关值。
 * 没有真机确认过的型号不硬编码猜测；真机联调拿到 model 后往 DEFAULT_PROFILES 里加数据即可。
 */
data class MiioDeviceProfile(
    val id: String,
    val modelPatterns: List<String>,
    val powerMethod: String = "set_power",
    val powerOnValue: String = "on",
    val powerOffValue: String = "off",
    val volumeMethod: String = "set_volume",
    val muteMethod: String = "set_mute",
    val channelMethod: String = "set_channel",
    val playMethod: String = "set_playing",
    val brightnessMethod: String = "set_bright",
) {
    fun matches(model: String): Boolean {
        val normalized = model.trim()
        if (normalized.isEmpty() || modelPatterns.isEmpty()) return false
        return modelPatterns.any { pattern ->
            pattern.trim().isNotEmpty() && normalized.contains(pattern.trim(), ignoreCase = true)
        }
    }
}

/**
 * 设备指令 -> miIO 方法映射。
 *
 * `miIO.info`、`set_power`、`set_volume`、`set_bright` 是 miIO 生态较通用的方法；
 * `set_channel` / `set_mute` / `set_playing` 在不同电视/音箱固件上名称不一，
 * 可通过 [MiioDeviceProfile] 按具体型号覆盖，未知型号回退通用方法表。
 */
object MiioCommandMapper {
    /** 真机验证后填入；空表表示全部走通用方法。 */
    val DEFAULT_PROFILES: List<MiioDeviceProfile> = emptyList()

    fun profileFor(model: String, profiles: List<MiioDeviceProfile> = DEFAULT_PROFILES): MiioDeviceProfile? =
        profiles.firstOrNull { it.matches(model) }

    fun map(
        device: Device,
        command: DeviceCommand,
        profiles: List<MiioDeviceProfile> = DEFAULT_PROFILES,
    ): MiioCall? {
        val profile = profileFor(device.model, profiles)
        val powerMethod = profile?.powerMethod ?: "set_power"
        val powerOn = profile?.powerOnValue ?: "on"
        val powerOff = profile?.powerOffValue ?: "off"
        val volumeMethod = profile?.volumeMethod ?: "set_volume"
        val muteMethod = profile?.muteMethod ?: "set_mute"
        val channelMethod = profile?.channelMethod ?: "set_channel"
        val playMethod = profile?.playMethod ?: "set_playing"
        val brightnessMethod = profile?.brightnessMethod ?: "set_bright"
        return when (command) {
            is DeviceCommand.SetPower -> MiioCall(powerMethod, listOf(if (command.on) powerOn else powerOff))
            is DeviceCommand.SetVolume -> MiioCall(volumeMethod, listOf(command.value.coerceIn(0, 100)))
            DeviceCommand.VolumeUp -> MiioCall(
                volumeMethod,
                listOf((device.volume + DeviceReducer.VOLUME_STEP).coerceAtMost(DeviceReducer.MAX_VOLUME)),
            )
            DeviceCommand.VolumeDown -> MiioCall(
                volumeMethod,
                listOf((device.volume - DeviceReducer.VOLUME_STEP).coerceAtLeast(0)),
            )
            DeviceCommand.ToggleMute -> MiioCall(muteMethod, listOf(!device.muted))
            is DeviceCommand.SetChannel -> MiioCall(channelMethod, listOf(command.value.coerceIn(1, 9999)))
            DeviceCommand.ChannelUp -> MiioCall(channelMethod, listOf((device.channel + 1).coerceAtMost(9999)))
            DeviceCommand.ChannelDown -> MiioCall(channelMethod, listOf((device.channel - 1).coerceAtLeast(1)))
            DeviceCommand.TogglePlay -> MiioCall(playMethod, listOf(!device.playing))
            is DeviceCommand.SetBrightness -> MiioCall(brightnessMethod, listOf(command.value.coerceIn(0, 100)))
            DeviceCommand.Refresh -> MiioCall("miIO.info", emptyList())
        }
    }
}