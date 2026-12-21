package pub.tushflix.remote

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement

/** Messages of protocol v1 (spec 12 P5). A missing value is an absent field, never null or "". */
internal val RemoteJson = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
}

internal const val PING = "ping"
internal const val PONG = "pong"

/** Frame from the server: `open` / `close` of a phone, or a phone box with its key id [k]. */
@Serializable
data class ServerFrame(val e: String? = null, val c: Int? = null, val k: String? = null, val b: String? = null)

/** Frame to the server, delivered to the phone [c]. */
@Serializable
data class TvFrame(val c: Int, val h: String? = null, val b: String? = null, val e: String? = null)

/** Plaintext of a phone box. `s`, `n`, `m`, `r` are the envelope, the rest are arguments. */
@Serializable
data class PhoneMessage(
    val s: String,
    val n: Long,
    val m: String,
    val r: Long? = null,
    val name: String? = null,
    /** With `pair`: the id this phone holds for this room. Any JSON: a wrong type must not fail the pairing. */
    val was: JsonElement? = null,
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
    val t: String? = null,
    val o: String? = null,
    val y: Int? = null,
    val p: String? = null,
    val serial: Boolean,
    val sub: String? = null,
)

@Serializable
data class ItemPage(val items: List<ItemCard>, val more: Boolean)

@Serializable
data class FolderCard(val id: Int, val t: String? = null, val n: Int)

@Serializable
data class Folders(val folders: List<FolderCard>)

@Serializable
data class SeasonCount(val n: Int, val count: Int)

/** The episode the Play button starts; a film has [v] only. */
@Serializable
data class Resume(val season: Int? = null, val n: Int? = null, val v: Int)

@Serializable
data class ItemInfo(
    val id: Int,
    val t: String? = null,
    val o: String? = null,
    val y: Int? = null,
    val kp: String? = null,
    val imdb: String? = null,
    val plot: String? = null,
    val p: String? = null,
    val serial: Boolean,
    val seasons: List<SeasonCount>? = null,
    val resume: Resume? = null,
)

@Serializable
data class EpisodeCard(val v: Int, val n: Int, val t: String? = null, val watched: Boolean)

@Serializable
data class Episodes(val eps: List<EpisodeCard>)
