package pub.tushflix.tvhome

import pub.tushflix.R
import pub.tushflix.data.HiddenContent
import pub.tushflix.data.isStale
import pub.tushflix.model.Item
import java.security.MessageDigest

/** Pure rules of the TV home screen, spec 09 P4. Times are in milliseconds unless the name says else. */

const val PLAY_NEXT_MAX = 10
const val CHANNEL_MAX = 20
const val TRAILER_PROGRAMS = 10
const val REMOVED_MAX = 200

/** The trailer URL carries a token of about 24 h: only a detail younger than this is used. */
const val TRAILER_DETAIL_MAX_AGE_MS = 12 * 60 * 60_000L

private const val STARTED_SEC = 120L
private const val STARTED_PERCENT = 3L
private const val EPISODE_LEFT_SEC = 180L
private const val FILM_LEFT_PERCENT = 5L

private val SERIAL_TYPES = setOf("serial", "docuserial", "tvshow")

fun isSerialType(type: String?): Boolean = type in SERIAL_TYPES

/** One stored history row; [timeSec] is the saved position, [lastSeenSec] the moment of the view. */
data class ViewRow(
    val itemId: Int,
    val title: String,
    val mediaId: Int,
    val season: Int,
    val episode: Int,
    val timeSec: Long,
    val durationSec: Long,
    val finished: Boolean,
    val lastSeenSec: Long,
) {
    val isEpisode: Boolean get() = season > 0
}

fun isStarted(row: ViewRow): Boolean =
    row.timeSec > STARTED_SEC ||
        (!row.isEpisode && row.durationSec > 0 && row.timeSec * 100 > row.durationSec * STARTED_PERCENT)

fun isFinished(row: ViewRow): Boolean = when {
    row.finished -> true
    row.durationSec <= 0 -> false
    row.isEpisode -> row.durationSec - row.timeSec < EPISODE_LEFT_SEC
    else -> (row.durationSec - row.timeSec) * 100 < row.durationSec * FILM_LEFT_PERCENT
}

/** A subscribed serial with [newCount] unwatched episodes; [updatedAtMs] 0 = the list has no time. */
data class SerialNews(val itemId: Int, val title: String, val newCount: Int, val updatedAtMs: Long)

/** The `new` counter of one serial and the moment it last grew. */
data class NewCount(val count: Int, val grownAtMs: Long)

/** A counter that grew gets [now]; a counter seen for the first time takes the item update time if known. */
fun trackNewCounts(stored: Map<Int, NewCount>, serials: List<SerialNews>, now: Long): Map<Int, NewCount> =
    serials.filter { it.newCount > 0 }.associate { serial ->
        val before = stored[serial.itemId]
        val grownAt = when {
            before == null -> serial.updatedAtMs.takeIf { it in 1..now } ?: now
            serial.newCount > before.count -> now
            else -> before.grownAtMs
        }
        serial.itemId to NewCount(serial.newCount, grownAt)
    }

enum class NextKind { CONTINUE, NEW }

/** One Play Next entry; [view] is set for CONTINUE, [newCount] for NEW. */
data class NextEntry(
    val itemId: Int,
    val title: String,
    val kind: NextKind,
    val engagedAtMs: Long,
    val view: ViewRow? = null,
    val newCount: Int = 0,
)

/**
 * 1 entry per title: the newest view decides CONTINUE, else a serial with new episodes is NEW.
 * A removed item returns only after a view newer than the removal. Newest engagement first.
 */
fun selectPlayNext(
    history: List<ViewRow>,
    serials: List<SerialNews>,
    newCounts: Map<Int, NewCount>,
    removed: Map<Int, Long>,
    max: Int = PLAY_NEXT_MAX,
): List<NextEntry> {
    val latest = history.filter { it.itemId > 0 }
        .groupBy { it.itemId }
        .mapValues { (_, rows) -> rows.maxBy { it.lastSeenSec } }
    val continues = latest.values
        .filter { isStarted(it) && !isFinished(it) }
        .map { NextEntry(it.itemId, it.title, NextKind.CONTINUE, it.lastSeenSec * 1000, view = it) }
    val continued = continues.map { it.itemId }.toSet()
    val announced = serials
        .filter { it.itemId > 0 && it.newCount > 0 && it.itemId !in continued }
        .distinctBy { it.itemId }
        .mapNotNull { serial ->
            val count = newCounts[serial.itemId] ?: return@mapNotNull null
            NextEntry(serial.itemId, serial.title, NextKind.NEW, count.grownAtMs, newCount = serial.newCount)
        }
    return (continues + announced)
        .filter { entry ->
            val removedAt = removed[entry.itemId] ?: return@filter true
            (latest[entry.itemId]?.lastSeenSec ?: 0L) * 1000 > removedAt
        }
        .sortedByDescending { it.engagedAtMs }
        .take(max)
}

/** The preview channels in creation order; [NEW] is the default one. */
enum class HomeChannel(val key: String, val nameRes: Int) {
    NEW("new", R.string.tvhome_channel_new),
    EPISODES("episodes", R.string.tvhome_channel_episodes),
    HOT("hot", R.string.tvhome_channel_hot),
    FRESH("fresh", R.string.tvhome_channel_fresh),
}

/** One by one from both lists, the rest of the longer list follows. */
fun <T> interleave(first: List<T>, second: List<T>): List<T> = buildList {
    for (i in 0 until maxOf(first.size, second.size)) {
        first.getOrNull(i)?.let(::add)
        second.getOrNull(i)?.let(::add)
    }
}

/**
 * The items a channel is filled from: its [lists] one by one, without the hidden ones (L7.4), so
 * [channelItems] still finds up to its maximum.
 */
