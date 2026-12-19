package pub.tushflix.ui.components

import android.view.View
import android.view.ViewGroup
import androidx.annotation.DimenRes

/**
 * One reusable piece of UI: a layout plus the code that fills it. A screen maps its data to [M]
 * and hands it to the component; it never inflates the layout itself.
 */
interface Component<M> {
    /** Inflates a new view for [parent] without attaching it. */
    fun create(parent: ViewGroup): View

    /** Shows [model] in a view made by [create]. */
    fun bind(view: View, model: M)

    /** Drops what [bind] loaded, for example images, before the view is reused. */
    fun unbind(view: View) = Unit
}

/** How a card or tile takes its width: a fixed dimen (rows) or the whole grid cell (height follows the ratio). */
enum class CardWidth { FIXED, FILL }

internal const val FOCUS_SCALE = 1.05f
internal const val FOCUS_MS = 150L

/** Scales the view to [FOCUS_SCALE] in [FOCUS_MS] while it has focus. */
internal fun View.scaleOnFocus() {
    onFocusChangeListener = View.OnFocusChangeListener { view, focused ->
        val scale = if (focused) FOCUS_SCALE else 1f
        view.animate().scaleX(scale).scaleY(scale).setDuration(FOCUS_MS).start()
    }
}

/** Sets the root width from [width]: [fixed] dimen for FIXED, match_parent for FILL. */
internal fun View.applyWidth(width: CardWidth, @DimenRes fixed: Int) {
    val params = layoutParams ?: return
    params.width = if (width == CardWidth.FILL) ViewGroup.LayoutParams.MATCH_PARENT else resources.getDimensionPixelSize(fixed)
    layoutParams = params
}
