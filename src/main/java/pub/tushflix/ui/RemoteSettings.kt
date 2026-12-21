package pub.tushflix.ui

import android.content.Context
import android.content.Intent
import android.view.ViewGroup
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import pub.tushflix.R
import pub.tushflix.TushflixApp
import pub.tushflix.ui.components.ListRow

/** Settings section of the phone remote (spec 12 P3): on/off and the row that opens [PhonesActivity]. */
internal class RemoteSettings(private val activity: FragmentActivity, container: ViewGroup) {

    private val link = (activity.application as TushflixApp).remote
    private val rows = ListRow()
    private val toggle = rows.create(container).also(container::addView)
    private val phonesRow = rows.create(container).also(container::addView)

    init {
        toggle.setOnClickListener { if (link.enabled.value) link.disable() else link.enable() }
        phonesRow.setOnClickListener {
            if (link.phones.value.isNotEmpty()) activity.startActivity(Intent(activity, PhonesActivity::class.java))
        }
        activity.lifecycleScope.launch {
            activity.repeatOnLifecycle(Lifecycle.State.STARTED) {
                combine(link.enabled, link.phones, ::Pair).collect { (on, phones) -> show(on, phones.size) }
            }
        }
    }

    private fun show(on: Boolean, count: Int) {
        rows.bind(toggle, toggleModel(0, activity.getString(R.string.remote_toggle), on))
        val value = if (count > 0) count.toString() else activity.getString(R.string.remote_phones_none)
        rows.bind(phonesRow, listModel(1, activity.getString(R.string.remote_phones_row), value))
        // Without phones there is nothing to open; a focused row hands the focus to the switch first.
        if (count == 0 && phonesRow.isFocused) toggle.requestFocus()
        phonesRow.isFocusable = count > 0
        phonesRow.isFocusableInTouchMode = count > 0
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
