package pub.tushflix.ui

import android.animation.ValueAnimator
import android.content.Context
import android.content.Intent
import android.util.AttributeSet
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.core.content.ContextCompat
import pub.tushflix.R

/** Rail blocks that carry a header (shown only in the expanded rail). */
enum class NavSection(@StringRes val header: Int) {
    LIBRARY(R.string.nav_section_library),
    MORE(R.string.nav_section_more),
}

/**
 * Rail items; [activity] null = the current screen (Home). A target with a [source] opens the
 * catalog grid with that query. Enum order = screen order inside a [section].
 */
enum class NavTarget(
    @DrawableRes val icon: Int,
    @StringRes val label: Int,
    val activity: Class<*>?,
    val section: NavSection? = null,
    val source: CatalogSource? = null,
) {
    SEARCH(R.drawable.ic_nav_search, R.string.search_title, SearchActivity::class.java),
    HOME(R.drawable.ic_nav_home, R.string.nav_home, null),
    NEWEST(R.drawable.ic_nav_new, R.string.nav_new, CatalogActivity::class.java, NavSection.LIBRARY, NEWEST_TABS.first().second),
    MOVIES(R.drawable.ic_nav_movies, R.string.nav_movies, CatalogActivity::class.java, NavSection.LIBRARY, CatalogSource(type = "movie")),
    SERIALS(R.drawable.ic_nav_tv, R.string.nav_serials, CatalogActivity::class.java, NavSection.LIBRARY, CatalogSource(type = "serial")),
    ANIME(R.drawable.ic_nav_anime, R.string.nav_anime, CatalogActivity::class.java, NavSection.LIBRARY, CatalogSource(type = "", genre = "25")),
    CONCERTS(R.drawable.ic_nav_concerts, R.string.nav_concerts, CatalogActivity::class.java, NavSection.LIBRARY, CatalogSource(type = "concert")),
    DOCUMOVIES(R.drawable.ic_nav_docmovies, R.string.nav_documovies, CatalogActivity::class.java, NavSection.LIBRARY, CatalogSource(type = "documovie")),
    DOCUSERIALS(R.drawable.ic_nav_docserials, R.string.nav_docuserials, CatalogActivity::class.java, NavSection.LIBRARY, CatalogSource(type = "docuserial")),
    TVSHOWS(R.drawable.ic_nav_tvshow, R.string.nav_tvshows, CatalogActivity::class.java, NavSection.LIBRARY, CatalogSource(type = "tvshow")),
    SPORT(R.drawable.ic_nav_sport, R.string.nav_sport, TVActivity::class.java, NavSection.LIBRARY),
    WATCHING(R.drawable.ic_nav_watching, R.string.nav_watching, ISeeActivity::class.java, NavSection.MORE),
    BOOKMARKS(R.drawable.ic_nav_bookmarks, R.string.bookmarks_title, BookmarksActivity::class.java, NavSection.MORE),
    HISTORY(R.drawable.ic_nav_history, R.string.history_title, HistoryActivity::class.java, NavSection.MORE),
    NEW_EPISODES(R.drawable.ic_nav_episodes, R.string.nav_new_episodes, CatalogActivity::class.java, NavSection.MORE, NEW_EPISODE_TABS.first().second),
    COLLECTIONS(R.drawable.ic_nav_collections, R.string.collections_title, CollectionsActivity::class.java, NavSection.MORE),
    FILTER(R.drawable.ic_nav_filter, R.string.filter_title, FilterActivity::class.java),
    SETTINGS(R.drawable.ic_nav_settings, R.string.settings_title, SettingsActivity::class.java),
}

/**
 * Left navigation rail. Collapsed: icons only. Any item focused: the rail widens
 * over the content (200 ms) and shows labels. The layout sets the collapsed width.
 */
class NavRail @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : LinearLayout(context, attrs) {

    private val collapsedWidth = resources.getDimensionPixelSize(R.dimen.nav_rail_collapsed)
    private val expandedWidth = resources.getDimensionPixelSize(R.dimen.nav_rail_expanded)
    private val labels = mutableListOf<TextView>()
    private val headers = mutableListOf<TextView>()
    private val items = LinearLayout(context).apply { orientation = VERTICAL }
    private var homePill: View? = null
    private var badgePill: TextView? = null
    private var badgeDot: View? = null
    private var badgeCount = 0
    private var widthAnimator: ValueAnimator? = null
    private var isExpanded = false
    private var dim: View? = null
    private var shadow: View? = null
    private val collapsedColor = ContextCompat.getColor(context, R.color.tushflix_nav_bg)
    private val expandedColor = ContextCompat.getColor(context, R.color.tushflix_background)

    /** Overlay views from the root layout: [dim] fades over the content, [shadow] sits on the rail right edge. */
    fun bindOverlay(dim: View, shadow: View) {
        this.dim = dim
        this.shadow = shadow
    }

    init {
        orientation = VERTICAL
        setBackgroundColor(ContextCompat.getColor(context, R.color.tushflix_nav_bg))
        clipChildren = true
        addBrandMark()
        addScrollingItems()
    }

