package pub.tushflix.media

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import pub.tushflix.data.Ttl
import pub.tushflix.model.Episode
import pub.tushflix.model.FileQuality
import pub.tushflix.model.StreamUrls
import pub.tushflix.model.WatchMark
import java.io.IOException

class PlaylistWarmerTest {

    private var now = 1_000_000_000L
    private val delays = mutableListOf<Long>()
    private val fetched = mutableListOf<String>()
    private val cancelled = mutableListOf<String>()
    private val logs = mutableListOf<String>()
    private var gate: CompletableDeferred<Unit>? = null
    private var answer: suspend (String) -> Unit = {}

    private val warmer = PlaylistWarmer(
        scope = CoroutineScope(Job() + Dispatchers.Unconfined),
        clock = { now },
        log = { logs += it },
        sleep = { delays += it; gate?.await() },
        fetch = { target ->
            fetched += target.url
            answer(target.url)
        },
    )

    private val a = WarmTarget("1/10@0", "u-a", 0L)
    private val b = WarmTarget("1/11@0", "u-b", 0L)

    private fun master(audio: String, group: String = ",AUDIO=\"aud\"") = """
        #EXTM3U
        $audio
        #EXT-X-STREAM-INF:BANDWIDTH=1,CODECS="avc1,mp4a"$group
        ./https://cdn/v1.m3u8
        #EXT-X-STREAM-INF:BANDWIDTH=2$group
        ./https://cdn/v2.m3u8
    """.trimIndent()

    private fun audio(name: String, default: String) =
        "#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID=\"aud\",NAME=\"$name, 5.1\",DEFAULT=$default,URI=\"./https://cdn/$name.m3u8\""

    @Test
    fun picksFirstVariantAndDefaultAudio() {
        val text = master(audio("one", "NO") + "\n" + audio("two", "YES"))
        assertEquals(listOf("./https://cdn/v1.m3u8", "./https://cdn/two.m3u8"), masterPicks(text))
    }

    @Test
    fun withoutDefaultTakesTheFirstAudioOfTheGroup() {
        val other = "#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID=\"other\",DEFAULT=YES,URI=\"x.m3u8\""
        val text = master(other + "\n" + audio("one", "NO") + "\n" + audio("two", "NO"))
        assertEquals(listOf("./https://cdn/v1.m3u8", "./https://cdn/one.m3u8"), masterPicks(text))
    }

    @Test
    fun withoutAudioGroupTakesTheVariantOnly() {
        assertEquals(listOf("./https://cdn/v1.m3u8"), masterPicks(master(audio("one", "YES"), group = "")))
    }

    @Test
    fun oneVariantAndNoVariant() {
        assertEquals(listOf("v.m3u8"), masterPicks("#EXTM3U\r\n#EXT-X-STREAM-INF:BANDWIDTH=1\r\nv.m3u8\r\n"))
        assertEquals(emptyList<String>(), masterPicks("#EXTM3U\n#EXTINF:10,\ns0.ts\n"))
    }

    @Test
    fun fetchStartsAfterTheDelay() {
        gate = CompletableDeferred()
        warmer.warm(a, TILE_WARM_DELAY_MS)
        assertEquals(listOf(700L), delays)
        assertEquals(emptyList<String>(), fetched)
        gate!!.complete(Unit)
        assertEquals(listOf("u-a"), fetched)
    }

    @Test
    fun newTargetCancelsTheWaitingOne() {
        gate = CompletableDeferred()
        warmer.warm(a, PAGE_WARM_DELAY_MS)
        warmer.warm(b, TILE_WARM_DELAY_MS)
        gate!!.complete(Unit)
        assertEquals(listOf("u-b"), fetched)
    }

    @Test
    fun newTargetCancelsTheRunningOne() {
        answer = { url ->
            try {
                awaitCancellation()
            } finally {
                cancelled += url
            }
        }
        warmer.warm(a, 0L)
        warmer.warm(a.copy(url = "u-a2"), 0L)
        assertEquals(emptyList<String>(), cancelled)
        warmer.warm(b, 0L)
        assertEquals(listOf("u-a"), cancelled)
        assertEquals(listOf("u-a", "u-b"), fetched)
    }

    @Test
    fun droppedTargetNeverStarts() {
        gate = CompletableDeferred()
        warmer.warm(a, TILE_WARM_DELAY_MS)
        warmer.dropPending()
        gate!!.complete(Unit)
        assertEquals(emptyList<String>(), fetched)
    }

    @Test
    fun sameMediaIsSkippedForTenMinutes() {
        warmer.warm(a, 0L)
        now += 10 * 60_000L
        warmer.warm(a, 0L)
        assertEquals(listOf("u-a"), fetched)
        now += 1
        warmer.warm(a, 0L)
        assertEquals(listOf("u-a", "u-a"), fetched)
    }

    @Test
    fun failedTargetIsAllowedAgain() {
        answer = { throw IOException("http://secret-token") }
        warmer.warm(a, 0L)
        warmer.warm(a, 0L)
        assertEquals(listOf("u-a", "u-a"), fetched)
        assertEquals("warm-up failed: IOException", logs.first())
    }

    @Test
    fun staleRowOrNoUrlGivesNothing() {
        val media = Episode(id = 10, files = listOf(FileQuality(height = 1080, urls = StreamUrls(hls4 = "u"))))
        assertEquals(WarmTarget("1/10@0", "u", 0L), warmTarget(1, media, now, now))
        assertNull(warmTarget(1, media, now - Ttl.STREAM_URLS - 1, now))
        assertNull(warmTarget(1, media, 0L, now))
        assertNull(warmTarget(1, media, null, now))
        assertNull(warmTarget(1, Episode(id = 10), now, now))
        warmer.warm(null, 0L)
        assertEquals(emptyList<String>(), fetched)
    }

    @Test
    fun targetStartsWhereThePlayerWould() {
        val cases = listOf(null to 0L, 5 to 0L, 600 to 600_000L, 3480 to 0L)
        for ((time, positionMs) in cases) {
            val media = Episode(
                id = 10,
                duration = 3600,
                watching = WatchMark(time = time),
                files = listOf(FileQuality(height = 1080, urls = StreamUrls(hls4 = "u"))),
            )
            assertEquals(WarmTarget("1/10@$positionMs", "u", positionMs), warmTarget(1, media, now, now))
        }
    }

    @Test
    fun anotherPositionIsAnotherTarget() {
        warmer.warm(a, 0L)
        warmer.warm(a.copy(key = "1/10@600000", positionMs = 600_000L), 0L)
        assertEquals(listOf("u-a", "u-a"), fetched)
    }
}
