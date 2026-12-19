package pub.tushflix.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

class ListRowTest {

    private fun model(
        iconRes: Int? = null,
        subtitle: String? = null,
        value: String? = null,
        trailing: Trailing = Trailing.NONE,
        toggleOn: Boolean = false,
        selected: Boolean = false,
    ) = ListRowModel("k", iconRes, "Title", subtitle, value, trailing, toggleOn, selected)

    private fun state(
        subtitle: String = "",
        value: String = "",
        iconVisible: Boolean = false,
        trailing: Trailing = Trailing.NONE,
        toggleOn: Boolean = false,
        selectedBar: Boolean = false,
    ) = ListRowViewState("Title", subtitle, subtitle.isNotBlank(), value, value.isNotBlank(), iconVisible, trailing, toggleOn, selectedBar)

    @Test
    fun viewStateByModel() {
        val cases = listOf(
            "title only" to (model() to state()),
            "icon" to (model(iconRes = 5) to state(iconVisible = true)),
            "subtitle" to (model(subtitle = "112 items") to state(subtitle = "112 items")),
            "blank subtitle" to (model(subtitle = " ") to state(subtitle = " ")),
            "value" to (model(value = "1080p") to state(value = "1080p")),
            "check" to (model(trailing = Trailing.CHECK) to state(trailing = Trailing.CHECK)),
            "chevron" to (model(trailing = Trailing.CHEVRON) to state(trailing = Trailing.CHEVRON)),
            "toggle on" to (model(trailing = Trailing.TOGGLE, toggleOn = true) to state(trailing = Trailing.TOGGLE, toggleOn = true)),
            "toggle off" to (model(trailing = Trailing.TOGGLE) to state(trailing = Trailing.TOGGLE)),
            "toggle flag ignored without toggle" to (model(trailing = Trailing.CHECK, toggleOn = true) to state(trailing = Trailing.CHECK)),
            "selected" to (model(selected = true) to state(selectedBar = true)),
        )
        cases.forEach { (name, case) -> assertEquals(name, case.second, case.first.toViewState()) }
    }
}
