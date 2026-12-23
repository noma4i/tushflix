package pub.tushflix.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

class StarRowTest {

    @Test
    fun stepMovesByOneStarAndStopsAtBothEnds() {
        val cases = listOf(
            Triple(0, -1, 0),
            Triple(0, +1, 1),
            Triple(8, +1, 9),
            Triple(9, +1, 9),
            Triple(1, -1, 0),
        )
        for ((value, delta, expected) in cases) {
            assertEquals("$value step $delta", expected, stepStars(value, delta))
        }
    }

    @Test
    fun starsAreFilledFromTheLeftUpToTheValue() {
        for (value in listOf(0, 1, 6, 9)) {
            val expected = List(value) { true } + List(9 - value) { false }
            assertEquals("value $value", expected, filledStars(value))
        }
    }
}
