package pub.tushflix.ui

import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import coil.load
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import pub.tushflix.R
import pub.tushflix.model.Item

/**
 * Main screen host (singleTask): hero block, backdrop, rows fragment and nav rail.
 * Focus handoff: DPAD_LEFT on the first card enters the rail at Home,
 * DPAD_RIGHT in the rail returns to the last focused card.
 */
class RootActivity : FragmentActivity() {

    private lateinit var backdrop: ImageView
    private lateinit var heroBlock: View
    private lateinit var heroTitle: TextView
    private lateinit var heroOriginal: TextView
    private lateinit var heroMeta: TextView
    private lateinit var heroPlot: TextView
    private lateinit var rail: NavRail

    private var heroJob: Job? = null
    private var shownItemId: Int? = null

    /** True after the first D-pad key press on this screen; rows stop moving the selection then. */
    var userMoved = false
        private set

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_root)
        backdrop = findViewById(R.id.hero_backdrop)
        heroBlock = findViewById(R.id.hero_block)
        heroTitle = findViewById(R.id.hero_title)
        heroOriginal = findViewById(R.id.hero_original)
        heroMeta = findViewById(R.id.hero_meta)
        heroPlot = findViewById(R.id.hero_plot)
        rail = findViewById(R.id.nav_rail)
        rail.bindOverlay(findViewById(R.id.nav_dim), findViewById(R.id.nav_shadow))
        if (savedInstanceState == null) {
            supportFragmentManager.beginTransaction()
                .replace(R.id.rows_container, HomeRowsFragment())
                .commit()
        }
    }

    /** Selection changed: show [item] in the hero 250 ms after the last change. */
    fun onCardSelected(item: Item) {
        heroJob?.cancel()
        heroJob = lifecycleScope.launch {
            delay(HERO_DEBOUNCE_MS)
            showHero(item)
        }
    }

    private fun showHero(item: Item) {
        if (item.id == shownItemId) return
        shownItemId = item.id
        val url = item.posters?.wide?.takeIf { it.isNotBlank() }
            ?: item.posters?.big.orEmpty()
        if (url.isBlank()) {
            backdrop.setImageDrawable(null)
        } else {
            backdrop.load(url) {
                crossfade(BACKDROP_FADE_MS)
                size(1920, 1080)
            }
        }
        heroBlock.animate().alpha(0f).setDuration(TEXT_FADE_MS).withEndAction {
            val (local, original) = splitTitle(item.title)
            heroTitle.text = local
            heroOriginal.text = original.orEmpty()
            heroOriginal.isVisible = original != null
            heroMeta.text = heroMetaLine(item)
            heroMeta.isVisible = heroMeta.text.isNotEmpty()
            heroPlot.text = item.plot?.trim().orEmpty()
            heroBlock.animate().alpha(1f).setDuration(TEXT_FADE_MS).start()
        }.start()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (handleSearchKey(event)) return true
        if (event.action == KeyEvent.ACTION_DOWN) {
            if (event.keyCode in DPAD_KEYS) userMoved = true
            val rows = supportFragmentManager.findFragmentById(R.id.rows_container) as? HomeRowsFragment
            when (event.keyCode) {
                KeyEvent.KEYCODE_DPAD_LEFT ->
                    if (rows?.isOnFirstCard() == true && rail.focusHome()) return true
                KeyEvent.KEYCODE_DPAD_RIGHT ->
                    if (rail.hasFocus() && rows != null) {
                        rows.restoreFocus()
                        return true
                    }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private companion object {
        const val HERO_DEBOUNCE_MS = 250L
        const val BACKDROP_FADE_MS = 300
        const val TEXT_FADE_MS = 150L
        val DPAD_KEYS = setOf(
            KeyEvent.KEYCODE_DPAD_UP,
            KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_DPAD_CENTER
        )
    }
}
