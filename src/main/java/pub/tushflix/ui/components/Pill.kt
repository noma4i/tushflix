package pub.tushflix.ui.components

import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.ColorInt
import androidx.annotation.DrawableRes
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import pub.tushflix.R

/** PRIMARY = accent, SECONDARY = card, ICON = square button with an icon only. */
enum class PillStyle { PRIMARY, SECONDARY, ICON }

/** Color role of a part of a pill. */
enum class PillColor { TEXT, MUTED, ACCENT }

/**
 * What a pill shows. [value] joins the label as "label · value"; [selected] draws the accent underline,
 * on a split pill the accent icon and line instead. [muted] greys a split pill: its function is off.
 */
data class PillModel(
    val key: Any,
    @DrawableRes val iconRes: Int? = null,
    val label: String,
    val value: String? = null,
    val style: PillStyle = PillStyle.SECONDARY,
    val selected: Boolean = false,
    val muted: Boolean = false,
)

/** Texts, visibilities and color roles of a pill, free of Android types. */
data class PillViewState(
    val text: String,
    val textVisible: Boolean,
    val iconVisible: Boolean,
    val iconOnly: Boolean,
    val underlineVisible: Boolean,
    val style: PillStyle,
    /** An icon and a text: the icon has a part of its own, closed by the line. */
    val split: Boolean = false,
    val iconColor: PillColor = PillColor.TEXT,
    val textColor: PillColor = PillColor.TEXT,
    val lineColor: PillColor = PillColor.MUTED,
    val lineDimmed: Boolean = true,
)

/**
 * Rules: an ICON pill shows no text (the label is its description); an icon-less ICON pill stays empty.
 * A pill with an icon and a text is split (spec 11 C4): it has the line and the state colors, no underline.
 */
fun PillModel.toViewState(): PillViewState {
    val iconOnly = style == PillStyle.ICON
    val split = iconRes != null && !iconOnly
    val on = split && selected
    val off = split && muted && !selected
    val joined = if (value.isNullOrBlank()) label else "$label \u00b7 $value"
    return PillViewState(
        text = if (iconOnly) "" else joined,
        textVisible = !iconOnly,
        iconVisible = iconRes != null,
        iconOnly = iconOnly,
        underlineVisible = selected && !iconOnly && !split,
        style = style,
        split = split,
        iconColor = when {
            on -> PillColor.ACCENT
            off -> PillColor.MUTED
            else -> PillColor.TEXT
        },
        textColor = if (off) PillColor.MUTED else PillColor.TEXT,
        lineColor = when {
            on -> PillColor.ACCENT
            style == PillStyle.PRIMARY -> PillColor.TEXT
            else -> PillColor.MUTED
        },
        lineDimmed = !on,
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
            // A split icon stands in the middle of its part.
            val inset = if (state.split) (res.getDimensionPixelSize(R.dimen.pill_split_icon_part) - layoutParams.width) / 2 else 0
            updateLayoutParams<ViewGroup.MarginLayoutParams> {
                marginStart = inset
                marginEnd = inset
            }
            // Only a split pill tints its icon; the others keep the colors of the drawable.
            if (state.split) setColorFilter(colorOf(view, state.iconColor)) else clearColorFilter()
        }
        view.findViewById<View>(R.id.pl_line).apply {
            isVisible = state.split
            setBackgroundColor(colorOf(view, state.lineColor))
            alpha = if (state.lineDimmed) ResourcesCompat.getFloat(res, R.dimen.split_line_alpha) else 1f
        }
        view.findViewById<View>(R.id.pl_content).apply {
            // A split pill fills the root, so the line keeps its place for every label.
            updateLayoutParams {
                width = if (state.split) ViewGroup.LayoutParams.MATCH_PARENT else ViewGroup.LayoutParams.WRAP_CONTENT
            }
            // An icon pill is a square: the sides fill what the icon leaves of the height.
            val side = when {
                state.split -> 0
                state.iconOnly -> (res.getDimensionPixelSize(R.dimen.button_height) - icon.layoutParams.width) / 2
                else -> res.getDimensionPixelSize(R.dimen.space_lg)
            }
            setPadding(side, paddingTop, side, paddingBottom)
        }
        view.findViewById<TextView>(R.id.pl_text).apply {
            text = state.text
            isVisible = state.textVisible
            setTextColor(colorOf(view, state.textColor))
            // The split text is centered in what the icon part and the line leave.
            updateLayoutParams<LinearLayout.LayoutParams> {
                width = if (state.split) 0 else ViewGroup.LayoutParams.WRAP_CONTENT
                weight = if (state.split) 1f else 0f
            }
            gravity = if (state.split) Gravity.CENTER_HORIZONTAL else Gravity.START
            val side = if (state.split) res.getDimensionPixelSize(R.dimen.space_md) else 0
            setPadding(side, paddingTop, side, paddingBottom)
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

    @ColorInt
    private fun colorOf(view: View, color: PillColor): Int = ContextCompat.getColor(
        view.context,
        when (color) {
            PillColor.TEXT -> R.color.tushflix_text
            PillColor.MUTED -> R.color.tushflix_text_muted
            PillColor.ACCENT -> R.color.tushflix_accent
        },
    )
}
