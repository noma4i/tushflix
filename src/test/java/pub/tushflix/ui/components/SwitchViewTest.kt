package pub.tushflix.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SwitchViewTest {

    private val size = SwitchSize(width = 44f, height = 26f, knobOff = 14f, knobOn = 20f, insetOff = 6f, insetOn = 3f)

    @Test
    fun knobByProgress() {
        val cases = listOf(
            0f to SwitchKnob(13f, 13f, 7f),
            0.5f to SwitchKnob(22f, 13f, 8.5f),
            1f to SwitchKnob(31f, 13f, 10f),
        )
        cases.forEach { (progress, knob) ->
            assertEquals("progress $progress", knob, switchKnob(size, progress))
            assertTrue("left $progress", knob.centerX - knob.radius >= 0f)
            assertTrue("right $progress", knob.centerX + knob.radius <= size.width)
            assertTrue("top and bottom $progress", knob.radius <= size.height / 2)
        }
    }

    @Test
    fun animateOrNot() {
        val cases = listOf(
            "first bind" to (switchChange(null, false, "a", true, attached = true) to SwitchChange.SNAP),
            "other key" to (switchChange("a", false, "b", true, attached = true) to SwitchChange.SNAP),
            "detached change" to (switchChange("a", false, "a", true, attached = false) to SwitchChange.SNAP),
            "equal state" to (switchChange("a", true, "a", true, attached = true) to SwitchChange.KEEP),
            "turned on" to (switchChange("a", false, "a", true, attached = true) to SwitchChange.SLIDE),
            "turned off" to (switchChange("a", true, "a", false, attached = true) to SwitchChange.SLIDE),
        )
        cases.forEach { (name, case) -> assertEquals(name, case.second, case.first) }
    }
}
