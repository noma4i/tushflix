package pub.tushflix.ui

import androidx.media3.common.Player
import org.junit.Assert.assertEquals
import org.junit.Test

private const val FILM_S = 3600

/** One second of a sequence: the reserve ahead and the state; the position follows the second. */
private data class Second(
    val reserve: Int,
    val state: Int = Player.STATE_READY,
    val play: Boolean = true,
    val loading: Boolean = true,
    val picture: Boolean = true,
    val notice: Boolean = false,
    val countdown: Boolean = false,
    val epoch: Int = 0,
    val position: Int = 100,
    val tracksChangedAt: Int? = null,
)

/** By default '#' = the sign is up after that second, '.' = it is not. */
private fun signs(
    seconds: List<Second>,
    mark: NetworkSlowMonitor.(up: Boolean) -> Char = { up -> if (up) '#' else '.' },
): String {
    val monitor = NetworkSlowMonitor()
    return seconds.mapIndexed { n, s ->
        val positionMs = (s.position + n) * 1000L
        val sample = NetworkSlowSample(
            elapsedMs = n * 1000L,
            playbackState = s.state,
            playWhenReady = s.play,
            isLoading = s.loading,
            positionMs = positionMs,
            bufferedMs = positionMs + s.reserve * 1000L,
            durationMs = FILM_S * 1000L,
            firstPictureShown = s.picture,
            waitingForNetwork = s.notice,
            countdownActive = s.countdown,
            epoch = s.epoch,
            tracksChangedAtMs = s.tracksChangedAt?.let { it * 1000L },
        )
        monitor.mark(monitor.update(sample))
    }.joinToString("")
}

private fun falling(from: Int, count: Int) = List(count) { Second(from - it) }

private fun waiting(count: Int) = List(count) { Second(0, state = Player.STATE_BUFFERING) }

private fun good(count: Int) = List(count) { Second(60) }

/** Five seconds, the last one puts the sign up: a stall of 3 s. */
private val up = good(1) + waiting(4)

class NetworkSlowMonitorTest {

    private class Case(val name: String, val seconds: List<Second>, val expected: String)

    @Test
    fun sequences() {
        val cases = listOf(
            Case("good network, reserve 60 s", good(10), ".........."),
            Case("start with a small growing reserve", (1..10).map { Second(it) }, ".........."),
            Case("reserve 25 s falling for 5 s", falling(25, 8), ".....###"),
            Case("falling above 30 s", falling(50, 10), ".........."),
            Case("falling through 30 s", falling(33, 8), ".....###"),
            Case("byte bound full, not loading", falling(25, 10).map { it.copy(loading = false) }, ".........."),
            Case("loading pauses break the fall", falling(25, 10).mapIndexed { n, s -> s.copy(loading = n % 4 != 3) }, ".........."),
            Case("waits for data 12 s after the first picture", waiting(14), "............##"),
            Case("a stall is up after 3 s", good(2) + waiting(5), ".....##"),
            Case("a stall of 2 s is never up", good(2) + waiting(2) + good(2), "......"),
            Case("a stall of 4 s is gone with the first READY", good(2) + waiting(4) + good(2), ".....#.."),
            Case("a seek wait of 7 s is never up", good(2) + (waiting(7) + good(2)).map { it.copy(epoch = 1) }, "..........."),
            Case("a wait after a seek is up after 12 s", good(2) + waiting(13).map { it.copy(epoch = 1) }, "..............#"),
            Case("a wait after a track change is up after 12 s", good(2) + waiting(13).map { it.copy(tracksChangedAt = 2) }, "..............#"),
            Case("a stall long after a track change is up after 3 s", List(3) { Second(60, tracksChangedAt = 0) } + waiting(4).map { it.copy(tracksChangedAt = 0) }, "......#"),
            Case("waits before the first picture", waiting(14).map { it.copy(picture = false) }, ".............."),
            Case("paused while waiting", waiting(14).map { it.copy(play = false) }, ".............."),
            Case("pause hides at once", up + Second(0, play = false), "....#."),
            Case("countdown hides at once", up + Second(0, countdown = true), "....#."),
            Case("end of the film is loaded", (0..6).map { Second(25 - it, position = FILM_S - 25) }, "......."),
            Case("recovery hides a stall at once", up + good(4), "....#...."),
            Case("recovery hides a falling reserve after 3 s", falling(25, 8) + good(4), ".....#####.."),
            Case("a seek starts anew", up + waiting(13).map { it.copy(epoch = 1) }, "....#............#"),
            Case("a new media starts the fall anew", falling(25, 6) + falling(19, 5).map { it.copy(epoch = 1) }, ".....#....."),
            Case("network notice", List(3) { Second(10, state = Player.STATE_IDLE, loading = false, notice = true) }, "###"),
            Case("network notice is gone with the first READY", List(2) { Second(10, state = Player.STATE_IDLE, loading = false, notice = true) } + good(2), "##.."),
        )
        val actual = cases.map { "${it.name}: ${signs(it.seconds)}" }
        assertEquals(cases.map { "${it.name}: ${it.expected}" }, actual)
    }

    /** N = NO_NETWORK, S = STALL, W = WAIT, R = RESERVE, '.' = no reason. */
    @Test
    fun reasons() {
        val cases = listOf(
            Case("network notice", List(3) { Second(10, state = Player.STATE_IDLE, loading = false, notice = true) }, "NNN"),
            Case("stall", good(2) + waiting(5), ".....SS"),
            Case("wait after a seek", good(2) + waiting(13).map { it.copy(epoch = 1) }, "..............W"),
            Case("falling low reserve", falling(25, 8), ".....RRR"),
            Case("the hold keeps the last reason", falling(25, 8) + good(4), ".....RRRRR.."),
        )
        val actual = cases.map { case -> "${case.name}: ${signs(case.seconds) { reason?.name?.first() ?: '.' }}" }
        assertEquals(cases.map { "${it.name}: ${it.expected}" }, actual)
    }
}
