package pub.tushflix.ui

import android.content.Intent
import android.content.pm.ActivityInfo
import android.net.ConnectivityManager
import android.net.Network
import android.os.Bundle
import android.os.SystemClock
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.ui.DefaultTimeBar
import androidx.core.view.doOnPreDraw
import androidx.media3.ui.PlayerControlView
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import pub.tushflix.R
import pub.tushflix.TushflixApp
import pub.tushflix.data.Ttl
import pub.tushflix.data.isStale
import pub.tushflix.media.COUNTDOWN_WARM_DELAY_MS
import pub.tushflix.media.warmTarget
import pub.tushflix.net.watchNetworks
import pub.tushflix.player.bestFileUrls
import pub.tushflix.databinding.ActivityPlayerBinding
import pub.tushflix.model.Episode
import pub.tushflix.model.Item
import pub.tushflix.model.Season
import pub.tushflix.model.StreamUrls
import pub.tushflix.player.RELEASE_DELAY_MS
import pub.tushflix.player.TushflixPlayer
import pub.tushflix.ui.components.ListRow
import pub.tushflix.ui.components.ListRowModel
import pub.tushflix.ui.components.Pill
import pub.tushflix.ui.components.PillModel
import pub.tushflix.ui.components.PillStyle
import pub.tushflix.ui.components.Trailing
import pub.tushflix.ui.components.fadeVisible
import pub.tushflix.player.shouldRelease
import pub.tushflix.player.shouldResumeAfterStop
import pub.tushflix.tvhome.HomeChannelsSync

/** W4.7.9: the overlay stays off from the start of a media until its first STATE_READY. */
internal class StartOverlay {
    private var sawReady = false

    fun allowed(): Boolean = overlayAllowed(sawReady)

    /** New media: the overlay is off again. */
    fun reset() {
        sawReady = false
    }

    /** Returns true only for the first READY of the current media. */
    fun markReady(): Boolean {
        if (sawReady) return false
        sawReady = true
        return true
    }
}

internal fun overlayAllowed(sawReady: Boolean): Boolean = sawReady

internal enum class OkAction { COMMIT_SEEK, TOGGLE, PASS }

/**
 * What OK does (W4.7.5, W4.7.11): a counted seek is committed; over the bare video playback toggles; else
 * the focused view gets the key. Before the first READY nothing changes (W4.7.9).
 */
internal fun okAction(ready: Boolean, counting: Boolean, panelOpen: Boolean, overlayShown: Boolean): OkAction = when {
    !ready -> OkAction.PASS
    counting -> OkAction.COMMIT_SEEK
    panelOpen || overlayShown -> OkAction.PASS
    else -> OkAction.TOGGLE
}

/** Track panel row: a [value] makes a page entry row (value and chevron), else CHECK shows on the picked row. */
internal fun trackRowModel(label: String, selected: Boolean, value: String?) = ListRowModel(
    key = label,
    title = label,
    value = value,
    trailing = when {
        value != null -> Trailing.CHEVRON
        selected -> Trailing.CHECK
        else -> Trailing.NONE
    },
)

/**
 * Fullscreen player (singleTop, excludeFromRecents, sensorLandscape).
 * Media3 PlayerView provides controls. Movie: plays item.videos[0].
 * Series: first season, first episode, or the video_id extra.
 */
@OptIn(UnstableApi::class)
class PlayerActivity : TushflixActivity() {

    companion object {
        private const val TAG = "TushflixPlayer"
        private const val PANEL_WIDTH_DP = 520
        private const val TRACK_BUTTON_HEIGHT_DP = 48
        private const val CONTROLLER_TIMEOUT_MS = 5000
        private const val CONTROLLER_FADE_IN_MS = 200L
        private const val TRACK_BUTTON_WIDTH_DP = 196
        private const val SUBTITLE_BAR_GAP_DP = 8
        private const val NOTICE_FADE_IN_MS = 200L
        private const val NOTICE_FADE_OUT_MS = 300L
        private const val NOTICE_TOTAL_MS = 3000L
        private const val SEEK_TICK_MS = 50L
        private val OK_KEYS = setOf(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER)
        private val NETWORK_ERROR_CODES = setOf(
            PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
        )
    }

    private enum class PanelPage { AUDIO, SUBTITLES, QUALITY }

    private lateinit var binding: ActivityPlayerBinding
    private val noticeView: TextView get() = binding.pickNotice
    private var player: TushflixPlayer? = null
    private lateinit var titleView: TextView
    private lateinit var episodeView: TextView
    private lateinit var offlineView: TextView
    private var loadJob: Job? = null
    private lateinit var loaderView: PlayerLoaderView
    private var releaseJob: Job? = null
    private var stopped = false
    private var rememberedPositionMs: Long? = null
    private var playWhenReadyAtStop: Boolean? = null
    private var waitingForNetwork = false
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var panel: View? = null
    private var panelPage = PanelPage.AUDIO
    private var controllerShown = false
    private val startOverlay = StartOverlay()

    /** A new media or a seek: the slow network measure starts anew (W4.7.14). */
    private var mediaEpoch = 0
    private var tracksChangedAtMs: Long? = null

    /** W4.7.13: the latest stored row of the item, the gate to the next episode and the picks it keeps. */
    private var loadedItem: Item? = null
    /** When the stream URLs of [loadedItem] were fetched; a progress mark later zeroes the row's time. */
    private var urlsFetchedAt = 0L
    private val nextEpisode = NextEpisodeGate()
    private val playerPrefs by lazy { PlayerPrefs(this) }
    private var picks = ViewerPicks()
    private var picksPending = false
    /** A new media waits for its tracks to get the subtitle pick (W4.7.4a). */
    private var textPickPending = false
    private var audioButton: View? = null
    private var subtitlesButton: View? = null
    private var qualityButton: View? = null

    private val seekHold = SeekHold(SystemClock::uptimeMillis) { playerPrefs.seekStepMs }
    private val seekTick = Runnable { applySeek(seekHold.tick()) }
    private lateinit var timeBar: DefaultTimeBar
    /** The target of a counted seek: the bar of the overlay shows it instead of the position. */
    private var barTargetMs: Long? = null
    private val countdown = NextCountdown(SystemClock::uptimeMillis)
    private val countdownTick = Runnable { onCountdownTick() }

    /** Keys whose down was handled here: their repeats and up must not reach the PlayerView. */
    private val eatenKeys = HashSet<Int>()

