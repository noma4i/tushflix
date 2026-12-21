package pub.tushflix.ui.components

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import pub.tushflix.R
import pub.tushflix.ui.EpisodeCell
import pub.tushflix.ui.episodeCode

/** What a series row shows. [cell] null = the last episode is not read yet. */
data class EpisodeRowModel(
    val title: String,
    val originalTitle: String?,
    val cell: EpisodeCell?,
    val date: String,
)

/** Series row with the last episode: focus = lighter background and white stroke, no scale. */
class EpisodeRow : Component<EpisodeRowModel> {

    override fun create(parent: ViewGroup): View =
        LayoutInflater.from(parent.context).inflate(R.layout.component_episode_row, parent, false)

    override fun bind(view: View, model: EpisodeRowModel) {
        view.findViewById<TextView>(R.id.er_title).text = model.title
        view.findViewById<TextView>(R.id.er_original).apply {
            text = model.originalTitle.orEmpty()
            visibility = if (model.originalTitle == null) View.GONE else View.VISIBLE
        }
        view.findViewById<TextView>(R.id.er_date).text = model.date
        bindCell(view, model.cell)
    }

    /** Fills the two episode cells only: muted placeholder while loading, a dash when there is no episode. */
    fun bindCell(view: View, cell: EpisodeCell?) {
        val res = view.resources
        val episode = cell?.episode
        val empty = res.getString(if (cell == null) R.string.episode_cell_loading else R.string.episode_cell_none)
        val color = view.context.getColor(if (episode == null) R.color.tushflix_text_muted else R.color.tushflix_text)
        view.findViewById<TextView>(R.id.er_episode).apply {
            text = episode?.title ?: empty
            setTextColor(color)
        }
        view.findViewById<TextView>(R.id.er_code).apply {
            text = episode?.let(::episodeCode) ?: empty
            setTextColor(color)
        }
    }
}
