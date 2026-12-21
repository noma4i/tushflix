package pub.tushflix.ui

import java.util.Locale

/** Longest label of a track button (W4.7.2); a longer one ends with an ellipsis. */
internal const val SHORT_LABEL_MAX = 14

private const val SUBTITLE_WORD_CHARS = 3
private const val ELLIPSIS = "\u2026"
private val NUMBER_PREFIX = Regex("^\\d{1,3}\\.\\s+")
private val PAREN_CODE = Regex("\\(([A-Za-z]{2,3})\\)")
private val CHANNELS = Regex("\\b\\d\\.\\d\\b")

/** List label of an audio track (W4.7.4): the server number prefix "01. " is dropped. */
internal fun listAudioLabel(label: String): String = label.trim().replace(NUMBER_PREFIX, "")

/** Cuts [label] to [SHORT_LABEL_MAX] characters, the last one an ellipsis when it was cut. */
internal fun capLabel(label: String): String =
    if (label.length <= SHORT_LABEL_MAX) label else label.take(SHORT_LABEL_MAX - 1) + ELLIPSIS

/**
 * Audio button label (W4.7.3): language code and channels, "01. Dub (RUS), 5.1" -> "RUS 5.1".
 * No "(CODE)" in the label: the first word cut to 3 letters, upper-case. Blank label stays blank.
 */
internal fun shortAudioLabel(label: String): String {
    val clean = listAudioLabel(label)
    if (clean.isBlank()) return ""
    val code = PAREN_CODE.find(clean)?.groupValues?.get(1)?.uppercase(Locale.ROOT)
        ?: clean.substringBefore(' ').substringBefore(',').take(SUBTITLE_WORD_CHARS).uppercase(Locale.ROOT)
    return capLabel(listOfNotNull(code, CHANNELS.find(clean)?.value).joinToString(" "))
}

/**
 * Subtitles button label (W4.7.3): the first word of the list label cut to 3 letters, a trailing
 * number kept, "([forcedWord])" replaced by [forcedShort]. The [offWord] stays whole.
 */
internal fun shortSubtitleLabel(label: String, offWord: String, forcedWord: String, forcedShort: String): String {
    if (label.isBlank() || label == offWord) return label
    val mark = "($forcedWord)"
    val words = label.replace(mark, "").trim().split(' ').filter { it.isNotEmpty() }
    if (words.isEmpty()) return capLabel(label)
    val parts = listOf(words.first().take(SUBTITLE_WORD_CHARS)) + words.drop(1) +
        listOfNotNull(forcedShort.takeIf { label.contains(mark) })
    return capLabel(parts.joinToString(" "))
}

/** Quality button label (W4.7.3): the automatic word or the video class as is. */
internal fun shortQualityLabel(label: String): String = capLabel(label)

private const val SECONDS_PER_HOUR = 3600
private const val SECONDS_PER_MINUTE = 60
private const val MS_PER_SECOND = 1000L
private const val EPISODE_SEPARATOR = " \u00b7 "

/**
 * Remaining time (W4.7.2): "-h:mm:ss" under an hour "-m:ss", position cut to whole seconds.
 * Blank while the duration is unknown or shorter than the position.
 */
internal fun remainingTime(positionMs: Long, durationMs: Long): String {
    if (durationMs <= 0 || positionMs < 0) return ""
    val seconds = ((durationMs - positionMs).coerceAtLeast(0) / MS_PER_SECOND).toInt()
    val hours = seconds / SECONDS_PER_HOUR
    val minutes = seconds % SECONDS_PER_HOUR / SECONDS_PER_MINUTE
    val rest = seconds % SECONDS_PER_MINUTE
    return if (hours > 0) {
        String.format(Locale.US, "-%d:%02d:%02d", hours, minutes, rest)
    } else {
        String.format(Locale.US, "-%d:%02d", minutes, rest)
    }
}

/** The can animates only while it is up: buffering before the first picture, the activity started. */
internal fun loaderRuns(playbackState: Int, started: Boolean, playbackStarted: Boolean): Boolean =
    started && !playbackStarted && playbackState == androidx.media3.common.Player.STATE_BUFFERING

/** What the loader shows; [RING_PENDING] shows nothing until the ring is due. */
internal enum class LoaderFace { NONE, CAN, RING_PENDING, RING }

/**
 * The next face for a buffering request of Media3 or for the end of the ring delay ([delayOver]). The can
 * shows only before the first picture of a media (W4.7.10), a later wait brings the ring (W4.7.14).
 * [face] is what the loader does now.
 */
internal fun loaderStep(buffering: Boolean, face: LoaderFace, playbackStarted: Boolean, delayOver: Boolean = false): LoaderFace =
    when {
        !buffering -> LoaderFace.NONE
        !playbackStarted -> LoaderFace.CAN
        delayOver || face == LoaderFace.RING -> LoaderFace.RING
        else -> LoaderFace.RING_PENDING
    }

/** Shown on a track button while the tracks are not known, and while the duration is not known. */
internal const val NO_TRACK_LABEL = "\u2014"
internal const val NO_TIME_LABEL = "--:--"

/** Label of a track button: [NO_TRACK_LABEL] while [tracksKnown] is false or the label is blank. */
internal fun trackButtonLabel(tracksKnown: Boolean, label: String): String =
    if (!tracksKnown || label.isBlank()) NO_TRACK_LABEL else label

/** Remaining time or [NO_TIME_LABEL] while the duration is unknown. */
internal fun remainingTimeLabel(positionMs: Long, durationMs: Long): String =
    remainingTime(positionMs, durationMs).ifEmpty { NO_TIME_LABEL }

/**
 * Episode line under the title (W4.7.1): "[label] · [name]", [label] built from season and episode number.
 * Null for a film (no season) or when the numbers are missing.
 */
internal fun episodeLine(season: Int?, number: Int?, name: String?, label: (Int, Int) -> String): String? {
    if (season == null || number == null) return null
    val head = label(season, number)
    val tail = name?.takeIf { it.isNotBlank() } ?: return head
    return head + EPISODE_SEPARATOR + tail
}

/** What BACK does (W4.7.7). */
internal enum class BackAction { HIDE_ALL, FINISH }

/** Anything visible (panel, controller, notice): hide all and keep playing. Nothing visible: leave the player. */
internal fun backAction(panelVisible: Boolean, controllerVisible: Boolean, noticeVisible: Boolean): BackAction =
    if (panelVisible || controllerVisible || noticeVisible) BackAction.HIDE_ALL else BackAction.FINISH
