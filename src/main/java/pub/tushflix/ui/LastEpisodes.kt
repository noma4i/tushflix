package pub.tushflix.ui

import java.util.Calendar
import java.util.TimeZone
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import pub.tushflix.model.Item

/** The episode a list row shows. */
data class LastEpisode(val season: Int, val number: Int, val title: String)

/** What is known about a stored item: [episode] null = the item has no episode. */
data class EpisodeCell(val episode: LastEpisode?)

/** Last episode of the last season of [item] (spec 08-local-first L6.12a); null when there is none. */
fun lastEpisode(item: Item): LastEpisode? {
    val season = item.seasons.orEmpty().maxByOrNull { it.number ?: 0 } ?: return null
    val episode = season.episodes.orEmpty().maxByOrNull { it.number ?: 0 } ?: return null
    return LastEpisode(season.number ?: 0, episode.number ?: 0, episode.title.orEmpty())
}

/** "sNNeMM" of [episode]. */
fun episodeCode(episode: LastEpisode): String = "s%02de%02d".format(episode.season, episode.number)

/** "d MMM, HH:mm" of [updatedAt] (unix seconds) in [zone]; "" without a time. */
fun updateDateText(updatedAt: Int?, zone: TimeZone, shortMonths: List<String>): String {
    if (updatedAt == null || updatedAt <= 0) return ""
    val cal = Calendar.getInstance(zone).apply { timeInMillis = updatedAt * 1000L }
    val time = "%02d:%02d".format(cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE))
    return "${shortDate(cal, shortMonths)}, $time"
}

/** Rows that load their episode: the visible ones [first]..[last] and one screen ahead. */
fun episodeWindow(first: Int, last: Int, count: Int): IntRange {
    if (first < 0 || last < first) return IntRange.EMPTY
    return first..minOf(count - 1, last + (last - first + 1))
}

/**
 * Loads the last episode of the items of the current window ([show]). Per item: [watch] reports the
 * stored row and every change of it until the item leaves the window; [sync] refreshes the row, at
 * most [MAX_IN_FLIGHT] at a time. An item that leaves the window before its turn is not fetched. A
 * running fetch is not aborted (other screens may join it) and holds its slot until it ends.
 * All calls run on the thread of [scope].
 */
class EpisodeLoader(
    private val scope: CoroutineScope,
    private val watch: suspend CoroutineScope.(Int, (EpisodeCell) -> Unit) -> Unit,
    private val sync: suspend (Int) -> Unit,
    private val onChanged: (Int) -> Unit,
) {
    private val permits = Semaphore(MAX_IN_FLIGHT)
    private val jobs = HashMap<Int, Job>()

    /** Recently read cells, so a row that scrolls back shows its episode at once. */
    private val cells = object : LinkedHashMap<Int, EpisodeCell>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, EpisodeCell>): Boolean = size > MAX_CELLS
    }

    /** Null = not read yet. */
    fun cell(id: Int): EpisodeCell? = cells[id]

    /** Makes [ids] the window: starts the new ones and cancels the rest. An empty list stops all. */
    fun show(ids: List<Int>) {
        val wanted = ids.toHashSet()
        val left = jobs.keys.filter { it !in wanted }
        left.forEach { jobs.remove(it)?.cancel() }
        ids.forEach { id -> if (id !in jobs) jobs[id] = start(id) }
    }

    private fun start(id: Int): Job = scope.launch {
        launch {
            watch(id) { cell ->
                if (cells.put(id, cell) != cell) onChanged(id)
            }
        }
        permits.withPermit { withContext(NonCancellable) { sync(id) } }
    }

    private companion object {
        const val MAX_IN_FLIGHT = 4
        const val MAX_CELLS = 100
    }
}