    /** BACK (W4.7.7): anything visible is hidden at once, playback continues; with nothing visible the player closes. */
    private val backHandler = object : OnBackPressedCallback(true) {
        override fun handleOnBackPressed() {
            // W4.7.13: BACK stops a counting countdown; on the stopped screen it leaves the player.
            when (countdown.state) {
                is CountdownState.Counting -> return stopCountdown()
                is CountdownState.Stopped -> return finish()
                CountdownState.Hidden -> Unit
            }
            // W4.7.11: BACK during the counter drops the seek and closes the counter only.
            if (seekHold.counting) {
                applySeek(seekHold.cancel())
                return
            }
            when (backAction(panel != null, controllerShown, noticeView.visibility == View.VISIBLE)) {
                BackAction.HIDE_ALL -> hideAll()
                BackAction.FINISH -> finish()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE

        binding = ActivityPlayerBinding.inflate(layoutInflater)
        setContentView(binding.root)
        onBackPressedDispatcher.addCallback(this, backHandler)
        setUpController()
        setUpOfflineNotice()
        binding.nextCountdown.onStartClick = { countdown.start()?.let(::startNext) }
        binding.playerView.controllerShowTimeoutMs = CONTROLLER_TIMEOUT_MS

        createPlayer()
        startSource()
    }

    /**
     * singleTop: a start on top of a running player (phone remote) replaces its source. The old player
     * reports its position and is released first, so one player exists at a time.
     */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        player?.pause()
        countdown.reset()
        renderCountdown()
        releasePlayer()
        loadedItem = null
        urlsFetchedAt = 0L
        picks = ViewerPicks()
        picksPending = false
        rememberedPositionMs = null
        playWhenReadyAtStop = null
        waitingForNetwork = false
        offlineView.visibility = View.GONE
        // A stopped screen builds the new player in onStart.
        if (stopped) return
        createPlayer()
        startSource()
    }

    private fun createPlayer() {
        val app = application as TushflixApp
        player = TushflixPlayer(this, app.apiClient, playerPrefs.seekStepMs).apply {
            onError = { error ->
                if (isNetworkError(error)) {
                    waitForNetwork()
                } else {
                    Toast.makeText(
                        applicationContext,
                        getString(R.string.error_playback, error.message ?: error.toString()),
                        Toast.LENGTH_LONG,
                    ).show()
                }
            }
            onStateChange = { state ->
                if (state == TushflixPlayer.State.PLAYING || state == TushflixPlayer.State.PAUSED) {
                    offlineView.fadeVisible(false)
                    waitingForNetwork = false
                }
            }
            onPlaybackComplete = ::playNextEpisode
            onReserveStream = ::tellReserveStream
            initialize()
        }
        binding.playerView.player = player?.getPlayer()
        setUpPills()
    }

    /** The item id already told about its reserve stream on this screen. */
    private var reserveToldFor: Int? = null

    /** Spec M1.1i: one message per film or series and player screen. */
    private fun tellReserveStream(item: TushflixPlayer.PlaybackItem) {
        if (item.itemId == reserveToldFor) return
        reserveToldFor = item.itemId
        Toast.makeText(applicationContext, R.string.player_reserve_stream, Toast.LENGTH_LONG).show()
    }

    /** Starts the source named by the intent: channel stream, trailer or stored item. */
    private fun startSource() {
        val streamUrl = intent.getStringExtra("stream_url")
        if (!streamUrl.isNullOrBlank()) {
            // TV channel or direct stream: play without item details.
            titleView.text = getString(R.string.tv_title)
            holdOverlay()
            player?.play(
                TushflixPlayer.PlaybackItem(itemId = 0, title = getString(R.string.tv_title)),
                StreamUrls(http = streamUrl, hls = streamUrl, hls2 = streamUrl, hls4 = streamUrl),
                playWhenReady = shouldResumeAfterStop(playWhenReadyAtStop),
            )
            return
        }
        val trailerUrl = intent.getStringExtra("trailer_url")
        if (!trailerUrl.isNullOrBlank()) {
            // Trailer mode: no videoId, so TushflixPlayer reports no marktime and writes no history.
            titleView.text = getString(R.string.trailer_button)
            holdOverlay()
            player?.play(
                TushflixPlayer.PlaybackItem(itemId = 0, title = getString(R.string.trailer_button)),
                StreamUrls(http = trailerUrl, hls = trailerUrl, hls2 = trailerUrl, hls4 = trailerUrl),
                startPositionMs = takeRememberedPosition(),
                playWhenReady = shouldResumeAfterStop(playWhenReadyAtStop),
            )
            return
        }
        val itemId = intent.getIntExtra("item_id", 0)
        if (itemId > 0) loadAndPlay(itemId)
    }

    /**
     * Local-first: a stored item fetched within [Ttl.STREAM_URLS] starts playback at once (stream URL
     * tokens expire 24 h after the fetch); an older row waits for the sync. Playback starts once per
     * screen; later stored rows only refresh the title.
     */
    private fun loadAndPlay(itemId: Int) {
        val app = application as TushflixApp
        loadJob?.cancel()
        loadJob = lifecycleScope.launch {
            var started = false
            val synced = collectStoredRow(this, app.localCatalog, app.apiClient, itemId, Ttl.STREAM_URLS) { item, fetchedAt ->
                loadedItem = item
                if (fetchedAt != null && fetchedAt > 0) urlsFetchedAt = fetchedAt
                if (shouldStartPlayback(started, item, fetchedAt, System.currentTimeMillis())) {
                    started = true
                    startPlayback(item)
                } else if (started) {
                    showTitle(item)
                }
            }
            if (synced.isFailure && !started) {
                android.util.Log.e(TAG, "loadAndPlay failed for id=$itemId", synced.exceptionOrNull())
                Toast.makeText(applicationContext, R.string.error_server, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun pickMedia(item: Item): PickedMedia = pickMedia(item, intent.getIntExtra("video_id", 0))

    private fun titleFor(item: Item): String {
        val picked = pickMedia(item)
        return playerTitle(item.title, if (picked.season != null) picked.media?.title else null)
    }

    /** Title plus the muted episode line; the line is hidden for a film. */
    private fun showTitle(item: Item) {
        titleView.text = titleFor(item)
        val picked = pickMedia(item)
        val episode = picked.season
        val media = if (episode != null) picked.media else null
        val line = episodeLine(episode?.number, media?.number, media?.title) { season, number ->
            getString(R.string.episode_info_label, season, number)
        }
        episodeView.text = line.orEmpty()
        episodeView.isVisible = line != null
    }

    private fun startPlayback(item: Item) {
        val picked = pickMedia(item)
        val season = picked.season
        val media = picked.media
        showTitle(item)
        val urls = bestFileUrls(media)

        if (media == null || urls == null) {
            android.util.Log.w(
                TAG,
                "startPlayback: no stream for id=${item.id}, videos=${item.videos?.size}, " +
                    "seasons=${item.seasons?.size}, media=${media != null}, urls=${urls != null}",
            )
            Toast.makeText(applicationContext, R.string.error_server, Toast.LENGTH_LONG).show()
            return
        }

        holdOverlay()
        nextEpisode.started(media.id)
        player?.play(
            TushflixPlayer.PlaybackItem(
                itemId = item.id ?: 0,
                videoId = media.number,
                seasonId = season?.number,
                title = item.title ?: "",
            ),
            urls,
            startPositionMs = resumePositionMs(takeRememberedPosition(), media.watching?.time, media.duration),
            playWhenReady = shouldResumeAfterStop(playWhenReadyAtStop),
        )
    }

    /**
     * W4.7.13: STATE_ENDED of an episode opens the countdown to the next one. The ended media stays in the
     * player under it, and it has already reported its position.
     */
    private fun playNextEpisode() {
        val next = nextEpisode.ended(loadedItem, playerPrefs.nextEpisode, stopped) ?: return
        hideAll()
        holdOverlay()
        countdown.ended(next)
        renderCountdown()
        val target = warmTarget(loadedItem?.id, next.media, urlsFetchedAt, System.currentTimeMillis())
        (application as TushflixApp).playlistWarmer.warm(target, COUNTDOWN_WARM_DELAY_MS)
    }

    /**
     * Starts [next] after the countdown or its button, in the same player. The new video_id goes into the
     * intent, so a later re-create continues with it.
     */
    private fun startNext(next: PickedMedia) {
        val videoId = next.media?.id ?: return
        intent.putExtra("video_id", videoId)
        rememberedPositionMs = null
        playWhenReadyAtStop = null
        renderCountdown()
        // A stopped screen released the player.
        if (player == null) createPlayer() else player?.unload()
        holdOverlay()
        nextEpisode.switching()
        player?.getPlayer()?.let { p ->
            p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().clearOverrides().build()
        }
        picksPending = true
        episodeLine(next.season?.number, next.media.number, null) { season, number ->
            getString(R.string.episode_info_label, season, number)
        }?.let(::showNotice)
        loadAndPlay(intent.getIntExtra("item_id", 0))
    }

    private fun stopCountdown() {
        countdown.stop()
        renderCountdown()
    }

    private fun onCountdownTick() {
        val next = countdown.tick()
        if (next != null) {
            startNext(next)
        } else if (countdown.state is CountdownState.Counting) {
            binding.nextCountdown.setSeconds(countdown.secondsLeft())
            binding.nextCountdown.postDelayed(countdownTick, countdown.msToNextSecond())
        }
    }

    /** One place for what a [CountdownState] does: the view, its timer and the screen lock. */
    private fun renderCountdown() {
        val view = binding.nextCountdown
        view.removeCallbacks(countdownTick)
        val state = countdown.state
        // The PlayerView holds the screen on by itself; the stopped screen lets the TV sleep.
        binding.playerView.keepScreenOn = state !is CountdownState.Stopped
        if (state is CountdownState.Counting) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        when (state) {
            CountdownState.Hidden -> {
                if (view.isVisible) binding.playerView.requestFocus()
                view.hide()
            }
            is CountdownState.Counting -> {
                view.showCounting(nextLabels(state.next), countdown.secondsLeft(), countdown.remainingMs())
                view.postDelayed(countdownTick, countdown.msToNextSecond())
            }
            is CountdownState.Stopped -> view.showStopped(nextLabels(state.next))
        }
    }

    private fun nextLabels(next: PickedMedia): NextLabels {
        val number = next.media?.number ?: 0
        val line = episodeLine(next.season?.number, number, next.media?.title) { season, episode ->
            getString(R.string.episode_info_label, season, episode)
        }
        return NextLabels(splitTitle(loadedItem?.title).first, line.orEmpty(), number)
    }

    /** The picks of the viewer, applied once to the tracks of the next episode. */
    private fun applyPicks(p: Player) {
        if (!picksPending || p.currentTracks.groups.isEmpty()) return
        picksPending = false
        val options = readTrackOptions(p)
        fun apply(pick: TrackTag, rows: List<LabeledOption>, tag: (LabeledOption) -> TrackTag) {
            val row = matchTrack(pick, rows.map(tag))?.let(rows::get) ?: return
            overrideTrack(p, row.group, row.index)
        }
        picks.audio?.let { apply(it, options.audio, ::audioTag) }
        picks.quality?.let { apply(TrackTag(it), options.video) { row -> TrackTag(qualityClass(row.label)) } }
    }

    /** W4.7.4a: the media started with subtitles off; a pick of the viewer turns its track on. */
    private fun applyTextPick(p: Player) {
        if (!textPickPending || p.currentTracks.groups.isEmpty()) return
        textPickPending = false
        val rows = readTrackOptions(p).text
        val row = textTrackIndex(picks.text, rows.map { TrackTag(it.label) })?.let(rows::get) ?: return
        overrideTrack(p, row.group, row.index)
    }

    private fun audioTag(option: LabeledOption): TrackTag {
        val format = option.group.getTrackFormat(option.index)
        return TrackTag(option.label, format.language, format.channelCount)
    }

    private fun disableSubtitles(p: Player) {
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            .build()
    }

    /** W4.7.9: before the first READY of a media only the loader shows; Media3 must not auto-show the controller. */
    private fun holdOverlay() {
        applySeek(seekHold.cancel())
        startOverlay.reset()
        mediaEpoch++
        // W4.7.4a: off before the tracks are known, so the selector never shows a track by itself.
        player?.getPlayer()?.let(::disableSubtitles)
        textPickPending = true
        binding.playerView.controllerAutoShow = false
        binding.playerView.useController = false
    }

    /** First READY of the current media: the overlay follows W4.7.5-W4.7.8 again, hidden until a key shows it. */
    private fun releaseOverlay() {
        if (!startOverlay.markReady()) return
        binding.playerView.useController = true
        binding.playerView.hideController()
        binding.playerView.controllerAutoShow = true
    }

    /** After a re-create the new player starts at the position the stopped one had; read once. */
    private fun takeRememberedPosition(): Long? = rememberedPositionMs.also { rememberedPositionMs = null }

    /** The title (local name, episode) sits in the controller top scrim; the listener tracks the overlay for BACK. */
    private fun setUpController() {
        titleView = binding.playerView.findViewById(R.id.player_title)
        episodeView = binding.playerView.findViewById(R.id.player_episode)
        val durationView = binding.playerView.findViewById<TextView>(R.id.exo_duration)
        val controller = binding.playerView.findViewById<PlayerControlView>(androidx.media3.ui.R.id.exo_controller)
        // W4.7.1a: the animation of media3 moves the time bar; the app fades the alpha itself.
        binding.playerView.setControllerAnimationEnabled(false)
        // Runs after each position update of the controller: the right label shows the remaining time.
        timeBar = binding.playerView.findViewById(R.id.exo_progress)
        controller.setProgressUpdateListener { position, _ ->
            val duration = player?.getPlayer()?.duration ?: C.TIME_UNSET
            durationView.text = remainingTimeLabel(position, duration)
            // The controller has just set the position of the bar.
            barTargetMs?.let(timeBar::setPosition)
        }
        binding.playerView.setControllerVisibilityListener(
            PlayerView.ControllerVisibilityListener { visibility ->
                val shown = visibility == View.VISIBLE
                if (!shown) {
                    controller.animate().cancel()
                    controller.alpha = 1f
                } else if (!controllerShown) {
                    controller.alpha = 0f
                    controller.animate().alpha(1f).setDuration(CONTROLLER_FADE_IN_MS).start()
                }
                controllerShown = shown
                placeSubtitles()
            },
        )
        controllerShown = binding.playerView.isControllerFullyVisible
        loaderView = binding.playerView.findViewById(androidx.media3.ui.R.id.exo_buffering)
        loaderView.playbackStarted = startOverlay::allowed
    }

    /** W4.7.4b: over the open overlay the subtitles stand above the time bar row; else at their own place. */
    private fun placeSubtitles() {
        val subtitles = binding.playerView.subtitleView ?: return
        // The whole layer moves: a cue with its own line ignores the bottom padding of the view.
        if (!controllerShown) {
            subtitles.translationY = 0f
            return
        }
        // The overlay may not be laid out yet; it can also go before the layout pass.
        binding.playerView.doOnPreDraw {
            if (!controllerShown) return@doOnPreDraw
            val location = IntArray(2)
            subtitles.getLocationInWindow(location)
            val restingTop = location[1] - subtitles.translationY.toInt()
            timeBar.getLocationInWindow(location)
            subtitles.translationY =
                subtitleShift(restingTop, subtitles.height, location[1], dp(SUBTITLE_BAR_GAP_DP)).toFloat()
        }
    }

    /** Animates the loader only while the player buffers and the activity is started; else pauses it. */
    private fun syncLoader() {
        val run = loaderRuns(player?.getPlayer()?.playbackState ?: Player.STATE_IDLE, !stopped, startOverlay.allowed())
        val can = loaderView.can
        if (!run) can.pauseAnimation() else if (!can.isAnimating) can.playAnimation()
    }

    /** Null while no media is open. */
    private fun slowSample(): NetworkSlowSample? = player?.getPlayer()?.takeIf { it.mediaItemCount > 0 }?.networkSlowSample(
        SystemClock.elapsedRealtime(), startOverlay.allowed(), waitingForNetwork, countdown.active, mediaEpoch, tracksChangedAtMs,
    )

    /** Small centered text shown while the player waits for the network; always on top of the video. */
    private fun setUpOfflineNotice() {
        offlineView = TextView(this).apply {
            setTextColor(ContextCompat.getColor(context, R.color.tushflix_text))
            textSize = 20f
            setText(R.string.player_waiting_network)
            visibility = View.GONE
        }
        binding.playerView.overlayFrameLayout?.addView(
            offlineView,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER,
            ),
        )
    }

    private fun isNetworkError(error: Exception): Boolean =
        error is PlaybackException && error.errorCode in NETWORK_ERROR_CODES

    /** A network error keeps the screen: the text shows, the callback re-prepares when the network returns. */
    private fun waitForNetwork() {
        rememberedPositionMs = player?.getPlayer()?.currentPosition ?: rememberedPositionMs
        waitingForNetwork = true
        offlineView.fadeVisible(true)
    }

    private fun retryAfterNetworkReturns() {
        if (!waitingForNetwork) return
        val exo = player?.getPlayer() ?: return
        waitingForNetwork = false
        offlineView.fadeVisible(false)
        exo.prepare()
        rememberedPositionMs?.let { exo.seekTo(it) }
        rememberedPositionMs = null
        exo.playWhenReady = true
    }

    private fun registerNetworkCallback() {
        if (networkCallback != null) return
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                runOnUiThread { retryAfterNetworkReturns() }
            }
        }
        applicationContext.getSystemService(ConnectivityManager::class.java)?.watchNetworks(callback)
        networkCallback = callback
    }

    private fun unregisterNetworkCallback() {
        val callback = networkCallback ?: return
        networkCallback = null
        applicationContext.getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(callback)
    }

    override fun onStart() {
        super.onStart()
        releaseJob?.cancel()
        releaseJob = null
        registerNetworkCallback()
        HomeChannelsSync.videoOnScreen = true
        binding.networkSlowSign.start(::slowSample)
        if (!stopped) return
        stopped = false
        syncLoader()
        // The stopped screen starts nothing; its button builds the player.
        if (countdown.active) return
        if (player == null) {
            createPlayer()
            startSource()
        } else {
            player?.acquireAudioFocus()
            if (shouldResumeAfterStop(playWhenReadyAtStop)) player?.resume()
        }
    }

    /** Pauses and saves the position; the player is released at once on finish, else after 60 s stopped. */
    override fun onStop() {
        stopped = true
        // A stopped screen may never get the key up: the pending seek is dropped.
        eatenKeys.clear()
        applySeek(seekHold.cancel())
        HomeChannelsSync.videoOnScreen = false
        syncLoader()
        binding.networkSlowSign.stop()
        unregisterNetworkCallback()
        stopCountdown()
        // The next episode has not reached the player yet: a stopped screen starts nothing, onStart builds anew.
        val betweenEpisodes = nextEpisode.advanced && player?.getPlayer()?.mediaItemCount == 0
        player?.let { current ->
            rememberedPositionMs = current.getPlayer()?.currentPosition ?: rememberedPositionMs
            playWhenReadyAtStop = current.getPlayer()?.playWhenReady ?: playWhenReadyAtStop
            current.pause()
            HomeChannelsSync.afterWatching(application as TushflixApp)
            current.releaseAudioFocus()
            if (shouldRelease(0, isFinishing)) {
                releasePlayer()
            } else {
                releaseJob?.cancel()
                releaseJob = lifecycleScope.launch {
                    delay(RELEASE_DELAY_MS)
                    if (shouldRelease(RELEASE_DELAY_MS, false)) releasePlayer()
                }
            }
        }
        // Under the stopped countdown screen the ended media is covered: it is unloaded with the player.
        if (betweenEpisodes || countdown.active) {
            rememberedPositionMs = null
            playWhenReadyAtStop = null
            releasePlayer()
        }
        super.onStop()
    }

    private fun releasePlayer() {
        loadJob?.cancel()
        loadJob = null
        applySeek(seekHold.cancel())
        closeTrackPanel()
        player?.release()
        player = null
        nextEpisode.reset()
        binding.playerView.player = null
        syncLoader()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean = onPlayerKey(event) || super.dispatchKeyEvent(event)

    /**
     * W4.7.11: LEFT/RIGHT seek while the overlay is hidden or the time bar has the focus; the media keys
     * seek with any focus. Nothing before the first READY or with the track panel. OK follows [okAction].
     */
    private fun onPlayerKey(event: KeyEvent): Boolean {
        val code = event.keyCode
        if (countdown.active) return onCountdownKey(event)
        val direction = when (code) {
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_MEDIA_REWIND -> SEEK_BACK
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> SEEK_FORWARD
            else -> null
        }
        if (event.action == KeyEvent.ACTION_UP) {
            if (!eatenKeys.remove(code)) return false
            if (direction != null) applySeek(if (event.isCanceled) seekHold.cancel() else seekHold.release(direction))
            return true
        }
        if (event.action != KeyEvent.ACTION_DOWN) return false
        if (event.repeatCount > 0) {
            if (code !in eatenKeys) return false
            applySeek(seekHold.repeat())
            return true
        }
        eatenKeys.remove(code)
        val handled = when {
            direction != null -> startSeek(code, direction)
            code in OK_KEYS -> onOk()
            else -> false
        }
        if (handled) eatenKeys.add(code)
        return handled
    }

    /**
     * W4.7.13: the countdown takes every key but the system ones, with its repeats and up, so nothing
     * reaches the PlayerView under it.
     */
    private fun onCountdownKey(event: KeyEvent): Boolean {
        val code = event.keyCode
        if (event.action == KeyEvent.ACTION_UP) return eatenKeys.remove(code) || countdown.consumes(backKeyCode(code))
        if (event.repeatCount > 0 && code in eatenKeys) return true
        eatenKeys.remove(code)
        if (!countdown.consumes(backKeyCode(code))) return false
        if (event.action != KeyEvent.ACTION_DOWN || event.repeatCount > 0) return true
        eatenKeys.add(code)
        when (countdown.press(backKeyCode(code))) {
            CountdownKey.STOPPED -> renderCountdown()
            CountdownKey.START -> countdown.start()?.let(::startNext)
            CountdownKey.EAT, CountdownKey.PASS -> Unit
        }
        return true
    }

    private fun startSeek(code: Int, direction: Int): Boolean {
        if (!startOverlay.allowed() || panel != null) return false
        val mediaKey = code == KeyEvent.KEYCODE_MEDIA_REWIND || code == KeyEvent.KEYCODE_MEDIA_FAST_FORWARD
        if (!mediaKey && controllerShown && !timeBar.isFocused) return false
        val exo = player?.getPlayer() ?: return false
        val status = seekHold.press(direction, exo.currentPosition, exo.duration)
        if (status.state == SeekState.IDLE) return false
        // An open overlay stays for the seek: this restarts its auto-hide.
        if (controllerShown) binding.playerView.showController()
        applySeek(status)
        return true
    }

    private fun onOk(): Boolean {
        when (okAction(startOverlay.allowed(), seekHold.counting, panel != null, controllerShown)) {
            OkAction.PASS -> return false
            OkAction.COMMIT_SEEK -> {
                if (controllerShown) binding.playerView.showController()
                applySeek(seekHold.commit())
            }
            OkAction.TOGGLE -> {
                val exo = player?.getPlayer() ?: return false
                Util.handlePlayPauseButtonAction(exo)
                binding.playerView.showController()
                binding.playerView.findViewById<View>(androidx.media3.ui.R.id.exo_play_pause).requestFocus()
            }
        }
        return true
    }

    /** One place for what a [SeekStatus] does: the counter, its timer and the single seek. */
    private fun applySeek(status: SeekStatus) {
        val counter = binding.seekCounter
        counter.removeCallbacks(seekTick)
        when (status.state) {
            SeekState.COUNTING -> {
                counter.show(status, controllerShown)
                barTargetMs = status.targetMs
                timeBar.setPosition(status.targetMs)
                counter.postDelayed(seekTick, SEEK_TICK_MS)
            }
            SeekState.COMMIT -> {
                // Offline: the retry seeks to the remembered position.
                if (waitingForNetwork) rememberedPositionMs = status.targetMs
                barTargetMs = null
                player?.seekTo(status.targetMs)
                counter.bind(status, controllerShown)
                counter.hide()
            }
            SeekState.IDLE -> {
                // A dropped seek: the bar goes back to the position.
                if (barTargetMs != null) {
                    barTargetMs = null
                    player?.getPlayer()?.let { timeBar.setPosition(it.currentPosition) }
                }
                counter.hide()
            }
        }
    }

    /** MENU (W4.7.7) toggles the overlay. */
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_MENU) {
            if (!startOverlay.allowed()) return true
            if (controllerShown) binding.playerView.hideController() else binding.playerView.showController()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    /**
     * Track buttons of row B (W4.7.2): audio, subtitles and quality, each a SECONDARY Pill with an icon and a
     * short value. A press opens the panel page of that kind; values refresh when the tracks change.
     */
    private fun setUpPills() {
        val p = player?.getPlayer() ?: return
        val container = binding.playerView.findViewById<ViewGroup>(R.id.track_buttons) ?: return
        container.removeAllViews()
        audioButton = addTrackButton(container, PanelPage.AUDIO)
        subtitlesButton = addTrackButton(container, PanelPage.SUBTITLES)
        qualityButton = addTrackButton(container, PanelPage.QUALITY)
        p.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) releaseOverlay()
                syncLoader()
                binding.networkSlowSign.sampleNow()
            }
            override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
                if (reason == Player.DISCONTINUITY_REASON_SEEK) mediaEpoch++
            }
            override fun onTracksChanged(tracks: Tracks) {
                applyPicks(p)
                applyTextPick(p)
                refreshPills()
            }
            override fun onTrackSelectionParametersChanged(parameters: androidx.media3.common.TrackSelectionParameters) {
                tracksChangedAtMs = SystemClock.elapsedRealtime()
                refreshPills()
            }
        })
        refreshPills()
        syncLoader()
    }

    private fun addTrackButton(container: ViewGroup, page: PanelPage): View {
        val view = Pill().create(container)
        view.minimumHeight = dp(TRACK_BUTTON_HEIGHT_DP)
        // One width for every label: the row keeps its geometry.
        view.layoutParams.width = dp(TRACK_BUTTON_WIDTH_DP)
        view.nextFocusUpId = R.id.exo_progress
        view.setOnClickListener { openTrackPanel(page) }
        container.addView(view)
        return view
    }

    private fun refreshPills() {
        val p = player?.getPlayer() ?: return
        val off = getString(R.string.settings_off)
        val auto = getString(R.string.player_auto)
        val options = readTrackOptions(p)
        val values = options.currentValues(off, auto)
        val known = p.currentTracks.groups.isNotEmpty()
        val pill = Pill()
        fun bindButton(view: View?, key: String, icon: Int, label: String, selected: Boolean = false, muted: Boolean = false) {
            view ?: return
            pill.bind(view, pillModel(key, icon, trackButtonLabel(known, label), selected, muted))
        }
        bindButton(audioButton, "audio", R.drawable.ic_track_audio, shortAudioLabel(values.audio))
        val subtitleLabel = shortSubtitleLabel(
            values.subtitles, getString(R.string.player_subtitle_forced), getString(R.string.player_subtitle_forced_short),
        )
        val textOn = !options.textOff
        val subtitleIcon = if (textOn) R.drawable.ic_track_subtitles else R.drawable.ic_track_subtitles_off
        bindButton(subtitlesButton, "subtitles", subtitleIcon, subtitleLabel, selected = textOn, muted = !textOn)
        bindButton(qualityButton, "quality", R.drawable.ic_track_quality, shortQualityLabel(values.quality))
    }

    private fun pillModel(key: String, icon: Int, label: String, selected: Boolean, muted: Boolean) =
        PillModel(key, iconRes = icon, label = label, style = PillStyle.SECONDARY, selected = selected, muted = muted, fitText = true)

    /** Opens the page of the pressed button. The overlay stays until a pick or BACK (W4.7.8). */
    private fun openTrackPanel(page: PanelPage) {
        val p = player?.getPlayer() ?: return
        if (panel != null) return
        val view = layoutInflater.inflate(R.layout.player_tracks_panel, null)
        addContentView(
            view,
            FrameLayout.LayoutParams(dp(PANEL_WIDTH_DP), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END),
        )
        panel = view
        panelPage = page
        binding.playerView.controllerShowTimeoutMs = 0
        populatePanel(view, p)
    }

    private fun closeTrackPanel() {
        val view = panel ?: return
        (view.parent as? ViewGroup)?.removeView(view)
        panel = null
        binding.playerView.controllerShowTimeoutMs = CONTROLLER_TIMEOUT_MS
        binding.playerView.requestFocus()
    }

    /** BACK with anything visible: panel, controller and notice go away together; playback continues. */
    private fun hideAll() {
        closeTrackPanel()
        binding.playerView.hideController()
        noticeView.removeCallbacks(fadeOutNotice)
        noticeView.animate().cancel()
        noticeView.visibility = View.GONE
    }

    /** A pick (W4.7.6): the selection is applied; close the panel, hide the controls, show the notice. */
    private fun finishPick(kind: TrackKind, label: String) {
        closeTrackPanel()
        binding.playerView.hideController()
        val format = getString(
            when (kind) {
                TrackKind.AUDIO -> R.string.player_notice_audio
                TrackKind.TEXT -> R.string.player_notice_subtitles
                TrackKind.VIDEO -> R.string.player_notice_quality
            },
        )
        showNotice(pickNotice(format, label, getString(R.string.settings_off)))
    }

    /** Notice top-right: fade in 200 ms, hold, fade out 300 ms, 3000 ms in total; a new pick restarts it. */
    private fun showNotice(text: String) {
        val view = noticeView
        view.removeCallbacks(fadeOutNotice)
        view.animate().cancel()
        view.text = text
        view.alpha = 0f
        view.visibility = View.VISIBLE
        view.animate().alpha(1f).setDuration(NOTICE_FADE_IN_MS).start()
        view.postDelayed(fadeOutNotice, NOTICE_TOTAL_MS - NOTICE_FADE_OUT_MS)
    }

    private val fadeOutNotice = Runnable {
        noticeView.animate().alpha(0f).setDuration(NOTICE_FADE_OUT_MS)
            .withEndAction { noticeView.visibility = View.GONE }
            .start()
    }

    private class VideoOption(
        val width: Int,
        val height: Int,
        val bitrate: Int,
        val isHdr: Boolean,
        val group: Tracks.Group,
        val index: Int,
    )

    private class AudioOption(
        val group: Tracks.Group,
        val index: Int,
        val base: String,
        val channels: Int,
        val codec: String,
    )

    /** One selectable track with its row label and selection state. */
    private class LabeledOption(val group: Tracks.Group, val index: Int, val label: String, val selected: Boolean)

    /** Video classes, audio tracks and subtitle tracks of the current tracks, labelled for the panel and the pills. */
    private class TrackOptions(
        val video: List<LabeledOption>,
        val audio: List<LabeledOption>,
        val text: List<LabeledOption>,
        val videoOverridden: Boolean,
        val textOff: Boolean,
    ) {
        fun currentValues(offWord: String, autoWord: String): PillValues = pillValues(
            audio.firstOrNull { it.selected }?.label,
            text.firstOrNull { it.selected }?.label,
            if (videoOverridden) video.firstOrNull { it.selected }?.label else null,
            offWord,
            autoWord,
        )
    }

    /** The one source of labels and selection for the track panel rows and the control pills. */
    private fun readTrackOptions(p: Player): TrackOptions {
        val tracks = p.currentTracks
        val params = p.trackSelectionParameters
        val videoOverridden = params.overrides.values.any { it.type == C.TRACK_TYPE_VIDEO }

        val videoOptions = tracks.groups
            .filter { it.type == C.TRACK_TYPE_VIDEO }
            .flatMap { group ->
                (0 until group.length)
                    .filter { group.isTrackSupported(it) }
                    .filter { (group.getTrackFormat(it).roleFlags and C.ROLE_FLAG_TRICK_PLAY) == 0 }
                    .map { index ->
                        val format = group.getTrackFormat(index)
                        val bitrate = format.bitrate.takeIf { it > 0 } ?: 0
                        VideoOption(format.width, format.height, bitrate, isHdr(format.colorInfo), group, index)
                    }
            }
            .filter { it.height > 0 }
            .distinctBy { Triple(videoClassLabel(it.width, it.height), it.isHdr, it.bitrate) }
            .sortedWith(compareByDescending<VideoOption> { it.width }.thenByDescending { it.height }.thenByDescending { it.bitrate })
        val seenLabels = HashSet<String>()
        val video = videoOptions.map { option ->
            val selected = params.overrides[option.group.mediaTrackGroup]?.trackIndices?.contains(option.index) == true
            var label = trackLabel(TrackKind.VIDEO, option.height, null, null, null, option.isHdr, option.width)
            if (!seenLabels.add(label) && option.bitrate > 0) label += " \u00B7 ${option.bitrate / 1000} kbps"
            LabeledOption(option.group, option.index, label, selected)
        }

        val audioOptions = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }.flatMap { group ->
            (0 until group.length).filter { group.isTrackSupported(it) }.map { index ->
                val format = group.getTrackFormat(index)
                AudioOption(
                    group,
                    index,
                    listAudioLabel(trackLabel(TrackKind.AUDIO, null, format.label, format.language, null, false)),
                    format.channelCount,
                    codecShortName(format.sampleMimeType),
                )
            }
        }
        val audioLabels = audioRowLabels(audioOptions.map { Triple(it.base, it.channels, it.codec) })
        val audio = ArrayList<LabeledOption>()
        audioOptions.forEachIndexed { n, option ->
            val label = audioLabels[n] ?: return@forEachIndexed
            audio.add(
                LabeledOption(option.group, option.index, label.ifBlank { (audio.size + 1).toString() }, isSelected(option.group, option.index, params)),
            )
        }

        val textGroups = tracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }
        val textOff = params.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT) ||
            textGroups.none { group -> (0 until group.length).any { isSelected(group, it, params) } }
        class TextOption(val group: Tracks.Group, val index: Int, val language: String?, val rawLabel: String?, val forced: Boolean)
        val textOptions = textGroups.flatMap { group ->
            (0 until group.length).filter { group.isTrackSupported(it) }.map { index ->
                val format = group.getTrackFormat(index)
                TextOption(group, index, format.language, format.label, (format.selectionFlags and C.SELECTION_FLAG_FORCED) != 0)
            }
        }
        val langNames = parseSubtitleLangNames(resources.getStringArray(R.array.subtitle_lang_names))
        val forcedWord = getString(R.string.player_subtitle_forced)
        val textLabels = numberDuplicates(
            textOptions.map { subtitleLabel(it.language, it.rawLabel, it.forced, langNames, forcedWord) },
        )
        val text = textOptions.mapIndexed { n, option ->
            LabeledOption(
                option.group,
                option.index,
                textLabels[n].ifBlank { (n + 1).toString() },
                !textOff && isSelected(option.group, option.index, params),
            )
        }
        return TrackOptions(video, audio, text, videoOverridden, textOff)
    }

    /**
     * Fills the panel with the page of [panelPage] (W4.7.6): its header and its rows only. Audio page: the audio
     * tracks. Subtitles page: Off and the subtitle tracks. Quality page: Auto and the video classes.
     * Focus goes to the selected row, else to the first one.
     */
    private fun populatePanel(root: View, p: Player) {
        val options = readTrackOptions(p)
        val container = root.findViewById<LinearLayout>(R.id.tracks_rows).apply { removeAllViews() }
        root.findViewById<TextView>(R.id.tracks_title).setText(
            when (panelPage) {
                PanelPage.AUDIO -> R.string.player_audio
                PanelPage.SUBTITLES -> R.string.filter_subtitles_title
                PanelPage.QUALITY -> R.string.filter_quality_title
            },
        )
        var firstRow: View? = null
        var selectedRow: View? = null

        fun addRow(kind: TrackKind, label: String, selected: Boolean, onSelect: () -> Unit) {
            val row = trackRow(container, label, selected) {
                onSelect()
                finishPick(kind, label)
            }
            container.addView(row)
            if (firstRow == null) firstRow = row
            if (selected && selectedRow == null) selectedRow = row
        }

        when (panelPage) {
            PanelPage.AUDIO -> options.audio.forEach { option ->
                addRow(TrackKind.AUDIO, option.label, option.selected) {
                    picks = picks.copy(audio = audioTag(option))
                    overrideTrack(p, option.group, option.index)
                }
            }
            PanelPage.SUBTITLES -> {
                addRow(TrackKind.TEXT, getString(R.string.settings_off), options.textOff) {
                    picks = picks.copy(text = TextPick(null))
                    disableSubtitles(p)
                }
                options.text.forEach { option ->
                    addRow(TrackKind.TEXT, option.label, option.selected) {
                        picks = picks.copy(text = TextPick(option.label))
                        overrideTrack(p, option.group, option.index)
                    }
                }
            }
            PanelPage.QUALITY -> {
                addRow(TrackKind.VIDEO, getString(R.string.player_auto), !options.videoOverridden) {
                    picks = picks.copy(quality = null)
                    p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
                        .clearOverridesOfType(C.TRACK_TYPE_VIDEO)
                        .build()
                }
                options.video.forEach { option ->
                    addRow(TrackKind.VIDEO, option.label, option.selected) {
                        picks = picks.copy(quality = qualityClass(option.label))
                        overrideTrack(p, option.group, option.index)
                    }
                }
            }
        }
        keepFocusInRows(container)
        (selectedRow ?: firstRow)?.requestFocus()
    }

    /** The D-pad stays in the open panel: a press past an end row or to a side keeps the focused row. */
    private fun keepFocusInRows(rows: ViewGroup) {
        for (index in 0 until rows.childCount) {
            val row = rows.getChildAt(index)
            if (row.id == View.NO_ID) row.id = View.generateViewId()
            row.nextFocusLeftId = row.id
            row.nextFocusRightId = row.id
            if (index == 0) row.nextFocusUpId = row.id
            if (index == rows.childCount - 1) row.nextFocusDownId = row.id
        }
    }

    /** Applies one track of [group] as the override for its type; re-enables the type when it was disabled. */
    private fun overrideTrack(p: Player, group: Tracks.Group, index: Int) {
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(group.type, false)
            .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, index))
            .build()
    }

    /** A pending override wins over the player's own selection, which updates after the next tracks change. */
    private fun isSelected(group: Tracks.Group, index: Int, params: androidx.media3.common.TrackSelectionParameters): Boolean {
        val override = params.overrides[group.mediaTrackGroup]
        if (override != null) return override.trackIndices.contains(index)
        if (params.overrides.values.any { it.type == group.type }) return false
        return group.isTrackSelected(index)
    }

    private fun isHdr(colorInfo: androidx.media3.common.ColorInfo?): Boolean {
        val transfer = colorInfo?.colorTransfer
        return transfer == C.COLOR_TRANSFER_ST2084 || transfer == C.COLOR_TRANSFER_HLG
    }

    /** List row with a check on the right when [selected]. */
    private fun trackRow(parent: ViewGroup, label: String, selected: Boolean, onClick: () -> Unit): View {
        val component = ListRow()
        return component.create(parent).also {
            component.bind(it, trackRowModel(label, selected, null))
            it.setOnClickListener { onClick() }
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        noticeView.removeCallbacks(fadeOutNotice)
        noticeView.animate().cancel()
        binding.nextCountdown.removeCallbacks(countdownTick)
        releasePlayer()
        super.onDestroy()
    }
}

