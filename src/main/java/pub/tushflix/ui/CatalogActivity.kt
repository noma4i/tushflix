package pub.tushflix.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.view.View
import android.view.ViewTreeObserver
import android.widget.TextView
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.noma4i.dblayer.models.ListEntry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import pub.tushflix.R
import pub.tushflix.TushflixApp
import pub.tushflix.data.DblayerStore
import pub.tushflix.data.Prefetch
import pub.tushflix.data.Ttl
import pub.tushflix.model.Item
import pub.tushflix.ui.components.CardWidth
import pub.tushflix.ui.components.NavigationDim

/**
 * One catalog grid for the library menu. Extras: `title`, `type` ("" = all), `genre`, `sort`,
 * `watching` (new-episode mode: stored watching serials with `new` > 0, card badge "+N").
 * Page 1 comes from the stored list (spec 08-local-first L6.10) and is edited in place; pages 2+ of
 * 50 load from REST as the focus nears the end, are appended and never stored. The watching mode
 * has no paging. Card -> InfoActivity.
 */
class CatalogActivity : TushflixActivity() {

    private lateinit var list: RecyclerView
    private lateinit var emptyView: TextView
    private lateinit var adapter: ItemCardsAdapter
    private lateinit var source: CatalogSource

    /** Stored page-1 cards; the applier edits this list. */
    private val page1 = mutableListOf<Item>()

    /** Cards of pages 2+, after [page1]; a page-1 delivery never touches them. */
    private val tail = mutableListOf<Item>()
    private val tailIds = HashSet<Int>()

    /** What the adapter shows: [page1] then [tail]. */
    private val shown: List<Item> = object : AbstractList<Item>() {
        override val size: Int get() = page1.size + tail.size
        override fun get(index: Int): Item = if (index < page1.size) page1[index] else tail[index - page1.size]
    }

    private var page = 1
    private var totalPages: Int? = null
    private var loading = false
    private var exhausted = false
    private var delivered = false
    private var synced = false
    private var failed = false

