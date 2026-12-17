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
import kotlinx.coroutines.launch
import pub.kinopub.venomoose.R
import pub.kinopub.venomoose.VenomooseApp
import pub.kinopub.venomoose.model.HistoryEntry

/**
 * Watch history from the account: vertical list of entries with poster,
 * title, year and watched progress. Page loads on scroll to the end.
 * Row click opens InfoActivity for the item.
 */
class HistoryActivity : FragmentActivity() {

    private lateinit var list: RecyclerView
    private lateinit var emptyView: TextView
    private val entries = mutableListOf<HistoryEntry>()
    private var page = 1
    private var loading = false
    private lateinit var adapter: HistoryAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_history)

        list = findViewById(R.id.history_list)
        emptyView = findViewById(R.id.history_empty)
        // Loading state until the first page arrives (no silent blank screen).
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
                if (!loading && lm.findLastCompletelyVisibleItemPosition() >= entries.size - 3) {
                    loadPage()
                }
            }
        })
        loadPage()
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
                val firstPage = entries.isEmpty()
                entries.addAll(items)
                page = requestPage + 1
                emptyView.setText(R.string.history_empty)
                emptyView.visibility = if (entries.isEmpty()) View.VISIBLE else View.GONE
                adapter.notifyDataSetChanged()
                if (firstPage) {
                    // First page arrives: fade the list in.
                    list.animate().alpha(1f).setDuration(240).start()
                }
            } catch (e: Exception) {
                android.util.Log.e("VenomooseHistory", "loadPage failed page=$requestPage", e)
                // Show the error state instead of a silently empty screen.
                emptyView.setText(R.string.error_server)
                emptyView.visibility = View.VISIBLE
            } finally {
                loading = false
            }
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

        override fun getItemCount(): Int = entries.size

        override fun onBindViewHolder(holder: EntryVH, position: Int) {
            val entry = entries[position]
            val item = entry.item
            holder.title.text = item?.title.orEmpty()

            val year = item?.year?.toString().orEmpty()
            val watched = entry.time ?: 0
            val total = (entry.media?.duration ?: 0L).toInt()
            holder.meta.text = listOf(year, watchedText(watched, total))
                .filter { it.isNotBlank() }
                .joinToString(" · ")

            val url = item?.posters?.small?.takeIf { it.isNotBlank() }
                ?: entry.media?.thumbnail.orEmpty()
            if (url.isNotBlank()) {
                holder.poster.load(url)
            } else {
                holder.poster.setImageResource(R.drawable.tv_banner)
            }
            holder.progress.progress = if (total > 0) watched * 100 / total else 0

            val itemId = item?.id ?: 0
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