/**
 * Vertical translation of the subtitle view, in px, that puts its bottom [gap] above [barTop]; 0 or negative.
 * [viewTop] is the top without a translation. The view ends where the picture ends, which can be above the bar.
 */
internal fun subtitleShift(viewTop: Int, viewHeight: Int, barTop: Int, gap: Int): Int {
    if (viewHeight <= 0) return 0
    return (barTop - gap - (viewTop + viewHeight)).coerceAtMost(0)
}

internal enum class TrackKind { VIDEO, AUDIO, TEXT }

/** Value of the quality entry row: the selected class label, or [autoWord] when no video override is set. */
internal fun qualitySummary(override: String?, autoWord: String): String =
    if (override.isNullOrBlank()) autoWord else override

/** Current audio, subtitles and quality values shown by the panel entry rows and the controller pills. */
internal class PillValues(val audio: String, val subtitles: String, val quality: String)

/** Audio label as is (blank when unknown), subtitles [offWord] when none is selected, quality [autoWord] without an override. */
internal fun pillValues(audio: String?, subtitle: String?, qualityOverride: String?, offWord: String, autoWord: String): PillValues =
    PillValues(
        audio.orEmpty(),
        subtitle?.takeIf { it.isNotBlank() } ?: offWord,
        qualitySummary(qualityOverride, autoWord),
    )

