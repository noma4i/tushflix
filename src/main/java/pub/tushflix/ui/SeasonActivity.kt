package pub.tushflix.ui

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import coil.load
import kotlinx.coroutines.launch
import pub.tushflix.R
import pub.tushflix.TushflixApp
import pub.tushflix.model.Episode
import pub.tushflix.model.Season

/**
 * Seasons and episodes on one screen: season chips on top, episode cards of
 * the selected season below. Episode click plays it in PlayerActivity.
 */
class SeasonActivity : FragmentActivity() {

    private lateinit var chips: RecyclerView
    private lateinit var list: RecyclerView
    private lateinit var emptyView: TextView
    private var seasons: List<Season> = emptyList()
    private var itemId = 0
    private var selected = -1
    private lateinit var chipsAdapter: SeasonChipsAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_season)
        findViewById<TextView>(R.id.screen_title).setText(R.string.seasons_title)
        chips = findViewById(R.id.season_chips)
        list = findViewById(R.id.screen_list)
        emptyView = findViewById(R.id.screen_empty)
        chips.layoutManager = LinearLayoutManager(this, RecyclerView.HORIZONTAL, false)
        list.layoutManager = LinearLayoutManager(this, RecyclerView.HORIZONTAL, false)
        attachTouchFocusSync(list)
        load()
    }

    private fun load() {
        itemId = intent.getIntExtra("item_id", 0)
        if (itemId <= 0) {
            showMessage(R.string.error_server)
            return
        }
        val app = application as TushflixApp
        lifecycleScope.launch {
            try {
                val item = app.apiClient.catalog.getItemDetails(itemId).item
                seasons = item?.seasons ?: emptyList()
                if (seasons.isEmpty()) {
                    showMessage(R.string.seasons_empty)
                    return@launch
                }
                val start = pickStartPosition(
                    seasons.map { season -> season.episodes.orEmpty().map { it.isWatched() } },
                )
                chipsAdapter = SeasonChipsAdapter(seasons, start.first) { select(it) }
                chips.adapter = chipsAdapter
                emptyView.visibility = View.GONE
                select(start.first, focusEpisode = start.second)
            } catch (_: Exception) {
                showMessage(R.string.error_server)
            }
        }
    }

    private fun select(index: Int, focusEpisode: Int = -1) {
        if (index == selected) return
        selected = index
        chipsAdapter.setSelected(index)
        val episodes = seasons[index].episodes.orEmpty()
        list.adapter = EpisodeCardsAdapter(episodes) { episode -> playEpisode(this, itemId, episode) }
        if (focusEpisode >= 0 && focusEpisode < episodes.size) {
            list.scrollToPosition(focusEpisode)
            list.post { list.findViewHolderForAdapterPosition(focusEpisode)?.itemView?.requestFocus() }
        }
    }

    private fun showMessage(res: Int) {
        emptyView.setText(res)
        emptyView.visibility = View.VISIBLE
    }
}

/** Starts playback of one episode or video: same extras as before the redesign. */
internal fun playEpisode(from: FragmentActivity, itemId: Int, episode: Episode) {
    from.startActivity(Intent(from, PlayerActivity::class.java).apply {
        putExtra("item_id", itemId)
        putExtra("video_id", episode.id ?: 0)
    })
}

internal fun Episode.isWatched(): Boolean = (watched ?: 0) > 0 || (watching?.status ?: 0) == 1

/**
 * Start focus: first unwatched episode of the last season that has a watched
 * episode. When that season is fully watched, episode 1 of the next season
 * (or of the same season when it is the last one). Nothing watched: season 1,
 * episode 1. Input: watched flags per season, in order. Result: (season, episode).
 */
internal fun pickStartPosition(watched: List<List<Boolean>>): Pair<Int, Int> {
    val last = watched.indexOfLast { flags -> flags.any { it } }
    if (last < 0) return 0 to 0
    val firstUnwatched = watched[last].indexOfFirst { !it }
    if (firstUnwatched >= 0) return last to firstUnwatched
    val next = last + 1
    return if (next < watched.size && watched[next].isNotEmpty()) next to 0 else last to 0
}

internal fun durationText(seconds: Long): String {
    if (seconds <= 0) return ""
    return "%d:%02d".format(seconds / 60, seconds % 60)
}

private class SeasonChipsAdapter(
    private val seasons: List<Season>,
    private var selected: Int,
    private val onSelect: (Int) -> Unit,
) : RecyclerView.Adapter<SeasonChipsAdapter.ChipVH>() {

    class ChipVH(view: View) : RecyclerView.ViewHolder(view) {
        val label: TextView = view.findViewById(R.id.chip_label)
        val underline: View = view.findViewById(R.id.chip_underline)
    }

    fun setSelected(index: Int) {
        val old = selected
        selected = index
        if (old in seasons.indices) notifyItemChanged(old)
        notifyItemChanged(index)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ChipVH =
        ChipVH(LayoutInflater.from(parent.context).inflate(R.layout.item_season_chip, parent, false))

    override fun getItemCount(): Int = seasons.size

    override fun onBindViewHolder(holder: ChipVH, position: Int) {
        holder.label.text = holder.itemView.context.getString(R.string.season_row, seasons[position].number ?: 0)
        holder.underline.isVisible = position == selected
        holder.label.setOnClickListener { onSelect(position) }
        holder.label.setOnFocusChangeListener { _, focused -> if (focused) onSelect(position) }
    }
}

private const val EPISODE_FOCUS_SCALE = 1.05f
private const val EPISODE_FOCUS_MS = 150L

/** Episode cards: 16:9 thumbnail, "N. Title", duration, progress bar, watched check. */
internal class EpisodeCardsAdapter(
    private val episodes: List<Episode>,
    private val onClick: (Episode) -> Unit,
) : RecyclerView.Adapter<EpisodeCardsAdapter.CardVH>() {

    class CardVH(view: View) : RecyclerView.ViewHolder(view) {
        val thumb: ImageView = view.findViewById(R.id.episode_thumb)
        val check: ImageView = view.findViewById(R.id.episode_check)
        val progress: ProgressBar = view.findViewById(R.id.episode_progress)
        val title: TextView = view.findViewById(R.id.episode_title)
        val duration: TextView = view.findViewById(R.id.episode_duration)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): CardVH =
        CardVH(LayoutInflater.from(parent.context).inflate(R.layout.card_episode, parent, false)).also { holder ->
            holder.itemView.setOnFocusChangeListener { v, focused ->
                val scale = if (focused) EPISODE_FOCUS_SCALE else 1f
                v.animate().scaleX(scale).scaleY(scale).setDuration(EPISODE_FOCUS_MS).start()
            }
        }

    override fun getItemCount(): Int = episodes.size

    override fun onBindViewHolder(holder: CardVH, position: Int) {
        val episode = episodes[position]
        val url = episode.thumbnail.orEmpty()
        if (url.isBlank()) holder.thumb.setImageDrawable(null) else holder.thumb.load(url)
        holder.title.text = "${episode.number ?: 0}. ${episode.title.orEmpty()}".trim()
        holder.duration.text = durationText(episode.duration ?: 0L)
        val watchedNow = episode.isWatched()
        holder.check.isVisible = watchedNow
        val total = episode.duration ?: 0L
        val time = episode.watching?.time ?: 0
        val percent = if (watchedNow || total <= 0 || time <= 0) 0 else (time * 100L / total).toInt().coerceIn(0, 100)
        holder.progress.progress = percent
        holder.progress.isVisible = percent > 0
        holder.itemView.setOnClickListener { onClick(episode) }
    }
}
