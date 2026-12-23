package pub.tushflix.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class PlotFitTest {

    /** [heights] of the steps "a", "b", "c"; [measured] = the steps asked for, in order. */
    private data class Case(
        val name: String,
        val heights: List<Int>,
        val kept: String? = null,
        val step: String,
        val missing: Int = 0,
        val measured: List<String>,
    )

    @Test
    fun chooseTable() {
        val steps = listOf("a", "b", "c")
        val cases = listOf(
            Case("first step fits", listOf(400, 300, 200), step = "a", measured = listOf("a")),
            Case("middle step fits", listOf(500, 400, 300), step = "b", measured = listOf("a", "b")),
            Case("last step fits", listOf(500, 450, 390), step = "c", measured = steps),
            Case("nothing fits", listOf(600, 550, 470), step = "c", missing = 70, measured = steps),
            Case("kept step still fits", listOf(300, 300, 300), kept = "b", step = "b", measured = listOf("b")),
            Case("kept step is too high", listOf(500, 450, 390), kept = "b", step = "c", measured = listOf("b") + steps),
        )
        for (c in cases) {
            val measured = mutableListOf<String>()
            val choice = choosePlotStep(steps, pageHeight = 400, kept = c.kept) { step ->
                measured += step
                c.heights[steps.indexOf(step)]
            }
            assertEquals(c.name, PlotChoice(c.step, c.missing), choice)
            assertEquals(c.name, c.measured, measured)
        }
    }
}
