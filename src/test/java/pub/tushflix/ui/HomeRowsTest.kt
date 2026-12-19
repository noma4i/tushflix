package pub.tushflix.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class HomeRowsTest {

    @Test
    fun rowsFinishingInReverseOrderEndInRowTypesOrder() {
        val screen = mutableListOf<String>()
        ROW_TYPES.reversed().forEach { type ->
            screen.add(rowInsertIndex(screen, type), type)
        }
        assertEquals(ROW_TYPES, screen)
    }

    @Test
    fun splitTitleCutsAtFirstSeparator() {
        listOf(
            "A / B" to ("A" to "B"),
            "A" to ("A" to null),
            "A / B / C" to ("A" to "B / C"),
            null to ("" to null),
        ).forEach { (input, expected) -> assertEquals(input, expected, splitTitle(input)) }
    }
}
