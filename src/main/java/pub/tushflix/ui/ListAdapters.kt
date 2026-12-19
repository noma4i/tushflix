package pub.tushflix.ui

import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import coil.load
import com.noma4i.dblayer.ListEdit
import com.noma4i.dblayer.ListProjection
import com.noma4i.dblayer.models.ListEntry
import pub.tushflix.R
import pub.tushflix.model.Item

/**
 * Keeps the focus highlight honest during touch scrolling: when a touch
 * scroll settles, the highlight moves to the top visible row instead of
 * staying on a row that scrolled away.
 */
fun attachTouchFocusSync(list: RecyclerView) {
    var touched = false
    list.setOnTouchListener { _, event ->
        touched = event.actionMasked == MotionEvent.ACTION_DOWN ||
            event.actionMasked == MotionEvent.ACTION_MOVE
        false
    }
    list.addOnScrollListener(object : RecyclerView.OnScrollListener() {
        override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
            if (!touched || rv.scrollState != RecyclerView.SCROLL_STATE_IDLE) return
            touched = false
            val lm = rv.layoutManager as? LinearLayoutManager ?: return
            val child = lm.findViewByPosition(lm.findFirstVisibleItemPosition())
            if (child != null && !child.hasFocus()) {
                child.isFocusable = true
                child.requestFocus()
            }
        }
    })
}

/** Focusable row list: title + meta line, click by position. */
class SimpleRowAdapter(
    private val rows: List<Pair<String, String>>,
    private val onClick: (Int) -> Unit,
) : RecyclerView.Adapter<SimpleRowAdapter.RowVH>() {

    inner class RowVH(view: View) : RecyclerView.ViewHolder(view) {
        val title: TextView = view.findViewById(R.id.row_title)
        val meta: TextView = view.findViewById(R.id.row_meta)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RowVH {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.folder_row, parent, false)
        return RowVH(view)
    }

    override fun getItemCount(): Int = rows.size

    override fun onBindViewHolder(holder: RowVH, position: Int) {
        holder.title.text = rows[position].first
        holder.meta.text = rows[position].second
        holder.itemView.setOnClickListener { onClick(position) }
    }
}

/** Vertical list of item cards: poster, title, year; click by item id. */
class ItemCardsAdapter(
    private val items: List<Item>,
    private val onClick: (Int) -> Unit,
) : RecyclerView.Adapter<ItemCardsAdapter.CardVH>() {

    inner class CardVH(view: View) : RecyclerView.ViewHolder(view) {
        val poster: ImageView = view.findViewById(R.id.card_poster)
        val title: TextView = view.findViewById(R.id.card_title)
        val year: TextView = view.findViewById(R.id.card_year)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): CardVH {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.card_item, parent, false)
        return CardVH(view)
    }

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: CardVH, position: Int) {
        val item = items[position]
        holder.title.text = item.title ?: ""
        holder.year.text = item.year?.toString() ?: ""
        val url = item.posters?.medium?.takeIf { it.isNotBlank() }
            ?: item.posters?.small.orEmpty()
        if (url.isNotBlank()) {
            holder.poster.load(url) { crossfade(250) }
        } else {
            holder.poster.setImageResource(R.drawable.tv_banner)
        }
        holder.itemView.setOnClickListener { onClick(item.id ?: 0) }
    }
}

/**
 * Adapter over the [ListEntry] rows of one DBlayer stream. A delivery is applied in place with
 * notifyItemInserted/Removed/Moved/Changed; [headerCount] fixed rows stay before the entries.
 * While no entry is stored, [setPlaceholders] shows empty card blocks.
 */
