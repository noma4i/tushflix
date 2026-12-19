package pub.tushflix.ui

import android.content.Intent
import android.os.Bundle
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import pub.tushflix.R
import pub.tushflix.TushflixApp
import pub.tushflix.model.Item

/**
 * Main screen rows: one horizontal row of poster cards per content type, in ROW_TYPES order.
 * Rows load in parallel and are inserted at their fixed index. A failed row stays absent.
 */
class HomeRowsFragment : RowsSupportFragment() {

    private val rowPresenter = ListRowPresenter(FocusHighlight.ZOOM_FACTOR_NONE, false).apply {
        setShadowEnabled(false)
        setSelectEffectEnabled(false)
    }
    private val rowsAdapter = ArrayObjectAdapter(rowPresenter)
    private val loadedTypes = mutableListOf<String>()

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

    private fun loadRows() {
        val catalog = (requireActivity().application as TushflixApp).apiClient.catalog
        ROW_TYPES.forEach { type ->
            viewLifecycleOwner.lifecycleScope.launch {
                val items = try {
                    catalog.getItems(type = type, page = 1).items.orEmpty()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    return@launch
                }
                addRow(type, items)
            }
        }
    }

    private fun addRow(type: String, items: List<Item>) {
        if (items.isEmpty()) return
        val index = rowInsertIndex(loadedTypes, type)
        loadedTypes.add(index, type)
        val cards = ArrayObjectAdapter(PosterCardPresenter()).apply { addAll(0, items) }
        val header = HeaderItem(ROW_TYPES.indexOf(type).toLong(), getString(titleFor(type)))
        rowsAdapter.add(index, ListRow(header, cards))
        // Until the first D-pad press, the topmost row owns the selection: an insert at index 0 takes it.
        val root = activity as? RootActivity
        if (index == 0 && root?.userMoved == false) {
            setSelectedPosition(0, false)
            root.onCardSelected(items.first())
        }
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
}
