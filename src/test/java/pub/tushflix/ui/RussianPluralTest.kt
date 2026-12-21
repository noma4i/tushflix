package pub.tushflix.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class RussianPluralTest {

    @Test
    fun forms() {
        val expected = mapOf(
            1 to "one", 2 to "few", 5 to "many", 11 to "many",
            13 to "many", 21 to "one", 22 to "few", 111 to "many",
        )
        assertEquals(expected, expected.mapValues { russianPlural(it.key, "one", "few", "many") })
    }
}
