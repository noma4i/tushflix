package pub.tushflix.ui.components

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.core.view.isVisible
import pub.tushflix.R

/** PRIMARY = accent, SECONDARY = card, ICON = square button with an icon only. */
enum class PillStyle { PRIMARY, SECONDARY, ICON }

/** What a pill shows. [value] joins the label as "label · value"; [selected] draws the accent underline. */
data class PillModel(
    val key: Any,
    @DrawableRes val iconRes: Int? = null,
    val label: String,
    val value: String? = null,
    val style: PillStyle = PillStyle.SECONDARY,
    val selected: Boolean = false,
)

/** Texts and visibilities of a pill, free of Android types. */
data class PillViewState(
    val text: String,
    val textVisible: Boolean,
    val iconVisible: Boolean,
    val iconOnly: Boolean,
    val underlineVisible: Boolean,
    val style: PillStyle,
)

/** Rules: an ICON pill shows no text (the label is its description); an icon-less ICON pill stays empty. */
fun PillModel.toViewState(): PillViewState {
    val iconOnly = style == PillStyle.ICON
    val joined = if (value.isNullOrBlank()) label else "$label \u00b7 $value"
    return PillViewState(
        text = if (iconOnly) "" else joined,
        textVisible = !iconOnly,
        iconVisible = iconRes != null,
        iconOnly = iconOnly,
        underlineVisible = selected && !iconOnly,
        style = style,
    )
}

/** Rounded button: focus = 2dp white stroke inside the bounds, no scale, never a white fill. */
class Pill : Component<PillModel> {

    override fun create(parent: ViewGroup): View {
        return LayoutInflater.from(parent.context).inflate(R.layout.component_pill, parent, false)
    }

    override fun bind(view: View, model: PillModel) {
        val state = model.toViewState()
        val res = view.resources
        view.setBackgroundResource(backgroundOf(state.style))
        view.contentDescription = model.label
        view.minimumWidth = if (state.iconOnly) res.getDimensionPixelSize(R.dimen.button_height) else 0
        val icon = view.findViewById<ImageView>(R.id.pl_icon).apply {
            model.iconRes?.let(::setImageResource)
            isVisible = state.iconVisible
        }
        view.findViewById<View>(R.id.pl_content).apply {
            // An icon pill is a square: the sides fill what the icon leaves of the height.
            val side = if (state.iconOnly) {
                (res.getDimensionPixelSize(R.dimen.button_height) - icon.layoutParams.width) / 2
            } else {
                res.getDimensionPixelSize(R.dimen.space_lg)
            }
            setPadding(side, paddingTop, side, paddingBottom)
        }
        view.findViewById<TextView>(R.id.pl_text).apply {
            text = state.text
            isVisible = state.textVisible
            val gap = if (state.iconVisible) res.getDimensionPixelSize(R.dimen.space_sm) else 0
            setPadding(gap, paddingTop, 0, paddingBottom)
        }
        view.findViewById<View>(R.id.pl_underline).visibility =
            if (state.underlineVisible) View.VISIBLE else View.GONE
    }

    @DrawableRes
    private fun backgroundOf(style: PillStyle): Int = when (style) {
        PillStyle.PRIMARY -> R.drawable.pill_bg_primary
        PillStyle.SECONDARY -> R.drawable.pill_bg_secondary
        PillStyle.ICON -> R.drawable.icon_button_bg
    }
}
