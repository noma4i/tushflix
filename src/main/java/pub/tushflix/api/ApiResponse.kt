package pub.tushflix.api

import kotlinx.serialization.Serializable

/**
 * Response wrappers for all API calls.
 * Every response includes `status` (Integer). Errors return HTTP status codes.
 */

// --- Base wrappers ---

@Serializable
data class ApiResponse<T>(
    val status: Int?,
    val data: T?
) {
    fun isEmpty() = status != 1
}

@Serializable
data class UserResponse(
    val status: Int?,
    val user: pub.tushflix.model.User?
)

@Serializable
data class DeviceResponse(
    val status: Int?,
    val device: pub.tushflix.model.Device?
)

// --- Catalog wrappers ---

@Serializable
data class PaginationResponse(
    val status: Int?,
    val items: List<pub.tushflix.model.Item>?,
    val pagination: pub.tushflix.model.Pagination? = null
) {
    fun isEmpty() = items.isNullOrEmpty() || items!!.isEmpty()
}

@Serializable
data class SingleItemResponse(
    val status: Int?,
    val item: pub.tushflix.model.Item?
) {
    fun isEmpty() = item == null
}

// --- List wrappers ---

@Serializable
data class CommentsResponse(
    val status: Int?,
    val item: pub.tushflix.model.CommentItem?,
    val comments: List<pub.tushflix.model.Comment>?
)

@Serializable
data class GenresResponse(
    val status: Int?,
    val items: List<pub.tushflix.model.Genre>?
)

@Serializable
data class CountriesResponse(
    val status: Int?,
    val items: List<pub.tushflix.model.IdTitle>?
)

@Serializable
data class SubtitlesResponse(
    val status: Int?,
    val items: List<pub.tushflix.model.SubtitleLang>?
)

@Serializable
data class TVResponse(
    val status: Int?,
    val channels: List<pub.tushflix.model.TVChannel>?
)

// --- Bookmark wrappers ---

@Serializable
data class BookmarksResponse(
    val status: Int?,
    val items: List<pub.tushflix.model.Folder>?
)

@Serializable
data class BookmarkFolderResponse(
    val status: Int?,
    val folder: pub.tushflix.model.Folder?,
    val items: List<pub.tushflix.model.Item>?,
    val pagination: pub.tushflix.model.Pagination? = null
)

@Serializable
data class FolderResponse(
    val status: Int?,
    val folder: pub.tushflix.model.Folder?
)

// --- Collection wrappers ---

@Serializable
data class CollectionListResponse(
    val status: Int?,
    val items: List<pub.tushflix.model.Collection>?,
    val pagination: pub.tushflix.model.Pagination? = null
)

@Serializable
data class CollectionResponse(
    val status: Int?,
    val collection: pub.tushflix.model.Collection?,
    val items: List<pub.tushflix.model.Item>?
)

// --- Watching & History wrappers ---

@Serializable
data class WatchingListResponse(
    val status: Int?,
    val items: List<pub.tushflix.model.Item>?
)

@Serializable
data class WatchStateResponse(
    // bookmarks/add answers {"status":200} only: nullable fields still
    // need defaults or kotlinx.serialization rejects the missing keys.
    val status: Int? = null,
    val watched: Int? = null,
    val watching: pub.tushflix.model.WatchMark? = null
)

@Serializable
data class WatchlistResponse(
    val status: Int?,
    val watching: Boolean?
)

@Serializable
data class HistoryResponse(
    val history: List<pub.tushflix.model.HistoryEntry>?,
    val pagination: pub.tushflix.model.Pagination? = null
)

@Serializable
data class NotificationResponse(
    val status: Int?,
    val notification: NotificationData?
)

@Serializable
data class NotificationData(
    val notification_added: Double?,
    val notification_added_str: String?,
    val notification_type_id: Int?
)
