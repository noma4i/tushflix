package pub.tushflix.ui

import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.Toast
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import pub.tushflix.ui.components.NavigationDim
import pub.tushflix.ui.components.fadeVisible
import com.noma4i.dblayer.models.ListEntry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import pub.tushflix.R
import pub.tushflix.TushflixApp
import pub.tushflix.data.DblayerStore
import pub.tushflix.data.Prefetch
import pub.tushflix.data.Ttl
import pub.tushflix.model.TVChannel
import pub.tushflix.ui.components.CardWidth
import pub.tushflix.ui.components.ComponentHolder
import pub.tushflix.ui.components.WideTile
import pub.tushflix.ui.components.WideTileModel

/**
 * TV channels from the account, local-first: stored rows render at once, edits apply in place.
 * Row plays the channel stream in PlayerActivity.
 */
class TVActivity : TushflixActivity() {

    private lateinit var list: RecyclerView
    private lateinit var emptyView: TextView
    private lateinit var applier: ProjectionApplier<ListEntry, TVChannel>
    private var syncFailed: Boolean? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_list)
        holdFirstFrame()
        findViewById<TextView>(R.id.screen_title).setText(R.string.tv_title)
        list = findViewById(R.id.screen_list)
        emptyView = findViewById(R.id.screen_empty)
        list.layoutManager = GridLayoutManager(this, COLUMNS)
        attachTouchFocusSync(list)
        NavigationDim.attach(list)
        val app = application as TushflixApp
        val channels = mutableListOf<TVChannel>()
        val adapter = ChannelAdapter(channels) { position ->
            val stream = channels[position].stream.orEmpty()
            if (stream.isNotBlank()) {
                startActivity(Intent(this, PlayerActivity::class.java).apply {
                    putExtra("stream_url", stream)
                })
            } else {
                Toast.makeText(this, R.string.error_server, Toast.LENGTH_SHORT).show()
            }
        }
        list.adapter = adapter
        applier = ProjectionApplier(
            notifier = adapter.asNotifier(),
            map = { app.localCatalog.decode(it.payload, TVChannel.serializer()) },
            key = ::entryKey,
            items = channels,
        )
        load(app)
    }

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
            val result = Prefetch.syncTv(app, Ttl.TV)
            result.exceptionOrNull()?.let { Log.w(TAG, "sync failed", it) }
            syncFailed = result.isFailure
            showState()
        }
    }

    /** Text only when nothing is stored: error after a failed first fetch, empty after a good one. */
    private fun showState() {
        contentReady()
        val failed = syncFailed
        if (applier.items.isNotEmpty() || failed == null) {
            emptyView.fadeVisible(false)
            return
        }
        emptyView.setText(if (failed) R.string.error_server else R.string.tv_empty)
        emptyView.fadeVisible(true)
    }

    private companion object {
        const val TAG = "TushflixTV"
        const val KEY = Prefetch.TV_KEY
        const val COLUMNS = 4
    }
}

/**
 * The tile of one channel: its logo in logo mode, else its name as the title. A tile with a logo has no
 * title text (the logo is the name), as the old channel card.
 */
internal fun channelTile(channel: TVChannel): WideTileModel {
    val logo = channel.logos?.let { listOf(it.medium, it.small) }?.firstOrNull { !it.isNullOrBlank() }
    return WideTileModel(
        key = channel.id ?: 0,
        imageUrl = logo,
        title = if (logo != null) "" else channel.name?.takeIf { it.isNotBlank() } ?: channel.title.orEmpty(),
        logoMode = true,
    )
}

/** Channel tiles: [WideTile] in logo mode; the list is read as given, the screen tells edits through the notifier. */
private class ChannelAdapter(
    private val channels: List<TVChannel>,
    private val onClick: (Int) -> Unit,
) : RecyclerView.Adapter<ComponentHolder>() {

    private val tile = WideTile(CardWidth.FILL)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ComponentHolder =
        ComponentHolder(tile.create(parent)).also { holder ->
            holder.itemView.setOnClickListener { onClick(holder.bindingAdapterPosition) }
        }

    override fun onBindViewHolder(holder: ComponentHolder, position: Int) =
        tile.bind(holder.itemView, channelTile(channels[position]))

    override fun onViewRecycled(holder: ComponentHolder) = tile.unbind(holder.itemView)

    override fun getItemCount(): Int = channels.size
}
