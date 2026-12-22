package pub.tushflix.update

import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

class UpdateClientTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val server = MockWebServer()
    private val json = Json { ignoreUnknownKeys = true }

    @After
    fun stop() = server.shutdown()

    private fun client() = UpdateClient(OkHttpClient(), json, server.url("/latest").toString())

    private fun sha256(text: String) =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

    private fun info(sha256: String, size: Long) =
        UpdateInfo("1.2.0", 10200, server.url("/apk").toString(), size, sha256, emptyList())

    @Test
    fun checkReadsTheLatestRelease() = runBlocking {
        server.enqueue(
            MockResponse().setBody(
                """{"tag_name":"1.2.0","body":"- one","id":5,"assets":[{"name":"tushflix-1.2.0.apk",
                    |"size":3,"digest":"sha256:ab","browser_download_url":"https://host/a"}]}""".trimMargin(),
            ),
        )
        val result = client().check(10101, debug = false)
        assertEquals(listOf(NoteGroup(null, listOf("one"))), (result as CheckResult.Newer).info.notes)
        assertEquals("Tushflix", server.takeRequest().getHeader("User-Agent"))
    }

    @Test
    fun missingRepositoryAndOfflineAreFailed() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(404))
        assertEquals(CheckResult.Failed, client().check(1, debug = false))
        val offline = client()
        server.shutdown()
        assertEquals(CheckResult.Failed, offline.check(1, debug = false))
    }

    @Test
    fun downloadKeepsOnlyTheAnnouncedFile() = runBlocking {
        val dir = folder.newFolder("update")
        File(dir, "old.apk").writeText("old")
        server.enqueue(MockResponse().setBody("payload"))
        val result = client().download(info(sha256("payload"), 7), dir) {}
        assertEquals("payload", (result as DownloadResult.Done).file.readText())
        assertEquals(listOf(result.file), dir.listFiles()!!.toList())
    }

    @Test
    fun wrongContentIsDeleted() = runBlocking {
        val dir = folder.newFolder("update")
        val cases = listOf(
            // Digest mismatch, longer than announced, shorter than announced.
            Triple("payload", info(sha256("other"), 7), Failure.CORRUPT),
            Triple("payload", info(sha256("payload"), 3), Failure.CORRUPT),
            Triple("payload", info(sha256("payload"), 9), Failure.NETWORK),
        )
        cases.forEach { (body, announced, failure) ->
            server.enqueue(MockResponse().setBody(body))
            assertEquals(DownloadResult.Failed(failure), client().download(announced, dir) {})
            assertEquals(0, dir.listFiles()!!.size)
        }
    }

    @Test
    fun anAnswerWithoutTheFileCarriesItsCode() = runBlocking {
        val dir = folder.newFolder("update")
        server.enqueue(MockResponse().setResponseCode(404))
        assertEquals(DownloadResult.Failed(Failure.HTTP, 404L), client().download(info("ab", 7), dir) {})
        assertEquals(0, dir.listFiles()!!.size)
    }

    @Test
    fun cancelStopsAndDeletes() = runBlocking {
        val dir = folder.newFolder("update")
        server.enqueue(MockResponse().setBody("x".repeat(100_000)).throttleBody(1000, 200, TimeUnit.MILLISECONDS))
        var received = 0L
        val job = launch { client().download(info("ab", 100_000), dir) { received = it } }
        while (received == 0L) delay(20)
        job.cancelAndJoin()
        assertTrue(dir.listFiles()!!.isEmpty())
    }
}
