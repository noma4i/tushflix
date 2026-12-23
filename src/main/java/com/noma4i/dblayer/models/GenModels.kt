package com.noma4i.dblayer.models

import androidx.compose.runtime.Immutable
import com.noma4i.dblayer.*
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*

@Immutable
data class HistoryEntry(
    override val id: String,
    val apiId: Long,
    val title: String? = null,
    val poster: String? = null,
    val year: Long? = null,
    val time: Long,
    val duration: Long,
    val finished: Boolean,
    val lastSeen: Long,
    val mediaId: Long,
    val itemType: String? = null,
    val season: Long,
    val episode: Long,
    override val sync: SyncInfo = SyncInfo(),
    override val uploads: Map<String, UploadInfo> = emptyMap(),
    override val rowRevision: Long = 0,
    override val estimatedBytes: ULong = 0u
) : DBModel {
    override val modelName get() = "HistoryEntry"
    companion object : ModelDecoder<HistoryEntry> {
        override val layout = "5baf0252789c77702472ececff14a1b201f027fbd18cf5568a70229e877a051a"
        override val modelName = "HistoryEntry"
        override fun decode(row: WireRow): HistoryEntry {
            val r = CellReader(row.cells)
            return HistoryEntry(
                id = row.id,
                apiId = r.req(0, Cell::asInt),
                title = r.opt(1, Cell::asText),
                poster = r.opt(2, Cell::asText),
                year = r.opt(3, Cell::asInt),
                time = r.req(4, Cell::asInt),
                duration = r.req(5, Cell::asInt),
                finished = r.req(6, Cell::asBool),
                lastSeen = r.req(7, Cell::asInt),
                mediaId = r.req(8, Cell::asInt),
                itemType = r.opt(9, Cell::asText),
                season = r.req(10, Cell::asInt),
                episode = r.req(11, Cell::asInt),
                sync = SyncInfo.of(row.sync),
                uploads = row.uploads.associate { it.action to UploadInfo.of(it.upload) },
                rowRevision = row.revision,
                estimatedBytes = row.estimatedBytes,
            )
        }

        val apiId = Column<HistoryEntry, Long>("apiId")
        val title = Column<HistoryEntry, String?>("title")
        val poster = Column<HistoryEntry, String?>("poster")
        val year = Column<HistoryEntry, Long?>("year")
        val time = Column<HistoryEntry, Long>("time")
        val duration = Column<HistoryEntry, Long>("duration")
        val finished = Column<HistoryEntry, Boolean>("finished")
        val lastSeen = Column<HistoryEntry, Long>("lastSeen")
        val mediaId = Column<HistoryEntry, Long>("mediaId")
        val itemType = Column<HistoryEntry, String?>("itemType")
        val season = Column<HistoryEntry, Long>("season")
        val episode = Column<HistoryEntry, Long>("episode")
        fun where(condition: Condition) = Query("HistoryEntry", this).where(condition)
        fun ids(ids: List<String>) = idsQuery("HistoryEntry", this, ids)
        val recent: Query<HistoryEntry> get() {
            var built_ = Query("HistoryEntry", this, relation = "recent", params = buildJsonObject {  })
            built_ = built_.order(Order("lastSeen", SortDirection.DESC))
            return built_
        }
        suspend fun create(apiId: Long, title: String? = null, poster: String? = null, year: Long? = null, time: Long? = null, duration: Long? = null, finished: Boolean? = null, lastSeen: Long? = null, mediaId: Long? = null, itemType: String? = null, season: Long? = null, episode: Long? = null, account: AccountScope? = null): MutationReceipt<HistoryEntry> = onAccountOf(account) { database_, ordered_, epoch_ ->
            val values_ = buildJsonObject {
                this.put("apiId", jsonValue(apiId))
                title?.let { this.put("title", jsonValue(it)) }
                poster?.let { this.put("poster", jsonValue(it)) }
                year?.let { this.put("year", jsonValue(it)) }
                time?.let { this.put("time", jsonValue(it)) }
                duration?.let { this.put("duration", jsonValue(it)) }
                finished?.let { this.put("finished", jsonValue(it)) }
                lastSeen?.let { this.put("lastSeen", jsonValue(it)) }
                mediaId?.let { this.put("mediaId", jsonValue(it)) }
                itemType?.let { this.put("itemType", jsonValue(it)) }
                season?.let { this.put("season", jsonValue(it)) }
                episode?.let { this.put("episode", jsonValue(it)) }
            }
            MutationReceipt(database_, HistoryEntry, ordered_.create(epoch_, "HistoryEntry", values_.jsonText(), "{}"))
        }
    }
    suspend fun update(apiId: Long? = null, title: GraphQLNullable<String> = GraphQLNullable.Omitted, poster: GraphQLNullable<String> = GraphQLNullable.Omitted, year: GraphQLNullable<Long> = GraphQLNullable.Omitted, time: Long? = null, duration: Long? = null, finished: Boolean? = null, lastSeen: Long? = null, mediaId: Long? = null, itemType: GraphQLNullable<String> = GraphQLNullable.Omitted, season: Long? = null, episode: Long? = null, account: AccountScope? = null): MutationReceipt<HistoryEntry> = onAccountOf(account) { database_, ordered_, epoch_ ->
        val values_ = buildJsonObject {
            apiId?.let { this.put("apiId", jsonValue(it)) }
            this.put("title", title)
            this.put("poster", poster)
            this.put("year", year)
            time?.let { this.put("time", jsonValue(it)) }
            duration?.let { this.put("duration", jsonValue(it)) }
            finished?.let { this.put("finished", jsonValue(it)) }
            lastSeen?.let { this.put("lastSeen", jsonValue(it)) }
            mediaId?.let { this.put("mediaId", jsonValue(it)) }
            this.put("itemType", itemType)
            season?.let { this.put("season", jsonValue(it)) }
            episode?.let { this.put("episode", jsonValue(it)) }
        }
        MutationReceipt(database_, HistoryEntry, ordered_.update(epoch_, this.modelName, this.id, values_.jsonText(), "{}"))
    }
    suspend fun retry(action: String?, source: UploadSource? = null, account: AccountScope? = null): MutationReceipt<HistoryEntry> = HistoryEntry.retry(id, action, source, account)
    suspend fun destroy(account: AccountScope? = null): MutationReceipt<HistoryEntry> = HistoryEntry.destroy(id, account)
}

