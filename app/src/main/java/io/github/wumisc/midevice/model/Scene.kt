package io.github.wumisc.midevice.model

data class SceneAction(val deviceId: String, val command: DeviceCommand)

data class DeviceScene(
    val id: String,
    val name: String,
    val glyph: String,
    val actions: List<SceneAction>,
)

data class SceneFailure(
    val deviceId: String,
    val deviceName: String,
    val reason: String,
)

data class SceneResult(
    val sceneId: String,
    val sceneName: String,
    val succeeded: Int,
    val failed: List<SceneFailure>,
) {
    val total: Int get() = succeeded + failed.size
    val allSucceeded: Boolean get() = failed.isEmpty()

    fun summary(): String {
        if (allSucceeded) return "「$sceneName」已完成 $succeeded 项"
        val detail = failed.take(2).joinToString("、") { "${it.deviceName}（${it.reason}）" }
        val suffix = if (failed.size > 2) " 等 ${failed.size} 项" else ""
        return "「$sceneName」完成 $succeeded/$total，失败：$detail$suffix"
    }
}

/** 按当前设备列表动态生成的内置场景，不依赖固定设备 id。 */
object SceneTemplates {
    fun build(devices: List<Device>): List<DeviceScene> {
        val home = devices.mapNotNull { device ->
            val wantsOn = device.kind == DeviceKind.LIGHT ||
                device.kind == DeviceKind.AC ||
                device.kind == DeviceKind.SOCKET
            if (wantsOn && Capability.POWER in device.capabilities) {
                SceneAction(device.id, DeviceCommand.SetPower(true))
            } else {
                null
            }
        }
        val away = devices.mapNotNull { device ->
            if (Capability.POWER in device.capabilities) {
                SceneAction(device.id, DeviceCommand.SetPower(false))
            } else {
                null
            }
        }
        val cinemaTargets = devices
            .filter { it.room == "客厅" && (it.kind == DeviceKind.TV || it.kind == DeviceKind.LIGHT) }
            .ifEmpty { devices.filter { it.kind == DeviceKind.TV || it.kind == DeviceKind.LIGHT } }
        val cinema = cinemaTargets.flatMap { device ->
            buildList {
                if (device.kind == DeviceKind.TV) {
                    if (Capability.POWER in device.capabilities) add(SceneAction(device.id, DeviceCommand.SetPower(true)))
                    if (Capability.VOLUME in device.capabilities) add(SceneAction(device.id, DeviceCommand.SetVolume(25)))
                }
                if (device.kind == DeviceKind.LIGHT) {
                    if (Capability.POWER in device.capabilities) add(SceneAction(device.id, DeviceCommand.SetPower(true)))
                    if (Capability.BRIGHTNESS in device.capabilities) add(SceneAction(device.id, DeviceCommand.SetBrightness(20)))
                }
            }
        }
        return listOf(
            DeviceScene("home", "回家", "🏠", home),
            DeviceScene("away", "离家", "🚪", away),
            DeviceScene("cinema", "影院", "🎬", cinema),
        )
    }
}