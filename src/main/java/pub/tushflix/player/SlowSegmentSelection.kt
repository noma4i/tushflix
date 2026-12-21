package pub.tushflix.player

import androidx.annotation.OptIn
import androidx.media3.common.TrackGroup
import androidx.media3.common.util.Clock
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.source.chunk.Chunk
import androidx.media3.exoplayer.source.chunk.MediaChunk
import androidx.media3.exoplayer.trackselection.AdaptiveTrackSelection
import androidx.media3.exoplayer.trackselection.ExoTrackSelection
import androidx.media3.exoplayer.upstream.BandwidthMeter
import com.google.common.collect.ImmutableList

private const val MEASURE_AFTER_MS = 4_000L
private const val SPEED_WINDOW_MS = 2_000L
private const val SAMPLE_GAP_MS = 100L
/** With this much video ahead a gap of the network has time to pass. */
private const val DROP_BELOW_BUFFERED_US = 20_000_000L
private const val SLOW_EXCLUSION_MS = 60_000L
private const val BITS_PER_BYTE = 8L
private const val MS_PER_SECOND = 1_000L
private const val US_PER_SECOND = 1_000_000L

/**
 * Spec M1.1d, a slow segment is dropped: the variants to exclude, empty = keep the load.
 * [variants] maps the index of every variant that is not excluded now to its bitrate; its lowest is
 * never returned. [bitrate] and [durationUs] are of the loading segment, [speed] is in bit/s.
 */
internal fun variantsToDrop(
    loadedBytes: Long,
    speed: Long,
    bitrate: Int,
    durationUs: Long,
    bufferedAheadUs: Long,
    variants: Map<Int, Int>,
): Set<Int> {
    val keep = emptySet<Int>()
    // A load without a byte is left alone, see NetworkRetryPolicy.
    if (loadedBytes <= 0 || bitrate <= 0 || durationUs <= 0) return keep
    if (bufferedAheadUs >= DROP_BELOW_BUFFERED_US) return keep
    // A variant the network can carry is not excluded, so a drop would ask for it again.
    if (bitrate <= speed) return keep
    val restBytes = bitrate * durationUs / (BITS_PER_BYTE * US_PER_SECOND) - loadedBytes
    if (restBytes <= 0) return keep
    // A stopped load never ends.
    val restUs = if (speed > 0) restBytes * BITS_PER_BYTE * US_PER_SECOND / speed else Long.MAX_VALUE
    if (restUs <= bufferedAheadUs) return keep
    val lowest = variants.minByOrNull { it.value } ?: return keep
    val dropped = variants.filter { it.key != lowest.key && it.value > speed }.keys
    val best = variants.filterKeys { it !in dropped }.values.max()
    val sooner = best < bitrate && (speed <= 0 || best * durationUs / speed < restUs)
    return if (sooner) dropped else keep
}

/**
 * The load of 1 segment, seen first at [startedAtMs]. A connection needs its first seconds to speed
 * up, so nothing is judged before 4 s, and the speed is that of the last 2 s.
 */
internal class SegmentWatch(private val startedAtMs: Long) {

    private class Sample(val atMs: Long, val bytes: Long)

    private val samples = ArrayDeque<Sample>()

    fun variantsToDrop(
        nowMs: Long,
        loadedBytes: Long,
        bitrate: Int,
        durationUs: Long,
        bufferedAheadUs: Long,
        variants: Map<Int, Int>,
    ): Set<Int> {
        val speed = speed(nowMs, loadedBytes) ?: return emptySet()
        return pub.tushflix.player.variantsToDrop(loadedBytes, speed, bitrate, durationUs, bufferedAheadUs, variants)
    }

