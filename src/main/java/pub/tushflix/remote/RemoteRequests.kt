package pub.tushflix.remote

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.JsonElement
import pub.tushflix.model.Item
import pub.tushflix.model.MediaItem
import pub.tushflix.model.Posters
import pub.tushflix.ui.BadgeMark
import pub.tushflix.ui.SERIAL_TYPES
import pub.tushflix.ui.isWatched
import pub.tushflix.ui.oneDecimal
import pub.tushflix.ui.pickMedia
import pub.tushflix.ui.qualityBadge
import pub.tushflix.ui.splitTitle
import java.util.concurrent.atomic.AtomicInteger

/** What the TV can tell a phone. Items carry stream URLs: only the mapping below leaves the TV. */
interface RemoteData {
    /** Page [page] (from 1) of `popular|fresh|hot|watching|history|folder:<id>`; null = unknown source. */
    suspend fun list(src: String, page: Int): ItemPage?
    suspend fun search(query: String, page: Int): ItemPage
    suspend fun folders(): List<FolderCard>
    suspend fun item(id: Int): Item

    /** Starts the player; false when no screen can start it. */
    suspend fun play(id: Int, videoId: Int): Boolean
}

sealed interface Answer {
    data class Ok(val data: JsonElement?) : Answer
    data class Err(val code: String) : Answer
}

private const val MAX_PARALLEL = 4
private const val MAX_PENDING = 16
private const val TIMEOUT_MS = 30_000L
private const val MAX_PAGE = 200
private const val MAX_QUERY = 100
private const val MAX_PLOT = 4_000
private const val MAX_TITLE = 200
private const val SHORT_TITLE = 40

/** Plaintext budget of one answer: its box in base64 plus the frame stays under the 64 KB of the server. */
internal const val MAX_ANSWER_BYTES = 47_000

private val BAD_REQUEST = Answer.Err("bad_request")
private val NOT_FOUND = Answer.Err("not_found")
private val FAILED = Answer.Err("failed")

/** Answers the requests of spec 12 P5: [MAX_PARALLEL] at a time, [TIMEOUT_MS] each, [MAX_PENDING] waiting. */
class RemoteRequests(private val data: RemoteData) {

    private val running = Semaphore(MAX_PARALLEL)
    private val pending = AtomicInteger()

    suspend fun answer(message: PhoneMessage): Answer {
        if (pending.incrementAndGet() > MAX_PENDING) {
            pending.decrementAndGet()
            return FAILED
        }
        return try {
            withTimeout(TIMEOUT_MS) { running.withPermit { handle(message) } }
        } catch (_: TimeoutCancellationException) {
            Answer.Err("timeout")
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            FAILED
        } finally {
            pending.decrementAndGet()
        }
    }

    private suspend fun handle(message: PhoneMessage): Answer {
        val page = (message.page ?: 1).coerceIn(1, MAX_PAGE)
        val id = message.id?.takeIf { it > 0 }
        return when (message.m) {
            "list" -> message.src?.let { data.list(it, page) }?.let(::items) ?: BAD_REQUEST
            "search" -> {
                val query = message.q?.trim()?.take(MAX_QUERY).orEmpty()
                if (query.isEmpty()) BAD_REQUEST else items(data.search(query, page))
            }
            "bookmarks" -> folders()
            "item" -> if (id == null) BAD_REQUEST else item(id)
            "season" -> {
                val number = message.season
                if (id == null || number == null) BAD_REQUEST else season(id, number)
            }
            "play" -> when {
                id == null -> BAD_REQUEST
                data.play(id, message.v ?: 0) -> Answer.Ok(null)
                else -> FAILED
            }
            else -> BAD_REQUEST
        }
    }

    private fun items(page: ItemPage): Answer = fit(ItemPage.serializer(), page) { current ->
        current.items.takeIf { it.isNotEmpty() }?.let { ItemPage(it.dropLast(1), more = true) }
    }

