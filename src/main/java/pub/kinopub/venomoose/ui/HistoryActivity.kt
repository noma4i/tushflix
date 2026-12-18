package pub.kinopub.venomoose.ui

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import coil.load
import com.noma4i.dblayer.eq
import com.noma4i.dblayer.models.HistoryEntry as DbHistoryEntry
import kotlinx.coroutines.launch
import pub.kinopub.venomoose.R
import pub.kinopub.venomoose.VenomooseApp
import pub.kinopub.venomoose.data.DblayerStore
import pub.kinopub.venomoose.model.HistoryEntry

/**
 * Watch history: local-first screen. Rows come from the DBlayer SQLite
 * store; a REST page upserts into the store and the list re-reads it.
 * Row click opens InfoActivity for the item.
 */
class HistoryActivity : FragmentActivity() {

    private lateinit var list: RecyclerView
    private lateinit var emptyView: TextView
    private val rows = mutableListOf<DbHistoryEntry>()
    private var page = 1
    private var loading = false
    private var renderedOnce = false
    private lateinit var adapter: HistoryAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_history)

        list = findViewById(R.id.history_list)
        emptyView = findViewById(R.id.history_empty)
        // Loading state until the first read lands (no silent blank screen).
        emptyView.setText(R.string.loading)
        emptyView.visibility = View.VISIBLE

        adapter = HistoryAdapter()
        list.layoutManager = LinearLayoutManager(this)
        attachTouchFocusSync(list)
        list.adapter = adapter
        list.alpha = 0f
        list.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                val lm = rv.layoutManager as LinearLayoutManager
                if (!loading && lm.findLastCompletelyVisibleItemPosition() >= rows.size - 3) {
                    loadPage()
                }
            }
        })
        lifecycleScope.launch {
            DblayerStore.ready.await()
            renderDb()
        }
        loadPage()
    }

    private suspend fun renderDb() {
        val loaded = DbHistoryEntry.recent.read()
        rows.clear()
        rows.addAll(loaded)
        emptyView.setText(R.string.history_empty)
        emptyView.visibility = if (rows.isEmpty()) View.VISIBLE else View.GONE
        adapter.notifyDataSetChanged()
        if (!renderedOnce && rows.isNotEmpty()) {
            renderedOnce = true
            // First rows arrive: fade the list in.
            list.animate().alpha(1f).setDuration(240).start()
        }
    }

    private fun loadPage() {
        if (loading) return
        loading = true
        val app = application as VenomooseApp
        val requestPage = page
        lifecycleScope.launch {
            try {
                val response = app.apiClient.catalog.getHistory(requestPage)
                val items = response.history ?: emptyList()
                items.forEach { upsert(it) }
                page = requestPage + 1
                renderDb()
            } catch (e: Exception) {
                android.util.Log.e("VenomooseHistory", "loadPage failed page=$requestPage", e)
                if (rows.isEmpty()) {
                    // Error state only when the local store has nothing to show.
                    emptyView.setText(R.string.error_server)
                    emptyView.visibility = View.VISIBLE
                }
            } finally {
                loading = false
            }
        }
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
            existing[0].update(apiId = apiId, time = time, duration = duration, finished = finished)
        }
    }

    private fun watchedText(watched: Int, total: Int): String {
        if (watched <= 0) return ""
        fun fmt(seconds: Int): String = "%d:%02d".format(seconds / 60, seconds % 60)
        return if (total > 0) "${fmt(watched)} / ${fmt(total)}" else fmt(watched)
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
                .inflate(R.layout.history_item, parent, false)
            return EntryVH(view)
        }

        override fun getItemCount(): Int = rows.size

        override fun onBindViewHolder(holder: EntryVH, position: Int) {
            val row = rows[position]
            holder.title.text = row.title.orEmpty()

            val year = row.year?.toString().orEmpty()
            val watched = row.time.toInt()
            val total = row.duration.toInt()
            holder.meta.text = listOf(year, watchedText(watched, total))
                .filter { it.isNotBlank() }
                .joinToString(" · ")

            val url = row.poster.orEmpty()
            if (url.isNotBlank()) {
                holder.poster.load(url)
            } else {
                holder.poster.setImageResource(R.drawable.tv_banner)
            }
            holder.progress.progress = if (total > 0) watched * 100 / total else 0

            val itemId = row.apiId.toInt()
            holder.itemView.setOnClickListener {
                if (itemId > 0) {
                    startActivity(Intent(this@HistoryActivity, InfoActivity::class.java).apply {
                        putExtra("item_id", itemId)
                    })
                }
            }
        }
    }
}