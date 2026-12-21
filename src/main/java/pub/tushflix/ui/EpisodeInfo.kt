package pub.tushflix.ui

import pub.tushflix.model.AudioTrack
import pub.tushflix.model.Episode
import java.util.Locale

private const val MAX_AUDIO_LINES = 4
private const val SECONDS_PER_MINUTE = 60
private const val MINUTES_PER_HOUR = 60

private val CHANNEL_NUMBER = Regex("(?<![\\p{L}\\p{N}.])(?:[1-9]\\.[01]|\\d\\s?ch)(?![\\p{L}\\p{N}]|\\.\\d)", RegexOption.IGNORE_CASE)
private val CODEC = Regex("(?<![\\p{L}\\p{N}])(?:e-?ac-?3|ac-?3|aac|dts(?:-?hd)?|truehd|mp3|flac)(?![\\p{L}\\p{N}])", RegexOption.IGNORE_CASE)
private val EMPTY_BRACKETS = Regex("[(\\[][\\s,;/|+-]*[)\\]]")
private val REPEATED_COMMA = Regex(",(?:\\s*,)+")
private val COMMA_BEFORE_BRACKET = Regex("\\s*,\\s*(?=[(\\[])")
private val SPACES = Regex("\\s{2,}")
private val EDGE_SEPARATORS = charArrayOf(' ', ',', ';', '-', '/', '|', '+', '\u00b7')

/** Length of an episode in whole minutes, split for the text. */
internal data class EpisodeLength(val hours: Int, val minutes: Int)

/** One audio name with the channel layouts of all its tracks. */
internal data class AudioLine(val name: String, val channels: List<String>)

/**
 * Display data of the focused episode (spec 07 W4.8.2). A null or empty field hides its block.
 * [timeText] and [totalText] are set only while the episode is in progress.
 */
internal data class EpisodeInfo(
    val season: Int,
    val number: Int,
    val title: String,
    val length: EpisodeLength?,
    val watched: Boolean,
    val percent: Int,
    val timeText: String?,
    val totalText: String?,
    val audioLines: List<AudioLine>,
    val audioMore: Int,
    val subtitles: List<String>,
)

internal fun episodeInfo(season: Int, episode: Episode): EpisodeInfo {
    val total = episode.duration ?: 0L
    val time = (episode.watching?.time ?: 0).toLong()
    val watched = episode.isWatched()
    val inProgress = !watched && total > 0 && time > 0
    val audio = audioLines(episode.audios.orEmpty())
    return EpisodeInfo(
        season = season,
        number = episode.number ?: 0,
        title = episode.title.orEmpty(),
        length = episodeLength(total),
        watched = watched,
        percent = if (inProgress) (time * 100L / total).toInt().coerceIn(0, 100) else 0,
        timeText = if (inProgress) durationText(time) else null,
        totalText = if (inProgress) durationText(total) else null,
        audioLines = audio.take(MAX_AUDIO_LINES),
        audioMore = (audio.size - MAX_AUDIO_LINES).coerceAtLeast(0),
        subtitles = episode.subtitles.orEmpty()
            .mapNotNull { it.lang?.takeIf { lang -> lang.isNotBlank() }?.uppercase(Locale.ROOT) }
            .distinct(),
    )
}

/** Null under one minute. */
internal fun episodeLength(seconds: Long): EpisodeLength? {
    val minutes = (seconds / SECONDS_PER_MINUTE).toInt()
    if (minutes <= 0) return null
    return EpisodeLength(minutes / MINUTES_PER_HOUR, minutes % MINUTES_PER_HOUR)
}

internal fun durationText(seconds: Long): String {
    if (seconds <= 0) return ""
    return "%d:%02d".format(seconds / SECONDS_PER_MINUTE, seconds % SECONDS_PER_MINUTE)
}

/** Tracks merged by name in first-seen order; a track without a name and a language is left out. */
private fun audioLines(tracks: List<AudioTrack>): List<AudioLine> {
    val byName = LinkedHashMap<String, LinkedHashSet<String>>()
    for (track in tracks) {
        val name = audioName(track)
        if (name.isEmpty()) continue
        val layouts = byName.getOrPut(name) { LinkedHashSet() }
        channelTag(track.channels)?.let(layouts::add)
    }
    return byName.map { (name, layouts) -> AudioLine(name, layouts.toList()) }
}

/** The type title without list number, channel numbers and codecs; blank: the language name. */
private fun audioName(track: AudioTrack): String {
    val clean = listAudioLabel(track.type?.title.orEmpty())
        .replace(CHANNEL_NUMBER, "")
        .replace(CODEC, "")
        .replace(EMPTY_BRACKETS, "")
        .replace(REPEATED_COMMA, ",")
        .replace(COMMA_BEFORE_BRACKET, " ")
        .replace(SPACES, " ")
        .trim(*EDGE_SEPARATORS)
    return trackLabel(TrackKind.AUDIO, null, clean, track.lang, null, false)
}

private fun channelTag(channels: Int?): String? = when (channels) {
    1 -> "1.0"
    2 -> "2.0"
    6 -> "5.1"
    8 -> "7.1"
    else -> null
}