    private suspend fun folders(): Answer {
        val all = Folders(data.folders().map { it.copy(t = it.t.cut(MAX_TITLE)) })
        return fit(Folders.serializer(), all) { current ->
            current.folders.takeIf { it.isNotEmpty() }?.let { Folders(it.dropLast(1)) }
        }
    }

    private suspend fun item(id: Int): Answer =
        Answer.Ok(RemoteJson.encodeToJsonElement(ItemInfo.serializer(), itemInfo(data.item(id))))

    private suspend fun season(id: Int, number: Int): Answer {
        val season = data.item(id).seasons.orEmpty().firstOrNull { it.number == number } ?: return NOT_FOUND
        val episodes = Episodes(
            season.episodes.orEmpty().map {
                EpisodeCard(it.id ?: 0, it.number ?: 0, it.title.cut(MAX_TITLE), it.isWatched())
            },
        )
        // A long season: titles get short before any episode drops.
        return fit(Episodes.serializer(), episodes) { current ->
            when {
                current.eps.any { (it.t?.length ?: 0) > SHORT_TITLE } ->
                    Episodes(current.eps.map { it.copy(t = it.t.cut(SHORT_TITLE)) })
                current.eps.isNotEmpty() -> Episodes(current.eps.dropLast(1))
                else -> null
            }
        }
    }

    /** Encodes [value]; while it is over the budget, takes the smaller value [shrink] gives. */
    private fun <T> fit(serializer: KSerializer<T>, value: T, shrink: (T) -> T?): Answer {
        var current = value
        while (RemoteJson.encodeToString(serializer, current).encodeToByteArray().size > MAX_ANSWER_BYTES) {
            current = shrink(current) ?: return FAILED
        }
        return Answer.Ok(RemoteJson.encodeToJsonElement(serializer, current))
    }
}

/** At most [max] characters; a blank text is no value. */
private fun String?.cut(max: Int): String? = this?.take(max)?.takeIf { it.isNotBlank() }

/** Poster link for the phone: only https leaves the TV. */
internal fun posterUrl(posters: Posters?): String? =
    listOf(posters?.medium, posters?.big, posters?.small).firstOrNull { it?.startsWith("https://") == true }

internal fun itemCard(item: Item, sub: String? = null): ItemCard {
    val (local, original) = splitTitle(item.title)
    return ItemCard(
        id = item.id ?: 0,
        t = local.cut(MAX_TITLE),
        o = original.cut(MAX_TITLE),
        y = item.year?.takeIf { it > 0 },
        p = posterUrl(item.posters),
        serial = item.type in SERIAL_TYPES,
        sub = sub,
    )
}

private fun MediaItem.started(): Boolean = isWatched() || (watching?.time ?: 0) > 0

/** What the Play button would start, only when something of the item was watched. */
private fun resume(item: Item): Resume? {
    val watched = item.videos.orEmpty().any { it.started() } ||
        item.seasons.orEmpty().any { season -> season.episodes.orEmpty().any { it.started() } }
    if (!watched) return null
    val picked = pickMedia(item, 0)
    val media = picked.media ?: return null
    return Resume(season = picked.season?.number, n = picked.season?.let { media.number }, v = media.id ?: 0)
}

internal fun itemInfo(item: Item): ItemInfo {
    val card = itemCard(item)
    return ItemInfo(
        id = card.id,
        t = card.t,
        o = card.o,
        y = card.y,
        kp = item.kinopoiskRating?.takeIf { it > 0.0 }?.let(::oneDecimal),
        imdb = item.imdbRating?.takeIf { it > 0.0 }?.let(::oneDecimal),
        q = when (qualityBadge(item.quality)?.mark) {
            BadgeMark.UHD -> "4K"
            BadgeMark.HD -> "HD"
            BadgeMark.SD -> "SD"
            else -> null
        },
        plot = item.plot.cut(MAX_PLOT),
        p = card.p,
        serial = card.serial,
        seasons = item.seasons.orEmpty()
            .map { SeasonCount(it.number ?: 0, it.episodes.orEmpty().size) }
            .sortedByDescending { it.n }
            .takeIf { it.isNotEmpty() },
        resume = resume(item),
    )
}
