package pub.tushflix.ui

import org.junit.Assert.assertEquals
import org.junit.Test
import pub.tushflix.ui.components.Trailing

class ScreenRowModelsTest {

    @Test
    fun trackRows() {
        val cases = listOf(
            "picked" to (trackRowModel("English", true, null) to Trailing.CHECK),
            "not picked" to (trackRowModel("French", false, null) to Trailing.NONE),
            "entry row" to (trackRowModel("Quality", false, "Auto") to Trailing.CHEVRON),
            "entry row ignores picked" to (trackRowModel("Quality", true, "Auto") to Trailing.CHEVRON),
        )
        for ((name, case) in cases) assertEquals(name, case.second, case.first.trailing)
        assertEquals("Auto", trackRowModel("Quality", false, "Auto").value)
    }

    @Test
    fun settingsRows() {
        val on = toggleModel(0, "SSL", true)
        assertEquals(Trailing.TOGGLE, on.trailing)
        assertEquals(true, on.toggleOn)
        assertEquals(false, toggleModel(1, "HEVC", false).toggleOn)
        val list = listModel(5, "Server", "NL")
        assertEquals(Trailing.CHEVRON, list.trailing)
        assertEquals("NL", list.value)
    }

    @Test
    fun filterRows() {
        val models = filterModels(listOf("Type" to "Movies", "Show" to ""))
        assertEquals(listOf(Trailing.CHEVRON, Trailing.NONE), models.map { it.trailing })
        assertEquals(listOf<Any>(0, 1), models.map { it.key })
        assertEquals("Movies", models[0].value)
    }
}