fun channelCandidates(lists: List<List<Item>>, hidden: HiddenContent): List<Item> =
    lists.reduce { first, second -> interleave(first, second) }.filterNot(hidden::hides)

/** Valid and not removed items, each id once, first [CHANNEL_MAX]. */
fun channelItems(items: List<Item>, removed: Set<Int>): List<Item> =
    items.filter { (it.id ?: 0) > 0 && it.id !in removed }.distinctBy { it.id }.take(CHANNEL_MAX)

/** Removals in removal order, at most [REMOVED_MAX]; the oldest leave first. */
fun addRemoved(removed: Map<Int, Long>, itemId: Int, now: Long): Map<Int, Long> =
    LinkedHashMap(removed).apply {
        remove(itemId)
        put(itemId, now)
        while (size > REMOVED_MAX) remove(keys.first())
    }

/** The trailer URL of a stored detail fetched at [fetchedAtMs], null when too old or blank. */
fun trailerUrl(url: String?, fetchedAtMs: Long?, now: Long): String? =
    url?.takeIf { it.isNotBlank() && fetchedAtMs != null && now - fetchedAtMs in 0 until TRAILER_DETAIL_MAX_AGE_MS }

/** Kinopoisk rating, else IMDb (both 0-10), as 0-5 stars; null without a rating. */
fun stars(kinopoisk: Double?, imdb: Double?): String? {
    val rating = kinopoisk?.takeIf { it > 0.0 } ?: imdb?.takeIf { it > 0.0 } ?: return null
    return String.format(java.util.Locale.US, "%.1f", (rating / 2).coerceAtMost(5.0))
}

fun wideArt(itemId: Int, wide: String?): String =
    wide?.takeIf { it.isNotBlank() } ?: "https://m.staticpop.net/poster/item/wide/$itemId.jpg"

/** The values of one Play Next row. */
data class NextRow(
    val itemId: Int,
    val kind: NextKind,
    val title: String,
    val art: String,
    val engagedAtMs: Long,
    val isEpisode: Boolean = false,
    val season: Int = 0,
    val episode: Int = 0,
    val episodeTitle: String? = null,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val newCount: Int = 0,
    val mediaId: Int = 0,
)

/** The values of one channel program. */
data class CardRow(
    val itemId: Int,
    val isSeries: Boolean,
    val title: String,
    val plot: String?,
    val genres: String?,
    val year: Int,
    val durationMs: Long,
    val stars: String?,
    val art: String,
    val trailer: String?,
    val weight: Int,
)

/** Hash of the values of a row, stored in the provider so an equal row is not written again. */
fun rowHash(row: Any): String =
    MessageDigest.getInstance("SHA-1").digest(row.toString().toByteArray()).joinToString("") { "%02x".format(it) }

/** A program of this app in the provider; [keep] = never deleted for being unwanted. */
data class StoredProgram(val programId: Long, val itemId: Int, val hash: String?, val keep: Boolean = false)

data class RowPlan<T>(val delete: List<Long>, val insert: List<T>, val update: List<Pair<Long, T>>)

/** Writes that turn [stored] into [wanted]; rows with an equal hash are left alone, no delete-all. */
fun <T : Any> planRows(stored: List<StoredProgram>, wanted: List<T>, itemId: (T) -> Int): RowPlan<T> {
    val byItem = stored.groupBy { it.itemId }
    val wantedIds = wanted.map(itemId).toSet()
    val delete = byItem.flatMap { (id, rows) ->
        val extra = rows.drop(1)
        val gone = rows.take(1).filter { id !in wantedIds && !it.keep }
        (extra + gone).map { it.programId }
    }
    val insert = wanted.filter { itemId(it) !in byItem }
    val update = wanted.mapNotNull { row ->
        val current = byItem[itemId(row)]?.first() ?: return@mapNotNull null
        (current.programId to row).takeIf { current.hash != rowHash(row) }
    }
    return RowPlan(delete, insert, update)
}

/** Whether a foreground start requests the system to show a channel. */
enum class Ask { NONE, REQUEST }

/**
 * The foreground visibility decision, spec 09 P4.4. A channel seen visible once is never asked again.
 * The default channel is requested until then. The others are requested once on a device without the
 * system dialog; with the dialog only the settings ask, so a start never opens it.
 */
fun visibilityAsk(
    isDefault: Boolean,
    hasDialog: Boolean,
    browsable: Boolean,
    seenVisible: Boolean,
    asked: Boolean,
): Ask = when {
    browsable || seenVisible -> Ask.NONE
    isDefault -> Ask.REQUEST
    asked || hasDialog -> Ask.NONE
    else -> Ask.REQUEST
}

/** Minimum gap between two one-time detail jobs. */
const val DETAILS_ONCE_GAP_MS = 60 * 60_000L

/**
 * Whether leaving the app starts the one-time detail job, spec 09 P4.3: signed in, the last start at
 * least 1 h ago, and a trailer program without a detail ([fetchedAt] null) or with one older than [maxAgeMs].
 */
fun detailsJobNeeded(
    signedIn: Boolean,
    fetchedAt: List<Long?>,
    lastStartAt: Long?,
    now: Long,
    maxAgeMs: Long,
): Boolean =
    signedIn && shouldSyncNow(lastStartAt, now, DETAILS_ONCE_GAP_MS) && fetchedAt.any { isStale(it, now, maxAgeMs) }

/** Minimum gap between two syncs started by the player stop trigger. */
const val SYNC_DEBOUNCE_MS = 30_000L

/** True when no sync ran yet, the clock went back, or the last one ran at least [gapMs] ago. */
fun shouldSyncNow(lastRunAt: Long?, now: Long, gapMs: Long = SYNC_DEBOUNCE_MS): Boolean =
    lastRunAt == null || now < lastRunAt || now - lastRunAt >= gapMs
