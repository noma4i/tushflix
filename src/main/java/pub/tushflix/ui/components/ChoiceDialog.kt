package pub.tushflix.ui.components

import android.content.Context
import android.view.ViewGroup
import androidx.appcompat.app.AlertDialog
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView

/**
 * Rows of a choice dialog: one [ListRowModel] per label, CHECK on the checked ones. Keys are the
 * positions, so a toggled row keeps its place and focus.
 */
fun choiceModels(labels: List<String>, checked: List<Boolean>): List<ListRowModel> =
    labels.mapIndexed { index, label ->
        ListRowModel(
            key = index,
            title = label,
            trailing = if (checked.getOrElse(index) { false }) Trailing.CHECK else Trailing.NONE,
        )
    }

/**
 * Dialog that lists [ListRow] rows. [single] closes on a pick, [multi] stays open and flips the
 * CHECK of the clicked row; [setChecked] changes a row from outside (for example after a failed call).
 */
class ChoiceDialog private constructor(
    private val labels: List<String>,
    private val checked: MutableList<Boolean>,
    private val adapter: ComponentAdapter<ListRowModel>,
) {

    lateinit var dialog: AlertDialog
        private set

    fun setChecked(index: Int, value: Boolean) {
        if (index !in checked.indices) return
        checked[index] = value
        adapter.submit(choiceModels(labels, checked))
    }

    private fun show(context: Context, title: CharSequence?, focusIndex: Int, build: AlertDialog.Builder.() -> Unit): ChoiceDialog {
        val list = RecyclerView(context).apply {
            layoutManager = LinearLayoutManager(context)
            itemAnimator = null
            applyEdgeFade(FadeAxis.Vertical)
            adapter = this@ChoiceDialog.adapter
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        adapter.submit(choiceModels(labels, checked))
        dialog = AlertDialog.Builder(context)
            .setTitle(title)
            .setView(list)
            .apply(build)
            .show()
        val start = focusIndex.coerceIn(0, (labels.size - 1).coerceAtLeast(0))
        list.scrollToPosition(start)
        list.post { list.findViewHolderForAdapterPosition(start)?.itemView?.requestFocus() }
        return this
    }

    companion object {
        /** One pick closes the dialog and calls [onPick] with the row index. [checked] < 0 shows no CHECK (a plain menu). */
        fun single(context: Context, title: CharSequence?, labels: List<String>, checked: Int, onPick: (Int) -> Unit): ChoiceDialog {
            lateinit var holder: ChoiceDialog
            val state = MutableList(labels.size) { it == checked }
            val adapter = ComponentAdapter(ListRow(), { it.key }, onClick = { model ->
                holder.dialog.dismiss()
                onPick(model.key as Int)
            })
            holder = ChoiceDialog(labels, state, adapter)
            return holder.show(context, title, checked) {}
        }

        /** A click flips the row and calls [onToggle] with its index and new state; the dialog stays open until [Done]. */
        fun multi(
            context: Context,
            title: CharSequence?,
            labels: List<String>,
            checked: BooleanArray,
            doneRes: Int,
            onToggle: (index: Int, checked: Boolean, dialog: ChoiceDialog) -> Unit,
        ): ChoiceDialog {
            lateinit var holder: ChoiceDialog
            val state = checked.toMutableList()
            val adapter = ComponentAdapter(ListRow(), { it.key }, onClick = { model ->
                val index = model.key as Int
                val now = !state[index]
                holder.setChecked(index, now)
                onToggle(index, now, holder)
            })
            holder = ChoiceDialog(labels, state, adapter)
            return holder.show(context, title, 0) { setPositiveButton(doneRes, null) }
        }
    }
}
