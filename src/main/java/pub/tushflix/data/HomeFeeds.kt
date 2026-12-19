package pub.tushflix.data

import kotlinx.serialization.json.JsonObject
import pub.tushflix.api.MainRepository
import pub.tushflix.model.Item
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
            catalog().getItemByShortcut(row.shortcut, row.type, 1).items.orEmpty()
        }
    }
    val types = ROW_TYPES.map { type ->
        HomeFeed(homeKey(type), Ttl.HOME_ROW) {
            catalog().getItems(type = type, page = 1).items.orEmpty()
        }
    }
    return shortcuts + types
}

/** Fetches [feed] into its stored list when older than its ttl; joins an in-flight fetch of the same key. */
suspend fun LocalCatalog.syncHomeFeed(feed: HomeFeed): Result<Unit> =
    syncList(feed.key, feed.ttlMs) {
        feed.fetch().map<Item, JsonObject> { encode(it, Item.serializer()) }
    }
