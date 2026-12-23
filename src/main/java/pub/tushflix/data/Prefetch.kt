package pub.tushflix.data

import android.util.Log
import com.noma4i.dblayer.GraphQLNullable
import com.noma4i.dblayer.eq
import com.noma4i.dblayer.models.HistoryEntry as DbHistoryEntry
import com.noma4i.dblayer.models.ListEntry
import com.noma4i.dblayer.models.ListMeta
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import pub.tushflix.TushflixApp
import pub.tushflix.model.Collection
import pub.tushflix.model.Device
import pub.tushflix.model.Folder
import pub.tushflix.model.Genre
import pub.tushflix.model.HistoryEntry
import pub.tushflix.model.IdTitle
import pub.tushflix.model.Item
import pub.tushflix.model.TVChannel
import pub.tushflix.model.User
import pub.tushflix.tvhome.HomeChannelsSync
import pub.tushflix.ui.CatalogSource
import pub.tushflix.ui.NEWEST_TABS
import pub.tushflix.ui.NEW_EPISODE_TABS
import pub.tushflix.ui.NavTarget
import pub.tushflix.ui.ROW_KEYS
import pub.tushflix.ui.ShortcutRow

private const val BACKGROUND_REFRESH_MS = 15 * 60_000L

/** A subtitle language as stored: the list needs a numeric id, the API id is the language code. */
@Serializable
data class SubtitleOption(val id: Long, val code: String, val title: String)

/** The stored list of one bookmark folder: the right pane of the bookmarks screen reads it. */
internal fun paneKey(folderId: Int): String = "bookmark:$folderId"

/** The library sections of the rail plus the tabs whose page 1 is stored; one entry per list key. */
internal fun catalogSources(): List<CatalogSource> =
    (NavTarget.entries.mapNotNull { it.source } + NEW_EPISODE_TABS.map { it.second } + NEWEST_TABS.map { it.second })
        .distinctBy { Prefetch.catalogKey(it) }

/** The catalog steps of [Prefetch.runAll]: the home feeds already sync their keys, so those are skipped. */
internal fun catalogSteps(): List<CatalogSource> =
    catalogSources().filter { Prefetch.catalogKey(it) !in ROW_KEYS }

/** True when the app was in the background for at least 15 minutes; null means it never went there. */
internal fun shouldPrefetchOnStart(lastBackgroundAt: Long?, now: Long): Boolean =
    lastBackgroundAt != null && now - lastBackgroundAt >= BACKGROUND_REFRESH_MS

/**
 * Owner of the fetch of every user list, spec 08-local-first L6. [runAll] fills the store at app
 * start; screens call the same sync functions on open with their own TTL.
 */
object Prefetch {
    const val TAG = "TushflixPrefetch"

    const val BOOKMARKS_KEY = "bookmarks"
    const val HISTORY_KEY = "history"
    const val COLLECTIONS_KEY = "collections"
    const val TV_KEY = "tv"
    const val USER_KEY = "account:user"
    const val DEVICE_KEY = "account:device"
    const val GENRES_KEY = "filter:genres"
    const val COUNTRIES_KEY = "filter:countries"
    const val SUBTITLES_KEY = "filter:subtitles"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val historyLock = Mutex()

    fun watchingKey(type: String): String = "watching:$type"

    /**
     * List key of page 1 of one library section; a missing genre or sort is an empty part. A shortcut
     * source shares the key of its home row, so the home row and the screen read one stored list.
     */
    fun catalogKey(source: CatalogSource): String =
        source.shortcut?.let { ShortcutRow(it, source.type).key }
            ?: "catalog:${source.type}:${source.genre.orEmpty()}:${source.sort.orEmpty()}"

    /**
     * Prunes the stored item details and deletes the lists of removed features, then starts [runAll] on
     * the app scope; a failure of one step never stops the next one.
     */
    fun start(app: TushflixApp) {
        scope.launch {
            DblayerStore.ready.await()
            // Spec 10 M3.11: the reset of a new version marks the stored data before it is fetched again.
            app.startReset.join()
            step(app, "prune items") { app.localCatalog.pruneItems() }
            step(app, "prune comments") { app.localCatalog.pruneLists("comments:", 0) }
            runAll(app)
        }
    }

    /**
     * Syncs the home feeds and catalog lists with [Ttl.START_WINDOW], then every user list with ttl 0,
     * in the order of the spec. Failures are logged, never thrown.
     */
    suspend fun runAll(app: TushflixApp) {
        DblayerStore.ready.await()
        homeFeeds { app.apiClient.catalog }.forEach { feed ->
            step(app, feed.key) { app.localCatalog.syncHomeFeed(feed, Ttl.START_WINDOW) }
        }
        catalogSteps().forEach { source ->
            step(app, catalogKey(source)) { syncCatalog(app, source, Ttl.START_WINDOW) }
        }
        userSteps.forEach { (name, block) -> step(app, name) { block(app) } }
        HomeChannelsSync.refreshAndPublish(app)
    }

