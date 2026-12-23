package pub.tushflix.player

import android.content.Context
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import pub.tushflix.TushflixApp
import pub.tushflix.api.ApiClient
import pub.tushflix.data.DblayerStore
import pub.tushflix.data.WATCH_STATE_KEYS
import pub.tushflix.media.MediaLayerSetup
import pub.tushflix.media.get
import pub.tushflix.media.isProxyUrl
import pub.tushflix.model.StreamUrls
import pub.tushflix.net.Network
import pub.tushflix.ui.syncStoredItem
import kotlin.math.abs

/**
 * Media3 ExoPlayer wrapper tuned for Sony BRAVIA (weak CPU, Android TV 12).
 *
 * Decisions:
 *  - Hardware decoding only: extension renderers off, no software fallback.
 *    Software decode + software audio DSP is the slow path on this SoC.
 *  - Audio loudness normalization is NOT software DSP in-app: ITU-R BS.1770
 *    FFT normalization is too slow for the BRAVIA CPU. The TV system
 *    loudness path is the fast option; the app requests the movie audio
 *    path via CONTENT_TYPE_MOVIE so the system pipeline applies.
 *    In-app normalization would need a LoudnessEnhancer on the player
 *    audio session - unverified on this Media3.
 *  - Buffer 60 s, topped up all the time, never above 64 MB (DefaultLoadControl).
 *  - Progress reported every 30 s from a coroutine scope, no extra threads.
 *
 * Stream URL choice: pick the file by quality (best = largest height),
 * then the URL by streaming type (default hls4, fallback hls; hls2; http).
 */
