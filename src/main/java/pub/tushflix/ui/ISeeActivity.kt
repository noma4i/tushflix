package pub.tushflix.ui

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.noma4i.dblayer.models.ListEntry
import kotlinx.coroutines.launch
import pub.tushflix.R
import pub.tushflix.TushflixApp
import pub.tushflix.data.DblayerStore
import pub.tushflix.data.Prefetch
import pub.tushflix.data.Ttl
import pub.tushflix.model.Item
import pub.tushflix.ui.components.CardWidth
import pub.tushflix.ui.components.ComponentAdapter
import pub.tushflix.ui.components.FadeAxis
import pub.tushflix.ui.components.NavigationDim
import pub.tushflix.ui.components.PosterCard
import pub.tushflix.ui.components.PosterCardModel
import pub.tushflix.ui.components.applyEdgeFade
import pub.tushflix.ui.components.fadeVisible

/**
 * Watching screen, local-first: two sections (serials, movies) read from the stored
 * `watching:serials` and `watching:movies` lists. A stale list is fetched in the background and
 * the stream edits the cards in place. Card click opens InfoActivity.
 */
class ISeeActivity : TushflixActivity() {

    private lateinit var emptyView: TextView
    private val sections = mutableListOf<Section>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_isee)
        holdFirstFrame()
        // One vertical scroll: a focused row scrolls in above the fade, a row past the bottom fades out.
        findViewById<View>(R.id.isee_scroll).apply {
            // NestedScrollView makes itself focusable in its constructor; focus belongs to the cards.
            isFocusable = false
            isFocusableInTouchMode = false
            applyEdgeFade(FadeAxis.Vertical)
        }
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

    private var initialFocusDone = false

    /**
     * Puts focus on the first card of the first row with cards (serials, else movies) once.
     * The scroll view is not focusable, so nothing else would take focus at open.
     */
    private fun requestInitialFocus() {
        if (initialFocusDone) return
        if (currentFocus != null) {
            initialFocusDone = true
            return
        }
        val row = sections.firstOrNull { it.items.isNotEmpty() }?.recycler ?: return
        row.post {
            if (initialFocusDone) return@post
            val card = row.findViewHolderForAdapterPosition(0)?.itemView ?: return@post
            if (currentFocus != null || card.requestFocus()) initialFocusDone = true
        }
    }

    private fun updateEmpty() {
        if (sections.any { it.items.isNotEmpty() }) {
            emptyView.fadeVisible(false)
            return
        }
        // Nothing stored: placeholder blocks until every fetch ends, then the empty or error text.
        if (sections.all { it.delivered } && sections.any { !it.synced }) {
            sections.first().showPlaceholders()
            emptyView.fadeVisible(false)
            return
        }
        if (sections.any { !it.settled }) return
        emptyView.setText(if (sections.any { it.failed }) R.string.error_server else R.string.isee_empty)
        emptyView.fadeVisible(true)
    }

    private fun openItem(id: Int) {
        if (id <= 0) return
        startActivity(Intent(this, InfoActivity::class.java).apply { putExtra("item_id", id) })
    }

    /** One watching list: stored rows stream into [items], a stale list is fetched once. */
    private inner class Section(
        private val type: String,
        private val header: View,
        val recycler: RecyclerView,
    ) {
        private val applier = ProjectionApplier<ListEntry, Item>(
            notifier = SubmitNotifier,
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
        private val adapter = ComponentAdapter(
            component = PosterCard(CardWidth.FIXED),
            key = { it.key },
            onClick = { openItem(it.key as? Int ?: 0) },
        )
        private val app: TushflixApp get() = application as TushflixApp

        init {
            recycler.layoutManager = LinearLayoutManager(this@ISeeActivity, LinearLayoutManager.HORIZONTAL, false)
            recycler.adapter = adapter
            NavigationDim.attach(recycler)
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
            if (recycler.adapter !is PlaceholderCardsAdapter) {
                recycler.adapter = PlaceholderCardsAdapter(CardWidth.FIXED, WATCHING_PLACEHOLDERS)
            }
        }

        fun start() {
            val catalog = app.localCatalog
            val stream = catalog.listStream(Prefetch.watchingKey(type), lifecycleScope)
            lifecycleScope.launch {
                stream.projection.collect { projection ->
                    val applied = applier.deliver(
                        projection.revision, projection.base, projection.lastEdits, projection.rows,
                    )
                    if (applied) {
                        delivered = true
                        adapter.submit(items.map { it.toWatchingModel { count -> getString(R.string.isee_new_badge, count) } })
                    }
                    render()
                }
            }
            sync()
        }

        /** Fetches the list when it is stale (TTL or marked stale); the stream edits the cards. */
        fun sync() {
            lifecycleScope.launch {
                val result = Prefetch.syncWatching(app, type, Ttl.WATCHING)
                failed = result.isFailure
                synced = true
                render()
            }
        }

        private fun render() {
            showCards()
            updateEmpty()
            requestInitialFocus()
            if (sections.all { it.delivered } || sections.any { it.items.isNotEmpty() }) contentReady()
        }
    }
}

private const val WATCHING_PLACEHOLDERS = 6

/** The card of a watching item; a serial with new episodes shows the "+N" badge. */
private fun Item.toWatchingModel(newBadge: (Int) -> String): PosterCardModel {
    val fresh = newItem ?: 0
    return toPosterCardModel().copy(badge = if (fresh > 0) newBadge(fresh) else null)
}
