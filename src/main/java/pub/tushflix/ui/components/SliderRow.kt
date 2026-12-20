package pub.tushflix.ui.components

import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ProgressBar
import android.widget.TextView
import pub.tushflix.R

/** What a slider row shows: [fraction] 0..1 is value over ceiling. */
data class SliderRowModel(
    val key: Any,
    val title: String,
    val valueText: String,
    val fraction: Float,
)

private const val BAR_MAX = 1000

/** Progress bar position of a fraction, kept inside 0..BAR_MAX. */
internal fun SliderRowModel.barProgress(): Int = (fraction.coerceIn(0f, 1f) * BAR_MAX).toInt()

/** Row with a value text and a thin accent bar; the screen changes the value on D-pad LEFT/RIGHT. */
class SliderRow : Component<SliderRowModel> {

    override fun create(parent: ViewGroup): View =
        LayoutInflater.from(parent.context).inflate(R.layout.component_slider_row, parent, false)

    override fun bind(view: View, model: SliderRowModel) {
        view.findViewById<TextView>(R.id.sr_title).text = model.title
        view.findViewById<TextView>(R.id.sr_value).text = model.valueText
        view.findViewById<ProgressBar>(R.id.sr_bar).progress = model.barProgress()
    }

    /** Calls [onStep] with -1 on LEFT and +1 on RIGHT; the key is consumed. */
    fun onStep(view: View, onStep: (Int) -> Unit) {
        view.setOnKeyListener { _, keyCode, event ->
            if (event.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
            when (keyCode) {
                KeyEvent.KEYCODE_DPAD_LEFT -> { onStep(-1); true }
                KeyEvent.KEYCODE_DPAD_RIGHT -> { onStep(+1); true }
                else -> false
            }
        }
    }
}
