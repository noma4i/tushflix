package pub.tushflix.ui

import android.content.pm.ActivityInfo
import android.net.ConnectivityManager
import android.net.Network
import android.os.Bundle
import android.graphics.Typeface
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
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import pub.tushflix.R
import pub.tushflix.TushflixApp
import pub.tushflix.data.Ttl
import pub.tushflix.data.isStale
import pub.tushflix.databinding.ActivityPlayerBinding
import pub.tushflix.model.Episode
import pub.tushflix.model.Item
import pub.tushflix.model.StreamUrls
import pub.tushflix.player.RELEASE_DELAY_MS
import pub.tushflix.player.TushflixPlayer
import pub.tushflix.player.shouldRelease

/**
 * Fullscreen player (singleTop, excludeFromRecents, sensorLandscape).
 * Media3 PlayerView provides controls. Movie: plays item.videos[0].
 * Series: first season, first episode, or the video_id extra.
 */
@OptIn(UnstableApi::class)
class PlayerActivity : FragmentActivity() {

    companion object {
        private const val TAG = "TushflixPlayer"
        private const val PANEL_WIDTH_DP = 480
        private const val TRACK_ROW_GAP_DP = 6
        private const val ROW_HEIGHT_DP = 52
        private const val CHECK_MARK = "\u2713"
        private const val CHEVRON = "\u203A"
        private const val KEY_QUALITY_ENTRY = "quality"
        private const val KEY_SUBTITLES_ENTRY = "subtitles"
        private const val CONTROLLER_TIMEOUT_MS = 5000
        private const val NOTICE_FADE_IN_MS = 200L
        private const val NOTICE_FADE_OUT_MS = 300L
        private const val NOTICE_TOTAL_MS = 3000L
        private val NETWORK_ERROR_CODES = setOf(
            PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
        )
    }

    private enum class PanelPage { MAIN, SUBTITLES, QUALITY }

    private lateinit var binding: ActivityPlayerBinding
    private val noticeView: TextView get() = binding.pickNotice
    private var player: TushflixPlayer? = null
    private lateinit var titleView: TextView
    private lateinit var offlineView: TextView
    private var loadJob: Job? = null
    private var releaseJob: Job? = null
    private var stopped = false
    private var rememberedPositionMs: Long? = null
    private var waitingForNetwork = false
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var panel: View? = null
    private var panelPage = PanelPage.MAIN
    private val closePanelOnBack = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            val root = panel
            val p = player?.getPlayer()
            if (panelPage != PanelPage.MAIN && root != null && p != null) {
                val entryKey = if (panelPage == PanelPage.SUBTITLES) KEY_SUBTITLES_ENTRY else KEY_QUALITY_ENTRY
                panelPage = PanelPage.MAIN
                populatePanel(root, p, entryKey)
            } else {
                closeTrackPanel()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE

        binding = ActivityPlayerBinding.inflate(layoutInflater)
        setContentView(binding.root)
        onBackPressedDispatcher.addCallback(this, closePanelOnBack)
        setUpTitle()
        setUpOfflineNotice()
        binding.playerView.controllerShowTimeoutMs = CONTROLLER_TIMEOUT_MS

        createPlayer()
        startSource()
    }

    private fun createPlayer() {
        val app = application as TushflixApp
        player = TushflixPlayer(this, app.apiClient).apply {
            onError = { error ->
                if (isNetworkError(error)) {
                    waitForNetwork()
                } else {
                    Toast.makeText(
                        this@PlayerActivity,
                        getString(R.string.error_playback, error.message ?: error.toString()),
                        Toast.LENGTH_LONG,
                    ).show()
                }
            }
            onStateChange = { state ->
                if (state == TushflixPlayer.State.PLAYING || state == TushflixPlayer.State.PAUSED) {
                    offlineView.visibility = View.GONE
                    waitingForNetwork = false
                }
            }
            initialize()
        }
        binding.playerView.player = player?.getPlayer()
        setUpPills()
    }

