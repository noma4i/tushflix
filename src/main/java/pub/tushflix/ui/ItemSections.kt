package pub.tushflix.ui

import android.graphics.Rect
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.SimpleItemAnimator
import pub.tushflix.R
import pub.tushflix.model.Episode
import pub.tushflix.ui.components.FadeAxis
import pub.tushflix.ui.components.PagedScrollView
import pub.tushflix.ui.components.applyEdgeFade

private const val EPISODE_CARD_WIDTH_DP = 240
private const val ENTER_MS = 180L

/**
 * The sections below page 1. Every section has a fixed height (header plus one horizontal row), so
 * the scroll offsets do not depend on what is bound. A row has an adapter, and so card views and
 * images, only while [boundSections] holds it; the other rows are empty.
 */
internal class ItemSections(
    private val scroll: PagedScrollView,
    private val container: LinearLayout,
    private val similarAdapter: RecyclerView.Adapter<*>,
    private val onMoved: () -> Unit,
    private val onFocused: (Episode?) -> Unit,
    private val onPlay: (Episode) -> Unit,
) {

    private inner class Row(var section: ItemSection) {
        val view: View = LayoutInflater.from(container.context).inflate(R.layout.component_item_section, container, false)
        val header: TextView = view.findViewById(R.id.section_header)
        val list: RecyclerView = view.findViewById(R.id.section_list)
        val layout = FadeSafeLayoutManager(list)
        private val episodes: EpisodeCardsAdapter? = if (section.kind == SectionKind.SIMILAR) {
            null
        } else {
            EpisodeCardsAdapter(
                section.episodes,
                cardWidthDp = EPISODE_CARD_WIDTH_DP,
                onFocus = onFocused,
                onBlur = { onFocused(null) },
                onClick = onPlay,
            )
        }
        private val adapter: RecyclerView.Adapter<*> get() = episodes ?: similarAdapter

        /** Card the row was left on; null until focus left it, then the row opens at [start]. */
        var memory: Int? = null

        private val start: Int get() = startEpisodeIndex(section.episodes.map { it.isWatched() })

        init {
            val height = if (episodes == null) R.dimen.similar_row_height else R.dimen.episode_row_height
            list.updateLayoutParams { this.height = list.resources.getDimensionPixelSize(height) }
            list.layoutManager = layout
            // Full screen width with inner padding: cards scroll under it, so the fade sits on the view edge.
            list.applyEdgeFade(FadeAxis.Horizontal, atViewEdge = true)
            (list.itemAnimator as? SimpleItemAnimator)?.supportsChangeAnimations = false
            bindHeader()
        }

        fun position(): Int = (memory ?: start).coerceIn(0, (adapter.itemCount - 1).coerceAtLeast(0))

        fun update(next: ItemSection) {
            if (next == section) return
            val oldStart = start
            section = next
            bindHeader()
            episodes?.submit(next.episodes)
            if (memory == null && oldStart != start && list.adapter != null && !list.hasFocus()) layout.showAt(start)
        }

        fun setBound(bound: Boolean) {
            if (bound == (list.adapter != null)) return
            if (bound) {
                list.adapter = adapter
                layout.showAt(position())
            } else if (!list.hasFocus()) {
                list.adapter = null
            }
        }

        private fun bindHeader() {
            val res = header.resources
            val title = when (section.kind) {
                SectionKind.SEASON -> res.getString(R.string.season_row, section.season)
                SectionKind.VIDEOS -> res.getString(R.string.episodes_section)
                SectionKind.SIMILAR -> res.getString(R.string.similar_title)
            }
            val text = SpannableStringBuilder(title)
            if (section.kind != SectionKind.SIMILAR) {
                val count = section.episodes.size
                text.append("   ").append(
                    res.getString(
                        russianPlural(count, R.string.series_count_one, R.string.series_count_few, R.string.series_count_many),
                        count,
                    ),
                    ForegroundColorSpan(header.context.getColor(R.color.tushflix_text_muted)),
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
                )
            }
            header.text = text
        }
    }

    private var rows: List<Row> = emptyList()
    private var actionReturn: View? = null
    private val refresh = Runnable { bindVisible() }

    init {
        scroll.onMoved = {
            onMoved()
            scroll.removeCallbacks(refresh)
            scroll.post(refresh)
        }
    }

    val isEmpty: Boolean get() = rows.isEmpty()

    /** Edits the rows in place by key: a kept row keeps its view, focus and remembered card. */
    fun submit(sections: List<ItemSection>) {
        val old = rows.associateBy { it.section.key }
        val keys = sections.map { it.key }.toSet()
        rows.filter { it.section.key !in keys }.forEach {
            it.list.adapter = null
            container.removeView(it.view)
        }
        rows = sections.mapIndexed { index, section ->
            old[section.key]?.also { it.update(section) } ?: Row(section).also { row ->
                container.addView(row.view, index)
                if (scroll.isLaidOut) {
                    row.view.alpha = 0f
                    row.view.animate().alpha(1f).setDuration(ENTER_MS).start()
                }
            }
        }
        container.isVisible = rows.isNotEmpty()
        scroll.onMoved?.invoke()
    }

    private fun bindVisible() {
        val window = boundSections(
            rows.map { container.top + it.view.top },
            rows.map { it.view.height },
            scroll.scrollY,
            scroll.height,
        )
        rows.forEachIndexed { index, row -> row.setBound(index in window) }
    }

    /**
     * D-pad of the sections: LEFT / RIGHT stay in the row, UP / DOWN move to the neighbour section
     * at its own card, UP from the first one returns to the action row.
     */
    fun handleKey(event: KeyEvent, actionRow: ViewGroup, fallback: View): Boolean {
        if (event.action != KeyEvent.ACTION_DOWN || rows.isEmpty()) return false
        val index = rows.indexOfFirst { it.list.hasFocus() }
        if (index < 0) {
            if (event.keyCode != KeyEvent.KEYCODE_DPAD_DOWN || !actionRow.hasFocus()) return false
            actionReturn = actionRow.focusedChild
            val first = rows.first()
            focus(first, if (first.section.kind == SectionKind.SIMILAR) 0 else first.position())
            return true
        }
        val row = rows[index]
        val card = row.list.focusedChild ?: return false
        val position = row.list.getChildAdapterPosition(card)
        return when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> position <= 0
            KeyEvent.KEYCODE_DPAD_RIGHT -> position >= (row.list.adapter?.itemCount ?: 0) - 1
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                row.memory = position
                val next = if (event.keyCode == KeyEvent.KEYCODE_DPAD_UP) index - 1 else index + 1
                when {
                    next < 0 -> (actionReturn?.takeIf { it.isShown } ?: fallback).requestFocus()
                    next < rows.size -> focus(rows[next], rows[next].position())
                }
                true
            }
            else -> false
        }
    }

    private fun focus(row: Row, position: Int) {
        row.setBound(true)
        val card = row.list.findViewHolderForAdapterPosition(position)?.itemView
        if (card != null && !row.list.isLayoutRequested) {
            card.requestFocus()
            return
        }
        row.layout.showAt(position)
        row.list.post { row.list.findViewHolderForAdapterPosition(position)?.itemView?.requestFocus() }
    }
}

/** Horizontal row that keeps the focused card clear of the edge fade (W0.3). */
private class FadeSafeLayoutManager(list: RecyclerView) :
    LinearLayoutManager(list.context, HORIZONTAL, false) {

    private val fade = list.resources.getDimensionPixelSize(R.dimen.list_fade_edge)

    fun showAt(position: Int) = scrollToPositionWithOffset(position, if (position == 0) 0 else fade)

    override fun requestChildRectangleOnScreen(
        parent: RecyclerView,
        child: View,
        rect: Rect,
        immediate: Boolean,
        focusedChildVisible: Boolean,
    ): Boolean = super.requestChildRectangleOnScreen(
        parent, child, Rect(rect.left - fade, rect.top, rect.right + fade, rect.bottom), immediate, focusedChildVisible,
    )
}
