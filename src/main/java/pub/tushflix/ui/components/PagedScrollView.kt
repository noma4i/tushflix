package pub.tushflix.ui.components

import android.content.Context
import android.graphics.Rect
import android.util.AttributeSet
import android.view.View
import android.view.ViewGroup
import androidx.core.widget.NestedScrollView

/**
 * Offset that puts a section with [sectionTop] (content coordinates) [margin] below the top, never
 * past the end of the content.
 */
fun sectionScrollOffset(sectionTop: Int, margin: Int, contentHeight: Int, viewport: Int): Int =
    (sectionTop - margin).coerceIn(0, (contentHeight - viewport).coerceAtLeast(0))

/**
 * Vertical scroll of a first page and a section below it (spec 07 R3.5). The first child of the
 * content is as high as the viewport minus [peek], so [peek] px of the section show at rest. Focus
 * alone decides the offset: focus on the first page shows the top, focus below it shows the end.
 * The scroll view itself never takes focus.
 */
class PagedScrollView(context: Context, attrs: AttributeSet?) : NestedScrollView(context, attrs) {

    init {
        // NestedScrollView makes itself focusable in its constructor.
        isFocusable = false
        isFocusableInTouchMode = false
    }

    private val content: ViewGroup get() = getChildAt(0) as ViewGroup

    /** Called after every scroll step and layout pass. */
    var onMoved: (() -> Unit)? = null

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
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

    /** No minimal scroll to the focused view: [requestChildFocus] picks one of the two offsets. */
    override fun computeScrollDeltaToGetChildRectOnScreen(rect: Rect): Int = 0

    override fun requestChildFocus(child: View, focused: View) {
        super.requestChildFocus(child, focused)
        val rect = Rect()
        focused.getDrawingRect(rect)
        offsetDescendantRectToMyCoords(focused, rect)
        val below = rect.top >= content.getChildAt(0).height
        smoothScrollTo(0, if (below) content.height - height else 0)
    }
}
