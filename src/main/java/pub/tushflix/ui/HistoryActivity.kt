package pub.tushflix.ui

import android.content.Intent
import android.os.Bundle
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
import pub.tushflix.ui.components.fadeVisible
import pub.tushflix.ui.components.setUpVerticalList

/** The fields of a stored history row that the tabs read. */
internal val HISTORY_FIELDS = HistoryFields<DbHistoryEntry>(
    apiId = { it.apiId },
    itemType = { it.itemType },
    lastSeen = { it.lastSeen },
)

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

    private var tab = HistoryTab.ALL

    /** The underlined tab: moves at once on focus, while [tab] (the shown cards) follows after the debounce. */
    private var markedTab = HistoryTab.ALL
    private val tabSwitch by lazy {
        TabSwitch<HistoryTab>(lifecycleScope, TabSwitch.DEBOUNCE_MS) { next ->
            swapTab(tab, next) { crossfade.swap(list) { selectTab(it) } }
        }
    }
    private val crossfade = SnapshotCrossfade()
    private var shownTabs: List<HistoryTab> = emptyList()
    private lateinit var tabsRow: RecyclerView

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
        holdFirstFrame()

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
        list.setUpVerticalList(GRID_COLUMNS)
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

    override fun onDestroy() {
        crossfade.drop()
        super.onDestroy()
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

    /** The tab row: SECONDARY pills, the selected one underlined; a tab is selected when it gets focus. */
    private fun setUpTabs() {
        tabsRow = findViewById(R.id.history_tabs)
        tabsAdapter = ComponentAdapter(
            Pill(),
            { it.key },
            { model ->
                val key = model.key as HistoryTab
                mark(key)
                tabSwitch.click(key)
            },
            onFocus = { model ->
                val key = model.key as HistoryTab
                mark(key)
                tabSwitch.focus(key)
            },
        )
        tabsRow.layoutManager = LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        tabsRow.itemAnimator = null
        tabsRow.adapter = tabsAdapter
        submitTabs()
    }

    /** The visible tabs of the stored rows; a selected tab that vanished falls back to the "all" tab. */
    private fun submitTabs() {
        shownTabs = visibleTabs(rows, HISTORY_FIELDS)
        if (tab !in shownTabs) {
            tab = HistoryTab.ALL
            markedTab = tab
            visibleKeys.remove(tab)
            fillBudget = MAX_FILL_PAGES
        }
        tabsAdapter.submit(
            shownTabs.map {
                PillModel(key = it, label = getString(it.labelRes), style = PillStyle.SECONDARY, selected = it == markedTab)
            },
        )
    }

    /** Moves the underline to [next] at once. */
    private fun mark(next: HistoryTab) {
        if (next == markedTab) return
        markedTab = next
        submitTabs()
    }

    /**
     * DPAD_DOWN from a tab enters the grid at its first card; DPAD_UP from the first grid row
     * returns to the selected tab.
     */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) {
            val inTabs = tabsRow.findFocus() != null
            if (event.keyCode == KeyEvent.KEYCODE_DPAD_DOWN && inTabs && adapter.itemCount > 0) {
                list.scrollToPosition(0)
                val first = list.findViewHolderForAdapterPosition(0)?.itemView
                if (first != null && first.requestFocus()) return true
            }
            val position = list.focusedPosition()
            if (event.keyCode == KeyEvent.KEYCODE_DPAD_UP && position != null && position < GRID_COLUMNS) {
                val selected = tabsRow.findViewHolderForAdapterPosition(shownTabs.indexOf(tab).coerceAtLeast(0))?.itemView
                if (selected != null && selected.requestFocus()) return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    /** A new tab starts with its own card order and a fresh page budget. */
    private fun selectTab(next: HistoryTab) {
        if (next == tab) return
        tab = next
        visibleKeys.remove(next)
        fillBudget = MAX_FILL_PAGES
        submitTabs()
        submitRows()
        list.scrollToPosition(0)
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
                    submitTabs()
                    submitRows()
                }
                updateEmpty()
                if (applied) maybeFill()
            }
        }
    }

    /** The first delivery of a tab fixes its card order; later ones keep it (spec L6.8). */
    private fun submitRows() {
        val tabRows = historyRows(rows, tab, HISTORY_FIELDS)
        val ordered = orderForDisplay(visibleKeys[tab].orEmpty(), tabRows) { it.apiId }
        visibleKeys[tab] = ordered.map { it.apiId }
        displayed = ordered
        adapter.submit(ordered.map { it.toCardModel() })
    }

    private fun updateEmpty() {
        if (displayed.isNotEmpty()) {
            emptyView.fadeVisible(false)
            if (list.adapter !== adapter) list.adapter = adapter
            contentBound()
            return
        }
        if (!delivered) return
        if (rows.isEmpty() && !firstLoadDone) {
            // Nothing stored and the first page is loading: empty row blocks, no text.
            emptyView.fadeVisible(false)
            if (list.adapter !is PlaceholderCardsAdapter) {
                list.adapter = PlaceholderCardsAdapter(CardWidth.FILL, PLACEHOLDER_ROWS)
            }
            contentBound()
            return
        }
        if (list.adapter !== adapter) list.adapter = adapter
        contentBound()
        if (loading && !failed) {
            emptyView.fadeVisible(false)
            return
        }
        emptyView.setText(if (failed) R.string.error_server else R.string.history_empty)
        emptyView.fadeVisible(true)
    }

    /** The first delivery of the shown tab is decided: the first frame may draw, the old tab snapshot may fade. */
    private fun contentBound() {
        contentReady()
        crossfade.ready()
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
        displayed.firstOrNull { it.apiId == model.key }

    private fun openItem(itemId: Int) {
        if (itemId <= 0) return
        startActivity(Intent(this, InfoActivity::class.java).apply { putExtra("item_id", itemId) })
    }

    /**
     * The card model of one stored row: title, "date and episode or year" meta and the progress.
     */
    private fun DbHistoryEntry.toCardModel(): PosterCardModel {
        val watched = time.toInt()
        val total = duration.toInt()
        val meta = historyCardMeta(
            lastSeen = lastSeen,
            zone = TimeZone.getDefault(),
            shortMonths = resources.getStringArray(R.array.history_months_short).asList(),
            season = season.toInt(),
            episode = episode.toInt(),
            year = year?.toInt(),
        )
        return PosterCardModel(
            key = apiId,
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
        const val FILL_TARGET = 24
        const val MAX_FILL_PAGES = 10
    }
}

/**
 * Grid adapter of the History screen: one [PosterCard] per model. [submit] diffs by model key, so a
 * delivery edits cards in place and keeps focus.
 */
internal class HistoryGridAdapter(
    private val onClick: (PosterCardModel) -> Unit,
    private val onLongClick: (PosterCardModel) -> Boolean,
) : RecyclerView.Adapter<ComponentHolder>() {

    private val card = PosterCard(CardWidth.FILL)
    private var cards: List<PosterCardModel> = emptyList()

    fun submit(next: List<PosterCardModel>) {
        val old = cards
        val diff = DiffUtil.calculateDiff(object : DiffUtil.Callback() {
            override fun getOldListSize() = old.size
            override fun getNewListSize() = next.size
            override fun areItemsTheSame(oldPosition: Int, newPosition: Int) = old[oldPosition].key == next[newPosition].key
            override fun areContentsTheSame(oldPosition: Int, newPosition: Int) = old[oldPosition] == next[newPosition]
        })
        cards = next
        diff.dispatchUpdatesTo(this)
    }

    override fun getItemCount(): Int = cards.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ComponentHolder {
        val holder = ComponentHolder(card.create(parent))
        holder.itemView.setOnClickListener { holder.cardOrNull()?.let(onClick) }
        holder.itemView.setOnLongClickListener { holder.cardOrNull()?.let(onLongClick) ?: false }
        return holder
    }

    override fun onBindViewHolder(holder: ComponentHolder, position: Int) = card.bind(holder.itemView, cards[position])

    override fun onViewRecycled(holder: ComponentHolder) = card.unbind(holder.itemView)

    private fun ComponentHolder.cardOrNull(): PosterCardModel? =
        bindingAdapterPosition.takeIf { it != RecyclerView.NO_POSITION }?.let(cards::getOrNull)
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
