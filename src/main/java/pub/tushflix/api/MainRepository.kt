package pub.tushflix.api

import io.ktor.client.*
import io.ktor.client.call.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import pub.tushflix.model.DeviceSettingsResponse
import java.net.URLEncoder

/**
 * Main API (api/v1): catalog, user, bookmarks, collections, watching,
 * history. Source: ApiInterface.java (decompiled). Bearer token is added
 * by ApiClient. State-changing calls (marktime, toggle, togglewatchlist)
 * use GET, matching the old server contract (API.md section 3.5 note).
 * Form posts encode the body manually (URLEncoder + form content type)
 * to stay on stable Ktor APIs.
 */
class MainRepository(
    private val client: HttpClient,
) {

    private fun formBody(vararg fields: Pair<String, String>): String =
        fields.joinToString("&") { (k, v) ->
            "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}"
        }

    private suspend fun postForm(
        path: String,
        vararg fields: Pair<String, String>,
    ): HttpResponse = client.post("${ApiClient.BASE_URL}/$path") {
        contentType(ContentType.Application.FormUrlEncoded)
        setBody(formBody(*fields).toByteArray())
    }

    // --- User & Device ---

    suspend fun getUser(): UserResponse =
        client.get("${ApiClient.BASE_URL}/api/v1/user").body()

    suspend fun getDeviceInfo(): DeviceResponse =
        client.get("${ApiClient.BASE_URL}/api/v1/device/info").body()

    /** Server response shape is free-form here; kept untyped. */
    suspend fun getDeviceRaw(): HttpResponse =
        client.get("${ApiClient.BASE_URL}/api/v1/device/device")

    suspend fun notifyDevice(
        title: String,
        hardware: String,
        software: String,
    ): HttpResponse = postForm(
        "api/v1/device/notify",
        "title" to title,
        "hardware" to hardware,
        "software" to software,
    )

    suspend fun updateDeviceSettings(
        id: Int,
        supportSsl: Int,
        supportHevc: Int,
        supportHdr: Int,
        support4k: Int,
        mixedPlaylist: Int,
        streamingType: Int,
        serverLocation: Int,
    ): DeviceSettingsResponse = postForm(
        "api/v1/device/$id/settings",
        "supportSsl" to supportSsl.toString(),
        "supportHevc" to supportHevc.toString(),
        "supportHdr" to supportHdr.toString(),
        "support4k" to support4k.toString(),
        "mixedPlaylist" to mixedPlaylist.toString(),
        "streamingType" to streamingType.toString(),
        "serverLocation" to serverLocation.toString(),
    ).body()

    suspend fun unlinkDevice(): HttpResponse =
        client.post("${ApiClient.BASE_URL}/api/v1/device/unlink")

    // --- Catalog ---

    /**
     * One catalog query with optional parameters instead of overloads.
     * `conditions` repeats as conditions[]=<expr>.
     */
    suspend fun getItems(
        type: String,
        genre: String? = null,
        sort: String? = null,
        quality: String? = null,
        page: Int = 1,
        conditions: List<String> = emptyList(),
        country: Int? = null,
        subtitles: String? = null,
    ): PaginationResponse = client.get("${ApiClient.BASE_URL}/api/v1/items") {
        parameter("type", type)
        genre?.let { parameter("genre", it) }
        sort?.let { parameter("sort", it) }
        quality?.let { parameter("quality", it) }
        country?.let { parameter("country", it.toString()) }
        subtitles?.let { parameter("subtitles", it) }
        parameter("page", page.toString())
        conditions.forEach { parameter("conditions[]", it) }
    }.body()

    suspend fun getItemsByTitle(
        title: String,
        type: String,
        perpage: Int,
    ): PaginationResponse = client.get("${ApiClient.BASE_URL}/api/v1/items") {
        parameter("title", title)
        parameter("type", type)
        parameter("perpage", perpage.toString())
    }.body()

    suspend fun getItemsByActor(
        actor: String,
        sort: String?,
        perpage: Int,
    ): PaginationResponse = client.get("${ApiClient.BASE_URL}/api/v1/items") {
        parameter("actor", actor)
        sort?.let { parameter("sort", it) }
        parameter("perpage", perpage.toString())
    }.body()

    suspend fun getItemsByDirector(
        director: String,
        sort: String?,
        perpage: Int,
    ): PaginationResponse = client.get("${ApiClient.BASE_URL}/api/v1/items") {
        parameter("director", director)
        sort?.let { parameter("sort", it) }
        parameter("perpage", perpage.toString())
    }.body()

    suspend fun getItemByShortcut(
        shortcut: String,
        type: String,
        page: Int,
        genre: String? = null,
    ): PaginationResponse = client.get("${ApiClient.BASE_URL}/api/v1/items/$shortcut") {
        parameter("type", type)
        parameter("page", page.toString())
        genre?.let { parameter("genre", it) }
    }.body()

    suspend fun getItemDetails(id: Int): SingleItemResponse =
        client.get("${ApiClient.BASE_URL}/api/v1/items/$id").body()

    suspend fun searchItems(
        q: String,
        field: String,
        perpage: Int,
    ): PaginationResponse = client.get("${ApiClient.BASE_URL}/api/v1/items/search") {
        parameter("q", q)
        parameter("field", field)
        parameter("perpage", perpage.toString())
    }.body()

    suspend fun getSimilarItems(id: Int): PaginationResponse =
        client.get("${ApiClient.BASE_URL}/api/v1/items/similar") {
            parameter("id", id.toString())
        }.body()

    suspend fun getItemComments(id: Int): CommentsResponse =
        client.get("${ApiClient.BASE_URL}/api/v1/items/comments") {
            parameter("id", id.toString())
        }.body()

    /** Server response shape is free-form here; kept untyped. */
    suspend fun getTrailerUrl(sid: String): HttpResponse =
        client.get("${ApiClient.BASE_URL}/api/v1/items/trailer") {
            parameter("sid", sid)
        }

    // --- Reference Data ---

    suspend fun getGenres(): GenresResponse =
        client.get("${ApiClient.BASE_URL}/api/v1/genres").body()

    suspend fun getCountries(): CountriesResponse =
        client.get("${ApiClient.BASE_URL}/api/v1/countries").body()

    suspend fun getSubtitles(): SubtitlesResponse =
        client.get("${ApiClient.BASE_URL}/api/v1/subtitles").body()

    suspend fun getTV(): TVResponse =
        client.get("${ApiClient.BASE_URL}/api/v1/tv").body()

    // --- Bookmarks ---

    suspend fun getBookmarks(): BookmarksResponse =
        client.get("${ApiClient.BASE_URL}/api/v1/bookmarks").body()

    suspend fun getBookmarkItems(id: Int, page: Int): BookmarkFolderResponse =
        client.get("${ApiClient.BASE_URL}/api/v1/bookmarks/$id") {
            parameter("page", page.toString())
        }.body()

    suspend fun createBookmark(title: String): FolderResponse =
        postForm("api/v1/bookmarks/create", "title" to title).body()

    suspend fun deleteBookmark(folder: Int): FolderResponse =
        postForm("api/v1/bookmarks/remove-folder", "folder" to folder.toString()).body()

    suspend fun addBookmarkItem(item: Int, folder: Int): WatchStateResponse =
        postForm(
            "api/v1/bookmarks/add",
            "item" to item.toString(),
            "folder" to folder.toString(),
        ).body()

    suspend fun removeBookmarkItem(item: Int, folder: Int): WatchStateResponse =
        postForm(
            "api/v1/bookmarks/remove-item",
            "item" to item.toString(),
            "folder" to folder.toString(),
        ).body()

    // --- Collections ---

    suspend fun getCollections(sort: String, page: Int): CollectionListResponse =
        client.get("${ApiClient.BASE_URL}/api/v1/collections") {
            parameter("sort", sort)
            parameter("page", page.toString())
        }.body()

    suspend fun getCollectionItems(id: Int): CollectionResponse =
        client.get("${ApiClient.BASE_URL}/api/v1/collections/view") {
            parameter("id", id.toString())
        }.body()

    // --- Watching & History ---

    suspend fun getWatching(type: String, subscribed: Int): WatchingListResponse =
        client.get("${ApiClient.BASE_URL}/api/v1/watching/$type") {
            parameter("subscribed", subscribed.toString())
        }.body()

    suspend fun markTime(id: Int, video: Int, time: Int): WatchStateResponse =
        client.get("${ApiClient.BASE_URL}/api/v1/watching/marktime") {
            parameter("id", id.toString())
            parameter("video", video.toString())
            parameter("time", time.toString())
        }.body()

    suspend fun markTimeSerial(
        id: Int,
        season: Int,
        video: Int,
        time: Int,
    ): WatchStateResponse = client.get("${ApiClient.BASE_URL}/api/v1/watching/marktime") {
        parameter("id", id.toString())
        parameter("season", season.toString())
        parameter("video", video.toString())
        parameter("time", time.toString())
    }.body()

    suspend fun toggleWatched(
        id: Int,
        season: Int? = null,
        video: Int? = null,
        status: Int? = null,
    ): WatchStateResponse = client.get("${ApiClient.BASE_URL}/api/v1/watching/toggle") {
        parameter("id", id.toString())
        season?.let { parameter("season", it.toString()) }
        video?.let { parameter("video", it.toString()) }
        status?.let { parameter("status", it.toString()) }
    }.body()

    suspend fun toggleWatchlist(id: Int): WatchlistResponse =
        client.get("${ApiClient.BASE_URL}/api/v1/watching/togglewatchlist") {
            parameter("id", id.toString())
        }.body()

    suspend fun getHistory(page: Int): HistoryResponse =
        client.get("${ApiClient.BASE_URL}/api/v1/history") {
            parameter("page", page.toString())
        }.body()

    suspend fun clearItemHistory(id: Int): HistoryResponse =
        client.post("${ApiClient.BASE_URL}/api/v1/history/clear-for-item") {
            parameter("id", id.toString())
        }.body()

    suspend fun clearMediaHistory(id: Int): HttpResponse =
        client.post("${ApiClient.BASE_URL}/api/v1/history/clear-for-media") {
            parameter("id", id.toString())
        }

    suspend fun clearSeasonHistory(id: Int): HistoryResponse =
        client.post("${ApiClient.BASE_URL}/api/v1/history/clear-for-season") {
            parameter("id", id.toString())
        }.body()

    // --- Files ---

    suspend fun downloadFile(fullUrl: String): ByteArray =
        client.get(fullUrl).body()

    suspend fun downloadTextFile(fullUrl: String): String =
        client.get(fullUrl).body()
}