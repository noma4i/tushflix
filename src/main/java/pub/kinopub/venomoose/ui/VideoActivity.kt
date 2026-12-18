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
 * All videos of an item (episodes of a movie pack or series); row plays it.
 */
class VideoActivity : FragmentActivity() {

    private lateinit var list: RecyclerView
    private lateinit var emptyView: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_list)
        findViewById<TextView>(R.id.screen_title).setText(R.string.episodes_title)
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
                val item = app.apiClient.catalog.getItemDetails(itemId).item
                val videos = item?.videos ?: emptyList()
                if (videos.isEmpty()) {
                    showEmpty(R.string.episodes_empty)
                    return@launch
                }
                val rows = videos.map { video ->
                    "${video.number ?: 0}. ${video.title ?: ""}".trim() to
                        durationText(video.duration ?: 0L)
                }
                list.adapter = SimpleRowAdapter(rows) { position ->
                    startActivity(Intent(this@VideoActivity, PlayerActivity::class.java).apply {
                        putExtra("item_id", itemId)
                        putExtra("video_id", videos[position].id ?: 0)
                    })
                }
                emptyView.visibility = View.GONE
            } catch (_: Exception) {
                showError()
            }
        }
    }

    private fun durationText(seconds: Long): String {
        if (seconds <= 0) return ""
        return "%d:%02d".format(seconds / 60, seconds % 60)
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