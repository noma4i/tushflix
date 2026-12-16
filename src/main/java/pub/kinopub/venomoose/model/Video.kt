package pub.kinopub.venomoose.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Episode or video within an item (movie / series episode).
 * Maps to v5/u (Episode) and v5/q1 (Video) — same fields.
 * Old app used both: Item.videos -> List<Video>, Season.episodes -> List<Episode>.
 * They have identical fields: we keep one class with two type aliases.
 */
@Serializable
data class MediaItem(
    @SerialName("id") val id: Int? = 0,
    @SerialName("title") val title: String? = "",
    @SerialName("thumbnail") val thumbnail: String? = "",
    @SerialName("duration") val duration: Long? = 0,
    // Live api/v1/items/{id} sends tracks as a count (int), not a list.
    @SerialName("tracks") val tracks: Int? = 0,
    @SerialName("number") val number: Int? = 0,
    // Live ac3 and watched are ints (0/1 and -1/0/1), not booleans.
    @SerialName("ac3") val ac3: Int? = 0,
    @SerialName("watched") val watched: Int? = 0,
    @SerialName("watching") val watching: WatchMark? = null,
    @SerialName("audios") val audios: List<AudioTrack>? = emptyList(),
    @SerialName("subtitles") val subtitles: List<Subtitle>? = emptyList(),
    @SerialName("files") val files: List<FileQuality>? = emptyList()
)

// Legacy aliases for API compatibility
typealias Video = MediaItem
typealias Episode = MediaItem
