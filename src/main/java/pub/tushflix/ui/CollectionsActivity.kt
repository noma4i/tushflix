package pub.tushflix.ui

import android.content.Intent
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
import pub.tushflix.model.Collection

/**
 * Collections from the account, local-first: stored rows render at once, edits apply in place.
 * Row -> CollectionActivity with items.
 */
class CollectionsActivity : FragmentActivity() {

    private lateinit var list: RecyclerView
    private lateinit var emptyView: TextView
    private lateinit var applier: ProjectionApplier<ListEntry, Collection>
    private var syncFailed: Boolean? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_list)
        findViewById<TextView>(R.id.screen_title).setText(R.string.collections_title)
        list = findViewById(R.id.screen_list)
        emptyView = findViewById(R.id.screen_empty)
        list.layoutManager = LinearLayoutManager(this)
        attachTouchFocusSync(list)
        val app = application as TushflixApp
        val collections = mutableListOf<Collection>()
        val adapter = SimpleRowAdapter(collections, ::row) { position ->
            val collection = collections[position]
            startActivity(Intent(this, CollectionActivity::class.java).apply {
                putExtra("collection_id", collection.id ?: 0)
                putExtra("collection_title", collection.title ?: "")
            })
        }
        list.adapter = adapter
        applier = ProjectionApplier(
            notifier = adapter.asNotifier(),
            map = { app.localCatalog.decode(it.payload, Collection.serializer()) },
            key = ::entryKey,
            items = collections,
        )
        load(app)
    }

    private fun row(collection: Collection) =
        (collection.title ?: "") to getString(R.string.collections_watchers, collection.watchers ?: 0)

    private fun load(app: TushflixApp) {
        lifecycleScope.launch {
            DblayerStore.ready.await()
            val local = app.localCatalog
            try {
                val stream = local.listStream(KEY, this)
                launch {
                    stream.projection.collect {
                        applier.deliverProjection(it)
                        showState()
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "open stream failed", e)
            }
            val result = local.syncList(KEY, Ttl.COLLECTIONS) {
                app.apiClient.catalog.getCollections(sort = "date", page = 1).items.orEmpty()
                    .map { local.encode(it, Collection.serializer()) }
            }
            result.exceptionOrNull()?.let { Log.w(TAG, "sync failed", it) }
            syncFailed = result.isFailure
            showState()
        }
    }

    /** Text only when nothing is stored: error after a failed first fetch, empty after a good one. */
    private fun showState() {
        val failed = syncFailed
        if (applier.items.isNotEmpty() || failed == null) {
            emptyView.visibility = View.GONE
            return
        }
        emptyView.setText(if (failed) R.string.error_server else R.string.collections_empty)
        emptyView.visibility = View.VISIBLE
    }

    private companion object {
        const val TAG = "TushflixCollections"
        const val KEY = "collections"
    }
}
