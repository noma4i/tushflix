package pub.tushflix.ui

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import coil.load
import com.noma4i.dblayer.models.ListEntry
import kotlinx.coroutines.launch
import pub.tushflix.R
import pub.tushflix.TushflixApp
import pub.tushflix.data.DblayerStore
import pub.tushflix.data.Ttl
import pub.tushflix.model.Item

/**
 * Watching screen, local-first: two sections (serials, movies) read from the stored
 * `watching:serials` and `watching:movies` lists. A stale list is fetched in the background and
 * the stream edits the cards in place. Card click opens InfoActivity.
 */
class ISeeActivity : FragmentActivity() {

    private lateinit var emptyView: TextView
    private val sections = mutableListOf<Section>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_isee)
        findViewById<TextView>(R.id.screen_title).setText(R.string.isee_title)
        emptyView = findViewById(R.id.screen_empty)
        sections += Section("serials", findViewById(R.id.isee_serials_header), findViewById(R.id.isee_serials))
        sections += Section("movies", findViewById(R.id.isee_movies_header), findViewById(R.id.isee_movies))
        lifecycleScope.launch {
            DblayerStore.ready.await()
            sections.forEach { it.start() }
            started = true
        }
    }

    private var started = false
    private var resumedOnce = false

    /** Back from the player: a stale or marked list refetches, a fresh one stays. */
    override fun onResume() {
        super.onResume()
        if (!resumedOnce) {
            resumedOnce = true
            return
        }
        if (started) sections.forEach { it.sync() }
    }

    private fun updateEmpty() {
        if (sections.any { it.items.isNotEmpty() }) {
            emptyView.visibility = View.GONE
            return
        }
        // Nothing stored: placeholder blocks until every fetch ends, then the empty or error text.
        if (sections.all { it.delivered } && sections.any { !it.synced }) {
            sections.first().showPlaceholders()
            emptyView.visibility = View.GONE
            return
        }
        if (sections.any { !it.settled }) return
        emptyView.setText(if (sections.any { it.failed }) R.string.error_server else R.string.isee_empty)
        emptyView.visibility = View.VISIBLE
    }

    private fun openItem(id: Int) {
        if (id <= 0) return
        startActivity(Intent(this, InfoActivity::class.java).apply { putExtra("item_id", id) })
    }

    /** One watching list: stored rows stream into [items], a stale list is fetched once. */
    private inner class Section(
        private val type: String,
        private val header: View,
        private val recycler: RecyclerView,
    ) {
        private val applier = ProjectionApplier<ListEntry, Item>(
            notifier = object : ListNotifier {
                override fun inserted(index: Int) = adapter.notifyItemInserted(index)
                override fun changed(index: Int) = adapter.notifyItemChanged(index)
                override fun removed(index: Int, count: Int) = adapter.notifyItemRangeRemoved(index, count)
                override fun moved(from: Int, to: Int) = adapter.notifyItemMoved(from, to)
            },
            map = { app.localCatalog.decodeItem(it.payload) },
            key = { it.apiId to it.payload },
        )
        val items: List<Item> get() = applier.items
        var failed = false
        var delivered = false
            private set
        var synced = false
            private set
        val settled: Boolean get() = delivered && synced
        private val adapter: WatchingCardsAdapter = WatchingCardsAdapter(applier.items) { openItem(it) }
        private val app: TushflixApp get() = application as TushflixApp

        init {
            recycler.layoutManager = LinearLayoutManager(this@ISeeActivity, LinearLayoutManager.HORIZONTAL, false)
            recycler.adapter = adapter
        }

        /** The stored cards with their header; the section hides while it has none. */
        fun showCards() {
            val visible = items.isNotEmpty()
            header.isVisible = visible
            recycler.isVisible = visible
            if (visible && recycler.adapter !== adapter) recycler.adapter = adapter
        }

        /** Empty card blocks while nothing is stored and the first fetch runs. */
        fun showPlaceholders() {
            header.isVisible = false
            recycler.isVisible = true
            if (recycler.adapter !is PlaceholderAdapter) {
                recycler.adapter = PlaceholderAdapter(R.layout.card_watching, WATCHING_PLACEHOLDERS)
            }
        }

        fun start() {
            val catalog = app.localCatalog
            val key = "watching:$type"
            val stream = catalog.listStream(key, lifecycleScope)
            lifecycleScope.launch {
                stream.projection.collect { projection ->
                    val applied = applier.deliver(
                        projection.revision, projection.base, projection.lastEdits, projection.rows,
                    )
                    if (applied) delivered = true
                    render()
                }
            }
            sync()
        }

        /** Fetches the list when it is stale (TTL or marked stale); the stream edits the cards. */
        fun sync() {
            val catalog = app.localCatalog
            lifecycleScope.launch {
                val result = catalog.syncList("watching:$type", Ttl.WATCHING) {
                    app.apiClient.catalog.getWatching(type, 1).items.orEmpty()
                        .filter { (it.id ?: 0) > 0 }
                        .map { catalog.encode(it, Item.serializer()) }
                }
                failed = result.isFailure
                synced = true
                render()
            }
        }

        private fun render() {
            showCards()
            updateEmpty()
        }
    }
}

private const val WATCHING_PLACEHOLDERS = 6

/** Poster cards of a watching section; a serial with new episodes shows the "+N" badge. */
private class WatchingCardsAdapter(
    private val items: List<Item>,
    private val onClick: (Int) -> Unit,
) : RecyclerView.Adapter<WatchingCardsAdapter.CardVH>() {

    class CardVH(view: View) : RecyclerView.ViewHolder(view) {
        val poster: ImageView = view.findViewById(R.id.card_poster)
        val fallback: TextView = view.findViewById(R.id.card_fallback_title)
        val badge: TextView = view.findViewById(R.id.card_badge)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): CardVH =
        CardVH(LayoutInflater.from(parent.context).inflate(R.layout.card_watching, parent, false))

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: CardVH, position: Int) {
        val item = items[position]
        val url = item.posters?.medium?.takeIf { it.isNotBlank() } ?: item.posters?.small.orEmpty()
        holder.fallback.text = item.title.orEmpty()
        holder.fallback.isVisible = url.isBlank()
        if (url.isBlank()) holder.poster.setImageDrawable(null) else holder.poster.load(url)
        val fresh = item.newItem ?: 0
        holder.badge.isVisible = fresh > 0
        if (fresh > 0) holder.badge.text = holder.itemView.context.getString(R.string.isee_new_badge, fresh)
        holder.itemView.setOnClickListener { onClick(item.id ?: 0) }
    }
}
