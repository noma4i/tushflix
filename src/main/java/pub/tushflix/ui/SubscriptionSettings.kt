package pub.tushflix.ui

import android.content.Context
import android.view.ViewGroup
import pub.tushflix.R
import pub.tushflix.ui.components.ChoiceDialog
import pub.tushflix.ui.components.ListRow

/** Days before the end from which Home reminds about the subscription (R4.9a). */
internal val REMIND_DAYS = listOf(7, 14, 30)
internal const val REMIND_DAYS_DEFAULT = 14

/** Local subscription reminder settings of this TV. */
internal class SubscriptionPrefs(context: Context) {

    private val prefs = context.getSharedPreferences("tushflix_subscription", Context.MODE_PRIVATE)

    var remindDays: Int
        get() = prefs.getInt(KEY_REMIND_DAYS, REMIND_DAYS_DEFAULT)
        set(value) = prefs.edit().putInt(KEY_REMIND_DAYS, value).apply()

    private companion object {
        const val KEY_REMIND_DAYS = "remind_days"
    }
}

/** Account section row: the reminder limit. */
internal class SubscriptionSettings(private val context: Context, container: ViewGroup) {

    private val prefs = SubscriptionPrefs(context)
    private val rows = ListRow()
    private val row = rows.create(container).also(container::addView)

    init {
        bind()
        row.setOnClickListener { pick() }
    }

    private fun label(days: Int) = context.getString(R.string.settings_remind_days, days)

    private fun bind() {
        rows.bind(row, listModel(0, context.getString(R.string.settings_remind), label(prefs.remindDays)))
    }

    private fun pick() {
        val title = context.getString(R.string.settings_remind)
        ChoiceDialog.single(context, title, REMIND_DAYS.map(::label), REMIND_DAYS.indexOf(prefs.remindDays)) { which ->
            prefs.remindDays = REMIND_DAYS[which]
            bind()
        }
    }
}
