package pub.tushflix.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class HomeRowsTest {

    @Test
    fun rowsFinishingInReverseOrderEndInRowKeysOrder() {
        val screen = mutableListOf<String>()
        ROW_KEYS.reversed().forEach { key ->
            screen.add(rowInsertIndex(screen, key), key)
        }
        assertEquals(ROW_KEYS, screen)
    }

    @Test
    fun shortcutRowsComeBeforeTypeRows() {
        assertEquals(
            listOf(
                "shortcut:popular:movie", "shortcut:fresh:movie", "shortcut:hot:serial",
                "home:movie", "home:serial", "home:3D", "home:concert",
                "home:documovie", "home:docuserial", "home:tvshow",
            ),
            ROW_KEYS,
        )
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
