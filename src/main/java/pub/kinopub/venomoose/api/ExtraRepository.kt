package pub.kinopub.venomoose.api

import io.ktor.client.*
import io.ktor.client.call.*
import io.ktor.client.request.*

/**
 * Extra API (api2/v1.1). No Bearer token.
 * Source: ExtraInterface2.java (decompiled).
 */
class ExtraRepository(
    private val client: HttpClient
) {

    suspend fun getInCollections(id: Int): CollectionListResponse =
        client.get("${ApiClient.BASE_URL}/api2/v1.1/items/collections/$id").body()

    suspend fun getItem(id: Int): SingleItemResponse =
        client.get("${ApiClient.BASE_URL}/api2/v1.1/items/$id").body()

    suspend fun search(q: String): PaginationResponse =
        client.get("${ApiClient.BASE_URL}/api2/v1.1/items/search") {
            parameter("q", q)
        }.body()

    suspend fun addNotification(id: Int, deviceToken: String): NotificationResponse =
        client.get("${ApiClient.BASE_URL}/api2/v1.1/notifications/add/$id") {
            parameter("device_token", deviceToken)
        }.body()

    suspend fun checkNotification(id: Int, deviceToken: String): NotificationResponse =
        client.get("${ApiClient.BASE_URL}/api2/v1.1/notifications/$id") {
            parameter("device_token", deviceToken)
        }.body()

    suspend fun deleteNotification(id: Int, deviceToken: String): NotificationResponse =
        client.get("${ApiClient.BASE_URL}/api2/v1.1/notifications/delete/$id") {
            parameter("device_token", deviceToken)
        }.body()
}