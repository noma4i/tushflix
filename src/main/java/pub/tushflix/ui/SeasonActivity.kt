package pub.tushflix.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.AttributeSet
import android.view.KeyEvent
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
import pub.tushflix.ui.components.CardWidth
import pub.tushflix.ui.components.Component
import pub.tushflix.ui.components.ComponentAdapter
import pub.tushflix.ui.components.NavigationDim
import pub.tushflix.ui.components.ComponentHolder
import pub.tushflix.ui.components.ImageSizes
import pub.tushflix.ui.components.Pill
import pub.tushflix.ui.components.PillModel
import pub.tushflix.ui.components.PillStyle
import pub.tushflix.ui.components.WideTile
import pub.tushflix.ui.components.WideTileModel
import pub.tushflix.ui.components.fadeVisible

/**
 * Seasons and episodes on one screen: season chips on top, episode cards of
 * the selected season below. Episode click plays it in PlayerActivity.
 */
class SeasonActivity : TushflixActivity() {

    private lateinit var chips: RecyclerView
    private lateinit var list: RecyclerView
    private lateinit var emptyView: TextView
    private var seasons: List<Season> = emptyList()
    private var itemId = 0
    private var selected = -1
    private lateinit var chipsAdapter: ComponentAdapter<PillModel>
    private lateinit var infoColumn: InfoColumn
    private var episodeAdapter: EpisodeCardsAdapter? = null
    private var focusedEpisodeId: Int? = null
    private val chipsLayout by lazy { LinearLayoutManager(this, RecyclerView.HORIZONTAL, false) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_season)
        holdFirstFrame()
        findViewById<TextView>(R.id.screen_title).setText(R.string.seasons_title)
        chips = findViewById(R.id.season_chips)
        list = findViewById(R.id.screen_list)
        emptyView = findViewById(R.id.screen_empty)
        infoColumn = InfoColumn(this)
        chips.layoutManager = chipsLayout
        list.layoutManager = GridLayoutManager(this, GRID_COLUMNS, RecyclerView.VERTICAL, false)
        attachTouchFocusSync(list)
        NavigationDim.attach(list)
        (list.itemAnimator as? SimpleItemAnimator)?.supportsChangeAnimations = false
        (chips.itemAnimator as? SimpleItemAnimator)?.supportsChangeAnimations = false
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
                contentReady()
            }
            if (synced.isFailure && !shown) showMessage(R.string.error_server)
        }
    }

    /** First stored row: title, backdrop, chips and grid. False (message shown) when it has no seasons. */
    private fun bindFirst(item: Item): Boolean {
        seasons = item.seasons ?: emptyList()
        findViewById<TextView>(R.id.screen_title).text = splitTitle(item.title).first
        val backdrop = ImageSizes.backdrop(item.posters)
        if (backdrop != null) findViewById<ImageView>(R.id.season_backdrop).load(backdrop) {
            size(1920, 1080)
            crossfade(BACKDROP_FADE_MS)
        }
        if (seasons.isEmpty()) {
            showMessage(R.string.seasons_empty)
            return false
        }
        val start = pickStartPosition(
            seasons.map { season -> season.episodes.orEmpty().map { it.isWatched() } },
        )
        val chipComponent = FocusAware(Pill()) { select(it.key as Int) }
        chipsAdapter = ComponentAdapter(chipComponent, key = { it.key }, onClick = { select(it.key as Int) })
        chips.adapter = chipsAdapter
        emptyView.fadeVisible(false)
        select(start.first, focusEpisode = start.second)
        showChip(start.first)
        return true
    }

    /** Puts the chip of season [index] on the screen with the chip before it. */
    private fun showChip(index: Int) {
        val target = chipScrollTarget(index, seasons.size)
        val offset = if (target == 0) 0 else resources.getDimensionPixelSize(R.dimen.list_fade_edge)
        chipsLayout.scrollToPositionWithOffset(target, offset)
    }

    /** UP from the first grid row goes to the selected chip: the focus of a chip selects its season. */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && event.keyCode == KeyEvent.KEYCODE_DPAD_UP) {
            val card = list.focusedChild
            if (card != null && list.getChildAdapterPosition(card) in 0 until GRID_COLUMNS) {
                focusSelectedChip()
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun focusSelectedChip() {
        val chip = chips.findViewHolderForAdapterPosition(selected)?.itemView
        if (chip != null) {
            chip.requestFocus()
            return
        }
        showChip(selected)
        chips.post { chips.findViewHolderForAdapterPosition(selected)?.itemView?.requestFocus() }
    }

    /** Later stored rows: watched and progress state of changed episodes rebinds in place. */
    private fun bindUpdate(item: Item) {
        val next = item.seasons ?: emptyList()
        if (next.isEmpty()) return
        seasons = next
        chipsAdapter.submit(seasonChips(chipLabels(next), selected))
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
        chipsAdapter.submit(seasonChips(chipLabels(seasons), index))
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

    private fun chipLabels(of: List<Season>): List<String> = of.map { getString(R.string.season_row, it.number ?: 0) }

    private fun showMessage(res: Int) {
        emptyView.setText(res)
        emptyView.fadeVisible(true)
        contentReady()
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

/** First chip the season row shows: the one before [selected], so both are on the screen. */
internal fun chipScrollTarget(selected: Int, count: Int): Int =
    (selected - 1).coerceAtMost(count - 1).coerceAtLeast(0)

/**
 * Episode a season row opens at (R3.6): the one after the last watched; nothing watched: the first;
 * the last one watched: the last.
 */
internal fun startEpisodeIndex(watched: List<Boolean>): Int =
    (watched.indexOfLast { it } + 1).coerceAtMost(watched.lastIndex).coerceAtLeast(0)

internal fun durationText(seconds: Long): String {
    if (seconds <= 0) return ""
    return "%d:%02d".format(seconds / 60, seconds % 60)
}

private const val GRID_COLUMNS = 3
private const val MAX_AUDIO_LINES = 4
private const val BACKDROP_FADE_MS = 300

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

/** Season chips: one SECONDARY pill per label, keyed by its index; the chip at [selected] shows the accent underline. */
internal fun seasonChips(labels: List<String>, selected: Int): List<PillModel> =
    labels.mapIndexed { index, label ->
        PillModel(key = index, label = label, style = PillStyle.SECONDARY, selected = index == selected)
    }

/**
 * Calls [onFocus] with the model of a view that takes focus. The inner component keeps its own focus
 * listener (scale), the model comes from the view tag set in [bind].
 */
private class FocusAware<M : Any>(
    private val inner: Component<M>,
    private val onFocus: (M) -> Unit,
) : Component<M> by inner {

    @Suppress("UNCHECKED_CAST")
    override fun create(parent: ViewGroup): View = inner.create(parent).also { view ->
        val scale = view.onFocusChangeListener
        view.setOnFocusChangeListener { v, focused ->
            scale?.onFocusChange(v, focused)
            if (focused) (v.tag as? M)?.let(onFocus)
        }
    }

    override fun bind(view: View, model: M) {
        view.tag = model
        inner.bind(view, model)
    }
}

/** The 16:9 tile of one episode: number as kicker, title, watched check or progress. */
internal fun episodeTile(episode: Episode, kicker: String): WideTileModel {
    val total = episode.duration ?: 0L
    val time = (episode.watching?.time ?: 0).toLong()
    val percent = if (total <= 0 || time <= 0) null else (time * 100L / total).toInt().coerceIn(0, 100)
    return WideTileModel(
        key = episode.id ?: 0,
        imageUrl = episode.thumbnail,
        kicker = kicker,
        title = episode.title.orEmpty(),
        progress = percent,
        watched = episode.isWatched(),
    )
}

/**
 * Episode tiles: [WideTile] with the episode number, title, watched check and progress.
 * [cardWidthDp] > 0 fixes the tile width (horizontal row); 0 fills the grid cell.
 */
internal class EpisodeCardsAdapter(
    private var episodes: List<Episode>,
    private val cardWidthDp: Int = 0,
    private val onFocus: (Episode) -> Unit = {},
    private val onClick: (Episode) -> Unit,
) : RecyclerView.Adapter<ComponentHolder>() {

    private val tile = WideTile(CardWidth.FILL)

    /** Swaps in [next]; only the episodes whose data changed rebind. */
    fun submit(next: List<Episode>) {
        val old = episodes
        episodes = next
        notifyRowChanges(old, next)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ComponentHolder =
        ComponentHolder(tile.create(parent)).also { holder ->
            val view = holder.itemView
            if (cardWidthDp > 0) {
                val params = view.layoutParams
                params.width = (cardWidthDp * parent.resources.displayMetrics.density).toInt()
                view.layoutParams = params
            }
            val scale = view.onFocusChangeListener
            view.setOnFocusChangeListener { v, focused ->
                scale?.onFocusChange(v, focused)
                if (focused) holder.episodeOrNull()?.let(onFocus)
            }
            view.setOnClickListener { holder.episodeOrNull()?.let(onClick) }
        }

    override fun getItemCount(): Int = episodes.size

    override fun onBindViewHolder(holder: ComponentHolder, position: Int) {
        val kicker = holder.itemView.context.getString(R.string.episode_card_number, episodes[position].number ?: 0)
        tile.bind(holder.itemView, episodeTile(episodes[position], kicker))
    }

    override fun onViewRecycled(holder: ComponentHolder) = tile.unbind(holder.itemView)

    private fun ComponentHolder.episodeOrNull(): Episode? =
        bindingAdapterPosition.takeIf { it != RecyclerView.NO_POSITION }?.let(episodes::get)
}