@Immutable
data class ListEntry(
    override val id: String,
    val listKey: String,
    val position: Long,
    val apiId: Long,
    val payload: JsonElement,
    override val sync: SyncInfo = SyncInfo(),
    override val uploads: Map<String, UploadInfo> = emptyMap(),
    override val rowRevision: Long = 0,
    override val estimatedBytes: ULong = 0u
) : DBModel {
    override val modelName get() = "ListEntry"
    companion object : ModelDecoder<ListEntry> {
        override val layout = "6a74ea4a9694c6ee6e0373582a01f354aa25a2b3bed261816889a8568bd775a3"
        override val modelName = "ListEntry"
        override fun decode(row: WireRow): ListEntry {
            val r = CellReader(row.cells)
            return ListEntry(
                id = row.id,
                listKey = r.req(0, Cell::asText),
                position = r.req(1, Cell::asInt),
                apiId = r.req(2, Cell::asInt),
                payload = r.json(3),
                sync = SyncInfo.of(row.sync),
                uploads = row.uploads.associate { it.action to UploadInfo.of(it.upload) },
                rowRevision = row.revision,
                estimatedBytes = row.estimatedBytes,
            )
        }

        val listKey = Column<ListEntry, String>("listKey")
        val position = Column<ListEntry, Long>("position")
        val apiId = Column<ListEntry, Long>("apiId")
        val payload = Column<ListEntry, JsonElement>("payload")
        fun where(condition: Condition) = Query("ListEntry", this).where(condition)
        fun ids(ids: List<String>) = idsQuery("ListEntry", this, ids)
        suspend fun create(listKey: String, position: Long, apiId: Long, payload: JsonElement, account: AccountScope? = null): MutationReceipt<ListEntry> = onAccountOf(account) { database_, ordered_, epoch_ ->
            val values_ = buildJsonObject {
                this.put("listKey", jsonValue(listKey))
                this.put("position", jsonValue(position))
                this.put("apiId", jsonValue(apiId))
                this.put("payload", jsonValue(payload))
            }
            MutationReceipt(database_, ListEntry, ordered_.create(epoch_, "ListEntry", values_.jsonText(), "{}"))
        }
    }
    suspend fun update(listKey: String? = null, position: Long? = null, apiId: Long? = null, payload: JsonElement? = null, account: AccountScope? = null): MutationReceipt<ListEntry> = onAccountOf(account) { database_, ordered_, epoch_ ->
        val values_ = buildJsonObject {
            listKey?.let { this.put("listKey", jsonValue(it)) }
            position?.let { this.put("position", jsonValue(it)) }
            apiId?.let { this.put("apiId", jsonValue(it)) }
            payload?.let { this.put("payload", jsonValue(it)) }
        }
        MutationReceipt(database_, ListEntry, ordered_.update(epoch_, this.modelName, this.id, values_.jsonText(), "{}"))
    }
    suspend fun retry(action: String?, source: UploadSource? = null, account: AccountScope? = null): MutationReceipt<ListEntry> = ListEntry.retry(id, action, source, account)
    suspend fun destroy(account: AccountScope? = null): MutationReceipt<ListEntry> = ListEntry.destroy(id, account)
}

