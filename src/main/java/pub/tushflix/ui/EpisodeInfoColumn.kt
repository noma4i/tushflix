package pub.tushflix.ui

import android.content.Context
import android.content.res.ColorStateList
import android.util.AttributeSet
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePaddingRelative
import androidx.fragment.app.FragmentActivity
import pub.tushflix.R

/** Channel layouts one audio name can carry: 1.0, 2.0, 5.1, 7.1. */
private const val CHANNEL_TAGS = 4

/** Tag views of the subtitle line; more languages than this never fit the column. */
private const val SUBTITLE_TAGS = 12

/** Binds [EpisodeInfo] to the left info column. All views are made once; empty blocks hide. */
internal class EpisodeInfoColumn(activity: FragmentActivity) {
    private val res = activity.resources
    private val inflater = LayoutInflater.from(activity)
    private val label: TextView = activity.findViewById(R.id.episode_info_label)
    private val title: TextView = activity.findViewById(R.id.episode_info_title)
    private val badges: View = activity.findViewById(R.id.episode_info_badges)
    private val length = Badge(activity.findViewById(R.id.episode_info_length), R.drawable.ic_clock)
    private val state = Badge(activity.findViewById(R.id.episode_info_watch), R.drawable.ic_watched_check)
    private val progress: ProgressBar = activity.findViewById(R.id.episode_info_progress)
    private val audio: View = activity.findViewById(R.id.episode_info_audio)
    private val audioLines: List<AudioLineViews> = activity.findViewById<LinearLayout>(R.id.episode_info_audio_lines)
        .let { parent -> List(MAX_AUDIO_VIEWS) { AudioLineViews(parent) } }
    private val audioMore: TextView = activity.findViewById(R.id.episode_info_audio_more)
    private val subs: View = activity.findViewById(R.id.episode_info_subs)
    private val subsLine: TagLine = activity.findViewById<TagLine>(R.id.episode_info_subs_tags).apply {
        create(inflater, SUBTITLE_TAGS) { res.getString(R.string.episode_subs_more, it) }
    }

    private val badgeBackground = ContextCompat.getColor(activity, R.color.tushflix_card_bg)
    private val watchedBackground = ContextCompat.getColor(activity, R.color.tushflix_accent)

    fun bind(info: EpisodeInfo) {
        label.text = res.getString(R.string.episode_info_label, info.season, info.number)
        title.text = info.title
        title.isVisible = info.title.isNotBlank()
        length.bind(info.length?.let(::lengthText), icon = true)
        length.view.backgroundTintList = ColorStateList.valueOf(badgeBackground)
        bindState(info)
        badges.isVisible = info.length != null || info.watched || info.timeText != null
        progress.progress = info.percent
        progress.isVisible = info.percent > 0
        audio.isVisible = info.audioLines.isNotEmpty()
        audioLines.forEachIndexed { index, line -> line.bind(info.audioLines.getOrNull(index)) }
        audioMore.isVisible = info.audioMore > 0
        audioMore.text = res.getString(R.string.episode_audio_more, info.audioMore)
        subs.isVisible = info.subtitles.isNotEmpty()
        subsLine.bind(info.subtitles)
    }

    private fun bindState(info: EpisodeInfo) {
        val text = when {
            info.watched -> res.getString(R.string.episode_watched)
            info.timeText != null -> res.getString(R.string.episode_progress_text, info.timeText, info.totalText)
            else -> null
        }
        state.bind(text, icon = info.watched)
        state.view.backgroundTintList = ColorStateList.valueOf(if (info.watched) watchedBackground else badgeBackground)
    }

    private fun lengthText(length: EpisodeLength): String = when {
        length.hours == 0 -> res.getString(R.string.duration_minutes, length.minutes)
        length.minutes == 0 -> res.getString(R.string.duration_hours, length.hours)
        else -> res.getString(R.string.duration_hours_minutes, length.hours, length.minutes)
    }

    /** One corner badge of the item screen reused: an icon (or none) and a value. */
    private class Badge(val view: View, iconRes: Int) {
        private val image: ImageView = view.findViewById(R.id.badge_icon)
        private val value: TextView = view.findViewById(R.id.badge_value)
        private val line: View = view.findViewById(R.id.badge_line)

