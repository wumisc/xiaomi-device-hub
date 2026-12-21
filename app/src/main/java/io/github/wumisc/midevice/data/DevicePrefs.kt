package io.github.wumisc.midevice.data

import android.content.Context
import io.github.wumisc.midevice.model.Device
import io.github.wumisc.midevice.model.DeviceKind
import io.github.wumisc.midevice.transport.miio.MiniJson

/** 真实设备（局域网 miIO）配置持久化：只保存 id/名称/房间/类型/IP/Token。 */
class DevicePrefs(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("midevice_devices", Context.MODE_PRIVATE)

    fun loadRealDevices(): List<Device> {
        val raw = prefs.getString(KEY_REAL, null) ?: return emptyList()
        val parsed = try {
            MiniJson.parse(raw) as? List<*>
        } catch (e: Exception) {
            null
        } ?: return emptyList()
        return parsed.mapNotNull { item ->
            val map = item as? Map<*, *> ?: return@mapNotNull null
            val id = map["id"] as? String ?: return@mapNotNull null
            val name = map["name"] as? String ?: return@mapNotNull null
            val room = map["room"] as? String ?: "未分组"
            val kind = DeviceKind.fromName(map["kind"] as? String)
            val host = map["host"] as? String ?: return@mapNotNull null
            val token = map["token"] as? String ?: return@mapNotNull null
            Device(
                id = id,
                name = name,
                room = room,
                kind = kind,
                model = map["model"] as? String ?: "",
                host = host,
                token = token,
                demo = false,
            )
        }
    }

    fun saveRealDevices(devices: List<Device>) {
        val json = MiniJson.stringify(
            devices.filter { !it.demo && it.host != null && it.token != null }.map { d ->
                mapOf(
                    "id" to d.id,
                    "name" to d.name,
                    "room" to d.room,
                    "kind" to d.kind.name,
                    "model" to d.model,
                    "host" to d.host,
                    "token" to d.token,
                )
            },
        )
        prefs.edit().putString(KEY_REAL, json).apply()
    }

    companion object {
        private const val KEY_REAL = "real_devices_v1"
    }
}