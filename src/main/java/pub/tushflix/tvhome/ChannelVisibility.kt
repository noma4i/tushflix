package pub.tushflix.tvhome

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import androidx.tvprovider.media.tv.TvContractCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pub.tushflix.TushflixApp

/**
 * Asks the system to show the channels, spec 09 P4.4; only from a visible activity. Create it in
 * `onCreate`: it registers an activity result. 1 dialog at a time, its result continues the asking.
 */
class ChannelVisibility(private val activity: ComponentActivity, private val onChanged: () -> Unit = {}) {

    private val app = activity.application as TushflixApp
    private val state = HomeState(app)
    private var job: Job? = null
    private var waiting: HomeChannel? = null
    private var userPick: ((Boolean) -> Unit)? = null

    private val dialog = activity.registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        val channel = waiting
        waiting = null
        val done = userPick
        userPick = null
        activity.lifecycleScope.launch {
            val shown = channel != null && isShown(channel)
            onChanged()
            if (done != null) done(shown) else askOnForeground()
        }
    }

    /** The automatic asking of a foreground start. */
    fun askOnForeground() {
        if (waiting != null || job?.isActive == true) return
        job = activity.lifecycleScope.launch {
            val channels = withContext(Dispatchers.IO) {
                HomeChannels.guardProvider("channel visibility") {
                    val home = HomeChannelsSync.channels(app)
                    val ids = home.ensureChannels()
                    val shown = home.visibility()
                    ids.map { (channel, id) -> Triple(channel, id, shown[channel] == true) }
                }
            }.orEmpty()
            for ((channel, id, browsable) in channels) {
                val ask = visibilityAsk(
                    isDefault = channel == HomeChannel.NEW,
                    hasDialog = hasDialog(),
                    browsable = browsable,
                    seenVisible = state.seenVisible(channel),
                    asked = state.asked(channel),
                )
                if (ask == Ask.NONE) continue
                state.markAsked(channel)
                if (ask == Ask.DIALOG && startDialog(channel, id)) return@launch
                request(id)
            }
        }
    }

    /** OK on a hidden channel in the settings; [done] gets whether it is shown now. */
    fun ask(channel: HomeChannel, done: (Boolean) -> Unit) {
        if (waiting != null) return
        activity.lifecycleScope.launch {
            val id = withContext(Dispatchers.IO) {
                HomeChannels.guardProvider("channel request") {
                    HomeChannelsSync.channels(app).ensureChannels(listOf(channel))[channel]
                }
            }
            if (id != null && hasDialog()) {
                userPick = done
                if (startDialog(channel, id)) return@launch
                userPick = null
            }
            if (id != null) {
                request(id)
                // The system applies the request by a broadcast, after this call returns.
                delay(REQUEST_SETTLE_MS)
            }
            val shown = isShown(channel)
            onChanged()
            done(shown)
        }
    }

    private suspend fun isShown(channel: HomeChannel): Boolean = withContext(Dispatchers.IO) {
        HomeChannels.guardProvider("channel state") { HomeChannelsSync.channels(app).visibility()[channel] } == true
    }

    private fun dialogIntent() = Intent(TvContractCompat.ACTION_REQUEST_CHANNEL_BROWSABLE)

    private fun hasDialog(): Boolean = dialogIntent().resolveActivity(activity.packageManager) != null

    private fun startDialog(channel: HomeChannel, id: Long): Boolean =
        try {
            waiting = channel
            dialog.launch(dialogIntent().putExtra(TvContractCompat.EXTRA_CHANNEL_ID, id))
            true
        } catch (_: ActivityNotFoundException) {
            waiting = null
            false
        }

    private suspend fun request(id: Long) {
        HomeChannels.guardProvider("requestChannelBrowsable") { TvContractCompat.requestChannelBrowsable(activity, id) }
    }

    private companion object {
        const val REQUEST_SETTLE_MS = 1000L
    }
}
