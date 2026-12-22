package pub.tushflix.ui

import android.content.Context
import android.util.AttributeSet
import android.view.LayoutInflater
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import pub.tushflix.R
import pub.tushflix.ui.components.fadeVisible
import kotlin.math.roundToInt

private const val FADE_IN_MS = 120L
private const val FADE_OUT_MS = 200L
private const val OPAQUE = 255

/**
 * The seek strip (W4.7.11): a bottom scrim, the step text above the knob, the bar and the times. With the
 * overlay open only the step text shows, over the bar of the overlay.
 */
internal class SeekCounterView(context: Context, attrs: AttributeSet?) : LinearLayout(context, attrs) {
    private val label: TextView
    private val bar: SeekBarView
    private val times: View
    private val fromStart: TextView
    private val left: TextView
    private val words = seekWords(context)
    private var bound: SeekStatus? = null
    private var boundOverlayShown = false

    init {
        orientation = VERTICAL
        // The knob at an end of the bar is wider than the inset of the line.
        clipChildren = false
        LayoutInflater.from(context).inflate(R.layout.view_seek_counter, this)
        label = findViewById(R.id.seek_label)
        bar = findViewById(R.id.seek_bar)
        times = findViewById(R.id.seek_times)
        fromStart = findViewById(R.id.seek_from_start)
        left = findViewById(R.id.seek_left)
    }

    fun show(status: SeekStatus, overlayShown: Boolean) {
        bind(status, overlayShown)
        fadeVisible(true, fullMs = FADE_IN_MS)
    }

    fun hide() = fadeVisible(false, View.GONE, FADE_OUT_MS)

    fun bind(status: SeekStatus, overlayShown: Boolean) {
        if (boundOverlayShown != overlayShown || bound == null) {
            boundOverlayShown = overlayShown
            background?.mutate()?.alpha = if (overlayShown) 0 else OPAQUE
            bar.visibility = if (overlayShown) View.INVISIBLE else View.VISIBLE
            times.visibility = bar.visibility
        }
        if (bound?.deltaMs == status.deltaMs && bound?.targetMs == status.targetMs) return
        bound = status
        label.text = seekStepText(status.deltaMs, words)
        fromStart.text = seekFromStartText(status.targetMs, words)
        left.text = seekRemainingText(status.durationMs - status.targetMs, words)
        bar.bind(status.targetMs - status.deltaMs, status.targetMs, status.durationMs)
        placeLabel()
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        placeLabel()
    }

    /** Centers the step text above the knob, inside the side insets. Before the first layout: [onLayout]. */
    private fun placeLabel() {
        val status = bound ?: return
        if (width == 0) return
        val x = seekLabelX(
            fraction = seekFraction(status.targetMs, status.durationMs),
            textWidth = label.paint.measureText(label.text.toString()).roundToInt(),
            stripWidth = width,
            inset = paddingLeft,
            linePad = bar.linePad,
        )
        label.translationX = (x - label.left).toFloat()
    }
}

private fun seekWords(context: Context): SeekWords {
    fun text(id: Int) = context.getString(id)
    return SeekWords(
        forwardBy = text(R.string.player_seek_forward_by),
        backBy = text(R.string.player_seek_back_by),
        minutes = PluralForms(
            text(R.string.player_seek_minutes_one),
            text(R.string.player_seek_minutes_few),
            text(R.string.player_seek_minutes_many),
        ),
        seconds = PluralForms(
            text(R.string.player_seek_seconds_one),
            text(R.string.player_seek_seconds_few),
            text(R.string.player_seek_seconds_many),
        ),
        shortHours = text(R.string.player_seek_short_hours),
        shortMinutes = text(R.string.player_seek_short_minutes),
        shortSeconds = text(R.string.player_seek_short_seconds),
    )
}
