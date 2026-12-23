package pub.tushflix.media

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.UriUtil
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Request
import okhttp3.Response
import okio.blackholeSink
import pub.tushflix.data.Ttl
import pub.tushflix.data.isStale
import pub.tushflix.model.Episode
import pub.tushflix.net.Network
import pub.tushflix.player.bestFileUrls
import pub.tushflix.player.defaultStreamType
import pub.tushflix.player.selectStreamUrl
import pub.tushflix.ui.resumePositionMs
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resumeWithException

/** Spec M1.1b: how long a target waits before its warm-up starts. */
internal const val PAGE_WARM_DELAY_MS = 300L
internal const val TILE_WARM_DELAY_MS = 700L
internal const val COUNTDOWN_WARM_DELAY_MS = 0L

private const val REPEAT_GAP_MS = 10 * 60_000L
private const val MAX_REMEMBERED = 64
private const val MAX_MASTER_BYTES = 1024L * 1024L
private const val MAX_PLAYLIST_BYTES = 4L * 1024L * 1024L
private const val PLAYLIST_TIMEOUT_SECONDS = 30L
/** A segment has up to 20 MB, a slow network needs more than a playlist does. */
private const val SEGMENT_TIMEOUT_SECONDS = 60L

/**
 * [key] names the media and the start position: URL tokens change with every item fetch, these do not.
 * [positionMs] is where the player starts.
 */
internal data class WarmTarget(val key: String, val url: String, val positionMs: Long)

/** The warm-up of [media], or null without a stream URL that is still valid. */
internal fun warmTarget(itemId: Int?, media: Episode?, fetchedAt: Long?, now: Long): WarmTarget? {
    if (isStale(fetchedAt, now, Ttl.STREAM_URLS)) return null
    val urls = bestFileUrls(media) ?: return null
    val url = selectStreamUrl(urls) ?: return null
    // The rule of the player start: no remembered position exists before the player is open.
    val positionMs = resumePositionMs(null, media?.watching?.time, media?.duration) ?: 0L
    // The reserve is another target: a warm-up of the main stream does not cover it (spec M1.1i).
    val stream = if (defaultStreamType(urls) == "hls") "/hls" else ""
    return WarmTarget("$itemId/${media?.id}@$positionMs$stream", url, positionMs)
}

/** What the runner does with its job after an offered target. */
internal enum class WarmStep { KEEP, CANCEL, START }

/** Which warm-up waits, which runs and which media are done. One at a time; confined to one thread. */
internal class WarmTargets(private val clock: () -> Long) {
    private var pending: WarmTarget? = null
    private var running: WarmTarget? = null
    private val warmed = LinkedHashMap<String, Long>()

    fun offer(target: WarmTarget): WarmStep {
        if (running?.key == target.key) return WarmStep.KEEP
        if (pending?.key == target.key) {
            pending = target
            return WarmStep.KEEP
        }
        pending = null
        running = null
        val at = warmed[target.key]
        if (at != null && !isStale(at, clock(), REPEAT_GAP_MS)) return WarmStep.CANCEL
        pending = target
        return WarmStep.START
    }

    /** The delay is over: the waiting target runs now. */
    fun begin(): WarmTarget? = pending?.also {
        running = it
        pending = null
    }

    /** Forgets a target that has not started; true when there was one. */
    fun dropPending(): Boolean = (pending != null).also { pending = null }

    /** Only a success counts for the repeat gap; a replaced target changes nothing. */
    fun finished(target: WarmTarget, ok: Boolean) {
        if (running !== target) return
        running = null
        if (!ok) return
        warmed.remove(target.key)
        warmed[target.key] = clock()
        if (warmed.size > MAX_REMEMBERED) warmed.remove(warmed.keys.first())
    }
}

/**
 * Fetches what the player asks for first before OK is pressed: the playlists (spec M1.1b), then the
 * segments at the start position (M1.1e). Its [scope] is the application's, so leaving the screen for the
 * player does not cancel a running warm-up: the player joins the same requests in the proxy. A failure
 * is silent. Main thread only.
 */
internal class PlaylistWarmer(
    private val scope: CoroutineScope,
    clock: () -> Long,
    private val log: (String) -> Unit,
    private val sleep: suspend (Long) -> Unit = { delay(it) },
    private val fetch: suspend (WarmTarget) -> Unit = ::warmStart,
) {
    private val targets = WarmTargets(clock)
    private var job: Job? = null

    /** A new target replaces the waiting or running one; null changes nothing. */
    fun warm(target: WarmTarget?, delayMs: Long) {
        if (target == null) return
        val step = targets.offer(target)
        if (step == WarmStep.KEEP) return
        job?.cancel()
        if (step == WarmStep.CANCEL) return
        job = scope.launch {
            sleep(delayMs)
            val started = targets.begin() ?: return@launch
            var ok = false
            try {
                fetch(started)
                ok = true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The class only: messages can carry stream URLs with tokens.
                log("warm-up failed: ${e.javaClass.simpleName}")
            } finally {
                targets.finished(started, ok)
            }
        }
    }

    /** The focus left a tile before its delay was over. */
    fun dropPending() {
        if (targets.dropPending()) job?.cancel()
    }
}

/** The warm-up of [target] through the proxy route of its stream. */
private suspend fun warmStart(target: WarmTarget) {
    val master = withContext(Dispatchers.IO) { MediaLayerSetup.streamUrl(target.url) }
    warmStream(master, target.positionMs)
}

