package pub.tushflix.ui

import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.view.View
import android.widget.TextView
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.RecyclerView
import pub.tushflix.ui.components.NavigationDim
import pub.tushflix.ui.components.fadeVisible
import pub.tushflix.ui.components.setUpVerticalList
import com.noma4i.dblayer.models.ListEntry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import pub.tushflix.R
import pub.tushflix.TushflixApp
import pub.tushflix.data.DblayerStore
import pub.tushflix.data.Ttl
import pub.tushflix.data.firstLoadSynced
import pub.tushflix.model.Item

/**
 * Items inside one collection, local-first: stored cards render at once, edits apply in place.
 * Card -> InfoActivity.
 */
class CollectionActivity : TushflixActivity() {

    private lateinit var list: RecyclerView
    private lateinit var emptyView: TextView
    private lateinit var applier: ProjectionApplier<ListEntry, Item>
    private var syncFailed: Boolean? = null

    /** Rows of the stored list, hidden ones included. */
    private var stored = 0

    /** The stored list arrived, its films decoded, or the stream is broken. */
    private var read = false
    private var broken = false

    /** The store has rows after the sync, they may still be on the way here. */
    private var rowsStored = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_list)
        holdFirstFrame()
        findViewById<TextView>(R.id.screen_title).text =
            intent.getStringExtra("collection_title").orEmpty()
        list = findViewById(R.id.screen_list)
        emptyView = findViewById(R.id.screen_empty)
        list.setUpVerticalList(6)
        attachTouchFocusSync(list)
        NavigationDim.attach(list)
        load()
    }

    private fun load() {
        val collectionId = intent.getIntExtra("collection_id", 0)
        if (collectionId <= 0) {
            emptyView.setText(R.string.error_server)
            emptyView.fadeVisible(true)
            contentReady()
            return
        }
        val app = application as TushflixApp
        val items = mutableListOf<Item>()
        val adapter = ItemCardsAdapter(items) { id ->
            if (id > 0) {
                startActivity(Intent(this, InfoActivity::class.java).apply {
                    putExtra("item_id", id)
                })
            }
        }
        list.adapter = adapter
        applier = filmApplier(adapter.asNotifier(), items)
        val key = "collection:$collectionId"
        lifecycleScope.launch {
            DblayerStore.ready.await()
            val local = app.localCatalog
            try {
                val films = local.filmStream(key, this)
                launch {
                    films.collect {
                        applier.deliverFilms(it)
                        read = read || it.revision != null || it.broken
                        broken = it.broken
                        stored = it.stored
                        showState()
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "open stream failed: $key", e)
                read = true
                broken = true
            }
            val result = local.syncList(key, Ttl.COLLECTIONS) {
                app.apiClient.catalog.getCollectionItems(collectionId).items.orEmpty()
                    .map { local.encode(it, Item.serializer()) }
            }
            result.exceptionOrNull()?.let { Log.w(TAG, "sync failed: $key", it) }
            rowsStored = local.hasStoredRows(key)
            syncFailed = result.isFailure
            showState()
        }
    }

    /**
     * Text only when no card shows: "all hidden" when rows are stored, else error after a failed first
     * fetch, empty after a good one.
     */
    private fun showState() {
        contentReady()
        val failed = syncFailed
        // Rows that arrived and are all hidden are an answer also while the sync runs.
        val answered = stored > 0 || firstLoadSynced(failed != null, read, broken, rowsStored, stored)
        if (applier.items.isNotEmpty() || !answered) {
            emptyView.fadeVisible(false)
            return
        }
        emptyView.setText(
            when {
                stored > 0 -> R.string.hidden_content_all
                failed == true -> R.string.error_server
                else -> R.string.collections_empty
            },
        )
        emptyView.fadeVisible(true)
    }

    private companion object {
        const val TAG = "TushflixCollection"
    }
}
