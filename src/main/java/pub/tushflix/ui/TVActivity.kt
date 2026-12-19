package pub.tushflix.ui

import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.view.View
import android.widget.TextView
import android.widget.Toast
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import pub.tushflix.R
import pub.tushflix.TushflixApp
import pub.tushflix.data.DblayerStore
import pub.tushflix.data.Ttl
import pub.tushflix.model.TVChannel

/**
 * TV channels from the account, local-first: stored rows render at once, edits apply in place.
 * Row plays the channel stream in PlayerActivity.
 */
class TVActivity : FragmentActivity() {

    private lateinit var list: RecyclerView
    private lateinit var emptyView: TextView
    private lateinit var mirror: StreamMirror<TVChannel>
    private var syncFailed: Boolean? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_list)
        findViewById<TextView>(R.id.screen_title).setText(R.string.tv_title)
        list = findViewById(R.id.screen_list)
        emptyView = findViewById(R.id.screen_empty)
        list.layoutManager = LinearLayoutManager(this)
        attachTouchFocusSync(list)
        val app = application as TushflixApp
        val adapter = SimpleRowAdapter(emptyList()) { position ->
            val stream = mirror.models[position].stream.orEmpty()
            if (stream.isNotBlank()) {
                startActivity(Intent(this, PlayerActivity::class.java).apply {
                    putExtra("stream_url", stream)
                })
            } else {
                Toast.makeText(this, R.string.error_server, Toast.LENGTH_SHORT).show()
            }
        }
        list.adapter = adapter
        mirror = StreamMirror(
            decode = { app.localCatalog.decode(it.payload, TVChannel.serializer()) },
            target = object : InPlaceEdits<TVChannel> {
                override fun applyInsert(index: Int, value: TVChannel) = adapter.applyInsert(index, row(value))
                override fun applyRemove(index: Int) = adapter.applyRemove(index)
                override fun applyMove(from: Int, to: Int) = adapter.applyMove(from, to)
                override fun applyRewrite(index: Int, value: TVChannel) = adapter.applyRewrite(index, row(value))
            },
        )
        load(app)
    }

    private fun row(channel: TVChannel) = (channel.name ?: channel.title ?: "") to (channel.current ?: "")

    private fun load(app: TushflixApp) {
        lifecycleScope.launch {
            DblayerStore.ready.await()
            val local = app.localCatalog
            try {
                val stream = local.listStream(KEY, this)
                launch {
                    stream.projection.collect {
                        mirror.deliver(it)
                        showState()
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "open stream failed", e)
            }
            val result = local.syncList(KEY, Ttl.TV) {
                app.apiClient.catalog.getTV().channels.orEmpty()
                    .map { local.encode(it, TVChannel.serializer()) }
            }
            result.exceptionOrNull()?.let { Log.w(TAG, "sync failed", it) }
            syncFailed = result.isFailure
            showState()
        }
    }

    /** Text only when nothing is stored: error after a failed first fetch, empty after a good one. */
    private fun showState() {
        val failed = syncFailed
        if (mirror.models.isNotEmpty() || failed == null) {
            emptyView.visibility = View.GONE
            return
        }
        emptyView.setText(if (failed) R.string.error_server else R.string.tv_empty)
        emptyView.visibility = View.VISIBLE
    }

    private companion object {
        const val TAG = "TushflixTV"
        const val KEY = "tv"
    }
}