@Immutable
data class ListMeta(
    override val id: String,
    val listKey: String,
    val fetchedAt: Long,
    override val sync: SyncInfo = SyncInfo(),
    override val uploads: Map<String, UploadInfo> = emptyMap(),
    override val rowRevision: Long = 0,
    override val estimatedBytes: ULong = 0u
) : DBModel {
    override val modelName get() = "ListMeta"
    companion object : ModelDecoder<ListMeta> {
        override val layout = "4428953083f1803e02c49425e4ba75fa1d462352b3b966bd626b231db2de91fc"
        override val modelName = "ListMeta"
        override fun decode(row: WireRow): ListMeta {
            val r = CellReader(row.cells)
            return ListMeta(
                id = row.id,
                listKey = r.req(0, Cell::asText),
                fetchedAt = r.req(1, Cell::asInt),
                sync = SyncInfo.of(row.sync),
                uploads = row.uploads.associate { it.action to UploadInfo.of(it.upload) },
                rowRevision = row.revision,
                estimatedBytes = row.estimatedBytes,
            )
        }

        val listKey = Column<ListMeta, String>("listKey")
        val fetchedAt = Column<ListMeta, Long>("fetchedAt")
        fun where(condition: Condition) = Query("ListMeta", this).where(condition)
        fun ids(ids: List<String>) = idsQuery("ListMeta", this, ids)
        suspend fun create(listKey: String, fetchedAt: Long, account: AccountScope? = null): MutationReceipt<ListMeta> = onAccountOf(account) { database_, ordered_, epoch_ ->
            val values_ = buildJsonObject {
                this.put("listKey", jsonValue(listKey))
                this.put("fetchedAt", jsonValue(fetchedAt))
            }
            MutationReceipt(database_, ListMeta, ordered_.create(epoch_, "ListMeta", values_.jsonText(), "{}"))
        }
    }
    suspend fun update(listKey: String? = null, fetchedAt: Long? = null, account: AccountScope? = null): MutationReceipt<ListMeta> = onAccountOf(account) { database_, ordered_, epoch_ ->
        val values_ = buildJsonObject {
            listKey?.let { this.put("listKey", jsonValue(it)) }
            fetchedAt?.let { this.put("fetchedAt", jsonValue(it)) }
        }
        MutationReceipt(database_, ListMeta, ordered_.update(epoch_, this.modelName, this.id, values_.jsonText(), "{}"))
    }
    suspend fun retry(action: String?, source: UploadSource? = null, account: AccountScope? = null): MutationReceipt<ListMeta> = ListMeta.retry(id, action, source, account)
    suspend fun destroy(account: AccountScope? = null): MutationReceipt<ListMeta> = ListMeta.destroy(id, account)
}

