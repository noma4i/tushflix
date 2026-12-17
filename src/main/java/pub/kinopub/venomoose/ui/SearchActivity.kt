package pub.kinopub.venomoose.ui

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.launch
import pub.kinopub.venomoose.R
import pub.kinopub.venomoose.VenomooseApp
import pub.kinopub.venomoose.model.Item

/**
 * Search screen: query by title, results as item cards, card -> InfoActivity.
 */
class SearchActivity : FragmentActivity() {

    private lateinit var input: EditText
    private lateinit var list: RecyclerView
    private lateinit var emptyView: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_search)
        input = findViewById(R.id.search_input)
        list = findViewById(R.id.screen_list)
        emptyView = findViewById(R.id.screen_empty)
        list.layoutManager = GridLayoutManager(this, 4)
        attachTouchFocusSync(list)
        findViewById<Button>(R.id.search_button).setOnClickListener { search() }
        input.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH || actionId == EditorInfo.IME_ACTION_DONE) {
                search()
                true
            } else {
                false
            }
        }
    }

    private fun search() {
        val query = input.text.toString().trim()
        if (query.isEmpty()) return
        val app = application as VenomooseApp
        lifecycleScope.launch {
            try {
                val response = app.apiClient.catalog.searchItems(query, "title", 20)
                show(response.items ?: emptyList(), 0)
            } catch (_: Exception) {
                show(emptyList(), R.string.error_server)
            }
        }
    }

    private fun show(found: List<Item>, errorRes: Int) {
        list.adapter = ItemCardsAdapter(found) { id ->
            if (id > 0) {
                startActivity(Intent(this, InfoActivity::class.java).apply {
                    putExtra("item_id", id)
                })
            }
        }
        when {
            errorRes != 0 -> {
                emptyView.setText(errorRes)
                emptyView.visibility = View.VISIBLE
            }
            found.isEmpty() -> {
                emptyView.setText(R.string.search_empty)
                emptyView.visibility = View.VISIBLE
            }
            else -> emptyView.visibility = View.GONE
        }
    }
}