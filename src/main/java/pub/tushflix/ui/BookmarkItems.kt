package pub.tushflix.ui

import android.content.Context
import android.util.AttributeSet
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.recyclerview.widget.RecyclerView
import com.noma4i.dblayer.models.ListEntry
import pub.tushflix.data.LocalCatalog
import pub.tushflix.model.Item
import pub.tushflix.ui.components.CardWidth
import pub.tushflix.ui.components.Component
import pub.tushflix.ui.components.EntryComponentAdapter
import pub.tushflix.ui.components.PosterCard
import pub.tushflix.ui.components.PosterCardModel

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

/** The poster card of one bookmarked item: medium poster, else small; the year as meta. */
internal fun bookmarkCard(item: Item): PosterCardModel = PosterCardModel(
    key = item.id ?: 0,
    posterUrl = item.posters?.medium?.takeIf { it.isNotBlank() } ?: item.posters?.small,
    title = item.title.orEmpty(),
    meta = item.year?.takeIf { it > 0 }?.toString(),
)

/** True for a LEFT key press on a card in the first of [columns] columns, at adapter [position]. */
internal fun isLeftEdgeKey(keyCode: Int, action: Int, position: Int, columns: Int): Boolean =
    keyCode == KeyEvent.KEYCODE_DPAD_LEFT && action == KeyEvent.ACTION_DOWN && position >= 0 && position % columns == 0

/** [PosterCard] that reports LEFT in the first column to [onLeftEdge]; the position comes from the parent list. */
private class LeftEdgeCard(
    private val inner: Component<PosterCardModel>,
    private val columns: Int,
    private val onLeftEdge: () -> Unit,
) : Component<PosterCardModel> by inner {

    override fun create(parent: ViewGroup): View = inner.create(parent).also { view ->
        view.setOnKeyListener { v, keyCode, event ->
            val position = (v.parent as? RecyclerView)?.getChildAdapterPosition(v) ?: RecyclerView.NO_POSITION
            val atEdge = isLeftEdgeKey(keyCode, event.action, position, columns)
            if (atEdge) onLeftEdge()
            atEdge
        }
    }
}

/**
 * Poster cards of one bookmark folder in the right pane. A card click opens the item, a long press
 * removes it from the folder, LEFT in the first column calls [onLeftEdge].
 */
fun bookmarkCardAdapter(
    catalog: LocalCatalog,
    columns: Int,
    onOpen: (Int) -> Unit,
    onRemove: (ListEntry) -> Unit,
    onLeftEdge: () -> Unit,
): EntryComponentAdapter<PosterCardModel> = EntryComponentAdapter(
    component = LeftEdgeCard(PosterCard(CardWidth.FILL), columns, onLeftEdge),
    toModel = { entry -> bookmarkCard(catalog.decodeItem(entry.payload)) },
    onClick = { entry -> (catalog.decodeItem(entry.payload).id ?: 0).takeIf { it > 0 }?.let(onOpen) },
    onLongClick = { entry ->
        onRemove(entry)
        true
    },
)
