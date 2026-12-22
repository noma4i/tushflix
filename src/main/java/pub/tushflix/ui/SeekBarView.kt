package pub.tushflix.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat
import pub.tushflix.R

/**
 * The bar of the seek strip (W4.7.11): red up to the old position, cream between the old and the new one,
 * a round knob at the new one. The line starts and ends on the same x as the line of the DefaultTimeBar.
 */
internal class SeekBarView(context: Context, attrs: AttributeSet?) : View(context, attrs) {
    /** The inset of the line from the view edges, as in DefaultTimeBar. */
    val linePad: Int = (resources.getDimensionPixelSize(R.dimen.player_scrubber_dragged_size) + 1) / 2

    private val lineHeight = resources.getDimensionPixelSize(R.dimen.player_bar_height).toFloat()
    private val knobRadius = resources.getDimensionPixelSize(R.dimen.player_seek_knob_size) / 2f
    private val track = paint(R.color.tushflix_chip_bg)
    private val played = paint(R.color.tushflix_accent)
    private val moved = paint(R.color.tushflix_brand_cream)
    private var oldFraction = 0f
    private var newFraction = 0f

    fun bind(oldMs: Long, newMs: Long, durationMs: Long) {
        oldFraction = seekFraction(oldMs, durationMs)
        newFraction = seekFraction(newMs, durationMs)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val start = linePad.toFloat()
        val length = width - 2 * start
        val top = (height - lineHeight) / 2
        val bottom = top + lineHeight
        val from = start + length * minOf(oldFraction, newFraction)
        val to = start + length * maxOf(oldFraction, newFraction)
        canvas.drawRect(start, top, start + length, bottom, track)
        canvas.drawRect(start, top, from, bottom, played)
        canvas.drawRect(from, top, to, bottom, moved)
        canvas.drawCircle(start + length * newFraction, height / 2f, knobRadius, moved)
    }

    private fun paint(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = ContextCompat.getColor(context, color)
    }
}
