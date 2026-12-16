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
    @SerialName("tracks") val tracks: List<AudioTrack>? = emptyList(),
    @SerialName("number") val number: Int? = 0,
    @SerialName("ac3") val ac3: Boolean? = false,
    @SerialName("watched") val watched: Boolean? = false,
    @SerialName("watching") val watching: WatchMark? = null,
    @SerialName("audios") val audios: List<AudioTrack>? = emptyList(),
    @SerialName("subtitles") val subtitles: List<Subtitle>? = emptyList(),
    @SerialName("files") val files: List<FileQuality>? = emptyList()
)

// Legacy aliases for API compatibility
typealias Video = MediaItem
typealias Episode = MediaItem
