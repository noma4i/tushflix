package pub.tushflix.remote

import kotlinx.coroutines.runBlocking
import pub.tushflix.model.FileQuality
import pub.tushflix.model.Item
import pub.tushflix.model.MediaItem
import pub.tushflix.model.Posters
import pub.tushflix.model.Season
import pub.tushflix.model.StreamUrls
import pub.tushflix.model.Subtitle
import pub.tushflix.model.Trailer
import pub.tushflix.model.WatchMark
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val SECRET = "https://cdn.example/secret-token"

class RemoteRequestsTest {

    private val media = MediaItem(
        id = 11,
        number = 1,
        title = "First",
        duration = 3_000,
        files = listOf(FileQuality(urls = StreamUrls(SECRET, SECRET, SECRET, SECRET))),
        subtitles = listOf(Subtitle(url = SECRET)),
    )
    private val serial = Item(
        id = 1,
        type = "serial",
        title = "Local / Original",
        quality = "2160",
        kinopoiskRating = 8.25,
        posters = Posters(medium = "https://img.example/p.jpg"),
        trailer = Trailer(url = SECRET),
        seasons = listOf(
            Season(number = 1, episodes = listOf(media.copy(watched = 1))),
            Season(number = 2, episodes = listOf(media.copy(id = 22, number = 3))),
        ),
    )

    private fun answer(data: RemoteData, message: PhoneMessage): Answer =
        runBlocking { RemoteRequests(data).answer(message) }

    private fun message(type: String, src: String? = null, id: Int? = null, season: Int? = null) =
        PhoneMessage(s = "s", n = 1, m = type, src = src, id = id, season = season, q = "q")

    @Test
    fun `no answer carries a stream link or a field for it`() {
        val data = FakeData(serial)
        val all = listOf(
            message("list", src = "popular"),
            message("search"),
            message("bookmarks"),
            message("item", id = 1),
            message("season", id = 1, season = 1),
        ).joinToString { (answer(data, it) as Answer.Ok).data.toString() }

        assertFalse(all.contains("secret"))
        listOf("\"url\"", "\"files\"", "\"hls", "\"trailer\"", "token", "null", "\"\"").forEach {
            assertFalse(it, all.contains(it))
        }
    }

    @Test
    fun `item follows the shapes of the spec`() {
        val info = itemInfo(serial)

        assertEquals("Local", info.t)
        assertEquals("Original", info.o)
        assertEquals("8.3", info.kp)
        assertNull(info.imdb)
        val sent = (answer(FakeData(serial), message("item", id = 1)) as Answer.Ok).data.toString()
        assertFalse(sent.contains("\"q\""))
        assertEquals(listOf(2, 1), info.seasons?.map { it.n })
        assertEquals(Resume(season = 2, n = 3, v = 22), info.resume)
        assertNull(itemInfo(Item(id = 2, videos = listOf(media))).resume)
        val film = Item(id = 2, videos = listOf(media.copy(watching = WatchMark(time = 60))))
        assertEquals(Resume(v = 11), itemInfo(film).resume)
    }

    @Test
    fun `bad requests and play`() {
        val data = FakeData(serial)

        assertEquals(Answer.Err("bad_request"), answer(data, message("list", src = "bookmarks")))
        assertEquals(Answer.Err("bad_request"), answer(data, message("season", id = 1)))
        assertEquals(Answer.Err("not_found"), answer(data, message("season", id = 1, season = 9)))
        assertEquals(Answer.Ok(null), answer(data, message("play", id = 1)))
        assertEquals(listOf(1 to 0), data.played)
    }

    @Test
    fun `an answer stays under the frame budget`() {
        val long = media.copy(title = "t".repeat(200))
        val big = serial.copy(seasons = listOf(Season(number = 1, episodes = List(2_000) { long })))

        val data = (answer(FakeData(big), message("season", id = 1, season = 1)) as Answer.Ok).data.toString()

        assertTrue(data.encodeToByteArray().size <= MAX_ANSWER_BYTES)
    }

    @Test
    fun `pages of 24 cover server pages of another size`() = runBlocking {
        val pages = (0 until 3).map { p -> List(50) { Item(id = p * 50 + it + 1) } }
        val next: suspend (Int) -> Pair<List<Item>, Boolean> = { pages[it - 1] to (it < pages.size) }

        assertEquals((1..24).toList(), window(1, pages[0], next = next).items.map { it.id })
        assertEquals((49..72).toList(), window(3, pages[0], next = next).items.map { it.id })
        val last = window(7, pages[0], next = next)
        assertEquals((145..150).toList(), last.items.map { it.id })
        assertFalse(last.more)
    }

    @Test
    fun `a short page keeps more and loses no item`() = runBlocking {
        val pages = (0 until 2).map { p -> List(50) { Item(id = p * 50 + it + 1) } }
        val next: suspend (Int) -> Pair<List<Item>, Boolean> = { pages[it - 1] to (it < pages.size) }
        // Cards of each of the 3 phone pages, the whole second one.
        val hidden = setOf(1, 24, 72) + (25..48)
        val hides: (Item) -> Boolean = { it.id in hidden }

        val answers = (1..3).map { window(it, pages[0], hides, next) }

        assertEquals((1..72).toList() - hidden, answers.flatMap { page -> page.items.map { it.id } })
        assertEquals(listOf(22, 0, 23), answers.map { it.items.size })
        assertEquals(listOf(true, true, true), answers.map { it.more })
    }
}