@OptIn(UnstableApi::class)
class TushflixPlayer(
    private val context: Context,
    private val apiClient: ApiClient,
    /** Step of the on-screen rewind and forward buttons, the same as of the arrows. */
    private val seekStepMs: Long,
) : Player.Listener {

    companion object {
        private const val TAG = "TushflixPlayer"
        private const val PROGRESS_REPORT_MS = 30_000L
        // Equal on purpose: loading goes on after every played segment, the reserve never drains to one.
        // A kino.pub segment is 10 s on average and up to 20 s, so 60 s is 3 segments or more ahead.
        private const val MIN_BUFFER_MS = 60_000
        private const val MAX_BUFFER_MS = 60_000
        // Spec M1.1f: a film starts early; after a stall it collects more, so it does not stall again.
        private const val BUFFER_FOR_PLAYBACK_MS = 1_000
        private const val BUFFER_AFTER_REBUFFER_MS = 10_000
        private const val TARGET_BUFFER_BYTES = 64 * 1024 * 1024
        // Above every variant, so an unmeasured network starts at the best quality (spec M1.1d).
        private const val INITIAL_BITRATE_ESTIMATE = 100_000_000L
        private const val MAX_RESERVE_PLAYLIST_BYTES = 1024L * 1024L

        private var processBandwidthMeter: DefaultBandwidthMeter? = null

        /** One meter per process: a new player starts from the measured speed. Main thread only. */
        private fun bandwidthMeter(context: Context): DefaultBandwidthMeter =
            processBandwidthMeter ?: DefaultBandwidthMeter.Builder(context.applicationContext)
                .setInitialBitrateEstimate(INITIAL_BITRATE_ESTIMATE)
                .build()
                .also { processBandwidthMeter = it }
    }

    enum class State { IDLE, LOADING, BUFFERING, PLAYING, PAUSED, ERROR, COMPLETED }

    data class PlaybackItem(
        val itemId: Int,
        val videoId: Int? = null,
        val seasonId: Int? = null,
        val title: String = "",
    )

    var onStateChange: ((State) -> Unit)? = null
    var onError: ((Exception) -> Unit)? = null
    var onPlaybackComplete: (() -> Unit)? = null
    /** The media plays the reserve stream (spec M1.1i); may come more than once for one media. */
    var onReserveStream: ((PlaybackItem) -> Unit)? = null

    /** The start of the media in the player while it can still move to its other stream. */
    private class StartWatch(
        val start: StreamStart,
        val masterUrl: String,
        val otherUrl: String,
        /** The start plays the remembered reserve, [otherUrl] is the main stream. */
        val backToMain: Boolean,
        val startPositionMs: Long,
        val item: PlaybackItem,
    ) {
        var timer: Job? = null
        var question: Job? = null
    }

    private var startWatch: StartWatch? = null
    private var movedStream = false

    private var player: ExoPlayer? = null
    // Main: every ExoPlayer access runs on the application thread. REST and DB work switch with withContext(IO).
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var reportingJob: Job? = null
    private var playJob: Job? = null
    private var currentItem: PlaybackItem? = null
    private var lastReportedPosition = 0L
    private var audioAttributes: AudioAttributes? = null

    fun initialize() {
        // Own audio sink: decoded multichannel PCM is folded by the app (spec W4.7.12).
        // Processors do not run for passthrough, so AC3 and EAC3 stay direct.
        val renderers = object : DefaultRenderersFactory(context) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean,
            ): AudioSink {
                val fold = StereoFoldProcessor(
                    shouldFold = { foldForCurrentOutput(context) },
                    log = { android.util.Log.i(TAG, it) },
                )
                return DefaultAudioSink.Builder(context)
                    .setEnableFloatOutput(enableFloatOutput)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                    .setAudioProcessors(arrayOf(fold))
                    .build()
            }
        }
        renderers.setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF)
        renderers.setEnableDecoderFallback(false)

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
            .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MOVIE)
            .build()
        this.audioAttributes = audioAttributes

        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(MIN_BUFFER_MS, MAX_BUFFER_MS, BUFFER_FOR_PLAYBACK_MS, BUFFER_AFTER_REBUFFER_MS)
            .setTargetBufferBytes(TARGET_BUFFER_BYTES)
            .setPrioritizeTimeOverSizeThresholds(false)
            .setBackBuffer(0, false)
            .build()

        val dataSourceFactory = DefaultDataSource.Factory(
            context,
            OkHttpDataSource.Factory(Network.client),
        )

        player = ExoPlayer.Builder(context, renderers)
            .setBandwidthMeter(bandwidthMeter(context))
            .setTrackSelector(DefaultTrackSelector(context, SlowSegmentSelection.Factory()))
            .setMediaSourceFactory(
                DefaultMediaSourceFactory(dataSourceFactory).setLoadErrorHandlingPolicy(NetworkRetryPolicy()),
            )
            .setAudioAttributes(audioAttributes, true)
            .setSeekBackIncrementMs(seekStepMs)
            .setSeekForwardIncrementMs(seekStepMs)
            .setLoadControl(loadControl)
            .build()

        player?.addListener(this)
        player?.addAnalyticsListener(masterLoads)
        onStateChange?.invoke(State.IDLE)
    }

    override fun onPlaybackStateChanged(playbackState: Int) {
        val state = when (playbackState) {
            Player.STATE_BUFFERING -> State.BUFFERING
            Player.STATE_READY -> if (player?.isPlaying == true) State.PLAYING else State.PAUSED
            Player.STATE_ENDED -> State.COMPLETED
            else -> State.IDLE
        }
        android.util.Log.i(TAG, "playback state: $state")
        onStateChange?.invoke(state)
        if (state == State.COMPLETED) {
            savePositionToServer()
            onPlaybackComplete?.invoke()
        }
    }

    override fun onPlayerError(error: PlaybackException) {
        android.util.Log.e(TAG, "playback error", error)
        onError?.invoke(error)
        onStateChange?.invoke(State.ERROR)
    }

    fun play(metadata: PlaybackItem, streamUrls: StreamUrls, preferredType: String = defaultStreamType(streamUrls), startPositionMs: Long? = null, playWhenReady: Boolean = true) {
        val url = selectStreamUrl(streamUrls, preferredType)
        if (url == null) {
            onError?.invoke(IllegalStateException("No available stream URLs for type $preferredType"))
            onStateChange?.invoke(State.ERROR)
            return
        }

        onStateChange?.invoke(State.LOADING)
        // Spec M3.10: a film start is a moment of the cache limits; the start does not wait for it.
        (context.applicationContext as TushflixApp).cacheKeeper.trigger()
        cancelReserve()
        playJob?.cancel()
        playJob = scope.launch {
            val resolved = try {
                withContext(Dispatchers.IO) { MediaLayerSetup.streamUrl(url) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.e(TAG, "stream route failed", e)
                onError?.invoke(e)
                onStateChange?.invoke(State.ERROR)
                return@launch
            }
            android.util.Log.i(TAG, "stream route: proxy=${isProxyUrl(resolved)}")
            // Named only with its media in the player, so no report pairs these ids with another position.
            currentItem = metadata
            lastReportedPosition = 0L
            movedStream = false
            player?.setMediaItem(MediaItem.fromUri(resolved), startPositionFor(startPositionMs))
            player?.prepare()
            player?.playWhenReady = playWhenReady
            startReporting()
            val main = mainUrl(streamUrls, url)
            (main ?: reserveUrl(streamUrls, url))?.let {
                watchStart(resolved, it, main != null, startPositionFor(startPositionMs), metadata)
            }
            if (main != null) onReserveStream?.invoke(metadata)
        }
    }

    // --- Reserve stream (spec M1.1i) ---

    /** The master playlist is the manifest load of the URL the player was given. */
    private val masterLoads = object : AnalyticsListener {
        override fun onLoadCompleted(
            eventTime: AnalyticsListener.EventTime,
            loadEventInfo: LoadEventInfo,
            mediaLoadData: MediaLoadData,
        ) {
            masterWatch(loadEventInfo, mediaLoadData)?.start?.masterLoaded()
        }

        // wasCanceled marks a fatal error here, so it is a failed load too.
        override fun onLoadError(
            eventTime: AnalyticsListener.EventTime,
            loadEventInfo: LoadEventInfo,
            mediaLoadData: MediaLoadData,
            error: java.io.IOException,
            wasCanceled: Boolean,
        ) {
            val watch = masterWatch(loadEventInfo, mediaLoadData) ?: return
            watch.start.masterFailed()
            askReserve(watch)
        }
    }

    private fun masterWatch(load: LoadEventInfo, data: MediaLoadData): StartWatch? = startWatch?.takeIf {
        data.dataType == C.DATA_TYPE_MANIFEST && load.dataSpec.uri.toString() == it.masterUrl
    }

    private fun watchStart(
        masterUrl: String,
        otherUrl: String,
        backToMain: Boolean,
        startPositionMs: Long,
        item: PlaybackItem,
    ) {
        val start = StreamStart(SystemClock::elapsedRealtime, reserveMemory)
        val watch = StartWatch(start, masterUrl, otherUrl, backToMain, startPositionMs, item)
        startWatch = watch
        watch.timer = scope.launch {
            delay(start.msToAsk())
            askReserve(watch)
        }
    }

    /** The master is late or failed: a start on hls4 asks the reserve, a start on the reserve goes back. */
    private fun askReserve(watch: StartWatch) {
        if (watch.backToMain) {
            if (watch.start.giveUpReserve()) watch.question = scope.launch { moveToMain(watch) }
            return
        }
        if (!watch.start.ask()) return
        watch.question = scope.launch {
            val route = reserveRoute(watch.otherUrl)
            if (watch.start.answered(route != null) && route != null) {
                android.util.Log.i(TAG, "main stream does not answer, reserve stream starts")
                moveStream(watch, route)
                onReserveStream?.invoke(watch.item)
            }
        }
    }

    private suspend fun moveToMain(watch: StartWatch) {
        val route = try {
            withContext(Dispatchers.IO) { MediaLayerSetup.streamUrl(watch.otherUrl) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.w(TAG, "main stream route failed: ${e.javaClass.simpleName}")
            return
        }
        android.util.Log.i(TAG, "reserve stream does not answer, main stream starts")
        moveStream(watch, route)
    }

    /** The proxy route of the reserve when it sends a playlist within the limit, else null. */
    private suspend fun reserveRoute(url: String): String? = try {
        withTimeoutOrNull(RESERVE_ANSWER_LIMIT_MS) {
            val route = withContext(Dispatchers.IO) { MediaLayerSetup.streamUrl(url) }
            val isPlaylist = Network.client.get(route, RESERVE_ANSWER_LIMIT_MS / 1000) {
                it.peekBody(MAX_RESERVE_PLAYLIST_BYTES).string().startsWith("#EXTM3U")
            }
            route.takeIf { isPlaylist }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        // The class only: messages can carry stream URLs with tokens.
        android.util.Log.w(TAG, "reserve stream does not answer: ${e.javaClass.simpleName}")
        null
    }

    /** The same media from the other server: same position, play or pause state and report ids. */
    private fun moveStream(watch: StartWatch, route: String) {
        val exo = player ?: return
        val positionMs = exo.currentPosition.takeIf { it > 0 } ?: watch.startPositionMs
        movedStream = true
        exo.setMediaItem(MediaItem.fromUri(route), positionMs)
        exo.prepare()
    }

    private fun cancelReserve() {
        startWatch?.timer?.cancel()
        startWatch?.question?.cancel()
        startWatch = null
    }

    /** Drops the ended media before the next one: nothing more is reported for it and its position is gone. */
    fun unload() {
        cancelReserve()
        playJob?.cancel()
        playJob = null
        reportingJob?.cancel()
        reportingJob = null
        currentItem = null
        player?.stop()
        player?.clearMediaItems()
    }

    fun pause() {
        player?.playWhenReady = false
        savePositionToServer()
    }

    fun resume() {
        player?.playWhenReady = true
    }

    /** The stopped screen holds no audio focus (spec M1.2). */
    fun releaseAudioFocus() {
        audioAttributes?.let { player?.setAudioAttributes(it, false) }
    }

    /** Takes the audio focus back before the screen resumes playback. */
    fun acquireAudioFocus() {
        audioAttributes?.let { player?.setAudioAttributes(it, true) }
    }

    fun seekTo(positionMs: Long) {
        player?.seekTo(positionMs)
    }

    fun setVolume(volume: Float) {
        player?.volume = volume
    }

    fun release() {
        // The position is read on main before the player is released. The scope stays alive so the
        // final report can finish; it holds no resources after its jobs end.
        savePositionToServer()
        cancelReserve()
        playJob?.cancel()
        playJob = null
        reportingJob?.cancel()
        reportingJob = null
        player?.release()
        player = null
        onReserveStream = null
        onStateChange = null
        onError = null
        onPlaybackComplete = null
        currentItem = null
    }

    fun getPlayer(): ExoPlayer? = player

    // --- Progress reporting (server sync) ---

    private fun startReporting() {
        reportingJob?.cancel()
        reportingJob = scope.launch {
            while (true) {
                delay(PROGRESS_REPORT_MS)
                val p = player ?: return@launch
                val pos = p.currentPosition
                if (abs(pos - lastReportedPosition) >= PROGRESS_REPORT_MS) {
                    currentItem?.let { reportProgress(it, pos) }
                    lastReportedPosition = pos
                }
            }
        }
    }

    private fun savePositionToServer() {
        val metadata = currentItem ?: return
        val positionMs = player?.currentPosition ?: return
        // A changed stream has no position of its own before it plays: 0 would erase the server mark.
        if (movedStream && positionMs <= 0L) return
        reportProgress(metadata, positionMs)
    }

    private fun reportProgress(metadata: PlaybackItem, positionMs: Long) {
        val timeSeconds = (positionMs / 1000).toInt()
        scope.launch {
            withContext(Dispatchers.IO) {
                try {
                    when {
                        metadata.videoId != null && metadata.seasonId != null ->
                            apiClient.catalog.markTimeSerial(
                                metadata.itemId, metadata.seasonId!!, metadata.videoId!!, timeSeconds
                            )
                        metadata.videoId != null ->
                            apiClient.catalog.markTime(metadata.itemId, metadata.videoId!!, timeSeconds)
                        else -> return@withContext
                    }
                } catch (_: Exception) {
                    // Progress sync must never break playback.
                    return@withContext
                }
                markStored(metadata.itemId)
            }
        }
    }

    fun toggleWatched(metadata: PlaybackItem, watched: Boolean) {
        val status = if (watched) 1 else -1
        scope.launch {
            withContext(Dispatchers.IO) {
                try {
                    apiClient.catalog.toggleWatched(metadata.itemId, metadata.seasonId, metadata.videoId, status)
                } catch (_: Exception) {
                    // Swallowed: watch state sync must not break playback.
                    return@withContext
                }
                writeThrough(metadata.itemId)
            }
        }
    }

    /**
     * After a successful progress write, no network: the stored item row and the watching and
     * history lists are marked stale; the next screen resume refetches them within its TTL rules.
     * Failures are only logged.
     */
    private suspend fun markStored(itemId: Int) {
        try {
            val local = (context.applicationContext as TushflixApp).localCatalog
            DblayerStore.ready.await()
            local.markItemStale(itemId.toLong()).exceptionOrNull()
                ?.let { android.util.Log.w(TAG, "mark item stale failed item=$itemId", it) }
            WATCH_STATE_KEYS.forEach { key ->
                local.markStale(key).exceptionOrNull()
                    ?.let { android.util.Log.w(TAG, "mark stale failed key=$key", it) }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.w(TAG, "mark stale failed item=$itemId", e)
        }
    }

    /** After a successful watched toggle: forces a refresh of the stored item row, then [markStored]. */
    private suspend fun writeThrough(itemId: Int) {
        try {
            val local = (context.applicationContext as TushflixApp).localCatalog
            DblayerStore.ready.await()
            syncStoredItem(local, apiClient, itemId, 0L).exceptionOrNull()
                ?.let { android.util.Log.w(TAG, "item refresh failed item=$itemId", it) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.w(TAG, "write-through failed item=$itemId", e)
        }
        markStored(itemId)
    }

    fun toggleWatchlist(itemId: Int) {
        scope.launch {
            withContext(Dispatchers.IO) {
                try {
                    apiClient.catalog.toggleWatchlist(itemId)
                } catch (_: Exception) {
                    // Swallowed.
                }
            }
        }
    }
}