package io.github.wumisc.midevice.data

import io.github.wumisc.midevice.model.Device
import io.github.wumisc.midevice.model.DeviceKind
import io.github.wumisc.midevice.transport.miio.MiioProtocol
import io.github.wumisc.midevice.transport.miio.MiniJson

data class DecodedDevices(
    val devices: List<Device>,
    /** 旧版本明文保存的 Token 已被读出，调用方应尽快用密文重写。 */
    val needsMigration: Boolean = false,
)

/**
 * 真实设备配置的序列化/反序列化（纯 Kotlin，可在 JVM 单测直接验证）。
 * Token 字段带 `enc:v1:` 前缀并交给 SecretCipher 加密；无前缀视为旧版明文并标记迁移。
 */
object DevicePrefsCodec {
    private const val ENC_PREFIX = "enc:v1:"

    fun encode(devices: List<Device>, cipher: SecretCipher): String {
        val payload = devices
            .filter { !it.demo && !it.host.isNullOrBlank() && !it.token.isNullOrBlank() }
            .map { device ->
                val token = device.token!!
                mapOf(
                    "id" to device.id,
                    "name" to device.name,
                    "room" to device.room,
                    "kind" to device.kind.name,
                    "model" to device.model,
                    "host" to device.host,
                    "token" to (ENC_PREFIX + cipher.encrypt(token)),
                )
            }
        return MiniJson.stringify(payload)
    }

    fun decode(raw: String, cipher: SecretCipher): DecodedDevices {
        val parsed = try {
            MiniJson.parse(raw) as? List<*>
        } catch (e: Exception) {
            null
        } ?: return DecodedDevices(emptyList())
        var needsMigration = false
        val devices = parsed.mapNotNull { item ->
            val map = item as? Map<*, *> ?: return@mapNotNull null
            val id = map["id"] as? String ?: return@mapNotNull null
            val name = map["name"] as? String ?: return@mapNotNull null
            val room = map["room"] as? String ?: "未分组"
            val kind = DeviceKind.fromName(map["kind"] as? String)
            val host = (map["host"] as? String)?.trim().orEmpty()
            if (host.isEmpty()) return@mapNotNull null
            val storedToken = map["token"] as? String ?: return@mapNotNull null
            val token = if (storedToken.startsWith(ENC_PREFIX)) {
                cipher.decrypt(storedToken.removePrefix(ENC_PREFIX)) ?: return@mapNotNull null
            } else {
                needsMigration = true
                storedToken
            }
            val tokenBytes = MiioProtocol.parseToken(token) ?: return@mapNotNull null
            Device(
                id = id,
                name = name,
                room = room,
                kind = kind,
                model = map["model"] as? String ?: "",
                host = host,
                token = MiioProtocol.tokenHex(tokenBytes),
                demo = false,
            )
        }
        return DecodedDevices(devices, needsMigration)
    }
}