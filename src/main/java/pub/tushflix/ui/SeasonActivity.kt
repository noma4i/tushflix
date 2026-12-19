package pub.tushflix.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.AttributeSet
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.SimpleItemAnimator
import coil.load
import kotlinx.coroutines.launch
import pub.tushflix.R
import pub.tushflix.TushflixApp
import pub.tushflix.data.Ttl
import pub.tushflix.model.Episode
import pub.tushflix.model.Item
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
    private lateinit var infoColumn: InfoColumn
    private var episodeAdapter: EpisodeCardsAdapter? = null
    private var focusedEpisodeId: Int? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_season)
        findViewById<TextView>(R.id.screen_title).setText(R.string.seasons_title)
        chips = findViewById(R.id.season_chips)
        list = findViewById(R.id.screen_list)
        emptyView = findViewById(R.id.screen_empty)
        infoColumn = InfoColumn(this)
        chips.layoutManager = LinearLayoutManager(this, RecyclerView.HORIZONTAL, false)
        list.layoutManager = GridLayoutManager(this, GRID_COLUMNS, RecyclerView.VERTICAL, false)
        attachTouchFocusSync(list)
        (list.itemAnimator as? SimpleItemAnimator)?.supportsChangeAnimations = false
        load()
    }

    private var resumedOnce = false

    /** Back from the player: a stale stored row refetches, a fresh one stays; the stream rebinds. */
    override fun onResume() {
        super.onResume()
        if (!resumedOnce) {
            resumedOnce = true
            return
        }
        val app = application as TushflixApp
        if (itemId > 0) lifecycleScope.launch { syncStoredItem(app.localCatalog, app.apiClient, itemId, Ttl.ITEM) }
    }

    private fun load() {
        itemId = intent.getIntExtra("item_id", 0)
        if (itemId <= 0) {
            showMessage(R.string.error_server)
            return
        }
        val app = application as TushflixApp
        lifecycleScope.launch {
            var shown = false
            val synced = collectStoredItem(this, app.localCatalog, app.apiClient, itemId) { item ->
                if (!shown) {
                    shown = bindFirst(item)
                } else {
                    bindUpdate(item)
                }
            }
            if (synced.isFailure && !shown) showMessage(R.string.error_server)
        }
    }

    /** First stored row: title, backdrop, chips and grid. False (message shown) when it has no seasons. */
    private fun bindFirst(item: Item): Boolean {
        seasons = item.seasons ?: emptyList()
        findViewById<TextView>(R.id.screen_title).text = splitTitle(item.title).first
        val backdrop = item.posters?.wide?.takeIf { it.isNotBlank() } ?: item.posters?.big.orEmpty()
        if (backdrop.isNotBlank()) findViewById<ImageView>(R.id.season_backdrop).load(backdrop) { size(1920, 1080) }
        if (seasons.isEmpty()) {
            showMessage(R.string.seasons_empty)
            return false
        }
        val start = pickStartPosition(
            seasons.map { season -> season.episodes.orEmpty().map { it.isWatched() } },
        )
        chipsAdapter = SeasonChipsAdapter(seasons, start.first) { select(it) }
        chips.adapter = chipsAdapter
        emptyView.visibility = View.GONE
        select(start.first, focusEpisode = start.second)
        return true
    }

    /** Later stored rows: watched and progress state of changed episodes rebinds in place. */
    private fun bindUpdate(item: Item) {
        val next = item.seasons ?: emptyList()
        if (next.isEmpty()) return
        seasons = next
        chipsAdapter.submit(next)
        if (selected !in next.indices) {
            val keep = next.lastIndex
            selected = -1
            select(keep)
            return
        }
        val episodes = next[selected].episodes.orEmpty()
        episodeAdapter?.submit(episodes)
        val focused = episodes.firstOrNull { it.id == focusedEpisodeId } ?: return
        infoColumn.bind(episodeInfo(next[selected].number ?: (selected + 1), focused))
    }

    private fun select(index: Int, focusEpisode: Int = -1) {
        if (index == selected) return
        selected = index
        chipsAdapter.setSelected(index)
        val episodes = seasons[index].episodes.orEmpty()
        val seasonNumber = seasons[index].number ?: (index + 1)
        focusedEpisodeId = null
        val adapter = EpisodeCardsAdapter(
            episodes,
            onFocus = { episode ->
                focusedEpisodeId = episode.id
                infoColumn.bind(episodeInfo(seasonNumber, episode))
            },
            onClick = { episode -> playEpisode(this, itemId, episode) },
        )
        episodeAdapter = adapter
        list.adapter = adapter
        episodes.firstOrNull()?.let { infoColumn.bind(episodeInfo(seasonNumber, it)) }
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

private const val GRID_COLUMNS = 3
private const val MAX_AUDIO_LINES = 4

/**
 * Display data of the focused episode. Empty text fields are null (the view is hidden).
 * [timeText] and [totalText] are set only while the episode is in progress.
 */
internal data class EpisodeInfo(
    val season: Int,
    val number: Int,
    val title: String,
    val duration: String?,
    val watched: Boolean,
    val percent: Int,
    val timeText: String?,
    val totalText: String?,
    val audioLines: List<String>,
    val audioMore: Int,
    val subtitles: String?,
    val quality: String?,
)

internal fun episodeInfo(season: Int, episode: Episode): EpisodeInfo {
    val total = episode.duration ?: 0L
    val time = (episode.watching?.time ?: 0).toLong()
    val watched = episode.isWatched()
    val inProgress = !watched && total > 0 && time > 0
    val percent = if (inProgress) (time * 100L / total).toInt().coerceIn(0, 100) else 0
    val audioRows = episode.audios.orEmpty().map { track ->
        val base = trackLabel(TrackKind.AUDIO, null, track.type?.title, track.lang, track.channels, false)
        Triple(base, track.channels ?: 0, track.codec.orEmpty())
    }.filter { it.first.isNotBlank() }
    val audioLabels = audioRowLabels(audioRows).filterNotNull()
    val subtitleLangs = episode.subtitles.orEmpty()
        .mapNotNull { it.lang?.takeIf { lang -> lang.isNotBlank() }?.uppercase() }
        .distinct()
    val best = episode.files.orEmpty()
        .filter { !it.quality.isNullOrBlank() }
        .maxByOrNull { it.height ?: 0 }
    return EpisodeInfo(
        season = season,
        number = episode.number ?: 0,
        title = episode.title.orEmpty(),
        duration = durationText(total).ifEmpty { null },
        watched = watched,
        percent = percent,
        timeText = if (inProgress) durationText(time) else null,
        totalText = if (inProgress) durationText(total) else null,
        audioLines = audioLabels.take(MAX_AUDIO_LINES),
        audioMore = (audioLabels.size - MAX_AUDIO_LINES).coerceAtLeast(0),
        subtitles = subtitleLangs.joinToString(", ").ifEmpty { null },
        quality = best?.quality,
    )
}

/** Binds [EpisodeInfo] to the left info column; empty values hide their view. */
private class InfoColumn(activity: FragmentActivity) {
    private val label: TextView = activity.findViewById(R.id.episode_info_label)
    private val title: TextView = activity.findViewById(R.id.episode_info_title)
    private val duration: TextView = activity.findViewById(R.id.episode_info_duration)
    private val watch: TextView = activity.findViewById(R.id.episode_info_watch)
    private val progress: ProgressBar = activity.findViewById(R.id.episode_info_progress)
    private val audio: TextView = activity.findViewById(R.id.episode_info_audio)
    private val subs: TextView = activity.findViewById(R.id.episode_info_subs)
    private val quality: TextView = activity.findViewById(R.id.episode_info_quality)
    private val res = activity.resources

    fun bind(info: EpisodeInfo) {
        show(label, res.getString(R.string.episode_info_label, info.season, info.number))
        show(title, info.title.ifBlank { null })
        show(duration, info.duration)
        val watchText = when {
            info.watched -> res.getString(R.string.episode_watched)
            info.timeText != null -> res.getString(R.string.episode_progress_text, info.timeText, info.totalText)
            else -> null
        }
        show(watch, watchText)
        progress.progress = info.percent
        progress.isVisible = info.percent > 0
        val audioText = (info.audioLines + listOfNotNull(info.audioMore.takeIf { it > 0 }?.let { "+$it" }))
            .joinToString("\n")
        show(audio, audioText.ifEmpty { null }?.let { res.getString(R.string.episode_info_audio, it) })
        show(subs, info.subtitles?.let { res.getString(R.string.episode_info_subs, it) })
        show(quality, info.quality)
    }

    private fun show(view: TextView, text: String?) {
        view.text = text.orEmpty()
        view.isVisible = !text.isNullOrEmpty()
    }
}

/** FrameLayout with a fixed 16:9 aspect: the height follows the measured width. */
class AspectFrameLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : FrameLayout(context, attrs) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        super.onMeasure(
            widthMeasureSpec,
            MeasureSpec.makeMeasureSpec(width * 9 / 16, MeasureSpec.EXACTLY),
        )
    }
}

