package pub.tushflix.data

import android.util.Log
import com.noma4i.dblayer.AccountScope
import com.noma4i.dblayer.Projected
import com.noma4i.dblayer.eq
import com.noma4i.dblayer.gte
import com.noma4i.dblayer.within
import com.noma4i.dblayer.models.CachedItem
import com.noma4i.dblayer.models.ListEntry
import com.noma4i.dblayer.models.ListMeta
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import pub.tushflix.model.Item
import pub.tushflix.ui.entryKey

/** Freshness windows of stored data, spec 08-local-first L2.2. */
object Ttl {
    private const val MINUTE = 60_000L
    private const val HOUR = 60 * MINUTE

    const val HOME_ROW = 15 * MINUTE
    const val SHORTCUT_ROW = 15 * MINUTE
    const val ITEM = 30 * MINUTE

    /** kino.pub stream URL tokens expire 24 h after the item fetch; playback needs a row fetched within 12 h. */
    const val STREAM_URLS = 12 * HOUR

    /** Home screen trailers need a detail younger than 12 h; the 3 h job refetches before it gets there. */
    const val TRAILER = 9 * HOUR
    const val BOOKMARKS = 2 * MINUTE
    const val WATCHING = 15 * MINUTE
    const val CATALOG = 15 * MINUTE

    /** App start (Prefetch.runAll): home feeds and catalog lists younger than this are not fetched again. */
    const val START_WINDOW = 5 * MINUTE
    const val HISTORY = 15 * MINUTE
    const val COLLECTIONS = HOUR
    const val TV = HOUR
    const val SIMILAR = 24 * HOUR
    const val DICTIONARY = 24 * HOUR
    const val FILTER_RESULTS = 15 * MINUTE
    const val ACCOUNT = 5 * MINUTE
    const val SEARCH = 10 * MINUTE
}

/**
 * List keys whose rows show watch progress: the two watching lists (ISeeActivity) and the history
 * meta key (HistoryActivity). A watch-state write marks them stale.
 */
val WATCH_STATE_KEYS = listOf("watching:serials", "watching:movies", "history")

/** One row-level step of a list update, at a position of the new list. */
sealed interface Op {
    val position: Int

    data class Keep(override val position: Int) : Op
    data class Update(override val position: Int) : Op
    data class Reposition(override val position: Int) : Op
    data class Create(override val position: Int) : Op
    data class Destroy(override val position: Int) : Op
}

/** A stored or fetched list row: the api id and the item object. */
typealias ListRow = Pair<Long, JsonElement>

/**
 * Row steps that turn [old] into [new], spec L2.3. [oldPositions] are the stored positions of [old],
 * in row order. Same apiId and payload at a stored position equal to the index = Keep, same data at
 * another stored position = Reposition, same index with other data = Update (data and position),
 * index beyond [old] = Create, rows beyond [new] = Destroy. After a local destroy in the middle the
 * stored positions have a gap: Reposition and Update close it, so a Create never meets a used position.
 */
fun planListWrites(
    old: List<ListRow>,
    new: List<ListRow>,
    oldPositions: List<Long> = old.indices.map { it.toLong() },
): List<Op> {
    val steps = new.indices.map { i ->
        when {
            i >= old.size -> Op.Create(i)
            old[i] != new[i] -> Op.Update(i)
            oldPositions[i] != i.toLong() -> Op.Reposition(i)
            else -> Op.Keep(i)
        }
    }
    val destroys = (new.size until old.size).map { Op.Destroy(it) }
    return steps + destroys
}

/**
 * Keys of [metas] (key to fetchedAt) that start with [prefix], newest first, beyond the first [keep].
 * Equal times keep the input order.
 */
internal fun keysToDrop(metas: List<Pair<String, Long>>, prefix: String, keep: Int): List<String> =
    metas.filter { it.first.startsWith(prefix) }.sortedByDescending { it.second }.drop(keep).map { it.first }

