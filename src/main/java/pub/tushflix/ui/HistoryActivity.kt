package pub.tushflix.ui

import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.Toast
import pub.tushflix.ui.components.ChoiceDialog
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.noma4i.dblayer.AccountScope
import com.noma4i.dblayer.Projected
import com.noma4i.dblayer.eq
import com.noma4i.dblayer.models.HistoryEntry as DbHistoryEntry
import com.noma4i.dblayer.models.ListMeta
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import pub.tushflix.R
import pub.tushflix.TushflixApp
import pub.tushflix.data.DblayerStore
import pub.tushflix.data.Prefetch
import pub.tushflix.data.Ttl
import pub.tushflix.data.isStale
import pub.tushflix.ui.components.CardWidth
import pub.tushflix.ui.components.ComponentAdapter
import pub.tushflix.ui.components.NavigationDim
import pub.tushflix.ui.components.ComponentHolder
import pub.tushflix.ui.components.PosterCard
import pub.tushflix.ui.components.PosterCardModel

/**
 * Watch history, local-first. Rows stream from the DBlayer store and the stream edits the list in
 * place; a REST page upserts into the store. Page 1 is skipped while its stored rows are fresh.
 * Row click opens InfoActivity; long press or MENU offers removal from the history.
 */
class HistoryActivity : FragmentActivity() {

    private lateinit var list: RecyclerView
    private lateinit var emptyView: TextView
    private val applier = ProjectionApplier<DbHistoryEntry, DbHistoryEntry>(
        notifier = SubmitNotifier,
        map = { it },
        key = { listOf(it.apiId, it.title, it.poster, it.year, it.time, it.duration, it.finished) },
    )
    private val rows: List<DbHistoryEntry> get() = applier.items

