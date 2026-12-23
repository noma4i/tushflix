package pub.tushflix.ui

import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.view.View
import androidx.leanback.app.RowsSupportFragment
import androidx.leanback.widget.ArrayObjectAdapter
import androidx.leanback.widget.FocusHighlight
import androidx.leanback.widget.HeaderItem
import androidx.leanback.widget.ListRow
import androidx.leanback.widget.ListRowPresenter
import androidx.leanback.widget.OnItemViewClickedListener
import androidx.leanback.widget.OnItemViewSelectedListener
import androidx.leanback.widget.RowPresenter
import androidx.lifecycle.lifecycleScope
import com.noma4i.dblayer.models.ListEntry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import pub.tushflix.R
import pub.tushflix.TushflixApp
import pub.tushflix.data.DblayerStore
import pub.tushflix.data.FilmRows
import pub.tushflix.data.HomeFeed
import pub.tushflix.data.LocalCatalog
import pub.tushflix.data.homeFeeds
import pub.tushflix.data.syncHomeFeed
import pub.tushflix.model.Item
import pub.tushflix.ui.components.FadeAxis
import pub.tushflix.ui.components.NavigationDim
import pub.tushflix.ui.components.applyEdgeFade

/**
 * Main screen rows, local-first (spec 08 L3, 09 P9.1). Every row is a stored list: its stream opens
 * first and renders what SQLite holds, then [LocalCatalog.syncList] refreshes it from REST when stale.
 * Deliveries edit the row adapter in place. A row is on screen only while it has a card.
 */
class HomeRowsFragment : RowsSupportFragment() {

    /** Each row's card strip fades at its right and left edge (W0.2). */
    private val rowPresenter = object : ListRowPresenter(FocusHighlight.ZOOM_FACTOR_NONE, false) {
        override fun initializeRowViewHolder(holder: RowPresenter.ViewHolder) {
            super.initializeRowViewHolder(holder)
            (holder as ListRowPresenter.ViewHolder).gridView.applyEdgeFade(FadeAxis.Horizontal)
        }
    }.apply {
        setShadowEnabled(false)
        setSelectEffectEnabled(false)
    }
    private val rowsAdapter = ArrayObjectAdapter(rowPresenter)

    /** What one row shows: its feed (key, ttl, fetch) and header. */
    private class RowSpec(val feed: HomeFeed, val titleRes: Int) {
        val key: String get() = feed.key
    }

    /** The cards of one row: [applier] edits [items] and tells [cards] each step. */
    private class RowState(val spec: RowSpec, local: LocalCatalog) {
        val cards = ArrayObjectAdapter(PosterCardPresenter())
        private val items = mutableListOf<Item>()
        val applier = ProjectionApplier<ListEntry, Item>(
            notifier = object : ListNotifier {
                override fun inserted(index: Int) = cards.add(index, items[index])
                override fun changed(index: Int) = cards.replace(index, items[index])
                override fun removed(index: Int, count: Int) {
                    cards.removeItems(index, count)
                }
                override fun moved(from: Int, to: Int) = cards.move(from, to)
            },
            map = { local.decodeItem(it.payload) },
            key = ::entryKey,
            items = items,
        )
        var row: ListRow? = null
    }

    private val states = mutableMapOf<String, RowState>()

    /** Keys of the rows now in [rowsAdapter], in screen order. */
    private val loadedKeys = mutableListOf<String>()
    private var placeholder: ListRow? = null
    private val delivered = mutableSetOf<String>()
    private var syncsPending = ROW_KEYS.size

