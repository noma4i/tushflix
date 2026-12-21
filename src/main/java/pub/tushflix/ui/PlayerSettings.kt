package pub.tushflix.ui

import android.content.Context
import android.view.ViewGroup
import pub.tushflix.R
import pub.tushflix.ui.components.ListRow

/** Local player settings of this TV. */
internal class PlayerPrefs(context: Context) {

    private val prefs = context.getSharedPreferences("tushflix_player", Context.MODE_PRIVATE)

    /** W4.7.13: the next episode starts by itself; on by default. */
    var nextEpisode: Boolean
        get() = prefs.getBoolean(KEY_NEXT_EPISODE, true)
        set(value) = prefs.edit().putBoolean(KEY_NEXT_EPISODE, value).apply()

    private companion object {
        const val KEY_NEXT_EPISODE = "next_episode"
    }
}

/** Settings section of the player (spec W4.7.13): next episode on/off. */
internal class PlayerSettings(private val context: Context, container: ViewGroup) {

    private val prefs = PlayerPrefs(context)
    private val rows = ListRow()
    private val toggle = rows.create(container).also(container::addView)

    init {
        bindToggle()
        toggle.setOnClickListener {
            prefs.nextEpisode = !prefs.nextEpisode
            bindToggle()
        }
    }

    private fun bindToggle() {
        rows.bind(toggle, toggleModel(0, context.getString(R.string.settings_next_episode), prefs.nextEpisode))
    }
}
