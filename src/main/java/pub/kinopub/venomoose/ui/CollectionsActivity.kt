package pub.kinopub.venomoose.ui

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.launch
import pub.kinopub.venomoose.R
import pub.kinopub.venomoose.VenomooseApp

/**
 * Collections from the account; row -> CollectionActivity with items.
 */
class CollectionsActivity : FragmentActivity() {

    private lateinit var list: RecyclerView
    private lateinit var emptyView: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_list)
        findViewById<TextView>(R.id.screen_title).setText(R.string.collections_title)
        list = findViewById(R.id.screen_list)
        emptyView = findViewById(R.id.screen_empty)
        list.layoutManager = LinearLayoutManager(this)
        attachTouchFocusSync(list)
        load()
    }

    private fun load() {
        val app = application as VenomooseApp
        lifecycleScope.launch {
            try {
                val collections = app.apiClient.catalog.getCollections(sort = "date", page = 1).items
                    ?: emptyList()
                val rows = collections.map { collection ->
                    (collection.title ?: "") to
                        getString(R.string.collections_watchers, collection.watchers ?: 0)
                }
                list.adapter = SimpleRowAdapter(rows) { position ->
                    val collection = collections[position]
                    startActivity(Intent(this@CollectionsActivity, CollectionActivity::class.java).apply {
                        putExtra("collection_id", collection.id ?: 0)
                        putExtra("collection_title", collection.title ?: "")
                    })
                }
                emptyView.visibility = if (rows.isEmpty()) View.VISIBLE else View.GONE
                if (rows.isEmpty()) emptyView.setText(R.string.collections_empty)
            } catch (_: Exception) {
                emptyView.setText(R.string.error_server)
                emptyView.visibility = View.VISIBLE
            }
        }
    }
}