package pub.tushflix.ui

import java.util.Locale
import pub.tushflix.model.Item

/** Fixed top-to-bottom order of the main screen rows. */
val ROW_TYPES = listOf("movie", "serial", "3D", "concert", "documovie", "docuserial", "tvshow")

/**
 * Index where a row of [type] goes, given the row types already shown ([loaded], in screen order).
 * Rows load in parallel and finish in any order; the result keeps [ROW_TYPES] order.
 */
fun rowInsertIndex(loaded: List<String>, type: String): Int {
    val rank = ROW_TYPES.indexOf(type)
    return loaded.count { ROW_TYPES.indexOf(it) < rank }
}

private const val META_SEPARATOR = "  \u00b7  "
private const val META_GENRES = 3

/** Hero meta line: year, KP, IMDB, first 3 genres. Null, blank and 0 values are skipped. */
fun heroMetaLine(item: Item): String {
    val parts = mutableListOf<String>()
    item.year?.takeIf { it > 0 }?.let { parts += it.toString() }
    item.kinopoiskRating?.takeIf { it > 0.0 }?.let { parts += "KP " + oneDecimal(it) }
    item.imdbRating?.takeIf { it > 0.0 }?.let { parts += "IMDB " + oneDecimal(it) }
    item.genres.orEmpty()
        .mapNotNull { it.title?.trim()?.takeIf(String::isNotEmpty) }
        .take(META_GENRES)
        .forEach { parts += it }
    return parts.joinToString(META_SEPARATOR)
}

private const val TITLE_SEPARATOR = " / "

/** Splits a kino.pub title "Local / Original" at the first separator: (local, original or null). */
fun splitTitle(title: String?): Pair<String, String?> {
    if (title == null) return "" to null
    val cut = title.indexOf(TITLE_SEPARATOR)
    if (cut < 0) return title to null
    val original = title.substring(cut + TITLE_SEPARATOR.length)
    return title.substring(0, cut) to original.takeIf { it.isNotBlank() }
}

private fun oneDecimal(value: Double): String = String.format(Locale.US, "%.1f", value)
