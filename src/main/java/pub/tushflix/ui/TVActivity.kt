package pub.tushflix.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.AttributeSet
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import coil.load
import com.noma4i.dblayer.models.ListEntry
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
    private lateinit var applier: ProjectionApplier<ListEntry, TVChannel>
    private var syncFailed: Boolean? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_list)
        findViewById<TextView>(R.id.screen_title).setText(R.string.tv_title)
        list = findViewById(R.id.screen_list)
        emptyView = findViewById(R.id.screen_empty)
        list.layoutManager = GridLayoutManager(this, COLUMNS)
        attachTouchFocusSync(list)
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
        if (applier.items.isNotEmpty() || failed == null) {
            emptyView.visibility = View.GONE
            return
        }
        emptyView.setText(if (failed) R.string.error_server else R.string.tv_empty)
        emptyView.visibility = View.VISIBLE
    }

    private companion object {
        const val TAG = "TushflixTV"
        const val KEY = "tv"
        const val COLUMNS = 4
    }
}

/** 16:9 card box: height follows the width. */
class ChannelCardView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : FrameLayout(context, attrs) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        super.onMeasure(
            widthMeasureSpec,
            MeasureSpec.makeMeasureSpec(width * 9 / 16, MeasureSpec.EXACTLY),
        )
    }
}

/** Channel cards: logo when the channel has one, else its title; focus ring and scale. */
private class ChannelAdapter(
    private val channels: List<TVChannel>,
    private val onClick: (Int) -> Unit,
) : RecyclerView.Adapter<ChannelAdapter.VH>() {

    class VH(view: View) : RecyclerView.ViewHolder(view) {
        val logo: ImageView = view.findViewById(R.id.channel_logo)
        val title: TextView = view.findViewById(R.id.channel_title)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.card_channel, parent, false)
        view.setOnFocusChangeListener { v, focused ->
            val scale = if (focused) FOCUSED_SCALE else 1f
            v.animate().scaleX(scale).scaleY(scale).setDuration(FOCUS_MS).start()
        }
        return VH(view)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val channel = channels[position]
        val logo = channel.logos?.let { listOf(it.medium, it.small) }
            ?.firstOrNull { !it.isNullOrBlank() }
        if (logo != null) {
            holder.title.visibility = View.GONE
            holder.logo.visibility = View.VISIBLE
            holder.logo.load(logo)
        } else {
            holder.logo.visibility = View.GONE
            holder.title.visibility = View.VISIBLE
            holder.title.text = channel.name?.takeIf { it.isNotBlank() } ?: channel.title.orEmpty()
        }
        holder.itemView.setOnClickListener { onClick(holder.bindingAdapterPosition) }
    }

    override fun getItemCount(): Int = channels.size

    private companion object {
        const val FOCUSED_SCALE = 1.05f
        const val FOCUS_MS = 150L
    }
}
