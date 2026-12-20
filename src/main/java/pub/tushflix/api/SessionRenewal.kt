package pub.tushflix.api

import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpSend
import io.ktor.client.plugins.plugin
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.header
import io.ktor.client.request.takeFrom
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode

/** What the main API client asks when the server answers 401. The session owner is AuthRepository. */
interface SessionHandler {
    /** The server rejected [rejectedToken]. Returns the token to repeat the request with, or null for no repeat. */
    suspend fun refreshAfterUnauthorized(rejectedToken: String?): String?

    /** The repeated request got 401 again with the renewed token. */
    fun onRepeatRejected()
}

/**
 * 401 on a request -> [SessionHandler] renews the session -> the same request repeats once
 * with the new token. [onToken] receives the token the repeat used.
 */
fun HttpClient.installSessionRenewal(handler: () -> SessionHandler?, onToken: (String) -> Unit) {
    plugin(HttpSend).intercept { request ->
        val first = execute(request)
        if (first.response.status != HttpStatusCode.Unauthorized) return@intercept first
        val sessionHandler = handler() ?: return@intercept first
        val sent = request.headers[HttpHeaders.Authorization]?.removePrefix("Bearer ")
        val fresh = sessionHandler.refreshAfterUnauthorized(sent) ?: return@intercept first
        onToken(fresh)
        // Free the connection of the discarded answer.
        runCatching { first.response.bodyAsText() }
        val repeat = HttpRequestBuilder().takeFrom(request)
        repeat.headers.remove(HttpHeaders.Authorization)
        repeat.header(HttpHeaders.Authorization, "Bearer $fresh")
        val second = execute(repeat)
        if (second.response.status == HttpStatusCode.Unauthorized) sessionHandler.onRepeatRejected()
        second
    }
}
