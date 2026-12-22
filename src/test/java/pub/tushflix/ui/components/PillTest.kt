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
            "primary text only" to (model(style = PillStyle.PRIMARY) to PillViewState("Play", true, false, false, false, PillStyle.PRIMARY, lineColor = PillColor.TEXT)),
            "primary with icon" to (model(iconRes = 3, style = PillStyle.PRIMARY) to PillViewState("Play", true, true, false, false, PillStyle.PRIMARY, split = true, lineColor = PillColor.TEXT)),
            "split normal" to (model(iconRes = 3) to PillViewState("Play", true, true, false, false, PillStyle.SECONDARY, split = true)),
            "split off" to (
                model(iconRes = 3).copy(muted = true) to PillViewState(
                    "Play", true, true, false, false, PillStyle.SECONDARY,
                    split = true, iconColor = PillColor.MUTED, textColor = PillColor.MUTED,
                )
                ),
            "split on" to (
                model(iconRes = 3, selected = true) to PillViewState(
                    "Play", true, true, false, false, PillStyle.SECONDARY,
                    split = true, iconColor = PillColor.ACCENT, lineColor = PillColor.ACCENT, lineDimmed = false,
                )
                ),
            "selected underline" to (model(selected = true) to PillViewState("Play", true, false, false, true, PillStyle.SECONDARY)),
            "icon style hides text" to (model(iconRes = 3, style = PillStyle.ICON) to PillViewState("", false, true, true, false, PillStyle.ICON)),
            "icon style ignores selected" to (model(iconRes = 3, style = PillStyle.ICON, selected = true) to PillViewState("", false, true, true, false, PillStyle.ICON)),
        )
        cases.forEach { (name, case) -> assertEquals(name, case.second, case.first.toViewState()) }
    }

    /** Item screen and tab pills leave the switch off; a wrapped pill ignores it. */
    @Test
    fun autoSizeOnlyForASplitPillWithTheSwitch() {
        val cases = listOf(
            Triple("item screen", model(iconRes = 3), false),
            Triple("tab", model(selected = true), false),
            Triple("track button", model(iconRes = 3).copy(fitText = true), true),
            Triple("no icon", model().copy(fitText = true), false),
            Triple("icon only", model(iconRes = 3, style = PillStyle.ICON).copy(fitText = true), false),
        )
        cases.forEach { (name, pill, expected) -> assertEquals(name, expected, pill.toViewState().fitText) }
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
