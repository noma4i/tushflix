package pub.tushflix.ui

import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pub.tushflix.R
import pub.tushflix.TushflixApp
import pub.tushflix.tvhome.ChannelVisibility
import pub.tushflix.tvhome.HomeChannel
import pub.tushflix.tvhome.HomeChannels
import pub.tushflix.tvhome.HomeChannelsSync
import pub.tushflix.ui.components.ListRow
import pub.tushflix.ui.components.ListRowModel

/** Settings section of the TV home screen (spec 09 P4.4): 1 row per channel, shown or hidden. */
internal class HomeScreenSettings(private val activity: FragmentActivity, container: ViewGroup) {

    private val rows = ListRow()
    private val visibility = ChannelVisibility(activity) { refresh() }
    private var shown = emptyMap<HomeChannel, Boolean>()
    private val views: Map<HomeChannel, View> = HomeChannel.entries.associateWith { channel ->
        rows.create(container).also { view ->
            container.addView(view)
            view.setOnClickListener { onRow(channel) }
        }
    }

    init {
        bind()
        activity.lifecycleScope.launch {
            // The user can change the channels on the home screen and come back.
            activity.repeatOnLifecycle(Lifecycle.State.RESUMED) { load() }
        }
    }

    private fun refresh() {
        activity.lifecycleScope.launch { load() }
    }

    private suspend fun load() {
        val app = activity.application as TushflixApp
        shown = withContext(Dispatchers.IO) {
            HomeChannels.guardProvider("channel state") { HomeChannelsSync.channels(app).visibility() }
        }.orEmpty()
        bind()
    }

    private fun bind() {
        views.forEach { (channel, view) ->
            val value = if (shown[channel] == true) R.string.tvhome_shown else R.string.tvhome_hidden
            rows.bind(
                view,
                ListRowModel(
                    key = channel.key,
                    title = activity.getString(channel.nameRes),
                    value = activity.getString(value),
                ),
            )
        }
    }

    private fun onRow(channel: HomeChannel) {
        if (shown[channel] == true) return
        visibility.ask(channel) { nowShown ->
            if (!nowShown) Toast.makeText(activity, R.string.tvhome_hint, Toast.LENGTH_LONG).show()
        }
    }
}
