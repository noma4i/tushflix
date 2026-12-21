package pub.tushflix.remote

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Messages of protocol v1 (spec 12 P5). */
internal val RemoteJson = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
}

/** Frame from the server: `open` / `close` of a phone, or a phone box with its key id [k]. */
@Serializable
data class ServerFrame(val e: String? = null, val c: Int? = null, val k: String? = null, val b: String? = null)

/** Frame to the server, delivered to the phone [c]. */
@Serializable
data class TvFrame(val c: Int, val h: String? = null, val b: String? = null, val e: String? = null)

/** Plaintext of a phone box. [n] is the box counter, so the season number travels as [season]. */
@Serializable
data class PhoneMessage(
    val s: String,
    val n: Long,
    val m: String,
    val r: Long? = null,
    val name: String? = null,
    val src: String? = null,
    val page: Int? = null,
    val q: String? = null,
    val id: Int? = null,
    val season: Int? = null,
    val v: Int? = null,
)

@Serializable
data class ItemCard(
    val id: Int,
    val t: String,
    val o: String? = null,
    val y: Int? = null,
    val p: String? = null,
    val serial: Boolean,
    val sub: String? = null,
)

@Serializable
data class ItemPage(val items: List<ItemCard>, val more: Boolean)

@Serializable
data class FolderCard(val id: Int, val t: String, val n: Int)

@Serializable
data class Folders(val folders: List<FolderCard>)

@Serializable
data class SeasonCount(val n: Int, val count: Int)

/** What the Play button starts: video [v], season [s] and episode [n] of a series, start second [t]. */
@Serializable
data class Resume(val v: Int, val s: Int? = null, val n: Int? = null, val t: Long = 0)

@Serializable
data class ItemInfo(
    val id: Int,
    val t: String,
    val o: String? = null,
    val y: Int? = null,
    val kp: Double? = null,
    val imdb: Double? = null,
    val q: String? = null,
    val plot: String? = null,
    val p: String? = null,
    val serial: Boolean,
    val seasons: List<SeasonCount> = emptyList(),
    val resume: Resume? = null,
)

@Serializable
data class EpisodeCard(val v: Int, val n: Int, val t: String, val watched: Boolean)

@Serializable
data class Episodes(val eps: List<EpisodeCard>)
