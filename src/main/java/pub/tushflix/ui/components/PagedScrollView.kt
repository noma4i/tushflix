package pub.tushflix.ui.components

import android.content.Context
import android.graphics.Rect
import android.util.AttributeSet
import android.view.View
import android.view.ViewGroup
import androidx.core.widget.NestedScrollView

/**
 * Vertical scroll of a first page and a section below it (spec 07 R3.5). The first child of the
 * content is exactly as high as the viewport. Focus alone decides the offset: focus on the first
 * page shows the top, focus below it shows the end. The scroll view itself never takes focus.
 */
class PagedScrollView(context: Context, attrs: AttributeSet?) : NestedScrollView(context, attrs) {

    init {
        // NestedScrollView makes itself focusable in its constructor.
        isFocusable = false
        isFocusableInTouchMode = false
    }

    private val content: ViewGroup get() = getChildAt(0) as ViewGroup

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        content.getChildAt(0).layoutParams.height = MeasureSpec.getSize(heightMeasureSpec)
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