/** Notice text of a pick: [format] with the picked [label], or [offWord] when the label is blank. */
internal fun pickNotice(format: String, label: String, offWord: String): String =
    String.format(Locale.ROOT, format, label.ifBlank { offWord })

/**
 * Row label for one track. Video: "<height>p" plus " HDR". Audio and text: the
 * track label, else the capitalized language name; audio adds ", 5.1" for 6
 * channels. Blank result means the track has nothing to show.
 */
internal fun trackLabel(
    kind: TrackKind,
    height: Int?,
    label: String?,
    language: String?,
    channels: Int?,
    isHdr: Boolean,
    width: Int? = null,
): String {
    if (kind == TrackKind.VIDEO) {
        if (height == null || height <= 0) return ""
        val name = videoClassLabel(width ?: 0, height)
        return if (isHdr) "$name HDR" else name
    }
    val base = label?.takeIf { it.isNotBlank() } ?: languageName(language)
    if (base.isBlank()) return ""
    return if (kind == TrackKind.AUDIO && channels == 6) "$base, 5.1" else base
}

/**
 * Standard class from the width (letterboxed streams have a smaller height, 4:3 streams of 1080p are
 * about 1380-1490 wide): 2160p, 1080p, 720p, 480p, else "<height>p".
 */
internal fun videoClassLabel(width: Int, height: Int): String = when {
    width >= 3200 -> "2160p"
    width >= 1300 -> "1080p"
    width >= 1200 -> "720p"
    width >= 600 -> "480p"
    else -> "${height}p"
}

