package pub.tushflix.ui

import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import pub.tushflix.R
import pub.tushflix.model.Collection
import pub.tushflix.model.Item
import pub.tushflix.ui.components.CardWidth
import pub.tushflix.ui.components.Component
import pub.tushflix.ui.components.ComponentHolder
import pub.tushflix.ui.components.EpisodeRow
import pub.tushflix.ui.components.EpisodeRowModel
import pub.tushflix.ui.components.ImageSizes
import pub.tushflix.ui.components.ListRow
import pub.tushflix.ui.components.ListRowModel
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
            val child = lm.findViewByPosition(lm.findFirstVisibleItemPosition())
            if (child != null && !child.hasFocus()) {
                child.isFocusable = true
                child.requestFocus()
            }
        }
    })
}

/**
 * Focusable row list: title + meta line from [toRow], click by position. It reads [rows] as given:
 * a screen that edits the list tells the adapter through its notify calls.
 */
class SimpleRowAdapter<T>(
    private val rows: List<T>,
    private val toRow: (T) -> Pair<String, String>,
    private val onClick: (Int) -> Unit,
    private val maxWidthPx: Int = 0,
) : RecyclerView.Adapter<ComponentHolder>() {

    private val component: Component<Pair<String, String>> = ListRowPairs

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ComponentHolder {
        val view = component.create(parent)
        if (maxWidthPx > 0) {
            val available = parent.width - parent.paddingLeft - parent.paddingRight
            if (available > maxWidthPx) view.layoutParams.width = maxWidthPx
        }
        return ComponentHolder(view)
    }

    override fun getItemCount(): Int = rows.size

    override fun onBindViewHolder(holder: ComponentHolder, position: Int) {
        component.bind(holder.itemView, toRow(rows[position]))
        holder.itemView.setOnClickListener { onClick(position) }
    }
}

/** Title and meta pair on the [ListRow] component: the meta is the subtitle. */
private object ListRowPairs : Component<Pair<String, String>> {
    private val row = ListRow()

    override fun create(parent: ViewGroup): View = row.create(parent)

    override fun bind(view: View, model: Pair<String, String>) =
        row.bind(view, ListRowModel(key = model.first, title = model.first, subtitle = model.second))
}

/** Rows that are title and meta pairs already. */
fun SimpleRowAdapter(
    rows: List<Pair<String, String>>,
    maxWidthPx: Int = 0,
    onClick: (Int) -> Unit,
): SimpleRowAdapter<Pair<String, String>> = SimpleRowAdapter(rows, { it }, onClick, maxWidthPx)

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
        card.bind(
            holder.itemView,
            PosterCardModel(
                key = item.id ?: position,
                posterUrl = posterUrlOf(item),
                title = splitTitle(item.title).first,
                meta = item.year?.toString(),
                badge = badgeOf(item),
            ),
        )
        holder.itemView.setOnClickListener { onClick(item.id ?: 0) }
    }

    override fun onViewRecycled(holder: ComponentHolder) = card.unbind(holder.itemView)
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
