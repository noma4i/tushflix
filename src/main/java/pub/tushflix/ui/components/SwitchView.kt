package pub.tushflix.ui.components

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import kotlin.math.abs
import kotlin.math.roundToInt
import pub.tushflix.R

/** Time of a full slide of the knob (spec 07 R1.2a). */
internal const val SWITCH_MS = 160L

/** Sizes of the switch in one unit. An inset is the gap between the knob and its end of the pill. */
internal data class SwitchSize(
    val width: Float,
    val height: Float,
    val knobOff: Float,
    val knobOn: Float,
    val insetOff: Float,
    val insetOn: Float,
)

internal data class SwitchKnob(val centerX: Float, val centerY: Float, val radius: Float)

/** The knob at [progress] 0 (off, small, left) .. 1 (on, large, right). */
internal fun switchKnob(size: SwitchSize, progress: Float): SwitchKnob {
    fun mix(off: Float, on: Float) = off + (on - off) * progress
    return SwitchKnob(
        centerX = mix(size.insetOff + size.knobOff / 2, size.width - size.insetOn - size.knobOn / 2),
        centerY = size.height / 2,
        radius = mix(size.knobOff, size.knobOn) / 2,
    )
}

/** How a bind draws: the end state at once, a slide to it, or nothing new (a running slide goes on). */
internal enum class SwitchChange { SNAP, SLIDE, KEEP }

/** [previousKey] is null before the first bind. Only the same row, attached, can slide. */
internal fun switchChange(previousKey: Any?, previousOn: Boolean, key: Any, on: Boolean, attached: Boolean): SwitchChange = when {
    !attached || previousKey != key -> SwitchChange.SNAP
    previousOn != on -> SwitchChange.SLIDE
    else -> SwitchChange.KEEP
}

/** The on/off switch of a list row: a pill with a knob. It takes no focus, the row does. */
class SwitchView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {

    private val size = SwitchSize(
        width = dimen(R.dimen.switch_width),
        height = dimen(R.dimen.switch_height),
        knobOff = dimen(R.dimen.switch_knob_off),
        knobOn = dimen(R.dimen.switch_knob_on),
        insetOff = dimen(R.dimen.switch_inset_off),
        insetOn = dimen(R.dimen.switch_inset_on),
    )
    private val outline = dimen(R.dimen.switch_outline)
    private val trackOff = color(R.color.tushflix_switch_track_off)
    private val trackOn = color(R.color.tushflix_accent)
    private val muted = color(R.color.tushflix_text_muted)
    private val cream = color(R.color.tushflix_brand_cream)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    private var key: Any? = null
    private var on = false
    private var progress = 0f
    private var slide: ValueAnimator? = null

    fun show(key: Any, on: Boolean) {
        val change = switchChange(this.key, this.on, key, on, isAttachedToWindow)
        this.key = key
        this.on = on
        when (change) {
            SwitchChange.SNAP -> snap()
            SwitchChange.SLIDE -> slideToState()
            SwitchChange.KEEP -> Unit
        }
    }

    /** The view shows a row without a switch: the next [show] is a first one. */
    fun clear() {
        key = null
        stop()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) =
        setMeasuredDimension(size.width.roundToInt(), size.height.roundToInt())

    override fun onDraw(canvas: Canvas) {
        val corner = size.height / 2
        paint.style = Paint.Style.FILL
        paint.color = ColorUtils.blendARGB(trackOff, trackOn, progress)
        canvas.drawRoundRect(0f, 0f, size.width, size.height, corner, corner, paint)

        // The outline belongs to the off state and fades out on the way to on.
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = outline
        paint.color = ColorUtils.setAlphaComponent(muted, ((1f - progress) * 255).roundToInt())
        val half = outline / 2
        canvas.drawRoundRect(half, half, size.width - half, size.height - half, corner - half, corner - half, paint)

        val knob = switchKnob(size, progress)
        paint.style = Paint.Style.FILL
        paint.color = ColorUtils.blendARGB(muted, cream, progress)
        canvas.drawCircle(knob.centerX, knob.centerY, knob.radius, paint)
    }

    override fun onDetachedFromWindow() {
        snap()
        super.onDetachedFromWindow()
    }

    private fun snap() {
        stop()
        progress = target()
        invalidate()
    }

    private fun slideToState() {
        stop()
        val to = target()
        slide = ValueAnimator.ofFloat(progress, to).apply {
            duration = (SWITCH_MS * abs(to - progress)).roundToInt().toLong()
            addUpdateListener {
                progress = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private fun stop() {
        slide?.cancel()
        slide = null
    }

    private fun target() = if (on) 1f else 0f

    private fun dimen(id: Int) = resources.getDimension(id)

    private fun color(id: Int) = ContextCompat.getColor(context, id)
}
