package pub.tushflix.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class PlotFitTest {

    private data class Case(val content: Int, val shownLines: Int, val expected: Int)

    @Test
    fun fitTable() {
        val cases = listOf(
            Case(content = 380, shownLines = 6, expected = 6),
            Case(content = 440, shownLines = 6, expected = 4),
            Case(content = 470, shownLines = 6, expected = 3),
            Case(content = 600, shownLines = 6, expected = 3),
            Case(content = 300, shownLines = 2, expected = 6),
        )
        for (c in cases) {
            assertEquals(
                "content ${c.content}, lines ${c.shownLines}",
                c.expected,
                plotLinesToFit(columnHeight = 400, contentHeight = c.content, plotLineHeight = 20, plotLines = c.shownLines),
            )
        }
    }
}