    private val focusListener = ViewTreeObserver.OnGlobalFocusChangeListener { _, _ -> loadNextIfNeeded() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_list)
        source = CatalogSource(
            type = intent.getStringExtra(EXTRA_TYPE).orEmpty(),
            genre = intent.getStringExtra(EXTRA_GENRE)?.takeIf { it.isNotEmpty() },
            sort = intent.getStringExtra(EXTRA_SORT)?.takeIf { it.isNotEmpty() },
            watching = intent.getBooleanExtra(EXTRA_WATCHING, false),
        )
        findViewById<TextView>(R.id.screen_title).text = intent.getStringExtra(EXTRA_TITLE).orEmpty()
        list = findViewById(R.id.screen_list)
        emptyView = findViewById(R.id.screen_empty)
        list.layoutManager = GridLayoutManager(this, COLUMNS)
        adapter = ItemCardsAdapter(shown, { if (source.watching) newEpisodesBadge(it.newItem) else null }) { id ->
            startActivity(Intent(this, InfoActivity::class.java).apply { putExtra("item_id", id) })
        }
        list.adapter = adapter
        attachTouchFocusSync(list)
        NavigationDim.attach(list)
        list.viewTreeObserver.addOnGlobalFocusChangeListener(focusListener)
        lifecycleScope.launch {
            DblayerStore.ready.await()
            start()
        }
    }

    override fun onDestroy() {
        list.viewTreeObserver.removeOnGlobalFocusChangeListener(focusListener)
        super.onDestroy()
    }

    /** Streams the stored page 1 into the grid, then syncs it when stale; the stream edits the cards. */
    private fun start() {
        val app = application as TushflixApp
        val key = if (source.watching) Prefetch.watchingKey(WATCHING_TYPE) else Prefetch.catalogKey(source)
        val applier = if (source.watching) {
            ProjectionApplier<ListEntry, Item>(NoNotifier, { app.localCatalog.decodeItem(it.payload) }, ::entryKey)
        } else {
            ProjectionApplier(adapter.asNotifier(), { app.localCatalog.decodeItem(it.payload) }, ::entryKey, page1)
        }
        val stream = app.localCatalog.listStream(key, lifecycleScope)
        lifecycleScope.launch {
            stream.projection.collect { projection ->
                val applied = applier.deliver(projection.revision, projection.base, projection.lastEdits, projection.rows)
                if (applied) {
                    delivered = true
                    if (source.watching) applyWatching(withNewEpisodes(applier.items))
                }
                render()
            }
        }
        lifecycleScope.launch {
            val result = if (source.watching) {
                Prefetch.syncWatching(app, WATCHING_TYPE, Ttl.WATCHING)
            } else {
                Prefetch.syncCatalog(app, source, Ttl.CATALOG)
            }
            failed = result.isFailure
            synced = true
            render()
        }
    }

    /** Edits [page1] to [fresh] through a diff, so the cards change in place. */
    private fun applyWatching(fresh: List<Item>) {
        val old = page1.toList()
        val diff = DiffUtil.calculateDiff(object : DiffUtil.Callback() {
            override fun getOldListSize() = old.size
            override fun getNewListSize() = fresh.size
            override fun areItemsTheSame(oldPos: Int, newPos: Int) = old[oldPos].id == fresh[newPos].id
            override fun areContentsTheSame(oldPos: Int, newPos: Int) = old[oldPos] == fresh[newPos]
        })
        page1.clear()
        page1.addAll(fresh)
        diff.dispatchUpdatesTo(adapter)
    }

    /** Cards when any are stored; placeholders while nothing is stored and the sync runs; else the message. */
    private fun render() {
        if (shown.isNotEmpty()) {
            emptyView.visibility = View.GONE
            if (list.adapter !== adapter) list.adapter = adapter
            return
        }
        if (!delivered && !synced) return
        if (!synced) {
            if (list.adapter !is PlaceholderCardsAdapter) {
                list.adapter = PlaceholderCardsAdapter(CardWidth.FILL, PLACEHOLDERS)
            }
            return
        }
        if (list.adapter !== adapter) list.adapter = adapter
        emptyView.setText(if (failed) R.string.error_server else R.string.search_empty)
        emptyView.visibility = View.VISIBLE
    }

    private fun loadNextIfNeeded() {
        if (loading || exhausted || source.watching) return
        val focused = list.focusedPosition() ?: return
        if (shouldLoadNextPage(focused, shown.size, page, totalPages)) loadNextPage()
    }

    /** Page 2+ from REST, appended after the stored cards; not stored. */
    private fun loadNextPage() {
        if (loading) return
        loading = true
        val next = page + 1
        val app = application as TushflixApp
        lifecycleScope.launch {
            try {
                val response = app.apiClient.catalog.getItems(source.type, source.genre, source.sort, page = next)
                page = next
                totalPages = response.pagination?.total
                addTail(response.items.orEmpty())
                if (response.items.isNullOrEmpty()) exhausted = true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "load failed source=$source page=$next", e)
            } finally {
                loading = false
            }
        }
    }

    /** Appends the cards of [fresh] with a valid id that no page shows yet. */
    private fun addTail(fresh: List<Item>) {
        val stored = page1.mapNotNullTo(HashSet()) { it.id }
        val added = fresh.filter { val id = it.id ?: 0; id > 0 && id !in stored && tailIds.add(id) }
        if (added.isEmpty()) return
        val start = shown.size
        tail.addAll(added)
        adapter.notifyItemRangeInserted(start, added.size)
    }

    private object NoNotifier : ListNotifier {
        override fun inserted(index: Int) = Unit
        override fun changed(index: Int) = Unit
        override fun removed(index: Int, count: Int) = Unit
        override fun moved(from: Int, to: Int) = Unit
    }

    companion object {
        const val EXTRA_TITLE = "title"
        const val EXTRA_TYPE = "type"
        const val EXTRA_GENRE = "genre"
        const val EXTRA_SORT = "sort"
        const val EXTRA_WATCHING = "watching"
        private const val COLUMNS = 6
        private const val PLACEHOLDERS = 18
        private const val WATCHING_TYPE = "serials"
        private const val TAG = "TushflixCatalog"

        /** The intent that opens the grid of [source] under [title]. */
        fun intent(context: Context, title: String, source: CatalogSource): Intent =
            Intent(context, CatalogActivity::class.java).apply {
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_TYPE, source.type)
                putExtra(EXTRA_GENRE, source.genre.orEmpty())
                putExtra(EXTRA_SORT, source.sort.orEmpty())
                putExtra(EXTRA_WATCHING, source.watching)
            }
    }
}
