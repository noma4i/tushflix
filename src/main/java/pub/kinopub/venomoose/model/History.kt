package pub.kinopub.venomoose.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

/**
 * Extra models: History (different shape from catalog Item),
 * Bookmark folders, Collections, Comments, TV channels, SubtitleLang.
 *
 * Key differences between history and catalog API:
 * - files[].file (not url)
 * - subtitles[].file (not url)
 * - rating types: String in history, Integer/Double in catalog
 */

// --- History entry ---

@Serializable
data class HistoryEntry(
    @SerialName("counter") val counter: Int? = 0,
    @SerialName("first_seen") val firstSeen: String? = "",
    @SerialName("last_seen") val lastSeen: String? = "",
    @SerialName("time") val time: Int? = 0,
    @SerialName("deleted") val deleted: Boolean? = false,
    @SerialName("item") val item: HistoryItem? = null,
    @SerialName("media") val media: HistoryMedia? = null
)

/**
 * History item — same fields as catalog Item but different types.
 * Ratings are Strings here, Integer/Double in catalog.
 * Files[].file (not url), Subtitles[].file (not url).
 */
@Serializable
data class HistoryItem(
    @SerialName("id") val id: Int? = 0,
    @SerialName("type") val type: String? = "",
    @SerialName("subtype") val subtype: String? = "",
    @SerialName("title") val title: String? = "",
    @SerialName("year") val year: Int? = 0,
    @SerialName("cast") val cast: String? = "",
    @SerialName("director") val director: String? = "",
    @SerialName("voice") val voice: String? = "",
    @SerialName("plot") val plot: String? = "",
    @SerialName("genres") val genres: List<Genre>? = emptyList(),
    @SerialName("countries") val countries: List<IdTitle>? = emptyList(),
    @SerialName("langs") val langs: Int? = 0,
    @SerialName("quality") val quality: Int? = 0,
    // Live api/v1/history sends item.ac3 as int (like catalog Item).
    @SerialName("ac3") val ac3: Int? = 0,
    @SerialName("duration") val duration: Duration? = Duration(),
    @SerialName("imdb") val imdb: Int? = 0,
    @SerialName("imdb_rating") val imdbRating: String? = "",
    @SerialName("imdb_votes") val imdbVotes: Int? = 0,
    @SerialName("kinopoisk") val kinopoisk: Int? = 0,
    @SerialName("kinopoisk_rating") val kinopoiskRating: String? = "",
    @SerialName("kinopoisk_votes") val kinopoiskVotes: Int? = 0,
    @SerialName("rating") val rating: Int? = 0,
    @SerialName("rating_votes") val ratingVotes: String? = "",
    @SerialName("rating_percentage") val ratingPercentage: String? = "",
    @SerialName("views") val views: Int? = 0,
    @SerialName("comments") val comments: Int? = 0,
    @SerialName("posters") val posters: Posters? = Posters(),
    @SerialName("trailer") val trailer: HistoryTrailer? = null,
    @SerialName("finished") val finished: Boolean? = false,
    @SerialName("advert") val advert: Boolean? = false,
    @SerialName("poor_quality") val poorQuality: Boolean? = false,
    @SerialName("in_watchlist") val inWatchlist: Boolean? = false,
    @SerialName("subscribed") val subscribed: Boolean? = false,
    @SerialName("created_at") val createdAt: Int? = 0,
    @SerialName("updated_at") val updatedAt: Int? = 0,
    @SerialName("tracklist") val tracklist: List<Tracklist>? = emptyList()
)

/**
 * Tracklist entry (music in soundtrack).
 */
@Serializable
data class Tracklist(
    @SerialName("artists") val artists: String? = "",
    @SerialName("title") val title: String? = "",
    @SerialName("url") val url: String? = ""
)

/**
 * History trailer — uses "file" instead of "url".
 */
@Serializable
data class HistoryTrailer(
    @SerialName("id") val id: Int? = 0,
    @SerialName("file") val file: String? = "",
    @SerialName("url") val url: String? = ""
)

/**
 * History media — episode-level data for series.
 */
@Serializable
data class HistoryMedia(
    @SerialName("id") val id: Int? = 0,
    @SerialName("number") val number: Int? = 0,
    @SerialName("snumber") val snumber: Int? = 0,
    @SerialName("title") val title: String? = "",
    @SerialName("thumbnail") val thumbnail: String? = "",
    @SerialName("duration") val duration: Long? = 0,
    // Live api/v1/history sends tracks as a count and ac3 as int (like MediaItem).
    @SerialName("tracks") val tracks: Int? = 0,
    @SerialName("ac3") val ac3: Int? = 0,
    @SerialName("audios") val audios: List<AudioTrack>? = emptyList(),
    @SerialName("files") val files: List<HistoryFile>? = emptyList(),
    @SerialName("subtitles") val subtitles: List<HistorySubtitle>? = emptyList()
)

