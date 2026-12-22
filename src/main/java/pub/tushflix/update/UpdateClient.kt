package pub.tushflix.update

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

sealed interface CheckResult {
    data class Newer(val info: UpdateInfo) : CheckResult
    data object Latest : CheckResult
    data object Failed : CheckResult
}

sealed interface DownloadResult {
    data class Done(val file: File) : DownloadResult
    data class Failed(val failure: Failure, val detail: Long = 0L) : DownloadResult
}

private const val LATEST_URL = "https://api.github.com/repos/noma4i/tushflix/releases/latest"
private const val USER_AGENT = "Tushflix"
private const val CHECK_TIMEOUT_SECONDS = 10L
private const val BUFFER_BYTES = 64 * 1024
private const val FILE_NAME = "update.apk"
private const val REPORT_MS = 500L
private const val NANOS_PER_MS = 1_000_000L

/** One download thread of the lowest priority (U8). */
private val downloadThread: CoroutineDispatcher by lazy {
    Executors.newSingleThreadExecutor { task ->
        Thread(task, "update-download").apply {
            priority = Thread.MIN_PRIORITY
            isDaemon = true
        }
    }.asCoroutineDispatcher()
}

/** Asks GitHub for the latest release and downloads its file; no token is sent. */
class UpdateClient(
    private val client: OkHttpClient,
    private val json: Json,
    private val latestUrl: String = LATEST_URL,
) {

    /** U1: offline, 404, 403 or an unreadable answer are [CheckResult.Failed]. */
    suspend fun check(installedCode: Int, debug: Boolean): CheckResult = withContext(Dispatchers.IO) {
        try {
            val bounded = client.newBuilder().callTimeout(CHECK_TIMEOUT_SECONDS, TimeUnit.SECONDS).build()
            bounded.newCall(request(latestUrl)).execute().use { response ->
                if (!response.isSuccessful) return@use CheckResult.Failed
                val release = json.decodeFromString(Release.serializer(), response.body.string())
                offerOf(release, installedCode, debug)?.let { CheckResult.Newer(it) } ?: CheckResult.Latest
            }
        } catch (_: IOException) {
            CheckResult.Failed
        } catch (_: IllegalArgumentException) {
            // SerializationException and a malformed url.
            CheckResult.Failed
        }
    }

    /**
     * U4, U5: the file of [info] in [dir], which holds nothing else. The file stays only when its
     * size and SHA-256 are the announced ones; a failure or a cancel deletes it.
     */
    suspend fun download(info: UpdateInfo, dir: File, onProgress: (Long) -> Unit): DownloadResult =
        withContext(downloadThread) {
            dir.deleteRecursively()
            dir.mkdirs()
            val file = File(dir, FILE_NAME)
            val call = client.newCall(request(info.url))
            // Ends a blocked read as soon as the download is cancelled.
            val canceller = launch(Dispatchers.Default) {
                try {
                    awaitCancellation()
                } finally {
                    call.cancel()
                }
            }
            var done = false
            try {
                val digest = MessageDigest.getInstance("SHA-256")
                var written = 0L
                var percent = -1L
                var reportedAt = 0L
                call.execute().use { response ->
                    if (!response.isSuccessful) {
                        return@withContext DownloadResult.Failed(Failure.HTTP, response.code.toLong())
                    }
                    val input = response.body.byteStream()
                    file.outputStream().use { output ->
                        val buffer = ByteArray(BUFFER_BYTES)
                        while (true) {
                            ensureActive()
                            val read = input.read(buffer)
                            if (read < 0) break
                            written += read
                            // Never more on disk than the release announced.
                            if (written > info.size) return@withContext DownloadResult.Failed(Failure.CORRUPT)
                            output.write(buffer, 0, read)
                            digest.update(buffer, 0, read)
                            // U4b: the window changes at least once per second, also on a slow line.
                            val now = written * 100 / info.size
                            val clock = System.nanoTime() / NANOS_PER_MS
                            if (now != percent || clock - reportedAt >= REPORT_MS) {
                                percent = now
                                reportedAt = clock
                                onProgress(written)
                            }
                        }
                    }
                }
                ensureActive()
                if (written < info.size) return@withContext DownloadResult.Failed(Failure.NETWORK)
                val actual = digest.digest().joinToString("") { "%02x".format(it) }
                if (actual != info.sha256) return@withContext DownloadResult.Failed(Failure.CORRUPT)
                done = true
                DownloadResult.Done(file)
            } catch (_: IOException) {
                ensureActive()
                DownloadResult.Failed(Failure.NETWORK)
            } finally {
                canceller.cancel()
                if (!done) file.delete()
            }
        }

    private fun request(url: String) = Request.Builder().url(url).header("User-Agent", USER_AGENT).build()
}
