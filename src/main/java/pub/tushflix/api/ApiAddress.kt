package pub.tushflix.api

import android.content.Context
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Dispatcher
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import java.io.IOException
import java.io.InterruptedIOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** The API addresses in rank order (spec M1.1h). The dot at the end of the last one is part of it. */
internal val API_ADDRESSES: List<HttpUrl> = listOf(
    ApiClient.BASE_URL,
    "http://cdn-service.online",
    "http://cdn-service.online.",
).map { it.toHttpUrl() }

private const val CHOICE_TTL_MS = 24 * 60 * 60_000L
private const val SELECTION_PAUSE_MS = 30_000L
private const val PROBE_TIMEOUT_SECONDS = 5L
private const val PROBE_PATH = "api/v1/genres"
private const val PROBE_BODY_LIMIT = 64 * 1024L
private const val CANCEL_CHECK_MS = 50L

/** The address that a selection chose, and the wall clock time of the choice. */
internal data class AddressChoice(val rank: Int, val chosenAtMs: Long)

internal interface AddressStore {
    fun load(): AddressChoice?
    fun save(choice: AddressChoice)
}

/** Keeps the rank and the time of the choice, nothing else. */
internal class PrefsAddressStore(context: Context) : AddressStore {

    private val prefs by lazy { context.getSharedPreferences("tushflix_api", Context.MODE_PRIVATE) }

    override fun load(): AddressChoice? =
        if (prefs.contains(RANK)) AddressChoice(prefs.getInt(RANK, 0), prefs.getLong(AT, 0L)) else null

    override fun save(choice: AddressChoice) {
        prefs.edit().putInt(RANK, choice.rank).putLong(AT, choice.chosenAtMs).apply()
    }

    private companion object {
        const val RANK = "rank"
        const val AT = "at"
    }
}

/** The rank to use now: a choice is valid for 24 h, then rank 0 again. A clock set back ends it too. */
internal fun rankNow(choice: AddressChoice?, nowMs: Long): Int =
    if (choice != null && nowMs - choice.chosenAtMs in 0 until CHOICE_TTL_MS) choice.rank else 0

internal fun selectionPaused(unchangedAtMs: Long?, nowMs: Long): Boolean =
    unchangedAtMs != null && nowMs - unchangedAtMs < SELECTION_PAUSE_MS

/** [decided] with a null [rank] = no address works. */
internal data class RankPick(val decided: Boolean, val rank: Int?)

/** The working address of the highest rank, as soon as the probes that answered settle it. */
internal fun pickRank(candidates: List<Int>, works: Map<Int, Boolean>): RankPick {
    for (rank in candidates) {
        val answer = works[rank] ?: return RankPick(decided = false, rank = null)
        if (answer) return RankPick(decided = true, rank = rank)
    }
    return RankPick(decided = true, rank = null)
}

/** A foreign answer: it ends (or redirects to) a host that is no API address, or it is a web page. */
internal fun isForeign(response: Response, apiHosts: Set<String>): Boolean {
    val redirect = if (response.isRedirect) response.header("Location")?.let { response.request.url.resolve(it) } else null
    val finalUrl = redirect ?: response.request.url
    if (finalUrl.host !in apiHosts) return true
    return response.isSuccessful && response.body.contentType()?.let { it.type == "text" && it.subtype == "html" } == true
}

/** A repeated POST or toggle could act twice, so only a request that reached no server or a plain GET repeats. */
internal fun mayRepeat(method: String, path: String, reachedServer: Boolean): Boolean =
    !reachedServer || (method == "GET" && "toggle" !in path)

/**
 * Sends every request for an API address to the current one and moves to another address when it
 * fails (spec M1.1h). Add it as an application interceptor and [reachedMarker] as a network one.
 * [probeBase] must not have this interceptor.
 */
