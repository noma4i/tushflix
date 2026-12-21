package pub.tushflix.ui

import android.content.Context
import android.util.AttributeSet
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import pub.tushflix.R
import pub.tushflix.ui.components.fadeVisible

private const val FADE_IN_MS = 120L
private const val FADE_OUT_MS = 200L

/** The seek pill (W4.7.11): arrows, the seeked time, the target of the duration and a thin bar at the target. */
internal class SeekCounterView(context: Context, attrs: AttributeSet?) : LinearLayout(context, attrs) {
    private val arrows: ImageView
    private val delta: TextView
    private val target: TextView
    private val bar: ProgressBar
    private var bound: SeekStatus? = null

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        LayoutInflater.from(context).inflate(R.layout.view_seek_counter, this)
        arrows = findViewById(R.id.seek_arrows)
        delta = findViewById(R.id.seek_delta)
        target = findViewById(R.id.seek_target)
        bar = findViewById(R.id.seek_bar)
    }

    fun show(status: SeekStatus) {
        bind(status)
        fadeVisible(true, fullMs = FADE_IN_MS)
    }

    fun hide() = fadeVisible(false, View.GONE, FADE_OUT_MS)

    fun bind(status: SeekStatus) {
        if (bound?.deltaMs == status.deltaMs && bound?.targetMs == status.targetMs) return
        bound = status
        arrows.setImageResource(if (status.deltaMs < 0) R.drawable.ic_player_rew else R.drawable.ic_player_ffwd)
        delta.text = seekDeltaLabel(status.deltaMs)
        target.text = context.getString(R.string.player_seek_target, seekClock(status.targetMs), seekClock(status.durationMs))
        bar.progress = if (status.durationMs > 0) (status.targetMs * bar.max / status.durationMs).toInt() else 0
    }
}
