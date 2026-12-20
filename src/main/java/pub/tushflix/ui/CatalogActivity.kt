package pub.tushflix.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.view.View
import android.view.ViewTreeObserver
import android.widget.TextView
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import pub.tushflix.R
import pub.tushflix.TushflixApp
import pub.tushflix.model.Item
import pub.tushflix.ui.components.NavigationDim

/**
 * One catalog grid for the library menu. Extras: `title`, `type` ("" = all), `genre`, `sort`,
 * `watching` (new-episode mode: watching serials with `new` > 0, card badge "+N").
 * Pages of 50 load as the focus nears the end; the watching mode loads once. Card -> InfoActivity.
 */
class CatalogActivity : FragmentActivity() {

    private lateinit var list: RecyclerView
    private lateinit var emptyView: TextView
    private lateinit var adapter: ItemCardsAdapter
    private lateinit var source: CatalogSource

    private val items = mutableListOf<Item>()
    private val seen = HashSet<Int>()
    private var page = 0
    private var totalPages: Int? = null
    private var loading = false
    private var exhausted = false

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
        adapter = ItemCardsAdapter(items, { if (source.watching) newEpisodesBadge(it.newItem) else null }) { id ->
            startActivity(Intent(this, InfoActivity::class.java).apply { putExtra("item_id", id) })
        }
        list.adapter = adapter
        attachTouchFocusSync(list)
        NavigationDim.attach(list)
        list.viewTreeObserver.addOnGlobalFocusChangeListener(focusListener)
        loadPage(1)
    }

    override fun onDestroy() {
        list.viewTreeObserver.removeOnGlobalFocusChangeListener(focusListener)
        super.onDestroy()
    }

    private fun loadNextIfNeeded() {
        if (loading || exhausted || source.watching) return
        val focused = list.focusedPosition() ?: return
        if (shouldLoadNextPage(focused, items.size, page, totalPages)) loadPage(page + 1)
    }

    private fun loadPage(next: Int) {
        if (loading) return
        loading = true
        val catalog = (application as TushflixApp).apiClient.catalog
        lifecycleScope.launch {
            try {
                if (source.watching) {
                    addItems(withNewEpisodes(catalog.getWatching(WATCHING_TYPE, 1).items.orEmpty()))
                    exhausted = true
                } else {
                    val response = catalog.getItems(source.type, source.genre, source.sort, page = next)
                    page = next
                    totalPages = response.pagination?.total
                    val added = addItems(response.items.orEmpty())
                    if (added == 0 || response.items.isNullOrEmpty()) exhausted = true
                }
                if (items.isEmpty()) showMessage(R.string.search_empty)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "load failed source=$source page=$next", e)
                if (items.isEmpty()) showMessage(R.string.error_server)
            } finally {
                loading = false
            }
        }
    }

    /** Appends the new cards of [fresh] (valid id, not shown yet) and returns how many were added. */
    private fun addItems(fresh: List<Item>): Int {
        val added = fresh.filter { (it.id ?: 0) > 0 && seen.add(it.id ?: 0) }
        if (added.isEmpty()) return 0
        val start = items.size
        items.addAll(added)
        adapter.notifyItemRangeInserted(start, added.size)
        return added.size
    }

    private fun showMessage(text: Int) {
        emptyView.setText(text)
        emptyView.visibility = View.VISIBLE
    }

    companion object {
        const val EXTRA_TITLE = "title"
        const val EXTRA_TYPE = "type"
        const val EXTRA_GENRE = "genre"
        const val EXTRA_SORT = "sort"
        const val EXTRA_WATCHING = "watching"
        private const val COLUMNS = 6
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
