package pub.tushflix.ui

import java.util.TimeZone
import pub.tushflix.R

/**
 * Tabs of the History screen in display order (spec 07-ui-redesign W5.8). [kind] is the API item
 * type a tab shows; null for the two "all" tabs.
 */
enum class HistoryTab(val labelRes: Int, val kind: String?) {
    ALL_MOVIES(R.string.history_tab_all_movies, null),
    ALL_EPISODES(R.string.history_tab_all_episodes, null),
    MOVIES(R.string.nav_movies, "movie"),
    SERIALS(R.string.nav_serials, "serial"),
    THREE_D(R.string.history_tab_3d, "3D"),
    CONCERTS(R.string.nav_concerts, "concert"),
    DOCUMOVIES(R.string.nav_documovies, "documovie"),
    DOCUSERIALS(R.string.nav_docuserials, "docuserial"),
    TVSHOWS(R.string.nav_tvshows, "tvshow"),
}

/** The fields of a stored history row that the tabs read. */
class HistoryFields<R>(
    val apiId: (R) -> Long,
    val mediaId: (R) -> Long,
    val itemType: (R) -> String?,
    val lastSeen: (R) -> Long,
)

/** One cell of the History grid: a day header or a card. */
sealed interface HistoryCell<out R> {
    /** [day] is the local day number of the cards below it, [text] its readable date. */
    data class Header(val day: Long, val text: String) : HistoryCell<Nothing>
    data class Card<R>(val row: R) : HistoryCell<R>
}

/**
 * The rows one tab shows, newest view first. "All episodes" keeps every row; the other tabs keep the
 * newest row of each item, and a type tab keeps only the items of its type.
 */
fun <R> historyRows(rows: List<R>, tab: HistoryTab, fields: HistoryFields<R>): List<R> {
    val sorted = rows.sortedByDescending(fields.lastSeen)
    return when {
        tab == HistoryTab.ALL_EPISODES -> sorted
        tab.kind == null -> sorted.distinctBy(fields.apiId)
        else -> sorted.filter { fields.itemType(it) == tab.kind }.distinctBy(fields.apiId)
    }
}

/** Identity of a card inside one tab: the media of an episode card, the item of any other card. */
fun <R> historyRowKey(row: R, tab: HistoryTab, fields: HistoryFields<R>): Long =
    if (tab == HistoryTab.ALL_EPISODES) fields.mediaId(row) else fields.apiId(row)

/**
 * Cells for [ordered] rows: a [HistoryCell.Header] before the first card of each local day of
 * [zone]; [dateText] turns the lastSeen (epoch seconds) of that card into the header text.
 */
fun <R> historyCells(
    ordered: List<R>,
    fields: HistoryFields<R>,
    zone: TimeZone,
    dateText: (Long) -> String,
): List<HistoryCell<R>> {
    val cells = ArrayList<HistoryCell<R>>(ordered.size + 8)
    var lastDay: Long? = null
    for (row in ordered) {
        val seen = fields.lastSeen(row)
        val day = localDay(seen, zone)
        if (day != lastDay) {
            cells += HistoryCell.Header(day, dateText(seen))
            lastDay = day
        }
        cells += HistoryCell.Card(row)
    }
    return cells
}

/** Header and card cells of [tab] for the stored [rows]. */
fun <R> historyCards(
    rows: List<R>,
    tab: HistoryTab,
    fields: HistoryFields<R>,
    zone: TimeZone,
    dateText: (Long) -> String,
): List<HistoryCell<R>> = historyCells(historyRows(rows, tab, fields), fields, zone, dateText)

/** Days since 1970-01-01 of [epochSeconds] on the clock of [zone]. */
internal fun localDay(epochSeconds: Long, zone: TimeZone): Long {
    val ms = epochSeconds * 1000L
    return Math.floorDiv(ms + zone.getOffset(ms), 86_400_000L)
}
