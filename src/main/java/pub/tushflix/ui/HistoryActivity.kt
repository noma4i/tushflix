package pub.tushflix.ui

import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import coil.load
import com.noma4i.dblayer.AccountScope
import com.noma4i.dblayer.Projected
import com.noma4i.dblayer.eq
import com.noma4i.dblayer.models.HistoryEntry as DbHistoryEntry
import com.noma4i.dblayer.models.ListMeta
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import pub.tushflix.R
import pub.tushflix.TushflixApp
import pub.tushflix.data.DblayerStore
import pub.tushflix.data.Ttl
import pub.tushflix.data.isStale
import pub.tushflix.model.HistoryEntry

/**
 * Watch history, local-first. Rows stream from the DBlayer store and the stream edits the list in
 * place; a REST page upserts into the store. Page 1 is skipped while its stored rows are fresh.
 * Row click opens InfoActivity; long press or MENU offers removal from the history.
 */
class HistoryActivity : FragmentActivity() {

    private lateinit var list: RecyclerView
    private lateinit var emptyView: TextView
    private val applier = ProjectionApplier<DbHistoryEntry, DbHistoryEntry>(
        notifier = object : ListNotifier {
            override fun inserted(index: Int) = adapter.notifyItemInserted(index)
            override fun changed(index: Int) = adapter.notifyItemChanged(index)
            override fun removed(index: Int, count: Int) = adapter.notifyItemRangeRemoved(index, count)
            override fun moved(from: Int, to: Int) = adapter.notifyItemMoved(from, to)
        },
        map = { it },
        key = { listOf(it.apiId, it.title, it.poster, it.year, it.time, it.duration, it.finished) },
    )
    private val rows: List<DbHistoryEntry> get() = applier.items
    private var page = 1
    private var loading = false
    private var delivered = false
    private var firstLoadDone = false
    private var failed = false
    private lateinit var adapter: HistoryAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_history)

        list = findViewById(R.id.history_list)
        emptyView = findViewById(R.id.history_empty)

        adapter = HistoryAdapter()
        list.layoutManager = GridLayoutManager(this, GRID_COLUMNS)
        attachTouchFocusSync(list)
        list.adapter = adapter
        list.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                val lm = rv.layoutManager as GridLayoutManager
                if (!loading && lm.findLastCompletelyVisibleItemPosition() >= rows.size - 3) {
                    loadPage()
                }
            }
        })
        lifecycleScope.launch {
            DblayerStore.ready.await()
            openStream()
            val meta = ListMeta.where(ListMeta.listKey eq META_KEY).read().firstOrNull()
            if (isStale(meta?.fetchedAt, System.currentTimeMillis(), Ttl.HISTORY)) {
                loadPage()
            } else {
                page = 2
                firstLoadDone = true
                updateEmpty()
            }
        }
    }

    private var resumedOnce = false

    /** Back from the player: a stale or marked history reloads from page 1, a fresh one stays. */
    override fun onResume() {
        super.onResume()
        if (!resumedOnce) {
            resumedOnce = true
            return
        }
        if (loading || !firstLoadDone) return
        lifecycleScope.launch {
            val meta = ListMeta.where(ListMeta.listKey eq META_KEY).read().firstOrNull()
            if (isStale(meta?.fetchedAt, System.currentTimeMillis(), Ttl.HISTORY)) {
                page = 1
                loadPage()
            }
        }
    }

    private fun openStream() {
        val stream = Projected(AccountScope.current().stream(DbHistoryEntry.recent), DbHistoryEntry, lifecycleScope)
        lifecycleScope.launch {
            stream.projection.collect { projection ->
                val applied = applier.deliver(
                    projection.revision, projection.base, projection.lastEdits, projection.rows,
                )
                if (applied) delivered = true
                updateEmpty()
            }
        }
    }

    private fun updateEmpty() {
        if (rows.isNotEmpty()) {
            emptyView.visibility = View.GONE
            if (list.adapter !== adapter) list.adapter = adapter
            return
        }
        if (!delivered) return
        if (!firstLoadDone) {
            // Nothing stored and the first page is loading: empty row blocks, no text.
            emptyView.visibility = View.GONE
            if (list.adapter !is PlaceholderAdapter) {
                list.adapter = PlaceholderAdapter(R.layout.card_history, PLACEHOLDER_ROWS) { row ->
                    row.findViewById<ImageView>(R.id.history_poster).setImageDrawable(null)
                    row.findViewById<ProgressBar>(R.id.history_progress).visibility = View.INVISIBLE
                }
            }
            return
        }
        if (list.adapter !== adapter) list.adapter = adapter
        emptyView.setText(if (failed) R.string.error_server else R.string.history_empty)
        emptyView.visibility = View.VISIBLE
    }

    private fun loadPage() {
        if (loading) return
        loading = true
        val app = application as TushflixApp
        val requestPage = page
        lifecycleScope.launch {
            try {
                val response = app.apiClient.catalog.getHistory(requestPage)
                val items = response.history ?: emptyList()
                items.forEach { upsert(it) }
                if (requestPage == 1) touchMeta()
                page = requestPage + 1
                failed = false
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.e("TushflixHistory", "loadPage failed page=$requestPage", e)
                failed = true
            } finally {
                loading = false
                firstLoadDone = true
                updateEmpty()
            }
        }
    }

    private suspend fun touchMeta() {
        val now = System.currentTimeMillis()
        val meta = ListMeta.where(ListMeta.listKey eq META_KEY).read().firstOrNull()
        if (meta == null) ListMeta.create(META_KEY, now) else meta.update(fetchedAt = now)
    }

    private suspend fun upsert(entry: HistoryEntry) {
        val item = entry.item ?: return
        val apiId = (item.id ?: 0).toLong()
        if (apiId <= 0L) return
        val existing = DbHistoryEntry.where(DbHistoryEntry.apiId eq apiId).read()
        val poster = item.posters?.small?.takeIf { it.isNotBlank() }
            ?: entry.media?.thumbnail.orEmpty()
        val year = item.year?.toLong()
        val time = (entry.time ?: 0).toLong()
        val duration = entry.media?.duration ?: 0L
        val finished = item.finished == true
        if (existing.isEmpty()) {
            DbHistoryEntry.create(apiId, item.title, poster, year, time, duration, finished)
        } else {
            val row = existing[0]
            if (row.time == time && row.duration == duration && row.finished == finished) return
            row.update(apiId = apiId, time = time, duration = duration, finished = finished)
        }
    }

    private fun showRowMenu(row: DbHistoryEntry) {
        AlertDialog.Builder(this)
            .setItems(arrayOf(getString(R.string.history_remove))) { _, _ -> removeFromHistory(row) }
            .show()
    }

    /** Local row first, then REST; a failed call recreates the row and shows the error toast. */
    private fun removeFromHistory(row: DbHistoryEntry) {
        val app = application as TushflixApp
        val apiId = row.apiId
        val title = row.title
        val poster = row.poster
        val year = row.year
        val time = row.time
        val duration = row.duration
        val finished = row.finished
        lifecycleScope.launch {
            row.destroy()
            try {
                app.apiClient.catalog.clearItemHistory(apiId.toInt())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.e("TushflixHistory", "clearItemHistory failed id=$apiId", e)
                DbHistoryEntry.create(apiId, title, poster, year, time, duration, finished)
                Toast.makeText(this@HistoryActivity, R.string.error_server, Toast.LENGTH_LONG).show()
            }
        }
    }

    private inner class HistoryAdapter : RecyclerView.Adapter<HistoryAdapter.EntryVH>() {

        inner class EntryVH(view: View) : RecyclerView.ViewHolder(view) {
            val poster: ImageView = view.findViewById(R.id.history_poster)
            val title: TextView = view.findViewById(R.id.history_title)
            val meta: TextView = view.findViewById(R.id.history_meta)
            val progress: ProgressBar = view.findViewById(R.id.history_progress)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): EntryVH {
            val view = LayoutInflater.from(parent.context)
                .inflate(R.layout.card_history, parent, false)
            return EntryVH(view)
        }

        override fun getItemCount(): Int = rows.size

        override fun onBindViewHolder(holder: EntryVH, position: Int) {
            val row = rows[position]
            holder.title.text = splitTitle(row.title).first

            val watched = row.time.toInt()
            val total = row.duration.toInt()
            holder.meta.text = historyMetaText(
                row.year?.toInt(), watched, total, getString(R.string.history_time_of),
            )

            val url = row.poster.orEmpty()
            if (url.isNotBlank()) {
                holder.poster.load(url)
            } else {
                holder.poster.setImageDrawable(null)
            }
            holder.progress.progress = when {
                row.finished -> 100
                total > 0 -> (watched * 100L / total).toInt().coerceIn(0, 100)
                else -> 0
            }

            val itemId = row.apiId.toInt()
            holder.itemView.setOnClickListener {
                if (itemId > 0) {
                    startActivity(Intent(this@HistoryActivity, InfoActivity::class.java).apply {
                        putExtra("item_id", itemId)
                    })
                }
            }
            holder.itemView.setOnLongClickListener {
                showRowMenu(row)
                true
            }
            holder.itemView.setOnKeyListener { _, keyCode, event ->
                if (keyCode == KeyEvent.KEYCODE_MENU && event.action == KeyEvent.ACTION_UP) {
                    showRowMenu(row)
                    true
                } else {
                    false
                }
            }
        }
    }

    private companion object {
        const val META_KEY = "history"
        const val PLACEHOLDER_ROWS = 6
        const val GRID_COLUMNS = 6
    }
}

/**
 * Meta line under a history poster: "year · watched of total". [ofWord] is the format
 * "%1$s of %2$s" (string history_time_of). No watched time -> year only; no year -> time only.
 */
internal fun historyMetaText(year: Int?, watchedSec: Int, totalSec: Int, ofWord: String): String {
    fun fmt(seconds: Int): String = "%d:%02d".format(seconds / 60, seconds % 60)
    val time = when {
        watchedSec <= 0 -> ""
        totalSec > 0 -> String.format(ofWord, fmt(watchedSec), fmt(totalSec))
        else -> fmt(watchedSec)
    }
    return listOfNotNull(year?.toString(), time.takeIf { it.isNotEmpty() }).joinToString(" · ")
}
