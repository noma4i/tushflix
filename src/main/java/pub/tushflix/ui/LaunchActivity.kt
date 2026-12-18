package pub.tushflix.ui

import android.content.Intent
import android.os.Bundle
import pub.tushflix.R
import pub.tushflix.TushflixApp
import pub.tushflix.databinding.ActivityLaunchBinding

/**
 * Launcher activity. Checks activation status and navigates accordingly.
 * Old app: LaunchActivity (singleTop, exported).
 * If not activated -> ActivateActivity. If activated -> RootActivity.
 */
class LaunchActivity : androidx.appcompat.app.AppCompatActivity() {

    private lateinit var binding: ActivityLaunchBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityLaunchBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val authRepo = (application as TushflixApp).authRepository
        val intent = if (authRepo.isTokenValid()) {
            Intent(this, RootActivity::class.java)
        } else {
            Intent(this, ActivateActivity::class.java)
        }

        startActivity(intent)
        finish()
    }
}
