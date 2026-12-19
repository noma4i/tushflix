package pub.tushflix.tvhome

import pub.tushflix.model.HistoryEntry
import pub.tushflix.model.Item

const val WATCH_NEXT_MAX = 10
const val FRESH_MAX = 20

/** Watch Next entry kind: resume an unfinished title or announce new episodes. */
enum class WatchNextKind { CONTINUE, NEW }

/** One Watch Next row, already filtered and ordered. Times are in milliseconds. */
data class WatchNextEntry(
    val itemId: Int,
    val title: String,
    val kind: WatchNextKind,
    val positionMs: Long,
    val durationMs: Long,
    val newEpisodes: Int,
    val posterUrl: String?,
    val posterIsWide: Boolean,
)

/**
 * History entries (API order is newest first) with time > 0 that are not finished,
 * then serials with new episodes. Dedupe by item id keeps the first occurrence,
 * so a title in history stays CONTINUE. At most [max] entries.
 */
fun selectWatchNext(
    history: List<HistoryEntry>,
    watching: List<Item>,
    max: Int = WATCH_NEXT_MAX,
): List<WatchNextEntry> {
    val resumed = history.mapNotNull { entry ->
        val item = entry.item ?: return@mapNotNull null
        val id = item.id ?: 0
        val time = entry.time ?: 0
        if (id <= 0 || time <= 0 || entry.deleted == true || item.finished == true) {
            return@mapNotNull null
        }
        val durationSec = entry.media?.duration?.takeIf { it > 0 } ?: (item.duration?.total ?: 0).toLong()
        val poster = poster(item.posters?.wide, item.posters?.big)
        WatchNextEntry(
            itemId = id,
            title = item.title.orEmpty(),
            kind = WatchNextKind.CONTINUE,
            positionMs = time * 1000L,
            durationMs = durationSec * 1000L,
            newEpisodes = 0,
            posterUrl = poster?.first,
            posterIsWide = poster?.second ?: false,
        )
    }
    val announced = watching.mapNotNull { item ->
        val id = item.id ?: 0
        val fresh = item.newItem ?: 0
        if (id <= 0 || fresh <= 0) return@mapNotNull null
        val poster = poster(item.posters?.wide, item.posters?.big)
        WatchNextEntry(
            itemId = id,
            title = item.title.orEmpty(),
            kind = WatchNextKind.NEW,
            positionMs = 0L,
            durationMs = 0L,
            newEpisodes = fresh,
            posterUrl = poster?.first,
            posterIsWide = poster?.second ?: false,
        )
    }
    return (resumed + announced).distinctBy { it.itemId }.take(max)
}

/** Fresh movies for the preview channel: valid ids only, first [max]. */
fun selectFresh(items: List<Item>, max: Int = FRESH_MAX): List<Item> =
    items.filter { (it.id ?: 0) > 0 }.distinctBy { it.id }.take(max)

/** Wide poster when present, else big. Second value tells whether the poster is wide. */
private fun poster(wide: String?, big: String?): Pair<String, Boolean>? = when {
    !wide.isNullOrBlank() -> wide to true
    !big.isNullOrBlank() -> big to false
    else -> null
}
