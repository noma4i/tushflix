package pub.tushflix.ui

import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import pub.tushflix.TushflixApp
import pub.tushflix.auth.SessionState
import pub.tushflix.databinding.ActivityLaunchBinding

/** A `tushflix://item/<id>` link; [playMediaId] set = play that media at once (`?play=<mediaId>`). */
internal data class ItemLink(val itemId: Int, val playMediaId: Int?)

/** Null = not an item link: a normal launch. */
internal fun itemLink(scheme: String?, host: String?, lastSegment: String?, play: String?): ItemLink? {
    if (scheme != "tushflix" || host != "item") return null
    val itemId = lastSegment?.toIntOrNull()?.takeIf { it > 0 } ?: return null
    return ItemLink(itemId, play?.toIntOrNull()?.takeIf { it >= 0 })
}

/**
 * Launcher activity (singleTop, exported). Shows the logo, then after
 * [SPLASH_MIN_MS] renews the session and navigates: needs activation -> ActivateActivity,
 * valid or offline -> RootActivity. Routing waits while the Activity is stopped.
 */
class LaunchActivity : androidx.appcompat.app.AppCompatActivity() {

    private lateinit var binding: ActivityLaunchBinding
    private var createdAtMs = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        createdAtMs = SystemClock.elapsedRealtime()
        binding = ActivityLaunchBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.launchLogo.animate().alpha(1f).setDuration(FADE_IN_MS).start()

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                val remaining = SPLASH_MIN_MS - (SystemClock.elapsedRealtime() - createdAtMs)
                if (remaining > 0) delay(remaining)
                route()
            }
        }
    }

    private suspend fun route() {
        val app = application as TushflixApp
        // The logo stays while a refresh runs; the refresh is bounded and never blocks the main thread.
        if (app.authRepository.ensureSession() == SessionState.NeedsActivation) {
            startActivity(Intent(this, ActivateActivity::class.java))
        } else {
            app.startSession()
            val data = intent?.data
            val link = itemLink(data?.scheme, data?.host, data?.lastPathSegment, data?.getQueryParameter("play"))
            val root = Intent(this, RootActivity::class.java)
            if (link == null) {
                startActivity(root)
            } else {
                // Task stack: RootActivity at the bottom, InfoActivity on it; a play link adds the player,
                // so BACK from the player is the item page.
                val stack = mutableListOf(root, Intent(this, InfoActivity::class.java).putExtra("item_id", link.itemId))
                link.playMediaId?.let { mediaId ->
                    root.putExtra(RootActivity.EXTRA_CHECK_UPDATE, false)
                    stack += Intent(this, PlayerActivity::class.java)
                        .putExtra("item_id", link.itemId)
                        .putExtra("video_id", mediaId)
                }
                startActivities(stack.toTypedArray())
            }
        }
        finish()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
    }

    private companion object {
        const val SPLASH_MIN_MS = 1200L
        const val FADE_IN_MS = 300L
    }
}
