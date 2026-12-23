package pub.tushflix.api

import kotlinx.coroutines.delay
import okhttp3.Call
import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException
import java.io.InterruptedIOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

private const val TOO_MANY_REQUESTS = 429
private val REPEAT_WAITS_MS = longArrayOf(1_000L, 2_000L, 4_000L)
private const val MAX_RETRY_AFTER_SECONDS = 10L
private const val CANCEL_SLICE_MS = 50L
private const val CALM_MS = 5_000L
private const val MAX_BACKGROUND_WAIT_MS = 30_000L
private const val CALM_CHECK_MS = 500L

/**
 * How long the background still waits before its next requests, 0 = go (spec M1.1k). [waiting]
 * requests wait after a 429 now, the last 429 came [sinceRefusalMs] ago (null = never), and the
 * background has waited [waitedMs] of its 30 s already.
 */
internal fun backgroundWaitMs(waiting: Int, sinceRefusalMs: Long?, waitedMs: Long): Long {
    val calmLeft = when {
        waiting > 0 -> CALM_MS
        sinceRefusalMs == null -> 0L
        else -> CALM_MS - sinceRefusalMs
    }
    return minOf(calmLeft, MAX_BACKGROUND_WAIT_MS - waitedMs).coerceAtLeast(0L)
}

/**
 * The wait before repeat number [repeat] (1 is the first one), or null when there is no more repeat.
 * [retryAfter] counts only as a number of seconds (spec M1.1k).
 */
internal fun retryWaitMs(repeat: Int, retryAfter: String?): Long? {
    val step = REPEAT_WAITS_MS.getOrNull(repeat - 1) ?: return null
    val seconds = retryAfter?.trim()?.toLongOrNull()?.takeIf { it >= 0 } ?: return step
    return TimeUnit.SECONDS.toMillis(minOf(seconds, MAX_RETRY_AFTER_SECONDS))
}

/** Sleeps [ms]; a cancelled [call] ends the sleep with an IOException. */
internal fun waitUnlessCanceled(call: Call, ms: Long) {
    val end = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(ms)
    try {
        while (true) {
            if (call.isCanceled()) throw IOException("Canceled")
            val left = TimeUnit.NANOSECONDS.toMillis(end - System.nanoTime())
            if (left <= 0) return
            Thread.sleep(minOf(left, CANCEL_SLICE_MS))
        }
    } catch (e: InterruptedException) {
        Thread.currentThread().interrupt()
        throw InterruptedIOException().initCause(e)
    }
}

/**
 * Sends a request again after a 429 answer (spec M1.1k): the server has not run it, so every method
 * repeats. After the last repeat the 429 goes on. Add it before [ApiAddresses].
 *
 * It also knows whether the limit is reached now, so that the background gives way: see [awaitQuiet].
 */
internal class RateLimitRetry(
    private val wait: (Call, Long) -> Unit,
    private val log: (String) -> Unit,
    private val nowMs: () -> Long = { TimeUnit.NANOSECONDS.toMillis(System.nanoTime()) },
    private val pause: suspend (Long) -> Unit = { delay(it) },
) : Interceptor {

    private val waiting = AtomicInteger()

    @Volatile
    private var lastRefusalMs: Long? = null

    /** Requests refused with a 429 that have no final answer yet. */
    val waitingRequests: Int get() = waiting.get()

    /**
     * Returns when no request waits after a 429 and the last 429 is 5 s old, or after 30 s. Only for
     * the background: a request of a screen never calls it.
     */
    suspend fun awaitQuiet() {
        val start = nowMs()
        while (true) {
            val now = nowMs()
            val left = backgroundWaitMs(waiting.get(), lastRefusalMs?.let { now - it }, now - start)
            if (left <= 0) return
            pause(minOf(left, CALM_CHECK_MS))
        }
    }

    override fun intercept(chain: Interceptor.Chain): Response {
        val response = chain.proceed(chain.request())
        if (response.code != TOO_MANY_REQUESTS) return response
        waiting.incrementAndGet()
        try {
            return repeatRefused(chain, response)
        } finally {
            waiting.decrementAndGet()
        }
    }

    private fun repeatRefused(chain: Interceptor.Chain, refusal: Response): Response {
        val request = chain.request()
        var response = refusal
        var repeat = 1
        while (response.code == TOO_MANY_REQUESTS) {
            lastRefusalMs = nowMs()
            val ms = retryWaitMs(repeat++, response.header("Retry-After")) ?: break
            response.close()
            log("API 429: repeat in $ms ms, ${request.url.encodedPath}")
            wait(chain.call(), ms)
            response = chain.proceed(request)
        }
        return response
    }
}
