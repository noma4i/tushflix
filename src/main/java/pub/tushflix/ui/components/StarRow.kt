package pub.tushflix.ui.components

import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.children
import pub.tushflix.R

/** What a star row shows: [stars] of [STAR_COUNT] are filled. */
data class StarRowModel(
    val title: String,
    val valueText: String,
    val stars: Int,
)

internal const val STAR_COUNT = 9

/** For each of the [STAR_COUNT] stars of a line with [value] stars: is it filled. */
internal fun filledStars(value: Int): List<Boolean> = List(STAR_COUNT) { it < value }

/** The value after 1 step of [delta] from [value], 0..[STAR_COUNT]. */
internal fun stepStars(value: Int, delta: Int): Int = (value + delta).coerceIn(0, STAR_COUNT)

/** Row with a value text and a line of stars; the screen changes the value on D-pad LEFT/RIGHT. */
class StarRow : Component<StarRowModel> {

    override fun create(parent: ViewGroup): View {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.component_star_row, parent, false)
        val line = view.findViewById<LinearLayout>(R.id.st_stars)
        val size = view.resources.getDimensionPixelSize(R.dimen.component_row_icon)
        val gap = view.resources.getDimensionPixelSize(R.dimen.space_sm)
        repeat(STAR_COUNT) { index ->
            val star = ImageView(view.context).apply { setImageResource(R.drawable.ic_star) }
            line.addView(star, LinearLayout.LayoutParams(size, size).apply { if (index > 0) marginStart = gap })
        }
        return view
    }

    override fun bind(view: View, model: StarRowModel) {
        view.findViewById<TextView>(R.id.st_title).text = model.title
        view.findViewById<TextView>(R.id.st_value).text = model.valueText
        val filled = ContextCompat.getColorStateList(view.context, R.color.tushflix_accent)
        val empty = ContextCompat.getColorStateList(view.context, R.color.tushflix_chip_bg)
        val stars = view.findViewById<LinearLayout>(R.id.st_stars).children.filterIsInstance<ImageView>()
        stars.zip(filledStars(model.stars).asSequence()).forEach { (star, on) -> star.imageTintList = if (on) filled else empty }
        view.contentDescription = model.title
        ViewCompat.setStateDescription(view, model.valueText)
    }

    /** Calls [onStep] with -1 on LEFT and +1 on RIGHT, also on a held key; the key is consumed. */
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
