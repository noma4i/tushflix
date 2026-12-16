package pub.kinopub.venomoose.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Shared small entities used by Item, HistoryItem and API wrappers.
 * Field names per API.md section 5.2 (decompiled v5 classes).
 */

/** Poster image URLs. Maps to v5/s0. */
@Serializable
data class Posters(
    @SerialName("small") val small: String? = "",
    @SerialName("medium") val medium: String? = "",
    @SerialName("big") val big: String? = "",
    @SerialName("wide") val wide: String? = ""
)

/** Trailer reference. Maps to v5/k1. */
@Serializable
data class Trailer(
    @SerialName("id") val id: String? = "",
    @SerialName("url") val url: String? = ""
)

/** Item duration metadata (catalog shape: numbers). Maps to v5/t. */
@Serializable
data class Duration(
    @SerialName("average") val average: Double? = 0.0,
    @SerialName("total") val total: Int? = 0
)

/** Duration in the history API (shape: strings). Per API.md section 5.3. */
@Serializable
data class HistoryDuration(
    @SerialName("average") val average: String? = "",
    @SerialName("total") val total: String? = ""
)

/** Genre. Maps to v5/z. */
@Serializable
data class Genre(
    @SerialName("id") val id: Int? = 0,
    @SerialName("type") val type: String? = "",
    @SerialName("title") val title: String? = ""
)

/** Generic id + title pair. Maps to v5/o, v5/y, v5/e, v5/e0. */
@Serializable
data class IdTitle(
    @SerialName("id") val id: Int? = 0,
    @SerialName("title") val title: String? = ""
)