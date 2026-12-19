package pub.tushflix.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class SubtitleLabelTest {

    private val names = parseSubtitleLangNames(
        arrayOf(
            "vie,vi=\u0412\u044c\u0435\u0442\u043d\u0430\u043c\u0441\u043a\u0438\u0435",
            "ukr,uk=\u0423\u043a\u0440\u0430\u0438\u043d\u0441\u043a\u0438\u0435",
            "chi,zho,zh=\u041a\u0438\u0442\u0430\u0439\u0441\u043a\u0438\u0435",
        ),
    )
    private val forcedWord = "\u0444\u043e\u0440\u0441\u0438\u0440\u043e\u0432\u0430\u043d\u043d\u044b\u0435"
    private val vietnamese = "\u0412\u044c\u0435\u0442\u043d\u0430\u043c\u0441\u043a\u0438\u0435"
    private val ukrainian = "\u0423\u043a\u0440\u0430\u0438\u043d\u0441\u043a\u0438\u0435"
    private val chinese = "\u041a\u0438\u0442\u0430\u0439\u0441\u043a\u0438\u0435"

    @Test
    fun languageFromRawLabelToken() {
        assertEquals(vietnamese, subtitleLabel("vie", "VIE #01", false, names, forcedWord))
        assertEquals(vietnamese, subtitleLabel(null, "VIE #01", false, names, forcedWord))
    }

    @Test
    fun forcedFromRawLabel() {
        assertEquals("$ukrainian ($forcedWord)", subtitleLabel(null, "UKR #02 Forced", false, names, forcedWord))
    }

    @Test
    fun forcedFromFlag() {
        assertEquals("$ukrainian ($forcedWord)", subtitleLabel("ukr", null, true, names, forcedWord))
    }

    @Test
    fun alternateIsoCode() {
        assertEquals(chinese, subtitleLabel("zho", null, false, names, forcedWord))
        assertEquals(chinese, subtitleLabel(null, "CHI #56", false, names, forcedWord))
    }

    @Test
    fun unknownCodeIsUpperCase() {
        assertEquals("XXX", subtitleLabel("xxx", "XXX #9", false, names, forcedWord))
    }

    @Test
    fun noCodeKeepsRawLabel() {
        assertEquals("Commentary", subtitleLabel(null, "Commentary", false, names, forcedWord))
    }

    @Test
    fun duplicatesAreNumbered() {
        val a = "\u0410\u043d\u0433\u043b\u0438\u0439\u0441\u043a\u0438\u0435"
        val c = "\u0427\u0435\u0448\u0441\u043a\u0438\u0435"
        assertEquals(listOf(a, "$a 2", c), numberDuplicates(listOf(a, a, c)))
        assertEquals(listOf(a, "$a 2", "$a 3"), numberDuplicates(listOf(a, a, a)))
    }
}
