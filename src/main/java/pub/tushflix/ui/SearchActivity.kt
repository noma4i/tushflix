package pub.tushflix.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView
import pub.tushflix.ui.components.CardWidth
import pub.tushflix.ui.components.ComponentHolder
import pub.tushflix.ui.components.NavigationDim
import pub.tushflix.ui.components.PosterCard
import pub.tushflix.ui.components.fadeVisible
import pub.tushflix.ui.components.setUpVerticalList
import com.noma4i.dblayer.eq
import com.noma4i.dblayer.models.ListEntry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pub.tushflix.R
import pub.tushflix.TushflixApp
import pub.tushflix.data.DblayerStore
import pub.tushflix.data.Ttl
import pub.tushflix.model.Item

private const val SEARCH_DEBOUNCE_MS = 400L
private const val GRID_COLUMNS = 6
private const val TAG = "TushflixSearch"
private const val SEARCH_KEEP = 30
private const val SEARCH_LIMIT = 20

/** List key of one search: the query trimmed, lowercased, inner spaces collapsed. */
internal fun searchKey(query: String, field: SearchField = SearchField.TITLE): String =
    field.prefix + query.trim().lowercase().replace(Regex("\\s+"), " ")

/**
 * Fetches the results of [query] in [field] into its stored list when stale; the newest [SEARCH_KEEP]
 * searches of each field stay.
 */
internal suspend fun syncSearch(app: TushflixApp, query: String, field: SearchField = SearchField.TITLE): Result<Unit> {
    val local = app.localCatalog
    val key = searchKey(query, field)
    val result = local.syncList(key, Ttl.SEARCH) {
        app.apiClient.catalog.searchItems(query, field.field, SEARCH_LIMIT).items.orEmpty()
            .map { local.encode(it, Item.serializer()) }
    }
    result.exceptionOrNull()?.let { Log.w(TAG, "sync failed: $key", it) }
    if (result.isSuccess) {
        local.pruneLists(field.prefix, SEARCH_KEEP).exceptionOrNull()?.let { Log.w(TAG, "prune failed", it) }
    }
    return result
}

/**
 * Opens the search screen when [event] is KEYCODE_SEARCH or KEYCODE_VOICE_ASSIST.
 * Every screen calls it from its key dispatch: there is no shared base activity.
 */
fun Activity.handleSearchKey(event: KeyEvent): Boolean {
    if (event.action != KeyEvent.ACTION_DOWN) return false
    if (event.keyCode != KeyEvent.KEYCODE_SEARCH && event.keyCode != KeyEvent.KEYCODE_VOICE_ASSIST) return false
    startActivity(Intent(this, SearchActivity::class.java))
    return true
}

/**
 * Search screen: live query by title, director and cast (400 ms after typing stops), results as item
 * cards in sections, card -> InfoActivity.
 */
class SearchActivity : TushflixActivity() {

    private lateinit var input: EditText
    private lateinit var list: RecyclerView
    private lateinit var emptyView: TextView

