package pub.kinopub.venomoose.ui

import android.os.Bundle
import pub.kinopub.venomoose.R

/**
 * Server speed test. Old app: SpeedtestActivity (singleTop).
 * Optional — skip in initial release.
 */
class SpeedtestActivity : androidx.fragment.app.FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_speedtest)
    }
}
