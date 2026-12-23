package pub.tushflix.ui.components

import android.content.Context
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.app.AlertDialog
import androidx.recyclerview.widget.ConcatAdapter
import androidx.recyclerview.widget.RecyclerView
import pub.tushflix.R
import pub.tushflix.ui.listModel

/**
 * Rows of a choice dialog: one [ListRowModel] per label. [mark] = CHECK shows it on the checked rows;
 * [mark] = TOGGLE puts a switch on every row, on for the checked ones. Keys are the positions, so a
 * toggled row keeps its place and focus.
 */
fun choiceModels(labels: List<String>, checked: List<Boolean>, mark: Trailing = Trailing.CHECK): List<ListRowModel> =
    labels.mapIndexed { index, label ->
        val on = checked.getOrElse(index) { false }
        val toggle = mark == Trailing.TOGGLE
        ListRowModel(
            key = index,
            title = label,
            trailing = if (toggle || on) mark else Trailing.NONE,
            toggleOn = toggle && on,
        )
    }

/** A row above the toggles of [ChoiceDialog.multi] that opens its own choice: [title], present [value], chevron. */
data class ChoiceRow(val title: String, val value: String)

/** The key of a choice row is below 0, so it never meets the key of a toggle row, which is its position. */
private fun choiceKey(index: Int): Int = -1 - index

private fun choiceIndex(key: Int): Int = -1 - key

/** The star row is alone in its adapter. */
private const val STAR_KEY = 0

/** Rows of [ChoiceDialog]: the [choices] first, then the [choiceModels]. */
fun dialogModels(
    choices: List<ChoiceRow>,
    labels: List<String>,
    checked: List<Boolean>,
    mark: Trailing = Trailing.CHECK,
): List<ListRowModel> =
    choices.mapIndexed { index, row -> listModel(choiceKey(index), row.title, row.value) } +
        choiceModels(labels, checked, mark)

/**
 * Dialog that lists [ListRow] rows. [single] closes on a pick, [multi] stays open and flips the
 * CHECK of the clicked row; [setChecked] changes a row from outside (for example after a failed call),
 * [setChoiceValue] does the same for the value of a choice row, [setStars] for the star row.
 */
class ChoiceDialog private constructor(
    private val labels: List<String>,
    private val checked: MutableList<Boolean>,
    private val adapter: ComponentAdapter<ListRowModel>,
    private val mark: Trailing = Trailing.CHECK,
    private val choices: MutableList<ChoiceRow> = mutableListOf(),
    private val stars: ComponentAdapter<StarRowModel>? = null,
) {

    lateinit var dialog: AlertDialog
        private set

    fun setStars(model: StarRowModel) {
        stars?.submit(listOf(model))
    }

    fun setChecked(index: Int, value: Boolean) {
        if (index !in checked.indices) return
        checked[index] = value
        submit()
    }

    fun setChoiceValue(index: Int, value: String) {
        if (index !in choices.indices) return
        choices[index] = choices[index].copy(value = value)
        submit()
    }

    private fun submit() = adapter.submit(dialogModels(choices, labels, checked, mark))

    private fun show(context: Context, title: CharSequence?, focusIndex: Int, build: AlertDialog.Builder.() -> Unit): ChoiceDialog {
        val list = RecyclerView(context).apply {
            // The Done button of a multi dialog sits under the list.
            // The dialog panel (dialog_bg) is card_bg.
            setUpVerticalList(holdFocusAtEnd = false, surface = R.color.tushflix_card_bg)
            itemAnimator = null
            val rows = this@ChoiceDialog.adapter
            adapter = stars?.let { ConcatAdapter(it, rows) } ?: rows
            // The first row must not touch the title, the focus frame must not touch the window sides.
            resources.getDimensionPixelSize(R.dimen.space_sm).let { setPadding(it, it, it, it) }
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        submit()
        dialog = AlertDialog.Builder(context)
            .setTitle(title)
            .setView(list)
            .apply(build)
            .show()
        val start = focusIndex.coerceIn(0, ((list.adapter?.itemCount ?: 0) - 1).coerceAtLeast(0))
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

        /**
         * A click flips the row and calls [onToggle] with its index and new state; the dialog stays open
         * until [Done]. [choices] stand above the toggles, a click on one calls [onChoice] with its index.
         * [stars] adds a [StarRow] above all rows: LEFT/RIGHT on it calls [onStarStep] with -1 or +1,
         * [onStarBlur] is called when it loses the focus.
         */
        fun multi(
            context: Context,
            title: CharSequence?,
            labels: List<String>,
            checked: BooleanArray,
            doneRes: Int,
            mark: Trailing = Trailing.CHECK,
            choices: List<ChoiceRow> = emptyList(),
            onChoice: (index: Int, dialog: ChoiceDialog) -> Unit = { _, _ -> },
            stars: StarRowModel? = null,
            onStarStep: (step: Int, dialog: ChoiceDialog) -> Unit = { _, _ -> },
            onStarBlur: () -> Unit = {},
            onToggle: (index: Int, checked: Boolean, dialog: ChoiceDialog) -> Unit,
        ): ChoiceDialog {
            lateinit var holder: ChoiceDialog
            val state = checked.toMutableList()
            val adapter = ComponentAdapter(ListRow(), { it.key }, onClick = { model ->
                val key = model.key as Int
                if (key < 0) {
                    onChoice(choiceIndex(key), holder)
                } else {
                    val now = !state[key]
                    holder.setChecked(key, now)
                    onToggle(key, now, holder)
                }
            })
            val starAdapter = stars?.let { model ->
                val row = StarRow()
                val component = object : Component<StarRowModel> by row {
                    override fun create(parent: ViewGroup): View = row.create(parent).also { view ->
                        row.onStep(view) { onStarStep(it, holder) }
                        view.setOnFocusChangeListener { _, focused -> if (!focused) onStarBlur() }
                    }
                }
                ComponentAdapter(component, { STAR_KEY }).apply { submit(listOf(model)) }
            }
            holder = ChoiceDialog(labels, state, adapter, mark, choices.toMutableList(), starAdapter)
            return holder.show(context, title, 0) { setPositiveButton(doneRes, null) }
        }
    }
}
