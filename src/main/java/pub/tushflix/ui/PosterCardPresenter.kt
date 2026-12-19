package pub.tushflix.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.leanback.widget.Presenter
import coil.load
import pub.tushflix.R
import pub.tushflix.model.Item

/** Poster-only card for the main screen rows: scale and alpha follow the focus. */
class PosterCardPresenter : Presenter() {

    override fun onCreateViewHolder(parent: ViewGroup): ViewHolder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.card_poster, parent, false)
        view.alpha = UNFOCUSED_ALPHA
        view.setOnFocusChangeListener { v, focused ->
            val scale = if (focused) FOCUSED_SCALE else 1f
            val alpha = if (focused) 1f else UNFOCUSED_ALPHA
            v.animate().scaleX(scale).scaleY(scale).alpha(alpha).setDuration(FOCUS_MS).start()
        }
        return ViewHolder(view)
    }

    override fun onBindViewHolder(viewHolder: ViewHolder, item: Any?) {
        val card = viewHolder.view
        val poster = card.findViewById<ImageView>(R.id.card_poster)
        val fallback = card.findViewById<TextView>(R.id.card_fallback_title)
        val data = item as? Item
        val url = data?.posters?.medium?.takeIf { it.isNotBlank() }
            ?: data?.posters?.small.orEmpty()
        fallback.text = data?.title.orEmpty()
        // A placeholder card (not an Item) is the bare card background: no title text.
        fallback.isVisible = data != null && url.isBlank()
        if (url.isBlank()) {
            poster.setImageDrawable(null)
        } else {
            poster.load(url) { crossfade(CROSSFADE_MS) }
        }
    }

    override fun onUnbindViewHolder(viewHolder: ViewHolder) {
        val card = viewHolder.view
        card.findViewById<ImageView>(R.id.card_poster).setImageDrawable(null)
        card.findViewById<TextView>(R.id.card_fallback_title).text = ""
    }

    private companion object {
        const val UNFOCUSED_ALPHA = 0.85f
        const val FOCUSED_SCALE = 1.1f
        const val FOCUS_MS = 150L
        const val CROSSFADE_MS = 200
    }
}
