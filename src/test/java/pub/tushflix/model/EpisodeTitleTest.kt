package pub.tushflix.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import pub.tushflix.api.ApiClient

class EpisodeTitleTest {

    private fun decoded(title: String?): String? {
        val value = title?.let { "\"$it\"" } ?: "null"
        return ApiClient.json.decodeFromString<Episode>("""{"id":1,"title":$value}""").title
    }

    @Test
    fun aFrameRateIsNotATitle() {
        listOf("24 fps", " 48 FPS ", "23.976 fps", "24fps", "25 \u043a/\u0441", "25 \u041a/\u0421").forEach {
            assertEquals(it, "", decoded(it))
        }
    }

    @Test
    fun otherTitlesStay() {
        listOf(
            "\u041f\u0438\u043b\u043e\u0442",
            "Fps",
            "24 \u0447\u0430\u0441\u0430",
            "60 fps edition",
            "",
        ).forEach { assertEquals(it, it, decoded(it)) }
        assertNull(decoded(null))
    }

    @Test
    fun aHistoryMediaTitleIsCleanedTheSameWay() {
        val media = ApiClient.json.decodeFromString<HistoryMedia>("""{"id":1,"title":"48 fps"}""")
        assertEquals("", media.title)
    }
}