abstract class EntryAdapter<VH : RecyclerView.ViewHolder>(
    private val headerCount: Int = 0,
) : RecyclerView.Adapter<VH>() {

    val entries = mutableListOf<ListEntry>()
    private var placeholders = 0
    private var revision: Long? = null

    protected fun isHeader(position: Int) = position < headerCount

    protected fun isPlaceholder(position: Int) = position >= headerCount && entries.isEmpty()

    protected fun entryAt(position: Int): ListEntry = entries[position - headerCount]

    override fun getItemCount(): Int = headerCount + if (entries.isEmpty()) placeholders else entries.size

    override fun getItemViewType(position: Int): Int = when {
        isHeader(position) -> VIEW_HEADER
        isPlaceholder(position) -> VIEW_PLACEHOLDER
        else -> VIEW_ENTRY
    }

    /** Shows [count] placeholder rows while [entries] is empty; 0 hides them. */
    fun setPlaceholders(count: Int) {
        val shown = if (entries.isEmpty()) placeholders else 0
        placeholders = count
        val now = if (entries.isEmpty()) count else 0
        when {
            now > shown -> notifyItemRangeInserted(headerCount + shown, now - shown)
            now < shown -> notifyItemRangeRemoved(headerCount + now, shown - now)
        }
    }

    /** Applies the last delivery of [projection]: its edits when they continue from the rows held, else a row diff. */
    fun apply(projection: ListProjection<ListEntry>) {
        val newRevision = projection.revision ?: return
        if (newRevision == revision) return
        val continues = projection.base == null || projection.base == revision
        revision = newRevision
        if (entries.isEmpty() && projection.rows.isNotEmpty()) setPlaceholders(0)
        if (continues && replay(projection.lastEdits) && sameRows(projection.rows)) return
        reconcile(projection.rows)
    }

    private fun replay(edits: List<ListEdit<ListEntry>>): Boolean {
        for (edit in edits) {
            when (edit) {
                is ListEdit.Insert -> {
                    if (edit.index !in 0..entries.size) return false
                    entries.add(edit.index, edit.row)
                    notifyItemInserted(headerCount + edit.index)
                }
                is ListEdit.Rewrite -> {
                    if (edit.index !in entries.indices) return false
                    entries[edit.index] = edit.row
                    notifyItemChanged(headerCount + edit.index)
                }
                is ListEdit.Remove -> {
                    if (edit.index !in entries.indices) return false
                    entries.removeAt(edit.index)
                    notifyItemRemoved(headerCount + edit.index)
                }
                is ListEdit.Move -> {
                    if (edit.from !in entries.indices || edit.to !in entries.indices) return false
                    entries.add(edit.to, entries.removeAt(edit.from))
                    notifyItemMoved(headerCount + edit.from, headerCount + edit.to)
                }
            }
        }
        return true
    }

    private fun sameRows(rows: List<ListEntry>): Boolean =
        entries.size == rows.size && entries.indices.all { entries[it].id == rows[it].id }

    /** Row diff for a delivery whose edits do not continue from the rows held (a skipped delivery). */
    private fun reconcile(rows: List<ListEntry>) {
        val keep = rows.mapTo(HashSet()) { it.id }
        for (i in entries.indices.reversed()) {
            if (entries[i].id !in keep) {
                entries.removeAt(i)
                notifyItemRemoved(headerCount + i)
            }
        }
        rows.forEachIndexed { i, row ->
            if (i < entries.size && entries[i].id == row.id) {
                if (entries[i] != row) {
                    entries[i] = row
                    notifyItemChanged(headerCount + i)
                }
                return@forEachIndexed
            }
            val from = entries.indexOfFirst { it.id == row.id }
            if (from < 0) {
                entries.add(i, row)
                notifyItemInserted(headerCount + i)
            } else {
                entries.removeAt(from)
                entries.add(i, row)
                notifyItemMoved(headerCount + from, headerCount + i)
                notifyItemChanged(headerCount + i)
            }
        }
    }

    companion object {
        const val VIEW_ENTRY = 0
        const val VIEW_PLACEHOLDER = 1
        const val VIEW_HEADER = 2
    }
}

/** The adapter position of the row that holds focus, or null. */
fun RecyclerView.focusedPosition(): Int? {
    val focus = findFocus() ?: return null
    val position = findContainingViewHolder(focus)?.bindingAdapterPosition ?: return null
    return position.takeIf { it != RecyclerView.NO_POSITION }
}