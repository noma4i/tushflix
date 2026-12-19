package pub.tushflix.ui

import android.content.Context
import android.util.AttributeSet
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import coil.load
import com.noma4i.dblayer.models.ListEntry
import pub.tushflix.R
import pub.tushflix.data.LocalCatalog

/** True when the right pane shows another folder than the focused one. */
internal fun shouldSwapPane(current: Int?, focused: Int): Boolean = current != focused

/** Folder row count: the stored list size wins, the server field only while the folder list was never fetched. */
internal fun folderCountText(storedCount: Int?, serverCount: Int?): Int? = storedCount ?: serverCount

/** FrameLayout with a fixed 2:3 poster ratio: the height follows the measured width. */
class PosterFrameLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : FrameLayout(context, attrs) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        super.onMeasure(
            widthMeasureSpec,
            MeasureSpec.makeMeasureSpec(width * 3 / 2, MeasureSpec.EXACTLY),
        )
    }
}

/**
 * Poster tiles of one bookmark folder in the right pane. A tile click opens the item, a long press
 * removes it from the folder, LEFT in the first column calls [onLeftEdge].
 */
class BookmarkCardAdapter(
    private val catalog: LocalCatalog,
    private val columns: Int,
    private val onOpen: (Int) -> Unit,
    private val onRemove: (ListEntry) -> Unit,
    private val onLeftEdge: () -> Unit,
) : EntryAdapter<BookmarkCardAdapter.CardVH>() {

    class CardVH(view: View) : RecyclerView.ViewHolder(view) {
        val poster: ImageView = view.findViewById(R.id.card_poster)
        val title: TextView = view.findViewById(R.id.card_title)
        val year: TextView = view.findViewById(R.id.card_year)
    }

    fun cardAt(position: Int): ListEntry? = if (position in entries.indices) entryAt(position) else null

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): CardVH =
        CardVH(LayoutInflater.from(parent.context).inflate(R.layout.bookmark_tile, parent, false))

    override fun onBindViewHolder(holder: CardVH, position: Int) {
        val view = holder.itemView
        val entry = entryAt(position)
        val item = catalog.decodeItem(entry.payload)
        holder.title.text = item.title ?: ""
        holder.year.text = item.year?.toString() ?: ""
        val url = item.posters?.medium?.takeIf { it.isNotBlank() } ?: item.posters?.small.orEmpty()
        if (url.isNotBlank()) {
            holder.poster.load(url)
        } else {
            holder.poster.setImageResource(R.drawable.tv_banner)
        }
        val id = item.id ?: 0
        view.setOnClickListener { if (id > 0) onOpen(id) }
        view.setOnLongClickListener {
            onRemove(entry)
            true
        }
        view.setOnKeyListener { _, keyCode, event ->
            val atEdge = holder.bindingAdapterPosition % columns == 0
            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT && event.action == KeyEvent.ACTION_DOWN && atEdge) {
                onLeftEdge()
                true
            } else {
                false
            }
        }
        view.isFocusable = true
    }
}
