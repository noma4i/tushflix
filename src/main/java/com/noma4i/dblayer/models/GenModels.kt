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
    override val sync: SyncInfo = SyncInfo(),
    override val uploads: Map<String, UploadInfo> = emptyMap(),
    override val rowRevision: Long = 0,
    override val estimatedBytes: ULong = 0u
) : DBModel {
    override val modelName get() = "HistoryEntry"
    companion object : ModelDecoder<HistoryEntry> {
        override val layout = "f461bebf3198ee34bead57f718ae41fcd6380eb905ec0f5d28c6176c05129d2e"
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
        fun where(condition: Condition) = Query("HistoryEntry", this).where(condition)
        fun ids(ids: List<String>) = idsQuery("HistoryEntry", this, ids)
        val recent: Query<HistoryEntry> get() {
            var built_ = Query("HistoryEntry", this, relation = "recent", params = buildJsonObject {  })
            built_ = built_.order(Order("time", SortDirection.DESC))
            return built_
        }
        suspend fun create(apiId: Long, title: String? = null, poster: String? = null, year: Long? = null, time: Long? = null, duration: Long? = null, finished: Boolean? = null, account: AccountScope? = null): MutationReceipt<HistoryEntry> = onAccountOf(account) { database_, ordered_, epoch_ ->
            val values_ = buildJsonObject {
                this.put("apiId", jsonValue(apiId))
                title?.let { this.put("title", jsonValue(it)) }
                poster?.let { this.put("poster", jsonValue(it)) }
                year?.let { this.put("year", jsonValue(it)) }
                time?.let { this.put("time", jsonValue(it)) }
                duration?.let { this.put("duration", jsonValue(it)) }
                finished?.let { this.put("finished", jsonValue(it)) }
            }
            MutationReceipt(database_, HistoryEntry, ordered_.create(epoch_, "HistoryEntry", values_.jsonText(), "{}"))
        }
    }
    suspend fun update(apiId: Long? = null, title: GraphQLNullable<String> = GraphQLNullable.Omitted, poster: GraphQLNullable<String> = GraphQLNullable.Omitted, year: GraphQLNullable<Long> = GraphQLNullable.Omitted, time: Long? = null, duration: Long? = null, finished: Boolean? = null, account: AccountScope? = null): MutationReceipt<HistoryEntry> = onAccountOf(account) { database_, ordered_, epoch_ ->
        val values_ = buildJsonObject {
            apiId?.let { this.put("apiId", jsonValue(it)) }
            this.put("title", title)
            this.put("poster", poster)
            this.put("year", year)
            time?.let { this.put("time", jsonValue(it)) }
            duration?.let { this.put("duration", jsonValue(it)) }
            finished?.let { this.put("finished", jsonValue(it)) }
        }
        MutationReceipt(database_, HistoryEntry, ordered_.update(epoch_, this.modelName, this.id, values_.jsonText(), "{}"))
    }
    suspend fun retry(action: String?, source: UploadSource? = null, account: AccountScope? = null): MutationReceipt<HistoryEntry> = HistoryEntry.retry(id, action, source, account)
    suspend fun destroy(account: AccountScope? = null): MutationReceipt<HistoryEntry> = HistoryEntry.destroy(id, account)
}

val modelsJSON = """{"models":[{"key":"HistoryEntry","fields":[{"name":"id","kind":{"type":"scalar","kind":"id"},"nullable":false,"optional":false,"default":null,"indexed":false,"id_from_parent":null,"from":null,"app_type":null,"merge":null},{"name":"apiId","kind":{"type":"scalar","kind":"int"},"nullable":false,"optional":false,"default":null,"indexed":false,"id_from_parent":null,"from":null,"app_type":null,"merge":null},{"name":"title","kind":{"type":"scalar","kind":"str"},"nullable":true,"optional":false,"default":null,"indexed":false,"id_from_parent":null,"from":null,"app_type":null,"merge":null},{"name":"poster","kind":{"type":"scalar","kind":"str"},"nullable":true,"optional":false,"default":null,"indexed":false,"id_from_parent":null,"from":null,"app_type":null,"merge":null},{"name":"year","kind":{"type":"scalar","kind":"int"},"nullable":true,"optional":false,"default":null,"indexed":false,"id_from_parent":null,"from":null,"app_type":null,"merge":null},{"name":"time","kind":{"type":"scalar","kind":"int"},"nullable":false,"optional":false,"default":0,"indexed":true,"id_from_parent":null,"from":null,"app_type":null,"merge":null},{"name":"duration","kind":{"type":"scalar","kind":"int"},"nullable":false,"optional":false,"default":0,"indexed":false,"id_from_parent":null,"from":null,"app_type":null,"merge":null},{"name":"finished","kind":{"type":"scalar","kind":"bool"},"nullable":false,"optional":false,"default":false,"indexed":false,"id_from_parent":null,"from":null,"app_type":null,"merge":null}],"associations":[],"relations":[{"name":"recent","by_columns":[],"text_params":[],"remote":null,"is_global":true,"sort":{"fields":[{"column":"time","direction":"desc"}]},"joins_events":false,"joins_created":false}],"indexes":[["apiId"]],"actions":[],"ephemeral":[],"storage":"local","expire_after":null,"listens":[]}],"operations":[]}"""