/** Short codec name from an audio MIME type. */
internal fun codecShortName(mime: String?): String = when (mime) {
    null -> ""
    "audio/mp4a-latm" -> "AAC"
    "audio/ac3" -> "AC3"
    "audio/eac3", "audio/eac3-joc" -> "EAC3"
    "audio/vnd.dts", "audio/vnd.dts.hd" -> "DTS"
    else -> mime.substringAfter('/').uppercase(Locale.ROOT)
}

internal fun channelLayout(channels: Int): String = when (channels) {
    1 -> "1.0"
    2 -> "2.0"
    6 -> "5.1"
    8 -> "7.1"
    else -> if (channels > 0) "${channels}.0" else ""
}

/**
 * Audio row labels from (base label, channels, codec). Same triple twice: the later row is null (hidden).
 * A unique base keeps the base (plus ", 5.1" for 6 channels). Colliding bases get " <layout> <codec>".
 */
internal fun audioRowLabels(entries: List<Triple<String, Int, String>>): List<String?> {
    val seen = HashSet<Triple<String, Int, String>>()
    val kept = entries.map { seen.add(it) }
    val baseCount = entries.filterIndexed { i, _ -> kept[i] }.groupingBy { it.first }.eachCount()
    return entries.mapIndexed { i, (base, channels, codec) ->
        when {
            !kept[i] -> null
            (baseCount[base] ?: 0) > 1 ->
                listOf(base, channelLayout(channels), codec).filter { it.isNotBlank() }.joinToString(" ")
            channels == 6 && base.isNotBlank() -> "$base, 5.1"
            else -> base
        }
    }
}

