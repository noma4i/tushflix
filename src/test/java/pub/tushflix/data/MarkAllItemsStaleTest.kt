package pub.tushflix.data

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkAllItemsStaleTest {

    private class Row(override var payload: JsonElement, override var fetchedAt: Long) : ItemRow {
        var writes = 0

        override suspend fun touch(fetchedAt: Long) {
            writes++
            this.fetchedAt = fetchedAt
        }

        override suspend fun replace(payload: JsonElement, fetchedAt: Long) {
            this.payload = payload
            touch(fetchedAt)
        }
    }

    private class Table : ItemTable {
        val rows = HashMap<Long, Row>()

        override suspend fun find(id: Long): ItemRow? = rows[id]
        override suspend fun fetchedFrom(min: Long): List<ItemRow> = rows.values.filter { it.fetchedAt >= min }
        override suspend fun create(id: Long, payload: JsonElement, fetchedAt: Long) {
            rows[id] = Row(payload, fetchedAt)
        }
    }

    private val table = Table()
    private val now = 200_000_000L
    private val catalog = LocalCatalog(Json, clock = { now }, items = table)

    private fun payload(text: String) = JsonObject(mapOf("url" to JsonPrimitive(text)))

    @Test
    fun marksFreshRowsAndLeavesStaleOnesUntouched() = runBlocking {
        table.rows[1] = Row(payload("a"), 500L)
        table.rows[2] = Row(payload("b"), 0L)

        catalog.markAllItemsStale().getOrThrow()

        assertEquals(listOf(0L, 0L), listOf(table.rows.getValue(1).fetchedAt, table.rows.getValue(2).fetchedAt))
        assertEquals(listOf(1, 0), listOf(table.rows.getValue(1).writes, table.rows.getValue(2).writes))
    }

    @Test
    fun fetchStartedBeforeTheMarkStaysStaleAndALaterCallFetchesAgain() = runBlocking {
        withTimeout(10_000) {
            val answer = CompletableDeferred<JsonObject>()
            val old = async(start = CoroutineStart.UNDISPATCHED) {
                catalog.syncItem(1, Ttl.ITEM) { answer.also { started.complete(Unit) }.await() }
            }
            started.await()
            catalog.markAllItemsStale().getOrThrow()
            answer.complete(payload("old"))

            assertTrue(old.await().isFailure)
            assertEquals(0L, table.rows.getValue(1).fetchedAt)

            catalog.syncItem(1, Ttl.ITEM) { payload("new") }.getOrThrow()
            assertEquals(now, table.rows.getValue(1).fetchedAt)
            assertEquals(payload("new"), table.rows.getValue(1).payload)
        }
    }

    @Test
    fun lateOldFetchDoesNotOverwriteARowFetchedAfterTheMark() = runBlocking {
        withTimeout(10_000) {
            val answer = CompletableDeferred<JsonObject>()
            val old = async(start = CoroutineStart.UNDISPATCHED) {
                catalog.syncItem(1, Ttl.ITEM) { answer.also { started.complete(Unit) }.await() }
            }
            started.await()
            catalog.markAllItemsStale().getOrThrow()
            // Does not join the running fetch.
            catalog.syncItem(1, Ttl.ITEM) { payload("new") }.getOrThrow()
            answer.complete(payload("old"))
            old.await()

            assertEquals(now, table.rows.getValue(1).fetchedAt)
            assertEquals(payload("new"), table.rows.getValue(1).payload)
        }
    }

    private val started = CompletableDeferred<Unit>()

    @Test
    fun marksFetchedListsAndLeavesStaleOnesUntouched() = runBlocking {
        class Mark(override var fetchedAt: Long) : ListMark {
            var writes = 0

            override suspend fun touch(fetchedAt: Long) {
                writes++
                this.fetchedAt = fetchedAt
            }
        }
        val marks = listOf(Mark(500L), Mark(0L))
        val lists = object : ListMarkTable {
            override suspend fun fetchedFrom(min: Long): List<ListMark> = marks.filter { it.fetchedAt >= min }
        }

        LocalCatalog(Json, items = table, lists = lists).markAllListsStale().getOrThrow()

        assertEquals(listOf(0L, 0L), marks.map { it.fetchedAt })
        assertEquals(listOf(1, 0), marks.map { it.writes })
    }
}
