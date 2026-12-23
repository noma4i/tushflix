package pub.tushflix.ui

import android.view.View
import android.view.ViewGroup
import androidx.annotation.StringRes
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import pub.tushflix.R
import pub.tushflix.TushflixApp
import pub.tushflix.data.HiddenContent
import pub.tushflix.data.HiddenContentStore
import pub.tushflix.data.HiddenSwitch
import pub.tushflix.data.RATING_CHOICES
import pub.tushflix.data.YEAR_CHOICES
import pub.tushflix.ui.components.ChoiceDialog
import pub.tushflix.ui.components.ChoiceRow
import pub.tushflix.ui.components.ListRow
import pub.tushflix.ui.components.Trailing

/** A choice of the hidden content that is a number, 0 = off (spec 08-local-first L7.1a). */
private class NumberChoice(
    @StringRes val title: Int,
    val values: List<Int>,
    val present: (HiddenContent) -> Int,
    val label: FragmentActivity.(Int) -> String,
    val pick: HiddenContentStore.(Int) -> Unit,
)

private val NUMBER_CHOICES = listOf(
    NumberChoice(
        R.string.hidden_rating_title,
        RATING_CHOICES,
        { it.belowRating },
        { if (it == 0) getString(R.string.hidden_rating_off) else getString(R.string.hidden_rating_stars, it) },
        HiddenContentStore::setBelowRating,
    ),
    NumberChoice(
        R.string.hidden_year_title,
        YEAR_CHOICES,
        { it.beforeYear },
        { if (it == 0) getString(R.string.hidden_year_off) else it.toString() },
        HiddenContentStore::setBeforeYear,
    ),
)

/** The dialog of the hidden content (spec 08-local-first L7.5); BACK or OK returns to [returnTo]. */
internal fun openHiddenContentDialog(activity: FragmentActivity, returnTo: View) {
    val store = (activity.application as TushflixApp).hiddenContent
    val switches = HiddenSwitch.entries
    fun value(choice: NumberChoice) = choice.label(activity, choice.present(store.shown.value))
    ChoiceDialog.multi(
        activity,
        activity.getString(R.string.hidden_content_title),
        switches.map { activity.getString(it.label) },
        BooleanArray(switches.size) { switches[it] in store.shown.value.on },
        android.R.string.ok,
        Trailing.TOGGLE,
        NUMBER_CHOICES.map { ChoiceRow(activity.getString(it.title), value(it)) },
        onChoice = { index, dialog ->
            val choice = NUMBER_CHOICES[index]
            ChoiceDialog.single(
                activity,
                activity.getString(choice.title),
                choice.values.map { choice.label(activity, it) },
                choice.values.indexOf(choice.present(store.shown.value)),
            ) { picked ->
                choice.pick(store, choice.values[picked])
                dialog.setChoiceValue(index, value(choice))
            }
        },
    ) { index, on, _ -> store.set(switches[index], on) }.dialog.setOnDismissListener { returnTo.requestFocus() }
}

/** The value of the settings row: the active parts in 1 line, [none] without any (L7.5). */
internal fun hiddenValueText(
    content: HiddenContent,
    rating: (Int) -> String,
    year: (Int) -> String,
    label: (HiddenSwitch) -> String,
    none: String,
): String {
    val parts = listOfNotNull(
        content.belowRating.takeIf { it > 0 }?.let(rating),
        content.beforeYear.takeIf { it > 0 }?.let(year),
    ) + HiddenSwitch.entries.filter { it in content.on }.map(label)
    return parts.joinToString().ifEmpty { none }
}

/** Settings section of the catalog: 1 row with what is hidden. */
internal class HiddenContentSettings(private val activity: FragmentActivity, container: ViewGroup) {

    private val rows = ListRow()
    private val row = rows.create(container)

    init {
        container.addView(row)
        row.setOnClickListener { openHiddenContentDialog(activity, row) }
        val store = (activity.application as TushflixApp).hiddenContent
        activity.lifecycleScope.launch { store.shown.collect(::bind) }
    }

    private fun bind(content: HiddenContent) {
        val value = hiddenValueText(
            content,
            rating = { activity.getString(R.string.hidden_rating_part, it) },
            year = { activity.getString(R.string.hidden_year_part, it) },
            label = { activity.getString(it.label) },
            none = activity.getString(R.string.hidden_content_none),
        )
        rows.bind(row, listModel(ROW_KEY, activity.getString(R.string.hidden_content_title), value))
    }

    private companion object {
        const val ROW_KEY = 0
    }
}
