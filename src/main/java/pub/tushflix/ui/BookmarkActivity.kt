package pub.tushflix.ui

import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import coil.load
import com.noma4i.dblayer.models.ListEntry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pub.tushflix.R
import pub.tushflix.TushflixApp
import pub.tushflix.data.DblayerStore
import pub.tushflix.data.Ttl
import pub.tushflix.model.Item

/**
 * Items inside one bookmark folder, local-first: cards come from the DBlayer stream
 * "bookmark:<folderId>" and update in place. Card -> InfoActivity; long press or MENU -> remove from folder.
 */
class BookmarkActivity : FragmentActivity() {

    private lateinit var list: RecyclerView
    private lateinit var emptyView: TextView
    private lateinit var adapter: CardAdapter
    private var folderId = 0
    private var synced = false
    private var syncFailed = false

    private val key get() = "bookmark:$folderId"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_list)
        findViewById<TextView>(R.id.screen_title).text =
            intent.getStringExtra("folder_title").orEmpty()
        list = findViewById(R.id.screen_list)
        emptyView = findViewById(R.id.screen_empty)
        list.layoutManager = GridLayoutManager(this, 4)
        attachTouchFocusSync(list)
        folderId = intent.getIntExtra("folder_id", 0)
        if (folderId <= 0) {
            emptyView.setText(R.string.error_server)
            emptyView.visibility = View.VISIBLE
            return
        }
        adapter = CardAdapter()
        list.adapter = adapter
        adapter.setPlaceholders(PLACEHOLDERS)
        open()
    }

    private fun open() {
        val app = application as TushflixApp
        lifecycleScope.launch {
            DblayerStore.ready.await()
            try {
                val stream = app.localCatalog.listStream(key, this)
                launch {
                    stream.projection.collect {
                        adapter.apply(it)
                        render()
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.e("TushflixBookmark", "open stream failed key=$key", e)
                syncFailed = true
            }
            syncFailed = syncFailed || sync(Ttl.BOOKMARKS).isFailure
            synced = true
            render()
        }
    }

    private suspend fun sync(ttlMs: Long): Result<Unit> {
        val app = application as TushflixApp
        return app.localCatalog.syncList(key, ttlMs) {
            (app.apiClient.catalog.getBookmarkItems(folderId, 1).items ?: emptyList())
                .map { app.localCatalog.encode(it, Item.serializer()) }
        }
    }

    private fun render() {
        val empty = adapter.entries.isEmpty()
        adapter.setPlaceholders(if (empty && !synced) PLACEHOLDERS else 0)
        val showText = empty && synced
        emptyView.visibility = if (showText) View.VISIBLE else View.GONE
        if (showText) emptyView.setText(if (syncFailed) R.string.error_server else R.string.bookmarks_empty)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_MENU && folderId > 0) {
            val entry = list.focusedPosition()?.let { adapter.cardAt(it) }
            if (entry != null) {
                confirmRemove(entry)
                return true
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun confirmRemove(entry: ListEntry) {
        AlertDialog.Builder(this)
            .setTitle(R.string.folder_remove_item)
            .setPositiveButton(R.string.folder_remove_item) { _, _ -> removeItem(entry) }
            .setNegativeButton(R.string.dialog_cancel, null)
            .show()
    }

    /** The stored card goes first and the stream removes it from the screen; a REST failure restores it. */
    private fun removeItem(entry: ListEntry) {
        val app = application as TushflixApp
        lifecycleScope.launch {
            withContext(NonCancellable) {
                try {
                    entry.destroy()
                    app.apiClient.catalog.removeBookmarkItem(entry.apiId.toInt(), folderId)
                    syncFolders(app, 0)
                } catch (e: Exception) {
                    android.util.Log.e("TushflixBookmark", "remove item failed id=${entry.apiId}", e)
                    sync(0)
                    Toast.makeText(this@BookmarkActivity, R.string.error_server, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private inner class CardAdapter : EntryAdapter<CardAdapter.CardVH>() {

        inner class CardVH(view: View) : RecyclerView.ViewHolder(view) {
            val poster: ImageView = view.findViewById(R.id.card_poster)
            val title: TextView = view.findViewById(R.id.card_title)
            val year: TextView = view.findViewById(R.id.card_year)
        }

        fun cardAt(position: Int): ListEntry? = if (isPlaceholder(position)) null else entryAt(position)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): CardVH =
            CardVH(LayoutInflater.from(parent.context).inflate(R.layout.card_item, parent, false))

        override fun onBindViewHolder(holder: CardVH, position: Int) {
            val view = holder.itemView
            view.setOnClickListener(null)
            view.setOnLongClickListener(null)
            view.isClickable = false
            view.isFocusable = false
            if (isPlaceholder(position)) {
                holder.poster.setImageDrawable(null)
                holder.title.text = ""
                holder.year.text = ""
                return
            }
            val entry = entryAt(position)
            val item = (application as TushflixApp).localCatalog.decodeItem(entry.payload)
            holder.title.text = item.title ?: ""
            holder.year.text = item.year?.toString() ?: ""
            val url = item.posters?.medium?.takeIf { it.isNotBlank() }
                ?: item.posters?.small.orEmpty()
            if (url.isNotBlank()) {
                holder.poster.load(url)
            } else {
                holder.poster.setImageResource(R.drawable.tv_banner)
            }
            val id = item.id ?: 0
            view.setOnClickListener {
                if (id > 0) {
                    startActivity(Intent(this@BookmarkActivity, InfoActivity::class.java).apply {
                        putExtra("item_id", id)
                    })
                }
            }
            view.setOnLongClickListener {
                confirmRemove(entry)
                true
            }
            view.isFocusable = true
        }
    }

    private companion object {
        const val PLACEHOLDERS = 8
    }
}
