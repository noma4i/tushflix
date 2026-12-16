package pub.kinopub.venomoose.ui

import android.os.Bundle
import pub.kinopub.venomoose.R

/**
 * Collections listing. Old app: CollectionsActivity (singleTop).
 */
class CollectionsActivity : androidx.fragment.app.FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_collections)
    }
}
