package pub.kinopub.venomoose.ui

import android.os.Bundle
import pub.kinopub.venomoose.R
import pub.kinopub.venomoose.databinding.ActivityEpisodeBinding

/**
 * Series episodes screen. Old app: EpisodeActivity (singleTop).
 */
class EpisodeActivity : androidx.fragment.app.FragmentActivity() {

    private lateinit var binding: ActivityEpisodeBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityEpisodeBinding.inflate(layoutInflater)
        setContentView(binding.root)
    }
}
