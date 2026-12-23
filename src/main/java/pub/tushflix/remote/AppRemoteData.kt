package pub.tushflix.remote

import android.app.Activity
import android.content.Intent
import com.noma4i.dblayer.eq
import com.noma4i.dblayer.gte
import com.noma4i.dblayer.models.CachedItem
import com.noma4i.dblayer.models.ListEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import pub.tushflix.TushflixApp
import pub.tushflix.api.PaginationResponse
import pub.tushflix.data.DblayerStore
import pub.tushflix.data.Prefetch
import pub.tushflix.data.Ttl
import pub.tushflix.data.catalogPage
import pub.tushflix.data.homeFeeds
import pub.tushflix.data.paneKey
import pub.tushflix.data.syncHomeFeed
import pub.tushflix.model.Folder
import pub.tushflix.model.Item
import pub.tushflix.ui.CatalogSource
import pub.tushflix.ui.HISTORY_FIELDS
import pub.tushflix.ui.HistoryTab
import pub.tushflix.ui.LastEpisode
import pub.tushflix.ui.PlayerActivity
import pub.tushflix.ui.SERIAL_TYPES
import pub.tushflix.ui.SHORTCUT_ROWS
import pub.tushflix.ui.SearchField
import pub.tushflix.ui.SearchRow
import pub.tushflix.ui.SearchSection
import pub.tushflix.ui.episodeCode
import pub.tushflix.ui.historyRows
import pub.tushflix.ui.searchKey
import pub.tushflix.ui.searchRows
import pub.tushflix.ui.syncSearch
import pub.tushflix.ui.syncStoredItem
import com.noma4i.dblayer.models.HistoryEntry as DbHistoryEntry

private const val FOLDER_PREFIX = "folder:"
private const val HISTORY_PAGES = 5

