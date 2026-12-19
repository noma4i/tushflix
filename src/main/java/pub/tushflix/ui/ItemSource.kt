package pub.tushflix.ui

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import pub.tushflix.api.ApiClient
import pub.tushflix.data.DblayerStore
import pub.tushflix.data.LocalCatalog
import pub.tushflix.data.Ttl
import pub.tushflix.model.Item

private const val TAG = "TushflixItemSource"

/**
 * Fetches the item [itemId] from REST and stores it when the stored row is older than [ttlMs]
 * (0 = forced refresh); a stored change reaches every [collectStoredItem] collector.
 */
internal suspend fun syncStoredItem(
    local: LocalCatalog,
    api: ApiClient,
    itemId: Int,
    ttlMs: Long,
): Result<Unit> = local.syncItem(itemId.toLong(), ttlMs) {
    local.encode(api.catalog.getItemDetails(itemId).item!!, Item.serializer())
}

/**
 * Local-first item reader shared by the item screens: opens the item stream, passes every stored
 * row to [onItem] (first delivery = stored or just fetched row, later ones = stored changes), then
 * syncs the row once with [Ttl.ITEM]. Returns the sync result; the caller shows an error only when
 * it failed and [onItem] never ran. Collection ends with [scope].
 */
internal suspend fun collectStoredItem(
    scope: CoroutineScope,
    local: LocalCatalog,
    api: ApiClient,
    itemId: Int,
    onItem: (Item) -> Unit,
): Result<Unit> = collectStoredRow(scope, local, api, itemId, Ttl.ITEM) { item, _ -> onItem(item) }

/**
 * [collectStoredItem] with the sync window [ttlMs] and the row's fetchedAt passed to [onItem], for
 * callers that judge the age of the stored data (stream URL tokens).
 */
internal suspend fun collectStoredRow(
    scope: CoroutineScope,
    local: LocalCatalog,
    api: ApiClient,
    itemId: Int,
    ttlMs: Long,
    onItem: (Item, Long?) -> Unit,
): Result<Unit> {
    DblayerStore.ready.await()
    try {
        val stream = local.itemStream(itemId.toLong(), scope)
        scope.launch {
            stream.projection.collect { delivery ->
                val row = delivery.rows.firstOrNull() ?: return@collect
                try {
                    onItem(local.decodeItem(row.payload), row.fetchedAt)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "decode failed item=$itemId", e)
                }
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.e(TAG, "open stream failed item=$itemId", e)
    }
    return syncStoredItem(local, api, itemId, ttlMs)
}
