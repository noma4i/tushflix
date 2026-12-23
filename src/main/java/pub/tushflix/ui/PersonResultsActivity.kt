package pub.tushflix.ui

import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.view.View
import android.widget.TextView
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.RecyclerView
import pub.tushflix.ui.components.NavigationDim
import pub.tushflix.ui.components.fadeVisible
import pub.tushflix.ui.components.setUpVerticalList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import pub.tushflix.R
import pub.tushflix.TushflixApp
import pub.tushflix.model.Item

/**
 * Items of one person: extras `person` (name) and `kind` (`actor` or `director`). The result is
 * fetched on every open and not stored. Card -> InfoActivity.
 */
class PersonResultsActivity : TushflixActivity() {

    private lateinit var list: RecyclerView
    private lateinit var emptyView: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_list)
        val person = intent.getStringExtra(EXTRA_PERSON).orEmpty()
        val kind = intent.getStringExtra(EXTRA_KIND).orEmpty()
        findViewById<TextView>(R.id.screen_title).text = person
        list = findViewById(R.id.screen_list)
        emptyView = findViewById(R.id.screen_empty)
        list.setUpVerticalList(6)
        attachTouchFocusSync(list)
        NavigationDim.attach(list)
        if (person.isBlank()) {
            showMessage(R.string.error_server)
            return
        }
        load(person, kind)
    }

    private fun load(person: String, kind: String) {
        val app = application as TushflixApp
        val catalog = app.apiClient.catalog
        lifecycleScope.launch {
            try {
                val response = if (kind == KIND_DIRECTOR) {
                    catalog.getItemsByDirector(person, SORT_NEWEST, PER_PAGE)
                } else {
                    catalog.getItemsByActor(person, SORT_NEWEST, PER_PAGE)
                }
                val items = response.items.orEmpty().filter { (it.id ?: 0) > 0 }
                // The answer is not stored: the switches apply to it here, and again after each change.
                app.hiddenContent.shown.collect { hidden ->
                    show(items.filterNot(hidden::hides), answered = items.size)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "load failed person=$person kind=$kind", e)
                showMessage(R.string.error_server)
            }
        }
    }

    /** [answered] counts the films of the answer, hidden ones included. */
    private fun show(items: List<Item>, answered: Int) {
        list.adapter = ItemCardsAdapter(items) { id ->
            startActivity(Intent(this, InfoActivity::class.java).apply { putExtra("item_id", id) })
        }
        when {
            items.isNotEmpty() -> emptyView.fadeVisible(false)
            answered > 0 -> showMessage(R.string.hidden_content_all)
            else -> showMessage(R.string.search_empty)
        }
    }

    private fun showMessage(text: Int) {
        emptyView.setText(text)
        emptyView.fadeVisible(true)
    }

    companion object {
        const val EXTRA_PERSON = "person"
        const val EXTRA_KIND = "kind"
        const val KIND_ACTOR = "actor"
        const val KIND_DIRECTOR = "director"
        private const val SORT_NEWEST = "year-"
        private const val PER_PAGE = 50
        private const val TAG = "TushflixPerson"
    }
}
