package pub.tushflix.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

class ChoiceDialogTest {

    @Test
    fun checkedRowsGetCheck() {
        val cases = listOf(
            "none checked" to (listOf(false, false) to listOf(Trailing.NONE, Trailing.NONE)),
            "one checked" to (listOf(false, true) to listOf(Trailing.NONE, Trailing.CHECK)),
            "all checked" to (listOf(true, true) to listOf(Trailing.CHECK, Trailing.CHECK)),
            "state shorter than labels" to (listOf(true) to listOf(Trailing.CHECK, Trailing.NONE)),
        )
        for ((name, case) in cases) {
            val (checked, expected) = case
            assertEquals(name, expected, choiceModels(listOf("a", "b"), checked).map { it.trailing })
        }
    }

    @Test
    fun toggleRowsShowASwitchForBothStates() {
        val models = choiceModels(listOf("a", "b"), listOf(false, true), Trailing.TOGGLE)
        assertEquals(listOf(Trailing.TOGGLE, Trailing.TOGGLE), models.map { it.trailing })
        assertEquals(listOf(false, true), models.map { it.toggleOn })
    }

    @Test
    fun choiceRowsComeFirstAndTogglesKeepTheirPositions() {
        val choices = listOf(ChoiceRow("c", "1"), ChoiceRow("d", "2"))
        val models = dialogModels(choices, listOf("a", "b"), listOf(false, true), Trailing.TOGGLE)
        assertEquals(listOf<Any>(-1, -2, 0, 1), models.map { it.key })
        assertEquals(listOf("c", "d", "a", "b"), models.map { it.title })
        assertEquals(listOf("1", "2", null, null), models.map { it.value })
        assertEquals(
            listOf(Trailing.CHEVRON, Trailing.CHEVRON, Trailing.TOGGLE, Trailing.TOGGLE),
            models.map { it.trailing },
        )
        assertEquals(listOf(false, false, false, true), models.map { it.toggleOn })
    }

    @Test
    fun keysAreRowPositions() {
        val models = choiceModels(listOf("a", "b", "c"), listOf(false, false, false))
        assertEquals(listOf<Any>(0, 1, 2), models.map { it.key })
        assertEquals(listOf("a", "b", "c"), models.map { it.title })
    }
}
