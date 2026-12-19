package pub.tushflix.ui

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.launch
import pub.tushflix.R
import pub.tushflix.TushflixApp

/**
 * Filter by type, genre, quality, country and subtitles; the show row loads matching items as cards.
 * Each filter row opens a single-choice dialog, so the pick screen stays 6 rows long.
 */
class FilterActivity : FragmentActivity() {

    private lateinit var list: RecyclerView
    private lateinit var emptyView: TextView
    private lateinit var titleView: TextView

    private var type: String = TYPE_IDS.first()
    private var genreId: Int? = null
    private var genreTitle: String? = null
    private var quality: String? = null
    private var countryId: Int? = null
    private var countryTitle: String? = null
    private var subtitlesId: String? = null
    private var subtitlesTitle: String? = null
    private var phase: Phase = Phase.PICK

    private var genres: List<Option<Int>>? = null
    private var countries: List<Option<Int>>? = null
    private var subtitles: List<Option<String>>? = null

    private enum class Phase { PICK, RESULTS }

    private class Option<T>(val id: T, val title: String)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_list)
        titleView = findViewById(R.id.screen_title)
        titleView.setText(R.string.filter_title)
        list = findViewById(R.id.screen_list)
        emptyView = findViewById(R.id.screen_empty)
        list.layoutManager = LinearLayoutManager(this)
        attachTouchFocusSync(list)
        showPick()
    }

    private fun showPick() {
        phase = Phase.PICK
        titleView.setText(R.string.filter_title)
        list.layoutManager = LinearLayoutManager(this)
        emptyView.visibility = View.GONE
        val any = getString(R.string.filter_any)
        val rows = listOf(
            getString(R.string.filter_type_title) to typeLabel(type),
            getString(R.string.filter_genre_title) to (genreTitle ?: any),
            getString(R.string.filter_quality_title) to (qualityLabel() ?: any),
            getString(R.string.filter_country_title) to (countryTitle ?: any),
            getString(R.string.filter_subtitles_title) to (subtitlesTitle ?: any),
            getString(R.string.filter_show) to "",
        )
        val maxWidth = (FILTER_ROW_MAX_WIDTH_DP * resources.displayMetrics.density).toInt()
        list.adapter = SimpleRowAdapter(rows, R.layout.filter_row, maxWidth) { position ->
            when (position) {
                0 -> pickType()
                1 -> pickGenre()
                2 -> pickQuality()
                3 -> pickCountry()
                4 -> pickSubtitles()
                else -> loadResults()
            }
        }
    }

    private fun typeLabel(id: String): String = getString(TYPE_LABELS[TYPE_IDS.indexOf(id)])

    private fun qualityLabel(): String? = quality?.let { "${it}p" }

    private fun pickType() {
        val labels = TYPE_LABELS.map { getString(it) }
        showChoice(R.string.filter_type_title, labels, TYPE_IDS.indexOf(type), withAny = false) { index ->
            type = TYPE_IDS[index]
            showPick()
        }
    }

    private fun pickGenre() {
        loadOptions(genres, { genres = it }, {
            val app = application as TushflixApp
            app.apiClient.catalog.getGenres().items.orEmpty()
                .filter { it.id != null }
                .map { Option(it.id!!, it.title.orEmpty()) }
        }) { options ->
            showChoice(R.string.filter_genre_title, options.map { it.title }, options.indexOfFirst { it.id == genreId }) { index ->
                genreId = options.getOrNull(index)?.id
                genreTitle = options.getOrNull(index)?.title
                showPick()
            }
        }
    }

    private fun pickQuality() {
        val labels = QUALITIES.map { "${it}p" }
        showChoice(R.string.filter_quality_title, labels, QUALITIES.indexOf(quality)) { index ->
            quality = QUALITIES.getOrNull(index)
            showPick()
        }
    }

    private fun pickCountry() {
        loadOptions(countries, { countries = it }, {
            val app = application as TushflixApp
            app.apiClient.catalog.getCountries().items.orEmpty()
                .filter { it.id != null }
                .map { Option(it.id!!, it.title.orEmpty()) }
        }) { options ->
            showChoice(R.string.filter_country_title, options.map { it.title }, options.indexOfFirst { it.id == countryId }) { index ->
                countryId = options.getOrNull(index)?.id
                countryTitle = options.getOrNull(index)?.title
                showPick()
            }
        }
    }

    private fun pickSubtitles() {
        loadOptions(subtitles, { subtitles = it }, {
            val app = application as TushflixApp
            app.apiClient.catalog.getSubtitles().items.orEmpty()
                .filter { !it.id.isNullOrEmpty() }
                .map { Option(it.id!!, it.title.orEmpty()) }
        }) { options ->
            showChoice(R.string.filter_subtitles_title, options.map { it.title }, options.indexOfFirst { it.id == subtitlesId }) { index ->
                subtitlesId = options.getOrNull(index)?.id
                subtitlesTitle = options.getOrNull(index)?.title
                showPick()
            }
        }
    }

    /** Uses the cached options, or loads them once and caches. */
    private fun <T> loadOptions(
        cached: List<Option<T>>?,
        store: (List<Option<T>>) -> Unit,
        fetch: suspend () -> List<Option<T>>,
        show: (List<Option<T>>) -> Unit,
    ) {
        if (cached != null) {
            show(cached)
            return
        }
        lifecycleScope.launch {
            try {
                val options = fetch()
                store(options)
                show(options)
            } catch (_: Exception) {
                emptyView.setText(R.string.error_server)
                emptyView.visibility = View.VISIBLE
            }
        }
    }

    /**
     * Single-choice dialog. With `withAny` the first entry resets the filter; the callback
     * index is then offset by 1 (-1 = reset), so callers index their own list directly.
     */
    private fun showChoice(
        titleRes: Int,
        labels: List<String>,
        checked: Int,
        withAny: Boolean = true,
        onPick: (Int) -> Unit,
    ) {
        val items = if (withAny) listOf(getString(R.string.filter_any)) + labels else labels
        val offset = if (withAny) 1 else 0
        AlertDialog.Builder(this)
            .setTitle(titleRes)
            .setSingleChoiceItems(items.toTypedArray(), if (checked >= 0) checked + offset else 0) { dialog, which ->
                dialog.dismiss()
                onPick(which - offset)
            }
            .show()
    }

    private fun loadResults() {
        phase = Phase.RESULTS
        titleView.setText(R.string.filter_results)
        list.layoutManager = GridLayoutManager(this, 6)
        val app = application as TushflixApp
        lifecycleScope.launch {
            try {
                val items = app.apiClient.catalog.getItems(
                    type = type,
                    genre = genreId?.toString(),
                    quality = quality,
                    country = countryId,
                    subtitles = subtitlesId,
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

    private companion object {
        const val FILTER_ROW_MAX_WIDTH_DP = 960
        val TYPE_IDS = listOf("movie", "serial", "3D", "concert", "documovie", "docuserial", "tvshow")
        val TYPE_LABELS = listOf(
            R.string.row_movies,
            R.string.row_serials,
            R.string.row_3d,
            R.string.row_concerts,
            R.string.row_documentary,
            R.string.row_documentary_series,
            R.string.row_tv_shows,
        )
        val QUALITIES = listOf("480", "720", "1080")
    }
}
