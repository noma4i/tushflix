package pub.tushflix.ui

import java.util.Calendar
import java.util.TimeZone
import pub.tushflix.R

/**
 * Tabs of the History screen in display order (spec 07-ui-redesign W5.8). [kind] is the API item
 * type a tab shows; null for the "all" tab. The first [ALWAYS_VISIBLE] tabs always show.
 */
enum class HistoryTab(val labelRes: Int, val kind: String?) {
    ALL(R.string.history_tab_all, null),
    MOVIES(R.string.nav_movies, "movie"),
    SERIALS(R.string.nav_serials, "serial"),
    THREE_D(R.string.history_tab_3d, "3D"),
    CONCERTS(R.string.nav_concerts, "concert"),
    DOCUMOVIES(R.string.nav_documovies, "documovie"),
    DOCUSERIALS(R.string.nav_docuserials, "docuserial"),
    TVSHOWS(R.string.nav_tvshows, "tvshow"),
    ;

    companion object {
        const val ALWAYS_VISIBLE = 3
    }
}

/** The fields of a stored history row that the tabs read. */
class HistoryFields<R>(
    val apiId: (R) -> Long,
    val itemType: (R) -> String?,
    val lastSeen: (R) -> Long,
)

/** The tabs to show: the first [HistoryTab.ALWAYS_VISIBLE], then each tab whose type has a stored row. */
fun <R> visibleTabs(rows: List<R>, fields: HistoryFields<R>): List<HistoryTab> {
    val types = rows.mapTo(HashSet(), fields.itemType)
    return HistoryTab.entries.filterIndexed { index, tab -> index < HistoryTab.ALWAYS_VISIBLE || tab.kind in types }
}

/** The cards one tab shows: the newest row of each item, newest first; a type tab keeps only its type. */
fun <R> historyRows(rows: List<R>, tab: HistoryTab, fields: HistoryFields<R>): List<R> {
    val sorted = rows.sortedByDescending(fields.lastSeen)
    val kind = tab.kind ?: return sorted.distinctBy(fields.apiId)
    return sorted.filter { fields.itemType(it) == kind }.distinctBy(fields.apiId)
}

/**
 * Meta line of a history card, joined by a middle dot: "d MMM" and "s%02de%02d" for an episode row
 * (season > 0), else "d MMM" and the year ("d MMM" alone without a year). [shortMonths] holds the
 * 12 short month names.
 */
fun historyCardMeta(
    lastSeen: Long,
    zone: TimeZone,
    shortMonths: List<String>,
    season: Int,
    episode: Int,
    year: Int?,
): String {
    val cal = Calendar.getInstance(zone).apply { timeInMillis = lastSeen * 1000L }
    val date = shortDate(cal, shortMonths)
    val tail = when {
        season > 0 -> "s%02de%02d".format(season, episode)
        year != null && year > 0 -> year.toString()
        else -> return date
    }
    return "$date \u00b7 $tail"
}

/** "d MMM" of the day of [cal]; [shortMonths] holds the 12 short month names. */
fun shortDate(cal: Calendar, shortMonths: List<String>): String =
    "${cal.get(Calendar.DAY_OF_MONTH)} ${shortMonths[cal.get(Calendar.MONTH)]}"
