package pub.tushflix.ui

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Test

class BackKeyTest {
    @Test
    fun mapsKeys() {
        val table = listOf(
            KeyEvent.KEYCODE_ESCAPE to KeyEvent.KEYCODE_BACK,
            KeyEvent.KEYCODE_BACK to KeyEvent.KEYCODE_BACK,
            KeyEvent.KEYCODE_DPAD_CENTER to KeyEvent.KEYCODE_DPAD_CENTER,
        )
        for ((input, expected) in table) {
            assertEquals("keyCode $input", expected, backKeyCode(input))
        }
    }
}