/** True when nothing was fetched yet, the clock went back, or the data is older than [ttlMs]. */
fun isStale(fetchedAt: Long?, now: Long, ttlMs: Long): Boolean =
    fetchedAt == null || now < fetchedAt || now - fetchedAt > ttlMs

/** Cap of stored item details and the number of item writes between two prunes, spec 10 M3.8. */
internal const val ITEM_KEEP = 500
private const val PRUNE_EVERY_WRITES = 50

/** Cap of the stored item texts in UTF-8 bytes, and the most items one step holds, spec 10 M3.8a. */
internal const val ITEM_KEEP_BYTES = 40L * 1024 * 1024
private const val ITEM_PAGE = 10

/**
 * Number of rows to keep out of rows with the text [sizes], newest first, spec 10 M3.8 and M3.8a: at most
 * [keep] rows whose sizes together stay within [maxBytes]. The newest row stays even above [maxBytes].
 */
internal fun keptItemCount(sizes: List<Long>, keep: Int = ITEM_KEEP, maxBytes: Long = ITEM_KEEP_BYTES): Int {
    var total = 0L
    val count = minOf(sizes.size, keep)
    for (index in 0 until count) {
        total += sizes[index]
        if (total > maxBytes) return maxOf(index, 1)
    }
    return count
}

/** One stored item detail: the JSON text of the item and the time of its fetch. */
interface ItemRow {
    val key: String
    val payload: String
    val fetchedAt: Long

    suspend fun touch(fetchedAt: Long)
    suspend fun replace(payload: String, fetchedAt: Long)
    suspend fun destroy()
}

/** Stored item details. The app uses DBlayer; a JVM test has no native store. */
interface ItemTable {
    suspend fun find(id: Long): ItemRow?

    /** At most [limit] rows with [ItemRow.fetchedAt] >= [min], one read. */
    suspend fun fetchedFrom(min: Long, limit: Int): List<ItemRow>

    /** At most [limit] rows from position [offset] of all rows, newest [ItemRow.fetchedAt] first. */
    suspend fun newest(offset: Int, limit: Int): List<ItemRow>

    suspend fun create(id: Long, payload: String, fetchedAt: Long)
}

private object DbItemTable : ItemTable {
    override suspend fun find(id: Long): ItemRow? =
        CachedItem.where(CachedItem.apiId eq id).read().firstOrNull()?.let(::DbItemRow)

    override suspend fun fetchedFrom(min: Long, limit: Int): List<ItemRow> =
        CachedItem.where(CachedItem.fetchedAt gte min).limit(limit).read().map(::DbItemRow)

    override suspend fun newest(offset: Int, limit: Int): List<ItemRow> =
        CachedItem.where(CachedItem.fetchedAt gte 0L).order(CachedItem.fetchedAt.desc)
            .limit(limit).offset(offset).read().map(::DbItemRow)

    override suspend fun create(id: Long, payload: String, fetchedAt: Long) {
        CachedItem.create(apiId = id, payload = payload, fetchedAt = fetchedAt)
    }
}

private class DbItemRow(private val row: CachedItem) : ItemRow {
    override val key get() = row.id
    override val payload get() = row.payload
    override val fetchedAt get() = row.fetchedAt

    override suspend fun touch(fetchedAt: Long) {
        row.update(fetchedAt = fetchedAt)
    }

    override suspend fun replace(payload: String, fetchedAt: Long) {
        row.update(payload = payload, fetchedAt = fetchedAt)
    }

    override suspend fun destroy() {
        row.destroy()
    }
}

/** The freshness mark of one stored list, the part of [ListMeta] that a stale mark touches. */
interface ListMark {
    val fetchedAt: Long

    suspend fun touch(fetchedAt: Long)
}

/** Stored list marks. The app uses DBlayer; a JVM test has no native store. */
interface ListMarkTable {
    /** Marks with [ListMark.fetchedAt] >= [min], one read. */
    suspend fun fetchedFrom(min: Long): List<ListMark>
}

