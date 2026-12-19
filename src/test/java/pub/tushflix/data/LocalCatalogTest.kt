package pub.tushflix.data

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test

class LocalCatalogTest {

    private fun row(id: Long, text: String): ListRow = id to (JsonPrimitive(text) as JsonElement)

    private val a = row(1, "a")
    private val b = row(2, "b")
    private val c = row(3, "c")

    @Test
    fun planListWritesTurnsOldIntoNew() {
        listOf(
            "unchanged" to Triple(listOf(a, b), listOf(a, b), listOf<Op>(Op.Keep(0), Op.Keep(1))),
            "one payload changed" to Triple(listOf(a, b), listOf(a, row(2, "b2")), listOf(Op.Keep(0), Op.Update(1))),
            "longer" to Triple(listOf(a), listOf(a, b, c), listOf(Op.Keep(0), Op.Create(1), Op.Create(2))),
            "shorter" to Triple(listOf(a, b, c), listOf(a), listOf(Op.Keep(0), Op.Destroy(1), Op.Destroy(2))),
            "reordered" to Triple(listOf(a, b), listOf(b, a), listOf(Op.Update(0), Op.Update(1))),
            "from empty" to Triple(emptyList(), listOf(a), listOf(Op.Create(0))),
            "to empty" to Triple(listOf(a), emptyList(), listOf(Op.Destroy(0))),
        ).forEach { (name, case) ->
            assertEquals(name, case.third, planListWrites(case.first, case.second))
        }
    }

    @Test
    fun planListWritesClosesPositionGapLeftByLocalDestroy() {
        val d = row(4, "d")
        val e = row(5, "e")
        val f = row(6, "f")
        // Stored rows a, b, d, e at positions 0, 1, 3, 4 (the row at position 2 was destroyed).
        val old = listOf(a, b, d, e)
        val gap = listOf(0L, 1L, 3L, 4L)
        assertEquals(
            listOf(Op.Keep(0), Op.Keep(1), Op.Reposition(2), Op.Reposition(3), Op.Create(4)),
            planListWrites(old, listOf(a, b, d, e, f), gap),
        )
        assertEquals(
            listOf(Op.Keep(0), Op.Keep(1), Op.Update(2), Op.Reposition(3)),
            planListWrites(old, listOf(a, b, c, e), gap),
        )
    }

    @Test
    fun isStaleComparesAgeWithTtl() {
        listOf(
            Triple(null, 1_000L, true),
            Triple(1_000L, 1_500L, false),
            Triple(1_000L, 2_000L, false),
            Triple(1_000L, 2_001L, true),
            Triple(5_000L, 2_000L, true),
        ).forEach { (fetchedAt, now, expected) ->
            assertEquals("fetchedAt=$fetchedAt now=$now", expected, isStale(fetchedAt, now, 1_000L))
        }
    }
}
