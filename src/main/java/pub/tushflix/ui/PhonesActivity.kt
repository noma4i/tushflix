package pub.tushflix.ui

import android.graphics.Rect
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.view.doOnNextLayout
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.util.TimeZone
import kotlinx.coroutines.launch
import pub.tushflix.R
import pub.tushflix.TushflixApp
import pub.tushflix.remote.RemotePhoneInfo
import pub.tushflix.ui.components.ComponentHolder
import pub.tushflix.ui.components.ListRow
import pub.tushflix.ui.components.ListRowModel

/**
 * The screen "Phones" (spec 12 P3): "forget all", the connected phones, then the others. The list
 * follows connects and leaves; the focused phone keeps the focus.
 */
class PhonesActivity : TushflixActivity() {

    private val link get() = (application as TushflixApp).remote
    private lateinit var list: RecyclerView
    private lateinit var emptyView: View
    private val adapter = PhonesAdapter(::onClick)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_phones)
        list = findViewById(R.id.phones_list)
        emptyView = findViewById(R.id.phones_empty)
        list.layoutManager = LinearLayoutManager(this)
        list.itemAnimator = null
        list.adapter = adapter
        list.addItemDecoration(GapAbove(resources.getDimensionPixelSize(R.dimen.space_xs)))
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) { link.phones.collect(::show) }
        }
    }

    private fun show(phones: List<RemotePhoneInfo>) {
        val words = RemoteTimeWords(
            today = getString(R.string.remote_phone_today),
            yesterday = getString(R.string.remote_phone_yesterday),
            months = resources.getStringArray(R.array.remote_months).toList(),
        )
        val now = System.currentTimeMillis()
        val items = phoneItems(remotePhoneRows(phones, getString(R.string.remote_phone_unnamed))) { phone ->
            if (phone.connected) {
                getString(R.string.remote_phone_connected)
            } else {
                remoteTimeText(phone.lastUsed, now, TimeZone.getDefault(), words)
            }
        }
        val before = adapter.items.phoneIds()
        val focused = list.focusedPosition()?.let(adapter.items::getOrNull)
        val changed = adapter.submit(items)
        emptyView.isVisible = items.isEmpty()
        // Only a changed list lays out again; the focus moves after that layout.
        if (!changed) return
        val after = items.phoneIds()
        val target = when {
            focused is PhoneListItem.Phone -> remoteFocus(focused.row.phone.id, before, after)
            focused == null && before.isEmpty() -> after.firstOrNull()
            else -> null
        } ?: return
        focusRow(items.indexOfFirst { it is PhoneListItem.Phone && it.row.phone.id == target })
    }

    /** A row outside the screen is scrolled to first: only a laid out row takes the focus. */
    private fun focusRow(position: Int) {
        fun focus(): Boolean = list.findViewHolderForAdapterPosition(position)?.itemView?.requestFocus() == true
        list.doOnNextLayout {
            if (focus()) return@doOnNextLayout
            list.post {
                list.scrollToPosition(position)
                list.doOnNextLayout { focus() }
            }
        }
    }

    private fun onClick(item: PhoneListItem) {
        when (item) {
            PhoneListItem.ForgetAll ->
                confirmDisconnect(this, R.string.remote_forget_confirm, onConfirm = link::forgetPhones)
            is PhoneListItem.Phone -> confirmPhone(item.row)
            is PhoneListItem.Group -> Unit
        }
    }

    private fun confirmPhone(row: RemotePhoneRow) {
        val dialog = confirmDisconnect(
            this,
            R.string.remote_phone_confirm,
            title = getString(R.string.remote_phone_confirm_title, row.title),
            onConfirm = { link.forgetPhone(row.phone.id) },
        )
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).requestFocus()
    }
}

/**
 * A gap between items only. A space below the last item stays outside the focus scroll and keeps
 * the bottom fade over that item.
 */
private class GapAbove(private val gap: Int) : RecyclerView.ItemDecoration() {
    override fun getItemOffsets(outRect: Rect, view: View, parent: RecyclerView, state: RecyclerView.State) {
        if (parent.getChildAdapterPosition(view) > 0) outRect.top = gap
    }
}

/** Rows and group headers of [PhonesActivity]; headers take no focus. */
private class PhonesAdapter(private val onClick: (PhoneListItem) -> Unit) : RecyclerView.Adapter<ComponentHolder>() {

    var items: List<PhoneListItem> = emptyList()
        private set
    private val rows = ListRow()
    private val ids = HashMap<String, Long>()

    init {
        setHasStableIds(true)
    }

    /** True when the list changed. */
    fun submit(next: List<PhoneListItem>): Boolean {
        val old = items
        if (old == next) return false
        val diff = DiffUtil.calculateDiff(object : DiffUtil.Callback() {
            override fun getOldListSize() = old.size
            override fun getNewListSize() = next.size
            override fun areItemsTheSame(oldPosition: Int, newPosition: Int) = old[oldPosition].key == next[newPosition].key
            override fun areContentsTheSame(oldPosition: Int, newPosition: Int) = old[oldPosition] == next[newPosition]
        })
        items = next
        diff.dispatchUpdatesTo(this)
        return true
    }

    override fun getItemCount(): Int = items.size

    override fun getItemId(position: Int): Long = ids.getOrPut(items[position].key) { ids.size.toLong() }

    override fun getItemViewType(position: Int): Int =
        if (items[position] is PhoneListItem.Group) VIEW_GROUP else VIEW_ROW

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ComponentHolder {
        if (viewType == VIEW_GROUP) {
            val header = LayoutInflater.from(parent.context).inflate(R.layout.component_phones_header, parent, false)
            return ComponentHolder(header)
        }
        val view = rows.create(parent)
        val resources = parent.resources
        // Shorter than a settings row: 7 and more rows stay on the screen.
        view.minimumHeight = resources.getDimensionPixelSize(R.dimen.phone_row_height)
        // GapAbove owns the gaps: the own margin of a ListRow would stay below the last row.
        view.updateLayoutParams<ViewGroup.MarginLayoutParams> { bottomMargin = 0 }
        val holder = ComponentHolder(view)
        view.setOnClickListener {
            holder.bindingAdapterPosition.takeIf { it != RecyclerView.NO_POSITION }?.let { onClick(items[it]) }
        }
        return holder
    }

    override fun onBindViewHolder(holder: ComponentHolder, position: Int) {
        val context = holder.itemView.context
        when (val item = items[position]) {
            PhoneListItem.ForgetAll ->
                rows.bind(holder.itemView, ListRowModel(key = item.key, title = context.getString(R.string.remote_forget)))
            is PhoneListItem.Group -> (holder.itemView as TextView).setText(
                if (item.connected) R.string.phones_group_connected else R.string.phones_group_other,
            )
            is PhoneListItem.Phone -> rows.bind(
                holder.itemView,
                ListRowModel(key = item.key, iconRes = R.drawable.ic_phone, title = item.row.title, value = item.value),
            )
        }
    }

    private companion object {
        const val VIEW_ROW = 0
        const val VIEW_GROUP = 1
    }
}
