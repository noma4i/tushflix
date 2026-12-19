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

/** What BACK does (W4.7.7). */
internal enum class BackAction { HIDE_ALL, FINISH }

/** Anything visible (panel, controller, notice): hide all and keep playing. Nothing visible: leave the player. */
internal fun backAction(panelVisible: Boolean, controllerVisible: Boolean, noticeVisible: Boolean): BackAction =
    if (panelVisible || controllerVisible || noticeVisible) BackAction.HIDE_ALL else BackAction.FINISH
