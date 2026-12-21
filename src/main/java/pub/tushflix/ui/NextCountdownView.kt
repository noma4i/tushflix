package pub.tushflix.ui

import android.animation.TimeAnimator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Build
import android.os.SystemClock
import android.util.AttributeSet
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import pub.tushflix.R
import pub.tushflix.ui.components.Pill
import pub.tushflix.ui.components.PillModel
import pub.tushflix.ui.components.PillStyle
import pub.tushflix.ui.components.fadeVisible

private const val FADE_IN_MS = 300L
private const val FADE_OUT_MS = 200L
private const val RING_WIDTH_DP = 8f
private const val RING_START_DEGREES = -90f

/** The texts of the episode the countdown leads to. */
internal data class NextLabels(val title: String, val episode: String, val number: Int)

/** W4.7.13: the full screen countdown and its stopped screen. */
internal class NextCountdownView(context: Context, attrs: AttributeSet?) : FrameLayout(context, attrs) {
    private val ringBox: View
    private val ring: CountdownRing
    private val seconds: TextView
    private val title: TextView
    private val episode: TextView
    private val stoppedText: TextView
    private val hint: TextView
    private val button: View

    /** The button of the stopped screen. */
    var onStartClick: () -> Unit = {}

    init {
        LayoutInflater.from(context).inflate(R.layout.view_next_countdown, this)
        ringBox = findViewById(R.id.next_ring_box)
        ring = findViewById(R.id.next_ring)
        seconds = findViewById(R.id.next_seconds)
        title = findViewById(R.id.next_title)
        episode = findViewById(R.id.next_episode)
        stoppedText = findViewById(R.id.next_stopped)
        hint = findViewById(R.id.next_hint)
        val container = findViewById<ViewGroup>(R.id.next_button_box)
        button = Pill().create(container)
        button.setOnClickListener { onStartClick() }
        container.addView(button)
    }

    fun showCounting(labels: NextLabels, secondsLeft: Int, remainingMs: Long) {
        bind(labels)
        setStopped(false)
        setSeconds(secondsLeft)
        ring.run(remainingMs)
        fadeVisible(true, fullMs = FADE_IN_MS)
    }

    fun setSeconds(value: Int) {
        seconds.text = value.toString()
    }

    fun showStopped(labels: NextLabels) {
        bind(labels)
        ring.stop()
        setStopped(true)
        fadeVisible(true, fullMs = FADE_IN_MS)
        button.requestFocus()
    }

    fun hide() {
        ring.stop()
        fadeVisible(false, View.GONE, FADE_OUT_MS)
    }

    private fun setStopped(stopped: Boolean) {
        ringBox.isVisible = !stopped
        hint.isVisible = !stopped
        stoppedText.isVisible = stopped
        button.isVisible = stopped
    }

    private fun bind(labels: NextLabels) {
        title.text = labels.title
        episode.text = labels.episode
        val label = context.getString(R.string.next_start, labels.number)
        Pill().bind(button, PillModel(key = "next", label = label, style = PillStyle.PRIMARY))
    }
}

/** The red ring that empties over [COUNTDOWN_MS]; with system animations off it stays as drawn at the start. */
internal class CountdownRing(context: Context, attrs: AttributeSet?) : View(context, attrs) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = RING_WIDTH_DP * resources.displayMetrics.density
        color = ContextCompat.getColor(context, R.color.tushflix_accent)
    }
    private var fraction = 1f
    private var endMs = 0L

    // A TimeAnimator follows the clock: the animator duration scale does not stretch the ring.
    private val animator = TimeAnimator().apply {
        setTimeListener { _, _, _ -> update() }
    }

    fun run(remainingMs: Long) {
        endMs = SystemClock.uptimeMillis() + remainingMs
        update()
        val animate = Build.VERSION.SDK_INT < Build.VERSION_CODES.O || ValueAnimator.areAnimatorsEnabled()
        if (animate) animator.start()
    }

    fun stop() = animator.cancel()

    private fun update() {
        val left = (endMs - SystemClock.uptimeMillis()).coerceAtLeast(0)
        fraction = left.toFloat() / COUNTDOWN_MS
        invalidate()
        if (left == 0L) animator.cancel()
    }

    override fun onDraw(canvas: Canvas) {
        val inset = paint.strokeWidth / 2
        canvas.drawArc(inset, inset, width - inset, height - inset, RING_START_DEGREES, 360f * fraction, false, paint)
    }

    override fun onDetachedFromWindow() {
        stop()
        super.onDetachedFromWindow()
    }
}