    /** Starts the source named by the intent: channel stream, trailer or stored item. */
    private fun startSource() {
        val streamUrl = intent.getStringExtra("stream_url")
        if (!streamUrl.isNullOrBlank()) {
            // TV channel or direct stream: play without item details.
            titleView.text = getString(R.string.tv_title)
            player?.play(
                TushflixPlayer.PlaybackItem(itemId = 0, title = getString(R.string.tv_title)),
                StreamUrls(http = streamUrl, hls = streamUrl, hls2 = streamUrl, hls4 = streamUrl),
            )
            return
        }
        val trailerUrl = intent.getStringExtra("trailer_url")
        if (!trailerUrl.isNullOrBlank()) {
            // Trailer mode: no videoId, so TushflixPlayer reports no marktime and writes no history.
            titleView.text = getString(R.string.trailer_button)
            player?.play(
                TushflixPlayer.PlaybackItem(itemId = 0, title = getString(R.string.trailer_button)),
                StreamUrls(http = trailerUrl, hls = trailerUrl, hls2 = trailerUrl, hls4 = trailerUrl),
                startPositionMs = takeRememberedPosition(),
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
                if (shouldStartPlayback(started, item, fetchedAt, System.currentTimeMillis())) {
                    started = true
                    startPlayback(item)
                } else if (started) {
                    titleView.text = titleFor(item)
                }
            }
            if (synced.isFailure && !started) {
                android.util.Log.e(TAG, "loadAndPlay failed for id=$itemId", synced.exceptionOrNull())
                Toast.makeText(this@PlayerActivity, R.string.error_server, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun pickVideo(item: Item): Episode? {
        val videoId = intent.getIntExtra("video_id", 0)
        return if (videoId > 0) {
            item.videos?.firstOrNull { it.id == videoId } ?: item.videos?.firstOrNull()
        } else {
            item.videos?.firstOrNull()
        }
    }

    private fun titleFor(item: Item): String {
        val video = pickVideo(item)
        val media = video ?: item.seasons?.firstOrNull()?.episodes?.firstOrNull()
        return playerTitle(item.title, if (video == null) media?.title else null)
    }

    private fun startPlayback(item: Item) {
        val season = item.seasons?.firstOrNull()
        val video = pickVideo(item)
        val media = video ?: season?.episodes?.firstOrNull()
        titleView.text = titleFor(item)
        val file = media?.files?.maxByOrNull { it.height ?: 0 }
        val urls = file?.urls

        if (media == null || urls == null) {
            android.util.Log.w(
                TAG,
                "startPlayback: no stream for id=${item.id}, videos=${item.videos?.size}, " +
                    "seasons=${item.seasons?.size}, media=${media != null}, urls=${urls != null}",
            )
            Toast.makeText(this, R.string.error_server, Toast.LENGTH_LONG).show()
            return
        }

        player?.play(
            TushflixPlayer.PlaybackItem(
                itemId = item.id ?: 0,
                videoId = media.id,
                seasonId = season?.number,
                title = item.title ?: "",
            ),
            urls,
            startPositionMs = takeRememberedPosition(),
        )
    }

    /** After a re-create the new player starts at the position the stopped one had; read once. */
    private fun takeRememberedPosition(): Long? = rememberedPositionMs.also { rememberedPositionMs = null }

    /** Title (local name, episode) top-left, shown together with the controller. */
    private fun setUpTitle() {
        titleView = TextView(this).apply {
            setTextColor(ContextCompat.getColor(context, R.color.tushflix_text))
            textSize = 22f
            setTypeface(typeface, Typeface.BOLD)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(dp(32), dp(24), dp(32), 0)
        }
        binding.playerView.overlayFrameLayout?.addView(
            titleView,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.START,
            ),
        )
        binding.playerView.setControllerVisibilityListener(
            PlayerView.ControllerVisibilityListener { visibility ->
                titleView.visibility = if (visibility == View.VISIBLE) View.VISIBLE else View.GONE
            },
        )
        titleView.visibility = if (binding.playerView.isControllerFullyVisible) View.VISIBLE else View.GONE
    }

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
        offlineView.visibility = View.VISIBLE
    }

    private fun retryAfterNetworkReturns() {
        if (!waitingForNetwork) return
        val exo = player?.getPlayer() ?: return
        waitingForNetwork = false
        offlineView.visibility = View.GONE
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
        getSystemService(ConnectivityManager::class.java)?.registerDefaultNetworkCallback(callback)
        networkCallback = callback
    }

    private fun unregisterNetworkCallback() {
        val callback = networkCallback ?: return
        networkCallback = null
        getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(callback)
    }

    override fun onStart() {
        super.onStart()
        releaseJob?.cancel()
        releaseJob = null
        registerNetworkCallback()
        if (!stopped) return
        stopped = false
        if (player == null) {
            createPlayer()
            startSource()
        } else {
            player?.resume()
        }
    }

    /** Pauses and saves the position; the player is released at once on finish, else after 60 s stopped. */
    override fun onStop() {
        stopped = true
        unregisterNetworkCallback()
        player?.let { current ->
            rememberedPositionMs = current.getPlayer()?.currentPosition ?: rememberedPositionMs
            current.pause()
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
        super.onStop()
    }

    private fun releasePlayer() {
        loadJob?.cancel()
        loadJob = null
        closeTrackPanel()
        player?.release()
        player = null
        binding.playerView.player = null
    }

    /**
     * Track panel: quality, audio and subtitles in a right-side panel built
     * from player.currentTracks. Opened and closed with the MENU key.
     */
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_MENU) {
            if (panel == null) openTrackPanel() else closeTrackPanel()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    /**
     * Pill row of the controller (W4.7.5): audio, subtitles and quality with their current values.
     * A click opens the track panel on the matching page; values refresh when the tracks change.
     */
    private fun setUpPills() {
        val p = player?.getPlayer() ?: return
        val view = binding.playerView
        view.findViewById<View>(R.id.pill_audio)?.setOnClickListener { openTrackPanel(PanelPage.MAIN) }
        view.findViewById<View>(R.id.pill_subtitles)?.setOnClickListener { openTrackPanel(PanelPage.SUBTITLES) }
        view.findViewById<View>(R.id.pill_quality)?.setOnClickListener { openTrackPanel(PanelPage.QUALITY) }
        p.addListener(object : Player.Listener {
            override fun onTracksChanged(tracks: Tracks) = refreshPills()
            override fun onTrackSelectionParametersChanged(parameters: androidx.media3.common.TrackSelectionParameters) = refreshPills()
        })
        refreshPills()
    }

    private fun refreshPills() {
        val p = player?.getPlayer() ?: return
        val values = readTrackOptions(p).currentValues(getString(R.string.settings_off), getString(R.string.player_auto))
        val view = binding.playerView
        view.findViewById<TextView>(R.id.pill_audio)?.text = pillText(getString(R.string.player_audio), values.audio)
        view.findViewById<TextView>(R.id.pill_subtitles)?.text = pillText(getString(R.string.filter_subtitles_title), values.subtitles)
        view.findViewById<TextView>(R.id.pill_quality)?.text = pillText(getString(R.string.filter_quality_title), values.quality)
    }

    private fun openTrackPanel(page: PanelPage = PanelPage.MAIN) {
        val p = player?.getPlayer() ?: return
        if (panel != null) return
        val view = layoutInflater.inflate(R.layout.player_tracks_panel, null)
        view.findViewById<TextView>(R.id.tracks_quality_title).setText(R.string.filter_quality_title)
        view.findViewById<TextView>(R.id.tracks_audio_title).setText(R.string.player_audio)
        view.findViewById<TextView>(R.id.tracks_text_title).setText(R.string.filter_subtitles_title)
        addContentView(
            view,
            FrameLayout.LayoutParams(dp(PANEL_WIDTH_DP), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END),
        )
        panel = view
        panelPage = page
        closePanelOnBack.isEnabled = true
        populatePanel(view, p, null)
    }

    private fun closeTrackPanel() {
        val view = panel ?: return
        (view.parent as? ViewGroup)?.removeView(view)
        panel = null
        closePanelOnBack.isEnabled = false
        binding.playerView.requestFocus()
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
                    trackLabel(TrackKind.AUDIO, null, format.label, format.language, null, false),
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
     * Rebuilds the visible page from the current tracks. Main page: audio rows, subtitles and quality entry rows.
     * Subtitles page: Off and the subtitle tracks. Quality page: Auto and the video classes.
     * Focus goes to [focusKey], else to the page default.
     */
    private fun populatePanel(root: View, p: Player, focusKey: String?) {
        val options = readTrackOptions(p)
        val rows = HashMap<String, View>()
        var selectedQuality: View? = null
        var selectedAudio: View? = null
        var selectedText: View? = null
        val onQualityPage = panelPage == PanelPage.QUALITY
        val onTextPage = panelPage == PanelPage.SUBTITLES
        root.findViewById<View>(R.id.tracks_main_page).visibility = if (panelPage == PanelPage.MAIN) View.VISIBLE else View.GONE
        root.findViewById<View>(R.id.tracks_text_page).visibility = if (onTextPage) View.VISIBLE else View.GONE
        root.findViewById<View>(R.id.tracks_quality_page).visibility = if (onQualityPage) View.VISIBLE else View.GONE

        fun addRow(container: LinearLayout, key: String, kind: TrackKind, label: String, selected: Boolean, onSelect: () -> Unit) {
            val row = trackRow(label, selected) {
                onSelect()
                finishPick(kind, label)
            }
            container.addView(row)
            rows[key] = row
            if (selected && key.startsWith("q:")) selectedQuality = row
            if (selected && key.startsWith("a:")) selectedAudio = row
            if (selected && key.startsWith("t:")) selectedText = row
        }

        val quality = root.findViewById<LinearLayout>(R.id.tracks_quality_rows).apply { removeAllViews() }
        if (onQualityPage) {
            addRow(quality, "q:auto", TrackKind.VIDEO, getString(R.string.player_auto), !options.videoOverridden) {
                p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
                    .clearOverridesOfType(C.TRACK_TYPE_VIDEO)
                    .build()
            }
            options.video.forEachIndexed { n, option ->
                addRow(quality, "q:$n", TrackKind.VIDEO, option.label, option.selected) { overrideTrack(p, option.group, option.index) }
            }
        }

        val audio = root.findViewById<LinearLayout>(R.id.tracks_audio_rows).apply { removeAllViews() }
        options.audio.forEachIndexed { n, option ->
            addRow(audio, "a:$n", TrackKind.AUDIO, option.label, option.selected) { overrideTrack(p, option.group, option.index) }
        }

        val text = root.findViewById<LinearLayout>(R.id.tracks_text_rows).apply { removeAllViews() }
        if (onTextPage) {
            addRow(text, "t:off", TrackKind.TEXT, getString(R.string.settings_off), options.textOff) {
                p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                    .build()
            }
            options.text.forEachIndexed { n, option ->
                addRow(text, "t:$n", TrackKind.TEXT, option.label, option.selected) { overrideTrack(p, option.group, option.index) }
            }
        }

        val values = options.currentValues(getString(R.string.settings_off), getString(R.string.player_auto))
        val textEntry = root.findViewById<LinearLayout>(R.id.tracks_text_entry).apply { removeAllViews() }
        val textEntryRow = trackRow(getString(R.string.filter_subtitles_title), false, values.subtitles) {
            panelPage = PanelPage.SUBTITLES
            populatePanel(root, p, null)
        }
        textEntry.addView(textEntryRow)
        rows[KEY_SUBTITLES_ENTRY] = textEntryRow

        val entry = root.findViewById<LinearLayout>(R.id.tracks_quality_entry).apply { removeAllViews() }
        val entryRow = trackRow(getString(R.string.filter_quality_title), false, values.quality) {
            panelPage = PanelPage.QUALITY
            populatePanel(root, p, null)
        }
        entry.addView(entryRow)
        rows[KEY_QUALITY_ENTRY] = entryRow

        val default = when (panelPage) {
            PanelPage.QUALITY -> selectedQuality
            PanelPage.SUBTITLES -> selectedText ?: rows["t:off"]
            PanelPage.MAIN -> selectedAudio ?: rows["a:0"] ?: textEntryRow
        }
        (focusKey?.let { rows[it] } ?: default)?.requestFocus()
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

    /** Row with a check on the right. With [value]: the value and a chevron instead (page entry row). */
    private fun trackRow(label: String, selected: Boolean, value: String? = null, onClick: () -> Unit): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isFocusable = true
            background = ContextCompat.getDrawable(context, R.drawable.list_row_bg)
            minimumHeight = dp(ROW_HEIGHT_DP)
            setPadding(dp(16), 0, dp(16), 0)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { bottomMargin = dp(TRACK_ROW_GAP_DP) }
            setOnClickListener { onClick() }
        }
        row.addView(
            TextView(this).apply {
                text = label
                textSize = 18f
                setTextColor(ContextCompat.getColorStateList(context, R.color.list_row_text))
                isDuplicateParentStateEnabled = true
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )
        if (value != null) {
            row.addView(
                TextView(this).apply {
                    text = value
                    textSize = 18f
                    setTextColor(ContextCompat.getColor(context, R.color.tushflix_text_muted))
                },
            )
            row.addView(
                TextView(this).apply {
                    text = CHEVRON
                    textSize = 24f
                    setTextColor(ContextCompat.getColor(context, R.color.tushflix_text_muted))
                    setPadding(dp(12), 0, 0, 0)
                },
            )
            return row
        }
        row.addView(
            TextView(this).apply {
                text = CHECK_MARK
                textSize = 20f
                setTextColor(ContextCompat.getColor(context, R.color.tushflix_accent))
                visibility = if (selected) View.VISIBLE else View.INVISIBLE
            },
        )
        return row
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        noticeView.removeCallbacks(fadeOutNotice)
        noticeView.animate().cancel()
        releasePlayer()
        super.onDestroy()
    }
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

/** Pill caption: "<title> · <value>", or the title alone when the value is blank. */
internal fun pillText(title: String, value: String): String = if (value.isBlank()) title else "$title \u00B7 $value"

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

/** Standard class from the width (letterboxed streams have a smaller height): 2160p, 1080p, 720p, 480p, else "<height>p". */
internal fun videoClassLabel(width: Int, height: Int): String = when {
    width >= 3200 -> "2160p"
    width >= 1800 -> "1080p"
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

/** Overlay title: local name, plus the episode title when the item is a series. */
internal fun playerTitle(itemTitle: String?, episodeTitle: String?): String {
    val name = splitTitle(itemTitle).first
    val episode = episodeTitle?.takeIf { it.isNotBlank() } ?: return name
    return if (name.isBlank()) episode else "$name - $episode"
}