package pub.tushflix.ui.components

import android.view.ViewGroup
import androidx.leanback.widget.Presenter

/**
 * Leanback presenter that shows the items of a home row with one [Component]. [toModel] maps a
 * row item to a model; an item it does not know (a placeholder card) shows the empty component
 * and takes no focus.
 */
class ComponentPresenter<M : Any>(
    private val component: Component<M>,
    private val toModel: (Any) -> M?,
) : Presenter() {

    override fun onCreateViewHolder(parent: ViewGroup): ViewHolder = ViewHolder(component.create(parent))

    override fun onBindViewHolder(viewHolder: ViewHolder, item: Any?) {
        val model = item?.let(toModel)
        viewHolder.view.isFocusable = model != null
        if (model != null) component.bind(viewHolder.view, model)
    }

    override fun onUnbindViewHolder(viewHolder: ViewHolder) = component.unbind(viewHolder.view)
}
