package pub.tushflix.ui

import android.os.Bundle
import android.util.Log
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.core.view.doOnPreDraw
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import coil.load
import coil.request.Disposable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import pub.tushflix.R
import pub.tushflix.TushflixApp
import pub.tushflix.model.Item
import pub.tushflix.tvhome.ChannelVisibility
import pub.tushflix.ui.components.FocusDelay
import pub.tushflix.ui.components.ImageSizes

/**
 * Main screen host (singleTask): hero block, backdrop, rows fragment and nav rail.
 * Focus handoff: DPAD_LEFT on the first card enters the rail at Home,
 * DPAD_RIGHT in the rail returns to the last focused card.
 */
class RootActivity : TushflixActivity() {

    private lateinit var backdrop: ImageView
    private lateinit var heroBlock: View
    private lateinit var heroTitle: TextView
    private lateinit var heroOriginal: TextView
    private lateinit var heroMeta: TextView
    private lateinit var heroPlot: TextView
    private lateinit var rail: NavRail
    private lateinit var remoteOverlay: RemoteOverlay
    private lateinit var updateWindow: UpdateWindow
    private lateinit var subscriptionLine: SubscriptionLine

    private lateinit var channelVisibility: ChannelVisibility

    private var heroRequest: Disposable? = null
    private var shownItemId: Int? = null
    private var badgeJob: Job? = null
    private val heroDelay by lazy {
        FocusDelay<Item>(lifecycleScope, HERO_DEBOUNCE_MS, ::cancelHeroRequest, ::showHero)
    }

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
        subscriptionLine = SubscriptionLine(this, findViewById(R.id.subscription_line))
        remoteOverlay = RemoteOverlay(this, rail)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                (application as TushflixApp).hiddenContent.shown.collect { rail.setHidden(hiddenRailTargets(it)) }
            }
        }
        // The rail is last: the window asks it whether it had the focus.
        updateWindow = UpdateWindow(this, remoteOverlay.isOpen, listOf<ViewGroup>(findViewById(R.id.rows_container), rail)) { railHadFocus ->
            if (railHadFocus) rail.focusHome() else rowsFragment()?.restoreFocus()
        }
        // U1: once per start of Home, after its own start work; a play link asks for no check.
        if (savedInstanceState == null && intent.getBooleanExtra(EXTRA_CHECK_UPDATE, true)) {
            (application as TushflixApp).updates.onHomeStart()
        }
        channelVisibility = ChannelVisibility(this)
        if (savedInstanceState == null) {
            supportFragmentManager.beginTransaction()
                .replace(R.id.rows_container, HomeRowsFragment())
                .commit()
        }
    }

    override fun onStart() {
        super.onStart()
        channelVisibility.askOnForeground()
    }

    override fun onResume() {
        super.onResume()
        rail.settle()
        subscriptionLine.onShow()
        refreshWatchingBadge()
        (application as TushflixApp).updates.onReturn()
    }

    /** Sums the `new` counters of the subscribed serials into the rail badge; a failed request keeps the last value. */
    private fun refreshWatchingBadge() {
        badgeJob?.cancel()
        badgeJob = lifecycleScope.launch {
            try {
                val items = (application as TushflixApp).apiClient.catalog.getWatching("serials", 1).items.orEmpty()
                rail.setWatchingBadge(newEpisodesTotal(items))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "watching badge refresh failed", e)
            }
        }
    }

    /** Selection changed: load the hero of [item] after the focus rests on it for 500 ms. */
    fun onCardSelected(item: Item) = heroDelay.focus(item)

    /** Stops a hero image request still running for the old focus so the next focus starts clean. */
    private fun cancelHeroRequest() {
        val request = heroRequest ?: return
        if (!request.isDisposed) {
            request.dispose()
            shownItemId = null
        }
        heroRequest = null
    }

    private fun showHero(item: Item) {
        if (item.id == shownItemId) return
        shownItemId = item.id
        val url = ImageSizes.backdrop(item.posters)
        if (url == null) {
            heroRequest?.dispose()
            heroRequest = null
            backdrop.animate().cancel()
            backdrop.animate().alpha(0f).setDuration(BACKDROP_CLEAR_MS).withEndAction {
                backdrop.setImageDrawable(null)
                backdrop.alpha = 1f
            }.start()
        } else {
            backdrop.animate().cancel()
            backdrop.alpha = 1f
            heroRequest = backdrop.load(url) {
                placeholder(backdrop.drawable)
                crossfade(BACKDROP_FADE_MS)
                size(ImageSizes.backdropSize(this@RootActivity))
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
            heroBlock.doOnPreDraw { fitHeroPlot() }
            heroBlock.animate().alpha(1f).setDuration(TEXT_FADE_MS).start()
        }.start()
    }

    /** The plot takes the whole lines left under the title block; the title line count is known after layout. */
    private fun fitHeroPlot() {
        val density = resources.displayMetrics.density
        val lines = HomeLayout.heroPlotLines(
            heroHeightDp = (resources.getDimension(R.dimen.hero_height) / density).toInt(),
            heroTopDp = (resources.getDimension(R.dimen.hero_top) / density).toInt(),
            titleLines = heroTitle.lineCount.coerceAtLeast(1),
            hasOriginal = heroOriginal.isVisible,
            hasMeta = heroMeta.isVisible,
        )
        if (lines > 0) heroPlot.maxLines = lines
        heroPlot.isVisible = lines > 0
    }

    private fun rowsFragment(): HomeRowsFragment? =
        supportFragmentManager.findFragmentById(R.id.rows_container) as? HomeRowsFragment

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && event.keyCode in DPAD_KEYS) userMoved = true
        // First: the remote overlay keeps every key, search included, away from Home.
        if (remoteOverlay.handleKey(event)) return true
        if (updateWindow.handleKey(event)) return true
        if (handleSearchKey(event)) return true
        if (event.action == KeyEvent.ACTION_DOWN) {
            val rows = rowsFragment()
            if (homeKeyStays(event.keyCode, rows?.isOnFirstRow() == true, rows?.isOnLastRow() == true)) return true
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

    internal companion object {
        /** Intent extra of the launcher: false = the app was opened to play, no update check. */
        const val EXTRA_CHECK_UPDATE = "check_update"
        const val TAG = "TushflixRoot"
        const val HERO_DEBOUNCE_MS = 500L
        const val BACKDROP_FADE_MS = 300
        const val BACKDROP_CLEAR_MS = 200L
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
