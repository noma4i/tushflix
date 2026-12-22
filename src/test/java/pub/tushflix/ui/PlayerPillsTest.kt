package pub.tushflix.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class PlayerPillsTest {

    private val off = "\u0412\u044b\u043a\u043b"
    private val auto = "\u0410\u0432\u0442\u043e"

    @Test
    fun subtitlesStandAboveTheTimeBar() {
        // Full height picture 1080 px, bar row at 800, gap 16: the bottom goes from 1080 to 784.
        assertEquals(-296, subtitleShift(0, 1080, 800, 16))
        // Letterboxed picture from 140 to 940.
        assertEquals(-156, subtitleShift(140, 800, 800, 16))
        // The picture ends above the bar row.
        assertEquals(0, subtitleShift(300, 400, 800, 16))
        assertEquals(0, subtitleShift(0, 0, 800, 16))
    }

    @Test
    fun setShiftDoesNotAddUp() {
        val restingTop = 140
        val shift = subtitleShift(restingTop, 800, 800, 16)
        // The window location of a moved view holds the shift; the caller takes it out.
        val locationTop = restingTop + shift
        assertEquals(shift, subtitleShift(locationTop - shift, 800, 800, 16))
    }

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
}
