package pub.tushflix.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.TextView
import androidx.core.view.doOnPreDraw
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.util.TimeZone
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus
import kotlinx.coroutines.withContext
import pub.tushflix.R
import pub.tushflix.TushflixApp
import pub.tushflix.data.CatalogView
import pub.tushflix.data.DblayerStore
import pub.tushflix.data.HiddenContent
import pub.tushflix.data.firstLoadSynced
import pub.tushflix.data.NewEpisodesViewStore
import pub.tushflix.data.Prefetch
import pub.tushflix.data.Ttl
import pub.tushflix.data.catalogPage
import pub.tushflix.model.Item
import pub.tushflix.ui.components.CardWidth
import pub.tushflix.ui.components.ComponentAdapter
import pub.tushflix.ui.components.ComponentHolder
import pub.tushflix.ui.components.NavigationDim
import pub.tushflix.ui.components.Pill
import pub.tushflix.ui.components.PillModel
import pub.tushflix.ui.components.PillStyle
import pub.tushflix.ui.components.fadeVisible
import pub.tushflix.ui.components.setUpVerticalList

/**
 * Calls [swap] only for a tab other than the [shown] one: a crossfade over unchanged rows leaves its
 * snapshot over the scrolling list and the texts double.
 */
internal fun <T> swapTab(shown: T, next: T, swap: (T) -> Unit) {
    if (next != shown) swap(next)
}

/**
 * One catalog grid for the library menu. Extras: `title`, `type` ("" = all), `genre`, `sort`,
 * `tab_set` (a row of pills above the grid, one of [TAB_SETS]: new episodes, spec 08-local-first
 * L6.12, or newest, L6.14; each tab is one source and is selected when it gets focus).
 * Page 1 comes from the stored list (spec 08-local-first L6.10) and is edited in place; pages 2+ of
 * 50 load from REST as the focus nears the end, are appended and never stored. Card -> InfoActivity.
 * New episodes only: a pill before the tabs switches between the grid and a list of series rows with
 * their last episode (L6.12a), and a gear on the title line opens the hidden content switches (L6.12c).
 * On every source the request and the stored list stay whole, only the shown cards drop the hidden
 * items (L7).
 */
class CatalogActivity : TushflixActivity() {

    private lateinit var list: RecyclerView
    private lateinit var emptyView: TextView
    private lateinit var adapter: ItemCardsAdapter
    private lateinit var rowsAdapter: EpisodeRowsAdapter
    private lateinit var source: CatalogSource
    private var view = CatalogView.GRID

    /** Null on every screen without the view switch. */
    private var viewStore: NewEpisodesViewStore? = null
    private var episodes: EpisodeLoader? = null

    /** The gear of the list settings; null on every screen without it. */
    private var gear: View? = null

    private val hiddenContent get() = (application as TushflixApp).hiddenContent.shown

    /** The switches the shown source was built with. */
    private lateinit var hidden: HiddenContent
    private var started = false

    /** The adapter of the chosen view. */
    private val content: RecyclerView.Adapter<ComponentHolder> get() = if (view == CatalogView.LIST) rowsAdapter else adapter
    private val columns: Int get() = if (view == CatalogView.LIST) 1 else COLUMNS

    /** Tab-row position of the first tab: 1 behind the view switch. */
    private val tabOffset: Int get() = if (viewStore != null) 1 else 0
    private var tabsAdapter: ComponentAdapter<PillModel>? = null
    private var tabsRow: RecyclerView? = null
    /** Every tab of the screen; [tabs] are the shown ones, without the hidden sources (L7.8). */
    private var allTabs: List<Pair<Int, CatalogSource>> = emptyList()
    private var tabs: List<Pair<Int, CatalogSource>> = emptyList()
    private var selectedTab = 0

    /** The underlined tab: moves at once on focus, while [selectedTab] (the shown cards) follows after the debounce. */
    private var markedTab = 0
    private val tabSwitch by lazy {
        TabSwitch<Int>(lifecycleScope, TabSwitch.DEBOUNCE_MS) { index ->
            swapTab(selectedTab, index) { crossfade.swap(list) { selectTab(it) } }
        }
    }
    private val crossfade = SnapshotCrossfade()

    /** Parent of every job of the shown source; cancelled when the tab changes. */
    private var sourceJob = Job()
    private var generation = 0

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

