package pub.tushflix.ui

import android.content.Intent
import android.os.Bundle
import android.util.TypedValue
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.Toast
import pub.tushflix.ui.components.ChoiceDialog
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.noma4i.dblayer.AccountScope
import com.noma4i.dblayer.Projected
import com.noma4i.dblayer.eq
import com.noma4i.dblayer.models.HistoryEntry as DbHistoryEntry
import com.noma4i.dblayer.models.ListMeta
import java.util.Calendar
import java.util.TimeZone
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield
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
import pub.tushflix.ui.components.Pill
import pub.tushflix.ui.components.PillModel
import pub.tushflix.ui.components.PillStyle
import pub.tushflix.ui.components.PosterCard
import pub.tushflix.ui.components.PosterCardModel

/**
 * Watch history, local-first, in tabs (spec 07-ui-redesign W5.8). Rows stream from the DBlayer store
 * and the stream edits the list in place; a REST page upserts into the store. Page 1 is skipped
 * while its stored rows are fresh. A tab with few cards pulls API pages one at a time. Row click
 * opens InfoActivity; long press or MENU offers removal from the history.
 */
class HistoryActivity : TushflixActivity() {

    private lateinit var list: RecyclerView
    private lateinit var emptyView: TextView
    private val applier = ProjectionApplier<DbHistoryEntry, DbHistoryEntry>(
        notifier = SubmitNotifier,
        map = { it },
        key = {
            listOf(
                it.apiId, it.mediaId, it.itemType, it.season, it.episode,
                it.title, it.poster, it.year, it.time, it.duration, it.finished, it.lastSeen,
            )
        },
    )
    private val rows: List<DbHistoryEntry> get() = applier.items

    private var tab = HistoryTab.ALL_MOVIES

