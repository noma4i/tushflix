package pub.tushflix.ui

import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.annotation.LayoutRes
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import coil.load
import pub.tushflix.R
import pub.tushflix.model.Collection
import pub.tushflix.model.Item
import pub.tushflix.model.Posters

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
    @LayoutRes private val layout: Int = R.layout.folder_row,
    private val maxWidthPx: Int = 0,
) : RecyclerView.Adapter<SimpleRowAdapter.RowVH>() {

    class RowVH(view: View) : RecyclerView.ViewHolder(view) {
        val title: TextView = view.findViewById(R.id.row_title)
        val meta: TextView = view.findViewById(R.id.row_meta)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RowVH {
        val view = LayoutInflater.from(parent.context).inflate(layout, parent, false)
        if (maxWidthPx > 0) {
            val available = parent.width - parent.paddingLeft - parent.paddingRight
            if (available > maxWidthPx) view.layoutParams.width = maxWidthPx
        }
        return RowVH(view)
    }

    override fun getItemCount(): Int = rows.size

    override fun onBindViewHolder(holder: RowVH, position: Int) {
        val (title, meta) = toRow(rows[position])
        holder.title.text = title
        holder.meta.text = meta
        holder.itemView.setOnClickListener { onClick(position) }
    }
}

/** Rows that are title and meta pairs already. */
fun SimpleRowAdapter(
    rows: List<Pair<String, String>>,
    @LayoutRes layout: Int = R.layout.folder_row,
    maxWidthPx: Int = 0,
    onClick: (Int) -> Unit,
): SimpleRowAdapter<Pair<String, String>> = SimpleRowAdapter(rows, { it }, onClick, layout, maxWidthPx)

/** The image of a collection tile: medium poster, else big, else small; null when all are blank. */
internal fun collectionImage(posters: Posters?): String? =
    listOf(posters?.medium, posters?.big, posters?.small).firstOrNull { !it.isNullOrBlank() }

/** Grid of 16:9 collection tiles: image with scrim, title and watchers; click by position. Reads [items] as given. */
class CollectionTilesAdapter(
    private val items: List<Collection>,
    private val onClick: (Int) -> Unit,
) : RecyclerView.Adapter<CollectionTilesAdapter.TileVH>() {

    class TileVH(view: View) : RecyclerView.ViewHolder(view) {
        val image: ImageView = view.findViewById(R.id.tile_image)
        val scrim: View = view.findViewById(R.id.tile_scrim)
        val title: TextView = view.findViewById(R.id.tile_title)
        val meta: TextView = view.findViewById(R.id.tile_meta)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): TileVH =
        TileVH(LayoutInflater.from(parent.context).inflate(R.layout.card_collection_tile, parent, false))

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: TileVH, position: Int) {
        val collection = items[position]
        holder.title.text = collection.title.orEmpty()
        holder.meta.text = holder.itemView.context.getString(R.string.collections_watchers, collection.watchers ?: 0)
        val url = collectionImage(collection.posters)
        if (url != null) {
            holder.image.visibility = View.VISIBLE
            holder.scrim.visibility = View.VISIBLE
            holder.image.load(url) { crossfade(250) }
        } else {
            holder.image.setImageDrawable(null)
            holder.image.visibility = View.GONE
            holder.scrim.visibility = View.GONE
        }
        holder.itemView.setOnClickListener { onClick(position) }
    }
}

/** Vertical list of item cards: poster, title, year; click by item id. Reads [items] as given. */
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
        holder.title.text = splitTitle(item.title).first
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

/** The adapter position of the row that holds focus, or null. */
fun RecyclerView.focusedPosition(): Int? {
    val focus = findFocus() ?: return null
    val position = findContainingViewHolder(focus)?.bindingAdapterPosition ?: return null
    return position.takeIf { it != RecyclerView.NO_POSITION }
}
