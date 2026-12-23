package pub.tushflix.data

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.RandomAccessFile

/** Item rows in memory, in the place of the DBlayer store. */
internal class FakeItemTable : ItemTable {
    class Row(
        private val table: FakeItemTable,
        val id: Long,
        override var payload: String,
        override var fetchedAt: Long,
    ) : ItemRow {
        override val key = id.toString()
        var writes = 0
        var replaces = 0

        override suspend fun touch(fetchedAt: Long) {
            writes++
            this.fetchedAt = fetchedAt
        }

        override suspend fun replace(payload: String, fetchedAt: Long) {
            replaces++
            this.payload = payload
            touch(fetchedAt)
        }

        override suspend fun destroy() {
            table.rows.remove(id)
        }
    }

    val rows = LinkedHashMap<Long, Row>()

    fun put(id: Long, payload: String, fetchedAt: Long) {
        rows[id] = Row(this, id, payload, fetchedAt)
    }

    override suspend fun find(id: Long): ItemRow? = rows[id]

    override suspend fun fetchedFrom(min: Long, limit: Int): List<ItemRow> =
        rows.values.filter { it.fetchedAt >= min }.take(limit)

    override suspend fun newest(offset: Int, limit: Int): List<ItemRow> =
        rows.values.sortedByDescending { it.fetchedAt }.drop(offset).take(limit)

    override suspend fun create(id: Long, payload: String, fetchedAt: Long) = put(id, payload, fetchedAt)
}

class ItemStoreSizeTest {

    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun keptRowsFollowTheRowCapAndTheByteCap() {
        val mb = 1024L * 1024
        val cases = listOf(
            "520 small rows" to (List(520) { 1_000L } to 500),
            "100 rows of 1 MB" to (List(100) { mb } to 40),
            "1 row of 50 MB" to (listOf(50 * mb) to 1),
            "exactly 40 MB" to (List(4) { 10 * mb } to 4),
            "empty" to (emptyList<Long>() to 0),
        )

        cases.forEach { (name, case) -> assertEquals(name, case.second, keptItemCount(case.first)) }
    }

    @Test
    fun anUnchangedTextOnlyTouchesTheRow() = runBlocking {
        val table = FakeItemTable()
        val item = JsonObject(mapOf("id" to JsonPrimitive(1)))
        table.put(1, item.toString(), 0L)
        val catalog = LocalCatalog(Json, clock = { 200_000_000L }, items = table)

        catalog.syncItem(1, Ttl.ITEM) { item }.getOrThrow()

        val row = table.rows.getValue(1)
        assertEquals(listOf(200_000_000L, 1L, 0L), listOf(row.fetchedAt, row.writes.toLong(), row.replaces.toLong()))
    }

    @Test
    fun theStoreIsDeletedOnlyWhenItsFileIsAboveTheLimit() {
        val cases = listOf<Pair<Long?, Boolean>>(STORE_MAX_BYTES to true, STORE_MAX_BYTES + 1 to false, null to true)

        cases.forEachIndexed { index, (size, stays) ->
            val dir = folder.newFolder("store$index")
            if (size != null) RandomAccessFile(File(dir, "db.sqlite"), "rw").use { it.setLength(size) }
            val lines = ArrayList<String>()

            dropOversizedStore(dir) { lines.add(it) }

            assertEquals("size $size", stays, dir.exists())
            assertEquals("size $size", if (stays) 0 else 1, lines.size)
        }
    }
}