@Immutable
data class CachedItem(
    override val id: String,
    val apiId: Long,
    val payload: String,
    val fetchedAt: Long,
    override val sync: SyncInfo = SyncInfo(),
    override val uploads: Map<String, UploadInfo> = emptyMap(),
    override val rowRevision: Long = 0,
    override val estimatedBytes: ULong = 0u
) : DBModel {
    override val modelName get() = "CachedItem"
    companion object : ModelDecoder<CachedItem> {
        override val layout = "6e94cc32fa9a8b58b67eb2db52372f1214ee3b1c50a7ec5e2abfbea977795aad"
        override val modelName = "CachedItem"
        override fun decode(row: WireRow): CachedItem {
            val r = CellReader(row.cells)
            return CachedItem(
                id = row.id,
                apiId = r.req(0, Cell::asInt),
                payload = r.req(1, Cell::asText),
                fetchedAt = r.req(2, Cell::asInt),
                sync = SyncInfo.of(row.sync),
                uploads = row.uploads.associate { it.action to UploadInfo.of(it.upload) },
                rowRevision = row.revision,
                estimatedBytes = row.estimatedBytes,
            )
        }

        val apiId = Column<CachedItem, Long>("apiId")
        val payload = Column<CachedItem, String>("payload")
        val fetchedAt = Column<CachedItem, Long>("fetchedAt")
        fun where(condition: Condition) = Query("CachedItem", this).where(condition)
        fun ids(ids: List<String>) = idsQuery("CachedItem", this, ids)
        suspend fun create(apiId: Long, payload: String, fetchedAt: Long, account: AccountScope? = null): MutationReceipt<CachedItem> = onAccountOf(account) { database_, ordered_, epoch_ ->
            val values_ = buildJsonObject {
                this.put("apiId", jsonValue(apiId))
                this.put("payload", jsonValue(payload))
                this.put("fetchedAt", jsonValue(fetchedAt))
            }
            MutationReceipt(database_, CachedItem, ordered_.create(epoch_, "CachedItem", values_.jsonText(), "{}"))
        }
    }
    suspend fun update(apiId: Long? = null, payload: String? = null, fetchedAt: Long? = null, account: AccountScope? = null): MutationReceipt<CachedItem> = onAccountOf(account) { database_, ordered_, epoch_ ->
        val values_ = buildJsonObject {
            apiId?.let { this.put("apiId", jsonValue(it)) }
            payload?.let { this.put("payload", jsonValue(it)) }
            fetchedAt?.let { this.put("fetchedAt", jsonValue(it)) }
        }
        MutationReceipt(database_, CachedItem, ordered_.update(epoch_, this.modelName, this.id, values_.jsonText(), "{}"))
    }
    suspend fun retry(action: String?, source: UploadSource? = null, account: AccountScope? = null): MutationReceipt<CachedItem> = CachedItem.retry(id, action, source, account)
    suspend fun destroy(account: AccountScope? = null): MutationReceipt<CachedItem> = CachedItem.destroy(id, account)
}

