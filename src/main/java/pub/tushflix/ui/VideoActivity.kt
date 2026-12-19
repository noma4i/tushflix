package pub.tushflix.ui

import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.updateLayoutParams
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.launch
import pub.tushflix.R
import pub.tushflix.TushflixApp

private const val VIDEO_CARD_WIDTH_DP = 320

/**
 * All videos of an item (episodes of a movie pack); episode cards without season chips.
 */
class VideoActivity : FragmentActivity() {

    private lateinit var list: RecyclerView
    private lateinit var emptyView: TextView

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
        attachTouchFocusSync(list)
        load()
    }

    private fun load() {
        val itemId = intent.getIntExtra("item_id", 0)
        if (itemId <= 0) {
            showMessage(R.string.error_server)
            return
        }
        val app = application as TushflixApp
        lifecycleScope.launch {
            try {
                val item = app.apiClient.catalog.getItemDetails(itemId).item
                val videos = item?.videos ?: emptyList()
                if (videos.isEmpty()) {
                    showMessage(R.string.episodes_empty)
                    return@launch
                }
                list.adapter = EpisodeCardsAdapter(videos, cardWidthDp = VIDEO_CARD_WIDTH_DP) { video ->
                    playEpisode(this@VideoActivity, itemId, video)
                }
                emptyView.visibility = View.GONE
                val start = pickStartPosition(listOf(videos.map { it.isWatched() })).second
                list.scrollToPosition(start)
                list.post { list.findViewHolderForAdapterPosition(start)?.itemView?.requestFocus() }
            } catch (_: Exception) {
                showMessage(R.string.error_server)
            }
        }
    }

    private fun showMessage(res: Int) {
        emptyView.setText(res)
        emptyView.visibility = View.VISIBLE
    }
}
