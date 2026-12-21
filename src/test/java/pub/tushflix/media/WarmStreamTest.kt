package pub.tushflix.media

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.Call
import okhttp3.EventListener
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class WarmStreamTest {

    private val server = MockWebServer()
    private val requested = CopyOnWriteArrayList<String>()
    private val logs = CopyOnWriteArrayList<String>()
    private val segmentBodyStarted = CountDownLatch(1)
    private val segmentCancelled = CountDownLatch(1)
    private var muxed = false
    private var otherVariants = emptyList<String>()
    private var segmentResponse = { MockResponse().setBody("bytes") }

    private val client = OkHttpClient.Builder()
        .eventListener(object : EventListener() {
            override fun responseBodyStart(call: Call) {
                if (call.request().url.encodedPath.endsWith(".ts")) segmentBodyStarted.countDown()
            }

            override fun canceled(call: Call) {
                if (call.request().url.encodedPath.endsWith(".ts")) segmentCancelled.countDown()
            }
        })
        .build()

    @Before
    fun serve() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                requested += path
                return when (path) {
                    "/master.m3u8" -> MockResponse().setBody(master())
                    "/v.m3u8" -> MockResponse().setBody("#EXTM3U\n#EXTINF:10,\nv0.ts\n#EXTINF:10,\nv1.ts\n")
                    "/a.m3u8" -> MockResponse().setBody("#EXTM3U\n#EXTINF:10,\na0.ts\n#EXTINF:10,\na1.ts\n")
                    "/gone.m3u8" -> MockResponse().setResponseCode(500)
                    "/v2.m3u8", "/v3.m3u8" -> MockResponse().setBody("#EXTM3U\n#EXTINF:10,\nw0.ts\n")
                    else -> segmentResponse()
                }
            }
        }
    }

    @After
    fun stop() = server.shutdown()

    private fun master(): String {
        val audio = "#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID=\"aud\",DEFAULT=YES,URI=\"a.m3u8\"\n"
        val group = if (muxed) "" else ",AUDIO=\"aud\""
        val others = otherVariants.joinToString("") { "#EXT-X-STREAM-INF:BANDWIDTH=1$group\n$it\n" }
        return "#EXTM3U\n${if (muxed) "" else audio}#EXT-X-STREAM-INF:BANDWIDTH=1$group\nv.m3u8\n$others"
    }

    private suspend fun warm(target: WarmTarget) = warmStream(
        masterUrl = server.url(target.url).toString(),
        positionMs = target.positionMs,
        client = client,
        resolve = { base, reference -> java.net.URI(base).resolve(reference).toString() },
    )

    private val target = WarmTarget("1/10@15000", "/master.m3u8", 15_000L)

    @Test
    fun videoAndAudioSegmentFollowTheirPlaylists() = runBlocking {
        withTimeout(10_000) { warm(target) }
        assertEquals(setOf("/master.m3u8", "/v.m3u8", "/v1.ts", "/a.m3u8", "/a1.ts"), requested.toSet())
        assertEquals(5, requested.size)
        assertTrue(requested.indexOf("/v.m3u8") < requested.indexOf("/v1.ts"))
        assertTrue(requested.indexOf("/a.m3u8") < requested.indexOf("/a1.ts"))
    }

    @Test
    fun muxedAudioTakesTheVideoSegmentOnly() = runBlocking {
        muxed = true
        withTimeout(10_000) { warm(target) }
        assertEquals(listOf("/master.m3u8", "/v.m3u8", "/v1.ts"), requested.toList())
    }

    @Test
    fun otherVariantPlaylistsFollowTheSegmentsAndAFailureKeepsTheSuccess() = runBlocking {
        muxed = true
        otherVariants = listOf("gone.m3u8", "v2.m3u8", "v3.m3u8")
        warmer.warm(target, 0L)
        finishWarmUp()
        warmer.warm(target, 0L)
        finishWarmUp()
        assertEquals(
            listOf("/master.m3u8", "/v.m3u8", "/v1.ts", "/gone.m3u8", "/v2.m3u8", "/v3.m3u8"),
            requested.toList(),
        )
        assertEquals(emptyList<String>(), logs.toList())
    }

    private val job = Job()
    private val warmer = PlaylistWarmer(
        scope = CoroutineScope(job + Dispatchers.Unconfined),
        clock = { 0L },
        log = { logs += it },
        fetch = ::warm,
    )

    private suspend fun finishWarmUp() = withTimeout(10_000) { job.children.toList().joinAll() }

    @Test
    fun failedSegmentIsSilentAndNotRemembered() = runBlocking {
        segmentResponse = { MockResponse().setResponseCode(500) }
        warmer.warm(target, 0L)
        finishWarmUp()
        warmer.warm(target, 0L)
        finishWarmUp()
        assertEquals(2, requested.count { it == "/master.m3u8" })
        assertEquals(listOf("warm-up failed: IOException", "warm-up failed: IOException"), logs.toList())
    }

    @Test
    fun newTargetStopsASegmentRead() {
        muxed = true
        segmentResponse = { MockResponse().setBody("x".repeat(100_000)).throttleBody(1_000, 1, TimeUnit.SECONDS) }
        warmer.warm(target, 0L)
        assertTrue(segmentBodyStarted.await(10, TimeUnit.SECONDS))
        warmer.warm(WarmTarget("1/11@0", "/master.m3u8", 0L), 60_000L)
        assertTrue(segmentCancelled.await(10, TimeUnit.SECONDS))
        job.cancel()
    }
}
