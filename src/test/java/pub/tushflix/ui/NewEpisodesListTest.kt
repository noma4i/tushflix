package pub.tushflix.ui

import java.util.TimeZone
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pub.tushflix.data.CatalogView
import pub.tushflix.data.HideAnimeStore
import pub.tushflix.data.NewEpisodesViewStore
import pub.tushflix.model.Item

class NewEpisodesListTest {

    private val json = Json { ignoreUnknownKeys = true }

    private fun item(text: String): Item = json.decodeFromString(Item.serializer(), text)

    @Test
    fun lastEpisodeOfLastSeason() {
        val detail = """{"id":1,"seasons":[
            {"number":1,"episodes":[{"number":1,"title":"a"},{"number":2,"title":"b"}]},
            {"number":2,"episodes":[{"number":1,"title":"c"},{"number":3,"title":"d"}]}]}"""
        val last = lastEpisode(item(detail))
        assertEquals(LastEpisode(2, 3, "d"), last)
        assertEquals("s02e03", episodeCode(last!!))
    }

    @Test
    fun noSeasonsOrNoEpisodesIsNone() {
        assertNull(lastEpisode(item("""{"id":1,"seasons":[]}""")))
        assertNull(lastEpisode(item("""{"id":1}""")))
        assertNull(lastEpisode(item("""{"id":1,"seasons":[{"number":1,"episodes":[]}]}""")))
    }

    @Test
    fun updateDateInZone() {
        val months = List(12) { "m${it + 1}" }
        // 2026-12-20 23:43:00 UTC
        assertEquals("20 m12, 23:43", updateDateText(1797810180, TimeZone.getTimeZone("UTC"), months))
        assertEquals("21 m12, 02:43", updateDateText(1797810180, TimeZone.getTimeZone("GMT+3"), months))
        assertEquals("", updateDateText(0, TimeZone.getTimeZone("UTC"), months))
        assertEquals("", updateDateText(null, TimeZone.getTimeZone("UTC"), months))
    }

    @Test
    fun viewDefaultsToGridAndPersists() {
        var stored: String? = null
        val store = NewEpisodesViewStore({ stored }, { stored = it })
        assertEquals(CatalogView.GRID, store.load())
        store.save(CatalogView.LIST)
        assertEquals(CatalogView.LIST, NewEpisodesViewStore({ stored }, { stored = it }).load())
        stored = "other"
        assertEquals(CatalogView.GRID, store.load())
    }

    @Test
    fun hideAnimeDefaultsToOffAndPersists() {
        var stored: Boolean? = null
        val store = HideAnimeStore({ stored ?: false }, { stored = it })
        assertFalse(store.load())
        store.save(true)
        assertTrue(HideAnimeStore({ stored ?: false }, { stored = it }).load())
        store.save(false)
        assertFalse(store.load())
    }

    @Test
    fun windowIsOneScreenAhead() {
        assertEquals(0..9, episodeWindow(0, 4, 50))
        assertEquals(10..19, episodeWindow(10, 14, 50))
        assertEquals(45..49, episodeWindow(45, 49, 50))
        assertEquals(IntRange.EMPTY, episodeWindow(-1, -1, 50))
    }

    @Test
    fun loaderRunsFourAtATimeAndSkipsRowsThatLeft() {
        val scope = CoroutineScope(Job() + Dispatchers.Unconfined)
        val started = mutableListOf<Int>()
        val gates = HashMap<Int, CompletableDeferred<Unit>>()
        val loader = EpisodeLoader(
            scope,
            watch = { _, _ -> awaitCancellation() },
            sync = { id ->
                started += id
                gates.getOrPut(id) { CompletableDeferred() }.await()
            },
            onChanged = {},
        )
        loader.show((1..8).toList())
        assertEquals(listOf(1, 2, 3, 4), started)

        // Rows 1 to 6 leave: 5 and 6 are never fetched, running fetches keep their slots.
        loader.show(listOf(7, 8))
        assertEquals(listOf(1, 2, 3, 4), started)
        gates.getValue(1).complete(Unit)
        gates.getValue(2).complete(Unit)
        assertEquals(listOf(1, 2, 3, 4, 7, 8), started)
        loader.show(emptyList())
    }
}
