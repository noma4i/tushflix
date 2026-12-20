package pub.tushflix.ui.components

import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView
import com.noma4i.dblayer.models.ListEntry
import pub.tushflix.ui.EntryAdapter

/** View holder of every component adapter. */
class ComponentHolder(view: View) : RecyclerView.ViewHolder(view)

/**
 * RecyclerView adapter that shows a list of models with one [Component]. [submit] diffs by [key]:
 * a row with the same key and an equal model stays untouched, so focus and scroll stay.
 */
class ComponentAdapter<M : Any>(
    private val component: Component<M>,
    private val key: (M) -> Any,
    private val onClick: ((M) -> Unit)? = null,
    private val onLongClick: ((M) -> Boolean)? = null,
    private val onFocus: ((M) -> Unit)? = null,
) : RecyclerView.Adapter<ComponentHolder>() {

    private var items: List<M> = emptyList()

    fun submit(next: List<M>) {
        val old = items
        val diff = DiffUtil.calculateDiff(object : DiffUtil.Callback() {
            override fun getOldListSize() = old.size
            override fun getNewListSize() = next.size
            override fun areItemsTheSame(oldPosition: Int, newPosition: Int) = key(old[oldPosition]) == key(next[newPosition])
            override fun areContentsTheSame(oldPosition: Int, newPosition: Int) = old[oldPosition] == next[newPosition]
        })
        items = next
        diff.dispatchUpdatesTo(this)
    }

    override fun getItemCount(): Int = items.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ComponentHolder {
        val holder = ComponentHolder(component.create(parent))
        onClick?.let { click -> holder.itemView.setOnClickListener { holder.modelOrNull()?.let(click) } }
        onLongClick?.let { longClick -> holder.itemView.setOnLongClickListener { holder.modelOrNull()?.let(longClick) ?: false } }
        onFocus?.let { focus ->
            val inner = holder.itemView.onFocusChangeListener
            holder.itemView.setOnFocusChangeListener { v, focused ->
                inner?.onFocusChange(v, focused)
                if (focused) holder.modelOrNull()?.let(focus)
            }
        }
        return holder
    }

    override fun onBindViewHolder(holder: ComponentHolder, position: Int) = component.bind(holder.itemView, items[position])

    override fun onViewRecycled(holder: ComponentHolder) = component.unbind(holder.itemView)

    private fun ComponentHolder.modelOrNull(): M? = bindingAdapterPosition.takeIf { it != RecyclerView.NO_POSITION }?.let(items::get)
}

/**
 * [EntryAdapter] that shows the [ListEntry] rows of one DBlayer stream with one [Component], so
 * `ProjectionApplier` deliveries (`apply(projection)`) and placeholders keep working. [toModel]
 * maps one entry to its model at bind time.
 */
class EntryComponentAdapter<M : Any>(
    private val component: Component<M>,
    private val toModel: (ListEntry) -> M,
    private val onClick: ((ListEntry) -> Unit)? = null,
    private val onLongClick: ((ListEntry) -> Boolean)? = null,
) : EntryAdapter<ComponentHolder>() {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ComponentHolder {
        val holder = ComponentHolder(component.create(parent))
        if (viewType == VIEW_PLACEHOLDER) {
            holder.itemView.isFocusable = false
            return holder
        }
        onClick?.let { click -> holder.itemView.setOnClickListener { holder.entryOrNull()?.let(click) } }
        onLongClick?.let { longClick -> holder.itemView.setOnLongClickListener { holder.entryOrNull()?.let(longClick) ?: false } }
        return holder
    }

    override fun onBindViewHolder(holder: ComponentHolder, position: Int) {
        if (!isPlaceholder(position)) component.bind(holder.itemView, toModel(entryAt(position)))
    }

    override fun onViewRecycled(holder: ComponentHolder) = component.unbind(holder.itemView)

    private fun ComponentHolder.entryOrNull(): ListEntry? =
        bindingAdapterPosition.takeIf { it != RecyclerView.NO_POSITION && !isPlaceholder(it) }?.let(::entryAt)
}
