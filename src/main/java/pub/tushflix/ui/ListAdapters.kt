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

/** In-place edits of a RecyclerView adapter: one notify call per edit, never a full reload. */
interface InPlaceEdits<T> {
    fun applyInsert(index: Int, value: T)
    fun applyRemove(index: Int)
    fun applyMove(from: Int, to: Int)
    fun applyRewrite(index: Int, value: T)
}

/**
 * Keeps an adapter equal to a DBlayer list stream. [deliver] skips a repeated revision, applies the
 * delivery edits only when they continue the shown revision, then closes any gap in place
 * (the projection flow keeps the latest value only). [models] mirrors the adapter rows by position.
 */
class StreamMirror<M>(
    private val decode: (ListEntry) -> M,
    private val target: InPlaceEdits<M>,
) {
    val models = mutableListOf<M>()
    private val shown = mutableListOf<ListEntry>()
    private var revision: Long? = null

    fun deliver(projection: ListProjection<ListEntry>) {
        val next = projection.revision ?: return
        if (next == revision) return
        val continuous = projection.base == null || projection.base == revision
        revision = next
        if (continuous) projection.lastEdits.forEach(::apply)
        if (shown.map(::stored) != projection.rows.map(::stored)) reconcile(projection.rows)
    }

    private fun apply(edit: ListEdit<ListEntry>) {
        when (edit) {
            is ListEdit.Insert -> {
                shown.add(edit.index, edit.row)
                models.add(edit.index, decode(edit.row))
                target.applyInsert(edit.index, models[edit.index])
            }
            is ListEdit.Remove -> {
                shown.removeAt(edit.index)
                models.removeAt(edit.index)
                target.applyRemove(edit.index)
            }
            is ListEdit.Move -> {
                shown.add(edit.to, shown.removeAt(edit.from))
                models.add(edit.to, models.removeAt(edit.from))
                target.applyMove(edit.from, edit.to)
            }
            is ListEdit.Rewrite -> {
                shown[edit.index] = edit.row
                models[edit.index] = decode(edit.row)
                target.applyRewrite(edit.index, models[edit.index])
            }
        }
    }

    /** Makes the adapter equal to [rows] with rewrite, insert and tail removal only. */
    private fun reconcile(rows: List<ListEntry>) {
        rows.forEachIndexed { index, entry ->
            when {
                index >= shown.size -> {
                    shown.add(entry)
                    models.add(decode(entry))
                    target.applyInsert(index, models[index])
                }
                stored(shown[index]) != stored(entry) -> {
                    shown[index] = entry
                    models[index] = decode(entry)
                    target.applyRewrite(index, models[index])
                }
            }
        }
        while (shown.size > rows.size) {
            val last = shown.lastIndex
            shown.removeAt(last)
            models.removeAt(last)
            target.applyRemove(last)
        }
    }

    private fun stored(entry: ListEntry) = entry.apiId to entry.payload
}

/** Focusable row list: title + meta line, click by position. */
class SimpleRowAdapter(
    rows: List<Pair<String, String>>,
    private val onClick: (Int) -> Unit,
) : RecyclerView.Adapter<SimpleRowAdapter.RowVH>(), InPlaceEdits<Pair<String, String>> {

    private val rows = rows.toMutableList()

    override fun applyInsert(index: Int, value: Pair<String, String>) {
        rows.add(index, value)
        notifyItemInserted(index)
    }

    override fun applyRemove(index: Int) {
        rows.removeAt(index)
        notifyItemRemoved(index)
    }

    override fun applyMove(from: Int, to: Int) {
        rows.add(to, rows.removeAt(from))
        notifyItemMoved(from, to)
    }

    override fun applyRewrite(index: Int, value: Pair<String, String>) {
        rows[index] = value
        notifyItemChanged(index)
    }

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
    items: List<Item>,
    private val onClick: (Int) -> Unit,
) : RecyclerView.Adapter<ItemCardsAdapter.CardVH>(), InPlaceEdits<Item> {

    private val items = items.toMutableList()

    override fun applyInsert(index: Int, value: Item) {
        items.add(index, value)
        notifyItemInserted(index)
    }

    override fun applyRemove(index: Int) {
        items.removeAt(index)
        notifyItemRemoved(index)
    }

    override fun applyMove(from: Int, to: Int) {
        items.add(to, items.removeAt(from))
        notifyItemMoved(from, to)
    }

    override fun applyRewrite(index: Int, value: Item) {
        items[index] = value
        notifyItemChanged(index)
    }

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

    private fun sameRows(rows: List<ListEntry>): Boolean = entries == rows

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