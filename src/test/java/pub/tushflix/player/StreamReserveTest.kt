package pub.tushflix.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import pub.tushflix.model.StreamUrls

class StreamReserveTest {

    private var now = 1_000L
    private val memory = ReserveMemory { now }

    private fun start() = StreamStart({ now }, memory)

    private enum class Master { PENDING, LOADED, FAILED }

    private fun StreamStart.master(state: Master) = when (state) {
        Master.PENDING -> Unit
        Master.LOADED -> masterLoaded()
        Master.FAILED -> masterFailed()
    }

    @Test
    fun reserveIsAskedOnceWhenTheMasterIsMissing() {
        // master state, ms after prepare, asked
        val cases = listOf(
            Triple(Master.PENDING, 7_900L, false),
            Triple(Master.PENDING, 8_000L, true),
            Triple(Master.FAILED, 1_000L, true),
            Triple(Master.LOADED, 8_000L, false),
        )
        for ((master, afterMs, asked) in cases) {
            now = 1_000L
            val start = start()
            now += afterMs
            start.master(master)
            assertEquals("$master at $afterMs", asked, start.ask())
            assertFalse("second question, $master at $afterMs", start.ask())
        }
    }

    @Test
    fun playerMovesOnlyOnAPlaylistWhileTheMasterIsMissing() {
        // master state at the answer, the answer is a playlist, move
        val cases = listOf(
            Triple(Master.PENDING, true, true),
            Triple(Master.FAILED, true, true),
            Triple(Master.LOADED, true, false),
            Triple(Master.PENDING, false, false),
            Triple(Master.FAILED, false, false),
        )
        for ((master, playlist, moves) in cases) {
            val own = ReserveMemory { now }
            val start = StreamStart({ now }, own)
            now += 8_000L
            assertTrue(start.ask())
            start.master(master)
            assertEquals("$master, playlist=$playlist", moves, start.answered(playlist))
            assertEquals("memory, $master, playlist=$playlist", moves, own.active())
            assertFalse("not asked again", start.ask())
            assertFalse("one answer only", start.answered(true))
        }
    }

    @Test
    fun onlyAnotherHlsUrlIsAReserve() {
        // hls4, hls, chosen URL, reserve
        val cases = listOf(
            listOf("four", "one", "four", "one"),
            listOf("four", "", "four", null),
            listOf("four", null, "four", null),
            listOf("same", "same", "same", null),
            listOf("four", "one", "one", null),
            listOf("", "one", "one", null),
        )
        for ((hls4, hls, chosen, reserve) in cases) {
            assertEquals("$hls4/$hls/$chosen", reserve, reserveUrl(StreamUrls(hls4 = hls4, hls = hls), chosen!!))
        }
    }

    @Test
    fun onlyAStartOnTheReserveOfAnHls4FileCanGoBack() {
        // hls4, hls, chosen URL, main
        val cases = listOf(
            listOf("four", "one", "one", "four"),
            listOf("four", "one", "four", null),
            listOf("", "one", "one", null),
            listOf(null, "one", "one", null),
            listOf("same", "same", "same", null),
        )
        for ((hls4, hls, chosen, main) in cases) {
            assertEquals("$hls4/$hls/$chosen", main, mainUrl(StreamUrls(hls4 = hls4, hls = hls), chosen!!))
        }
    }

    @Test
    fun aRememberedReserveWithoutAPlaylistGoesBackOnceAndEndsTheMemory() {
        // master state, ms after prepare, move
        val cases = listOf(
            Triple(Master.LOADED, 7_900L, false),
            Triple(Master.PENDING, 7_900L, false),
            Triple(Master.PENDING, 8_000L, true),
            Triple(Master.FAILED, 1_000L, true),
        )
        for ((master, afterMs, moves) in cases) {
            now = 1_000L
            memory.remember()
            val start = start()
            now += afterMs
            start.master(master)
            assertEquals("$master at $afterMs", moves, start.giveUpReserve())
            assertEquals("memory, $master at $afterMs", !moves, memory.active())
            assertFalse("second move, $master at $afterMs", start.giveUpReserve())
        }
    }

    @Test
    fun nextFilmsStartWithTheReserveFor30Minutes() {
        val both = StreamUrls(hls4 = "four", hls = "one")
        val mainOnly = StreamUrls(hls4 = "four")
        assertEquals("hls4", defaultStreamType(both, memory))
        memory.remember()
        // ms after the move, file, type
        val cases = listOf(
            Triple(0L, both, "hls"),
            Triple(0L, mainOnly, "hls4"),
            Triple(30 * 60_000L - 1, both, "hls"),
            Triple(30 * 60_000L, both, "hls4"),
        )
        val movedAt = now
        for ((afterMs, urls, type) in cases) {
            now = movedAt + afterMs
            assertEquals("after $afterMs, hls=${urls.hls}", type, defaultStreamType(urls, memory))
        }
    }
}
