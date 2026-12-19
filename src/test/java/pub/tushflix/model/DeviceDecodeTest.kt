package pub.tushflix.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import pub.tushflix.api.ApiClient
import pub.tushflix.api.DeviceResponse
import org.junit.Test

class DeviceDecodeTest {
    private fun decode(): Device {
        val text = javaClass.classLoader!!.getResource("device_info.json")!!.readText()
        val response = ApiClient.json.decodeFromString<DeviceResponse>(text)
        return requireNotNull(response.device)
    }

    @Test
    fun decodesDeviceInfo() {
        val device = decode()
        assertEquals(50116585, device.id)
        val settings = requireNotNull(device.settings)
        val toggles = listOf(
            settings.supportSsl,
            settings.supportHevc,
            settings.supportHdr,
            settings.support4k,
            settings.mixedPlaylist,
        )
        assertEquals(5, toggles.size)
        toggles.forEach { assertNotNull(it?.value) }
        assertEquals(2, settings.serverLocation?.value?.size)
        val streaming = requireNotNull(settings.streamingType)
        assertEquals(4, streaming.value?.size)
        val selected = streaming.value.orEmpty()
            .map { ApiClient.json.decodeFromJsonElement(ServerOption.serializer(), it) }
            .single { it.selected == 1 }
        assertEquals(4, selected.id)
    }
}