private object DbListMarkTable : ListMarkTable {
    override suspend fun fetchedFrom(min: Long): List<ListMark> =
        ListMeta.where(ListMeta.fetchedAt gte min).read().map(::DbListMark)
}

private class DbListMark(private val row: ListMeta) : ListMark {
    override val fetchedAt get() = row.fetchedAt

    override suspend fun touch(fetchedAt: Long) {
        row.update(fetchedAt = fetchedAt)
    }
}

/**
 * Local-first catalog on DBlayer, spec 08-local-first L2. Screens read through [listStream] and
 * [itemStream]; [syncList] and [syncItem] fetch from REST only when the stored data is stale and
 * write only the differences. The caller waits for [DblayerStore.ready] before use.
 */
class LocalCatalog(
    val json: Json,
    private val clock: () -> Long = System::currentTimeMillis,
    private val items: ItemTable = DbItemTable,
    private val lists: ListMarkTable = DbListMarkTable,
    private val hidden: StateFlow<HiddenContent> = MutableStateFlow(HiddenContent()),
) {

    private val syncScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val inFlight = HashMap<String, Deferred<Result<Unit>>>()

    /** Serializes item row writes with [pruneItems], so no write meets a row that is being destroyed. */
    private val itemRows = Mutex()
    private var itemWrites = 0

    /** Grows with each [markAllItemsStale]; a fetch that started under a lower value is not fresh. */
    @Volatile
    private var staleMarks = 0

    fun listStream(key: String, scope: CoroutineScope): Projected<ListEntry> = Projected(
        AccountScope.current().stream(
            ListEntry.where(ListEntry.listKey eq key).order(ListEntry.position.asc),
        ),
        ListEntry,
        scope,
    )

    /**
     * [listStream] of a list of films without the hidden ones, spec 08-local-first L7.3: the one place
     * where a stored list meets the switches and choices. A change of them delivers again. The films are
     * decoded here (10 M4.3): decoding and the rule run off the main thread.
     */
    fun filmStream(key: String, scope: CoroutineScope): Flow<FilmRows<ListEntry>> {
        val source = listStream(key, scope).projection
        return flow {
            val films = HiddenRows(::entryKey) { decodeItem(it.payload) }
            emitAll(
                combine(source, hidden, ::Pair).map { (list, content) ->
                    withContext(Dispatchers.Default) {
                        films.next(
                            content, list.revision, list.base, list.lastEdits, list.rows, list.error != null,
                        )
                    }
                },
            )
        }
    }

    /** True when the list [key] has a stored row; false also when the read fails. */
    suspend fun hasStoredRows(key: String): Boolean = withContext(Dispatchers.IO) {
        try {
            ListEntry.where(ListEntry.listKey eq key).read().isNotEmpty()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            Log.e("TushflixCatalog", "read failed: $key", e)
            false
        }
    }

    fun itemStream(id: Long, scope: CoroutineScope): Projected<CachedItem> = Projected(
        AccountScope.current().stream(CachedItem.where(CachedItem.apiId eq id)),
        CachedItem,
        scope,
    )

    fun <T> decode(payload: JsonElement, serializer: KSerializer<T>): T =
        json.decodeFromJsonElement(serializer, payload)

    fun decodeItem(payload: JsonElement): Item = decode(payload, Item.serializer())

    /** The stored text of an item detail. */
    fun decodeItem(payload: String): Item = json.decodeFromString(Item.serializer(), payload)

    fun <T> encode(value: T, serializer: KSerializer<T>): JsonObject =
        json.encodeToJsonElement(serializer, value) as JsonObject

    /**
     * Fetches [key] when its [ListMeta] is missing or older than [ttlMs] and stores the differences.
     * A second call for the same key joins the running fetch. A failure writes nothing.
     */
    suspend fun syncList(key: String, ttlMs: Long, fetch: suspend () -> List<JsonObject>): Result<Unit> =
        joinOrStart("list:$key") { runSyncList(key, ttlMs, fetch) }.await()

    /** Item counterpart of [syncList]: [CachedItem.fetchedAt] decides, one fetch per id. */
    suspend fun syncItem(id: Long, ttlMs: Long, fetch: suspend () -> JsonObject): Result<Unit> =
        // The mark count is part of the key: a call after a mark does not join an older fetch.
        joinOrStart("item:$id:$staleMarks") { runSyncItem(id, ttlMs, fetch) }.await()

    /** Marks every stored item as never fetched, so the next playback takes new stream URLs, spec 10 M3.9. */
    suspend fun markAllItemsStale(): Result<Unit> = attempt {
        itemRows.withLock {
            staleMarks++
            // A marked row leaves the query, so each step reads from the start again.
            drainItems({ items.fetchedFrom(1L, ITEM_PAGE) }) { it.touch(0L) }
        }
    }

    /** Marks every stored list as never fetched: the rows show at once and are fetched again, spec 10 M3.11. */
    suspend fun markAllListsStale(): Result<Unit> = attempt {
        lists.fetchedFrom(1L).forEach { it.touch(0L) }
    }

    /**
     * Marks the list [key] as never fetched ([ListMeta.fetchedAt] = 0) so the next [syncList] fetches
     * it again; no-op when the list has no meta. A forced item refresh is [syncItem] with ttl 0.
     */
    suspend fun markStale(key: String): Result<Unit> = attempt {
        ListMeta.where(ListMeta.listKey eq key).read().firstOrNull()?.takeIf { it.fetchedAt != 0L }
            ?.update(fetchedAt = 0L)
    }

    /** Item counterpart of [markStale]: [CachedItem.fetchedAt] = 0 for [id], no-op when the item is not stored. */
    suspend fun markItemStale(id: Long): Result<Unit> = attempt {
        itemRows.withLock {
            CachedItem.where(CachedItem.apiId eq id).read().firstOrNull()?.takeIf { it.fetchedAt != 0L }
                ?.update(fetchedAt = 0L)
        }
    }

    /**
     * Keeps the newest stored items by [CachedItem.fetchedAt], at most [keep] rows and [ITEM_KEEP_BYTES] of
     * text, and destroys the rest, spec 10 M3.8 and M3.8a.
     */
    suspend fun pruneItems(keep: Int = ITEM_KEEP): Result<Unit> = attempt {
        itemRows.withLock { dropOldItems(keep) }
    }

    /** Caller holds [itemRows]. */
    private suspend fun dropOldItems(keep: Int) {
        val sizes = ArrayList<Long>()
        do {
            val page = items.newest(sizes.size, ITEM_PAGE)
            page.forEach { sizes.add(it.payload.encodeToByteArray().size.toLong()) }
        } while (page.size == ITEM_PAGE && sizes.size < keep)
        val kept = keptItemCount(sizes, keep)
        // Destroyed rows leave the query, so each step reads at the same offset.
        drainItems({ items.newest(kept, ITEM_PAGE) }) { it.destroy() }
    }

    /**
     * Applies [change] to the rows of [page] until it is empty; [change] must take the row out of [page].
     * A row that comes back did not change: the call fails and does not loop.
     */
    private suspend fun drainItems(page: suspend () -> List<ItemRow>, change: suspend (ItemRow) -> Unit) {
        val changed = HashSet<String>()
        while (true) {
            val rows = page()
            if (rows.isEmpty()) return
            rows.forEach {
                check(changed.add(it.key)) { "item row ${it.key} did not change" }
                change(it)
            }
        }
    }

    private fun joinOrStart(key: String, block: suspend () -> Result<Unit>): Deferred<Result<Unit>> {
        val created = synchronized(inFlight) {
            inFlight[key]?.let { return@synchronized it to false }
            val deferred = syncScope.async(start = CoroutineStart.LAZY) { block() }
            inFlight[key] = deferred
            deferred.invokeOnCompletion { synchronized(inFlight) { if (inFlight[key] === deferred) inFlight.remove(key) } }
            deferred to true
        }
        if (created.second) created.first.start()
        return created.first
    }

    /**
     * Stores [rows] as the whole list [key] by a diff write and sets [ListMeta.fetchedAt] = now. It does not
     * fetch and does not join a running [syncList], so the given rows are always stored.
     */
    suspend fun replaceList(key: String, rows: List<JsonObject>): Result<Unit> = attempt {
        writeList(key, rows.map { apiId(it) to it }, ListMeta.where(ListMeta.listKey eq key).read().firstOrNull())
    }

    /**
     * Keeps the [keep] lists with the newest [ListMeta.fetchedAt] among the keys that start with [prefix]
     * and destroys the rows and the meta of the other ones.
     */
    suspend fun pruneLists(prefix: String, keep: Int): Result<Unit> = attempt {
        val metas = ListMeta.where(ListMeta.fetchedAt gte 0L).read()
        val drop = keysToDrop(metas.map { it.listKey to it.fetchedAt }, prefix, keep).toSet()
        if (drop.isEmpty()) return@attempt
        ListEntry.where(ListEntry.listKey within drop.toList()).read().forEach { it.destroy() }
        metas.filter { it.listKey in drop }.forEach { it.destroy() }
    }

    private suspend fun runSyncList(key: String, ttlMs: Long, fetch: suspend () -> List<JsonObject>): Result<Unit> =
        attempt {
            val meta = ListMeta.where(ListMeta.listKey eq key).read().firstOrNull()
            if (!isStale(meta?.fetchedAt, clock(), ttlMs)) return@attempt
            writeList(key, fetch().map { apiId(it) to it }, meta)
        }

    private suspend fun writeList(key: String, fetched: List<ListRow>, storedMeta: ListMeta?) {
        val rows = ListEntry.where(ListEntry.listKey eq key).order(ListEntry.position.asc).read()
        val ops = planListWrites(rows.map { it.apiId to it.payload }, fetched, rows.map { it.position })
        ops.forEach { op ->
            when (op) {
                is Op.Keep -> Unit
                is Op.Reposition -> rows[op.position].update(position = op.position.toLong())
                is Op.Update -> rows[op.position].update(
                    position = op.position.toLong(),
                    apiId = fetched[op.position].first,
                    payload = fetched[op.position].second,
                )
                is Op.Create -> ListEntry.create(
                    listKey = key,
                    position = op.position.toLong(),
                    apiId = fetched[op.position].first,
                    payload = fetched[op.position].second,
                )
                is Op.Destroy -> rows[op.position].destroy()
            }
        }
        val now = clock()
        if (storedMeta == null) ListMeta.create(key, now) else storedMeta.update(fetchedAt = now)
    }

    private suspend fun runSyncItem(id: Long, ttlMs: Long, fetch: suspend () -> JsonObject): Result<Unit> =
        attempt {
            val stored = items.find(id)
            if (!isStale(stored?.fetchedAt, clock(), ttlMs)) return@attempt
            val marks = staleMarks
            val payload = fetch().toString()
            itemRows.withLock {
                // Read again: a prune can destroy the row while the fetch runs.
                val current = items.find(id)
                val outdated = marks != staleMarks
                // A row fetched after the mark stays as it is.
                if (!outdated || current == null || current.fetchedAt == 0L) {
                    val now = if (outdated) 0L else clock()
                    when {
                        current == null -> items.create(id, payload, now)
                        current.payload == payload -> current.touch(now)
                        else -> current.replace(payload, now)
                    }
                    if (++itemWrites % PRUNE_EVERY_WRITES == 0) dropOldItems(ITEM_KEEP)
                }
                // A failure, not a success with a stale row: a waiting player shows an error and does not wait forever.
                check(!outdated) { "item $id was fetched before a stream settings change" }
            }
        }

    private suspend fun attempt(block: suspend () -> Unit): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            block()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun apiId(item: JsonObject): Long =
        requireNotNull(item["id"]) { "list item has no id" }.jsonPrimitive.long
}
