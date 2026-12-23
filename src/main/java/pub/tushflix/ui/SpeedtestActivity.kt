package pub.tushflix.ui

import android.os.Bundle
import android.widget.Button
import android.widget.TextView
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import pub.tushflix.R
import pub.tushflix.TushflixApp
import pub.tushflix.api.ApiClient
import pub.tushflix.net.Network
import pub.tushflix.ui.components.ImageSizes
import java.util.concurrent.TimeUnit

/**
 * Speed check: API round trip and poster download speed from the CDN.
 */
class SpeedtestActivity : TushflixActivity() {

    private lateinit var apiRow: TextView
    private lateinit var cdnRow: TextView
    private lateinit var runButton: Button
    private val client = Network.client.newBuilder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)
        findViewById<TextView>(R.id.screen_title).setText(R.string.speedtest_title)
        apiRow = findViewById(R.id.settings_user)
        cdnRow = findViewById(R.id.settings_subscription)
        findViewById<TextView>(R.id.settings_version).visibility = android.view.View.GONE
        runButton = findViewById(R.id.settings_logout)
        runButton.setText(R.string.speedtest_run)
        runButton.setOnClickListener { run() }
    }

    private fun run() {
        runButton.isEnabled = false
        apiRow.setText(R.string.loading)
        cdnRow.setText("")
        val app = application as TushflixApp
        lifecycleScope.launch {
            try {
                val apiMs = measureApi(app)
                apiRow.text = getString(R.string.speedtest_api, apiMs)
                val cdn = measureCdn(app)
                cdnRow.text = getString(R.string.speedtest_cdn, cdn)
            } catch (_: Exception) {
                cdnRow.setText(R.string.error_server)
            } finally {
                runButton.isEnabled = true
            }
        }
    }

    private suspend fun measureApi(app: TushflixApp): Long = withContext(Dispatchers.IO) {
        // The API client of the app, so the measured address is the one the app uses.
        val api = app.apiClient.http.newBuilder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
        var total = 0L
        repeat(3) {
            val started = System.nanoTime()
            api.newCall(Request.Builder().url("${ApiClient.BASE_URL}/api/v1/items/main?page=1").build())
                .execute().use { response -> response.body?.string() }
            total += (System.nanoTime() - started) / 1_000_000
        }
        total / 3
    }

    private suspend fun measureCdn(app: TushflixApp): String = withContext(Dispatchers.IO) {
        val items = app.apiClient.catalog.getItems(type = "movie", page = 1).items ?: emptyList()
        val url = ImageSizes.detailPoster(items.firstOrNull()?.posters)
        if (url == null) return@withContext getString(R.string.error_server)
        val started = System.nanoTime()
        val bytes = client.newCall(Request.Builder().url(url).build()).execute().use { response ->
            response.body?.bytes() ?: ByteArray(0)
        }
        val elapsedSec = (System.nanoTime() - started) / 1_000_000_000.0
        if (elapsedSec <= 0 || bytes.isEmpty()) return@withContext getString(R.string.error_server)
        val mibPerSec = bytes.size / (1024.0 * 1024.0) / elapsedSec
        "%.2f".format(mibPerSec)
    }
}