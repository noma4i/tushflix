package pub.tushflix.ui

import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.view.View
import android.widget.TextView
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import pub.tushflix.ui.components.NavigationDim
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import pub.tushflix.R
import pub.tushflix.TushflixApp
import pub.tushflix.model.Item

/**
 * Items of one person: extras `person` (name) and `kind` (`actor` or `director`). The result is
 * fetched on every open and not stored. Card -> InfoActivity.
 */
class PersonResultsActivity : FragmentActivity() {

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
        list.layoutManager = GridLayoutManager(this, 6)
        attachTouchFocusSync(list)
        NavigationDim.attach(list)
        if (person.isBlank()) {
            showMessage(R.string.error_server)
            return
        }
        load(person, kind)
    }

    private fun load(person: String, kind: String) {
        val catalog = (application as TushflixApp).apiClient.catalog
        lifecycleScope.launch {
            try {
                val response = if (kind == KIND_DIRECTOR) {
                    catalog.getItemsByDirector(person, SORT_NEWEST, PER_PAGE)
                } else {
                    catalog.getItemsByActor(person, SORT_NEWEST, PER_PAGE)
                }
                val items = response.items.orEmpty().filter { (it.id ?: 0) > 0 }
                if (items.isEmpty()) {
                    showMessage(R.string.search_empty)
                    return@launch
                }
                list.adapter = ItemCardsAdapter(items) { id ->
                    startActivity(Intent(this@PersonResultsActivity, InfoActivity::class.java).apply {
                        putExtra("item_id", id)
                    })
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "load failed person=$person kind=$kind", e)
                showMessage(R.string.error_server)
            }
        }
    }

    private fun showMessage(text: Int) {
        emptyView.setText(text)
        emptyView.visibility = View.VISIBLE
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
