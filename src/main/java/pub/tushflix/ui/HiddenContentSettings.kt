package pub.tushflix.ui

import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import pub.tushflix.R
import pub.tushflix.TushflixApp
import pub.tushflix.data.HiddenContent
import pub.tushflix.data.HiddenSwitch
import pub.tushflix.ui.components.ChoiceDialog
import pub.tushflix.ui.components.ListRow
import pub.tushflix.ui.components.Trailing

/** The dialog of the hidden content switches (spec 08-local-first L7.5); BACK or OK returns to [returnTo]. */
internal fun openHiddenContentDialog(activity: FragmentActivity, returnTo: View) {
    val store = (activity.application as TushflixApp).hiddenContent
    val switches = HiddenSwitch.entries
    ChoiceDialog.multi(
        activity,
        activity.getString(R.string.hidden_content_title),
        switches.map { activity.getString(it.label) },
        BooleanArray(switches.size) { switches[it] in store.shown.value.on },
        android.R.string.ok,
        Trailing.TOGGLE,
    ) { index, on, _ -> store.set(switches[index], on) }.dialog.setOnDismissListener { returnTo.requestFocus() }
}

/** Settings section of the catalog: 1 row with the switches that are on. */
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
        val on = HiddenSwitch.entries.filter { it in content.on }.joinToString { activity.getString(it.label) }
        val value = on.ifEmpty { activity.getString(R.string.hidden_content_none) }
        rows.bind(row, listModel(ROW_KEY, activity.getString(R.string.hidden_content_title), value))
    }

    private companion object {
        const val ROW_KEY = 0
    }
}
