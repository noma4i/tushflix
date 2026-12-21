package pub.tushflix.ui

import android.util.Log
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import com.noma4i.dblayer.models.ListEntry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import pub.tushflix.TushflixApp
import pub.tushflix.data.DblayerStore
import pub.tushflix.data.Prefetch
import pub.tushflix.data.Ttl
import pub.tushflix.model.User
import java.util.TimeZone

private const val TAG = "TushflixSubscription"

/** The subscription days of Home (R4.9a), from the stored account row, live. */
internal class SubscriptionLine(private val activity: FragmentActivity, private val view: TextView) {

    private val app = activity.application as TushflixApp
    private val prefs = SubscriptionPrefs(activity)
    private var user: User? = null

    init {
        val users = ProjectionApplier<ListEntry, User>(
            NoNotifier,
            { app.localCatalog.decode(it.payload, User.serializer()) },
            ::entryKey,
        )
        activity.lifecycleScope.launch {
            DblayerStore.ready.await()
            try {
                app.localCatalog.listStream(Prefetch.USER_KEY, this).projection.collect {
                    users.deliverProjection(it)
                    user = users.items.firstOrNull()
                    render()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "open account stream failed", e)
            }
        }
    }

    /** Each show of Home: the day may have changed; a stored row older than its TTL is fetched again. */
    fun onShow() {
        render()
        activity.lifecycleScope.launch {
            DblayerStore.ready.await()
            val failure = Prefetch.syncUser(app, Ttl.ACCOUNT).exceptionOrNull()
            if (failure != null) Log.w(TAG, "sync failed: ${Prefetch.USER_KEY}", failure)
        }
    }

    private fun render() {
        val notice = subscriptionNotice(
            user?.subscription?.endTime,
            System.currentTimeMillis(),
            TimeZone.getDefault(),
            prefs.remindDays,
        )
        view.isVisible = notice != null
        if (notice == null) return
        val days = (notice as? SubscriptionNotice.Left)?.days
        view.text = activity.getString(subscriptionNoticeText(notice), days)
    }
}
