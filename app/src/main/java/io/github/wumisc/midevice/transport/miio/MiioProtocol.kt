package io.github.wumisc.midevice.transport.miio

import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * 小米局域网 miIO 协议（UDP 54321）的纯 Kotlin 实现。
 *
 * 报文结构（大端）：
 *  0..1   magic 0x2131
 *  2..3   length（含 32 字节头）
 *  4..7   unknown（普通包为 0，hello 包为 0xffffffff）
 *  8..11  deviceId
 * 12..15  stamp/ts（hello 包为 0xffffffff）
 * 16..31  checksum = MD5(header[0..16] + token + encryptedPayload)
 *
 * 加密：AES-128-CBC/PKCS7，key = MD5(token)，iv = MD5(key + token)。
 * 该算法与 python-miio / node-miio 的实现保持一致（见 tools 目录外的参考实现说明）。
 */
object MiioCrypto {
    private const val AES = "AES/CBC/PKCS5Padding"

    fun md5(vararg parts: ByteArray): ByteArray {
        val digest = MessageDigest.getInstance("MD5")
        for (part in parts) digest.update(part)
        return digest.digest()
    }

    fun keyIv(token: ByteArray): Pair<ByteArray, ByteArray> {
        require(token.size == 16) { "token must be 16 bytes" }
        val key = md5(token)
        val iv = md5(key, token)
        return key to iv
    }

    fun encrypt(token: ByteArray, plain: ByteArray): ByteArray {
        val (key, iv) = keyIv(token)
        val cipher = Cipher.getInstance(AES)
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
        return cipher.doFinal(plain)
    }

    fun decrypt(token: ByteArray, encrypted: ByteArray): ByteArray {
        val (key, iv) = keyIv(token)
        val cipher = Cipher.getInstance(AES)
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
        return cipher.doFinal(encrypted)
    }
}

data class MiioHeader(
    val length: Int,
    val unknown: Long,
    val deviceId: Long,
    val stamp: Long,
)

sealed interface MiioDecodeResult {
    data class Ok(
        val header: MiioHeader,
        val payloadText: String,
        val json: Any?,
    ) : MiioDecodeResult

    data class Invalid(val reason: String) : MiioDecodeResult
}

object MiioProtocol {
    const val MAGIC = 0x2131
    const val HEADER_SIZE = 32
    const val DEFAULT_PORT = 54321
    const val MAX_PACKET_SIZE = 16 * 1024
    private const val ALL_ONES = 0xffffffffL

