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

/**
 * Focusable row list: title + meta line from [toRow], click by position. It reads [rows] as given:
 * a screen that edits the list tells the adapter through its notify calls.
 */
class SimpleRowAdapter<T>(
    private val rows: List<T>,
    private val toRow: (T) -> Pair<String, String>,
    private val onClick: (Int) -> Unit,
) : RecyclerView.Adapter<SimpleRowAdapter.RowVH>() {

    class RowVH(view: View) : RecyclerView.ViewHolder(view) {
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
        val (title, meta) = toRow(rows[position])
        holder.title.text = title
        holder.meta.text = meta
        holder.itemView.setOnClickListener { onClick(position) }
    }
}

/** Rows that are title and meta pairs already. */
fun SimpleRowAdapter(
    rows: List<Pair<String, String>>,
    onClick: (Int) -> Unit,
): SimpleRowAdapter<Pair<String, String>> = SimpleRowAdapter(rows, { it }, onClick)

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