/** Parses "code,code=Name" items into a code -> name map (codes lower-case). */
internal fun parseSubtitleLangNames(items: Array<String>): Map<String, String> {
    val map = HashMap<String, String>()
    for (item in items) {
        val name = item.substringAfter('=', "")
        if (name.isBlank()) continue
        item.substringBefore('=').split(',').map { it.trim().lowercase(Locale.ROOT) }.filter { it.isNotEmpty() }
            .forEach { map[it] = name }
    }
    return map
}

private val LEADING_CODE = Regex("^([A-Za-z]{2,3})\\b")

/**
 * Subtitle row label: the language name from [names] (ISO 639 code from [language], else the leading
 * 2-3 letter token of [rawLabel]), plus " ([forcedWord])" for forced tracks. Unknown code: upper-case
 * code. No code: [rawLabel].
 */
internal fun subtitleLabel(
    language: String?,
    rawLabel: String?,
    forced: Boolean,
    names: Map<String, String>,
    forcedWord: String,
): String {
    val fromLanguage = language?.substringBefore('-')?.lowercase(Locale.ROOT)?.takeIf { it.isNotBlank() && it != "und" }
    val code = fromLanguage ?: rawLabel?.let { LEADING_CODE.find(it.trim())?.groupValues?.get(1)?.lowercase(Locale.ROOT) }
    val base = when {
        code != null -> names[code] ?: code.uppercase(Locale.ROOT)
        else -> rawLabel?.trim().orEmpty()
    }
    val isForced = forced || rawLabel?.contains("forced", ignoreCase = true) == true
    return if (isForced && base.isNotEmpty()) "$base ($forcedWord)" else base
}