internal class ApiAddresses(
    private val addresses: List<HttpUrl>,
    probeBase: OkHttpClient,
    private val store: AddressStore,
    private val wallMs: () -> Long,
    private val monotonicMs: () -> Long,
    private val log: (String) -> Unit,
) : Interceptor {

    private class Reached {
        @Volatile
        var server = false
    }

    private class Selection(val failedRank: Int, val candidates: List<Int>) {
        val done = CountDownLatch(1)
        /** Written before [done] opens; null = no address works. */
        var chosen: Int? = null
        val works = HashMap<Int, Boolean>()
        val probes = ArrayList<Call>()
    }

    private sealed interface Attempt {
        class Answered(val response: Response) : Attempt
        class Failed(val error: IOException, val reachedServer: Boolean) : Attempt
    }

    /** Runs only when a connection, its TLS handshake included, was given to the request. */
    val reachedMarker = Interceptor { chain ->
        chain.request().tag(Reached::class.java)?.server = true
        chain.proceed(chain.request())
    }

    // An own dispatcher: waiting calls fill the per-host limit of the shared one and would hold the probes back.
    private val probeClient = probeBase.newBuilder()
        .dispatcher(Dispatcher())
        .callTimeout(PROBE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    private val apiHosts = addresses.map { it.host }.toSet()

    private var choice: AddressChoice? = store.load()?.takeIf { it.rank in addresses.indices }
    private var running: Selection? = null
    private var unchangedSelectionAtMs: Long? = null

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (!isApi(request.url)) return chain.proceed(request)
        val rank = currentRank()
        val failed = when (val first = attempt(chain, request, rank)) {
            is Attempt.Answered -> return first.response
            is Attempt.Failed -> first
        }
        if (chain.call().isCanceled()) throw failed.error
        val next = selectedRank(rank, chain.call()) ?: throw failed.error
        if (!mayRepeat(request.method, request.url.encodedPath, failed.reachedServer)) throw failed.error
        return when (val second = attempt(chain, request, next)) {
            is Attempt.Answered -> second.response
            is Attempt.Failed -> throw second.error
        }
    }

    private fun isApi(url: HttpUrl) =
        addresses.any { it.scheme == url.scheme && it.host == url.host && it.port == url.port }

    internal fun addressed(url: HttpUrl, rank: Int): HttpUrl {
        val address = addresses[rank]
        return url.newBuilder().scheme(address.scheme).host(address.host).port(address.port).build()
    }

    private fun attempt(chain: Interceptor.Chain, request: Request, rank: Int): Attempt {
        val reached = Reached()
        val sent = request.newBuilder()
            .url(addressed(request.url, rank))
            .tag(Reached::class.java, reached)
            .build()
        return try {
            val response = chain.proceed(sent)
            if (isForeign(response, apiHosts)) {
                response.close()
                Attempt.Failed(IOException("foreign answer of the API address"), reached.server)
            } else {
                // The body is read here, so a connection lost inside it is a failure of the address too.
                val type = response.body.contentType()
                val bytes = response.body.use { it.bytes() }
                Attempt.Answered(response.newBuilder().body(bytes.toResponseBody(type)).build())
            }
        } catch (e: IOException) {
            Attempt.Failed(e, reached.server)
        }
    }

    @Synchronized
    private fun currentRank(): Int = rankNow(choice, wallMs())

    /**
     * The address for a request that failed at [failedRank], the same one included, or null when there
     * is none. Waits for the selection.
     */
    private fun selectedRank(failedRank: Int, call: Call): Int? {
        var started: Selection? = null
        val selection = synchronized(this) {
            val current = currentRank()
            if (current != failedRank) return current
            running ?: run {
                if (selectionPaused(unchangedSelectionAtMs, monotonicMs())) return null
                Selection(failedRank, addresses.indices.toList()).also {
                    running = it
                    started = it
                }
            }
        }
        started?.let { probe(it) }
        await(selection, call)
        return selection.chosen
    }

    private fun await(selection: Selection, call: Call) {
        try {
            while (!selection.done.await(CANCEL_CHECK_MS, TimeUnit.MILLISECONDS)) {
                if (call.isCanceled()) throw IOException("Canceled")
            }
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw InterruptedIOException().initCause(e)
        }
    }

    private fun probe(selection: Selection) {
        val probes = selection.candidates.map { rank ->
            val url = addresses[rank].newBuilder().addPathSegments(PROBE_PATH).build()
            rank to probeClient.newCall(Request.Builder().url(url).build())
        }
        synchronized(this) { probes.forEach { selection.probes.add(it.second) } }
        for ((rank, probe) in probes) {
            probe.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) = answer(selection, rank, works = false)

                override fun onResponse(call: Call, response: Response) {
                    val works = response.use { runCatching { isApiAnswer(it) }.getOrDefault(false) }
                    answer(selection, rank, works)
                }
            })
        }
    }

    /** Without a token the API answers 401 with JSON. */
    private fun isApiAnswer(response: Response): Boolean =
        response.code == 401 && Json.parseToJsonElement(response.peekBody(PROBE_BODY_LIMIT).string()) is JsonObject

    private fun answer(selection: Selection, rank: Int, works: Boolean) {
        var switchedTo: Int? = null
        val unused = synchronized(this) {
            if (running !== selection) return
            selection.works[rank] = works
            val pick = pickRank(selection.candidates, selection.works)
            if (!pick.decided) return
            running = null
            val chosen = pick.rank
            selection.chosen = chosen
            if (chosen == null || chosen == selection.failedRank) {
                unchangedSelectionAtMs = monotonicMs()
            } else {
                unchangedSelectionAtMs = null
                choice = AddressChoice(chosen, wallMs()).also(store::save)
                switchedTo = chosen
            }
            selection.probes.toList()
        }
        switchedTo?.let { log("API address: ${addresses[it].scheme}, rank $it") }
        selection.done.countDown()
        unused.forEach { it.cancel() }
    }
}
