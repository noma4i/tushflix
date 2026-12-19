package pub.tushflix.ui

import com.noma4i.dblayer.ListEdit
import org.junit.Assert.assertEquals
import org.junit.Test

class ProjectionApplierTest {

    private val silent = object : ListNotifier {
        override fun inserted(index: Int) = Unit
        override fun changed(index: Int) = Unit
        override fun removed(index: Int, count: Int) = Unit
        override fun moved(from: Int, to: Int) = Unit
    }

    @Test
    fun skippedRevisionEndsEqualToRows() {
        val applier = ProjectionApplier<String, String>(silent, { it }, { it })
        applier.deliver(1, null, listOf(ListEdit.Insert(0, "a"), ListEdit.Insert(1, "b")), listOf("a", "b"))
        applier.deliver(2, 1, listOf(ListEdit.Insert(2, "c"), ListEdit.Move(2, 0)), listOf("c", "a", "b"))
        assertEquals(listOf("c", "a", "b"), applier.items)
        // Revision 3 never reaches the screen; revision 4 edits continue from 3.
        applier.deliver(4, 3, listOf(ListEdit.Rewrite(1, "a2", null)), listOf("c", "a2", "b", "d"))
        assertEquals(listOf("c", "a2", "b", "d"), applier.items)
        applier.deliver(6, 5, listOf(ListEdit.Remove(3, "d")), listOf("c"))
        assertEquals(listOf("c"), applier.items)
    }
}
