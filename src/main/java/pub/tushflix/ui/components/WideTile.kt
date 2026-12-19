package pub.tushflix.ui.components

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.core.view.isVisible
import coil.load
import pub.tushflix.R

/**
 * What a wide tile shows. [logoMode] centers the image on the card background (TV channel logos).
 * Without an image the tile shows the card background and [iconRes] in the top-left corner.
 */
data class WideTileModel(
    val key: Any,
    val imageUrl: String?,
    @DrawableRes val iconRes: Int? = null,
    val kicker: String? = null,
    val title: String,
    val meta: String? = null,
    val progress: Int? = null,
    val watched: Boolean = false,
    val logoMode: Boolean = false,
)

/** Texts and visibilities of a wide tile, free of Android types. */
data class WideTileViewState(
    val kicker: String,
    val kickerVisible: Boolean,
    val title: String,
    val meta: String,
    val metaVisible: Boolean,
    val imageVisible: Boolean,
    val imageFit: Boolean,
    val scrimVisible: Boolean,
    val iconVisible: Boolean,
    val progress: Int,
    val progressVisible: Boolean,
    val checkVisible: Boolean,
)

/** Rules: the scrim only lies over a photo (not a logo); the icon only fills an empty tile; the check replaces the progress bar. */
fun WideTileModel.toViewState(): WideTileViewState {
    val hasImage = !imageUrl.isNullOrBlank()
    val shownProgress = progress?.coerceIn(0, 100)?.takeIf { it > 0 && !watched }
    return WideTileViewState(
        kicker = kicker.orEmpty(),
        kickerVisible = !kicker.isNullOrBlank(),
        title = title,
        meta = meta.orEmpty(),
        metaVisible = !meta.isNullOrBlank(),
        imageVisible = hasImage,
        imageFit = hasImage && logoMode,
        scrimVisible = hasImage && !logoMode,
        iconVisible = !hasImage && iconRes != null,
        progress = shownProgress ?: 0,
        progressVisible = shownProgress != null,
        checkVisible = watched,
    )
}

/** 16:9 tile with an image, kicker, title and meta on it; focus = white stroke and scale 1.05. */
class WideTile(private val width: CardWidth = CardWidth.FILL) : Component<WideTileModel> {

    override fun create(parent: ViewGroup): View {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.component_wide_tile, parent, false)
        view.applyWidth(width, R.dimen.wide_tile_width)
        view.scaleOnFocus()
        return view
    }

    override fun bind(view: View, model: WideTileModel) {
        val state = model.toViewState()
        val image = view.findViewById<ImageView>(R.id.wt_image)
        image.scaleType = if (state.imageFit) ImageView.ScaleType.FIT_CENTER else ImageView.ScaleType.CENTER_CROP
        if (state.imageVisible) {
            image.load(model.imageUrl) { crossfade(CROSSFADE_MS) }
        } else {
            image.setImageDrawable(null)
        }
        view.findViewById<ImageView>(R.id.wt_icon).apply {
            model.iconRes?.let(::setImageResource)
            isVisible = state.iconVisible
        }
        view.findViewById<View>(R.id.wt_scrim).isVisible = state.scrimVisible
        view.findViewById<TextView>(R.id.wt_kicker).apply {
            text = state.kicker
            isVisible = state.kickerVisible
        }
        view.findViewById<TextView>(R.id.wt_title).text = state.title
        view.findViewById<TextView>(R.id.wt_meta).apply {
            text = state.meta
            isVisible = state.metaVisible
        }
        view.findViewById<ProgressBar>(R.id.wt_progress).apply {
            progress = state.progress
            isVisible = state.progressVisible
        }
        view.findViewById<View>(R.id.wt_check).isVisible = state.checkVisible
    }

    override fun unbind(view: View) {
        view.findViewById<ImageView>(R.id.wt_image).setImageDrawable(null)
    }

    private companion object {
        const val CROSSFADE_MS = 200
    }
}
