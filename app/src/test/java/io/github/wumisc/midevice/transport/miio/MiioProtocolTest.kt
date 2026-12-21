package io.github.wumisc.midevice.transport.miio

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class MiioProtocolTest {

    private val tokenHex = "00112233445566778899aabbccddeeff"
    private val token = MiioProtocol.parseToken(tokenHex)!!
    private val deviceId = 0x01020304L
    private val stamp = 0x11223344L
    private val requestJson = """{"id":1,"method":"miIO.info","params":[]}"""

    /** 由独立实现（Python hashlib + openssl aes-128-cbc）生成的黄金向量。 */
    private val goldenKeyHex = "6e8311168ee16d6aa1aa48c64145003c"
    private val goldenIvHex = "6f434fa9acd75da73e5fb999f641cda2"
    private val goldenPacketHex =
        "2131005000000000010203041122334452aca171bdb481f871a61ad32ebc35bd" +
            "a5516ec6151955dc2bb2d43e7c84c18352a39a7f22fd2903d282a5783c6d56ac" +
            "8c9c7629130a25fac17d38175c1a7799"

    private fun hexBytes(hex: String): ByteArray =
        ByteArray(hex.length / 2) { i -> hex.substring(i * 2, i * 2 + 2).toInt(16).toByte() }

    @Test
    fun parseTokenAcceptsValidFormats() {
        assertArrayEquals(hexBytes(tokenHex), token)
        assertNotNull(MiioProtocol.parseToken("0011 2233 4455 6677 8899 AABB CCDD EEFF"))
        assertNotNull(MiioProtocol.parseToken("00:11:22:33:44:55:66:77:88:99:aa:bb:cc:dd:ee:ff"))
        assertNotNull(MiioProtocol.parseToken("  00112233-4455-6677-8899-aabbccddeeff  "))
        assertEquals(tokenHex, MiioProtocol.tokenHex(token))
    }

    @Test
    fun parseTokenRejectsInvalid() {
        assertNull(MiioProtocol.parseToken(null))
        assertNull(MiioProtocol.parseToken(""))
        assertNull(MiioProtocol.parseToken("0011"))
        assertNull(MiioProtocol.parseToken("zz112233445566778899aabbccddeeff"))
        assertNull(MiioProtocol.parseToken("00112233445566778899aabbccddeeff00"))
        assertNull(MiioProtocol.parseToken("00000000000000000000000000000000"))
    }

    @Test
    fun helloRequestLayout() {
        val hello = MiioProtocol.helloRequest()
        assertEquals(32, hello.size)
        assertEquals(0x21.toByte(), hello[0])
        assertEquals(0x31.toByte(), hello[1])
        assertEquals(0x00.toByte(), hello[2])
        assertEquals(0x20.toByte(), hello[3])
        for (i in 4 until 32) assertEquals(0xff.toByte(), hello[i])
    }

    @Test
    fun keyIvMatchesGoldenVector() {
        val (key, iv) = MiioCrypto.keyIv(token)
        assertEquals(goldenKeyHex, MiioProtocol.tokenHex(key))
        assertEquals(goldenIvHex, MiioProtocol.tokenHex(iv))
    }

    @Test
    fun encodeRequestMatchesGoldenVector() {
        val packet = MiioProtocol.encodeRequest(token, deviceId, stamp, requestJson)
        assertEquals(goldenPacketHex, MiioProtocol.tokenHex(packet))
        assertEquals(80, packet.size)

        val header = MiioProtocol.parseHeader(packet)
        assertNotNull(header)
        assertEquals(80, header!!.length)
        assertEquals(0L, header.unknown)
        assertEquals(deviceId, header.deviceId)
        assertEquals(stamp, header.stamp)
    }

    @Test
    fun decodeResponseParsesGoldenPacket() {
        val packet = hexBytes(goldenPacketHex)
        val result = MiioProtocol.decodeResponse(token, packet)
        assertTrue("expected Ok but was $result", result is MiioDecodeResult.Ok)
        result as MiioDecodeResult.Ok
        assertEquals(requestJson, result.payloadText)
        val map = result.json as Map<*, *>
        assertEquals(1L, map["id"])
        assertEquals("miIO.info", map["method"])
        val call = MiioProtocol.extractCall(result.json)
        assertNotNull(call)
        assertTrue(call!!.isSuccess)
        assertEquals(1L, call.id)
    }

    @Test
    fun decodeResponseTrimsTrailingZeros() {
        val json = """{"id":5,"result":["ok"],"error":null}"""
        val packet = MiioProtocol.encodeRequest(token, deviceId, stamp, json + "\u0000\u0000\u0000")
        val result = MiioProtocol.decodeResponse(token, packet) as MiioDecodeResult.Ok
        assertEquals(json, result.payloadText)
        val call = MiioProtocol.extractCall(result.json)!!
        assertEquals(5L, call.id)
        assertEquals(listOf("ok"), call.result)
        assertTrue(call.isSuccess)
    }

    @Test
    fun extractCallHandlesErrorObject() {
        val packet = MiioProtocol.encodeRequest(
            token, deviceId, stamp,
            """{"id":9,"result":null,"error":{"code":-5001,"message":"invalid_arg"}}""",
        )
        val result = MiioProtocol.decodeResponse(token, packet) as MiioDecodeResult.Ok
        val call = MiioProtocol.extractCall(result.json)!!
        assertFalse(call.isSuccess)
        assertEquals("invalid_arg", call.errorMessage())
        assertEquals(9L, call.id)
        assertNull(call.result)
    }

    @Test
    fun decodeResponseRejectsCorruptedPackets() {
        val valid = hexBytes(goldenPacketHex)
        // 校验和错误
        val badChecksum = valid.copyOf().also { it[20] = (it[20] + 1).toByte() }
        assertTrue(MiioProtocol.decodeResponse(token, badChecksum) is MiioDecodeResult.Invalid)
        // 密文字节错误
        val badPayload = valid.copyOf().also { it[40] = (it[40] + 1).toByte() }
        assertTrue(MiioProtocol.decodeResponse(token, badPayload) is MiioDecodeResult.Invalid)
        // 截断
        assertTrue(MiioProtocol.decodeResponse(token, valid.copyOf(40)) is MiioDecodeResult.Invalid)
        // 错误 magic
        val badMagic = valid.copyOf().also { it[0] = 0x22 }
        assertTrue(MiioProtocol.decodeResponse(token, badMagic) is MiioDecodeResult.Invalid)
        // 错误 token
        val otherToken = MiioProtocol.parseToken("ffeeddccbbaa99887766554433221100")!!
        assertTrue(MiioProtocol.decodeResponse(otherToken, valid) is MiioDecodeResult.Invalid)
        // 空包 / 短包
        assertTrue(MiioProtocol.decodeResponse(token, ByteArray(0)) is MiioDecodeResult.Invalid)
        assertTrue(MiioProtocol.decodeResponse(token, ByteArray(31)) is MiioDecodeResult.Invalid)
    }

    @Test
    fun parseHeaderRejectsOutOfRangeLength() {
        fun headerWithLength(length: Int): ByteArray {
            val buf = ByteArray(32)
            MiioProtocol.putU16(buf, 0, MiioProtocol.MAGIC)
            MiioProtocol.putU16(buf, 2, length)
            return buf
        }
        assertNull(MiioProtocol.parseHeader(headerWithLength(31)))
        assertNull(MiioProtocol.parseHeader(headerWithLength(MiioProtocol.MAX_PACKET_SIZE + 1)))
        assertNotNull(MiioProtocol.parseHeader(headerWithLength(32)))
    }

    @Test
    fun parseHelloRequiresValidDeviceId() {
        val hello = ByteArray(32)
        MiioProtocol.putU16(hello, 0, MiioProtocol.MAGIC)
        MiioProtocol.putU16(hello, 2, 32)
        MiioProtocol.putU32(hello, 8, 0x01020304L)
        MiioProtocol.putU32(hello, 12, 77L)
        val parsed = MiioProtocol.parseHello(hello)
        assertNotNull(parsed)
        assertEquals(0x01020304L, parsed!!.deviceId)
        assertEquals(77L, parsed.stamp)

        val zeroId = hello.copyOf().also { MiioProtocol.putU32(it, 8, 0L) }
        assertNull(MiioProtocol.parseHello(zeroId))
        val allOnes = hello.copyOf().also { MiioProtocol.putU32(it, 8, 0xffffffffL) }
        assertNull(MiioProtocol.parseHello(allOnes))
        val wrongLength = hello.copyOf().also { MiioProtocol.putU16(it, 2, 40) }
        assertNull(MiioProtocol.parseHello(wrongLength))
    }

    @Test
    fun randomBytesNeverThrow() {
        val random = Random(20261221)
        repeat(3000) {
            val size = random.nextInt(0, 320)
            val bytes = random.nextBytes(size)
            val result = MiioProtocol.decodeResponse(token, bytes)
            assertTrue(result is MiioDecodeResult.Ok || result is MiioDecodeResult.Invalid)
            MiioProtocol.parseHeader(bytes)
            MiioProtocol.parseHello(bytes)
            MiioProtocol.extractCall(MiniJson.parseOrNull(MiniJson.stringify(listOf(it, "x", null))))
        }
    }

    @Test
    fun mutatedValidPacketsNeverThrow() {
        val valid = hexBytes(goldenPacketHex)
        val random = Random(7)
        repeat(3000) {
            val mutated = valid.copyOf()
            repeat(random.nextInt(1, 5)) {
                val index = random.nextInt(mutated.size)
                mutated[index] = (mutated[index].toInt() xor random.nextInt(1, 256)).toByte()
            }
            val result = MiioProtocol.decodeResponse(token, mutated)
            assertTrue(result is MiioDecodeResult.Ok || result is MiioDecodeResult.Invalid)
        }
    }

    @Test
    fun extractedCallOnUnexpectedStructures() {
        assertNull(MiioProtocol.extractCall(null))
        assertNull(MiioProtocol.extractCall("text"))
        assertNull(MiioProtocol.extractCall(listOf(1, 2, 3)))
        val call = MiioProtocol.extractCall(mapOf("id" to Double.NaN, "result" to null, "error" to "not-a-map"))
        assertNotNull(call)
        assertTrue(call!!.isSuccess)
        assertEquals(0L, call.id)
    }
}

private fun MiniJson.parseOrNull(text: String): Any? = try {
    parse(text)
} catch (e: Exception) {
    null
}