package pub.tushflix.ui

import android.animation.ValueAnimator
import android.content.Context
import android.content.Intent
import android.util.AttributeSet
import android.view.Gravity
import android.content.res.ColorStateList
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.annotation.DimenRes
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.core.content.ContextCompat
import pub.tushflix.R
import pub.tushflix.data.RailOrderStore
import pub.tushflix.ui.components.FadeAxis
import pub.tushflix.ui.components.applyEdgeFade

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
    private val brandText = LinearLayout(context).apply {
        orientation = VERTICAL
        visibility = View.GONE
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    private var homePill: View? = null
    private var badgePill: TextView? = null
    private var badgeDot: View? = null
    private var badgeCount = 0
    private var widthAnimator: ValueAnimator? = null
    private var isExpanded = false
    private var dim: View? = null
    private var shadow: View? = null
    private val store = RailOrderStore(context)
    private var order = resolveRailOrder(store.load())
    private val itemViews = mutableMapOf<NavTarget, View>()
    private val pills = mutableMapOf<NavTarget, View>()
    private val arrows = mutableMapOf<NavTarget, View>()
    private var moving: NavTarget? = null
    private var longHandled = false
    private var suppressUp = false
    private var rebuilding = false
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
        addBrandRow()
        addScrollingItems()
    }

    /** Items sit in a scroll view so the focused item is always visible; the spacers center them when all fit. */
    private fun addScrollingItems() {
        addSpacer()
        railRows(order).forEach { row ->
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
            applyEdgeFade(FadeAxis.Vertical)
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

    /**
     * Brand row at the rail top; not focusable. The mark is centered in the collapsed width (stays put when the rail
     * widens). Name and slogan start at the collapsed width and show with the labels.
     */
    private fun addBrandRow() {
        val size = resources.getDimensionPixelSize(R.dimen.nav_rail_mark)
        val gap = resources.getDimensionPixelSize(R.dimen.nav_rail_mark_gap)
        val mark = ImageView(context).apply {
            setImageResource(R.drawable.brand_mark)
            adjustViewBounds = true
            scaleType = ImageView.ScaleType.FIT_CENTER
            isFocusable = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        val row = FrameLayout(context)
        row.addView(mark, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, size, Gravity.START).apply {
            marginStart = (collapsedWidth - size) / 2
        })
        // A fixed width: the drawables keep their size while the rail width animates and clips them.
        val textWidth = expandedWidth - collapsedWidth
        row.addView(brandText, FrameLayout.LayoutParams(textWidth, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER_VERTICAL).apply {
            marginStart = collapsedWidth
        })
        addBrandLine(R.drawable.brand_wordmark, R.dimen.nav_rail_wordmark, 0)
        addBrandLine(R.drawable.brand_tagline, R.dimen.nav_rail_tagline, resources.getDimensionPixelSize(R.dimen.nav_rail_brand_gap))
        addView(row, LayoutParams(LayoutParams.MATCH_PARENT, size).apply {
            topMargin = gap
            bottomMargin = gap
        })
    }

    private fun addBrandLine(@DrawableRes drawable: Int, @DimenRes height: Int, top: Int) {
        val line = ImageView(context).apply {
            setImageResource(drawable)
            adjustViewBounds = true
            scaleType = ImageView.ScaleType.FIT_START
            isFocusable = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        brandText.addView(line, LayoutParams(LayoutParams.WRAP_CONTENT, resources.getDimensionPixelSize(height)).apply {
            topMargin = top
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
        itemViews[target] = item
        pills[target] = pill
        if (target.section != null) {
            val marks = addMoveArrows(pill as LinearLayout)
            arrows[target] = marks
            pill.setOnKeyListener { _, keyCode, event -> onPillKey(target, keyCode, event) }
            pill.setOnFocusChangeListener { _, focused ->
                if (!focused && moving == target && !rebuilding) endMove()
            }
        }
        items.addView(item)
    }

    /** Up and down chevrons at the pill end, shown only in move mode. */
    private fun addMoveArrows(pill: LinearLayout): View {
        val size = resources.getDimensionPixelSize(R.dimen.nav_move_arrow)
        val column = LinearLayout(context).apply {
            orientation = VERTICAL
            visibility = View.GONE
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        listOf(-90f, 90f).forEach { angle ->
            column.addView(
                ImageView(context).apply {
                    setImageResource(R.drawable.ic_chevron_right)
                    imageTintList = ColorStateList.valueOf(ContextCompat.getColor(context, R.color.tushflix_background))
                    rotation = angle
                },
                LayoutParams(size, size),
            )
        }
        pill.addView(column)
        return column
    }

    /** Keys of a movable pill: long OK enters move mode; in move mode UP/DOWN move, OK/BACK end, LEFT/RIGHT do nothing. */
    private fun onPillKey(target: NavTarget, keyCode: Int, event: KeyEvent): Boolean {
        val down = event.action == KeyEvent.ACTION_DOWN
        if (moving != target) {
            if (keyCode != KeyEvent.KEYCODE_DPAD_CENTER && keyCode != KeyEvent.KEYCODE_ENTER) return false
            if (!down && suppressUp) {
                suppressUp = false
                return true
            }
            if (down) {
                if (event.repeatCount > 0 || event.isLongPress) {
                    if (!longHandled) {
                        longHandled = true
                        startMove(target)
                    }
                    return true
                }
                return false
            }
            if (longHandled) {
                longHandled = false
                return true
            }
            return false
        }
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN ->
                if (down) move(target, keyCode == KeyEvent.KEYCODE_DPAD_UP)
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER ->
                // The key still held from the long press is not an end; the next press is.
                if (!down) {
                    longHandled = false
                } else if (event.repeatCount == 0 && !longHandled) {
                    suppressUp = true
                    endMove()
                }
            KeyEvent.KEYCODE_BACK -> if (down && event.repeatCount == 0) endMove()
        }
        return true
    }

    private fun startMove(target: NavTarget) {
        moving = target
        pills[target]?.setBackgroundResource(R.drawable.nav_item_move_bg)
        arrows[target]?.visibility = View.VISIBLE
    }

    /** Leaves move mode and saves the order. */
    private fun endMove() {
        val target = moving ?: return
        moving = null
        pills[target]?.setBackgroundResource(R.drawable.nav_item_bg)
        arrows[target]?.visibility = View.GONE
        store.save(order)
    }

    /** One slot up or down: the item view moves in the list, focus stays on its pill, the rail stays expanded. */
    private fun move(target: NavTarget, up: Boolean) {
        val moved = moveInRail(order, target, up)
        if (moved == order) return
        order = moved
        val view = itemViews[target] ?: return
        val at = railRows(order).indexOf(RailRow.Entry(target)) + 1
        rebuilding = true
        items.removeView(view)
        items.addView(view, at)
        pills[target]?.requestFocus()
        rebuilding = false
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
        if (!rebuilding) setExpanded(hasFocus())
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        viewTreeObserver.addOnGlobalFocusChangeListener(focusListener)
    }

    private fun setExpanded(expanded: Boolean) {
        if (expanded == isExpanded) return
        isExpanded = expanded
        brandText.visibility = if (expanded) View.VISIBLE else View.GONE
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
