package pub.kinopub.venomoose.ui

import android.os.Bundle
import pub.kinopub.venomoose.R

/**
 * Watch history. Old app: history/HistoryActivity (singleTop).
 */
class HistoryActivity : androidx.fragment.app.FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_history)
    }
}
