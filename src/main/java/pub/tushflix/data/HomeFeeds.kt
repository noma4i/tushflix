package pub.tushflix.data

import kotlinx.serialization.json.JsonObject
import pub.tushflix.api.MainRepository
import pub.tushflix.api.PaginationResponse
import pub.tushflix.model.Item
import pub.tushflix.ui.CatalogSource
import pub.tushflix.ui.ROW_TYPES
import pub.tushflix.ui.SHORTCUT_ROWS
import pub.tushflix.ui.homeKey

/** One list of the main screen: its list key, freshness window and REST fetch. */
class HomeFeed(
    val key: String,
    val ttlMs: Long,
    val fetch: suspend () -> List<Item>,
)

/**
 * The lists of the main screen in screen order: shortcut rows, then one row per type.
 * [catalog] is read when a fetch runs, never earlier. The fragment and [Prefetch] share this list.
 */
fun homeFeeds(catalog: () -> MainRepository): List<HomeFeed> {
    val shortcuts = SHORTCUT_ROWS.map { row ->
        HomeFeed(row.key, Ttl.SHORTCUT_ROW) {
            catalog().catalogPage(CatalogSource(type = row.type, sort = null, shortcut = row.shortcut), 1).items.orEmpty()
        }
    }
    val types = ROW_TYPES.map { type ->
        HomeFeed(homeKey(type), Ttl.HOME_ROW) {
            catalog().getItems(type = type, page = 1).items.orEmpty()
        }
    }
    return shortcuts + types
}

/**
 * One page of a catalog source: the shortcut list `items/<shortcut>` when the source has a shortcut,
 * else the filtered `items` list. The single fetch rule of home rows, library grids and Prefetch.
 */
suspend fun MainRepository.catalogPage(source: CatalogSource, page: Int): PaginationResponse =
    if (source.shortcut != null) {
        getItemByShortcut(source.shortcut, source.type, page)
    } else {
        getItems(source.type, source.genre, source.sort, page = page)
    }

/** Fetches [feed] into its stored list when older than [ttlMs]; joins an in-flight fetch of the same key. */
suspend fun LocalCatalog.syncHomeFeed(feed: HomeFeed, ttlMs: Long = feed.ttlMs): Result<Unit> =
    syncList(feed.key, ttlMs) {
        feed.fetch().map<Item, JsonObject> { encode(it, Item.serializer()) }
    }
