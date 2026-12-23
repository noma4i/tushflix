package pub.tushflix.media

import com.noma4i.medialayer.BodyReader
import com.noma4i.medialayer.FetchRequest
import com.noma4i.medialayer.FetchResponse
import com.noma4i.medialayer.Fetcher
import com.noma4i.medialayer.MediaException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Dispatcher
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import pub.tushflix.net.Network
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

private const val TIMEOUT_SECONDS = 30L
private const val CHUNK_BYTES = 64 * 1024
private const val BUFFER_CHUNKS = 16 // 1 MiB of read-ahead
private const val MAX_REQUESTS = 32

/** One scope for all body pumps: a pump ends with its call, never with the caller. */
private val pumps = CoroutineScope(SupervisorJob() + Dispatchers.IO)

/**
 * Network transport for the core: okhttp, cache owned by MediaLayer.
 * Cancelling the fetch cancels the call; a response that arrives after the
 * cancel is closed, never dropped.
 */
class HttpFetcher(clientProvider: () -> OkHttpClient = { Network.client }) : Fetcher {

    constructor(client: OkHttpClient) : this({ client })

    // Made at the first fetch: the core is opened on the main thread (spec M4.1).
    // Own dispatcher: core fetches never queue behind app API calls on the shared
    // Network.client dispatcher, so the core does not run out of download slots.
    private val client by lazy {
        clientProvider().newBuilder()
            .dispatcher(Dispatcher().apply {
                maxRequests = MAX_REQUESTS
                maxRequestsPerHost = MAX_REQUESTS
            })
            .connectTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .build()
    }

    override suspend fun fetch(request: FetchRequest): FetchResponse {
        val call = client.newCall(request.toOkHttp())
        val response = call.await()
        val headers = HashMap<String, String>()
        response.headers.names().forEach { name -> headers[name] = response.headers[name] ?: "" }
        return FetchResponse(
            status = response.code.toUShort(),
            headers = headers,
            body = CallBodyReader(call, response),
        )
    }

    private fun FetchRequest.toOkHttp(): Request {
        val builder = Request.Builder().url(url)
        val start = rangeStart
        // A whole playlist travels compressed: without this header OkHttp asks for gzip and unpacks the body.
        val compressed = start == null && url.toHttpUrl().encodedPath.endsWith(".m3u8")
        headers.forEach { (name, value) ->
            if (!compressed || !name.equals("Accept-Encoding", ignoreCase = true)) builder.header(name, value)
        }
        if (start != null) builder.header("Range", "bytes=$start-${rangeEnd ?: ""}")
        return builder.build()
    }

    private suspend fun Call.await(): Response = suspendCancellableCoroutine { continuation ->
        continuation.invokeOnCancellation { cancel() }
        enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) =
                continuation.resumeWithException(MediaException.Fetch(e.message ?: e.javaClass.simpleName))

            override fun onResponse(call: Call, response: Response) =
                continuation.resume(response) { _, undelivered, _ -> undelivered.close() }
        })
    }
}

/**
 * Body of one response. A pump reads the stream into a bounded channel;
 * cancelling a read or calling release() cancels the call, which unblocks the pump.
 */
internal class CallBodyReader(private val call: Call, private val response: Response) : BodyReader {

    private val chunks = Channel<ByteArray>(BUFFER_CHUNKS)
    private val released = AtomicBoolean(false)

    init {
        pumps.launch { pump() }
    }

    override suspend fun nextChunk(): ByteArray? {
        if (released.get()) return null
        return try {
            val received = chunks.receiveCatching()
            received.getOrNull() ?: received.exceptionOrNull()?.takeUnless { released.get() }?.let { throw it }
        } catch (cancelled: CancellationException) {
            call.cancel()
            throw cancelled
        }
    }

    override fun release() {
        if (!released.compareAndSet(false, true)) return
        call.cancel()
        chunks.cancel()
        // The pump is the only thread that touches the body: it closes the response when the cancel ends its read.
    }

    private suspend fun pump() {
        try {
            val stream = response.body.byteStream()
            val buffer = ByteArray(CHUNK_BYTES)
            while (true) {
                val read = stream.read(buffer)
                if (read < 0) break
                if (read > 0) chunks.send(buffer.copyOf(read))
            }
            chunks.close()
        } catch (error: IOException) {
            chunks.close(MediaException.Fetch(error.message ?: error.javaClass.simpleName))
        } finally {
            response.close()
        }
    }
}
