package pub.kinopub.venomoose.ui

import android.app.Activity
import android.os.Bundle
import pub.kinopub.venomoose.R

/**
 * Main screen container. Old app: RootActivity (singleTask).
 * Leanback 1.0.0 BrowseFragment is a framework android.app.Fragment
 * (javap: BrandedFragment extends android.app.Fragment), so the host must
 * be a framework Activity with the framework FragmentManager.
 */
class RootActivity : Activity() {

    @Suppress("DEPRECATION")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_root)
        if (savedInstanceState == null) {
            fragmentManager.beginTransaction()
                .replace(R.id.root_container, BrowseFragment())
                .commit()
        }
    }
}