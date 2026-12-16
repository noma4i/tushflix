package pub.kinopub.venomoose.ui

import android.os.Bundle
import pub.kinopub.venomoose.R
import pub.kinopub.venomoose.databinding.ActivitySearchBinding

/**
 * Search screen. Old app: SearchActivity (singleTop).
 */
class SearchActivity : androidx.fragment.app.FragmentActivity() {

    private lateinit var binding: ActivitySearchBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySearchBinding.inflate(layoutInflater)
        setContentView(binding.root)
    }
}
