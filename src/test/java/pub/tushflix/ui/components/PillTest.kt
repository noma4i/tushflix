package pub.tushflix.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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

    private fun source(path: String) = java.io.File("src/main/$path").readText()

    /** C4 focus rule: no scale, 2dp white stroke on the focused state, text never turns dark. Sources are read: no Android runtime on the JVM. */
    @Test
    fun focusIsAStrokeWithoutScaleOrWhiteFill() {
        assertFalse(source("java/pub/tushflix/ui/components/Pill.kt").contains("scaleOnFocus"))
        listOf("pill_bg_primary", "pill_bg_secondary", "icon_button_bg", "control_round_bg").forEach { name ->
            val focused = source("res/drawable/$name.xml").substringAfter("state_focused=\"true\"").substringBefore("</item>")
            assertTrue(name, focused.contains("<stroke") && focused.contains("android:width=\"2dp\""))
        }
        assertFalse(source("res/color/button_content.xml").contains("black"))
        assertFalse(source("res/color/button_bg_primary.xml").contains("tushflix_focused"))
        assertFalse(source("res/color/button_bg_secondary.xml").contains("tushflix_focused"))
    }
}