    private var searchJob: Job? = null
    private var focusFirstResult = false
    private val focusListener = ViewTreeObserver.OnGlobalFocusChangeListener { _, newFocus ->
        if (newFocus != null && newFocus !== input && list.findContainingViewHolder(newFocus) != null) hideKeyboard()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_search)
        input = findViewById(R.id.search_input)
        list = findViewById(R.id.screen_list)
        emptyView = findViewById(R.id.screen_empty)
        list.setUpVerticalList(GRID_COLUMNS) { (list.adapter as? SearchSectionsAdapter)?.isHeader(it) == true }
        attachTouchFocusSync(list)
        NavigationDim.attach(list)
        input.doAfterTextChanged { scheduleSearch(it?.toString().orEmpty()) }
        input.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH || actionId == EditorInfo.IME_ACTION_DONE) {
                scheduleSearch(input.text.toString(), immediate = true)
                hideKeyboard()
                focusFirstResult = true
                true
            } else {
                false
            }
        }
        window.decorView.viewTreeObserver.addOnGlobalFocusChangeListener(focusListener)
        input.requestFocus()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK && keyboardShown()) {
            hideKeyboard()
            return true
        }
        if (keyCode == KeyEvent.KEYCODE_SEARCH || keyCode == KeyEvent.KEYCODE_VOICE_ASSIST) {
            input.requestFocus()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onDestroy() {
        window.decorView.viewTreeObserver.removeOnGlobalFocusChangeListener(focusListener)
        super.onDestroy()
    }

    private fun keyboardShown(): Boolean =
        ViewCompat.getRootWindowInsets(window.decorView)?.isVisible(WindowInsetsCompat.Type.ime()) == true

    private fun hideKeyboard() {
        getSystemService(Context.INPUT_METHOD_SERVICE).let { it as InputMethodManager }
            .hideSoftInputFromWindow(input.windowToken, 0)
    }

    /** One debounce job: every call cancels the pending one and starts again. */
    private fun scheduleSearch(raw: String, immediate: Boolean = false) {
        searchJob?.cancel()
        val query = raw.trim()
        if (query.isEmpty()) {
            emptyView.fadeVisible(false)
            list.adapter = null
            return
        }
        searchJob = lifecycleScope.launch {
            if (!immediate) delay(SEARCH_DEBOUNCE_MS)
            runSearch(query)
        }
    }

    /**
     * Shows the stored rows of the query at once, then refreshes them (10 min), all sections at the same
     * time. Runs until the next query cancels it: every collector and sync is a child of this scope.
     */
    private suspend fun runSearch(query: String) = coroutineScope {
        val adapter = SearchSectionsAdapter { id ->
            if (id > 0) {
                startActivity(Intent(this@SearchActivity, InfoActivity::class.java).apply {
                    putExtra("item_id", id)
                })
            }
        }
        list.adapter = adapter
        val sections = MutableList(SearchField.entries.size) { SearchSection() }
        fun show() {
            val rows = searchRows(sections)
            adapter.submit(rows)
            val first = rows.indexOfFirst { it is SearchRow.Film }
            if (focusFirstResult && first >= 0) {
                focusFirstResult = false
                list.post { list.findViewHolderForAdapterPosition(first)?.itemView?.requestFocus() }
            }
            val message = searchMessage(sections)
            if (message != SearchMessage.NONE) {
                emptyView.setText(
                    when (message) {
                        SearchMessage.SERVER_ERROR -> R.string.error_server
                        SearchMessage.ALL_HIDDEN -> R.string.hidden_content_all
                        else -> R.string.search_empty
                    },
                )
            }
            emptyView.fadeVisible(message != SearchMessage.NONE)
        }
        DblayerStore.ready.await()
        SearchField.entries.forEach { field ->
            launch {
                followSection(query, field) {
                    sections[field.ordinal] = it
                    show()
                }
            }
        }
    }

    /** Reports one section of [query]: its stored rows as they change, and the end of its sync. */
    private suspend fun followSection(query: String, field: SearchField, report: (SearchSection) -> Unit) =
        coroutineScope {
            val app = application as TushflixApp
            val local = app.localCatalog
            val key = searchKey(query, field)
            // The screen diffs the shown rows of all sections, so the steps of one section go nowhere.
            val applier = ProjectionApplier<ListEntry, Item>(
                notifier = SilentNotifier,
                map = { local.decodeItem(it.payload) },
                key = ::entryKey,
            )
            var read = false
            var broken = false
            var stored = false
            // Stored rows that arrived, hidden ones included.
            var arrived = 0
            var sync: Result<Unit>? = null
            fun publish() {
                // Synced only when the rows the sync stored arrived too: else a later section would show first.
                // A broken stream brings no rows, so nothing is waited for.
                val synced = sync != null && read && (broken || !stored || arrived > 0)
                // With stored rows the section is answered, also when all of them are hidden (L7.7).
                val rows = applier.items.toList()
                val failed = sync?.isFailure == true && arrived == 0
                report(SearchSection(rows, synced, failed, allHidden = arrived > 0 && rows.isEmpty()))
            }
            try {
                val films = local.filmStream(key, this)
                launch {
                    films.collect {
                        applier.deliverFilms(it)
                        arrived = it.stored
                        broken = it.broken
                        read = it.revision != null || broken
                        publish()
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                Log.e(TAG, "open stream failed: $key", e)
                read = true
                broken = true
            }
            val result = syncSearch(app, query, field)
            stored = hasStoredRows(key)
            sync = result
            publish()
        }

    private suspend fun hasStoredRows(key: String): Boolean = withContext(Dispatchers.IO) {
        try {
            ListEntry.where(ListEntry.listKey eq key).read().isNotEmpty()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            Log.e(TAG, "read failed: $key", e)
            false
        }
    }
}

private object SilentNotifier : ListNotifier {
    override fun inserted(index: Int) = Unit
    override fun changed(index: Int) = Unit
    override fun removed(index: Int, count: Int) = Unit
    override fun moved(from: Int, to: Int) = Unit
}

private const val VIEW_FILM = 0
private const val VIEW_SECTION = 1

/** Section headers and item cards of the search grid. [submit] diffs by key, so shown cards keep view and focus. */
private class SearchSectionsAdapter(private val onClick: (Int) -> Unit) : RecyclerView.Adapter<ComponentHolder>() {

    private val card = PosterCard(CardWidth.FILL)
    private var rows: List<SearchRow> = emptyList()
    private val ids = HashMap<String, Long>()

    init {
        setHasStableIds(true)
    }

    fun isHeader(position: Int): Boolean = rows.getOrNull(position) is SearchRow.Header

    fun submit(next: List<SearchRow>) {
        val old = rows
        if (old == next) return
        val diff = DiffUtil.calculateDiff(object : DiffUtil.Callback() {
            override fun getOldListSize() = old.size
            override fun getNewListSize() = next.size
            override fun areItemsTheSame(oldPosition: Int, newPosition: Int) = old[oldPosition].key == next[newPosition].key
            override fun areContentsTheSame(oldPosition: Int, newPosition: Int) = old[oldPosition] == next[newPosition]
        })
        rows = next
        diff.dispatchUpdatesTo(this)
    }

    override fun getItemCount(): Int = rows.size

    override fun getItemId(position: Int): Long = ids.getOrPut(rows[position].key) { ids.size.toLong() }

    override fun getItemViewType(position: Int): Int = if (isHeader(position)) VIEW_SECTION else VIEW_FILM

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ComponentHolder = ComponentHolder(
        if (viewType == VIEW_SECTION) {
            LayoutInflater.from(parent.context).inflate(R.layout.component_grid_header, parent, false)
        } else {
            card.create(parent)
        },
    )

    override fun onBindViewHolder(holder: ComponentHolder, position: Int) {
        when (val row = rows[position]) {
            is SearchRow.Header -> row.section.header?.let { (holder.itemView as TextView).setText(it) }
            is SearchRow.Film -> card.bindItem(holder.itemView, row.item, position, null, onClick)
        }
    }

    override fun onViewRecycled(holder: ComponentHolder) {
        if (holder.itemViewType == VIEW_FILM) card.unbind(holder.itemView)
    }
}
