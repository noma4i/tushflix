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
import pub.tushflix.databinding.ActivityLaunchBinding

/**
 * Launcher activity (singleTop, exported). Shows the logo, then after
 * [SPLASH_MIN_MS] navigates: not activated -> ActivateActivity,
 * activated -> RootActivity. Routing waits while the Activity is stopped.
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

    private fun route() {
        val authRepo = (application as TushflixApp).authRepository
        val intent = if (authRepo.isTokenValid()) {
            Intent(this, RootActivity::class.java)
        } else {
            Intent(this, ActivateActivity::class.java)
        }

        startActivity(intent)
        finish()
    }

    private companion object {
        const val SPLASH_MIN_MS = 1200L
        const val FADE_IN_MS = 300L
    }
}
