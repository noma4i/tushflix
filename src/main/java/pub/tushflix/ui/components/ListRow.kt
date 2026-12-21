package pub.tushflix.ui.components

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.core.view.ViewCompat
import androidx.core.view.isVisible
import pub.tushflix.R

/** The element at the right edge of a row. */
enum class Trailing { NONE, CHECK, CHEVRON, TOGGLE }

/** What a list row shows. [toggleOn] only matters for [Trailing.TOGGLE]; [selected] draws the accent bar. */
data class ListRowModel(
    val key: Any,
    @DrawableRes val iconRes: Int? = null,
    val title: String,
    val subtitle: String? = null,
    val value: String? = null,
    val trailing: Trailing = Trailing.NONE,
    val toggleOn: Boolean = false,
    val selected: Boolean = false,
)

/** Texts and visibilities of a list row, free of Android types. */
data class ListRowViewState(
    val title: String,
    val subtitle: String,
    val subtitleVisible: Boolean,
    val value: String,
    val valueVisible: Boolean,
    val iconVisible: Boolean,
    val trailing: Trailing,
    val toggleOn: Boolean,
    val selectedBar: Boolean,
)

/** Rules: blank subtitle or value hides its text; the toggle state only exists on a TOGGLE row. */
fun ListRowModel.toViewState(): ListRowViewState = ListRowViewState(
    title = title,
    subtitle = subtitle.orEmpty(),
    subtitleVisible = !subtitle.isNullOrBlank(),
    value = value.orEmpty(),
    valueVisible = !value.isNullOrBlank(),
    iconVisible = iconRes != null,
    trailing = trailing,
    toggleOn = trailing == Trailing.TOGGLE && toggleOn,
    selectedBar = selected,
)

/** Full-width row on `card_bg`: focus = lighter background and white stroke, no scale. */
class ListRow : Component<ListRowModel> {

    override fun create(parent: ViewGroup): View =
        LayoutInflater.from(parent.context).inflate(R.layout.component_list_row, parent, false)

    override fun bind(view: View, model: ListRowModel) {
        val state = model.toViewState()
        view.isSelected = state.selectedBar
        view.findViewById<ImageView>(R.id.lr_icon).apply {
            model.iconRes?.let(::setImageResource)
            isVisible = state.iconVisible
        }
        view.findViewById<TextView>(R.id.lr_title).text = state.title
        view.findViewById<TextView>(R.id.lr_subtitle).apply {
            text = state.subtitle
            isVisible = state.subtitleVisible
        }
        view.findViewById<TextView>(R.id.lr_value).apply {
            text = state.value
            isVisible = state.valueVisible
        }
        view.findViewById<ImageView>(R.id.lr_trailing).apply {
            val icon = trailingIcon(state.trailing)
            icon?.let(::setImageResource)
            isVisible = icon != null
        }
        val toggle = state.trailing == Trailing.TOGGLE
        view.findViewById<SwitchView>(R.id.lr_switch).apply {
            if (toggle) show(model.key, state.toggleOn) else clear()
            isVisible = toggle
        }
        val description = if (state.toggleOn) R.string.switch_on else R.string.switch_off
        ViewCompat.setStateDescription(view, if (toggle) view.context.getString(description) else null)
    }

    @DrawableRes
    private fun trailingIcon(trailing: Trailing): Int? = when (trailing) {
        Trailing.NONE, Trailing.TOGGLE -> null
        Trailing.CHECK -> R.drawable.ic_check
        Trailing.CHEVRON -> R.drawable.ic_chevron_right
    }
}
