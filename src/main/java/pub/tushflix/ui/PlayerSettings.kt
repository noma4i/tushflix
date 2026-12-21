package pub.tushflix.ui

import android.content.Context
import android.view.ViewGroup
import pub.tushflix.R
import pub.tushflix.ui.components.ChoiceDialog
import pub.tushflix.ui.components.ListRow

/** Seek steps of the arrows and of the on-screen buttons (W4.7.11). */
internal val SEEK_STEP_SECONDS = listOf(5, 10, 15, 30)
internal const val SEEK_STEP_DEFAULT_SECONDS = 10

/** Local player settings of this TV. */
internal class PlayerPrefs(context: Context) {

    private val prefs = context.getSharedPreferences("tushflix_player", Context.MODE_PRIVATE)

    /** W4.7.13: the next episode starts by itself; on by default. */
    var nextEpisode: Boolean
        get() = prefs.getBoolean(KEY_NEXT_EPISODE, true)
        set(value) = prefs.edit().putBoolean(KEY_NEXT_EPISODE, value).apply()

    var seekStepSeconds: Int
        get() = prefs.getInt(KEY_SEEK_STEP, SEEK_STEP_DEFAULT_SECONDS)
        set(value) = prefs.edit().putInt(KEY_SEEK_STEP, value).apply()

    val seekStepMs: Long
        get() = seekStepSeconds * 1000L

    private companion object {
        const val KEY_NEXT_EPISODE = "next_episode"
        const val KEY_SEEK_STEP = "seek_step_seconds"
    }
}

/** Settings section of the player: next episode on/off (W4.7.13), seek step (W4.7.11). */
internal class PlayerSettings(private val context: Context, container: ViewGroup) {

    private val prefs = PlayerPrefs(context)
    private val rows = ListRow()
    private val toggle = rows.create(container).also(container::addView)

    private val step = rows.create(container).also(container::addView)

    init {
        bindToggle()
        toggle.setOnClickListener {
            prefs.nextEpisode = !prefs.nextEpisode
            bindToggle()
        }
        bindStep()
        step.setOnClickListener { pickStep() }
    }

    private fun bindToggle() {
        rows.bind(toggle, toggleModel(0, context.getString(R.string.settings_next_episode), prefs.nextEpisode))
    }

    private fun stepLabel(seconds: Int) = context.getString(R.string.settings_seek_step_seconds, seconds)

    private fun bindStep() {
        rows.bind(step, listModel(1, context.getString(R.string.settings_seek_step), stepLabel(prefs.seekStepSeconds)))
    }

    private fun pickStep() {
        val title = context.getString(R.string.settings_seek_step)
        val checked = SEEK_STEP_SECONDS.indexOf(prefs.seekStepSeconds)
        ChoiceDialog.single(context, title, SEEK_STEP_SECONDS.map(::stepLabel), checked) { which ->
            prefs.seekStepSeconds = SEEK_STEP_SECONDS[which]
            bindStep()
        }
    }
}
