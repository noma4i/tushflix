package pub.tushflix.ui

import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.view.View
import android.widget.TextView
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.RecyclerView
import com.noma4i.dblayer.models.ListEntry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.serialization.KSerializer
import pub.tushflix.R
import pub.tushflix.TushflixApp
import pub.tushflix.data.DblayerStore
import pub.tushflix.data.HiddenContent
import pub.tushflix.data.firstLoadSynced
import pub.tushflix.data.Prefetch
import pub.tushflix.data.SubtitleOption
import pub.tushflix.data.Ttl
import pub.tushflix.data.hidesWhole
import pub.tushflix.model.Genre
import pub.tushflix.model.IdTitle
import pub.tushflix.model.Item
import pub.tushflix.ui.components.ChoiceDialog
import pub.tushflix.ui.components.ComponentAdapter
import pub.tushflix.ui.components.ListRow
import pub.tushflix.ui.components.ListRowModel
import pub.tushflix.ui.components.NavigationDim
import pub.tushflix.ui.components.fadeVisible
import pub.tushflix.ui.components.setUpVerticalList
import pub.tushflix.ui.components.Trailing

private const val TAG = "TushflixFilter"

/** List key of one filter result set; a missing filter value is "-". */
internal fun filterResultsKey(
    type: String,
    genreId: Int?,
    quality: String?,
    countryId: Int?,
    subtitlesId: String?,
): String = "filter:$type:${genreId ?: "-"}:${quality ?: "-"}:${countryId ?: "-"}:${subtitlesId ?: "-"}"

/** `Genre.type` of the genres that match an item type of the type picker. */
internal fun genreTypeOf(itemType: String): String = when (itemType) {
    "concert" -> "music"
    "documovie", "docuserial" -> "docu"
    "tvshow" -> "tvshow"
    else -> "movie"
}

/** A genre without a type fits every item type. */
internal fun genreFits(genreType: String?, itemType: String): Boolean =
    genreType.isNullOrBlank() || genreType == genreTypeOf(itemType)

/** Item types of the type picker with their labels, in the order of the dialog. */
private val FILTER_TYPES = listOf(
    "movie" to R.string.row_movies,
    "serial" to R.string.row_serials,
    "3D" to R.string.row_3d,
    "concert" to R.string.row_concerts,
    "documovie" to R.string.row_documentary,
    "docuserial" to R.string.row_documentary_series,
    "tvshow" to R.string.row_tv_shows,
)

/** The types the picker offers: none that a switch hides as a whole (L7.8). */
internal fun filterTypes(hidden: HiddenContent): List<Pair<String, Int>> =
    FILTER_TYPES.filterNot { hidden.hidesWhole(type = it.first) }

/** Pick rows: label left, picked value and chevron right; the last row (blank value) only shows the results. */
internal fun filterModels(rows: List<Pair<String, String>>): List<ListRowModel> =
    rows.mapIndexed { index, (label, value) ->
        ListRowModel(
            key = index,
            title = label,
            value = value,
            trailing = if (value.isEmpty()) Trailing.NONE else Trailing.CHEVRON,
        )
    }

/** Dictionary lists change no screen rows: the picker reads the applier items. */
internal object NoNotifier : ListNotifier {
    override fun inserted(index: Int) = Unit
    override fun changed(index: Int) = Unit
    override fun removed(index: Int, count: Int) = Unit
    override fun moved(from: Int, to: Int) = Unit
}

/**
 * Filter by type, genre, quality, country and subtitles; the show row loads matching items as cards.
 * Each filter row opens a single-choice dialog, so the pick screen stays 6 rows long.
 * Pickers and results read stored rows; REST only refreshes them.
 */
class FilterActivity : TushflixActivity() {

    private lateinit var list: RecyclerView
    private var resultsDim: NavigationDim? = null
    private lateinit var emptyView: TextView
    private lateinit var titleView: TextView

    private var type: String = FILTER_TYPES.first().first
    private var genreId: Int? = null
    private var genreTitle: String? = null
    private var genreType: String? = null
    private var quality: String? = null
    private var countryId: Int? = null
    private var countryTitle: String? = null
    private var subtitlesId: String? = null
    private var subtitlesTitle: String? = null
    private var phase: Phase = Phase.PICK

    private var resultsJob: Job? = null

    private val local get() = (application as TushflixApp).localCatalog
    private val hidden get() = (application as TushflixApp).hiddenContent.shown.value

    private val genres = Dictionary(Prefetch.GENRES_KEY, Genre.serializer(), { genre ->
        genre.id?.let { Option(it, genre.title.orEmpty(), genre.type) }
    }) { Prefetch.syncGenres(application as TushflixApp, it) }

