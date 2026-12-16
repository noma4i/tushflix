package pub.kinopub.venomoose.ui

import android.os.Bundle
import pub.kinopub.venomoose.R

/**
 * "Watching" list (watchlist). Old app: ISeeActivity (singleTop).
 * TODO: determine exact role from decompiled code.
 */
class ISeeActivity : androidx.fragment.app.FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_isee)
    }
}