/** [RemoteData] over the stored lists the screens read, with the same sync calls. */
class AppRemoteData(
    private val app: TushflixApp,
    private val currentActivity: () -> Activity?,
) : RemoteData {

    private val local get() = app.localCatalog

    override suspend fun list(src: String, page: Int): ItemPage? {
        DblayerStore.ready.await()
        val shortcut = SHORTCUT_ROWS.firstOrNull { it.shortcut == src }
        return when {
            shortcut != null -> {
                val feed = homeFeeds { app.apiClient.catalog }.first { it.key == shortcut.key }
                val synced = local.syncHomeFeed(feed)
                val source = CatalogSource(type = shortcut.type, sort = null, shortcut = shortcut.shortcut)
                window(page, stored(shortcut.key, synced), hidden()) { app.apiClient.catalog.catalogPage(source, it).serverPage(it) }
            }
            src == "watching" -> {
                val rows = listOf("serials", "movies").flatMap {
                    stored(Prefetch.watchingKey(it), Prefetch.syncWatching(app, it, Ttl.WATCHING))
                }
                window(page, rows)
            }
            src == "history" -> history(page)
            src.startsWith(FOLDER_PREFIX) -> {
                val id = src.removePrefix(FOLDER_PREFIX).toIntOrNull() ?: return null
                val first = stored(paneKey(id), Prefetch.syncBookmarkItems(app, id, Ttl.BOOKMARKS))
                window(page, first) { number ->
                    val answer = app.apiClient.catalog.getBookmarkItems(id, number)
                    answer.items.orEmpty() to (number < (answer.pagination?.total ?: 0))
                }
            }
            else -> null
        }
    }

    override suspend fun search(query: String, page: Int): ItemPage {
        DblayerStore.ready.await()
        val answers = coroutineScope {
            SearchField.entries.map { field ->
                async {
                    val synced = syncSearch(app, query, field)
                    synced to read(searchKey(query, field)).map { local.decodeItem(it.payload) }
                }
            }.awaitAll()
        }
        val sections = answers.map { (synced, items) -> SearchSection(items, synced = true, failed = synced.isFailure) }
        val films = searchRows(sections).filterIsInstance<SearchRow.Film>().map { it.item }
        if (films.isEmpty()) answers.forEach { (synced, _) -> synced.getOrThrow() }
        return window(page, films, hidden())
    }

    /** The rule of the hidden content as it is now, for the shortcut lists and search (L7.4). */
    private fun hidden(): (Item) -> Boolean = app.hiddenContent.shown.value::hides

    override suspend fun folders(): List<FolderCard> {
        DblayerStore.ready.await()
        val synced = Prefetch.syncBookmarks(app, Ttl.BOOKMARKS)
        return rows(Prefetch.BOOKMARKS_KEY, synced).map {
            val folder = local.decode(it.payload, Folder.serializer())
            FolderCard(folder.id ?: 0, folder.title, folder.count ?: 0)
        }
    }

    override suspend fun item(id: Int): Item {
        DblayerStore.ready.await()
        val synced = syncStoredItem(local, app.apiClient, id, Ttl.ITEM)
        val row = withContext(Dispatchers.IO) { CachedItem.where(CachedItem.apiId eq id.toLong()).read().firstOrNull() }
        return local.decodeItem(requireNotNull(row) { "no item: ${synced.exceptionOrNull()}" }.payload)
    }

    /** The media choice is the player's own: without a video id it picks what the Play button picks. */
    override suspend fun play(id: Int, videoId: Int): Boolean = withContext(Dispatchers.Main) {
        val activity = currentActivity() ?: return@withContext false
        val intent = Intent(activity, PlayerActivity::class.java).putExtra("item_id", id)
        if (videoId > 0) intent.putExtra("video_id", videoId)
        activity.startActivity(intent)
        true
    }

    /** Stored rows of [key]; a failed sync with nothing stored is a failed request. */
    private suspend fun rows(key: String, synced: Result<Unit>): List<ListEntry> =
        read(key).also { if (it.isEmpty()) synced.getOrThrow() }

    private suspend fun read(key: String): List<ListEntry> = withContext(Dispatchers.IO) {
        ListEntry.where(ListEntry.listKey eq key).order(ListEntry.position.asc).read()
    }

    private suspend fun stored(key: String, synced: Result<Unit>): List<Item> =
        rows(key, synced).map { local.decodeItem(it.payload) }

    /** The newest row of each item, as the All tab of History; older server pages load when needed. */
    private suspend fun history(page: Int): ItemPage = withContext(Dispatchers.IO) {
        val synced = Prefetch.syncHistoryFirstPage(app, Ttl.HISTORY)
        suspend fun read() = historyRows(
            DbHistoryEntry.where(DbHistoryEntry.mediaId gte 0L).read(), HistoryTab.ALL, HISTORY_FIELDS,
        )
        var rows = read()
        if (rows.isEmpty()) synced.getOrThrow()
        var server = 2
        while (rows.size <= page * PAGE_SIZE && server <= HISTORY_PAGES) {
            if (!Prefetch.syncHistoryPage(app, server++)) break
            rows = read()
        }
        val from = (page - 1) * PAGE_SIZE
        ItemPage(
            items = rows.drop(from).take(PAGE_SIZE).map { row ->
                val sub = if (row.season > 0) {
                    episodeCode(LastEpisode(row.season.toInt(), row.episode.toInt(), ""))
                } else {
                    null
                }
                itemCard(
                    Item(id = row.apiId.toInt(), title = row.title, year = row.year?.toInt(), type = row.itemType),
                    sub,
                ).copy(p = row.poster?.takeIf { it.startsWith("https://") }, serial = row.itemType in SERIAL_TYPES)
            },
            more = rows.size > from + PAGE_SIZE,
        )
    }

    private fun PaginationResponse.serverPage(number: Int): Pair<List<Item>, Boolean> =
        items.orEmpty() to (number < (pagination?.total ?: 0))
}
