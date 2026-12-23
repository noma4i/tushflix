package pub.tushflix.api

import okhttp3.Call
import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException
import java.io.InterruptedIOException
import java.util.concurrent.TimeUnit

private const val TOO_MANY_REQUESTS = 429
private val REPEAT_WAITS_MS = longArrayOf(1_000L, 2_000L, 4_000L)
private const val MAX_RETRY_AFTER_SECONDS = 10L
private const val CANCEL_SLICE_MS = 50L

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
 */
internal class RateLimitRetry(
    private val wait: (Call, Long) -> Unit,
    private val log: (String) -> Unit,
) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        var response = chain.proceed(request)
        var repeat = 1
        while (response.code == TOO_MANY_REQUESTS) {
            val ms = retryWaitMs(repeat++, response.header("Retry-After")) ?: break
            response.close()
            log("API 429: repeat in $ms ms, ${request.url.encodedPath}")
            wait(chain.call(), ms)
            response = chain.proceed(request)
        }
        return response
    }
}