/** Second and later equal labels get " 2", " 3" in list order. */
internal fun numberDuplicates(labels: List<String>): List<String> {
    val seen = HashMap<String, Int>()
    return labels.map { label ->
        val n = (seen[label] ?: 0) + 1
        seen[label] = n
        if (n == 1) label else "$label $n"
    }
}

private fun languageName(language: String?): String {
    if (language.isNullOrBlank() || language == "und") return ""
    val locale = Locale.getDefault()
    return Locale(language).getDisplayLanguage(locale).replaceFirstChar { it.titlecase(locale) }
}

/**
 * Playback starts once per screen, from an item whose stream URLs are still valid: the row was
 * fetched within [Ttl.STREAM_URLS]. Later rows never re-prepare the player.
 */
internal fun shouldStartPlayback(started: Boolean, item: Item?, fetchedAt: Long?, now: Long): Boolean =
    !started && item != null && !isStale(fetchedAt, now, Ttl.STREAM_URLS)

/** The media to play and the season that holds it; [season] is null for a film. */
internal data class PickedMedia(val media: Episode?, val season: Season?)

/**
 * Picks by [videoId]: film videos first, then the episodes of every season. No match: the first video,
 * else the serial start episode ([pickStartPosition]).
 */
internal fun pickMedia(item: Item, videoId: Int): PickedMedia {
    if (videoId > 0) {
        item.videos?.firstOrNull { it.id == videoId }?.let { return PickedMedia(it, null) }
        item.seasons?.forEach { season ->
            season.episodes?.firstOrNull { it.id == videoId }?.let { return PickedMedia(it, season) }
        }
    }
    item.videos?.firstOrNull()?.let { return PickedMedia(it, null) }
    val seasons = item.seasons.orEmpty()
    val (seasonIndex, episodeIndex) = pickStartPosition(seasons.map { s -> s.episodes.orEmpty().map { it.isWatched() } })
    val season = seasons.getOrNull(seasonIndex)
    return PickedMedia(season?.episodes?.getOrNull(episodeIndex), season)
}

/** Start position: a remembered one wins; else the server mark when 10 s <= mark < duration - 120 s. */
internal fun resumePositionMs(remembered: Long?, watchTimeSec: Int?, durationSec: Long?): Long? {
    if (remembered != null) return remembered
    if (watchTimeSec == null || durationSec == null) return null
    return if (watchTimeSec >= 10 && watchTimeSec < durationSec - 120) watchTimeSec * 1000L else null
}

/** Overlay title: local name, plus the episode title when the item is a series. */
internal fun playerTitle(itemTitle: String?, episodeTitle: String?): String {
    val name = splitTitle(itemTitle).first
    val episode = episodeTitle?.takeIf { it.isNotBlank() } ?: return name
    return if (name.isBlank()) episode else "$name - $episode"
}