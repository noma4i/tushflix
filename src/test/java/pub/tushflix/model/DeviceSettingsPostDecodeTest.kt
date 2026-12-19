package pub.tushflix.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import pub.tushflix.api.ApiClient
import pub.tushflix.api.DeviceResponse

class DeviceSettingsPostDecodeTest {
    private val text = javaClass.classLoader!!.getResource("device_settings_post.json")!!.readText()

    /** The way the app decoded the POST answer before the fix. */
    @Test
    fun postAnswerDecodesAsDeviceResponseWithSettings() {
        val response = ApiClient.json.decodeFromString<DeviceResponse>(text)
        assertNotNull("settings missing: the POST answer has no device wrapper", response.device?.settings)
    }
}
