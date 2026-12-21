package io.github.wumisc.midevice.model

/** 设备类型：决定卡片图标与可用控制能力。 */
enum class DeviceKind(val label: String, val glyph: String) {
    TV("小米电视", "📺"),
    SPEAKER("小爱音箱", "🔊"),
    LIGHT("灯具", "💡"),
    SOCKET("插座", "🔌"),
    AC("空调", "❄️"),
    OTHER("设备", "📦");

    companion object {
        fun fromName(name: String?): DeviceKind =
            entries.firstOrNull { it.name == name } ?: OTHER
    }
}

enum class Capability { POWER, VOLUME, CHANNEL, MUTE, PLAY_PAUSE, BRIGHTNESS }

data class Device(
    val id: String,
    val name: String,
    val room: String,
    val kind: DeviceKind,
    val model: String = "",
    /** 真实设备局域网地址，形如 192.168.1.10 或 192.168.1.10:54321。 */
    val host: String? = null,
    /** 真实设备 32 位十六进制 token；演示设备为空。 */
    val token: String? = null,
    val capabilities: Set<Capability> = defaultCapabilities(kind),
    val online: Boolean = true,
    val power: Boolean = true,
    val volume: Int = 30,
    val muted: Boolean = false,
    val channel: Int = 1,
    val brightness: Int = 80,
    val playing: Boolean = false,
    val updatedAt: Long = 0L,
    val demo: Boolean = true,
) {
    /** 卡片/列表上的状态摘要。 */
    fun statusText(): String = when {
        !online -> "离线"
        !power -> "已关闭"
        kind == DeviceKind.TV -> buildString {
            append("频道 ").append(channel)
            if (muted) append(" · 静音") else append(" · 音量 ").append(volume)
        }
        kind == DeviceKind.SPEAKER -> buildString {
            append(if (playing) "播放中" else "待机")
            if (muted) append(" · 静音") else append(" · 音量 ").append(volume)
        }
        kind == DeviceKind.LIGHT -> "亮度 $brightness%"
        else -> "已开启"
    }

    companion object {
        fun defaultCapabilities(kind: DeviceKind): Set<Capability> = when (kind) {
            DeviceKind.TV -> setOf(
                Capability.POWER, Capability.VOLUME, Capability.CHANNEL,
                Capability.MUTE, Capability.PLAY_PAUSE,
            )
            DeviceKind.SPEAKER -> setOf(
                Capability.POWER, Capability.VOLUME, Capability.MUTE, Capability.PLAY_PAUSE,
            )
            DeviceKind.LIGHT -> setOf(Capability.POWER, Capability.BRIGHTNESS)
            DeviceKind.SOCKET, DeviceKind.AC -> setOf(Capability.POWER)
            DeviceKind.OTHER -> setOf(Capability.POWER)
        }
    }
}

sealed interface DeviceCommand {
    data class SetPower(val on: Boolean) : DeviceCommand
    data class SetVolume(val value: Int) : DeviceCommand
    data object VolumeUp : DeviceCommand
    data object VolumeDown : DeviceCommand
    data object ToggleMute : DeviceCommand
    data class SetChannel(val value: Int) : DeviceCommand
    data object ChannelUp : DeviceCommand
    data object ChannelDown : DeviceCommand
    data object TogglePlay : DeviceCommand
    data class SetBrightness(val value: Int) : DeviceCommand
    data object Refresh : DeviceCommand
}

/** 纯函数状态归约：无 Android 依赖，可在 JVM 单测里做大量状态机/稳定性测试。 */
object DeviceReducer {
    const val VOLUME_STEP = 5
    const val MAX_VOLUME = 100
    const val MAX_BRIGHTNESS = 100
    const val MIN_CHANNEL = 1
    const val MAX_CHANNEL = 9999

    fun supports(device: Device, command: DeviceCommand): Boolean = when (command) {
        is DeviceCommand.SetPower -> Capability.POWER in device.capabilities
        is DeviceCommand.SetVolume, DeviceCommand.VolumeUp, DeviceCommand.VolumeDown ->
            Capability.VOLUME in device.capabilities
        DeviceCommand.ToggleMute -> Capability.MUTE in device.capabilities
        is DeviceCommand.SetChannel, DeviceCommand.ChannelUp, DeviceCommand.ChannelDown ->
            Capability.CHANNEL in device.capabilities
        DeviceCommand.TogglePlay -> Capability.PLAY_PAUSE in device.capabilities
        is DeviceCommand.SetBrightness -> Capability.BRIGHTNESS in device.capabilities
        DeviceCommand.Refresh -> true
    }

    fun reduce(device: Device, command: DeviceCommand, now: Long = System.currentTimeMillis()): Device {
        if (!supports(device, command)) return device
        if (!device.online && command != DeviceCommand.Refresh) return device

        val next = when (command) {
            is DeviceCommand.SetPower ->
                if (device.power == command.on) device
                else device.copy(power = command.on, playing = if (command.on) device.playing else false)
            is DeviceCommand.SetVolume ->
                device.copy(volume = command.value.coerceIn(0, MAX_VOLUME))
            DeviceCommand.VolumeUp ->
                device.copy(volume = (device.volume + VOLUME_STEP).coerceAtMost(MAX_VOLUME))
            DeviceCommand.VolumeDown ->
                device.copy(volume = (device.volume - VOLUME_STEP).coerceAtLeast(0))
            DeviceCommand.ToggleMute -> device.copy(muted = !device.muted)
            is DeviceCommand.SetChannel ->
                device.copy(channel = command.value.coerceIn(MIN_CHANNEL, MAX_CHANNEL))
            DeviceCommand.ChannelUp ->
                device.copy(channel = (device.channel + 1).coerceAtMost(MAX_CHANNEL))
            DeviceCommand.ChannelDown ->
                device.copy(channel = (device.channel - 1).coerceAtLeast(MIN_CHANNEL))
            DeviceCommand.TogglePlay ->
                if (!device.power) device else device.copy(playing = !device.playing)
            is DeviceCommand.SetBrightness ->
                device.copy(brightness = command.value.coerceIn(0, MAX_BRIGHTNESS))
            DeviceCommand.Refresh -> device
        }
        return if (next == device && command != DeviceCommand.Refresh) device
        else next.copy(updatedAt = now)
    }
}