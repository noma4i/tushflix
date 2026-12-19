package pub.tushflix.ui

import android.os.Bundle
import android.util.Log
import android.view.View
import android.widget.TextView
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.noma4i.dblayer.models.ListEntry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import pub.tushflix.R
import pub.tushflix.TushflixApp
import pub.tushflix.data.DblayerStore
import pub.tushflix.data.Ttl
import pub.tushflix.model.Comment

/**
 * Comments of an item, local-first: stored comments render at once, edits apply in place.
 * Author as title, date and message preview as meta.
 */
class CommentsActivity : FragmentActivity() {

    private lateinit var list: RecyclerView
    private lateinit var emptyView: TextView
    private lateinit var applier: ProjectionApplier<ListEntry, Comment>
    private var syncFailed: Boolean? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_list)
        findViewById<TextView>(R.id.screen_title).setText(R.string.comments_title)
        list = findViewById(R.id.screen_list)
        emptyView = findViewById(R.id.screen_empty)
        list.layoutManager = LinearLayoutManager(this)
        attachTouchFocusSync(list)
        load()
    }

    private fun load() {
        val itemId = intent.getIntExtra("item_id", 0)
        if (itemId <= 0) {
            emptyView.setText(R.string.error_server)
            emptyView.visibility = View.VISIBLE
            return
        }
        val app = application as TushflixApp
        val items = mutableListOf<Comment>()
        val adapter = SimpleRowAdapter(
            rows = items,
            toRow = { comment ->
                (comment.user?.name ?: "") to preview(comment.created ?: "", comment.message ?: "")
            },
            onClick = { },
        )
        list.adapter = adapter
        applier = ProjectionApplier(
            notifier = adapter.asNotifier(),
            map = { app.localCatalog.decode(it.payload, Comment.serializer()) },
            key = ::entryKey,
            items = items,
        )
        val key = "comments:$itemId"
        lifecycleScope.launch {
            DblayerStore.ready.await()
            val local = app.localCatalog
            try {
                val stream = local.listStream(key, this)
                launch {
                    stream.projection.collect {
                        applier.deliverProjection(it)
                        showState()
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "open stream failed: $key", e)
            }
            val result = local.syncList(key, Ttl.COMMENTS) {
                app.apiClient.catalog.getItemComments(itemId).comments.orEmpty()
                    .map { local.encode(it, Comment.serializer()) }
            }
            result.exceptionOrNull()?.let { Log.w(TAG, "sync failed: $key", it) }
            syncFailed = result.isFailure
            showState()
        }
    }

    private fun preview(date: String, message: String): String {
        val text = message.replace('\n', ' ').trim()
        val cut = if (text.length > 90) text.take(90) + "…" else text
        return listOf(date, cut).filter { it.isNotBlank() }.joinToString(" · ")
    }

    /** Text only when nothing is stored: error after a failed first fetch, empty after a good one. */
    private fun showState() {
        val failed = syncFailed
        if (applier.items.isNotEmpty() || failed == null) {
            emptyView.visibility = View.GONE
            return
        }
        emptyView.setText(if (failed) R.string.error_server else R.string.comments_empty)
        emptyView.visibility = View.VISIBLE
    }

    private companion object {
        const val TAG = "TushflixComments"
    }
}