/**
 * Notifies the row steps from [old] to [new] by index: each changed row once, inserted or removed
 * tail rows as one range. No full reload, so focus and scroll stay.
 */
internal fun <T> RecyclerView.Adapter<*>.notifyRowChanges(old: List<T>, new: List<T>) {
    val common = minOf(old.size, new.size)
    for (i in 0 until common) if (old[i] != new[i]) notifyItemChanged(i)
    if (new.size > old.size) notifyItemRangeInserted(common, new.size - common)
    if (new.size < old.size) notifyItemRangeRemoved(common, old.size - new.size)
}

private class SeasonChipsAdapter(
    private var seasons: List<Season>,
    private var selected: Int,
    private val onSelect: (Int) -> Unit,
) : RecyclerView.Adapter<SeasonChipsAdapter.ChipVH>() {

    class ChipVH(view: View) : RecyclerView.ViewHolder(view) {
        val label: TextView = view.findViewById(R.id.chip_label)
        val underline: View = view.findViewById(R.id.chip_underline)
    }

    fun submit(next: List<Season>) {
        val old = seasons
        seasons = next
        notifyRowChanges(old.map { it.number }, next.map { it.number })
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

/**
 * Episode cards: 16:9 thumbnail with overlay (episode number, title, watched check, progress).
 * [cardWidthDp] > 0 fixes the card width (horizontal row); 0 fills the grid cell.
 */
internal class EpisodeCardsAdapter(
    private var episodes: List<Episode>,
    private val cardWidthDp: Int = 0,
    private val onFocus: (Episode) -> Unit = {},
    private val onClick: (Episode) -> Unit,
) : RecyclerView.Adapter<EpisodeCardsAdapter.CardVH>() {

    /** Swaps in [next]; only the episodes whose data changed rebind. */
    fun submit(next: List<Episode>) {
        val old = episodes
        episodes = next
        notifyRowChanges(old, next)
    }

    class CardVH(view: View) : RecyclerView.ViewHolder(view) {
        val thumb: ImageView = view.findViewById(R.id.episode_thumb)
        val check: ImageView = view.findViewById(R.id.episode_check)
        val progress: ProgressBar = view.findViewById(R.id.episode_progress)
        val number: TextView = view.findViewById(R.id.episode_number)
        val title: TextView = view.findViewById(R.id.episode_title)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): CardVH =
        CardVH(LayoutInflater.from(parent.context).inflate(R.layout.card_episode, parent, false)).also { holder ->
            if (cardWidthDp > 0) {
                val params = holder.itemView.layoutParams
                params.width = (cardWidthDp * parent.resources.displayMetrics.density).toInt()
                holder.itemView.layoutParams = params
            }
            holder.itemView.setOnFocusChangeListener { v, focused ->
                val scale = if (focused) EPISODE_FOCUS_SCALE else 1f
                v.animate().scaleX(scale).scaleY(scale).setDuration(EPISODE_FOCUS_MS).start()
                if (focused) {
                    val position = holder.bindingAdapterPosition
                    if (position != RecyclerView.NO_POSITION) onFocus(episodes[position])
                }
            }
        }

    override fun getItemCount(): Int = episodes.size

    override fun onBindViewHolder(holder: CardVH, position: Int) {
        val episode = episodes[position]
        val url = episode.thumbnail.orEmpty()
        if (url.isBlank()) holder.thumb.setImageDrawable(null) else holder.thumb.load(url)
        holder.number.text = holder.itemView.context.getString(R.string.episode_card_number, episode.number ?: 0)
        holder.title.text = episode.title.orEmpty()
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
