package pub.tushflix.ui.components

import android.view.Choreographer
import android.view.View
import android.widget.ImageView
import coil.decode.DataSource
import coil.load
import coil.request.ImageResult
import coil.request.SuccessResult
import coil.transition.CrossfadeTransition
import coil.transition.Transition
import coil.transition.TransitionTarget

/** Loads a card image: the placeholder stays until the reveal wave reaches this view. */
internal fun ImageView.loadCard(url: String?) {
    CardReveal.cancel(this)
    load(url) { transitionFactory(CardReveal) }
}

/** Empties a card image and takes it out of the reveal wave. */
internal fun ImageView.clearCard() {
    CardReveal.cancel(this)
    setImageDrawable(null)
}

/**
 * The one [RevealQueue] of the process on the display frames. A view is held only while it waits:
 * detach, a new load and [clearCard] drop it. Coil loads a reattached view again by itself.
 */
private object CardReveal : Transition.Factory, Choreographer.FrameCallback, View.OnAttachStateChangeListener {

    private const val FADE_MS = 200
    private const val DEFAULT_REFRESH_HZ = 60f

    private val fade = CrossfadeTransition.Factory(FADE_MS)
    private var periodNanos = (1_000_000_000L / DEFAULT_REFRESH_HZ).toLong()
    private val location = IntArray(2)

    private val queue = RevealQueue<View>(
        clock = System::nanoTime,
        requestFrame = { Choreographer.getInstance().postFrameCallback(this) },
        rank = ::rankOf,
    )

    override fun create(target: TransitionTarget, result: ImageResult): Transition {
        if (result !is SuccessResult) return Transition.Factory.NONE.create(target, result)
        return Transition {
            val view = target.view
            view.display?.refreshRate?.takeIf { it > 0f }?.let { periodNanos = (1_000_000_000L / it).toLong() }
            view.removeOnAttachStateChangeListener(this)
            view.addOnAttachStateChangeListener(this)
            queue.submit(view, fromMemory = result.dataSource == DataSource.MEMORY_CACHE) {
                view.removeOnAttachStateChangeListener(this)
                // The crossfade itself sets a memory cache image without a fade.
                fade.create(target, result).transition()
            }
        }
    }

    fun cancel(view: View) {
        view.removeOnAttachStateChangeListener(this)
        queue.cancel(view)
    }

    override fun doFrame(frameTimeNanos: Long) = queue.onFrame(frameTimeNanos, periodNanos)

    override fun onViewAttachedToWindow(view: View) = Unit

    override fun onViewDetachedFromWindow(view: View) = cancel(view)

    private fun rankOf(view: View): RevealRank {
        view.getLocationOnScreen(location)
        val focused = generateSequence(view) { it.parent as? View }.any { it.isFocused }
        return RevealRank(focused, top = location[1], left = location[0])
    }
}
