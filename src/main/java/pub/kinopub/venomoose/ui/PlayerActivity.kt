package pub.kinopub.venomoose.ui

import android.content.pm.ActivityInfo
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import pub.kinopub.venomoose.R
import pub.kinopub.venomoose.VenomooseApp
import pub.kinopub.venomoose.databinding.ActivityPlayerBinding
import pub.kinopub.venomoose.model.Item
import pub.kinopub.venomoose.player.VenomoosePlayer

/**
 * Fullscreen player. Old app: PlayerActivity (singleTop, excludeFromRecents,
 * Picture-in-Picture, sensorLandscape). Media3 PlayerView provides controls.
 * Movie: plays item.videos[0]. Series: first season, first episode
 * (season/episode picker: later step, STATUS.md).
 */
class PlayerActivity : FragmentActivity() {

    companion object {
        private const val TAG = "VenomoosePlayer"
    }

    private lateinit var binding: ActivityPlayerBinding
    private var player: VenomoosePlayer? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE

        binding = ActivityPlayerBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val app = application as VenomooseApp
        player = VenomoosePlayer(this, app.apiClient).apply {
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

        val itemId = intent.getIntExtra("item_id", 0)
        if (itemId > 0) loadAndPlay(itemId)
    }

    private fun loadAndPlay(itemId: Int) {
        val app = application as VenomooseApp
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
        val media = item.videos?.firstOrNull() ?: season?.episodes?.firstOrNull()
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
            VenomoosePlayer.PlaybackItem(
                itemId = item.id ?: 0,
                videoId = media.id,
                seasonId = season?.number,
                title = item.title ?: "",
            ),
            urls,
        )
    }

    override fun onDestroy() {
        player?.release()
        player = null
        super.onDestroy()
    }
}