package pub.tushflix.ui

import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.widget.FrameLayout
import com.airbnb.lottie.LottieAnimationView
import pub.tushflix.R
import pub.tushflix.ui.components.fadeVisible

private const val LOADER_FADE_MS = 200L

/**
 * The player loader (W4.7.10) in the place of `exo_buffering`: a scrim over the whole screen with the brand
 * can, faded as one view. Media3 alone owns the buffering state: its [setVisibility] calls are the request,
 * and this view itself stays visible. It is measured as the screen, so it also covers the letterbox bars
 * from inside the content frame, under the subtitles; the PlayerView must not clip its children.
 */
class PlayerLoaderView(context: Context, attrs: AttributeSet?) : FrameLayout(context, attrs) {

    /** True from the first READY of the current media. */
    var playbackStarted: () -> Boolean = { false }

    lateinit var can: LottieAnimationView
        private set
    private lateinit var content: View
    private var shown = false

    override fun onFinishInflate() {
        super.onFinishInflate()
        content = findViewById(R.id.loader_content)
        can = findViewById(R.id.loader_can)
        // The drawing, not the canvas, stands on the screen center.
        val (x, y) = canCenteringShift(can.layoutParams.width.toFloat())
        can.translationX = x
        can.translationY = y
    }

    override fun setVisibility(visibility: Int) {
        val step = loaderStep(visibility == VISIBLE, shown, playbackStarted())
        if (step == LoaderStep.KEEP) return
        shown = step == LoaderStep.SHOW
        content.fadeVisible(shown, fullMs = LOADER_FADE_MS)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val screen = resources.displayMetrics
        super.onMeasure(
            MeasureSpec.makeMeasureSpec(screen.widthPixels, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(screen.heightPixels, MeasureSpec.EXACTLY),
        )
    }
}
