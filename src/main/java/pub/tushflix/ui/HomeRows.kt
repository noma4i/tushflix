package pub.tushflix.ui

import java.util.Locale
import pub.tushflix.model.Item

/** Fixed top-to-bottom order of the main screen rows. */
val ROW_TYPES = listOf("movie", "serial", "3D", "concert", "documovie", "docuserial", "tvshow")

/** A shortcut row: `items/<shortcut>?type=<type>`, stored under the list key `shortcut:<shortcut>:<type>`. */
data class ShortcutRow(val shortcut: String, val type: String) {
    val key: String = "shortcut:$shortcut:$type"
}

/** Shortcut rows above the type rows, spec 09 P9.1. */
val SHORTCUT_ROWS = listOf(
    ShortcutRow("popular", "movie"),
    ShortcutRow("fresh", "movie"),
    ShortcutRow("hot", "serial"),
)

/** List key of the type row of [type]. */
fun homeKey(type: String): String = "home:$type"

/** List keys of all rows in screen order: shortcut rows, then one row per type. */
val ROW_KEYS: List<String> = SHORTCUT_ROWS.map { it.key } + ROW_TYPES.map(::homeKey)

/**
 * Index where the row of [key] goes, given the keys already shown ([loaded], in screen order).
 * Rows deliver in any order; the result keeps [ROW_KEYS] order.
 */
fun rowInsertIndex(loaded: List<String>, key: String): Int {
    val rank = ROW_KEYS.indexOf(key)
    return loaded.count { ROW_KEYS.indexOf(it) < rank }
}

/** Marks a placeholder card: [PosterCardPresenter] draws the card background and nothing else. */
object PlaceholderCard

/** Placeholder cards in the row shown while no list is stored, spec 08 L3.1. */
const val PLACEHOLDER_CARDS = 7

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

internal fun oneDecimal(value: Double): String = String.format(Locale.US, "%.1f", value)
