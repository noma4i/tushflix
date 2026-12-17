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
 * Bookmark folders from the account; row -> BookmarkActivity with items.
 */
class BookmarksActivity : FragmentActivity() {

    private lateinit var list: RecyclerView
    private lateinit var emptyView: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_list)
        findViewById<TextView>(R.id.screen_title).setText(R.string.bookmarks_title)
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
                val folders = app.apiClient.catalog.getBookmarks().items ?: emptyList()
                val rows = folders.map { folder ->
                    (folder.title ?: "") to getString(R.string.bookmarks_count, folder.count ?: 0)
                }
                list.adapter = SimpleRowAdapter(rows) { position ->
                    val folder = folders[position]
                    startActivity(Intent(this@BookmarksActivity, BookmarkActivity::class.java).apply {
                        putExtra("folder_id", folder.id ?: 0)
                        putExtra("folder_title", folder.title ?: "")
                    })
                }
                emptyView.visibility = if (rows.isEmpty()) View.VISIBLE else View.GONE
                if (rows.isEmpty()) emptyView.setText(R.string.bookmarks_empty)
            } catch (_: Exception) {
                emptyView.setText(R.string.error_server)
                emptyView.visibility = View.VISIBLE
            }
        }
    }
}