    /** Records [loadedBytes]; bit/s of the last 2 s, null while the load is too young to be judged. */
    private fun speed(nowMs: Long, loadedBytes: Long): Long? {
        if (samples.isEmpty() || nowMs - samples.last().atMs >= SAMPLE_GAP_MS) {
            samples.addLast(Sample(nowMs, loadedBytes))
        }
        // The first sample stays the newest one that is a whole window old.
        while (samples.size > 1 && samples[1].atMs <= nowMs - SPEED_WINDOW_MS) samples.removeFirst()
        val from = samples.first()
        if (nowMs - startedAtMs < MEASURE_AFTER_MS || nowMs <= from.atMs) return null
        return (loadedBytes - from.bytes) * BITS_PER_BYTE * MS_PER_SECOND / (nowMs - from.atMs)
    }
}

/**
 * The adaptive selection of Media3 that also cancels a video segment which would empty the buffer.
 * The bandwidth meter learns only from finished transfers, so the faster variants are excluded.
 */
@OptIn(UnstableApi::class)
internal class SlowSegmentSelection(
    group: TrackGroup,
    tracks: IntArray,
    type: Int,
    bandwidthMeter: BandwidthMeter,
    adaptationCheckpoints: List<AdaptiveTrackSelection.AdaptationCheckpoint>,
    private val clock: Clock = Clock.DEFAULT,
) : AdaptiveTrackSelection(
    group,
    tracks,
    type,
    bandwidthMeter,
    DEFAULT_MIN_DURATION_FOR_QUALITY_INCREASE_MS.toLong(),
    DEFAULT_MAX_DURATION_FOR_QUALITY_DECREASE_MS.toLong(),
    DEFAULT_MIN_DURATION_TO_RETAIN_AFTER_DISCARD_MS.toLong(),
    DEFAULT_MAX_WIDTH_TO_DISCARD,
    DEFAULT_MAX_HEIGHT_TO_DISCARD,
    DEFAULT_BANDWIDTH_FRACTION,
    DEFAULT_BUFFERED_FRACTION_TO_LIVE_EDGE_FOR_QUALITY_INCREASE,
    adaptationCheckpoints,
    clock,
) {

    private var watched: Chunk? = null
    private var watch = SegmentWatch(0L)

    override fun disable() {
        watched = null
        super.disable()
    }

    override fun shouldCancelChunkLoad(
        playbackPositionUs: Long,
        loadingChunk: Chunk,
        queue: List<MediaChunk>,
    ): Boolean {
        // Sound and subtitle selections have no picture height.
        if (loadingChunk !is MediaChunk || length() < 2 || getFormat(0).height <= 0) return false
        val nowMs = clock.elapsedRealtime()
        if (loadingChunk !== watched) {
            watched = loadingChunk
            watch = SegmentWatch(nowMs)
        }
        // HLS exposes copies of the playlist formats, so indexOf(format) does not find a chunk.
        val current = (0 until length()).firstOrNull { getFormat(it).id == loadingChunk.trackFormat.id }
            ?: return false
        val dropped = watch.variantsToDrop(
            nowMs = nowMs,
            loadedBytes = loadingChunk.bytesLoaded(),
            bitrate = getFormat(current).bitrate,
            durationUs = loadingChunk.durationUs,
            bufferedAheadUs = (loadingChunk.startTimeUs - playbackPositionUs).coerceAtLeast(0),
            variants = (0 until length()).filterNot { isTrackExcluded(it, nowMs) }
                .associateWith { getFormat(it).bitrate },
        )
        dropped.forEach { excludeTrack(it, SLOW_EXCLUSION_MS) }
        return dropped.isNotEmpty()
    }

    class Factory : AdaptiveTrackSelection.Factory() {
        override fun createAdaptiveTrackSelection(
            group: TrackGroup,
            tracks: IntArray,
            type: Int,
            bandwidthMeter: BandwidthMeter,
            adaptationCheckpoints: ImmutableList<AdaptationCheckpoint>,
        ): AdaptiveTrackSelection =
            SlowSegmentSelection(group, tracks, type, bandwidthMeter, adaptationCheckpoints)
    }
}
