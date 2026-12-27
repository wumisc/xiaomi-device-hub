package io.github.wumisc.midevice.data

import io.github.wumisc.midevice.model.Device
import io.github.wumisc.midevice.model.DeviceKind
import io.github.wumisc.midevice.transport.miio.MiniJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DevicePrefsCodecTest {

    private class ReverseCipher : SecretCipher {
        var failDecrypt = false
        override fun encrypt(plaintext: String): String = "c" + plaintext.reversed()
        override fun decrypt(ciphertext: String): String? {
            if (failDecrypt || !ciphertext.startsWith("c")) return null
            return ciphertext.removePrefix("c").reversed()
        }
    }

    private val token = "00112233445566778899aabbccddeeff"
    private val device = Device(
        id = "real-1",
        name = "客厅电视",
        room = "客厅",
        kind = DeviceKind.TV,
        model = "Xiaomi TV",
        host = "192.168.1.50",
        token = token,
        demo = false,
    )

    @Test
    fun roundTripEncryptsTokenAndDoesNotLeakPlaintext() {
        val cipher = ReverseCipher()
        val raw = DevicePrefsCodec.encode(listOf(device), cipher)
        assertFalse("序列化结果不应包含明文 Token", raw.contains(token))
        assertTrue(raw.contains("enc:v1:"))

        val decoded = DevicePrefsCodec.decode(raw, cipher)
        assertFalse(decoded.needsMigration)
        val restored = decoded.devices.single()
        assertEquals(device.id, restored.id)
        assertEquals(device.name, restored.name)
        assertEquals(device.host, restored.host)
        assertEquals(token, restored.token)
        assertFalse(restored.demo)
    }

    @Test
    fun legacyPlaintextTokenIsReadAndMarkedForMigration() {
        val legacyToken = "00:11:22:33:44:55:66:77:88:99:AA:BB:CC:DD:EE:FF"
        val legacy = MiniJson.stringify(
            listOf(
                mapOf(
                    "id" to device.id,
                    "name" to device.name,
                    "room" to device.room,
                    "kind" to device.kind.name,
                    "model" to device.model,
                    "host" to device.host,
                    "token" to legacyToken,
                ),
            ),
        )
        val decoded = DevicePrefsCodec.decode(legacy, ReverseCipher())
        assertTrue(decoded.needsMigration)
        assertEquals(token, decoded.devices.single().token)
    }

    @Test
    fun corruptedCiphertextIsSkippedWithoutCrash() {
        val cipher = ReverseCipher()
        val raw = DevicePrefsCodec.encode(listOf(device), cipher)
        val corrupted = raw.replace("enc:v1:", "enc:v1:bad")
        val decoded = DevicePrefsCodec.decode(corrupted, cipher)
        assertTrue(decoded.devices.isEmpty())
    }

    @Test
    fun malformedJsonAndInvalidEntriesAreIgnored() {
        assertEquals(0, DevicePrefsCodec.decode("not-json", ReverseCipher()).devices.size)
        val invalidToken = MiniJson.stringify(
            listOf(mapOf("id" to "x", "name" to "x", "host" to "1.2.3.4", "token" to "xyz")),
        )
        assertEquals(0, DevicePrefsCodec.decode(invalidToken, ReverseCipher()).devices.size)
    }

    @Test
    fun demoAndIncompleteDevicesAreNotPersisted() {
        val raw = DevicePrefsCodec.encode(
            listOf(
                device.copy(id = "demo", demo = true),
                device.copy(id = "no-token", token = null),
                device.copy(id = "no-host", host = null),
                device,
            ),
            ReverseCipher(),
        )
        val decoded = DevicePrefsCodec.decode(raw, ReverseCipher())
        assertEquals(listOf("real-1"), decoded.devices.map { it.id })
    }
}