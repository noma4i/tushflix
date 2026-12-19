package pub.tushflix.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class PickNoticeTest {

    private val audio = "\u041e\u0437\u0432\u0443\u0447\u043a\u0430: %1\$s"
    private val subtitles = "\u0421\u0443\u0431\u0442\u0438\u0442\u0440\u044b: %1\$s"
    private val quality = "\u041a\u0430\u0447\u0435\u0441\u0442\u0432\u043e: %1\$s"
    private val off = "\u0412\u044b\u043a\u043b"

    @Test
    fun audioLabelIsInserted() {
        assertEquals(
            "\u041e\u0437\u0432\u0443\u0447\u043a\u0430: LostFilm, 5.1",
            pickNotice(audio, "LostFilm, 5.1", off),
        )
    }

    @Test
    fun blankSubtitleLabelGivesOffWord() {
        assertEquals("\u0421\u0443\u0431\u0442\u0438\u0442\u0440\u044b: \u0412\u044b\u043a\u043b", pickNotice(subtitles, "", off))
    }

    @Test
    fun offLabelIsKept() {
        assertEquals("\u0421\u0443\u0431\u0442\u0438\u0442\u0440\u044b: \u0412\u044b\u043a\u043b", pickNotice(subtitles, off, off))
    }

    @Test
    fun qualityAutoLabel() {
        assertEquals("\u041a\u0430\u0447\u0435\u0441\u0442\u0432\u043e: \u0410\u0432\u0442\u043e", pickNotice(quality, "\u0410\u0432\u0442\u043e", off))
    }
}
