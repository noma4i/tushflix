package pub.tushflix.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class QualitySummaryTest {

    @Test
    fun nullOverrideGivesAutoWord() {
        assertEquals("\u0410\u0432\u0442\u043e", qualitySummary(null, "\u0410\u0432\u0442\u043e"))
    }

    @Test
    fun labelOverrideGivesLabel() {
        assertEquals("1080p", qualitySummary("1080p", "\u0410\u0432\u0442\u043e"))
    }

    @Test
    fun blankOverrideGivesAutoWord() {
        assertEquals("\u0410\u0432\u0442\u043e", qualitySummary("", "\u0410\u0432\u0442\u043e"))
    }
}
