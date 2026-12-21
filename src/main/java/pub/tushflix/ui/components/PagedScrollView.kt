package pub.tushflix.ui.components

import android.content.Context
import android.graphics.Rect
import android.util.AttributeSet
import android.view.View
import android.view.ViewGroup
import androidx.core.widget.NestedScrollView
import pub.tushflix.R

/**
 * Offset that puts a section with [sectionTop] (content coordinates) [margin] below the top, never
 * past the end of the content.
 */
fun sectionScrollOffset(sectionTop: Int, margin: Int, contentHeight: Int, viewport: Int): Int =
    (sectionTop - margin).coerceIn(0, (contentHeight - viewport).coerceAtLeast(0))

/**
 * Vertical scroll of a first page and sections below it (spec 07 R3.5, R3.6). The content has two
 * children: the first page, as high as the viewport minus [peek], and the container of the sections,
 * so [peek] px of the first section show at rest. Focus alone decides the offset: focus on the first
 * page shows the top, focus in a section shows that section near the top. The scroll view itself
 * never takes focus.
 */
class PagedScrollView(context: Context, attrs: AttributeSet?) : NestedScrollView(context, attrs) {

    init {
        // NestedScrollView makes itself focusable in its constructor.
        isFocusable = false
        isFocusableInTouchMode = false
    }

    private val content: ViewGroup get() = getChildAt(0) as ViewGroup

    private var target = 0

    /** Called after every scroll step and layout pass. */
    var onMoved: (() -> Unit)? = null

    /** A section inserted above the focused one moves it: the offset follows. */
    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        val next = findFocus()?.let(::offsetFor)
        if (next != null && next != target) {
            target = next
            scrollTo(0, next)
        }
        onMoved?.invoke()
    }

    override fun onScrollChanged(l: Int, t: Int, oldl: Int, oldt: Int) {
        super.onScrollChanged(l, t, oldl, oldt)
        onMoved?.invoke()
    }

    var peek: Int = 0
        set(value) {
            if (field == value) return
            field = value
            // The first page must be measured again: its specs do not change by themselves.
            content.getChildAt(0).requestLayout()
        }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        content.getChildAt(0).layoutParams.height = MeasureSpec.getSize(heightMeasureSpec) - peek
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    /** No minimal scroll to the focused view: [requestChildFocus] picks the offset. */
    override fun computeScrollDeltaToGetChildRectOnScreen(rect: Rect): Int = 0

    override fun requestChildFocus(child: View, focused: View) {
        super.requestChildFocus(child, focused)
        target = offsetFor(focused)
        smoothScrollTo(0, target)
    }

    /** Scroll offset that puts the first section at the top; 0 with no sections. */
    val firstSectionOffset: Int
        get() {
            val sections = content.getChildAt(1) as ViewGroup
            val first = sections.getChildAt(0) ?: return 0
            return sectionOffset(sections, first)
        }

    private fun offsetFor(focused: View): Int {
        val sections = content.getChildAt(1)
        var view = focused
        while (view.parent !== sections) view = view.parent as? View ?: return 0
        return sectionOffset(sections, view)
    }

    private fun sectionOffset(sections: View, section: View): Int {
        val margin = resources.getDimensionPixelSize(R.dimen.screen_margin_v)
        return sectionScrollOffset(sections.top + section.top, margin, content.height, height)
    }
}
