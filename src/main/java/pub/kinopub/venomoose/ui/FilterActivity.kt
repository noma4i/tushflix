package pub.kinopub.venomoose.ui

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.launch
import pub.kinopub.venomoose.R
import pub.kinopub.venomoose.VenomooseApp

/**
 * Filter by genre and quality; the show row loads matching items as cards.
 */
class FilterActivity : FragmentActivity() {

    private lateinit var list: RecyclerView
    private lateinit var emptyView: TextView
    private lateinit var titleView: TextView

    private var genre: String? = null
    private var quality: String? = null
    private var phase: Phase = Phase.PICK

    private enum class Phase { PICK, RESULTS }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_list)
        titleView = findViewById(R.id.screen_title)
        titleView.setText(R.string.filter_title)
        list = findViewById(R.id.screen_list)
        emptyView = findViewById(R.id.screen_empty)
        list.layoutManager = LinearLayoutManager(this)
        attachTouchFocusSync(list)
        loadPick()
    }

    private fun loadPick() {
        phase = Phase.PICK
        titleView.setText(R.string.filter_title)
        list.layoutManager = LinearLayoutManager(this)
        val app = application as VenomooseApp
        lifecycleScope.launch {
            try {
                val genres = app.apiClient.catalog.getGenres().items ?: emptyList()
                val rows = mutableListOf<Pair<String, String>>()
                rows.add(getString(R.string.filter_genre_row, genre ?: "—") to "")
                genres.forEach { g -> rows.add((g.title ?: "") to "") }
                rows.add(getString(R.string.filter_quality_row, qualityLabel()) to "")
                listOf("480p", "720p", "1080p").forEach { q -> rows.add(q to "") }
                rows.add(getString(R.string.filter_show) to "")
                list.adapter = SimpleRowAdapter(rows) { position ->
                    when {
                        position == 0 -> {}
                        position <= genres.size -> {
                            genre = genres[position - 1].title
                            loadPick()
                        }
                        position == genres.size + 1 -> {}
                        position <= genres.size + 4 -> {
                            quality = when (position - genres.size - 2) {
                                0 -> "480"
                                1 -> "720"
                                else -> "1080"
                            }
                            loadPick()
                        }
                        else -> loadResults()
                    }
                }
                emptyView.visibility = View.GONE
            } catch (_: Exception) {
                emptyView.setText(R.string.error_server)
                emptyView.visibility = View.VISIBLE
            }
        }
    }

    private fun qualityLabel(): String = when (quality) {
        "480" -> "480p"
        "720" -> "720p"
        "1080" -> "1080p"
        else -> "—"
    }

    private fun loadResults() {
        phase = Phase.RESULTS
        titleView.setText(R.string.filter_results)
        list.layoutManager = GridLayoutManager(this, 4)
        val app = application as VenomooseApp
        lifecycleScope.launch {
            try {
                val items = app.apiClient.catalog.getItems(
                    type = "movie",
                    genre = genre,
                    quality = quality,
                ).items ?: emptyList()
                list.adapter = ItemCardsAdapter(items) { id ->
                    if (id > 0) {
                        startActivity(Intent(this@FilterActivity, InfoActivity::class.java).apply {
                            putExtra("item_id", id)
                        })
                    }
                }
                emptyView.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
                if (items.isEmpty()) emptyView.setText(R.string.search_empty)
            } catch (_: Exception) {
                emptyView.setText(R.string.error_server)
                emptyView.visibility = View.VISIBLE
            }
        }
    }
}