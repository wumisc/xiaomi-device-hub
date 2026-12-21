package io.github.wumisc.midevice.miot

import io.github.wumisc.midevice.model.Device
import io.github.wumisc.midevice.model.DeviceCommand
import io.github.wumisc.midevice.model.DeviceKind
import io.github.wumisc.midevice.transport.miio.MiniJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class MiotPayloadsTest {

    private val light = Device(id = "l", name = "灯", room = "客厅", kind = DeviceKind.LIGHT, volume = 40, brightness = 60)
    private val tv = Device(id = "t", name = "电视", room = "客厅", kind = DeviceKind.TV)

    @Test
    fun buildsGetPropertiesRequest() {
        val json = MiotPayloads.getProperties("123456", listOf(MiotProperty(2, 1), MiotProperty(2, 2)))
        val parsed = MiniJson.parse(json) as Map<*, *>
        assertEquals("get_properties", parsed["method"])
        val params = parsed["params"] as List<*>
        assertEquals(2, params.size)
        assertEquals(mapOf("did" to "123456", "siid" to 2L, "piid" to 1L), params[0])
        assertEquals(mapOf("did" to "123456", "siid" to 2L, "piid" to 2L), params[1])
    }

    @Test
    fun buildsSetPropertyRequest() {
        val parsed = MiniJson.parse(MiotPayloads.setProperty("42", MiotProperty(3, 5), "on")) as Map<*, *>
        assertEquals("set_properties", parsed["method"])
        val param = (parsed["params"] as List<*>)[0] as Map<*, *>
        assertEquals("42", param["did"])
        assertEquals(3L, param["siid"])
        assertEquals(5L, param["piid"])
        assertEquals("on", param["value"])
    }

    @Test
    fun encodesSupportedCommands() {
        val powerOff = MiniJson.parse(MiotPayloads.encodeCommand(tv, "7", DeviceCommand.SetPower(false))!!) as Map<*, *>
        assertEquals("set_properties", powerOff["method"])
        assertEquals(false, ((powerOff["params"] as List<*>)[0] as Map<*, *>)["value"])

        val brightness = MiniJson.parse(MiotPayloads.encodeCommand(light, "7", DeviceCommand.SetBrightness(150))!!) as Map<*, *>
        val brightnessParam = (brightness["params"] as List<*>)[0] as Map<*, *>
        assertEquals(2L, brightnessParam["siid"])
        assertEquals(100L, brightnessParam["value"])

        val volumeUp = MiniJson.parse(MiotPayloads.encodeCommand(light, "7", DeviceCommand.VolumeUp)!!) as Map<*, *>
        assertEquals(45L, ((volumeUp["params"] as List<*>)[0] as Map<*, *>)["value"])

        val refresh = MiniJson.parse(MiotPayloads.encodeCommand(tv, "7", DeviceCommand.Refresh)!!) as Map<*, *>
        assertEquals("get_properties", refresh["method"])
    }

    @Test
    fun returnsNullForUnsupportedCloudCommands() {
        assertNull(MiotPayloads.encodeCommand(tv, "7", DeviceCommand.TogglePlay))
        assertNull(MiotPayloads.encodeCommand(tv, "7", DeviceCommand.ToggleMute))
        assertNull(MiotPayloads.encodeCommand(tv, "7", DeviceCommand.ChannelUp))
    }

    @Test
    fun specPropertyTableIsNonEmptyForAllKinds() {
        for (kind in DeviceKind.entries) {
            assertNotNull(MiotSpecs.power(kind))
            assertNotNull(MiotSpecs.volume(kind))
            assertNotNull(MiotSpecs.brightness(kind))
        }
    }
}