    /** Card order of the visible screen: set from onStart on, null until rows exist. */
    private var visibleKeys: List<Long>? = null
    private var displayed: List<DbHistoryEntry> = emptyList()
    private var page = 1
    private var loading = false
    private var delivered = false
    private var firstLoadDone = false
    private var failed = false
    private lateinit var adapter: ComponentAdapter<PosterCardModel>

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_history)

        list = findViewById(R.id.history_list)
        emptyView = findViewById(R.id.history_empty)

        adapter = ComponentAdapter(
            component = PosterCard(CardWidth.FILL),
            key = { it.key },
            onClick = { model -> rowOf(model)?.let { openItem(it.apiId.toInt()) } },
            onLongClick = { model ->
                rowOf(model)?.let(::showRowMenu)
                true
            },
        )
        list.layoutManager = GridLayoutManager(this, GRID_COLUMNS)
        attachTouchFocusSync(list)
        NavigationDim.attach(list)
        list.adapter = adapter
        list.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                val lm = rv.layoutManager as GridLayoutManager
                if (!loading && lm.findLastCompletelyVisibleItemPosition() >= rows.size - 3) {
                    loadPage()
                }
            }
        })
        lifecycleScope.launch {
            DblayerStore.ready.await()
            openStream()
            val meta = ListMeta.where(ListMeta.listKey eq META_KEY).read().firstOrNull()
            if (isStale(meta?.fetchedAt, System.currentTimeMillis(), Ttl.HISTORY)) {
                loadPage()
            } else {
                page = 2
                firstLoadDone = true
                updateEmpty()
            }
        }
    }

    private var resumedOnce = false

    /** Back from the player: a stale or marked history reloads from page 1, a fresh one stays. */
    override fun onResume() {
        super.onResume()
        if (!resumedOnce) {
            resumedOnce = true
            return
        }
        if (loading || !firstLoadDone) return
        lifecycleScope.launch {
            val meta = ListMeta.where(ListMeta.listKey eq META_KEY).read().firstOrNull()
            if (isStale(meta?.fetchedAt, System.currentTimeMillis(), Ttl.HISTORY)) {
                page = 1
                loadPage()
            }
        }
    }

    private fun openStream() {
        val stream = Projected(AccountScope.current().stream(DbHistoryEntry.recent), DbHistoryEntry, lifecycleScope)
        lifecycleScope.launch {
            stream.projection.collect { projection ->
                val applied = applier.deliver(
                    projection.revision, projection.base, projection.lastEdits, projection.rows,
                )
                if (applied) {
                    delivered = true
                    submitRows()
                }
                updateEmpty()
            }
        }
    }

    /** The stored order (lastSeen desc) applies on each start; while visible the cards keep it. */
    override fun onStart() {
        super.onStart()
        visibleKeys = null
        if (rows.isNotEmpty()) submitRows()
    }

    private fun submitRows() {
        val ordered = orderForDisplay(visibleKeys.orEmpty(), rows) { it.apiId }
        visibleKeys = ordered.map { it.apiId }
        displayed = ordered
        adapter.submit(ordered.map { it.toCardModel() })
    }

    private fun updateEmpty() {
        if (rows.isNotEmpty()) {
            emptyView.visibility = View.GONE
            if (list.adapter !== adapter) list.adapter = adapter
            return
        }
        if (!delivered) return
        if (!firstLoadDone) {
            // Nothing stored and the first page is loading: empty row blocks, no text.
            emptyView.visibility = View.GONE
            if (list.adapter !is PlaceholderCardsAdapter) {
                list.adapter = PlaceholderCardsAdapter(CardWidth.FILL, PLACEHOLDER_ROWS)
            }
            return
        }
        if (list.adapter !== adapter) list.adapter = adapter
        emptyView.setText(if (failed) R.string.error_server else R.string.history_empty)
        emptyView.visibility = View.VISIBLE
    }

    private fun loadPage() {
        if (loading) return
        loading = true
        val app = application as TushflixApp
        val requestPage = page
        lifecycleScope.launch {
            try {
                if (requestPage == 1) {
                    Prefetch.syncHistoryFirstPage(app, Ttl.HISTORY).getOrThrow()
                } else {
                    app.apiClient.catalog.getHistory(requestPage).history.orEmpty()
                        .forEach { Prefetch.upsertHistory(it) }
                }
                page = requestPage + 1
                failed = false
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.e("TushflixHistory", "loadPage failed page=$requestPage", e)
                failed = true
            } finally {
                loading = false
                firstLoadDone = true
                updateEmpty()
            }
        }
    }

    private fun showRowMenu(row: DbHistoryEntry) {
        ChoiceDialog.single(this, null, listOf(getString(R.string.history_remove)), -1) { removeFromHistory(row) }
    }

    /** Local row first, then REST; a failed call recreates the row and shows the error toast. */
    private fun removeFromHistory(row: DbHistoryEntry) {
        val app = application as TushflixApp
        val apiId = row.apiId
        val title = row.title
        val poster = row.poster
        val year = row.year
        val time = row.time
        val duration = row.duration
        val finished = row.finished
        val lastSeen = row.lastSeen
        lifecycleScope.launch {
            row.destroy()
            try {
                app.apiClient.catalog.clearItemHistory(apiId.toInt())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.e("TushflixHistory", "clearItemHistory failed id=$apiId", e)
                DbHistoryEntry.create(apiId, title, poster, year, time, duration, finished, lastSeen)
                Toast.makeText(this@HistoryActivity, R.string.error_server, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun rowOf(model: PosterCardModel): DbHistoryEntry? = displayed.firstOrNull { it.apiId == model.key }

    private fun openItem(itemId: Int) {
        if (itemId <= 0) return
        startActivity(Intent(this, InfoActivity::class.java).apply { putExtra("item_id", itemId) })
    }

    /** The card model of one stored row: title, "year · watched of total" meta and the progress. */
    private fun DbHistoryEntry.toCardModel(): PosterCardModel {
        val watched = time.toInt()
        val total = duration.toInt()
        return PosterCardModel(
            key = apiId,
            posterUrl = poster?.takeIf { it.isNotBlank() },
            title = splitTitle(title).first,
            meta = historyMetaText(year?.toInt(), watched, total, getString(R.string.history_time_of)),
            progress = when {
                finished -> 100
                total > 0 -> (watched * 100L / total).toInt().coerceIn(0, 100)
                else -> 0
            },
        )
    }

    /** MENU on a focused card opens its removal menu, as a long press does. */
    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_MENU) {
            val row = list.focusedPosition()?.let(displayed::getOrNull)
            if (row != null) {
                showRowMenu(row)
                return true
            }
        }
        return super.onKeyUp(keyCode, event)
    }

    private companion object {
        const val META_KEY = Prefetch.HISTORY_KEY
        const val PLACEHOLDER_ROWS = 6
        const val GRID_COLUMNS = 6
    }
}

/**
 * List notifier of a screen whose [ComponentAdapter] diffs a fresh model list itself: the
 * applier edits its list and the screen submits it after each delivery, so the steps need no call.
 */
internal object SubmitNotifier : ListNotifier {
    override fun inserted(index: Int) = Unit
    override fun changed(index: Int) = Unit
    override fun removed(index: Int, count: Int) = Unit
    override fun moved(from: Int, to: Int) = Unit
}

/** Empty poster cards shown while nothing is stored and the first fetch runs; they take no focus. */
internal class PlaceholderCardsAdapter(
    width: CardWidth,
    private val count: Int,
) : RecyclerView.Adapter<ComponentHolder>() {

    private val card = PosterCard(width)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ComponentHolder {
        val view = card.create(parent)
        view.isFocusable = false
        view.isFocusableInTouchMode = false
        return ComponentHolder(view)
    }

    override fun getItemCount(): Int = count

    override fun onBindViewHolder(holder: ComponentHolder, position: Int) = Unit
}

/**
 * Rows in the order of [visibleKeys]: deleted keys drop out, new keys follow at the end in row
 * order. An empty [visibleKeys] gives the row order.
 */
internal fun <T, K> orderForDisplay(visibleKeys: List<K>, rows: List<T>, key: (T) -> K): List<T> {
    val byKey = rows.associateBy(key)
    val kept = visibleKeys.mapNotNull { byKey[it] }
    val keptKeys = kept.mapTo(HashSet(), key)
    return kept + rows.filter { key(it) !in keptKeys }
}

/**
 * Meta line under a history poster: "year · watched of total". [ofWord] is the format
 * "%1$s of %2$s" (string history_time_of). No watched time -> year only; no year -> time only.
 */
internal fun historyMetaText(year: Int?, watchedSec: Int, totalSec: Int, ofWord: String): String {
    fun fmt(seconds: Int): String = "%d:%02d".format(seconds / 60, seconds % 60)
    val time = when {
        watchedSec <= 0 -> ""
        totalSec > 0 -> String.format(ofWord, fmt(watchedSec), fmt(totalSec))
        else -> fmt(watchedSec)
    }
    return listOfNotNull(year?.toString(), time.takeIf { it.isNotEmpty() }).joinToString(" · ")
}
