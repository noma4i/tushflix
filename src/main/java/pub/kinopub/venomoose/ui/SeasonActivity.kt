package pub.kinopub.venomoose.ui

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.launch
import pub.kinopub.venomoose.R
import pub.kinopub.venomoose.VenomooseApp

/**
 * Seasons of a series; row -> EpisodeActivity with the season episodes.
 */
class SeasonActivity : FragmentActivity() {

    private lateinit var list: RecyclerView
    private lateinit var emptyView: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_list)
        findViewById<TextView>(R.id.screen_title).setText(R.string.seasons_title)
        list = findViewById(R.id.screen_list)
        emptyView = findViewById(R.id.screen_empty)
        list.layoutManager = LinearLayoutManager(this)
        attachTouchFocusSync(list)
        load()
    }

    private fun load() {
        val itemId = intent.getIntExtra("item_id", 0)
        if (itemId <= 0) {
            showError()
            return
        }
        val app = application as VenomooseApp
        lifecycleScope.launch {
            try {
                val item = app.apiClient.catalog.getItemDetails(itemId).item
                val seasons = item?.seasons ?: emptyList()
                if (seasons.isEmpty()) {
                    showEmpty(R.string.seasons_empty)
                    return@launch
                }
                val rows = seasons.map { season ->
                    getString(R.string.season_row, season.number ?: 0) to
                        getString(R.string.episodes_count, season.episodes?.size ?: 0)
                }
                list.adapter = SimpleRowAdapter(rows) { position ->
                    startActivity(Intent(this@SeasonActivity, EpisodeActivity::class.java).apply {
                        putExtra("item_id", itemId)
                        putExtra("season", seasons[position].number ?: 0)
                    })
                }
                emptyView.visibility = View.GONE
            } catch (_: Exception) {
                showError()
            }
        }
    }

    private fun showEmpty(res: Int) {
        emptyView.setText(res)
        emptyView.visibility = View.VISIBLE
    }

    private fun showError() {
        emptyView.setText(R.string.error_server)
        emptyView.visibility = View.VISIBLE
    }
}