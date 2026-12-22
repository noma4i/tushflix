package pub.tushflix.ui

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.util.AttributeSet
import android.util.Log
import android.view.View
import android.widget.FrameLayout
import androidx.media3.common.Player
import pub.tushflix.ui.components.fadeVisible

private const val SAMPLE_MS = 1_000L
private const val SIGN_FADE_MS = 250L

/** Half of the 1.6 s pulse: the animator runs down and back. */
private const val PULSE_HALF_MS = 800L
private const val PULSE_LOW_ALPHA = 0.35f

private const val LOG_TAG = "NetworkSlow"

/** The sample of this player now; the arguments are the signals the player screen owns. */
internal fun Player.networkSlowSample(
    elapsedMs: Long,
    firstPictureShown: Boolean,
    waitingForNetwork: Boolean,
    countdownActive: Boolean,
    epoch: Int,
    tracksChangedAtMs: Long?,
) = NetworkSlowSample(
    tracksChangedAtMs = tracksChangedAtMs,
    elapsedMs = elapsedMs,
    playbackState = playbackState,
    playWhenReady = playWhenReady,
    isLoading = isLoading,
    positionMs = currentPosition,
    bufferedMs = bufferedPosition,
    durationMs = duration,
    firstPictureShown = firstPictureShown,
    waitingForNetwork = waitingForNetwork,
    countdownActive = countdownActive,
    epoch = epoch,
)

/**
 * The slow network sign (W4.7.14). Between [start] and [stop] it reads one sample per second and on
 * [sampleNow]; a null sample (no media) starts the measure anew. It fades itself; its child pulses while it is visible.
 */
class NetworkSlowSignView(context: Context, attrs: AttributeSet?) : FrameLayout(context, attrs) {

    private val monitor = NetworkSlowMonitor()
    private var read: () -> NetworkSlowSample? = { null }
    private var pulse: ObjectAnimator? = null
    private var shown = false
    private var running = false
    private var loggedReason: SlowReason? = null
    private var upAtMs = 0L

    private val tick = object : Runnable {
        override fun run() {
            val sample = read()
            if (sample == null) monitor.reset()
            show(sample != null && monitor.update(sample))
            logChange(sample)
            postDelayed(this, SAMPLE_MS)
        }
    }

    override fun onFinishInflate() {
        super.onFinishInflate()
        pulse = ObjectAnimator.ofFloat(getChildAt(0), View.ALPHA, 1f, PULSE_LOW_ALPHA).apply {
            duration = PULSE_HALF_MS
            repeatMode = ValueAnimator.REVERSE
            repeatCount = ValueAnimator.INFINITE
        }
    }

    internal fun start(read: () -> NetworkSlowSample?) {
        this.read = read
        running = true
        sampleNow()
    }

    /** A sample at this moment, the next one a second later: a stall does not wait for the tick. */
    fun sampleNow() {
        if (!running) return
        removeCallbacks(tick)
        tick.run()
    }

    /** A stopped screen: no samples, no sign, no animator. */
    fun stop() {
        running = false
        removeCallbacks(tick)
        monitor.reset()
        logChange(null)
        shown = false
        animate().cancel()
        visibility = GONE
        alpha = 1f
    }

    private fun show(visible: Boolean) {
        if (visible == shown) return
        shown = visible
        fadeVisible(visible, fullMs = SIGN_FADE_MS)
    }

    /** One line when the sign goes up or down, or its reason changes while it is up; none per sample. */
    private fun logChange(sample: NetworkSlowSample?) {
        val reason = monitor.reason
        if (reason == loggedReason) return
        val now = SystemClock.elapsedRealtime()
        if (reason == null) {
            Log.i(LOG_TAG, "down after=${now - upAtMs}ms")
        } else if (sample != null) {
            if (loggedReason == null) upAtMs = now
            Log.i(
                LOG_TAG,
                "up reason=$reason reserve=${sample.reserveMs} state=${sample.playbackState} " +
                    "loading=${sample.isLoading} position=${sample.positionMs} " +
                    "buffered=${sample.bufferedMs} epoch=${sample.epoch}",
            )
        }
        loggedReason = reason
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (changedView !== this) return
        val animator = pulse ?: return
        // With system animations off the sign stays still at full opacity.
        val animate = Build.VERSION.SDK_INT < Build.VERSION_CODES.O || ValueAnimator.areAnimatorsEnabled()
        if (visibility == VISIBLE && animate) {
            animator.start()
        } else {
            animator.cancel()
            getChildAt(0).alpha = 1f
        }
    }
}
