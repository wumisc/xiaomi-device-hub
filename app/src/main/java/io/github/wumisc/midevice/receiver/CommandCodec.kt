package io.github.wumisc.midevice.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import io.github.wumisc.midevice.MiDeviceApp
import io.github.wumisc.midevice.model.DeviceCommand

/** 把指令编解码成可跨 PendingIntent / RemoteViews 传递的短字符串。 */
object CommandCodec {
    fun encode(command: DeviceCommand): String = when (command) {
        is DeviceCommand.SetPower -> "POWER:${if (command.on) 1 else 0}"
        is DeviceCommand.SetVolume -> "VOLUME:${command.value}"
        DeviceCommand.VolumeUp -> "VOLUME_UP"
        DeviceCommand.VolumeDown -> "VOLUME_DOWN"
        DeviceCommand.ToggleMute -> "TOGGLE_MUTE"
        is DeviceCommand.SetChannel -> "CHANNEL:${command.value}"
        DeviceCommand.ChannelUp -> "CHANNEL_UP"
        DeviceCommand.ChannelDown -> "CHANNEL_DOWN"
        DeviceCommand.TogglePlay -> "TOGGLE_PLAY"
        is DeviceCommand.SetBrightness -> "BRIGHTNESS:${command.value}"
        DeviceCommand.Refresh -> "REFRESH"
    }

    fun decode(spec: String): DeviceCommand? {
        val trimmed = spec.trim()
        return when {
            trimmed == "VOLUME_UP" -> DeviceCommand.VolumeUp
            trimmed == "VOLUME_DOWN" -> DeviceCommand.VolumeDown
            trimmed == "TOGGLE_MUTE" -> DeviceCommand.ToggleMute
            trimmed == "CHANNEL_UP" -> DeviceCommand.ChannelUp
            trimmed == "CHANNEL_DOWN" -> DeviceCommand.ChannelDown
            trimmed == "TOGGLE_PLAY" -> DeviceCommand.TogglePlay
            trimmed == "REFRESH" -> DeviceCommand.Refresh
            trimmed.startsWith("POWER:") -> {
                val v = trimmed.removePrefix("POWER:").toIntOrNull() ?: return null
                DeviceCommand.SetPower(v != 0)
            }
            trimmed.startsWith("VOLUME:") -> {
                val v = trimmed.removePrefix("VOLUME:").toIntOrNull() ?: return null
                DeviceCommand.SetVolume(v.coerceIn(0, 100))
            }
            trimmed.startsWith("BRIGHTNESS:") -> {
                val v = trimmed.removePrefix("BRIGHTNESS:").toIntOrNull() ?: return null
                DeviceCommand.SetBrightness(v.coerceIn(0, 100))
            }
            trimmed.startsWith("CHANNEL:") -> {
                val v = trimmed.removePrefix("CHANNEL:").toIntOrNull() ?: return null
                DeviceCommand.SetChannel(v.coerceAtLeast(1))
            }
            else -> null
        }
    }
}

class DeviceCommandReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_EXECUTE) return
        val deviceId = intent.getStringExtra(EXTRA_DEVICE_ID) ?: return
        val spec = intent.getStringExtra(EXTRA_COMMAND) ?: return
        val command = CommandCodec.decode(spec) ?: return
        val app = context.applicationContext as? MiDeviceApp ?: return
        app.dispatch(deviceId, command)
    }

    companion object {
        const val ACTION_EXECUTE = "io.github.wumisc.midevice.action.EXECUTE"
        const val EXTRA_DEVICE_ID = "device_id"
        const val EXTRA_COMMAND = "command"

        fun executeIntent(context: Context, deviceId: String, command: DeviceCommand): Intent =
            Intent(context, DeviceCommandReceiver::class.java)
                .setAction(ACTION_EXECUTE)
                .putExtra(EXTRA_DEVICE_ID, deviceId)
                .putExtra(EXTRA_COMMAND, CommandCodec.encode(command))
    }
}