    /** Step names of [runAll] in run order: the home feeds, the library sections, then the user lists. */
    internal fun stepNames(): List<String> = stepTtls().map { it.first }

    /** Step names of [runAll] in run order with the ttl each one syncs with. */
    internal fun stepTtls(): List<Pair<String, Long>> =
        (ROW_KEYS + catalogSteps().map { catalogKey(it) }).map { it to Ttl.START_WINDOW } +
            userSteps.map { it.first to 0L }

    private val userSteps: List<Pair<String, suspend (TushflixApp) -> Result<Unit>>> = listOf(
        "history" to { app -> syncHistoryFirstPage(app, 0) },
        "bookmarks" to { app -> syncBookmarks(app, 0) },
        "bookmark folders" to { app -> syncAllBookmarkItems(app) },
        "watching:serials" to { app -> syncWatching(app, "serials", 0) },
        "watching:movies" to { app -> syncWatching(app, "movies", 0) },
        "account:user" to { app -> syncUser(app, 0) },
        "account:device" to { app -> syncDevice(app, 0) },
        "collections" to { app -> syncCollections(app, 0) },
        "tv" to { app -> syncTv(app, 0) },
        "filter:genres" to { app -> syncGenres(app, 0) },
        "filter:countries" to { app -> syncCountries(app, 0) },
        "filter:subtitles" to { app -> syncSubtitles(app, 0) },
    )

