package pub.kinopub.venomoose.ui

import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import coil.load
import pub.kinopub.venomoose.R
import pub.kinopub.venomoose.model.Item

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