package pub.tushflix.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class HomeRowsTest {

    @Test
    fun rowsFinishingInReverseOrderEndInRowTypesOrder() {
        val screen = mutableListOf<String>()
        ROW_TYPES.reversed().forEach { type ->
            screen.add(rowInsertIndex(screen, type), type)
        }
        assertEquals(ROW_TYPES, screen)
    }
}
