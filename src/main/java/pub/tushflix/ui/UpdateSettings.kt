package pub.tushflix.ui

import android.view.ViewGroup
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import pub.tushflix.R
import pub.tushflix.TushflixApp
import pub.tushflix.ui.components.ListRow
import pub.tushflix.ui.components.ListRowModel
import pub.tushflix.update.CheckResult

/** Settings section of the update (spec 13 U7): check at start on/off, check now. */
internal class UpdateSettings(private val activity: FragmentActivity, container: ViewGroup) {

    private val updates = (activity.application as TushflixApp).updates
    private val rows = ListRow()
    private val toggle = rows.create(container).also(container::addView)
    private val check = rows.create(container).also(container::addView)
    private var job: Job? = null

    init {
        bindToggle()
        bindCheck(null)
        toggle.setOnClickListener {
            updates.checkOnStart = !updates.checkOnStart
            bindToggle()
        }
        check.setOnClickListener { checkNow() }
    }

    private fun bindToggle() {
        rows.bind(toggle, toggleModel(0, activity.getString(R.string.update_check_on_start), updates.checkOnStart))
    }

    private fun bindCheck(answer: String?) {
        rows.bind(
            check,
            ListRowModel(key = "check", title = activity.getString(R.string.update_check_now), value = answer),
        )
    }

    private fun checkNow() {
        if (job?.isActive == true) return
        bindCheck(activity.getString(R.string.update_checking))
        job = activity.lifecycleScope.launch {
            val answer = when (val result = updates.checkNow()) {
                is CheckResult.Newer -> activity.getString(R.string.update_available, result.info.version)
                CheckResult.Latest -> activity.getString(R.string.update_latest)
                CheckResult.Failed -> activity.getString(R.string.update_check_failed)
            }
            bindCheck(answer)
        }
    }
}
