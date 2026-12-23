package pub.tushflix.ui

import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import pub.tushflix.R
import pub.tushflix.model.Collection
import pub.tushflix.model.Item
import pub.tushflix.ui.components.CardWidth
import pub.tushflix.ui.components.ComponentHolder
import pub.tushflix.ui.components.EpisodeRow
import pub.tushflix.ui.components.EpisodeRowModel
import pub.tushflix.ui.components.ImageSizes
import pub.tushflix.ui.components.PosterCard
import pub.tushflix.ui.components.PosterCardModel
import pub.tushflix.ui.components.WideTile
import pub.tushflix.ui.components.WideTileModel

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
            var first = lm.findFirstVisibleItemPosition()
            // A full width row of a grid is a section header: it takes no focus, the card after it does.
            if (lm is GridLayoutManager && lm.spanCount > 1 && first != RecyclerView.NO_POSITION &&
                lm.spanSizeLookup.getSpanSize(first) == lm.spanCount
            ) {
                first++
            }
            val child = lm.findViewByPosition(first)
            if (child != null && !child.hasFocus()) {
                child.isFocusable = true
                child.requestFocus()
            }
        }
    })
}

/** Grid of 16:9 collection tiles: image with scrim, title and watchers; click by position. Reads [items] as given. */
class CollectionTilesAdapter(
    private val items: List<Collection>,
    private val onClick: (Int) -> Unit,
) : RecyclerView.Adapter<ComponentHolder>() {

    private val tile = WideTile(CardWidth.FILL)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ComponentHolder = ComponentHolder(tile.create(parent))

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: ComponentHolder, position: Int) {
        val collection = items[position]
        tile.bind(
            holder.itemView,
            WideTileModel(
                key = collection.id ?: position,
                imageUrl = ImageSizes.collectionTile(collection.posters),
                title = collection.title.orEmpty(),
                meta = holder.itemView.context.getString(R.string.collections_watchers, collection.watchers ?: 0),
            ),
        )
        holder.itemView.setOnClickListener { onClick(position) }
    }

    override fun onViewRecycled(holder: ComponentHolder) = tile.unbind(holder.itemView)
}

/** Vertical list of item cards: poster, title, year; click by item id. Reads [items] as given; [badgeOf] gives the card badge. */
class ItemCardsAdapter(
    private val items: List<Item>,
    private val badgeOf: (Item) -> String? = { null },
    private val onClick: (Int) -> Unit,
) : RecyclerView.Adapter<ComponentHolder>() {

    private val card = PosterCard(CardWidth.FILL)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ComponentHolder = ComponentHolder(card.create(parent))

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: ComponentHolder, position: Int) {
        val item = items[position]
        card.bindItem(holder.itemView, item, position, badgeOf(item), onClick)
    }

    override fun onViewRecycled(holder: ComponentHolder) = card.unbind(holder.itemView)
}

/** The card of one item: poster, local title, year; click by item id. */
internal fun PosterCard.bindItem(view: View, item: Item, position: Int, badge: String?, onClick: (Int) -> Unit) {
    bind(
        view,
        PosterCardModel(
            key = item.id ?: position,
            posterUrl = posterUrlOf(item),
            title = splitTitle(item.title).first,
            meta = item.year?.toString(),
            badge = badge,
        ),
    )
    view.setOnClickListener { onClick(item.id ?: 0) }
}

/**
 * The series rows of the list view over [items]; [cellOf] gives the last episode of an item id,
 * [episodeArrived] refreshes it in place. Click by item id.
 */
class EpisodeRowsAdapter(
    private val items: List<Item>,
    private val cellOf: (Int) -> EpisodeCell?,
    private val dateOf: (Item) -> String,
    private val onClick: (Int) -> Unit,
) : RecyclerView.Adapter<ComponentHolder>() {

    private val row = EpisodeRow()

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ComponentHolder = ComponentHolder(row.create(parent))

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: ComponentHolder, position: Int) {
        val item = items[position]
        val (title, original) = splitTitle(item.title)
        row.bind(holder.itemView, EpisodeRowModel(title, original, cellOf(item.id ?: 0), dateOf(item)))
        holder.itemView.setOnClickListener { onClick(item.id ?: 0) }
    }

    override fun onBindViewHolder(holder: ComponentHolder, position: Int, payloads: MutableList<Any>) {
        if (payloads.isEmpty() || payloads.any { it != EPISODE }) return onBindViewHolder(holder, position)
        row.bindCell(holder.itemView, cellOf(items[position].id ?: 0))
    }

    fun episodeArrived(id: Int) {
        val position = items.indexOfFirst { it.id == id }
        if (position >= 0) notifyItemChanged(position, EPISODE)
    }

    private companion object {
        const val EPISODE = "episode"
    }
}

/** The adapter position of the row that holds focus, or null. */
fun RecyclerView.focusedPosition(): Int? {
    val focus = findFocus() ?: return null
    val position = findContainingViewHolder(focus)?.bindingAdapterPosition ?: return null
    return position.takeIf { it != RecyclerView.NO_POSITION }
}
