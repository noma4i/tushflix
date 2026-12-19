package pub.tushflix.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class PlayerPillsTest {

    private val off = "\u0412\u044b\u043a\u043b"
    private val auto = "\u0410\u0432\u0442\u043e"
    private val audioWord = "\u041e\u0437\u0432\u0443\u0447\u043a\u0430"

    @Test
    fun audioLabelIsKept() {
        val values = pillValues("LostFilm, 5.1", null, null, off, auto)
        assertEquals("LostFilm, 5.1", values.audio)
    }

    @Test
    fun unknownAudioIsBlank() {
        assertEquals("", pillValues(null, null, null, off, auto).audio)
    }

    @Test
    fun noSubtitleGivesOffWord() {
        assertEquals(off, pillValues(null, null, null, off, auto).subtitles)
        assertEquals(off, pillValues(null, "", null, off, auto).subtitles)
    }

    @Test
    fun subtitleLabelIsKept() {
        val english = "\u0410\u043d\u0433\u043b\u0438\u0439\u0441\u043a\u0438\u0435"
        assertEquals(english, pillValues(null, english, null, off, auto).subtitles)
    }

    @Test
    fun noQualityOverrideGivesAutoWord() {
        assertEquals(auto, pillValues(null, null, null, off, auto).quality)
    }

    @Test
    fun qualityOverrideIsKept() {
        assertEquals("1080p", pillValues(null, null, "1080p", off, auto).quality)
    }

    @Test
    fun pillTextJoinsTitleAndValue() {
        assertEquals("$audioWord \u00B7 LostFilm", pillText(audioWord, "LostFilm"))
    }

    @Test
    fun pillTextWithoutValueIsTitle() {
        assertEquals(audioWord, pillText(audioWord, ""))
    }
}
