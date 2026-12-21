package pub.tushflix.ui

import android.content.Context
import android.view.ViewGroup
import androidx.appcompat.app.AlertDialog
import androidx.core.view.isVisible
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import pub.tushflix.R
import pub.tushflix.TushflixApp
import pub.tushflix.ui.components.ListRow
import pub.tushflix.ui.components.ListRowModel

/** Settings section of the phone remote (spec 12 P3): on/off, remembered phones, forget them all. */
internal class RemoteSettings(private val activity: FragmentActivity, container: ViewGroup) {

    private val link = (activity.application as TushflixApp).remote
    private val rows = ListRow()
    private val toggle = rows.create(container).also(container::addView)
    private val phones = rows.create(container).also(container::addView)
    private val forget = rows.create(container).also(container::addView)

    init {
        toggle.setOnClickListener { if (link.enabled.value) link.disable() else link.enable() }
        rows.bind(forget, ListRowModel(key = "forget", title = activity.getString(R.string.remote_forget)))
        forget.setOnClickListener { confirmForget() }
        forget.isVisible = false
        activity.lifecycleScope.launch {
            activity.repeatOnLifecycle(Lifecycle.State.STARTED) {
                combine(link.enabled, link.storedPhones, ::Pair).collect { (on, count) -> show(on, count) }
            }
        }
    }

    private fun show(on: Boolean, count: Int) {
        rows.bind(toggle, toggleModel(0, activity.getString(R.string.remote_toggle), on))
        rows.bind(
            phones,
            ListRowModel(key = "phones", title = activity.getString(R.string.remote_phones), value = count.toString()),
        )
        // A focused row that goes away hands the focus to the switch.
        if (count == 0 && forget.isFocused) toggle.requestFocus()
        forget.isVisible = count > 0
    }

    private fun confirmForget() {
        confirmDisconnect(activity, R.string.remote_forget_confirm, onConfirm = link::forgetPhones)
    }
}

/** The question of the phone remote before something is disconnected: "disconnect" or "cancel". */
internal fun confirmDisconnect(context: Context, message: Int, title: Int? = null, onConfirm: () -> Unit): AlertDialog =
    AlertDialog.Builder(context)
        .apply { if (title != null) setTitle(title) }
        .setMessage(message)
        .setPositiveButton(R.string.remote_disconnect) { _, _ -> onConfirm() }
        .setNegativeButton(R.string.settings_cancel, null)
        .show()
