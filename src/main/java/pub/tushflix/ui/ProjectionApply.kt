package pub.tushflix.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.noma4i.dblayer.ListEdit
import com.noma4i.dblayer.ListProjection
import com.noma4i.dblayer.models.ListEntry
import pub.tushflix.data.FilmRows
import pub.tushflix.model.Item

/** What a screen list tells its widget after one step: the steps of RecyclerView.Adapter. */
interface ListNotifier {
    fun inserted(index: Int)
    fun changed(index: Int)
    fun removed(index: Int, count: Int)
    fun moved(from: Int, to: Int)
}

/** [ListNotifier] that forwards to the `notifyItem*` calls of an adapter; [offset] fixed rows come first. */
fun RecyclerView.Adapter<*>.asNotifier(offset: Int = 0): ListNotifier = object : ListNotifier {
    override fun inserted(index: Int) = notifyItemInserted(offset + index)
    override fun changed(index: Int) = notifyItemChanged(offset + index)
    override fun removed(index: Int, count: Int) = notifyItemRangeRemoved(offset + index, count)
    override fun moved(from: Int, to: Int) = notifyItemMoved(offset + from, offset + to)
}

/** What two [ListEntry] rows must share to show the same data. */
fun entryKey(entry: ListEntry): Any = entry.apiId to entry.payload

/**
 * Keeps a screen list equal to the rows of a stream that reaches the screen through a StateFlow,
 * which holds the latest value only. A delivery that continues from the revision shown applies its
 * edits in place. After a skipped delivery its edits do not fit the shown list, so the list is
 * reconciled with the rows: replace changed positions, add or remove at the tail. [key] tells
 * whether two rows show the same data. [items] is the screen model, in row order; an adapter may
 * read the same list the applier edits.
 */
class ProjectionApplier<R : Any, T>(
    private val notifier: ListNotifier,
    private val map: (R) -> T,
    private val key: (R) -> Any?,
    val items: MutableList<T> = mutableListOf(),
) {
    private val shown = mutableListOf<R>()
    private var revision: Long? = null

    /**
     * Applies one delivery, [map] makes the screen model of its rows. Returns false when it carries no
     * list or repeats the revision shown.
     */
    fun deliver(
        revision: Long?,
        base: Long?,
        edits: List<ListEdit<R>>,
        rows: List<R>,
        map: (R) -> T = this.map,
    ): Boolean {
        val next = revision ?: return false
        if (next == this.revision) return false
        val continuous = base == null || base == this.revision
        this.revision = next
        if (continuous) {
            try {
                edits.forEach { apply(it, map) }
            } catch (_: IndexOutOfBoundsException) {
                // The edits did not fit the shown rows: the reconcile below closes the gap.
            }
        }
        if (shown.map(key) != rows.map(key)) reconcile(rows, map)
        return true
    }

    private fun apply(edit: ListEdit<R>, map: (R) -> T) {
        when (edit) {
            is ListEdit.Insert -> {
                shown.add(edit.index, edit.row)
                items.add(edit.index, map(edit.row))
                notifier.inserted(edit.index)
            }
            is ListEdit.Rewrite -> {
                shown[edit.index] = edit.row
                items[edit.index] = map(edit.row)
                notifier.changed(edit.index)
            }
            is ListEdit.Remove -> {
                shown.removeAt(edit.index)
                items.removeAt(edit.index)
                notifier.removed(edit.index, 1)
            }
            is ListEdit.Move -> {
                // Check both ends first: a half-applied move would leave shown and items apart.
                if (edit.from !in shown.indices || edit.to !in shown.indices) throw IndexOutOfBoundsException()
                shown.add(edit.to, shown.removeAt(edit.from))
                items.add(edit.to, items.removeAt(edit.from))
                notifier.moved(edit.from, edit.to)
            }
        }
    }

    private fun reconcile(rows: List<R>, map: (R) -> T) {
        rows.forEachIndexed { index, row ->
            when {
                index >= shown.size -> {
                    shown.add(row)
                    items.add(map(row))
                    notifier.inserted(index)
                }
                key(shown[index]) != key(row) -> {
                    shown[index] = row
                    items[index] = map(row)
                    notifier.changed(index)
                }
            }
        }
        val extra = shown.size - rows.size
        if (extra > 0) {
            shown.subList(rows.size, shown.size).clear()
            items.subList(rows.size, items.size).clear()
            notifier.removed(rows.size, extra)
        }
    }
}

/**
 * Adapter over the [ListEntry] rows of one DBlayer stream, fed by a [ProjectionApplier].
 * [headerCount] fixed rows stay before the entries. While no entry is stored,
 * [setPlaceholders] shows empty card blocks.
 */
abstract class EntryAdapter<VH : RecyclerView.ViewHolder>(
    private val headerCount: Int = 0,
) : RecyclerView.Adapter<VH>() {

    private val applier = ProjectionApplier<ListEntry, ListEntry>(asNotifier(headerCount), { it }, ::entryKey)
    val entries: List<ListEntry> get() = applier.items
    private var placeholders = 0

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

    /** Applies the last delivery of [projection]; the placeholders go before the first entry arrives. */
    fun apply(projection: ListProjection<ListEntry>) {
        if (entries.isEmpty() && projection.rows.isNotEmpty()) setPlaceholders(0)
        applier.deliverProjection(projection)
    }

    companion object {
        const val VIEW_ENTRY = 0
        const val VIEW_PLACEHOLDER = 1
        const val VIEW_HEADER = 2
    }
}

/** Applies the last delivery of a DBlayer list [projection]. */
fun <T> ProjectionApplier<ListEntry, T>.deliverProjection(projection: ListProjection<ListEntry>): Boolean =
    deliver(projection.revision, projection.base, projection.lastEdits, projection.rows)

/** Applies one delivery of a list of films, see [pub.tushflix.data.LocalCatalog.filmStream]. */
fun <R : Any> ProjectionApplier<R, Item>.deliverFilms(films: FilmRows<R>): Boolean =
    deliver(films.revision, films.base, films.edits, films.rows, films.film)

/** Applier of a list of films: it takes [deliverFilms] only, the films come decoded with each delivery. */
fun filmApplier(notifier: ListNotifier, items: MutableList<Item> = mutableListOf()) =
    ProjectionApplier<ListEntry, Item>(notifier, { error("use deliverFilms") }, ::entryKey, items)

/** Empty blocks of one card or row layout, shown while nothing is stored and the first fetch runs. */
class PlaceholderAdapter(
    private val layout: Int,
    private val count: Int,
    private val bind: (View) -> Unit = {},
) : RecyclerView.Adapter<PlaceholderAdapter.BlockVH>() {

    class BlockVH(view: View) : RecyclerView.ViewHolder(view)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): BlockVH {
        val view = LayoutInflater.from(parent.context).inflate(layout, parent, false)
        view.isFocusable = false
        bind(view)
        return BlockVH(view)
    }

    override fun getItemCount(): Int = count

    override fun onBindViewHolder(holder: BlockVH, position: Int) = Unit
}
