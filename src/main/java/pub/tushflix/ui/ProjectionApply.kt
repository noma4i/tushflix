package pub.tushflix.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.noma4i.dblayer.ListEdit

/** What a screen list tells its widget after one step: the steps of RecyclerView.Adapter. */
interface ListNotifier {
    fun inserted(index: Int)
    fun changed(index: Int)
    fun removed(index: Int, count: Int)
    fun moved(from: Int, to: Int)
}

/** [ListNotifier] that forwards to the `notifyItem*` calls of an adapter. */
fun RecyclerView.Adapter<*>.asNotifier(): ListNotifier = object : ListNotifier {
    override fun inserted(index: Int) = notifyItemInserted(index)
    override fun changed(index: Int) = notifyItemChanged(index)
    override fun removed(index: Int, count: Int) = notifyItemRangeRemoved(index, count)
    override fun moved(from: Int, to: Int) = notifyItemMoved(from, to)
}

/**
 * Keeps a screen list equal to the rows of a stream that reaches the screen through a StateFlow,
 * which holds the latest value only. A delivery that continues from the revision shown applies its
 * edits in place. After a skipped delivery its edits do not fit the shown list, so the list is
 * reconciled with the rows: replace changed positions, add or remove at the tail. [key] tells
 * whether two rows show the same data. [items] is the screen model, in row order.
 */
class ProjectionApplier<R : Any, T>(
    private val notifier: ListNotifier,
    private val map: (R) -> T,
    private val key: (R) -> Any?,
) {
    val items = mutableListOf<T>()
    private val shown = mutableListOf<R>()
    private var revision: Long? = null

    /** Applies one delivery. Returns false when it carries no list or repeats the revision shown. */
    fun deliver(revision: Long?, base: Long?, edits: List<ListEdit<R>>, rows: List<R>): Boolean {
        val next = revision ?: return false
        if (next == this.revision) return false
        val continuous = base == null || base == this.revision
        this.revision = next
        if (continuous) {
            try {
                edits.forEach(::apply)
            } catch (_: IndexOutOfBoundsException) {
                // The edits did not fit the shown rows: the reconcile below closes the gap.
            }
        }
        if (shown.map(key) != rows.map(key)) reconcile(rows)
        return true
    }

    private fun apply(edit: ListEdit<R>) {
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
                shown.add(edit.to, shown.removeAt(edit.from))
                items.add(edit.to, items.removeAt(edit.from))
                notifier.moved(edit.from, edit.to)
            }
        }
    }

    private fun reconcile(rows: List<R>) {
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