    /** One background step; it starts only when the request limit lets it (spec M1.1k). */
    private suspend fun step(app: TushflixApp, name: String, block: suspend () -> Result<Unit>) {
        app.apiClient.rateLimit.awaitQuiet()
        try {
            val failure = block().exceptionOrNull()
            if (failure == null) Log.i(TAG, "prefetch ok: $name") else Log.w(TAG, "prefetch failed: $name", failure)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "prefetch failed: $name", e)
        }
    }

    /** Bookmark folders; stored rows are kept when the fetch fails. */
    suspend fun syncBookmarks(app: TushflixApp, ttlMs: Long): Result<Unit> =
        app.localCatalog.syncList(BOOKMARKS_KEY, ttlMs) {
            (app.apiClient.catalog.getBookmarks().items ?: emptyList())
                .map { app.localCatalog.encode(it, Folder.serializer()) }
        }

    /** Page 1 of one bookmark folder into the list [paneKey]; stored rows are kept when the fetch fails. */
    suspend fun syncBookmarkItems(app: TushflixApp, folderId: Int, ttlMs: Long): Result<Unit> =
        app.localCatalog.syncList(paneKey(folderId), ttlMs) {
            (app.apiClient.catalog.getBookmarkItems(folderId, 1).items ?: emptyList())
                .map { app.localCatalog.encode(it, Item.serializer()) }
        }

    /** Every stored folder in row order, one after another; a failed folder is logged and the next one runs. */
    private suspend fun syncAllBookmarkItems(app: TushflixApp): Result<Unit> {
        val folders = ListEntry.where(ListEntry.listKey eq BOOKMARKS_KEY).order(ListEntry.position.asc).read()
        folders.forEach { step(app, "bookmark:${it.apiId}") { syncBookmarkItems(app, it.apiId.toInt(), 0) } }
        return Result.success(Unit)
    }

    /** Page 1 of one library section; pages 2+ are never stored. */
    suspend fun syncCatalog(app: TushflixApp, source: CatalogSource, ttlMs: Long): Result<Unit> =
        app.localCatalog.syncList(catalogKey(source), ttlMs) {
            app.apiClient.catalog.catalogPage(source, 1).items.orEmpty()
                .filter { (it.id ?: 0) > 0 }
                .map { app.localCatalog.encode(it, Item.serializer()) }
        }

    suspend fun syncWatching(app: TushflixApp, type: String, ttlMs: Long): Result<Unit> =
        app.localCatalog.syncList(watchingKey(type), ttlMs) {
            app.apiClient.catalog.getWatching(type, 1).items.orEmpty()
                .filter { (it.id ?: 0) > 0 }
                .map { app.localCatalog.encode(it, Item.serializer()) }
        }

    /** The user payload carries a synthetic id: a list row needs one. */
    suspend fun syncUser(app: TushflixApp, ttlMs: Long): Result<Unit> =
        app.localCatalog.syncList(USER_KEY, ttlMs) {
            val user = requireNotNull(app.apiClient.catalog.getUser().user) { "user is null" }
            val payload = app.localCatalog.encode(user, User.serializer())
            listOf(JsonObject(payload + ("id" to JsonPrimitive(1L))))
        }

    suspend fun syncDevice(app: TushflixApp, ttlMs: Long): Result<Unit> =
        app.localCatalog.syncList(DEVICE_KEY, ttlMs) {
            val device = requireNotNull(app.apiClient.catalog.getDeviceInfo().device) { "device is null" }
            listOf(app.localCatalog.encode(device, Device.serializer()))
        }

    suspend fun syncCollections(app: TushflixApp, ttlMs: Long): Result<Unit> =
        app.localCatalog.syncList(COLLECTIONS_KEY, ttlMs) {
            app.apiClient.catalog.getCollections(sort = "date", page = 1).items.orEmpty()
                .map { app.localCatalog.encode(it, Collection.serializer()) }
        }

    suspend fun syncTv(app: TushflixApp, ttlMs: Long): Result<Unit> =
        app.localCatalog.syncList(TV_KEY, ttlMs) {
            app.apiClient.catalog.getTV().channels.orEmpty()
                .map { app.localCatalog.encode(it, TVChannel.serializer()) }
        }

    suspend fun syncGenres(app: TushflixApp, ttlMs: Long): Result<Unit> =
        app.localCatalog.syncList(GENRES_KEY, ttlMs) {
            app.apiClient.catalog.getGenres().items.orEmpty()
                .map { app.localCatalog.encode(it, Genre.serializer()) }
        }

    suspend fun syncCountries(app: TushflixApp, ttlMs: Long): Result<Unit> =
        app.localCatalog.syncList(COUNTRIES_KEY, ttlMs) {
            app.apiClient.catalog.getCountries().items.orEmpty()
                .map { app.localCatalog.encode(it, IdTitle.serializer()) }
        }

    suspend fun syncSubtitles(app: TushflixApp, ttlMs: Long): Result<Unit> =
        app.localCatalog.syncList(SUBTITLES_KEY, ttlMs) {
            app.apiClient.catalog.getSubtitles().items.orEmpty()
                .filter { !it.id.isNullOrEmpty() }
                .mapIndexed { index, subs -> SubtitleOption(index + 1L, subs.id.orEmpty(), subs.title.orEmpty()) }
                .map { app.localCatalog.encode(it, SubtitleOption.serializer()) }
        }

    /**
     * History page 1: upserts the rows into the store and stamps the meta. Skipped while the stored
     * page is younger than [ttlMs]. One run at a time, so two callers never create a row twice.
     */
    suspend fun syncHistoryFirstPage(app: TushflixApp, ttlMs: Long): Result<Unit> = historyLock.withLock {
        try {
            val meta = ListMeta.where(ListMeta.listKey eq HISTORY_KEY).read().firstOrNull()
            val legacy = DbHistoryEntry.where(DbHistoryEntry.mediaId eq 0L).read()
            legacy.forEach { it.destroy() }
            if (legacy.isNotEmpty() || isStale(meta?.fetchedAt, System.currentTimeMillis(), ttlMs)) {
                app.apiClient.catalog.getHistory(1).history.orEmpty().forEach { upsertHistory(it) }
                val now = System.currentTimeMillis()
                if (meta == null) ListMeta.create(HISTORY_KEY, now) else meta.update(fetchedAt = now)
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /** Upserts server history page [page]; false when it failed or has no rows. */
    suspend fun syncHistoryPage(app: TushflixApp, page: Int): Boolean = historyLock.withLock {
        try {
            val entries = app.apiClient.catalog.getHistory(page).history.orEmpty()
            entries.forEach { upsertHistory(it) }
            entries.isNotEmpty()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            false
        }
    }

    /**
     * Stores one history row by media id (the item id when the entry has no media id); a row with
     * the same content stays as it is.
     */
    suspend fun upsertHistory(entry: HistoryEntry) {
        val item = entry.item ?: return
        val apiId = (item.id ?: 0).toLong()
        if (apiId <= 0L) return
        val mediaId = (entry.media?.id ?: 0).toLong().takeIf { it > 0L } ?: apiId
        val itemType = item.type?.takeIf { it.isNotBlank() }
        val season = (entry.media?.snumber ?: 0).toLong()
        val episode = (entry.media?.number ?: 0).toLong()
        val existing = DbHistoryEntry.where(DbHistoryEntry.mediaId eq mediaId).read().filter { it.apiId == apiId }
        val poster = item.posters?.small?.takeIf { it.isNotBlank() }
            ?: entry.media?.thumbnail.orEmpty()
        val year = item.year?.toLong()
        val time = (entry.time ?: 0).toLong()
        val duration = entry.media?.duration ?: 0L
        val finished = item.finished == true
        val lastSeen = parseLastSeen(entry.lastSeen)
        if (existing.isEmpty()) {
            DbHistoryEntry.create(
                apiId, item.title, poster, year, time, duration, finished, lastSeen,
                mediaId = mediaId, itemType = itemType, season = season, episode = episode,
            )
        } else {
            val row = existing[0]
            if (row.time == time && row.duration == duration && row.finished == finished && row.lastSeen == lastSeen &&
                row.itemType == itemType && row.season == season && row.episode == episode
            ) return
            row.update(
                apiId = apiId, time = time, duration = duration, finished = finished, lastSeen = lastSeen,
                mediaId = mediaId, itemType = itemType?.let { GraphQLNullable.Value(it) } ?: GraphQLNullable.Null, season = season, episode = episode,
            )
        }
    }
}

/** Epoch seconds of the last view from the API `last_seen` field; 0 when missing or not a number. */
internal fun parseLastSeen(raw: String?): Long = raw?.trim()?.toLongOrNull() ?: 0L
