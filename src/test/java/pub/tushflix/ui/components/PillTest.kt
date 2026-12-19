package pub.tushflix.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

class PillTest {

    private fun model(
        iconRes: Int? = null,
        label: String = "Play",
        value: String? = null,
        style: PillStyle = PillStyle.SECONDARY,
        selected: Boolean = false,
    ) = PillModel("k", iconRes, label, value, style, selected)

    @Test
    fun viewStateByModel() {
        val cases = listOf(
            "label" to (model() to PillViewState("Play", true, false, false, false, PillStyle.SECONDARY)),
            "label and value" to (model(label = "Audio", value = "Dub") to PillViewState("Audio \u00b7 Dub", true, false, false, false, PillStyle.SECONDARY)),
            "blank value" to (model(value = " ") to PillViewState("Play", true, false, false, false, PillStyle.SECONDARY)),
            "primary with icon" to (model(iconRes = 3, style = PillStyle.PRIMARY) to PillViewState("Play", true, true, false, false, PillStyle.PRIMARY)),
            "selected underline" to (model(selected = true) to PillViewState("Play", true, false, false, true, PillStyle.SECONDARY)),
            "icon style hides text" to (model(iconRes = 3, style = PillStyle.ICON) to PillViewState("", false, true, true, false, PillStyle.ICON)),
            "icon style ignores selected" to (model(iconRes = 3, style = PillStyle.ICON, selected = true) to PillViewState("", false, true, true, false, PillStyle.ICON)),
        )
        cases.forEach { (name, case) -> assertEquals(name, case.second, case.first.toViewState()) }
    }
}