    /** Card order of each tab: set by the first delivery after the tab opens, dropped on a tab switch. */
    private val visibleKeys = HashMap<HistoryTab, List<Long>>()
    private var displayed: List<DbHistoryEntry> = emptyList()
    private var page = 1
    private var loading = false
    private var delivered = false
    private var firstLoadDone = false
    private var failed = false
    private var exhausted = false
    private var fillBudget = MAX_FILL_PAGES
    private lateinit var adapter: HistoryGridAdapter
    private lateinit var tabsAdapter: ComponentAdapter<PillModel>

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_history)

        list = findViewById(R.id.history_list)
        emptyView = findViewById(R.id.history_empty)

        setUpTabs()
        adapter = HistoryGridAdapter(
            onClick = { model -> rowOf(model)?.let { openItem(it.apiId.toInt()) } },
            onLongClick = { model ->
                rowOf(model)?.let(::showRowMenu)
                true
            },
        )
        val grid = GridLayoutManager(this, GRID_COLUMNS)
        grid.spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
            override fun getSpanSize(position: Int): Int =
                if ((list.adapter as? HistoryGridAdapter)?.isHeader(position) == true) GRID_COLUMNS else 1
        }
        list.layoutManager = grid
        list.itemAnimator = null
        attachTouchFocusSync(list)
        NavigationDim.attach(list)
        list.adapter = adapter
        list.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                val lm = rv.layoutManager as GridLayoutManager
                if (!loading && !exhausted && lm.findLastCompletelyVisibleItemPosition() >= adapter.itemCount - 3) {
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
                maybeFill()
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
                exhausted = false
                loadPage()
            }
        }
    }

    /** The tab row: SECONDARY pills, the selected one underlined. */
    private fun setUpTabs() {
        val row = findViewById<RecyclerView>(R.id.history_tabs)
        tabsAdapter = ComponentAdapter(Pill(), { it.key }, { model -> selectTab(model.key as HistoryTab) })
        row.layoutManager = LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        row.itemAnimator = null
        row.adapter = tabsAdapter
        submitTabs()
    }

    private fun submitTabs() {
        tabsAdapter.submit(
            HistoryTab.entries.map {
                PillModel(key = it, label = getString(it.labelRes), style = PillStyle.SECONDARY, selected = it == tab)
            },
        )
    }

    /** A new tab starts with its own card order and a fresh page budget. */
    private fun selectTab(next: HistoryTab) {
        if (next == tab) return
        tab = next
        visibleKeys.remove(next)
        fillBudget = MAX_FILL_PAGES
        submitTabs()
        submitRows()
        updateEmpty()
        maybeFill()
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
                if (applied) maybeFill()
            }
        }
    }

    /** The first delivery of a tab fixes its card order; later ones keep it (spec L6.8). */
    private fun submitRows() {
        val tabRows = historyRows(rows, tab, FIELDS)
        val ordered = orderForDisplay(visibleKeys[tab].orEmpty(), tabRows) { historyRowKey(it, tab, FIELDS) }
        visibleKeys[tab] = ordered.map { historyRowKey(it, tab, FIELDS) }
        displayed = ordered
        val cells = historyCells(ordered, FIELDS, TimeZone.getDefault(), ::dateText)
        adapter.submit(
            cells.map { cell ->
                when (cell) {
                    is HistoryCell.Header -> cell
                    is HistoryCell.Card -> HistoryCell.Card(cell.row.toCardModel())
                }
            },
        )
    }

    /** Day header text "day month-name year" of a lastSeen in epoch seconds. */
    private fun dateText(epochSeconds: Long): String {
        val cal = Calendar.getInstance().apply { timeInMillis = epochSeconds * 1000L }
        val month = resources.getStringArray(R.array.history_months)[cal.get(Calendar.MONTH)]
        return getString(R.string.history_date, cal.get(Calendar.DAY_OF_MONTH), month, cal.get(Calendar.YEAR))
    }

    private fun updateEmpty() {
        if (displayed.isNotEmpty()) {
            emptyView.visibility = View.GONE
            if (list.adapter !== adapter) list.adapter = adapter
            return
        }
        if (!delivered) return
        if (rows.isEmpty() && !firstLoadDone) {
            // Nothing stored and the first page is loading: empty row blocks, no text.
            emptyView.visibility = View.GONE
            if (list.adapter !is PlaceholderCardsAdapter) {
                list.adapter = PlaceholderCardsAdapter(CardWidth.FILL, PLACEHOLDER_ROWS)
            }
            return
        }
        if (list.adapter !== adapter) list.adapter = adapter
        if (loading && !failed) {
            emptyView.visibility = View.GONE
            return
        }
        emptyView.setText(if (failed) R.string.error_server else R.string.history_empty)
        emptyView.visibility = View.VISIBLE
    }

    /** A tab with fewer than [FILL_TARGET] cards pulls the next page, one at a time, up to [MAX_FILL_PAGES]. */
    private fun maybeFill() {
        if (loading || !firstLoadDone || exhausted || failed) return
        if (displayed.size >= FILL_TARGET || fillBudget <= 0) return
        fillBudget--
        loadPage()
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
                    val entries = app.apiClient.catalog.getHistory(requestPage).history.orEmpty()
                    if (entries.isEmpty()) exhausted = true
                    entries.forEach { Prefetch.upsertHistory(it) }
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
            // Let the store stream deliver the page before the next fill decision.
            yield()
            maybeFill()
        }
    }

    private fun showRowMenu(row: DbHistoryEntry) {
        ChoiceDialog.single(this, null, listOf(getString(R.string.history_remove)), -1) { removeFromHistory(row) }
    }

    /** Every stored row of the item first, then REST; a failed call recreates the rows and shows the error toast. */
    private fun removeFromHistory(row: DbHistoryEntry) {
        val app = application as TushflixApp
        val apiId = row.apiId
        val removed = rows.filter { it.apiId == apiId }.ifEmpty { listOf(row) }
        lifecycleScope.launch {
            removed.forEach { it.destroy() }
            try {
                app.apiClient.catalog.clearItemHistory(apiId.toInt())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.e("TushflixHistory", "clearItemHistory failed id=$apiId", e)
                removed.forEach {
                    DbHistoryEntry.create(
                        it.apiId, it.title, it.poster, it.year, it.time, it.duration, it.finished, it.lastSeen,
                        mediaId = it.mediaId, itemType = it.itemType, season = it.season, episode = it.episode,
                    )
                }
                Toast.makeText(this@HistoryActivity, R.string.error_server, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun rowOf(model: PosterCardModel): DbHistoryEntry? =
        displayed.firstOrNull { historyRowKey(it, tab, FIELDS) == model.key }

    private fun openItem(itemId: Int) {
        if (itemId <= 0) return
        startActivity(Intent(this, InfoActivity::class.java).apply { putExtra("item_id", itemId) })
    }

    /**
     * The card model of one stored row: title, "year · watched of total" meta and the progress.
     * The episodes tab starts the meta with "s01e02 · " for a row with a season.
     */
    private fun DbHistoryEntry.toCardModel(): PosterCardModel {
        val watched = time.toInt()
        val total = duration.toInt()
        val base = historyMetaText(year?.toInt(), watched, total, getString(R.string.history_time_of))
        val meta = if (tab == HistoryTab.ALL_EPISODES && season > 0) {
            val code = getString(R.string.history_episode_prefix, season.toInt(), episode.toInt())
            if (base.isEmpty()) code else "$code \u00b7 $base"
        } else {
            base
        }
        return PosterCardModel(
            key = historyRowKey(this, tab, FIELDS),
            posterUrl = poster?.takeIf { it.isNotBlank() },
            title = splitTitle(title).first,
            meta = meta,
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
            val row = list.focusedPosition()?.let(adapter::cardPosition)?.let(displayed::getOrNull)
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
        const val FILL_TARGET = 24
        const val MAX_FILL_PAGES = 10
        val FIELDS = HistoryFields<DbHistoryEntry>(
            apiId = { it.apiId },
            mediaId = { it.mediaId },
            itemType = { it.itemType },
            lastSeen = { it.lastSeen },
        )
    }
}

/**
 * Grid adapter of the History screen: a day header row (plain text, spans the grid) or a
 * [PosterCard]. [submit] diffs by cell key, so a delivery edits cards in place and keeps focus.
 */
internal class HistoryGridAdapter(
    private val onClick: (PosterCardModel) -> Unit,
    private val onLongClick: (PosterCardModel) -> Boolean,
) : RecyclerView.Adapter<ComponentHolder>() {

    private val card = PosterCard(CardWidth.FILL)
    private var cells: List<HistoryCell<PosterCardModel>> = emptyList()

    fun submit(next: List<HistoryCell<PosterCardModel>>) {
        val old = cells
        val diff = DiffUtil.calculateDiff(object : DiffUtil.Callback() {
            override fun getOldListSize() = old.size
            override fun getNewListSize() = next.size
            override fun areItemsTheSame(oldPosition: Int, newPosition: Int) = cellKey(old[oldPosition]) == cellKey(next[newPosition])
            override fun areContentsTheSame(oldPosition: Int, newPosition: Int) = old[oldPosition] == next[newPosition]
        })
        cells = next
        diff.dispatchUpdatesTo(this)
    }

    fun isHeader(position: Int): Boolean = cells.getOrNull(position) is HistoryCell.Header

    /** Index among the cards (headers not counted) of the cell at [position], or null for a header. */
    fun cardPosition(position: Int): Int? =
        if (cells.getOrNull(position) is HistoryCell.Card) cells.subList(0, position).count { it is HistoryCell.Card } else null

    override fun getItemCount(): Int = cells.size

    override fun getItemViewType(position: Int): Int = if (isHeader(position)) VIEW_HEADER else VIEW_CARD

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ComponentHolder {
        if (viewType == VIEW_HEADER) return ComponentHolder(headerView(parent))
        val holder = ComponentHolder(card.create(parent))
        holder.itemView.setOnClickListener { holder.cardOrNull()?.let(onClick) }
        holder.itemView.setOnLongClickListener { holder.cardOrNull()?.let(onLongClick) ?: false }
        return holder
    }

    override fun onBindViewHolder(holder: ComponentHolder, position: Int) {
        when (val cell = cells[position]) {
            is HistoryCell.Header -> (holder.itemView as TextView).text = cell.text
            is HistoryCell.Card -> card.bind(holder.itemView, cell.row)
        }
    }

    override fun onViewRecycled(holder: ComponentHolder) {
        if (holder.itemViewType == VIEW_CARD) card.unbind(holder.itemView)
    }

    private fun ComponentHolder.cardOrNull(): PosterCardModel? =
        (cells.getOrNull(bindingAdapterPosition) as? HistoryCell.Card)?.row

    private fun headerView(parent: ViewGroup): TextView {
        val res = parent.resources
        return TextView(parent.context).apply {
            layoutParams = RecyclerView.LayoutParams(RecyclerView.LayoutParams.MATCH_PARENT, RecyclerView.LayoutParams.WRAP_CONTENT)
            setTextColor(res.getColor(R.color.tushflix_text_muted, parent.context.theme))
            setTextSize(TypedValue.COMPLEX_UNIT_PX, res.getDimension(R.dimen.text_body))
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setPadding(0, res.getDimensionPixelSize(R.dimen.space_lg), 0, res.getDimensionPixelSize(R.dimen.space_md))
            isFocusable = false
        }
    }

    private fun cellKey(cell: HistoryCell<PosterCardModel>): Any = when (cell) {
        is HistoryCell.Header -> "h${cell.day}"
        is HistoryCell.Card -> cell.row.key
    }

    private companion object {
        const val VIEW_HEADER = 0
        const val VIEW_CARD = 1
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
