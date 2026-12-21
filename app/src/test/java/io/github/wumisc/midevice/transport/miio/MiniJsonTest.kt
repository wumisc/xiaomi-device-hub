package io.github.wumisc.midevice.transport.miio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class MiniJsonTest {

    @Test
    fun parsesScalarsAndStructures() {
        assertEquals(42L, MiniJson.parse("42"))
        assertEquals(-7L, MiniJson.parse(" -7 "))
        assertEquals(1.5, MiniJson.parse("1.5"))
        assertEquals(1500.0, MiniJson.parse("1.5e3"))
        assertEquals(true, MiniJson.parse("true"))
        assertEquals(false, MiniJson.parse("false"))
        assertNull(MiniJson.parse("null"))
        assertEquals("hi", MiniJson.parse("\"hi\""))
        assertEquals(emptyMap<String, Any?>(), MiniJson.parse("{}"))
        assertEquals(emptyList<Any?>(), MiniJson.parse("[]"))
        assertEquals(
            mapOf("a" to listOf(1L, "x", null, mapOf("b" to true))),
            MiniJson.parse("""{"a":[1,"x",null,{"b":true}]}"""),
        )
    }

    @Test
    fun handlesEscapesAndUnicode() {
        assertEquals("a\"b\\c/d\ne\tf", MiniJson.parse("\"a\\\"b\\\\c\\/d\\ne\\tf\""))
        assertEquals("\u4e2d", MiniJson.parse("\"\\u4e2d\""))
        val text = "中文 \"引号\" \\ 换行\n制表\t"
        val wrapped = MiniJson.stringify(mapOf("k" to text))
        assertEquals(mapOf("k" to text), MiniJson.parse(wrapped))
    }

    @Test
    fun stringifyRoundTripsNestedData() {
        val value = linkedMapOf(
            "id" to 7L,
            "method" to "set_power",
            "params" to listOf("on"),
            "nested" to mapOf("flag" to true, "n" to 1.25, "nothing" to null),
        )
        val text = MiniJson.stringify(value)
        assertEquals(value, MiniJson.parse(text))
    }

    @Test
    fun rejectsMalformedInput() {
        val bad = listOf(
            "", " ", "{", "}", "[", "[1,2", "{\"a\":}", "{\"a\" 1}", "{a:1}",
            "tru", "nul", "01", "-", "1.", "1e", "\"unterminated", "\"bad\\x\"",
            "1 2", "{\"a\":1,}", "[1,]",
        )
        for (input in bad) {
            try {
                MiniJson.parse(input)
                fail("应拒绝非法 JSON: $input")
            } catch (e: MiniJsonException) {
                assertTrue(e.message != null)
            }
        }
    }

    @Test
    fun depthLimitPreventsStackOverflow() {
        val deepArray = "[".repeat(200) + "]".repeat(200)
        try {
            MiniJson.parse(deepArray)
            fail("超深嵌套应被拒绝")
        } catch (e: MiniJsonException) {
            assertTrue(e.message!!.contains("deep"))
        }
        val okArray = "[".repeat(20) + "1" + "]".repeat(20)
        val parsed = MiniJson.parse(okArray)
        assertTrue(parsed is List<*>)
    }

    @Test
    fun stringifyRejectsUnsupportedValues() {
        val cases: List<Any> = listOf(
            Double.NaN,
            Double.POSITIVE_INFINITY,
            Float.NaN,
            Any(),
            mapOf(1 to "non-string-key"),
        )
        for (value in cases) {
            try {
                MiniJson.stringify(value)
                fail("应拒绝不支持的值: $value")
            } catch (e: MiniJsonException) {
                assertTrue(e.message != null)
            }
        }
    }

    @Test
    fun stringifyArrayAndNull() {
        assertEquals("[1,\"a\",null,true]", MiniJson.stringify(arrayOf<Any?>(1, "a", null, true)))
        assertEquals("null", MiniJson.stringify(null))
        assertEquals("\"\\u0001\"", MiniJson.stringify("\u0001"))
    }
}