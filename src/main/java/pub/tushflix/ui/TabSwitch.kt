package pub.tushflix.ui

import android.view.View
import kotlinx.coroutines.CoroutineScope
import pub.tushflix.ui.components.FocusDelay

/**
 * Tab selection of a tab row (spec 07-ui-redesign W7.2): a focus waits [debounceMs] of rest and
 * applies only the last tab of a fast pass; a click applies at once and drops the pending focus.
 */
class TabSwitch<T>(
    scope: CoroutineScope,
    debounceMs: Long,
    private val apply: (T) -> Unit,
) {
    private val delay = FocusDelay<T>(scope, debounceMs, {}, apply)

    fun focus(tab: T) = delay.focus(tab)

    fun click(tab: T) {
        delay.cancel()
        apply(tab)
    }

    fun cancel() = delay.cancel()

    companion object {
        const val DEBOUNCE_MS = 250L
        const val FADE_OUT_MS = 120L
        const val FADE_IN_MS = 180L
    }
}

/**
 * Fades this view out, runs [swap] on the faded view, fades it back in. The old content stays
 * visible until the fade-out ends, so no empty frame shows. A new call replaces a running one.
 */
fun View.fadeSwap(swap: () -> Unit) {
    animate().cancel()
    animate().alpha(0f).setDuration(TabSwitch.FADE_OUT_MS).withEndAction {
        swap()
        animate().alpha(1f).setDuration(TabSwitch.FADE_IN_MS).start()
    }.start()
}
