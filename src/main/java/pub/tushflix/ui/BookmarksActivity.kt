package pub.tushflix.ui

import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.noma4i.dblayer.eq
import com.noma4i.dblayer.models.ListEntry
import com.noma4i.dblayer.models.ListMeta
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pub.tushflix.R
import pub.tushflix.TushflixApp
import pub.tushflix.data.DblayerStore
import pub.tushflix.data.Prefetch
import pub.tushflix.data.Ttl
import pub.tushflix.data.paneKey
import pub.tushflix.model.Folder
import pub.tushflix.ui.components.ComponentHolder
import pub.tushflix.ui.components.EntryComponentAdapter
import pub.tushflix.ui.components.NavigationDim
import pub.tushflix.ui.components.ListRow
import pub.tushflix.ui.components.ListRowModel
import pub.tushflix.ui.components.PosterCardModel
import pub.tushflix.ui.components.fadeVisible

internal const val FOLDERS_KEY = Prefetch.BOOKMARKS_KEY

/** Folder sync of the screens: the fetch lives in [Prefetch.syncBookmarks]. */
internal suspend fun syncFolders(app: TushflixApp, ttlMs: Long): Result<Unit> = Prefetch.syncBookmarks(app, ttlMs)

private const val NEW_FOLDER_KEY = "new_folder"

/** The row of one folder: folder icon, title, count as value; [selected] draws the accent bar (the folder owns the pane). */
internal fun folderRow(id: Int, title: String, countText: String, selected: Boolean): ListRowModel =
    ListRowModel(key = id, iconRes = R.drawable.ic_folder, title = title, value = countText, selected = selected)

/**
 * Bookmarks, local-first, 2 panes (W5.4). Left: folder rows from the DBlayer stream "bookmarks".
 * Right: poster tiles of the focused folder from the stream [paneKey]. A focus move swaps the right
 * pane after [FOCUS_DEBOUNCE_MS]; the old tiles stay on screen until the stored rows of the new
 * folder arrive. First row creates a folder; long press or MENU on a folder deletes it.
 */
class BookmarksActivity : TushflixActivity() {

