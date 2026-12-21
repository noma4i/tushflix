package pub.tushflix.ui

import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.widget.FrameLayout
import com.airbnb.lottie.LottieAnimationView
import pub.tushflix.R
import pub.tushflix.ui.components.fadeVisible

private const val LOADER_FADE_MS = 200L

/** A wait after the first picture that ends sooner shows nothing (W4.7.14). */
private const val RING_DELAY_MS = 300L

/**
 * The player loader in the place of `exo_buffering`: before the first picture a scrim with the brand can
 * (W4.7.10), later a dim with the red ring (W4.7.14), each faded as one view. Media3 alone owns the
 * buffering state: its [setVisibility] calls are the request, and this view itself stays visible. It is
 * measured as the screen, so it also covers the letterbox bars from inside the content frame, under the
 * subtitles; the PlayerView must not clip its children.
 */
class PlayerLoaderView(context: Context, attrs: AttributeSet?) : FrameLayout(context, attrs) {

    /** True from the first READY of the current media. */
    var playbackStarted: () -> Boolean = { false }

    lateinit var can: LottieAnimationView
        private set
    private lateinit var content: View
    private lateinit var ring: View
    private var face = LoaderFace.NONE
    private val ringDue = Runnable { show(loaderStep(true, face, playbackStarted(), delayOver = true)) }

    override fun onFinishInflate() {
        super.onFinishInflate()
        content = findViewById(R.id.loader_content)
        ring = findViewById(R.id.loader_ring)
        can = findViewById(R.id.loader_can)
        // The drawing, not the canvas, stands on the screen center.
        val (x, y) = canCenteringShift(can.layoutParams.width.toFloat())
        can.translationX = x
        can.translationY = y
    }

    override fun setVisibility(visibility: Int) {
        show(loaderStep(visibility == VISIBLE, face, playbackStarted()))
    }

    /** A repeated request (a new seek in the same wait) restarts neither the delay nor the fade. */
    private fun show(next: LoaderFace) {
        if (next == face) return
        face = next
        removeCallbacks(ringDue)
        if (next == LoaderFace.RING_PENDING) postDelayed(ringDue, RING_DELAY_MS)
        content.fadeVisible(next == LoaderFace.CAN, fullMs = LOADER_FADE_MS)
        // The can comes at once, so the ring must not fade out over it.
        if (next == LoaderFace.CAN) {
            ring.animate().cancel()
            ring.visibility = GONE
            ring.alpha = 1f
        } else {
            ring.fadeVisible(next == LoaderFace.RING, fullMs = LOADER_FADE_MS)
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val screen = resources.displayMetrics
        super.onMeasure(
            MeasureSpec.makeMeasureSpec(screen.widthPixels, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(screen.heightPixels, MeasureSpec.EXACTLY),
        )
    }
}
