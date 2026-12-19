package pub.tushflix.ui.components

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.view.isVisible
import coil.load
import pub.tushflix.R

/** What a poster card shows. [progress] is 0-100 or null; [badge] is text such as "+3" or null. */
data class PosterCardModel(
    val key: Any,
    val posterUrl: String?,
    val title: String,
    val meta: String? = null,
    val progress: Int? = null,
    val badge: String? = null,
    val watched: Boolean = false,
)

/** Texts and visibilities of a poster card, free of Android types. */
data class PosterCardViewState(
    val title: String,
    val meta: String,
    val metaVisible: Boolean,
    val fallbackVisible: Boolean,
    val progress: Int,
    val progressVisible: Boolean,
    val badge: String,
    val badgeVisible: Boolean,
    val checkVisible: Boolean,
)

/** Rules: the check replaces the badge and the progress bar; no poster url shows the title on the card. */
fun PosterCardModel.toViewState(): PosterCardViewState {
    val shownProgress = progress?.coerceIn(0, 100)?.takeIf { it > 0 && !watched }
    val shownBadge = badge?.takeIf { it.isNotBlank() && !watched }
    return PosterCardViewState(
        title = title,
        meta = meta.orEmpty(),
        metaVisible = !meta.isNullOrBlank(),
        fallbackVisible = posterUrl.isNullOrBlank(),
        progress = shownProgress ?: 0,
        progressVisible = shownProgress != null,
        badge = shownBadge.orEmpty(),
        badgeVisible = shownBadge != null,
        checkVisible = watched,
    )
}

/** Rounded 2:3 poster with title and meta; focus = white stroke on the poster and scale 1.05. */
class PosterCard(private val width: CardWidth = CardWidth.FIXED) : Component<PosterCardModel> {

    override fun create(parent: ViewGroup): View {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.component_poster_card, parent, false)
        view.applyWidth(width, R.dimen.card_width)
        view.scaleOnFocus()
        return view
    }

    override fun bind(view: View, model: PosterCardModel) {
        val state = model.toViewState()
        val image = view.findViewById<ImageView>(R.id.pc_image)
        if (state.fallbackVisible) {
            image.setImageDrawable(null)
        } else {
            image.load(model.posterUrl) { crossfade(CROSSFADE_MS) }
        }
        view.findViewById<TextView>(R.id.pc_fallback).apply {
            text = state.title
            isVisible = state.fallbackVisible
        }
        view.findViewById<TextView>(R.id.pc_title).text = state.title
        view.findViewById<TextView>(R.id.pc_meta).apply {
            text = state.meta
            isVisible = state.metaVisible
        }
        view.findViewById<ProgressBar>(R.id.pc_progress).apply {
            progress = state.progress
            isVisible = state.progressVisible
        }
        view.findViewById<TextView>(R.id.pc_badge).apply {
            text = state.badge
            isVisible = state.badgeVisible
        }
        view.findViewById<View>(R.id.pc_check).isVisible = state.checkVisible
    }

    override fun unbind(view: View) {
        view.findViewById<ImageView>(R.id.pc_image).setImageDrawable(null)
    }

    private companion object {
        const val CROSSFADE_MS = 200
    }
}
