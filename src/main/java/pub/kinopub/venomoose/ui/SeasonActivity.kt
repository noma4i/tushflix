package pub.kinopub.venomoose.ui

import android.os.Bundle
import pub.kinopub.venomoose.R
import pub.kinopub.venomoose.databinding.ActivitySeasonBinding

/**
 * Series seasons screen. Old app: SeasonActivity (singleTop).
 */
class SeasonActivity : androidx.fragment.app.FragmentActivity() {

    private lateinit var binding: ActivitySeasonBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySeasonBinding.inflate(layoutInflater)
        setContentView(binding.root)
    }
}
