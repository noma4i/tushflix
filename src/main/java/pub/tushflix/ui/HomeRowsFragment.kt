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
import androidx.lifecycle.lifecycleScope
import com.noma4i.dblayer.ListEdit
import com.noma4i.dblayer.ListProjection
import com.noma4i.dblayer.models.ListEntry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import pub.tushflix.R
import pub.tushflix.TushflixApp
import pub.tushflix.data.DblayerStore
import pub.tushflix.data.LocalCatalog
import pub.tushflix.data.Ttl
import pub.tushflix.model.Item

/**
 * Main screen rows, local-first (spec 08 L3, 09 P9.1). Every row is a stored list: its stream opens
 * first and renders what SQLite holds, then [LocalCatalog.syncList] refreshes it from REST when stale.
 * Deliveries edit the row adapter in place. A row is on screen only while it has a card.
 */
class HomeRowsFragment : RowsSupportFragment() {

    private val rowPresenter = ListRowPresenter(FocusHighlight.ZOOM_FACTOR_NONE, false).apply {
        setShadowEnabled(false)
        setSelectEffectEnabled(false)
    }
    private val rowsAdapter = ArrayObjectAdapter(rowPresenter)

    /** What one row shows: its list key, header, freshness window and REST fetch. */
    private class RowSpec(
        val key: String,
        val titleRes: Int,
        val ttlMs: Long,
        val fetch: suspend () -> List<Item>,
    )

    /** The cards of one row. [shown] mirrors the adapter one to one, so edits and a check by value stay cheap. */
    private class RowState(val spec: RowSpec) {
        val cards = ArrayObjectAdapter(PosterCardPresenter())
        val shown = mutableListOf<ListEntry>()
        var row: ListRow? = null
        var revision: Long? = null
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

    /** Returns focus to the last focused card (row remembers its own card position). */
    fun restoreFocus() {
        if (selectedRow >= 0) setSelectedPosition(selectedRow, false)
        verticalGridView?.requestFocus()
    }

    private fun rowSpecs(): List<RowSpec> {
        val catalog = (requireActivity().application as TushflixApp).apiClient.catalog
        val shortcuts = SHORTCUT_ROWS.map { row ->
            RowSpec(row.key, shortcutTitle(row.shortcut), Ttl.SHORTCUT_ROW) {
                catalog.getItemByShortcut(row.shortcut, row.type, 1).items.orEmpty()
            }
        }
        val types = ROW_TYPES.map { type ->
            RowSpec(homeKey(type), titleFor(type), Ttl.HOME_ROW) {
                catalog.getItems(type = type, page = 1).items.orEmpty()
            }
        }
        return shortcuts + types
    }

    private fun loadRows() {
        val local = (requireActivity().application as TushflixApp).localCatalog
        rowSpecs().forEach { spec ->
            val state = RowState(spec)
            states[spec.key] = state
            viewLifecycleOwner.lifecycleScope.launch {
                DblayerStore.ready.await()
                // The stream opens before the sync: stored rows render before any network answer.
                val projected = try {
                    local.listStream(spec.key, viewLifecycleOwner.lifecycleScope)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "stream open failed: ${spec.key}", e)
                    syncFinished()
                    return@launch
                }
                launch { projected.projection.collect { deliver(local, state, it) } }
                sync(local, spec)
                syncFinished()
            }
        }
    }

    private suspend fun sync(local: LocalCatalog, spec: RowSpec) {
        val result = local.syncList(spec.key, spec.ttlMs) {
            spec.fetch().map<Item, JsonObject> { local.encode(it, Item.serializer()) }
        }
        result.exceptionOrNull()?.let { Log.w(TAG, "sync failed: ${spec.key}", it) }
    }

    private fun syncFinished() {
        syncsPending--
        updatePlaceholder()
    }

    /** One delivery of one row: edits go to its adapter in place, then the row appears or goes. */
    private fun deliver(local: LocalCatalog, state: RowState, projection: ListProjection<ListEntry>) {
        val revision = projection.revision ?: return
        if (revision == state.revision) return
        val continuous = projection.base == null || projection.base == state.revision
        state.revision = revision
        if (continuous) projection.lastEdits.forEach { applyEdit(local, state, it) }
        // A skipped delivery (the flow keeps the latest value only) or a short snapshot: close the gap in place.
        if (state.shown.map(::stored) != projection.rows.map(::stored)) reconcile(local, state, projection.rows)
        delivered.add(state.spec.key)
        updateRow(state)
        updatePlaceholder()
    }

    private fun applyEdit(local: LocalCatalog, state: RowState, edit: ListEdit<ListEntry>) {
        when (edit) {
            is ListEdit.Insert -> {
                state.shown.add(edit.index, edit.row)
                state.cards.add(edit.index, local.decodeItem(edit.row.payload))
            }
            is ListEdit.Remove -> {
                state.shown.removeAt(edit.index)
                state.cards.removeItems(edit.index, 1)
            }
            is ListEdit.Move -> {
                state.shown.add(edit.to, state.shown.removeAt(edit.from))
                state.cards.move(edit.from, edit.to)
            }
            is ListEdit.Rewrite -> {
                state.shown[edit.index] = edit.row
                state.cards.replace(edit.index, local.decodeItem(edit.row.payload))
            }
        }
    }

    /** Makes the adapter equal to [rows] with replace, add and remove at the tail only. */
    private fun reconcile(local: LocalCatalog, state: RowState, rows: List<ListEntry>) {
        rows.forEachIndexed { index, entry ->
            when {
                index >= state.shown.size -> {
                    state.shown.add(entry)
                    state.cards.add(local.decodeItem(entry.payload))
                }
                stored(state.shown[index]) != stored(entry) -> {
                    state.shown[index] = entry
                    state.cards.replace(index, local.decodeItem(entry.payload))
                }
            }
        }
        val extra = state.shown.size - rows.size
        if (extra > 0) {
            state.shown.subList(rows.size, state.shown.size).clear()
            state.cards.removeItems(rows.size, extra)
        }
    }

    private fun stored(entry: ListEntry) = entry.apiId to entry.payload

    /** The first card adds the row at its fixed index, the last card removes it. */
    private fun updateRow(state: RowState) {
        val key = state.spec.key
        val row = state.row
        if (state.shown.isEmpty()) {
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
            setSelectedPosition(0, false)
            (state.cards.get(0) as? Item)?.let(root::onCardSelected)
        }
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
