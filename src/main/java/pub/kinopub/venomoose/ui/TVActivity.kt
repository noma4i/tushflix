package pub.kinopub.venomoose.ui

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.TextView
import android.widget.Toast
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.launch
import pub.kinopub.venomoose.R
import pub.kinopub.venomoose.VenomooseApp
import pub.kinopub.venomoose.model.StreamUrls

/**
 * TV channels from the account; row plays the channel stream in PlayerActivity.
 */
class TVActivity : FragmentActivity() {

    private lateinit var list: RecyclerView
    private lateinit var emptyView: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_list)
        findViewById<TextView>(R.id.screen_title).setText(R.string.tv_title)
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
                val channels = app.apiClient.catalog.getTV().channels ?: emptyList()
                val rows = channels.map { channel ->
                    (channel.name ?: channel.title ?: "") to (channel.current ?: "")
                }
                list.adapter = SimpleRowAdapter(rows) { position ->
                    val stream = channels[position].stream.orEmpty()
                    if (stream.isNotBlank()) {
                        startActivity(Intent(this@TVActivity, PlayerActivity::class.java).apply {
                            putExtra("stream_url", stream)
                        })
                    } else {
                        Toast.makeText(
                            this@TVActivity,
                            R.string.error_server,
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                }
                emptyView.visibility = if (rows.isEmpty()) View.VISIBLE else View.GONE
                if (rows.isEmpty()) emptyView.setText(R.string.tv_empty)
            } catch (_: Exception) {
                emptyView.setText(R.string.error_server)
                emptyView.visibility = View.VISIBLE
            }
        }
    }
}