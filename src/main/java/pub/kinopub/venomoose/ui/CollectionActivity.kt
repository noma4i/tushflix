package pub.kinopub.venomoose.ui

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.launch
import pub.kinopub.venomoose.R
import pub.kinopub.venomoose.VenomooseApp

/**
 * Items inside one collection; card -> InfoActivity.
 */
class CollectionActivity : FragmentActivity() {

    private lateinit var list: RecyclerView
    private lateinit var emptyView: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_list)
        findViewById<TextView>(R.id.screen_title).text =
            intent.getStringExtra("collection_title").orEmpty()
        list = findViewById(R.id.screen_list)
        emptyView = findViewById(R.id.screen_empty)
        list.layoutManager = GridLayoutManager(this, 4)
        attachTouchFocusSync(list)
        load()
    }

    private fun load() {
        val collectionId = intent.getIntExtra("collection_id", 0)
        if (collectionId <= 0) {
            emptyView.setText(R.string.error_server)
            emptyView.visibility = View.VISIBLE
            return
        }
        val app = application as VenomooseApp
        lifecycleScope.launch {
            try {
                val items = app.apiClient.catalog.getCollectionItems(collectionId).items ?: emptyList()
                list.adapter = ItemCardsAdapter(items) { id ->
                    if (id > 0) {
                        startActivity(Intent(this@CollectionActivity, InfoActivity::class.java).apply {
                            putExtra("item_id", id)
                        })
                    }
                }
                emptyView.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
                if (items.isEmpty()) emptyView.setText(R.string.collections_empty)
            } catch (_: Exception) {
                emptyView.setText(R.string.error_server)
                emptyView.visibility = View.VISIBLE
            }
        }
    }
}