    private val countries = Dictionary(Prefetch.COUNTRIES_KEY, IdTitle.serializer(), { country ->
        country.id?.let { Option(it, country.title.orEmpty()) }
    }) { Prefetch.syncCountries(application as TushflixApp, it) }

    private val subtitles = Dictionary(Prefetch.SUBTITLES_KEY, SubtitleOption.serializer(), { subs ->
        Option(subs.code, subs.title)
    }) { Prefetch.syncSubtitles(application as TushflixApp, it) }

    private enum class Phase { PICK, RESULTS }

    /** [genreType] is set for genre options only. */
    private class Option<T>(val id: T, val title: String, val genreType: String? = null)

    /**
     * One picker list from DBlayer: the stream keeps [options] equal to the stored rows, the sync
     * refreshes them (24 h). A pick before the first rows arrive waits for them.
     */
    private inner class Dictionary<M, ID>(
        private val key: String,
        private val serializer: KSerializer<M>,
        toOption: (M) -> Option<ID>?,
        private val syncStored: suspend (Long) -> Result<Unit>,
    ) {
        private val applier = ProjectionApplier<ListEntry, Option<ID>?>(
            NoNotifier,
            { toOption(local.decode(it.payload, serializer)) },
            ::entryKey,
        )
        private var waiting: ((List<Option<ID>>) -> Unit)? = null
        private var failed = false

        private fun options(): List<Option<ID>> = applier.items.filterNotNull()

        fun start() {
            lifecycleScope.launch {
                DblayerStore.ready.await()
                try {
                    val stream = local.listStream(key, this)
                    launch {
                        stream.projection.collect {
                            applier.deliverProjection(it)
                            flush()
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "open stream failed: $key", e)
                }
                sync()
            }
        }

        fun open(show: (List<Option<ID>>) -> Unit) {
            val ready = options()
            if (ready.isNotEmpty()) {
                show(ready)
                return
            }
            waiting = show
            if (failed) {
                failed = false
                lifecycleScope.launch { sync() }
            }
        }

        private fun flush() {
            val show = waiting ?: return
            val ready = options()
            if (ready.isEmpty()) return
            waiting = null
            show(ready)
        }

        private suspend fun sync() {
            val result = syncStored(Ttl.DICTIONARY)
            result.exceptionOrNull()?.let { Log.w(TAG, "sync failed: $key", it) }
            failed = result.isFailure
            if (failed && waiting != null && options().isEmpty()) {
                waiting = null
                showError()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_list)
        titleView = findViewById(R.id.screen_title)
        titleView.setText(R.string.filter_title)
        list = findViewById(R.id.screen_list)
        emptyView = findViewById(R.id.screen_empty)
        list.setUpVerticalList()
        attachTouchFocusSync(list)
        genres.start()
        countries.start()
        subtitles.start()
        showPick()
    }

    private fun showError() {
        emptyView.setText(R.string.error_server)
        emptyView.fadeVisible(true)
    }

    private fun showPick() {
        resultsJob?.cancel()
        phase = Phase.PICK
        resultsDim?.detach()
        resultsDim = null
        titleView.setText(R.string.filter_title)
        list.setUpVerticalList()
        emptyView.fadeVisible(false)
        val any = getString(R.string.filter_any)
        val rows = listOf(
            getString(R.string.filter_type_title) to typeLabel(type),
            getString(R.string.filter_genre_title) to (genreTitle ?: any),
            getString(R.string.filter_quality_title) to (qualityLabel() ?: any),
            getString(R.string.filter_country_title) to (countryTitle ?: any),
            getString(R.string.filter_subtitles_title) to (subtitlesTitle ?: any),
            getString(R.string.filter_show) to "",
        )
        val adapter = ComponentAdapter(ListRow(), { it.key }, onClick = { model ->
            when (model.key) {
                0 -> pickType()
                1 -> pickGenre()
                2 -> pickQuality()
                3 -> pickCountry()
                4 -> pickSubtitles()
                else -> loadResults()
            }
        })
        list.adapter = adapter
        adapter.submit(filterModels(rows))
    }

    private fun typeLabel(id: String): String = getString(FILTER_TYPES.first { it.first == id }.second)

    private fun qualityLabel(): String? = quality?.let { "${it}p" }

    private fun pickType() {
        val types = filterTypes(hidden)
        val labels = types.map { getString(it.second) }
        showChoice(R.string.filter_type_title, labels, types.indexOfFirst { it.first == type }, withAny = false) { index ->
            setType(types[index].first)
            showPick()
        }
    }

    /** A genre that does not fit the new type is dropped. */
    private fun setType(next: String) {
        type = next
        if (!genreFits(genreType, type)) clearGenre()
    }

    private fun clearGenre() {
        genreId = null
        genreTitle = null
        genreType = null
    }

    /** A picked value that a switch hides by now goes back to "any", the type to the first one. */
    private fun dropHiddenPicks() {
        val now = hidden
        val typeHidden = now.hidesWhole(type = type)
        val genreHidden = genreId?.let { now.hidesWhole(genreId = it) } == true
        val countryHidden = countryId?.let { now.hidesWhole(countryId = it) } == true
        if (!typeHidden && !genreHidden && !countryHidden) return
        if (genreHidden) clearGenre()
        if (countryHidden) {
            countryId = null
            countryTitle = null
        }
        if (typeHidden) setType(filterTypes(now).first().first)
        if (phase == Phase.PICK) showPick()
    }

    override fun onResume() {
        super.onResume()
        dropHiddenPicks()
    }

    private fun pickGenre() {
        genres.open { stored ->
            val options = stored.filter { genreFits(it.genreType, type) && !hidden.hidesWhole(genreId = it.id) }
            showChoice(R.string.filter_genre_title, options.map { it.title }, options.indexOfFirst { it.id == genreId }) { index ->
                genreId = options.getOrNull(index)?.id
                genreTitle = options.getOrNull(index)?.title
                genreType = options.getOrNull(index)?.genreType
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
        countries.open { stored ->
            val options = stored.filterNot { hidden.hidesWhole(countryId = it.id) }
            showChoice(R.string.filter_country_title, options.map { it.title }, options.indexOfFirst { it.id == countryId }) { index ->
                countryId = options.getOrNull(index)?.id
                countryTitle = options.getOrNull(index)?.title
                showPick()
            }
        }
    }

    private fun pickSubtitles() {
        subtitles.open { options ->
            showChoice(R.string.filter_subtitles_title, options.map { it.title }, options.indexOfFirst { it.id == subtitlesId }) { index ->
                subtitlesId = options.getOrNull(index)?.id
                subtitlesTitle = options.getOrNull(index)?.title
                showPick()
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
        ChoiceDialog.single(this, getString(titleRes), items, if (checked >= 0) checked + offset else 0) { which ->
            onPick(which - offset)
        }
    }

    private fun loadResults() {
        phase = Phase.RESULTS
        titleView.setText(R.string.filter_results)
        list.setUpVerticalList(6)
        if (resultsDim == null) resultsDim = NavigationDim.attach(list)
        emptyView.fadeVisible(false)
        val app = application as TushflixApp
        val type = type
        val genre = genreId?.toString()
        val quality = quality
        val country = countryId
        val subs = subtitlesId
        val key = filterResultsKey(type, genreId, quality, country, subs)
        val items = mutableListOf<Item>()
        val adapter = ItemCardsAdapter(items) { id ->
            if (id > 0) {
                startActivity(Intent(this, InfoActivity::class.java).apply {
                    putExtra("item_id", id)
                })
            }
        }
        list.adapter = adapter
        val applier = filmApplier(adapter.asNotifier(), items)
        var failed: Boolean? = null
        var stored = 0
        // The stored list arrived, its films decoded, or the stream is broken.
        var read = false
        var broken = false
        // The store has rows after the sync, they may still be on the way here.
        var rowsStored = false
        // Text only when no card shows: "all hidden" when rows are stored, else error after a failed
        // first fetch, empty after a good one.
        fun showState() {
            // Rows that arrived and are all hidden are an answer also while the sync runs.
            val answered = stored > 0 || firstLoadSynced(failed != null, read, broken, rowsStored, stored)
            if (items.isNotEmpty() || !answered) {
                emptyView.fadeVisible(false)
                return
            }
            emptyView.setText(
                when {
                    stored > 0 -> R.string.hidden_content_all
                    failed == true -> R.string.error_server
                    else -> R.string.search_empty
                },
            )
            emptyView.fadeVisible(true)
        }
        resultsJob?.cancel()
        resultsJob = lifecycleScope.launch {
            DblayerStore.ready.await()
            try {
                val films = local.filmStream(key, this)
                launch {
                    films.collect {
                        applier.deliverFilms(it)
                        read = read || it.revision != null || it.broken
                        broken = it.broken
                        stored = it.stored
                        showState()
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "open stream failed: $key", e)
                read = true
                broken = true
            }
            val result = local.syncList(key, Ttl.FILTER_RESULTS) {
                app.apiClient.catalog.getItems(
                    type = type,
                    genre = genre,
                    quality = quality,
                    country = country,
                    subtitles = subs,
                ).items.orEmpty().map { local.encode(it, Item.serializer()) }
            }
            result.exceptionOrNull()?.let { Log.w(TAG, "sync failed: $key", it) }
            rowsStored = local.hasStoredRows(key)
            failed = result.isFailure
            showState()
        }
    }

    private companion object {
        val QUALITIES = listOf("480", "720", "1080")
    }
}
