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
            val itemId = linkedItemId()
            val root = Intent(this, RootActivity::class.java)
            if (itemId == null) {
                startActivity(root)
            } else {
                // Task stack: RootActivity at the bottom, InfoActivity on top.
                startActivities(
                    arrayOf(root, Intent(this, InfoActivity::class.java).putExtra("item_id", itemId)),
                )
            }
        }
        finish()
    }

    /** Item id from a `tushflix://item/<id>` link, or null for a normal launch. */
    private fun linkedItemId(): Int? {
        val data = intent?.data ?: return null
        if (data.scheme != "tushflix" || data.host != "item") return null
        return data.lastPathSegment?.toIntOrNull()?.takeIf { it > 0 }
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
