package pub.tushflix.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.view.KeyEvent
import android.view.ViewTreeObserver
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import pub.tushflix.ui.components.NavigationDim
import pub.tushflix.ui.components.fadeVisible
import com.noma4i.dblayer.models.ListEntry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import pub.tushflix.R
import pub.tushflix.TushflixApp
import pub.tushflix.data.DblayerStore
import pub.tushflix.data.Ttl
import pub.tushflix.model.Item

private const val SEARCH_DEBOUNCE_MS = 400L
private const val GRID_COLUMNS = 6
private const val TAG = "TushflixSearch"
private const val SEARCH_PREFIX = "search:"
private const val SEARCH_KEEP = 30

/** List key of one search: the query trimmed, lowercased, inner spaces collapsed. */
internal fun searchKey(query: String): String =
    SEARCH_PREFIX +query.trim().lowercase().replace(Regex("\\s+"), " ")

/** Fetches the results of [query] into its stored list when stale; the newest [SEARCH_KEEP] searches stay. */
internal suspend fun syncSearch(app: TushflixApp, query: String): Result<Unit> {
    val local = app.localCatalog
    val key = searchKey(query)
    val result = local.syncList(key, Ttl.SEARCH) {
        app.apiClient.catalog.searchItems(query, "title", 20).items.orEmpty()
            .map { local.encode(it, Item.serializer()) }
    }
    result.exceptionOrNull()?.let { Log.w(TAG, "sync failed: $key", it) }
    if (result.isSuccess) {
        local.pruneLists(SEARCH_PREFIX, SEARCH_KEEP).exceptionOrNull()?.let { Log.w(TAG, "prune failed", it) }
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
 * Search screen: live query by title (400 ms after typing stops), results as item cards,
 * card -> InfoActivity.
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
        list.layoutManager = GridLayoutManager(this, GRID_COLUMNS)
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
     * Shows the stored rows of the query at once, then refreshes them (10 min). Runs until the next
     * query cancels it: the stream collector is a child of this scope.
     */
    private suspend fun runSearch(query: String) = coroutineScope {
        val app = application as TushflixApp
        val local = app.localCatalog
        val key = searchKey(query)
        val items = mutableListOf<Item>()
        val adapter = ItemCardsAdapter(items) { id ->
            if (id > 0) {
                startActivity(Intent(this@SearchActivity, InfoActivity::class.java).apply {
                    putExtra("item_id", id)
                })
            }
        }
        list.adapter = adapter
        val applier = ProjectionApplier<ListEntry, Item>(
            notifier = adapter.asNotifier(),
            map = { local.decodeItem(it.payload) },
            key = ::entryKey,
            items = items,
        )
        var failed: Boolean? = null
        // Text only when nothing is stored: error after a failed first fetch, empty after a good one.
        fun showState() {
            if (items.isNotEmpty() || failed == null) {
                emptyView.fadeVisible(false)
                return
            }
            emptyView.setText(if (failed == true) R.string.error_server else R.string.search_empty)
            emptyView.fadeVisible(true)
        }
        DblayerStore.ready.await()
        try {
            val stream = local.listStream(key, this)
            launch {
                stream.projection.collect {
                    applier.deliverProjection(it)
                    if (focusFirstResult && items.isNotEmpty()) {
                        focusFirstResult = false
                        list.post { list.findViewHolderForAdapterPosition(0)?.itemView?.requestFocus() }
                    }
                    showState()
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            Log.e(TAG, "open stream failed: $key", e)
        }
        failed = syncSearch(app, query).isFailure
        showState()
    }
}