val modelsJSON = """{"models":[{"key":"HistoryEntry","fields":[{"name":"id","kind":{"type":"scalar","kind":"id"},"nullable":false,"optional":false,"default":null,"indexed":false,"id_from_parent":null,"from":null,"app_type":null,"merge":null},{"name":"apiId","kind":{"type":"scalar","kind":"int"},"nullable":false,"optional":false,"default":null,"indexed":false,"id_from_parent":null,"from":null,"app_type":null,"merge":null},{"name":"title","kind":{"type":"scalar","kind":"str"},"nullable":true,"optional":false,"default":null,"indexed":false,"id_from_parent":null,"from":null,"app_type":null,"merge":null},{"name":"poster","kind":{"type":"scalar","kind":"str"},"nullable":true,"optional":false,"default":null,"indexed":false,"id_from_parent":null,"from":null,"app_type":null,"merge":null},{"name":"year","kind":{"type":"scalar","kind":"int"},"nullable":true,"optional":false,"default":null,"indexed":false,"id_from_parent":null,"from":null,"app_type":null,"merge":null},{"name":"time","kind":{"type":"scalar","kind":"int"},"nullable":false,"optional":false,"default":0,"indexed":false,"id_from_parent":null,"from":null,"app_type":null,"merge":null},{"name":"duration","kind":{"type":"scalar","kind":"int"},"nullable":false,"optional":false,"default":0,"indexed":false,"id_from_parent":null,"from":null,"app_type":null,"merge":null},{"name":"finished","kind":{"type":"scalar","kind":"bool"},"nullable":false,"optional":false,"default":false,"indexed":false,"id_from_parent":null,"from":null,"app_type":null,"merge":null},{"name":"lastSeen","kind":{"type":"scalar","kind":"int"},"nullable":false,"optional":false,"default":0,"indexed":true,"id_from_parent":null,"from":null,"app_type":null,"merge":null},{"name":"mediaId","kind":{"type":"scalar","kind":"int"},"nullable":false,"optional":false,"default":0,"indexed":false,"id_from_parent":null,"from":null,"app_type":null,"merge":null},{"name":"itemType","kind":{"type":"scalar","kind":"str"},"nullable":true,"optional":false,"default":null,"indexed":false,"id_from_parent":null,"from":null,"app_type":null,"merge":null},{"name":"season","kind":{"type":"scalar","kind":"int"},"nullable":false,"optional":false,"default":0,"indexed":false,"id_from_parent":null,"from":null,"app_type":null,"merge":null},{"name":"episode","kind":{"type":"scalar","kind":"int"},"nullable":false,"optional":false,"default":0,"indexed":false,"id_from_parent":null,"from":null,"app_type":null,"merge":null}],"associations":[],"relations":[{"name":"recent","by_columns":[],"text_params":[],"remote":null,"is_global":true,"sort":{"fields":[{"column":"lastSeen","direction":"desc"}]},"joins_events":false,"joins_created":false}],"indexes":[["apiId"],["mediaId"]],"actions":[],"ephemeral":[],"storage":"local","expire_after":null,"listens":[]},{"key":"ListEntry","fields":[{"name":"id","kind":{"type":"scalar","kind":"id"},"nullable":false,"optional":false,"default":null,"indexed":false,"id_from_parent":null,"from":null,"app_type":null,"merge":null},{"name":"listKey","kind":{"type":"scalar","kind":"str"},"nullable":false,"optional":false,"default":null,"indexed":false,"id_from_parent":null,"from":null,"app_type":null,"merge":null},{"name":"position","kind":{"type":"scalar","kind":"int"},"nullable":false,"optional":false,"default":null,"indexed":false,"id_from_parent":null,"from":null,"app_type":null,"merge":null},{"name":"apiId","kind":{"type":"scalar","kind":"int"},"nullable":false,"optional":false,"default":null,"indexed":false,"id_from_parent":null,"from":null,"app_type":null,"merge":null},{"name":"payload","kind":{"type":"raw"},"nullable":false,"optional":false,"default":null,"indexed":false,"id_from_parent":null,"from":null,"app_type":null,"merge":null}],"associations":[],"relations":[],"indexes":[["listKey"]],"actions":[],"ephemeral":[],"storage":"local","expire_after":null,"listens":[]},{"key":"ListMeta","fields":[{"name":"id","kind":{"type":"scalar","kind":"id"},"nullable":false,"optional":false,"default":null,"indexed":false,"id_from_parent":null,"from":null,"app_type":null,"merge":null},{"name":"listKey","kind":{"type":"scalar","kind":"str"},"nullable":false,"optional":false,"default":null,"indexed":false,"id_from_parent":null,"from":null,"app_type":null,"merge":null},{"name":"fetchedAt","kind":{"type":"scalar","kind":"int"},"nullable":false,"optional":false,"default":null,"indexed":false,"id_from_parent":null,"from":null,"app_type":null,"merge":null}],"associations":[],"relations":[],"indexes":[["listKey"]],"actions":[],"ephemeral":[],"storage":"local","expire_after":null,"listens":[]},{"key":"CachedItem","fields":[{"name":"id","kind":{"type":"scalar","kind":"id"},"nullable":false,"optional":false,"default":null,"indexed":false,"id_from_parent":null,"from":null,"app_type":null,"merge":null},{"name":"apiId","kind":{"type":"scalar","kind":"int"},"nullable":false,"optional":false,"default":null,"indexed":false,"id_from_parent":null,"from":null,"app_type":null,"merge":null},{"name":"payload","kind":{"type":"scalar","kind":"str"},"nullable":false,"optional":false,"default":null,"indexed":false,"id_from_parent":null,"from":null,"app_type":null,"merge":null},{"name":"fetchedAt","kind":{"type":"scalar","kind":"int"},"nullable":false,"optional":false,"default":null,"indexed":false,"id_from_parent":null,"from":null,"app_type":null,"merge":null}],"associations":[],"relations":[],"indexes":[["apiId"]],"actions":[],"ephemeral":[],"storage":"local","expire_after":null,"listens":[]}],"operations":[]}"""

