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

    private val calls = mutableListOf<String>()

    private val recording = object : ListNotifier {
        override fun inserted(index: Int) { calls += "insert $index" }
        override fun changed(index: Int) { calls += "change $index" }
        override fun removed(index: Int, count: Int) { calls += "remove $index x$count" }
        override fun moved(from: Int, to: Int) { calls += "move $from>$to" }
    }

    @Test
    fun repeatedOrMissingRevisionChangesNothing() {
        val applier = ProjectionApplier<String, String>(recording, { it }, { it })
        assertEquals(false, applier.deliver(null, null, listOf(ListEdit.Insert(0, "a")), listOf("a")))
        assertEquals(true, applier.deliver(1, null, listOf(ListEdit.Insert(0, "a")), listOf("a")))
        calls.clear()
        assertEquals(false, applier.deliver(1, null, listOf(ListEdit.Insert(1, "b")), listOf("a", "b")))
        assertEquals(listOf("a"), applier.items)
        assertEquals(emptyList<String>(), calls)
    }

    @Test
    fun continuingEditsNotifyOncePerEditAndNeverReload() {
        val applier = ProjectionApplier<String, String>(recording, { it }, { it })
        applier.deliver(1, null, listOf(ListEdit.Insert(0, "a"), ListEdit.Insert(1, "b")), listOf("a", "b"))
        calls.clear()
        val edits = listOf(ListEdit.Rewrite(0, "a2", null), ListEdit.Move(0, 1), ListEdit.Remove(0, "b"))
        applier.deliver(2, 1, edits, listOf("a2"))
        assertEquals(listOf("change 0", "move 0>1", "remove 0 x1"), calls)
    }

    @Test
    fun skippedDeliveryReplacesChangedRowsThenAddsAndRemovesAtTheTail() {
        val applier = ProjectionApplier<String, String>(recording, { it }, { it })
        applier.deliver(1, null, listOf(ListEdit.Insert(0, "a"), ListEdit.Insert(1, "b"), ListEdit.Insert(2, "c")), listOf("a", "b", "c"))
        calls.clear()
        applier.deliver(3, 2, emptyList(), listOf("a", "x", "c", "d"))
        assertEquals(listOf("change 1", "insert 3"), calls)
        calls.clear()
        applier.deliver(5, 4, emptyList(), listOf("a"))
        assertEquals(listOf("a"), applier.items)
        assertEquals(listOf("remove 1 x3"), calls)
    }

    @Test
    fun filteredDeliveryThenAChangedOrderEndsEqualToTheFilteredRows() {
        val applier = ProjectionApplier<String, String>(recording, { it }, { it })
        val keep = { rows: List<String> -> rows.filterNot { it.startsWith("x") } }
        applier.deliver(1, null, emptyList(), keep(listOf("a", "x1", "b", "c")))
        assertEquals(listOf("a", "b", "c"), applier.items)
        calls.clear()
        applier.deliver(2, 1, emptyList(), keep(listOf("c", "x1", "x2", "a")))
        assertEquals(listOf("c", "a"), applier.items)
        assertEquals(listOf("change 0", "change 1", "remove 2 x1"), calls)
    }

    @Test
    fun editsOutsideTheShownRowsEndEqualToRows() {
        val applier = ProjectionApplier<String, String>(silent, { it }, { it })
        applier.deliver(1, null, listOf(ListEdit.Insert(0, "a"), ListEdit.Insert(1, "b")), listOf("a", "b"))
        applier.deliver(2, 1, listOf(ListEdit.Insert(5, "z")), listOf("a", "b", "c"))
        assertEquals(listOf("a", "b", "c"), applier.items)
        applier.deliver(3, 2, listOf(ListEdit.Move(0, 7)), listOf("c", "a", "b"))
        assertEquals(listOf("c", "a", "b"), applier.items)
    }
}
