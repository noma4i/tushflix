package pub.tushflix.ui

import android.content.Context
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.app.AlertDialog
import androidx.core.view.doOnLayout
import androidx.core.view.isVisible
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import java.util.TimeZone
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import pub.tushflix.R
import pub.tushflix.TushflixApp
import pub.tushflix.remote.RemotePhoneInfo
import pub.tushflix.ui.components.ListRow
import pub.tushflix.ui.components.ListRowModel

/** Settings section of the phone remote (spec 12 P3): on/off, one row per remembered phone, forget them all. */
internal class RemoteSettings(private val activity: FragmentActivity, private val container: ViewGroup) {

    private val link = (activity.application as TushflixApp).remote
    private val rows = ListRow()
    private val toggle = rows.create(container).also(container::addView)
    private val empty = rows.create(container).also(container::addView)
    private val forget = rows.create(container).also(container::addView)

    /** The phone rows by position, between [toggle] and [empty]; [shown] are the phones they hold. */
    private val phoneViews = ArrayList<View>()
    private var shown = emptyList<String>()

    init {
        toggle.setOnClickListener { if (link.enabled.value) link.disable() else link.enable() }
        rows.bind(empty, ListRowModel(key = "empty", title = activity.getString(R.string.remote_phones_empty)))
        empty.isFocusable = false
        empty.isFocusableInTouchMode = false
        empty.isVisible = false
        rows.bind(forget, ListRowModel(key = "forget", title = activity.getString(R.string.remote_forget)))
        forget.setOnClickListener { confirmForget() }
        forget.isVisible = false
        activity.lifecycleScope.launch {
            activity.repeatOnLifecycle(Lifecycle.State.STARTED) {
                combine(link.enabled, link.phones, ::Pair).collect { (on, phones) -> show(on, phones) }
            }
        }
    }

    private fun show(on: Boolean, phones: List<RemotePhoneInfo>) {
        rows.bind(toggle, toggleModel(0, activity.getString(R.string.remote_toggle), on))
        val list = remotePhoneRows(phones, activity.getString(R.string.remote_phone_unnamed))
        val ids = list.map { it.phone.id }
        val focused = shown.getOrNull(phoneViews.indexOfFirst { it.isFocused })
        while (phoneViews.size < list.size) {
            val view = rows.create(container)
            container.addView(view, container.indexOfChild(empty))
            phoneViews.add(view)
        }
        bindPhones(list)
        empty.isVisible = list.isEmpty()
        // A focused row that goes away hands the focus on: the next phone, "forget all", the switch.
        if (list.isEmpty() && forget.isFocused) toggle.requestFocus()
        forget.isVisible = list.isNotEmpty()
        if (focused != null) {
            val target = remoteFocus(focused, shown, ids)
            val view = when {
                target != null -> phoneViews[ids.indexOf(target)]
                list.isEmpty() -> toggle
                else -> forget
            }
            // A row added just now takes the focus only after its layout.
            if (!view.requestFocus()) view.doOnLayout { it.requestFocus() }
        }
        while (phoneViews.size > list.size) container.removeView(phoneViews.removeAt(phoneViews.lastIndex))
        shown = ids
    }

    private fun bindPhones(list: List<RemotePhoneRow>) {
        val words = RemoteTimeWords(
            today = activity.getString(R.string.remote_phone_today),
            yesterday = activity.getString(R.string.remote_phone_yesterday),
            months = activity.resources.getStringArray(R.array.remote_months).toList(),
        )
        val now = System.currentTimeMillis()
        list.forEachIndexed { index, row ->
            val value = if (row.phone.connected) {
                activity.getString(R.string.remote_phone_connected)
            } else {
                remoteTimeText(row.phone.lastUsed, now, TimeZone.getDefault(), words)
            }
            rows.bind(phoneViews[index], ListRowModel(key = row.phone.id, title = row.title, value = value))
            phoneViews[index].setOnClickListener { confirmPhone(row) }
        }
    }

    private fun confirmPhone(row: RemotePhoneRow) {
        val dialog = confirmDisconnect(
            activity,
            R.string.remote_phone_confirm,
            title = activity.getString(R.string.remote_phone_confirm_title, row.title),
            onConfirm = { link.forgetPhone(row.phone.id) },
        )
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).requestFocus()
    }

    private fun confirmForget() {
        confirmDisconnect(activity, R.string.remote_forget_confirm, onConfirm = link::forgetPhones)
    }
}

/** The question of the phone remote before something is disconnected: "disconnect" or "cancel". */
internal fun confirmDisconnect(
    context: Context,
    message: Int,
    title: String? = null,
    onConfirm: () -> Unit,
): AlertDialog =
    AlertDialog.Builder(context)
        .apply { if (title != null) setTitle(title) }
        .setMessage(message)
        .setPositiveButton(R.string.remote_disconnect) { _, _ -> onConfirm() }
        .setNegativeButton(R.string.settings_cancel, null)
        .show()
