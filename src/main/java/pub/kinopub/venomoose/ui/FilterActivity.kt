package pub.kinopub.venomoose.ui

import android.os.Bundle
import pub.kinopub.venomoose.R

/**
 * Filter screen for catalog. Old app: FilterActivity (singleTop).
 */
class FilterActivity : androidx.fragment.app.FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_filter)
    }
}
