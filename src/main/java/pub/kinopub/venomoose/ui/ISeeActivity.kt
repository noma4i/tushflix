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
 * Watching list from the account; card opens InfoActivity.
 */
class ISeeActivity : FragmentActivity() {

    private lateinit var list: RecyclerView
    private lateinit var emptyView: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_list)
        findViewById<TextView>(R.id.screen_title).setText(R.string.isee_title)
        list = findViewById(R.id.screen_list)
        emptyView = findViewById(R.id.screen_empty)
        list.layoutManager = GridLayoutManager(this, 4)
        attachTouchFocusSync(list)
        load()
    }

    private fun load() {
        val app = application as VenomooseApp
        lifecycleScope.launch {
            try {
                // Continue watching: history entries with progress, not finished.
                val entries = (app.apiClient.catalog.getHistory(1).history ?: emptyList())
                    .filter { (it.time ?: 0) > 0 && it.item?.finished != true }
                if (entries.isEmpty()) {
                    emptyView.setText(R.string.isee_empty)
                    emptyView.visibility = View.VISIBLE
                    return@launch
                }
                val rows = entries.map { entry ->
                    (entry.item?.title ?: "") to metaText(entry)
                }
                list.adapter = SimpleRowAdapter(rows) { position ->
                    val entry = entries[position]
                    startActivity(Intent(this@ISeeActivity, PlayerActivity::class.java).apply {
                        putExtra("item_id", entry.item?.id ?: 0)
                        putExtra("video_id", entry.media?.id ?: 0)
                    })
                }
                emptyView.visibility = View.GONE
            } catch (_: Exception) {
                emptyView.setText(R.string.error_server)
                emptyView.visibility = View.VISIBLE
            }
        }
    }

    private fun metaText(entry: pub.kinopub.venomoose.model.HistoryEntry): String {
        val year = entry.item?.year?.toString().orEmpty()
        val watched = entry.time ?: 0
        val total = (entry.media?.duration ?: 0L).toInt()
        fun fmt(seconds: Int): String = "%d:%02d".format(seconds / 60, seconds % 60)
        val progress = if (total > 0) "${fmt(watched)} / ${fmt(total)}" else fmt(watched)
        return listOf(year, progress).filter { it.isNotBlank() }.joinToString(" · ")
    }
}