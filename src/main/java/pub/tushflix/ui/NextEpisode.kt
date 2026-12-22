package pub.tushflix.ui

import pub.tushflix.model.Episode
import pub.tushflix.model.Item

private const val BITRATE_SEPARATOR = " \u00b7 "

/** The best file has a URL the player starts (the hls4 preference with its hls fallback). */
private fun Episode.hasStream(): Boolean {
    val urls = files?.maxByOrNull { it.height ?: 0 }?.urls ?: return false
    return !urls.hls4.isNullOrEmpty() || !urls.hls.isNullOrEmpty()
}

/**
 * W4.7.13: the episode after [videoId] in list order, over the season border, skipping episodes without a
 * stream. Null for a film, the last episode and an unknown id.
 */
internal fun nextMedia(item: Item?, videoId: Int): PickedMedia? {
    if (item == null || item.videos.orEmpty().any { it.id == videoId }) return null
    val episodes = item.seasons.orEmpty().flatMap { season -> season.episodes.orEmpty().map { PickedMedia(it, season) } }
    val current = episodes.indexOfFirst { it.media?.id == videoId }
    if (current < 0) return null
    return episodes.drop(current + 1).firstOrNull { (it.media?.id ?: 0) > 0 && it.media?.hasStream() == true }
}

/** Decides what the end of a media starts: at most one next episode per started media. */
internal class NextEpisodeGate {
    private var playing = 0

    /** True after a next episode was handed out, until [reset]. */
    var advanced = false
        private set

    /** The media given to the player. */
    fun started(videoId: Int?) {
        playing = videoId ?: 0
    }

    fun ended(item: Item?, enabled: Boolean, stopped: Boolean): PickedMedia? {
        if (!enabled || stopped || playing <= 0) return null
        val next = nextMedia(item, playing) ?: return null
        playing = 0
        advanced = true
        return next
    }

    /** The next episode goes to the player: until it arrives, the player is between two episodes. */
    fun switching() {
        advanced = true
    }

    /** The player is gone: nothing plays. */
    fun reset() {
        playing = 0
        advanced = false
    }
}

/** What identifies a track across episodes; [language] stays null where only the label counts. */
internal data class TrackTag(val label: String, val language: String? = null, val channels: Int = 0)

/** A subtitle pick; a null [label] is "off". */
internal data class TextPick(val label: String?)

/** The picks of the viewer in the track panel; a null field means the default of the player. */
internal data class ViewerPicks(val audio: TrackTag? = null, val text: TextPick? = null, val quality: String? = null)

/** Index of the track for [pick]: the same label, else the same language and channels, else null. */
internal fun matchTrack(pick: TrackTag, tracks: List<TrackTag>): Int? {
    val byLabel = tracks.indexOfFirst { it.label == pick.label }
    if (byLabel >= 0) return byLabel
    val language = pick.language?.takeIf { it.isNotBlank() && it != "und" } ?: return null
    return tracks.indexOfFirst { it.language.equals(language, ignoreCase = true) && it.channels == pick.channels }
        .takeIf { it >= 0 }
}

/**
 * W4.7.4a: the text track a media starts with, null = subtitles off. Only a pick of the viewer turns them
 * on: no pick, the pick "off" and a pick without a match are all off.
 */
internal fun textTrackIndex(pick: TextPick?, tracks: List<TrackTag>): Int? =
    pick?.label?.let { matchTrack(TrackTag(it), tracks) }

/** The class of a quality row label, without the bitrate that tells equal classes apart. */
internal fun qualityClass(label: String): String = label.substringBefore(BITRATE_SEPARATOR)