/**
 * History file — uses "file" field, not "url".
 */
@Serializable
data class HistoryFile(
    @SerialName("codec") val codec: String? = "",
    @SerialName("file") val file: String? = "",
    @SerialName("w") val width: Int? = 0,
    @SerialName("h") val height: Int? = 0,
    @SerialName("quality") val quality: String? = "",
    @SerialName("quality_id") val qualityId: Int? = 0
)

/**
 * History subtitle — uses "file" field, not "url".
 */
@Serializable
data class HistorySubtitle(
    @SerialName("lang") val lang: String? = "",
    @SerialName("file") val file: String? = "",
    @SerialName("shift") val shift: Double? = 0.0,
    @SerialName("embed") val embed: Boolean? = false
)

// --- Bookmark folder ---

/**
 * Folder (bookmark collection). Maps to v5/w.
 */
@Serializable
data class Folder(
    @SerialName("id") val id: Int? = 0,
    @SerialName("title") val title: String? = "",
    @SerialName("views") val views: Int? = 0,
    @SerialName("count") val count: Int? = 0,
    @SerialName("created") val created: String? = "",
    @SerialName("updated") val updated: String? = ""
)

// --- Collection ---

/**
 * Collection with posters. Maps to v5/i.
 */
@Serializable
data class Collection(
    @SerialName("id") val id: Int? = 0,
    @SerialName("title") val title: String? = "",
    @SerialName("watchers") val watchers: Int? = 0,
    @SerialName("views") val views: Int? = 0,
    @SerialName("created") val created: String? = "",
    @SerialName("updated") val updated: String? = "",
    @SerialName("posters") val posters: Posters? = null
)

// --- Comments ---

/**
 * Comment user. Maps to v5/o1.
 */
@Serializable
data class CommentUser(
    @SerialName("id") val id: Int? = 0,
    @SerialName("name") val name: String? = "",
    @SerialName("avatar") val avatar: String? = ""
)

/**
 * Comment on an item. Maps to v5/l.
 */
@Serializable
data class Comment(
    @SerialName("id") val id: Int? = 0,
    @SerialName("depth") val depth: Int? = 0,
    @SerialName("unread") val unread: Boolean? = false,
    @SerialName("deleted") val deleted: Boolean? = false,
    @SerialName("message") val message: String? = "",
    @SerialName("created") val created: String? = "",
    @SerialName("rating") val rating: String? = "",
    @SerialName("user") val user: CommentUser? = null
)

/**
 * Comment item (the item being commented on). Maps to v5/m.
 */
@Serializable
data class CommentItem(
    @SerialName("id") val id: Int? = 0,
    @SerialName("title") val title: String? = ""
)

// --- TV channel ---

/**
 * TV channel. Maps to v5/h.
 */
@Serializable
data class TVChannel(
    @SerialName("id") val id: Int? = 0,
    @SerialName("name") val name: String? = "",
    @SerialName("title") val title: String? = "",
    @SerialName("logos") val logos: ChannelLogos? = null,
    @SerialName("stream") val stream: String? = "",
    @SerialName("embed") val embed: String? = "",
    @SerialName("current") val current: String? = "",
    @SerialName("playlist") val playlist: String? = "",
    @SerialName("status") val status: JsonElement? = null
)

@Serializable
data class ChannelLogos(
    @SerialName("s") val small: String? = "",
    @SerialName("m") val medium: String? = ""
)

// --- Subtitle language ---

/**
 * Subtitle language entry. Maps to v5/d1.
 */
@Serializable
data class SubtitleLang(
    @SerialName("id") val id: String? = "",
    @SerialName("title") val title: String? = ""
)

// --- Common ---

/**
 * Watch progress mark. Maps to v5/s1.
 */
@Serializable
data class WatchMark(
    @SerialName("status") val status: Int? = 0,
    @SerialName("time") val time: Int? = 0
)

/**
 * Pagination info. Maps to v5/p0.
 */
@Serializable
data class Pagination(
    @SerialName("total") val total: Int? = 0,
    @SerialName("current") val current: Int? = 0,
    @SerialName("perpage") val perpage: Int? = 0,
    @SerialName("total_items") val totalItems: Int? = 0
)