    /** Items sit in a scroll view so the focused item is always visible; the spacers center them when all fit. */
    private fun addScrollingItems() {
        addSpacer()
        railRows().forEach { row ->
            when (row) {
                is RailRow.Header -> addHeader(row.label)
                is RailRow.Entry -> addItem(row.target)
            }
        }
        addSpacer()
        val scroll = ScrollView(context).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            overScrollMode = OVER_SCROLL_NEVER
            isFocusable = false
            clipChildren = true
        }
        scroll.addView(items, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        addView(scroll, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
    }

    /** Section header: only in the expanded rail, never focusable. */
    private fun addHeader(@StringRes text: Int) {
        val header = LayoutInflater.from(context).inflate(R.layout.nav_header, items, false) as TextView
        header.setText(text)
        header.visibility = View.GONE
        headers += header
        items.addView(header)
    }

    /** Brand mark at the rail top, centered in the collapsed width (stays put when the rail widens); not focusable. */
    private fun addBrandMark() {
        val size = resources.getDimensionPixelSize(R.dimen.nav_rail_mark)
        val gap = resources.getDimensionPixelSize(R.dimen.nav_rail_mark_gap)
        val mark = ImageView(context).apply {
            setImageResource(R.drawable.brand_mark)
            adjustViewBounds = true
            scaleType = ImageView.ScaleType.FIT_CENTER
            isFocusable = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        addView(mark, LayoutParams(LayoutParams.WRAP_CONTENT, size).apply {
            gravity = Gravity.START
            marginStart = (collapsedWidth - size) / 2
            topMargin = gap
            bottomMargin = gap
        })
    }

    /** Equal-weight spacers keep the items block vertically centered below the mark. */
    private fun addSpacer() {
        items.addView(View(context), LayoutParams(0, 0, 1f))
    }

    private fun addItem(target: NavTarget) {
        val item = LayoutInflater.from(context).inflate(R.layout.nav_item, items, false)
        val pill = item.findViewById<View>(R.id.nav_pill)
        val label = item.findViewById<TextView>(R.id.nav_label)
        item.findViewById<ImageView>(R.id.nav_icon).setImageResource(target.icon)
        label.setText(target.label)
        labels += label
        if (target == NavTarget.HOME) {
            homePill = pill
            item.findViewById<View>(R.id.nav_marker).visibility = View.VISIBLE
        }
        if (target == NavTarget.WATCHING) {
            badgePill = item.findViewById(R.id.nav_badge)
            badgeDot = item.findViewById(R.id.nav_dot)
        }
        pill.setOnClickListener {
            val activity = target.activity ?: return@setOnClickListener
            val source = target.source
            val intent = if (source == null) {
                Intent(context, activity)
            } else {
                val tabSet = when (target) {
                    NavTarget.NEWEST -> CatalogActivity.TAB_SET_NEWEST
                    NavTarget.NEW_EPISODES -> CatalogActivity.TAB_SET_NEW_EPISODES
                    else -> null
                }
                CatalogActivity.intent(context, context.getString(target.label), source, tabSet)
            }
            context.startActivity(intent)
        }
        items.addView(item)
    }

    /** Sets the "new episodes" sum of the watching item; 0 hides the badge. */
    fun setWatchingBadge(count: Int) {
        badgeCount = count
        applyBadge()
    }

    private fun applyBadge() {
        val state = badgeState(badgeCount, isExpanded)
        badgePill?.apply {
            text = state.text
            visibility = if (state.pillVisible) View.VISIBLE else View.GONE
        }
        badgeDot?.visibility = if (state.dotVisible) View.VISIBLE else View.INVISIBLE
    }

    /** Moves focus to the Home item; returns false when the rail cannot take focus. */
    fun focusHome(): Boolean = homePill?.requestFocus() ?: false

    /** Fires on every focus move in the window, including moves out of the rail that the ViewGroup child-focus callbacks miss. */
    private val focusListener = ViewTreeObserver.OnGlobalFocusChangeListener { _, _ ->
        setExpanded(hasFocus())
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        viewTreeObserver.addOnGlobalFocusChangeListener(focusListener)
    }

    private fun setExpanded(expanded: Boolean) {
        if (expanded == isExpanded) return
        isExpanded = expanded
        labels.forEach { it.visibility = if (expanded) View.VISIBLE else View.GONE }
        headers.forEach { it.visibility = if (expanded) View.VISIBLE else View.GONE }
        applyBadge()
        setBackgroundColor(if (expanded) expandedColor else collapsedColor)
        fadeDim(expanded)
        shadow?.visibility = if (expanded) View.VISIBLE else View.GONE
        val params = layoutParams ?: return
        val target = if (expanded) expandedWidth else collapsedWidth
        widthAnimator?.cancel()
        widthAnimator = ValueAnimator.ofInt(params.width, target).apply {
            duration = WIDTH_MS
            addUpdateListener {
                params.width = it.animatedValue as Int
                layoutParams = params
                shadow?.translationX = params.width.toFloat()
            }
            start()
        }
    }

    /** Dim view over the content: 200 ms fade, hidden once the fade-out ends. */
    private fun fadeDim(show: Boolean) {
        val view = dim ?: return
        view.animate().cancel()
        if (show) view.visibility = View.VISIBLE
        view.animate().alpha(if (show) 1f else 0f).setDuration(WIDTH_MS)
            .withEndAction { if (!isExpanded) view.visibility = View.GONE }
            .start()
    }

    override fun onDetachedFromWindow() {
        viewTreeObserver.removeOnGlobalFocusChangeListener(focusListener)
        widthAnimator?.cancel()
        super.onDetachedFromWindow()
    }

    private companion object {
        const val WIDTH_MS = 200L
    }
}
