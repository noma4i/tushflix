package pub.tushflix.ui.components

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

class TvListTest {

    private data class Cover(
        val name: String,
        val childTop: Int,
        val childBottom: Int,
        val padding: Int,
        val start: Int,
        val end: Int,
        val fromSuper: Int = 0,
    )

    @Test
    fun extraSpaceReachesTheFocusedChild() {
        listOf(
            Cover("child inside", childTop = 100, childBottom = 300, padding = 0, start = 0, end = 0),
            Cover("child below", childTop = 1100, childBottom = 1300, padding = 0, start = 0, end = 300),
            Cover("child above", childTop = -250, childBottom = -50, padding = 0, start = 250, end = 0),
            Cover("padding counted below", childTop = 900, childBottom = 990, padding = 40, start = 0, end = 30),
            Cover("padding counted above", childTop = 10, childBottom = 200, padding = 40, start = 30, end = 0),
            Cover("larger value of super stays", childTop = 1100, childBottom = 1300, padding = 0, start = 500, end = 500, fromSuper = 500),
        ).forEach { case ->
            val extra = intArrayOf(case.fromSuper, case.fromSuper)
            coverFocused(extra, case.childTop, case.childBottom, 1000, case.padding, case.padding)
            assertEquals(case.name, listOf(case.start, case.end), extra.toList())
        }
    }

    private data class Fit(val name: String, val childHeight: Int, val expected: FocusInsets)

    /** The bottom inset is the child margin only: the peek is the list padding, outside the viewport. */
    @Test
    fun insetsNeverPushTheChildOutOfTheViewport() {
        listOf(
            Fit("both fit", 500, FocusInsets(48, 12)),
            Fit("bottom cut", 944, FocusInsets(48, 8)),
            Fit("top cut", 970, FocusInsets(30, 0)),
            Fit("child as high as the viewport", 1000, FocusInsets(0, 0)),
            Fit("child higher than the viewport", 1200, FocusInsets(0, 0)),
        ).forEach { case ->
            assertEquals(case.name, case.expected, focusInsets(case.childHeight, 1000, 48, 12))
        }
    }

    private data class Place(val name: String, val top: Int, val bottom: Int, val outside: Boolean)

    @Test
    fun onlyAChildWithNoPixelInTheViewportIsOutside() {
        listOf(
            Place("far above", -600, -300, true),
            Place("ends at the start edge", -300, 0, true),
            Place("partly above", -100, 200, false),
            Place("inside", 100, 400, false),
            Place("partly below, in the bottom padding", 980, 1280, false),
            Place("starts at the end edge", 1000, 1300, true),
            Place("far below", 2400, 2700, true),
        ).forEach { case ->
            assertEquals(case.name, case.outside, isFullyOutside(case.top, case.bottom, 0, 1000))
        }
    }

    private data class Row(val position: Int, val count: Int, val columns: Int, val last: Boolean)

    @Test
    fun onlyTheLastRowHoldsTheFocusOnDown() {
        listOf(
            Row(0, 1, 1, true),
            Row(5, 11, 3, false),
            Row(8, 11, 3, false),
            Row(9, 11, 3, true),
            Row(10, 11, 3, true),
            Row(8, 9, 3, true),
            Row(0, 0, 3, false),
        ).forEach { case ->
            assertEquals(case.toString(), case.last, isInLastRow(case.position, case.count, case.columns))
        }
    }

    private data class Sectioned(
        val position: Int,
        val last: Boolean,
        val underHeader: Boolean,
        val overHeader: Boolean,
    )

    /** 4 films, a header at 4, 5 films in rows of 3: rows 0-2, 3, header, 5-7, 8-9. */
    @Test
    fun rowsAreCountedAroundAnInnerHeader() {
        val header = { position: Int -> position == 4 }
        listOf(
            Sectioned(0, last = false, underHeader = false, overHeader = false),
            Sectioned(3, last = false, underHeader = false, overHeader = true),
            Sectioned(4, last = false, underHeader = false, overHeader = false),
            Sectioned(5, last = false, underHeader = true, overHeader = false),
            Sectioned(7, last = false, underHeader = true, overHeader = false),
            Sectioned(8, last = true, underHeader = false, overHeader = false),
            Sectioned(9, last = true, underHeader = false, overHeader = false),
        ).forEach { case ->
            assertEquals(case.toString(), case.last, isInLastRow(case.position, 10, 3, header))
            assertEquals(case.toString(), case.underHeader, isUnderFullWidth(case.position, 3, header))
            assertEquals(case.toString(), case.overHeader, isOverFullWidth(case.position, 10, 3, header))
        }
    }

    private data class Move(val name: String, val from: Int, val down: Boolean, val to: Int?)

    /** 20 cards (rows of 6, the last of 2), a header at 20, 1 card, a header at 22, 19 cards. */
    @Test
    fun upAndDownReachTheNearestRowOfCards() {
        val header = { position: Int -> position == 20 || position == 22 }
        listOf(
            Move("short row to the director", from = 18, down = true, to = 21),
            Move("full row above a short one", from = 17, down = true, to = 19),
            Move("director to the actors", from = 21, down = true, to = 23),
            Move("actors to the director", from = 23, down = false, to = 21),
            Move("last column of the actors to the director", from = 28, down = false, to = 21),
            Move("director to the short row", from = 21, down = false, to = 18),
            Move("short row to the full one", from = 19, down = false, to = 13),
            Move("rows inside a section", from = 30, down = false, to = 24),
            Move("into the last row of 1", from = 40, down = true, to = 41),
            Move("up from the first row", from = 3, down = false, to = null),
            Move("down from the last row", from = 41, down = true, to = null),
        ).forEach { case ->
            assertEquals(case.name, case.to, cardInNextRow(case.from, case.down, 42, 6, header))
        }
    }

    @Test
    fun verticalListsAreBuiltOnlyByTheHelper() {
        val manager = Regex("""(?<!\w)(?:LinearLayoutManager|GridLayoutManager)\(([^)]*)\)""")
        val found = File("src/main/java/pub/tushflix/ui").walk()
            .filter { it.extension == "kt" && it.name != "TvList.kt" }
            .flatMap { file -> manager.findAll(file.readText()).map { file.name to it } }
            .filterNot { (_, match) -> "HORIZONTAL" in match.groupValues[1] }
            .map { (name, match) -> "$name: ${match.value}" }
            .toList()
        assertEquals(emptyList<String>(), found)
    }
}
