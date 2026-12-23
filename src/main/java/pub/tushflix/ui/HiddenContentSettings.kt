package pub.tushflix.ui

import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import pub.tushflix.R
import pub.tushflix.TushflixApp
import pub.tushflix.data.HiddenContent
import pub.tushflix.data.HiddenSwitch
import pub.tushflix.data.YEAR_CHOICES
import pub.tushflix.ui.components.ChoiceDialog
import pub.tushflix.ui.components.ChoiceRow
import pub.tushflix.ui.components.ListRow
import pub.tushflix.ui.components.StarRowModel
import pub.tushflix.ui.components.Trailing
import pub.tushflix.ui.components.stepStars

/** How long after the last step the rating of the star line is stored (L7.1b). */
internal const val STAR_STORE_DELAY_MS = 400L

/**
 * A number that changes by steps and is stored once: [delayMs] after the last [set], or at once by
 * [flush]. Nothing is stored when it is back at the [stored] one. [schedule] runs an action after a
 * delay and returns how to cancel it.
 */
internal class DelayedValue(
    private val delayMs: Long,
    private val schedule: (delayMs: Long, action: () -> Unit) -> (() -> Unit),
    private val stored: () -> Int,
    private val store: (Int) -> Unit,
) {
    private var pending: Int? = null
    private var cancel: () -> Unit = {}

    /** The value to show: the last [set] one, else the stored one. */
    val value: Int get() = pending ?: stored()

    fun set(next: Int) {
        if (next == value) return
        cancel()
        pending = next
        cancel = schedule(delayMs, ::flush)
    }

    fun flush() {
        cancel()
        cancel = {}
        val next = pending ?: return
        pending = null
        if (next != stored()) store(next)
    }
}

/** The dialog of the hidden content (spec 08-local-first L7.5); BACK or OK returns to [returnTo]. */
internal fun openHiddenContentDialog(activity: FragmentActivity, returnTo: View) {
    val store = (activity.application as TushflixApp).hiddenContent
    val switches = HiddenSwitch.entries
    val rating = DelayedValue(
        STAR_STORE_DELAY_MS,
        schedule = { delayMs, action ->
            val job = activity.lifecycleScope.launch {
                delay(delayMs)
                action()
            }
            job::cancel
        },
        stored = { store.shown.value.belowRating },
        store = store::setBelowRating,
    )
    fun ratingRow() = StarRowModel(
        activity.getString(R.string.hidden_rating_title),
        rating.value.let {
            if (it == 0) activity.getString(R.string.hidden_rating_off) else activity.getString(R.string.hidden_rating_stars, it)
        },
        rating.value,
    )
    fun yearLabel(year: Int) = if (year == 0) activity.getString(R.string.hidden_year_off) else year.toString()
    fun yearRow() = ChoiceRow(activity.getString(R.string.hidden_year_title), yearLabel(store.shown.value.beforeYear))
    // The scope of a destroyed activity drops the delayed store, so a stop stores it first.
    val onStop = object : DefaultLifecycleObserver {
        override fun onStop(owner: LifecycleOwner) = rating.flush()
    }
    activity.lifecycle.addObserver(onStop)
    ChoiceDialog.multi(
        activity,
        activity.getString(R.string.hidden_content_title),
        switches.map { activity.getString(it.label) },
        BooleanArray(switches.size) { switches[it] in store.shown.value.on },
        android.R.string.ok,
        Trailing.TOGGLE,
        listOf(yearRow()),
        onChoice = { index, dialog ->
            ChoiceDialog.single(
                activity,
                activity.getString(R.string.hidden_year_title),
                YEAR_CHOICES.map(::yearLabel),
                YEAR_CHOICES.indexOf(store.shown.value.beforeYear),
            ) { picked ->
                store.setBeforeYear(YEAR_CHOICES[picked])
                dialog.setChoiceValue(index, yearRow().value)
            }
        },
        stars = ratingRow(),
        onStarStep = { step, dialog ->
            rating.set(stepStars(rating.value, step))
            dialog.setStars(ratingRow())
        },
        onStarBlur = rating::flush,
    ) { index, on, _ -> store.set(switches[index], on) }.dialog.setOnDismissListener {
        rating.flush()
        activity.lifecycle.removeObserver(onStop)
        returnTo.requestFocus()
    }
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
