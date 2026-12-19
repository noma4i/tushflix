package pub.tushflix.ui

import android.content.pm.ActivityInfo
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import androidx.media3.ui.TrackSelectionView
import kotlinx.coroutines.launch
import pub.tushflix.R
import pub.tushflix.TushflixApp
import pub.tushflix.databinding.ActivityPlayerBinding
import pub.tushflix.model.Item
import pub.tushflix.model.StreamUrls
import pub.tushflix.player.TushflixPlayer

/**
 * Fullscreen player (singleTop, excludeFromRecents, sensorLandscape).
 * Media3 PlayerView provides controls. Movie: plays item.videos[0].
 * Series: first season, first episode, or the video_id extra.
 */
class PlayerActivity : FragmentActivity() {

    companion object {
        private const val TAG = "TushflixPlayer"
    }

    private lateinit var binding: ActivityPlayerBinding
    private var player: TushflixPlayer? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE

        binding = ActivityPlayerBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val app = application as TushflixApp
        player = TushflixPlayer(this, app.apiClient).apply {
            onError = { error ->
                Toast.makeText(
                    this@PlayerActivity,
                    getString(R.string.error_playback, error.message ?: error.toString()),
                    Toast.LENGTH_LONG,
                ).show()
            }
            initialize()
        }
        binding.playerView.player = player?.getPlayer()

        val streamUrl = intent.getStringExtra("stream_url")
        if (!streamUrl.isNullOrBlank()) {
            // TV channel or direct stream: play without item details.
            player?.play(
                TushflixPlayer.PlaybackItem(itemId = 0, title = getString(R.string.tv_title)),
                StreamUrls(http = streamUrl, hls = streamUrl, hls2 = streamUrl, hls4 = streamUrl),
            )
            return
        }
        val trailerUrl = intent.getStringExtra("trailer_url")
        if (!trailerUrl.isNullOrBlank()) {
            // Trailer mode: no videoId, so TushflixPlayer reports no marktime and writes no history.
            player?.play(
                TushflixPlayer.PlaybackItem(itemId = 0, title = getString(R.string.trailer_button)),
                StreamUrls(http = trailerUrl, hls = trailerUrl, hls2 = trailerUrl, hls4 = trailerUrl),
            )
            return
        }
        val itemId = intent.getIntExtra("item_id", 0)
        if (itemId > 0) loadAndPlay(itemId)
    }

    private fun loadAndPlay(itemId: Int) {
        val app = application as TushflixApp
        lifecycleScope.launch {
            try {
                val item = app.apiClient.catalog.getItemDetails(itemId).item
                if (item == null) {
                    android.util.Log.w(TAG, "loadAndPlay: empty item for id=$itemId")
                    Toast.makeText(this@PlayerActivity, R.string.error_server, Toast.LENGTH_LONG).show()
                    return@launch
                }
                startPlayback(item)
            } catch (e: Exception) {
                android.util.Log.e(TAG, "loadAndPlay failed for id=$itemId", e)
                Toast.makeText(this@PlayerActivity, R.string.error_server, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun startPlayback(item: Item) {
        val season = item.seasons?.firstOrNull()
        val videoId = intent.getIntExtra("video_id", 0)
        val media = if (videoId > 0) {
            item.videos?.firstOrNull { it.id == videoId } ?: item.videos?.firstOrNull()
        } else {
            item.videos?.firstOrNull()
        } ?: season?.episodes?.firstOrNull()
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
        )
    }

    /**
     * Track and quality picker: audio, subtitles and video renditions in one
     * dialog (Media3 TrackSelectionView). Opened with the MENU key; the
     * default controls settings menu only lists speed and audio.
     */
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_MENU) {
            showTrackDialog()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun showTrackDialog() {
        val p = player?.getPlayer() ?: return
        val view = TrackSelectionView(this)
        view.setAllowAdaptiveSelections(true)
        view.setShowDisableOption(true)
        view.setTrackNameProvider { format ->
            format.label?.takeIf { it.isNotBlank() }
                ?: format.language
                ?: getString(R.string.tracks_title)
        }
        view.init(
            p.currentTracks.groups,
            true,
            p.trackSelectionParameters.overrides,
            Comparator { a, b -> (b.height ?: 0).compareTo(a.height ?: 0) },
        ) { isDisabled, overrides ->
            val builder = p.trackSelectionParameters.buildUpon()
            builder.clearOverrides()
            if (!isDisabled) {
                overrides.values.forEach { override -> builder.addOverride(override) }
            }
            p.trackSelectionParameters = builder.build()
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.tracks_title)
            .setView(view)
            .setPositiveButton(android.R.string.ok, null)
            .create()
        dialog.window?.setWindowAnimations(R.style.TushflixDialogAnim)
        dialog.show()
    }

    override fun onDestroy() {
        player?.release()
        player = null
        super.onDestroy()
    }
}