/**
 * Master, then in parallel for the first video variant and the default audio rendition: the playlist and
 * its segment at [positionMs]. Then, one after another, the playlists of the other video variants, so a
 * change of quality waits for none.
 */
internal suspend fun warmStream(
    masterUrl: String,
    positionMs: Long,
    client: Call.Factory = Network.client,
    resolve: (String, String) -> String = ::resolveAsPlayer,
) {
    // The base is the response URL and references resolve as in the player, else the cache key differs.
    val (base, text) = client.get(masterUrl, PLAYLIST_TIMEOUT_SECONDS) {
        it.request.url.toString() to it.peekBody(MAX_MASTER_BYTES).string()
    }
    coroutineScope {
        masterPicks(text).map { reference ->
            async {
                val segment = client.get(resolve(base, reference), PLAYLIST_TIMEOUT_SECONDS) { response ->
                    segmentAt(response.playlistText(), positionMs)
                        ?.let { resolve(response.request.url.toString(), it) }
                }
                if (segment != null) {
                    client.get(segment, SEGMENT_TIMEOUT_SECONDS) { it.body.source().readAll(blackholeSink()) }
                }
            }
        }.awaitAll()
    }
    for (reference in otherVariants(text)) {
        try {
            client.get(resolve(base, reference), PLAYLIST_TIMEOUT_SECONDS) { it.playlistText() }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // What the player starts with is stored; this one it fetches itself.
        }
    }
}

@OptIn(UnstableApi::class)
private fun resolveAsPlayer(base: String, reference: String): String = UriUtil.resolve(base, reference)

/** The whole text; a longer one than [MAX_PLAYLIST_BYTES] fails, a cut one would name a wrong segment. */
private fun Response.playlistText(): String {
    val source = body.source()
    if (source.request(MAX_PLAYLIST_BYTES + 1)) throw IOException("playlist too large")
    return source.readUtf8()
}

/** Reads a successful response on the OkHttp thread; cancelling also stops the read. */
internal suspend fun <T> Call.Factory.get(
    url: String,
    timeoutSeconds: Long,
    read: (Response) -> T,
): T = suspendCancellableCoroutine { cont ->
    val call = newCall(Request.Builder().url(url).build())
    call.timeout().timeout(timeoutSeconds, TimeUnit.SECONDS)
    cont.invokeOnCancellation { call.cancel() }
    call.enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) = cont.resumeWithException(e)

        override fun onResponse(call: Call, response: Response) {
            cont.resumeWith(
                runCatching {
                    response.use {
                        if (!it.isSuccessful) throw IOException("HTTP ${it.code}")
                        read(it)
                    }
                },
            )
        }
    })
}

private val ATTRIBUTE = Regex("([A-Z0-9-]+)=(\"[^\"]*\"|[^,]*)")

private fun attributes(line: String): Map<String, String> =
    ATTRIBUTE.findAll(line.substringAfter(':')).associate { it.groupValues[1] to it.groupValues[2].trim('"') }

/**
 * The reference of the segment of a media playlist that holds [positionMs], chosen as Media3 does: the
 * last one whose start, the sum of the `#EXTINF` before it, is not after the position. Null without a segment.
 */
internal fun segmentAt(playlist: String, positionMs: Long): String? {
    val positionUs = positionMs * 1000L
    var startUs = 0L
    var durationUs: Long? = null
    var picked: String? = null
    for (line in playlist.lineSequence().map { it.trim() }) {
        if (line.startsWith("#EXTINF:")) {
            // Microseconds from the decimal text, as the player counts: no rounding drift on a border.
            durationUs = line.substringAfter(':').substringBefore(',').toBigDecimal().movePointRight(6).toLong()
        } else if (line.isNotEmpty() && !line.startsWith("#") && durationUs != null) {
            if (startUs > positionUs) break
            picked = line
            startUs += durationUs
            durationUs = null
        }
    }
    return picked
}

/** References of the video variants of a master playlist except the first, each once. */
private fun otherVariants(text: String): List<String> {
    val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
    val variants = lines.indices
        .filter { lines[it].startsWith("#EXT-X-STREAM-INF:") }
        .mapNotNull { at -> lines.drop(at + 1).firstOrNull { !it.startsWith("#") } }
        .distinct()
    return variants.drop(1)
}

/**
 * References of a master playlist to warm: the first video variant and, from its audio group, the
 * rendition with DEFAULT=YES, else the first one. Empty without a variant.
 */
internal fun masterPicks(text: String): List<String> {
    val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
    val at = lines.indexOfFirst { it.startsWith("#EXT-X-STREAM-INF:") }
    if (at < 0) return emptyList()
    val variant = lines.drop(at + 1).firstOrNull { !it.startsWith("#") } ?: return emptyList()
    val group = attributes(lines[at])["AUDIO"] ?: return listOf(variant)
    val renditions = lines.filter { it.startsWith("#EXT-X-MEDIA:") }
        .map(::attributes)
        .filter { it["TYPE"] == "AUDIO" && it["GROUP-ID"] == group }
    val audio = renditions.firstOrNull { it["DEFAULT"] == "YES" } ?: renditions.firstOrNull()
    return listOfNotNull(variant, audio?.get("URI"))
}