    fun parseToken(tokenHex: String?): ByteArray? {
        if (tokenHex == null) return null
        val cleaned = tokenHex.trim().replace(":", "").replace(" ", "").replace("-", "")
        if (cleaned.length != 32) return null
        if (cleaned.any { it.digitToIntOrNull(16) == null }) return null
        val bytes = ByteArray(16) { i -> cleaned.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
        if (bytes.all { it == 0.toByte() }) return null
        return bytes
    }

    fun tokenHex(token: ByteArray): String = token.joinToString("") { "%02x".format(it) }

    /** 32 字节 hello 发现包：bytes[4..31] 全 0xFF。 */
    fun helloRequest(): ByteArray {
        val packet = ByteArray(HEADER_SIZE)
        putU16(packet, 0, MAGIC)
        putU16(packet, 2, HEADER_SIZE)
        for (i in 4 until HEADER_SIZE) packet[i] = 0xff.toByte()
        return packet
    }

    fun encodeRequest(token: ByteArray, deviceId: Long, stamp: Long, json: String): ByteArray {
        require(token.size == 16) { "token must be 16 bytes" }
        val encrypted = MiioCrypto.encrypt(token, json.toByteArray(Charsets.UTF_8))
        val total = HEADER_SIZE + encrypted.size
        val packet = ByteArray(total)
        putU16(packet, 0, MAGIC)
        putU16(packet, 2, total)
        putU32(packet, 4, 0)
        putU32(packet, 8, deviceId)
        putU32(packet, 12, stamp)
        val checksum = MiioCrypto.md5(packet.copyOfRange(0, 16), token, encrypted)
        checksum.copyInto(packet, 16)
        encrypted.copyInto(packet, HEADER_SIZE)
        return packet
    }

    fun encodeRequest(
        token: ByteArray,
        deviceId: Long,
        stamp: Long,
        id: Long,
        method: String,
        params: List<Any?> = emptyList(),
    ): ByteArray = encodeRequest(token, deviceId, stamp, buildRequestJson(id, method, params))

    fun buildRequestJson(id: Long, method: String, params: List<Any?> = emptyList()): String =
        MiniJson.stringify(linkedMapOf("id" to id, "method" to method, "params" to params))

    fun parseHeader(bytes: ByteArray): MiioHeader? {
        if (bytes.size < HEADER_SIZE) return null
        if (readU16(bytes, 0) != MAGIC) return null
        val length = readU16(bytes, 2)
        if (length < HEADER_SIZE || length > MAX_PACKET_SIZE) return null
        return MiioHeader(
            length = length,
            unknown = readU32(bytes, 4),
            deviceId = readU32(bytes, 8),
            stamp = readU32(bytes, 12),
        )
    }

    /** 解析 hello 回复：只需要头部的 deviceId 与 stamp。 */
    fun parseHello(bytes: ByteArray): MiioHeader? {
        val header = parseHeader(bytes) ?: return null
        if (header.length != HEADER_SIZE) return null
        if (header.deviceId == 0L || header.deviceId == ALL_ONES) return null
        return header
    }

    /**
     * 解析设备响应。token 为空时跳过校验和（仅用于调试），有 token 时必须校验通过并解密。
     * 任何畸形/超长/解密失败都返回 Invalid，绝不抛出异常。
     */
    fun decodeResponse(token: ByteArray?, bytes: ByteArray): MiioDecodeResult {
        val header = parseHeader(bytes) ?: return MiioDecodeResult.Invalid("bad header")
        val total = header.length
        if (bytes.size < total) return MiioDecodeResult.Invalid("truncated packet: ${bytes.size} < $total")
        val payload = bytes.copyOfRange(HEADER_SIZE, total)
        if (payload.isEmpty()) {
            return MiioDecodeResult.Ok(header, "", null)
        }
        if (token == null) return MiioDecodeResult.Invalid("token required")
        val expected = MiioCrypto.md5(bytes.copyOfRange(0, 16), token, payload)
        val actual = bytes.copyOfRange(16, 32)
        if (!MessageDigest.isEqual(expected, actual)) return MiioDecodeResult.Invalid("checksum mismatch")
        val plain = try {
            MiioCrypto.decrypt(token, payload)
        } catch (e: Exception) {
            return MiioDecodeResult.Invalid("decrypt failed: ${e.javaClass.simpleName}")
        }
        val trimmed = trimTrailingZeros(plain)
        val text = String(trimmed, Charsets.UTF_8)
        val parsed = try {
            MiniJson.parse(text)
        } catch (e: Exception) {
            return MiioDecodeResult.Invalid("json parse failed")
        }
        return MiioDecodeResult.Ok(header, text, parsed)
    }

    fun extractCall(values: Any?): MiioCallResult? {
        val map = values as? Map<*, *> ?: return null
        val id = (map["id"] as? Number)?.toLong()
        val result = map["result"]
        val error = map["error"] as? Map<*, *>
        return MiioCallResult(id, result, error)
    }

    private fun trimTrailingZeros(bytes: ByteArray): ByteArray {
        var end = bytes.size
        while (end > 0 && bytes[end - 1] == 0.toByte()) end--
        return if (end == bytes.size) bytes else bytes.copyOf(end)
    }

    internal fun putU16(buf: ByteArray, offset: Int, value: Int) {
        buf[offset] = ((value ushr 8) and 0xff).toByte()
        buf[offset + 1] = (value and 0xff).toByte()
    }

    internal fun putU32(buf: ByteArray, offset: Int, value: Long) {
        buf[offset] = ((value ushr 24) and 0xff).toByte()
        buf[offset + 1] = ((value ushr 16) and 0xff).toByte()
        buf[offset + 2] = ((value ushr 8) and 0xff).toByte()
        buf[offset + 3] = (value and 0xff).toByte()
    }

    internal fun readU16(buf: ByteArray, offset: Int): Int =
        ((buf[offset].toInt() and 0xff) shl 8) or (buf[offset + 1].toInt() and 0xff)

    internal fun readU32(buf: ByteArray, offset: Int): Long =
        ((buf[offset].toLong() and 0xff) shl 24) or
            ((buf[offset + 1].toLong() and 0xff) shl 16) or
            ((buf[offset + 2].toLong() and 0xff) shl 8) or
            (buf[offset + 3].toLong() and 0xff)
}

data class MiioCallResult(
    val id: Long?,
    val result: Any?,
    val error: Map<*, *>?,
) {
    val isSuccess: Boolean get() = error == null
    fun errorMessage(): String? = error?.get("message")?.toString()
}