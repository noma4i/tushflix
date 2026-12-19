package pub.tushflix.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import pub.tushflix.api.ApiClient

class DeviceSettingsPostDecodeTest {
    private val text = javaClass.classLoader!!.getResource("device_settings_post.json")!!.readText()

    @Test
    fun postAnswerCarriesSettingsWithoutDeviceWrapper() {
        val response = ApiClient.json.decodeFromString<DeviceSettingsResponse>(text)
        val settings = response.settings
        assertNotNull("settings missing: the POST answer has no device wrapper", settings)
        assertEquals(1, settings?.supportSsl?.value)
        assertEquals(2, settings?.serverLocation?.value?.size)
    }
}
