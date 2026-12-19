package pub.tushflix.data

import com.noma4i.dblayer.models.modelsJSON
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test

class HistoryLastSeenTest {

    private val historyModel: JsonObject = Json.parseToJsonElement(modelsJSON).jsonObject["models"]!!.jsonArray
        .map { it.jsonObject }
        .first { it["key"]!!.jsonPrimitive.content == "HistoryEntry" }

    @Test
    fun lastSeenIsParsedFromApiNumber() {
        assertEquals(1_700_000_000L, parseLastSeen("1700000000"))
        assertEquals(1_700_000_000L, parseLastSeen(" 1700000000 "))
    }

    @Test
    fun lastSeenIsZeroWhenMissingOrNotANumber() {
        assertEquals(0L, parseLastSeen(null))
        assertEquals(0L, parseLastSeen(""))
        assertEquals(0L, parseLastSeen("yesterday"))
    }

    @Test
    fun historyRowStoresLastSeen() {
        val fields: JsonArray = historyModel["fields"]!!.jsonArray
        val lastSeen = fields.map { it.jsonObject }.first { it["name"]!!.jsonPrimitive.content == "lastSeen" }
        assertEquals("0", lastSeen["default"]!!.jsonPrimitive.content)
    }

    @Test
    fun recentScopeOrdersByLastSeenNewestFirstNotByWatchedTime() {
        val sort = historyModel["relations"]!!.jsonArray
            .map { it.jsonObject }
            .first { it["name"]!!.jsonPrimitive.content == "recent" }["sort"]!!.jsonObject["fields"]!!.jsonArray
        assertEquals(1, sort.size)
        assertEquals("lastSeen", sort[0].jsonObject["column"]!!.jsonPrimitive.content)
        assertEquals("desc", sort[0].jsonObject["direction"]!!.jsonPrimitive.content)
    }

    @Test
    fun historyAndWatchingListsStayFreshForFifteenMinutes() {
        assertEquals(15 * 60_000L, Ttl.HISTORY)
        assertEquals(15 * 60_000L, Ttl.WATCHING)
    }
}
