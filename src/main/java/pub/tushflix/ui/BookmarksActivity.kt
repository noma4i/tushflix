package pub.tushflix.ui

import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.noma4i.dblayer.models.ListEntry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pub.tushflix.R
import pub.tushflix.TushflixApp
import pub.tushflix.data.DblayerStore
import pub.tushflix.data.Ttl
import pub.tushflix.model.Folder

internal const val FOLDERS_KEY = "bookmarks"

/** Syncs the folder list into the local store; stored rows are kept when the fetch fails. */
internal suspend fun syncFolders(app: TushflixApp, ttlMs: Long): Result<Unit> =
    app.localCatalog.syncList(FOLDERS_KEY, ttlMs) {
        (app.apiClient.catalog.getBookmarks().items ?: emptyList())
            .map { app.localCatalog.encode(it, Folder.serializer()) }
    }

/**
 * Bookmark folders, local-first: rows come from the DBlayer stream "bookmarks" and update in
 * place. First row creates a folder; long press or MENU on a folder deletes it. Row -> BookmarkActivity.
 */
class BookmarksActivity : FragmentActivity() {

    private lateinit var list: RecyclerView
    private lateinit var emptyView: TextView
    private lateinit var adapter: FolderAdapter
    private var synced = false
    private var syncFailed = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_list)
        findViewById<TextView>(R.id.screen_title).setText(R.string.bookmarks_title)
        list = findViewById(R.id.screen_list)
        emptyView = findViewById(R.id.screen_empty)
        list.layoutManager = GridLayoutManager(this, 4)
        attachTouchFocusSync(list)
        adapter = FolderAdapter()
        list.adapter = adapter
        adapter.setPlaceholders(PLACEHOLDERS)
        open()
    }

    private fun open() {
        val app = application as TushflixApp
        lifecycleScope.launch {
            DblayerStore.ready.await()
            try {
                val stream = app.localCatalog.listStream(FOLDERS_KEY, this)
                launch {
                    stream.projection.collect {
                        adapter.apply(it)
                        render()
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.e("TushflixBookmarks", "open stream failed", e)
                syncFailed = true
            }
            syncFailed = syncFailed || syncFolders(app, Ttl.BOOKMARKS).isFailure
            synced = true
            render()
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
        if (keyCode == KeyEvent.KEYCODE_MENU) {
            val position = list.focusedPosition()
            if (position != null && adapter.folderAt(position) != null) {
                confirmDelete(adapter.folderAt(position)!!)
                return true
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun askNewFolder() {
        val input = EditText(this).apply {
            setHint(R.string.folder_new_hint)
            setSingleLine()
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.folder_new)
            .setView(input)
            .setPositiveButton(R.string.folder_create) { _, _ ->
                val title = input.text.toString().trim()
                if (title.isNotEmpty()) createFolder(title)
            }
            .setNegativeButton(R.string.dialog_cancel, null)
            .show()
    }

    private fun createFolder(title: String) {
        val app = application as TushflixApp
        lifecycleScope.launch {
            try {
                withContext(NonCancellable) {
                    app.apiClient.catalog.createBookmark(title)
                    syncFolders(app, 0).getOrThrow()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.e("TushflixBookmarks", "create folder failed", e)
                Toast.makeText(this@BookmarksActivity, R.string.error_server, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun confirmDelete(entry: ListEntry) {
        val title = (application as TushflixApp).localCatalog.decode(entry.payload, Folder.serializer()).title.orEmpty()
        AlertDialog.Builder(this)
            .setTitle(R.string.folder_delete)
            .setMessage(getString(R.string.folder_delete_confirm, title))
            .setPositiveButton(R.string.dialog_delete) { _, _ -> deleteFolder(entry) }
            .setNegativeButton(R.string.dialog_cancel, null)
            .show()
    }

    /** The stored row goes first and the stream removes it from the screen; a REST failure restores it. */
    private fun deleteFolder(entry: ListEntry) {
        val app = application as TushflixApp
        lifecycleScope.launch {
            withContext(NonCancellable) {
                try {
                    entry.destroy()
                    app.apiClient.catalog.deleteBookmark(entry.apiId.toInt())
                } catch (e: Exception) {
                    android.util.Log.e("TushflixBookmarks", "delete folder failed id=${entry.apiId}", e)
                    syncFolders(app, 0)
                    Toast.makeText(this@BookmarksActivity, R.string.error_server, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private inner class FolderAdapter : EntryAdapter<FolderAdapter.RowVH>(headerCount = 1) {

        inner class RowVH(view: View) : RecyclerView.ViewHolder(view) {
            val title: TextView = view.findViewById(R.id.tile_title)
            val meta: TextView = view.findViewById(R.id.tile_meta)
        }

        fun folderAt(position: Int): ListEntry? =
            if (isHeader(position) || isPlaceholder(position)) null else entryAt(position)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RowVH =
            RowVH(LayoutInflater.from(parent.context).inflate(R.layout.card_folder_tile, parent, false))

        override fun onBindViewHolder(holder: RowVH, position: Int) {
            val view = holder.itemView
            view.setOnClickListener(null)
            view.setOnLongClickListener(null)
            view.isClickable = false
            view.isFocusable = false
            holder.title.text = ""
            holder.meta.text = ""
            when {
                isHeader(position) -> {
                    holder.title.setText(R.string.folder_new)
                    view.setOnClickListener { askNewFolder() }
                    view.isFocusable = true
                }
                isPlaceholder(position) -> Unit
                else -> {
                    val entry = entryAt(position)
                    val folder = (application as TushflixApp).localCatalog
                        .decode(entry.payload, Folder.serializer())
                    holder.title.text = folder.title.orEmpty()
                    holder.meta.text = getString(R.string.bookmarks_count, folder.count ?: 0)
                    view.setOnClickListener {
                        startActivity(Intent(this@BookmarksActivity, BookmarkActivity::class.java).apply {
                            putExtra("folder_id", folder.id ?: 0)
                            putExtra("folder_title", folder.title.orEmpty())
                        })
                    }
                    view.setOnLongClickListener {
                        confirmDelete(entry)
                        true
                    }
                    view.isFocusable = true
                }
            }
        }
    }

    private companion object {
        const val PLACEHOLDERS = 3
    }
}
