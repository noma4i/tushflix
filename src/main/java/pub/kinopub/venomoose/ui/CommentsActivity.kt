package pub.kinopub.venomoose.ui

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
 * Comments of an item: author as title, date and message preview as meta.
 */
class CommentsActivity : FragmentActivity() {

    private lateinit var list: RecyclerView
    private lateinit var emptyView: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_list)
        findViewById<TextView>(R.id.screen_title).setText(R.string.comments_title)
        list = findViewById(R.id.screen_list)
        emptyView = findViewById(R.id.screen_empty)
        list.layoutManager = LinearLayoutManager(this)
        attachTouchFocusSync(list)
        load()
    }

    private fun load() {
        val itemId = intent.getIntExtra("item_id", 0)
        if (itemId <= 0) {
            showError()
            return
        }
        val app = application as VenomooseApp
        lifecycleScope.launch {
            try {
                val comments = app.apiClient.catalog.getItemComments(itemId).comments ?: emptyList()
                if (comments.isEmpty()) {
                    showEmpty(R.string.comments_empty)
                    return@launch
                }
                val rows = comments.map { comment ->
                    (comment.user?.name ?: "") to preview(comment.created ?: "", comment.message ?: "")
                }
                list.adapter = SimpleRowAdapter(rows) { }
                emptyView.visibility = View.GONE
            } catch (_: Exception) {
                showError()
            }
        }
    }

    private fun preview(date: String, message: String): String {
        val text = message.replace('\n', ' ').trim()
        val cut = if (text.length > 90) text.take(90) + "…" else text
        return listOf(date, cut).filter { it.isNotBlank() }.joinToString(" · ")
    }

    private fun showEmpty(res: Int) {
        emptyView.setText(res)
        emptyView.visibility = View.VISIBLE
    }

    private fun showError() {
        emptyView.setText(R.string.error_server)
        emptyView.visibility = View.VISIBLE
    }
}