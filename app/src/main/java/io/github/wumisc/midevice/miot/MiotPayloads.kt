package io.github.wumisc.midevice.miot

import io.github.wumisc.midevice.model.Device
import io.github.wumisc.midevice.model.DeviceCommand
import io.github.wumisc.midevice.model.DeviceKind
import io.github.wumisc.midevice.transport.miio.MiniJson

/** MIoT 规范里的属性路径（siid = service id，piid = property id）。 */
data class MiotProperty(val siid: Int, val piid: Int)

/** MIoT 设备规范参考表：后续接入小米云端（miot-spec / ha_xiaomi_home 同款接口）时使用。 */
object MiotSpecs {
    fun power(kind: DeviceKind): MiotProperty = when (kind) {
        DeviceKind.LIGHT -> MiotProperty(2, 1)
        DeviceKind.SOCKET -> MiotProperty(2, 1)
        DeviceKind.TV -> MiotProperty(2, 1)
        DeviceKind.AC -> MiotProperty(2, 1)
        DeviceKind.SPEAKER -> MiotProperty(2, 1)
        DeviceKind.OTHER -> MiotProperty(2, 1)
    }

    fun volume(kind: DeviceKind): MiotProperty = when (kind) {
        DeviceKind.SPEAKER -> MiotProperty(2, 2)
        else -> MiotProperty(2, 2)
    }

    fun brightness(kind: DeviceKind): MiotProperty = when (kind) {
        DeviceKind.LIGHT -> MiotProperty(2, 2)
        else -> MiotProperty(2, 2)
    }
}

/** 小米云端 MIoT 调用报文构造（与 XiaoMi/ha_xiaomi_home 使用的 miotspec 请求格式一致）。 */
object MiotPayloads {
    fun getProperties(did: String, properties: List<MiotProperty>): String =
        MiniJson.stringify(
            linkedMapOf(
                "method" to "get_properties",
                "params" to properties.map { linkedMapOf("did" to did, "siid" to it.siid, "piid" to it.piid) },
            ),
        )

    fun setProperty(did: String, property: MiotProperty, value: Any): String =
        MiniJson.stringify(
            linkedMapOf(
                "method" to "set_properties",
                "params" to listOf(
                    linkedMapOf("did" to did, "siid" to property.siid, "piid" to property.piid, "value" to value),
                ),
            ),
        )

    /** 把本地控制指令翻译成 MIoT set_properties 值；不支持的返回 null。 */
    fun encodeCommand(device: Device, did: String, command: DeviceCommand): String? = when (command) {
        is DeviceCommand.SetPower ->
            setProperty(did, MiotSpecs.power(device.kind), command.on)
        is DeviceCommand.SetVolume, DeviceCommand.VolumeUp, DeviceCommand.VolumeDown -> {
            val value = when (command) {
                is DeviceCommand.SetVolume -> command.value
                DeviceCommand.VolumeUp -> device.volume + 5
                else -> device.volume - 5
            }.coerceIn(0, 100)
            setProperty(did, MiotSpecs.volume(device.kind), value)
        }
        is DeviceCommand.SetBrightness ->
            setProperty(did, MiotSpecs.brightness(device.kind), command.value.coerceIn(0, 100))
        DeviceCommand.Refresh ->
            getProperties(did, listOf(MiotSpecs.power(device.kind)))
        else -> null
    }
}