    /** Rows of the stored page 1, hidden ones included. */
    private var page1Stored = 0

    /** The store has rows of page 1 after the sync, they may still be on the way here. */
    private var rowsStored = false
    private var broken = false

    /** Pages loaded in the current run; a focus move near the end starts a new run. */
    private var extraPages = 0
    private var pageFailed = false

    private val focusListener = ViewTreeObserver.OnGlobalFocusChangeListener { _, _ -> loadNextIfNeeded() }
    private val layoutListener = ViewTreeObserver.OnGlobalLayoutListener { updateEpisodeWindow() }

    /** Sends the applier steps to the adapter of the view shown at that time. */
    private val notifier = object : ListNotifier {
        override fun inserted(index: Int) = content.notifyItemInserted(index)
        override fun changed(index: Int) = content.notifyItemChanged(index)
        override fun removed(index: Int, count: Int) = content.notifyItemRangeRemoved(index, count)
        override fun moved(from: Int, to: Int) = content.notifyItemMoved(from, to)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_list)
        holdFirstFrame()
        source = CatalogSource(
            type = intent.getStringExtra(EXTRA_TYPE).orEmpty(),
            genre = intent.getStringExtra(EXTRA_GENRE)?.takeIf { it.isNotEmpty() },
            sort = intent.getStringExtra(EXTRA_SORT)?.takeIf { it.isNotEmpty() },
        )
        findViewById<TextView>(R.id.screen_title).text = intent.getStringExtra(EXTRA_TITLE).orEmpty()
        list = findViewById(R.id.screen_list)
        emptyView = findViewById(R.id.screen_empty)
        adapter = ItemCardsAdapter(shown, onClick = ::openItem)
        hidden = hiddenContent.value
        val tabSet = intent.getStringExtra(EXTRA_TAB_SET)
        if (tabSet == TAB_SET_NEW_EPISODES) {
            setUpViewSwitch()
            setUpListSettings()
        }
        applyView()
        attachTouchFocusSync(list)
        NavigationDim.attach(list)
        list.viewTreeObserver.addOnGlobalFocusChangeListener(focusListener)
        TAB_SETS[tabSet]?.let { setUpTabs(it) }
        // Subscribed before any card stream: a change reloads before the old cards are filtered in place.
        lifecycleScope.launch { hiddenContent.collect(::applyHidden) }
        lifecycleScope.launch {
            DblayerStore.ready.await()
            started = true
            start()
        }
    }

    /**
     * A change of the switches shows the same source again, through the crossfade when on screen; a tab
     * that became hidden gives way to the first one.
     */
    private fun applyHidden(next: HiddenContent) {
        if (next == hidden) return
        hidden = next
        showTabs()
        if (!started) return
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            crossfade.swap(list) { reload(source) }
        } else {
            reload(source)
        }
    }

    private fun openItem(id: Int) {
        startActivity(Intent(this, InfoActivity::class.java).apply { putExtra("item_id", id) })
    }

    /** Restores the chosen view and builds the list view with its episode loader. */
    private fun setUpViewSwitch() {
        val app = application as TushflixApp
        val store = NewEpisodesViewStore(this)
        viewStore = store
        view = store.load()
        val loader = EpisodeLoader(
            lifecycleScope,
            watch = { id, emit ->
                app.localCatalog.itemStream(id.toLong(), this).projection.collect { delivery ->
                    val row = delivery.rows.firstOrNull() ?: return@collect
                    try {
                        emit(withContext(Dispatchers.Default) { EpisodeCell(lastEpisode(app.localCatalog.decodeItem(row.payload))) })
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.e(TAG, "decode failed item=$id", e)
                    }
                }
            },
            sync = { id ->
                syncStoredItem(app.localCatalog, app.apiClient, id, Ttl.ITEM)
                    .onFailure { Log.e(TAG, "episode load failed item=$id", it) }
            },
            onChanged = { id -> rowsAdapter.episodeArrived(id) },
        )
        episodes = loader
        val months = resources.getStringArray(R.array.history_months_short).asList()
        rowsAdapter = EpisodeRowsAdapter(
            shown,
            cellOf = loader::cell,
            dateOf = { updateDateText(it.updatedAt, TimeZone.getDefault(), months) },
            onClick = ::openItem,
        )
        list.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) = updateEpisodeWindow()
        })
        list.viewTreeObserver.addOnGlobalLayoutListener(layoutListener)
    }

    /** Puts the gear of the hidden content at the end of the title line. */
    private fun setUpListSettings() {
        val container = findViewById<ViewGroup>(R.id.screen_title_end)
        val pill = Pill()
        val button = pill.create(container)
        pill.bind(
            button,
            PillModel(
                key = GEAR_KEY,
                iconRes = R.drawable.ic_nav_settings,
                label = getString(R.string.list_settings),
                style = PillStyle.ICON,
            ),
        )
        button.setOnClickListener { openHiddenContentDialog(this, button) }
        container.addView(button)
        container.visibility = View.VISIBLE
        gear = button
    }

    /** Tells the loader which rows are on screen; none outside the list view. */
    private fun updateEpisodeWindow() {
        val loader = episodes ?: return
        val layout = list.layoutManager as? LinearLayoutManager
        if (view != CatalogView.LIST || list.adapter !== rowsAdapter || layout == null) {
            loader.show(emptyList())
            return
        }
        val window = episodeWindow(layout.findFirstVisibleItemPosition(), layout.findLastVisibleItemPosition(), shown.size)
        loader.show(window.mapNotNull { index -> shown[index].id?.takeIf { it > 0 } })
    }

    /** Puts the layout and adapter of the chosen view on the list. */
    private fun applyView() {
        list.setUpVerticalList(columns)
        list.adapter = content
    }

    /** Switches grid and list over the same cards, through the crossfade. */
    private fun toggleView() {
        val store = viewStore ?: return
        val first = (list.layoutManager as LinearLayoutManager).findFirstVisibleItemPosition()
        view = if (view == CatalogView.GRID) CatalogView.LIST else CatalogView.GRID
        store.save(view)
        submitTabs()
        crossfade.swap(list) {
            applyView()
            list.scrollToPosition(first.coerceAtLeast(0))
            render()
        }
    }

    /** Shows the tab row of [set] and makes the first tab the source; a tab is selected when it gets focus. */
    private fun setUpTabs(set: List<Pair<Int, CatalogSource>>) {
        val row = findViewById<RecyclerView>(R.id.screen_tabs)
        val pills = ComponentAdapter(
            Pill(),
            { it.key },
            { model ->
                val key = model.key as? Int
                if (key == null) {
                    toggleView()
                } else {
                    mark(key)
                    tabSwitch.click(key)
                }
            },
            onFocus = { model ->
                (model.key as? Int)?.let { key ->
                    mark(key)
                    tabSwitch.focus(key)
                }
            },
        )
        allTabs = set
        tabsAdapter = pills
        tabsRow = row
        row.layoutManager = LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        row.itemAnimator = null
        row.adapter = pills
        row.visibility = View.VISIBLE
        showTabs()
        // The view switch stands first; the screen still opens on the selected tab.
        if (viewStore != null) {
            row.doOnPreDraw { row.findViewHolderForAdapterPosition(tabOffset + selectedTab)?.itemView?.requestFocus() }
        }
    }

    /** Puts the tabs whose source is not hidden on the row and keeps the source of the selected one. */
    private fun showTabs() {
        val next = visibleTabs(allTabs, hidden)
        if (next == tabs) return
        // A pending focus holds an index of the former row.
        tabSwitch.cancel()
        selectedTab = next.indexOfFirst { it.second == source }.coerceAtLeast(0)
        markedTab = selectedTab
        tabs = next
        source = next[selectedTab].second
        submitTabs()
    }

    /**
     * DPAD_DOWN from a tab enters the grid at its first card; DPAD_UP from the first grid row
     * returns to the selected tab. With the gear: DPAD_UP from the tab row goes to it, DPAD_DOWN
     * from it returns to the selected tab.
     */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val row = tabsRow
        if (row != null && event.action == KeyEvent.ACTION_DOWN) {
            gear?.let { button ->
                if (event.keyCode == KeyEvent.KEYCODE_DPAD_UP && row.findFocus() != null && button.requestFocus()) return true
                if (event.keyCode == KeyEvent.KEYCODE_DPAD_DOWN && button.hasFocus()) {
                    val selected = row.findViewHolderForAdapterPosition(tabOffset + selectedTab)?.itemView
                    if (selected != null && selected.requestFocus()) return true
                }
            }
            if (event.keyCode == KeyEvent.KEYCODE_DPAD_DOWN && row.findFocus() != null && content.itemCount > 0) {
                list.scrollToPosition(0)
                val first = list.findViewHolderForAdapterPosition(0)?.itemView
                if (first != null && first.requestFocus()) return true
            }
            val position = list.focusedPosition()
            if (event.keyCode == KeyEvent.KEYCODE_DPAD_UP && position != null && position < columns) {
                val selected = row.findViewHolderForAdapterPosition(tabOffset + selectedTab)?.itemView
                if (selected != null && selected.requestFocus()) return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun submitTabs() {
        val pills = tabs.mapIndexed { index, (label, _) ->
            PillModel(key = index, label = getString(label), style = PillStyle.SECONDARY, selected = index == markedTab)
        }
        tabsAdapter?.submit(listOfNotNull(viewPill()) + pills)
    }

    /** The view switch: the icon and description of the view shown now. */
    private fun viewPill(): PillModel? {
        if (viewStore == null) return null
        val list = view == CatalogView.LIST
        return PillModel(
            key = VIEW_KEY,
            iconRes = if (list) R.drawable.ic_view_list else R.drawable.ic_view_grid,
            label = getString(if (list) R.string.view_list else R.string.view_grid),
            style = PillStyle.ICON,
        )
    }

    /** Moves the underline to [index] at once. */
    private fun mark(index: Int) {
        if (index == markedTab) return
        markedTab = index
        submitTabs()
    }

    private fun selectTab(index: Int) {
        if (index == selectedTab) return
        selectedTab = index
        reload(tabs[index].second)
    }

    /** Drops the cards, jobs and paging state of the shown source, then starts [next]. */
    private fun reload(next: CatalogSource) {
        sourceJob.cancel()
        generation++
        val removed = shown.size
        page1.clear()
        tail.clear()
        tailIds.clear()
        content.notifyItemRangeRemoved(0, removed)
        page = 1
        totalPages = null
        loading = false
        exhausted = false
        delivered = false
        synced = false
        failed = false
        page1Stored = 0
        rowsStored = false
        broken = false
        extraPages = 0
        pageFailed = false
        source = next
        submitTabs()
        list.scrollToPosition(0)
        render()
        start()
    }

    override fun onDestroy() {
        list.viewTreeObserver.removeOnGlobalFocusChangeListener(focusListener)
        list.viewTreeObserver.removeOnGlobalLayoutListener(layoutListener)
        episodes?.show(emptyList())
        crossfade.drop()
        super.onDestroy()
    }

    /** Streams the stored page 1 into the grid, then syncs it when stale; the stream edits the cards. */
    private fun start() {
        val app = application as TushflixApp
        val shownSource = source
        sourceJob = Job(lifecycleScope.coroutineContext[Job])
        val scope = lifecycleScope + sourceJob
        val applier = filmApplier(notifier, page1)
        val films = app.localCatalog.filmStream(Prefetch.catalogKey(shownSource), scope)
        scope.launch {
            films.collect {
                if (applier.deliverFilms(it)) delivered = true
                page1Stored = it.stored
                broken = it.broken
                fillGap()
                render()
            }
        }
        scope.launch {
            failed = Prefetch.syncCatalog(app, shownSource, Ttl.CATALOG).isFailure
            rowsStored = app.localCatalog.hasStoredRows(Prefetch.catalogKey(shownSource))
            synced = true
            render()
        }
    }

    /**
     * Cards when any are stored; placeholders while nothing is stored and the sync runs; the message
     * only after the stored rows were read ([delivered]) and the sync finished (spec 07 W0.5c). With
     * a switch on the placeholders also stay while further pages load. A stored page whose every row is
     * hidden is an answer: no server error (spec 08-local-first L7.7).
     */
    private fun render() {
        if (shown.isNotEmpty()) {
            emptyView.fadeVisible(false)
            if (list.adapter !== content) list.adapter = content
            contentBound()
            return
        }
        if (!delivered && !synced) return
        // The rows the sync stored are still on the way: the screen stays as during the sync.
        val waiting = delivered && !firstLoadSynced(synced, delivered, broken, rowsStored, page1Stored)
        if (!synced || waiting || (hidden.any && loading)) {
            emptyView.fadeVisible(false)
            showPlaceholders()
            contentBound()
            return
        }
        if (!delivered) return
        if (list.adapter !== content) list.adapter = content
        emptyView.setText(
            when {
                page1Stored > 0 -> R.string.hidden_content_all
                failed -> R.string.error_server
                else -> R.string.search_empty
            },
        )
        emptyView.fadeVisible(true)
        contentBound()
    }

    /** Empty blocks of the chosen view, kept when already shown. */
    private fun showPlaceholders() {
        if (view == CatalogView.LIST) {
            if (list.adapter !is PlaceholderAdapter) {
                list.adapter = PlaceholderAdapter(R.layout.component_episode_row, PLACEHOLDERS)
            }
        } else if (list.adapter !is PlaceholderCardsAdapter) {
            list.adapter = PlaceholderCardsAdapter(CardWidth.FILL, PLACEHOLDERS)
        }
    }

    /** The first delivery of the shown source is decided: the first frame may draw, the old tab snapshot may fade. */
    private fun contentBound() {
        contentReady()
        crossfade.ready()
    }

    private fun loadNextIfNeeded() {
        if (loading || exhausted) return
        val focused = list.focusedPosition() ?: return
        if (!shouldLoadNextPage(focused, shown.size, page, totalPages)) return
        extraPages = 0
        loadNextPage()
    }

    /** With a switch on, loads the next page on its own while [shouldFillGap] asks for it. */
    private fun fillGap(nearEnd: Boolean = false) {
        if (loading || pageFailed || page1Stored == 0) return
        if (shouldFillGap(hidden.any, shown.size, extraPages, page, totalPages, exhausted, nearEnd)) loadNextPage()
    }

    /** Page 2+ from REST, appended after the stored cards; not stored. */
    private fun loadNextPage() {
        if (loading) return
        loading = true
        pageFailed = false
        extraPages++
        val next = page + 1
        val app = application as TushflixApp
        val shownSource = source
        val startedIn = generation
        (lifecycleScope + sourceJob).launch {
            var loaded = false
            try {
                val response = app.apiClient.catalog.catalogPage(shownSource, next)
                page = next
                totalPages = response.pagination?.total
                addTail(response.items.orEmpty())
                if (response.items.isNullOrEmpty()) exhausted = true
                loaded = true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "load failed source=$shownSource page=$next", e)
            } finally {
                if (startedIn == generation) loading = false
            }
            if (!hidden.any || startedIn != generation) return@launch
            // A failed page ends the run; only a new focus move asks again.
            pageFailed = !loaded
            val nearEnd = list.focusedPosition()?.let { shouldLoadNextPage(it, shown.size, page, totalPages) } == true
            fillGap(nearEnd)
            render()
        }
    }

    /** Appends the cards of [fresh] with a valid id that no page shows yet. */
    private fun addTail(fresh: List<Item>) {
        val stored = page1.mapNotNullTo(HashSet()) { it.id }
        val added = fresh.filter { val id = it.id ?: 0; id > 0 && !hidden.hides(it) && id !in stored && tailIds.add(id) }
        if (added.isEmpty()) return
        val start = shown.size
        tail.addAll(added)
        content.notifyItemRangeInserted(start, added.size)
    }

    companion object {
        const val EXTRA_TITLE = "title"
        const val EXTRA_TYPE = "type"
        const val EXTRA_GENRE = "genre"
        const val EXTRA_SORT = "sort"
        const val EXTRA_TAB_SET = "tab_set"
        const val TAB_SET_NEW_EPISODES = "new_episodes"
        const val TAB_SET_NEWEST = "newest"
        private const val COLUMNS = 6
        private const val PLACEHOLDERS = 18
        private const val TAG = "TushflixCatalog"
        private const val VIEW_KEY = "view"
        private const val GEAR_KEY = "list_settings"

        /** The intent that opens the grid of [source] under [title]; [tabSet] (a [TAB_SETS] key) shows its tab row. */
        fun intent(context: Context, title: String, source: CatalogSource, tabSet: String? = null): Intent =
            Intent(context, CatalogActivity::class.java).apply {
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_TYPE, source.type)
                putExtra(EXTRA_GENRE, source.genre.orEmpty())
                putExtra(EXTRA_SORT, source.sort.orEmpty())
                putExtra(EXTRA_TAB_SET, tabSet)
            }
    }
}