    private var selectedRow = -1
    private var selectedCard = -1

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        adapter = rowsAdapter
        NavigationDim.attachRows(view)
        verticalGridView?.applyEdgeFade(FadeAxis.Vertical)
        // Leanback aligns row_content, not the row top, to the key line: leave room for the header above it.
        setAlignment(resources.getDimensionPixelSize(R.dimen.home_row_header_space))
        setOnItemViewSelectedListener(
            OnItemViewSelectedListener { _, item, _, row ->
                val card = item as? Item ?: return@OnItemViewSelectedListener
                selectedRow = rowsAdapter.indexOf(row)
                selectedCard = ((row as? ListRow)?.adapter as? ArrayObjectAdapter)?.indexOf(card) ?: -1
                (activity as? RootActivity)?.onCardSelected(card)
            }
        )
        setOnItemViewClickedListener(
            OnItemViewClickedListener { _, item, _, _ ->
                val card = item as? Item ?: return@OnItemViewClickedListener
                startActivity(
                    Intent(requireContext(), InfoActivity::class.java)
                        .putExtra("item_id", card.id ?: 0)
                )
            }
        )
        loadRows()
    }

    /** True when focus sits on the first card of a row: DPAD_LEFT leaves for the rail. */
    fun isOnFirstCard(): Boolean = view?.hasFocus() == true && selectedCard == 0

    /** True when focus sits in the top row: DPAD_UP stays there. */
    fun isOnFirstRow(): Boolean = view?.hasFocus() == true && verticalGridView?.selectedPosition == 0

    /** True when focus sits in the bottom row: DPAD_DOWN stays there. */
    fun isOnLastRow(): Boolean =
        view?.hasFocus() == true && verticalGridView?.selectedPosition == rowsAdapter.size() - 1

    /** Returns focus to the last focused card (row remembers its own card position). */
    fun restoreFocus() {
        if (selectedRow >= 0) setSelectedPosition(selectedRow, false)
        verticalGridView?.requestFocus()
    }

    private fun rowSpecs(): List<RowSpec> {
        val app = requireActivity().application as TushflixApp
        val titles = SHORTCUT_ROWS.associate { it.key to shortcutTitle(it.shortcut) } +
            ROW_TYPES.associate { homeKey(it) to titleFor(it) }
        return homeFeeds { app.apiClient.catalog }.map { RowSpec(it, titles.getValue(it.key)) }
    }

    private fun loadRows() {
        val local = (requireActivity().application as TushflixApp).localCatalog
        rowSpecs().forEach { spec ->
            val state = RowState(spec, local)
            states[spec.key] = state
            viewLifecycleOwner.lifecycleScope.launch {
                DblayerStore.ready.await()
                // The stream opens before the sync: stored rows render before any network answer.
                val films = try {
                    local.filmStream(spec.key, viewLifecycleOwner.lifecycleScope)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "stream open failed: ${spec.key}", e)
                    syncFinished()
                    return@launch
                }
                launch { films.collect { deliver(state, it) } }
                sync(local, spec)
                syncFinished()
            }
        }
    }

    private suspend fun sync(local: LocalCatalog, spec: RowSpec) {
        val result = local.syncHomeFeed(spec.feed)
        result.exceptionOrNull()?.let { Log.w(TAG, "sync failed: ${spec.key}", it) }
    }

    private fun syncFinished() {
        syncsPending--
        updatePlaceholder()
    }

    /** One delivery of one row: edits go to its adapter in place, then the row appears or goes. */
    private fun deliver(state: RowState, films: FilmRows<ListEntry>) {
        if (!state.applier.deliverFilms(films)) return
        delivered.add(state.spec.key)
        updateRow(state)
        updatePlaceholder()
    }

    /** The first card adds the row at its fixed index, the last card removes it. */
    private fun updateRow(state: RowState) {
        val key = state.spec.key
        val row = state.row
        if (state.applier.items.isEmpty()) {
            if (row == null) return
            rowsAdapter.remove(row)
            loadedKeys.remove(key)
            state.row = null
            return
        }
        if (row != null) return
        placeholder?.let {
            rowsAdapter.remove(it)
            placeholder = null
        }
        val index = rowInsertIndex(loadedKeys, key)
        loadedKeys.add(index, key)
        val header = HeaderItem(ROW_KEYS.indexOf(key).toLong(), getString(state.spec.titleRes))
        val added = ListRow(header, state.cards)
        state.row = added
        rowsAdapter.add(index, added)
        // Until the first D-pad press, the topmost row owns the selection: an insert at index 0 takes it.
        val root = activity as? RootActivity
        if (index == 0 && root?.userMoved == false) {
            selectTopRow()
            (state.cards.get(0) as? Item)?.let(root::onCardSelected)
        }
    }

    /**
     * Selects row 0 while its insertion is still pending in the grid. Selecting 0 again is a no-op, and
     * leanback then shifts the selection down with the old row (GridLayoutManager.onItemsAdded). A real
     * position change resets mFocusPositionOffset to "do not shift" (scrollToSelection), so step away and
     * back: both calls run before the next layout, only the last one is drawn.
     */
    private fun selectTopRow() {
        val grid = verticalGridView ?: return
        grid.selectedPosition = 1
        grid.selectedPosition = 0
    }

    /**
     * One row of empty cards while nothing is stored: shown once every stream delivered no row,
     * gone with the first row or when every sync ended.
     */
    private fun updatePlaceholder() {
        val wanted = loadedKeys.isEmpty() && delivered.size == ROW_KEYS.size && syncsPending > 0
        val shownNow = placeholder
        if (wanted && shownNow == null) {
            val cards = ArrayObjectAdapter(PosterCardPresenter())
            repeat(PLACEHOLDER_CARDS) { cards.add(PlaceholderCard) }
            val row = ListRow(cards)
            placeholder = row
            rowsAdapter.add(0, row)
        } else if (!wanted && shownNow != null) {
            rowsAdapter.remove(shownNow)
            placeholder = null
        }
    }

    private fun shortcutTitle(shortcut: String): Int = when (shortcut) {
        "fresh" -> R.string.row_fresh
        "popular" -> R.string.row_popular
        else -> R.string.row_hot
    }

    private fun titleFor(type: String): Int = when (type) {
        "movie" -> R.string.row_movies
        "serial" -> R.string.row_serials
        "3D" -> R.string.row_3d
        "concert" -> R.string.row_concerts
        "documovie" -> R.string.row_documentary
        "docuserial" -> R.string.row_documentary_series
        else -> R.string.row_tv_shows
    }

    private companion object {
        const val TAG = "TushflixHome"
    }
}