        init {
            image.setImageResource(iconRes)
            view.findViewById<View>(R.id.badge_mark).isVisible = false
        }

        fun bind(text: String?, icon: Boolean) {
            view.isVisible = text != null
            view.contentDescription = text
            value.text = text.orEmpty()
            image.isVisible = icon
            line.isVisible = icon
            // Without the icon the text gets the same inset on both sides.
            view.updatePaddingRelative(
                start = view.resources.getDimensionPixelSize(
                    if (icon) R.dimen.meta_badge_padding_start else R.dimen.meta_badge_padding_end,
                ),
            )
        }
    }

    /** Name and channel tags of one audio line. */
    private inner class AudioLineViews(parent: ViewGroup) {
        private val row = inflater.inflate(R.layout.component_episode_audio_line, parent, false) as ViewGroup
        private val name: TextView = row.findViewById(R.id.audio_name)
        private val tags: List<TextView> = List(CHANNEL_TAGS) {
            (inflater.inflate(R.layout.component_outline_tag, row, false) as TextView).also(row::addView)
        }

        init {
            parent.addView(row)
        }

        fun bind(line: AudioLine?) {
            row.isVisible = line != null
            name.text = line?.name.orEmpty()
            tags.forEachIndexed { index, tag ->
                val text = line?.channels?.getOrNull(index)
                tag.text = text.orEmpty()
                tag.isVisible = text != null
            }
        }
    }

    private companion object {
        const val MAX_AUDIO_VIEWS = 4
    }
}

/**
 * How many of the first tags of [widths] fit [available]. While any tag is left out ([hidden] ones have no
 * view at all), room for the "+N" tag of [moreWidth] is kept.
 */
internal fun fittingTags(widths: List<Int>, hidden: Int, moreWidth: Int, gap: Int, available: Int): Int {
    for (count in widths.size downTo 1) {
        val shown = widths.take(count).sum() + gap * (count - 1)
        val more = if (count < widths.size || hidden > 0) gap + moreWidth else 0
        if (shown + more <= available) return count
    }
    return 0
}

/** One line of outline tags; the tags that do not fit are counted in a last "+N" tag. */
class TagLine @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : ViewGroup(context, attrs) {

    private val gap = resources.getDimensionPixelSize(R.dimen.space_xs)
    private val tags = mutableListOf<TextView>()
    private lateinit var more: TextView
    private lateinit var moreText: (Int) -> String
    private var total = 0
    private var fitting = 0

    internal fun create(inflater: LayoutInflater, count: Int, moreText: (Int) -> String) {
        this.moreText = moreText
        fun tag() = (inflater.inflate(R.layout.component_outline_tag, this, false) as TextView).also(::addView)
        repeat(count) { tags.add(tag()) }
        more = tag()
    }

    internal fun bind(texts: List<String>) {
        total = texts.size
        tags.forEachIndexed { index, tag ->
            val text = texts.getOrNull(index)
            tag.text = text.orEmpty()
            tag.isVisible = text != null
        }
        requestLayout()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val free = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        val bound = tags.take(total.coerceAtMost(tags.size))
        bound.forEach { it.measure(free, free) }
        // The widest "+N" first, so the count does not depend on its own digits.
        setMore(total)
        more.measure(free, free)
        fitting = fittingTags(bound.map { it.measuredWidth }, total - bound.size, more.measuredWidth, gap, width)
        setMore(total - fitting)
        more.measure(free, free)
        setMeasuredDimension(width, more.measuredHeight)
    }

    private fun setMore(count: Int) {
        val text = moreText(count)
        if (more.text.toString() != text) more.text = text
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        var left = 0
        fun place(view: View, shown: Boolean) {
            if (!shown) {
                view.layout(0, 0, 0, 0)
                return
            }
            view.layout(left, 0, left + view.measuredWidth, view.measuredHeight)
            left += view.measuredWidth + gap
        }
        tags.forEachIndexed { index, tag -> place(tag, index < fitting) }
        place(more, total > fitting)
    }
}