    private lateinit var folderList: RecyclerView
    private lateinit var paneList: RecyclerView
    private lateinit var emptyView: TextView
    private lateinit var folderAdapter: FolderAdapter
    private var paneAdapter: EntryComponentAdapter<PosterCardModel>? = null
    private var foldersSynced = false
    private var foldersFailed = false
    private val storedCounts = HashMap<Int, Int>()
    private var paneFolder: Int? = null
    private var paneSynced = false
    private var paneFailed = false
    private var pendingEnter = false
    private var focusJob: Job? = null
    private var paneJob: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_bookmarks)
        holdFirstFrame()
        findViewById<TextView>(R.id.screen_title).setText(R.string.bookmarks_title)
        folderList = findViewById(R.id.folder_list)
        paneList = findViewById(R.id.pane_list)
        emptyView = findViewById(R.id.pane_empty)
        folderList.layoutManager = LinearLayoutManager(this)
        paneList.layoutManager = GridLayoutManager(this, COLUMNS)
        attachTouchFocusSync(folderList)
        attachTouchFocusSync(paneList)
        NavigationDim.attach(paneList)
        folderAdapter = FolderAdapter()
        folderList.adapter = folderAdapter
        folderAdapter.setPlaceholders(PLACEHOLDERS)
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
                        folderAdapter.apply(it)
                        renderFolders()
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.e("TushflixBookmarks", "open stream failed", e)
                foldersFailed = true
            }
            foldersFailed = foldersFailed || syncFolders(app, Ttl.BOOKMARKS).isFailure
            foldersSynced = true
            renderFolders()
        }
    }

    private fun renderFolders() {
        val empty = folderAdapter.entries.isEmpty()
        folderAdapter.setPlaceholders(if (empty && !foldersSynced) PLACEHOLDERS else 0)
        val ids = folderAdapter.entries.map { it.apiId.toInt() }
        if (ids.isNotEmpty()) refreshCounts(ids)
        val current = paneFolder
        when {
            ids.isEmpty() -> if (foldersSynced) clearPane()
            current == null || current !in ids -> showFolder(ids.first())
        }
        renderPane()
    }

    /**
     * Reads the stored size of the list [paneKey] of each folder that has a [ListMeta]. The server field
     * `count` of the folder list is wrong, so the row shows this size; no meta = never fetched = no entry.
     */
    private fun refreshCounts(ids: List<Int>) {
        lifecycleScope.launch {
            DblayerStore.ready.await()
            var changed = false
            for (id in ids) {
                val key = paneKey(id)
                val stored = try {
                    if (ListMeta.where(ListMeta.listKey eq key).read().isEmpty()) null
                    else ListEntry.where(ListEntry.listKey eq key).read().size
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    android.util.Log.e("TushflixBookmarks", "count read failed folder=$id", e)
                    null
                }
                if (stored != null && storedCounts.put(id, stored) != stored) changed = true
            }
            if (changed) folderAdapter.notifyItemRangeChanged(0, folderAdapter.itemCount)
        }
    }

    private fun renderPane() {
        val noFolders = folderAdapter.entries.isEmpty()
        val paneEmpty = paneAdapter?.entries?.isEmpty() ?: true
        val text = when {
            noFolders && foldersSynced ->
                if (foldersFailed) R.string.error_server else R.string.bookmarks_empty
            !noFolders && paneFolder != null && paneSynced && paneEmpty ->
                if (paneFailed) R.string.error_server else R.string.folder_empty
            else -> null
        }
        if (text != null) emptyView.setText(text)
        emptyView.fadeVisible(text != null)
        if (paneAdapter != null || text != null) contentReady()
    }

    /** Focus on a folder row: the pane follows after the debounce, only when the folder differs. */
    private fun onFolderFocused(folderId: Int) {
        focusJob?.cancel()
        if (!shouldSwapPane(paneFolder, folderId)) return
        focusJob = lifecycleScope.launch {
            delay(FOCUS_DEBOUNCE_MS)
            showFolder(folderId)
        }
    }

    /** Swaps the right pane to [folderId]: a new stream is opened, the list switches on its first delivery. */
    private fun showFolder(folderId: Int) {
        if (!shouldSwapPane(paneFolder, folderId)) return
        val app = application as TushflixApp
        paneFolder = folderId
        markOwner()
        paneSynced = false
        paneFailed = false
        paneJob?.cancel()
        paneJob = lifecycleScope.launch {
            DblayerStore.ready.await()
            val next = bookmarkCardAdapter(
                catalog = app.localCatalog,
                columns = COLUMNS,
                onOpen = ::openItem,
                onRemove = ::confirmRemove,
                onLeftEdge = ::focusOwningFolder,
            )
            try {
                val stream = app.localCatalog.listStream(paneKey(folderId), this)
                launch {
                    stream.projection.collect {
                        next.apply(it)
                        showPane(next)
                        renderPane()
                        if (paneSynced) refreshCounts(listOf(folderId))
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.e("TushflixBookmarks", "open pane stream failed folder=$folderId", e)
                paneFailed = true
            }
            paneFailed = paneFailed || Prefetch.syncBookmarkItems(app, folderId, Ttl.BOOKMARKS).isFailure
            paneSynced = true
            showPane(next)
            renderPane()
            refreshCounts(listOf(folderId))
        }
    }

    private fun showPane(next: EntryComponentAdapter<PosterCardModel>) {
        if (paneAdapter === next) return
        paneAdapter = next
        paneList.adapter = next
        if (pendingEnter) {
            pendingEnter = false
            focusFirstTile()
        }
    }

    private fun clearPane() {
        paneJob?.cancel()
        paneFolder = null
        paneAdapter = null
        paneList.adapter = null
        markOwner()
    }

    /** Marks the folder row that owns the right pane as selected (accent bar on its left edge). */
    private fun markOwner() {
        for (i in 0 until folderList.childCount) {
            val child = folderList.getChildAt(i)
            val position = folderList.getChildAdapterPosition(child)
            val entry = if (position == RecyclerView.NO_POSITION) null else folderAdapter.folderAt(position)
            child.isSelected = entry != null && entry.apiId.toInt() == paneFolder
        }
    }

    private fun focusFirstTile() {
        paneList.post { paneList.findViewHolderForAdapterPosition(0)?.itemView?.requestFocus() }
    }

    /** RIGHT or click on a folder row: into the tiles of that folder, once its pane is shown. */
    private fun enterPane(folderId: Int?) {
        focusJob?.cancel()
        if (folderId == null || !shouldSwapPane(paneFolder, folderId)) {
            focusFirstTile()
            return
        }
        pendingEnter = true
        showFolder(folderId)
    }

    /** LEFT from the first tile column: back to the row of the folder that owns the pane. */
    private fun focusOwningFolder() {
        val position = paneFolder?.let { folderAdapter.positionOf(it) } ?: return
        val holder = folderList.findViewHolderForAdapterPosition(position)
        if (holder != null) {
            holder.itemView.requestFocus()
            return
        }
        folderList.scrollToPosition(position)
        folderList.post { folderList.findViewHolderForAdapterPosition(position)?.itemView?.requestFocus() }
    }

    private fun openItem(id: Int) {
        startActivity(Intent(this, InfoActivity::class.java).apply { putExtra("item_id", id) })
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_MENU) {
            val tile = paneList.focusedPosition()?.let { paneAdapter?.entries?.getOrNull(it) }
            if (tile != null) {
                confirmRemove(tile)
                return true
            }
            val folder = folderList.focusedPosition()?.let { folderAdapter.folderAt(it) }
            if (folder != null) {
                confirmDelete(folder)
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

    private fun confirmRemove(entry: ListEntry) {
        AlertDialog.Builder(this)
            .setTitle(R.string.folder_remove_item)
            .setPositiveButton(R.string.folder_remove_item) { _, _ -> removeItem(entry) }
            .setNegativeButton(R.string.dialog_cancel, null)
            .show()
    }

    /** The stored tile goes first and the stream removes it from the screen; a REST failure restores it. */
    private fun removeItem(entry: ListEntry) {
        val app = application as TushflixApp
        val folderId = paneFolder ?: return
        lifecycleScope.launch {
            withContext(NonCancellable) {
                try {
                    entry.destroy()
                    app.apiClient.catalog.removeBookmarkItem(entry.apiId.toInt(), folderId)
                    syncFolders(app, 0)
                } catch (e: Exception) {
                    android.util.Log.e("TushflixBookmarks", "remove item failed id=${entry.apiId}", e)
                    Prefetch.syncBookmarkItems(app, folderId, 0)
                    Toast.makeText(this@BookmarksActivity, R.string.error_server, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    /** Folder rows under the "new folder" header row: [ListRow] with the folder icon, the title and the count as value. */
    private inner class FolderAdapter : EntryAdapter<ComponentHolder>(headerCount = 1) {

        private val row = ListRow()

        fun folderAt(position: Int): ListEntry? =
            if (isHeader(position) || isPlaceholder(position)) null else entryAt(position)

        /** The adapter position of the folder row with [folderId], or -1. */
        fun positionOf(folderId: Int): Int {
            val index = entries.indexOfFirst { it.apiId.toInt() == folderId }
            return if (index < 0) -1 else index + 1
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ComponentHolder =
            ComponentHolder(row.create(parent))

        override fun onBindViewHolder(holder: ComponentHolder, position: Int) {
            val view = holder.itemView
            view.setOnClickListener(null)
            view.setOnLongClickListener(null)
            view.setOnKeyListener(null)
            view.onFocusChangeListener = null
            view.isClickable = false
            view.isFocusable = false
            when {
                isHeader(position) -> {
                    row.bind(view, ListRowModel(key = NEW_FOLDER_KEY, iconRes = R.drawable.ic_folder, title = getString(R.string.folder_new)))
                    view.setOnClickListener { askNewFolder() }
                    view.setOnKeyListener(rightKey { enterPane(null) })
                    view.isFocusable = true
                }
                isPlaceholder(position) -> row.bind(view, ListRowModel(key = position, iconRes = R.drawable.ic_folder, title = ""))
                else -> {
                    val entry = entryAt(position)
                    val folder = (application as TushflixApp).localCatalog
                        .decode(entry.payload, Folder.serializer())
                    val folderId = entry.apiId.toInt()
                    row.bind(
                        view,
                        folderRow(
                            id = folderId,
                            title = folder.title.orEmpty(),
                            countText = getString(R.string.bookmarks_count, folderCountText(storedCounts[folderId], folder.count) ?: 0),
                            selected = folderId == paneFolder,
                        ),
                    )
                    view.setOnClickListener { enterPane(folderId) }
                    view.setOnLongClickListener {
                        confirmDelete(entry)
                        true
                    }
                    view.setOnKeyListener(rightKey { enterPane(folderId) })
                    view.setOnFocusChangeListener { _, focused -> if (focused) onFolderFocused(folderId) }
                    view.isFocusable = true
                }
            }
        }

        private fun rightKey(action: () -> Unit) = View.OnKeyListener { _, keyCode, event ->
            if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT && event.action == KeyEvent.ACTION_DOWN) {
                action()
                true
            } else {
                false
            }
        }
    }

    private companion object {
        const val PLACEHOLDERS = 3
        const val COLUMNS = 3
        const val FOCUS_DEBOUNCE_MS = 150L
    }
}
