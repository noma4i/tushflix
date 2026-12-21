package pub.tushflix.ui

import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.updateLayoutParams
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.SimpleItemAnimator
import kotlinx.coroutines.launch
import pub.tushflix.R
import pub.tushflix.TushflixApp
import pub.tushflix.data.Ttl
import pub.tushflix.model.Episode
import pub.tushflix.ui.components.FadeAxis
import pub.tushflix.ui.components.applyEdgeFade
import pub.tushflix.ui.components.fadeVisible

private const val VIDEO_CARD_WIDTH_DP = 320

/**
 * All videos of an item (episodes of a movie pack); episode cards without season chips.
 */
class VideoActivity : TushflixActivity() {

    private lateinit var list: RecyclerView
    private lateinit var emptyView: TextView
    private var adapter: EpisodeCardsAdapter? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_season)
        findViewById<TextView>(R.id.screen_title).setText(R.string.episodes_title)
        findViewById<View>(R.id.season_chips).visibility = View.GONE
        list = findViewById(R.id.screen_list)
        emptyView = findViewById(R.id.screen_empty)
        findViewById<View>(R.id.episode_info).visibility = View.GONE
        list.updateLayoutParams<LinearLayout.LayoutParams> {
            width = ViewGroup.LayoutParams.MATCH_PARENT
            weight = 0f
        }
        list.layoutManager = LinearLayoutManager(this, RecyclerView.HORIZONTAL, false)
        list.applyEdgeFade(FadeAxis.Horizontal)
        attachTouchFocusSync(list)
        (list.itemAnimator as? SimpleItemAnimator)?.supportsChangeAnimations = false
        load()
    }

    private var resumedOnce = false

    /** Back from the player: a stale stored row refetches, a fresh one stays; the stream rebinds. */
    override fun onResume() {
        super.onResume()
        if (!resumedOnce) {
            resumedOnce = true
            return
        }
        val itemId = intent.getIntExtra("item_id", 0)
        val app = application as TushflixApp
        if (itemId > 0) lifecycleScope.launch { syncStoredItem(app.localCatalog, app.apiClient, itemId, Ttl.ITEM) }
    }

    private fun load() {
        val itemId = intent.getIntExtra("item_id", 0)
        if (itemId <= 0) {
            showMessage(R.string.error_server)
            return
        }
        val app = application as TushflixApp
        lifecycleScope.launch {
            var shown = false
            val synced = collectStoredItem(this, app.localCatalog, app.apiClient, itemId) { item ->
                val videos = item.videos ?: emptyList()
                val current = adapter
                if (current != null) {
                    // Later stored rows: changed videos rebind in place, focus and scroll stay.
                    current.submit(videos)
                } else if (videos.isEmpty()) {
                    showMessage(R.string.episodes_empty)
                } else {
                    shown = true
                    showVideos(itemId, videos)
                }
            }
            if (synced.isFailure && !shown) showMessage(R.string.error_server)
        }
    }

    private fun showVideos(itemId: Int, videos: List<Episode>) {
        val created = EpisodeCardsAdapter(videos, cardWidthDp = VIDEO_CARD_WIDTH_DP) { video ->
            playEpisode(this, itemId, video)
        }
        adapter = created
        list.adapter = created
        emptyView.fadeVisible(false)
        val start = pickStartPosition(listOf(videos.map { it.isWatched() })).second
        list.scrollToPosition(start)
        list.post { list.findViewHolderForAdapterPosition(start)?.itemView?.requestFocus() }
    }

    private fun showMessage(res: Int) {
        emptyView.setText(res)
        emptyView.fadeVisible(true)
    }
}
