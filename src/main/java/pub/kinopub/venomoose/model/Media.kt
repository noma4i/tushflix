package pub.kinopub.venomoose.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Season of a series. Contains episodes.
 * Maps to v5/u0.
 */
@Serializable
data class Season(
    @SerialName("title") val title: String? = "",
    @SerialName("number") val number: Int? = 0,
    @SerialName("watching") val watching: WatchMark? = null,
    @SerialName("episodes") val episodes: List<Episode>? = emptyList()
)

/**
 * Audio track metadata.
 * Maps to v5/c.
 */
@Serializable
data class AudioTrack(
    @SerialName("id") val id: Int? = 0,
    @SerialName("index") val index: Int? = 0,
    @SerialName("codec") val codec: String? = "",
    @SerialName("channels") val channels: Int? = 0,
    @SerialName("lang") val lang: String? = "",
    @SerialName("type") val type: AudioType? = null
)

@Serializable
data class AudioType(
    @SerialName("id") val id: Int? = 0,
    @SerialName("title") val title: String? = "",
    @SerialName("short_title") val shortTitle: String? = ""
)

/**
 * Subtitle metadata.
 * Maps to v5/b1.
 */
@Serializable
data class Subtitle(
    @SerialName("lang") val lang: String? = "",
    @SerialName("shift") val shift: Double? = 0.0,
    @SerialName("embed") val embed: Boolean? = false,
    @SerialName("url") val url: String? = ""
)

/**
 * Stream file with quality info.
 * Maps to v5/v.
 */
@Serializable
data class FileQuality(
    @SerialName("codec") val codec: String? = "",
    @SerialName("w") val width: Int? = 0,
    @SerialName("h") val height: Int? = 0,
    @SerialName("quality") val quality: String? = "",
    @SerialName("quality_id") val qualityId: Int? = 0,
    @SerialName("url") val urls: StreamUrls? = null
)

/**
 * Stream URL variants (http, hls, hls2, hls4).
 * Maps to v5/m1.
 */
@Serializable
data class StreamUrls(
    @SerialName("http") val http: String? = "",
    @SerialName("hls") val hls: String? = "",
    @SerialName("hls2") val hls2: String? = "",
    @SerialName("hls4") val hls4: String? = ""
)
