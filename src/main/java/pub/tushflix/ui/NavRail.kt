package pub.tushflix.ui

import android.animation.ArgbEvaluator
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
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.core.content.ContextCompat
import androidx.core.view.doOnPreDraw
import pub.tushflix.R
import pub.tushflix.data.ANIME_GENRE_ID
import pub.tushflix.data.RailOrderStore
import pub.tushflix.ui.components.FADE_MS
import pub.tushflix.ui.components.FadeAxis
import pub.tushflix.ui.components.applyEdgeFade
import kotlin.math.roundToInt

/** Rail blocks that carry a header (shown only in the expanded rail). */
enum class NavSection(@StringRes val header: Int) {
    LIBRARY(R.string.nav_section_library),
    MORE(R.string.nav_section_more),
}

/**
 * Rail items; [activity] null = handled on Home itself. A target with a [source] opens the
 * catalog grid with that query. Enum order = screen order inside a [section].
 */
enum class NavTarget(
    @DrawableRes val icon: Int,
    @StringRes val label: Int,
    val activity: Class<*>?,
    val section: NavSection? = null,
    val source: CatalogSource? = null,
) {
    /** The large QR of the phone remote; in the rail only while the remote is on. */
    REMOTE(R.drawable.ic_nav_qr, R.string.remote_title, null),
    SEARCH(R.drawable.ic_nav_search,R.string.search_title, SearchActivity::class.java),
    HOME(R.drawable.ic_nav_home, R.string.nav_home, null),
    HISTORY(R.drawable.ic_nav_history, R.string.history_title, HistoryActivity::class.java),
    NEWEST(R.drawable.ic_nav_new, R.string.nav_new, CatalogActivity::class.java, NavSection.LIBRARY, NEWEST_TABS.first().second),
    MOVIES(R.drawable.ic_nav_movies, R.string.nav_movies, CatalogActivity::class.java, NavSection.LIBRARY, CatalogSource(type = "movie")),
    SERIALS(R.drawable.ic_nav_tv, R.string.nav_serials, CatalogActivity::class.java, NavSection.LIBRARY, CatalogSource(type = "serial")),
    ANIME(R.drawable.ic_nav_anime, R.string.nav_anime, CatalogActivity::class.java, NavSection.LIBRARY, CatalogSource(type = "", genre = ANIME_GENRE_ID.toString())),
    CONCERTS(R.drawable.ic_nav_concerts, R.string.nav_concerts, CatalogActivity::class.java, NavSection.LIBRARY, CatalogSource(type = "concert")),
    DOCUMOVIES(R.drawable.ic_nav_docmovies, R.string.nav_documovies, CatalogActivity::class.java, NavSection.LIBRARY, CatalogSource(type = "documovie")),
    DOCUSERIALS(R.drawable.ic_nav_docserials, R.string.nav_docuserials, CatalogActivity::class.java, NavSection.LIBRARY, CatalogSource(type = "docuserial")),
    TVSHOWS(R.drawable.ic_nav_tvshow, R.string.nav_tvshows, CatalogActivity::class.java, NavSection.LIBRARY, CatalogSource(type = "tvshow")),
    SPORT(R.drawable.ic_nav_sport, R.string.nav_sport, TVActivity::class.java, NavSection.LIBRARY),
    WATCHING(R.drawable.ic_nav_watching, R.string.nav_watching, ISeeActivity::class.java, NavSection.MORE),
    BOOKMARKS(R.drawable.ic_nav_bookmarks, R.string.bookmarks_title, BookmarksActivity::class.java, NavSection.MORE),
    NEW_EPISODES(R.drawable.ic_nav_episodes, R.string.nav_new_episodes, CatalogActivity::class.java, NavSection.MORE, NEW_EPISODE_TABS.first().second),
    COLLECTIONS(R.drawable.ic_nav_collections, R.string.collections_title, CollectionsActivity::class.java, NavSection.MORE),
    FILTER(R.drawable.ic_nav_filter, R.string.filter_title, FilterActivity::class.java),
    SETTINGS(R.drawable.ic_nav_settings, R.string.settings_title, SettingsActivity::class.java),
}

/**
 * Left navigation rail. Collapsed: icons only. Any item focused: the rail widens
 * over the content and reveals the labels. The layout sets the collapsed width.
 * One progress value drives the whole change (spec 07 W7.3); the content keeps its
 * expanded width, so the rail bounds only clip it.
 */
class NavRail @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : LinearLayout(context, attrs) {

    private val collapsedWidth = resources.getDimensionPixelSize(R.dimen.nav_rail_collapsed)
    private val expandedWidth = resources.getDimensionPixelSize(R.dimen.nav_rail_expanded)
    private val labels = mutableListOf<TextView>()
    private val headers = mutableListOf<TextView>()
    private lateinit var headerSize: HeaderSize
    private lateinit var scroll: ScrollView
    private var anchor: View? = null
    private val items = LinearLayout(context).apply { orientation = VERTICAL }
    private val brandName = ImageView(context).apply {
        setImageResource(R.drawable.brand_wordmark)
        scaleType = ImageView.ScaleType.FIT_START
        visibility = View.GONE
        isFocusable = false
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    private var homePill: View? = null
    private var badgePill: TextView? = null
    private var badgeDot: View? = null
    private var badgeCount = 0
    private var railAnimator: ValueAnimator? = null
    private var badgeAnimator: ValueAnimator? = null
    private var badgePresence = 0f
    private var progress = 0f
    private var isExpanded = false
    private var dim: View? = null
    private var shadow: View? = null
    private val store = RailOrderStore(context)
    private var order = resolveRailOrder(store.load())
    private val itemViews = mutableMapOf<NavTarget, View>()
    private val pills = mutableMapOf<NavTarget, View>()
    private val arrows = mutableMapOf<NavTarget, View>()
    private var moving: NavTarget? = null
    private var remoteShown = false

    /** The targets a switch of the hidden content takes out of the rail; [order] keeps their places. */
    private var hidden = emptySet<NavTarget>()

    /** OK on the phone remote item. */
    var onRemote: () -> Unit = {}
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
        applyProgress(0f)
    }

    /** Items sit in a scroll view so the focused item is always visible; the spacers center them when all fit. */
    private fun addScrollingItems() {
        addSpacer()
        // Built once and kept aside: setRemote and setHidden put items in and take them out.
        createItem(NavTarget.REMOTE)
        railRows(order).forEach { row ->
            when (row) {
                is RailRow.Header -> addHeader(row.label)
                is RailRow.Entry -> items.addView(createItem(row.target))
            }
        }
        addSpacer()
        scroll = ScrollView(context).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            overScrollMode = OVER_SCROLL_NEVER
            isFocusable = false
            clipChildren = true
            applyEdgeFade(FadeAxis.Vertical)
        }
        scroll.addView(items, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        addView(scroll, LayoutParams(expandedWidth, 0, 1f))
    }

    /** Section header: only in the expanded rail, never focusable. */
    private fun addHeader(@StringRes text: Int) {
        val header = LayoutInflater.from(context).inflate(R.layout.nav_header, items, false) as TextView
        header.setText(text)
        val margins = header.layoutParams as MarginLayoutParams
        header.measure(
            MeasureSpec.makeMeasureSpec(margins.width, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
        )
        headerSize = HeaderSize(header.measuredHeight, margins.topMargin, margins.bottomMargin)
        headers += header
        items.addView(header)
    }

    /**
     * Brand row at the rail top; not focusable. The mark is centered in the collapsed width (stays put when the rail
     * widens). The name starts at the collapsed width and shows with the labels.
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
            // The icons stand on the middle of the collapsed rail.
            marginStart = railMarkStart(collapsedWidth / 2f, size.toFloat()).roundToInt()
        })
        // Fixed widths: the name and the row keep their size while the rail width animates and clips them.
        val nameHeight = resources.getDimensionPixelSize(R.dimen.nav_rail_wordmark)
        row.addView(brandName, FrameLayout.LayoutParams(expandedWidth - collapsedWidth, nameHeight, Gravity.CENTER_VERTICAL).apply {
            marginStart = collapsedWidth
        })
        addView(row, LayoutParams(expandedWidth, size).apply {
            topMargin = gap
            bottomMargin = gap
        })
    }

    /** Equal-weight spacers keep the items block vertically centered below the mark. */
    private fun addSpacer() {
        items.addView(View(context), LayoutParams(0, 0, 1f))
    }

    private fun createItem(target: NavTarget): View {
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
            if (target == NavTarget.REMOTE) onRemote()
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
            val marks = addMoveArrows(item.findViewById(R.id.nav_content))
            arrows[target] = marks
            pill.setOnKeyListener { _, keyCode, event -> onPillKey(target, keyCode, event) }
            pill.setOnFocusChangeListener { _, focused ->
                if (!focused && moving == target && !rebuilding) endMove()
            }
        }
        return item
    }

    /**
     * The phone remote item: at the rail top while the remote is on, with the accent dot while a phone is
     * connected. The focused item keeps its focus and its place on screen.
     */
    fun setRemote(shown: Boolean, connected: Boolean) {
        val item = itemViews[NavTarget.REMOTE] ?: return
        item.findViewById<View>(R.id.nav_dot).visibility = if (connected) View.VISIBLE else View.INVISIBLE
        if (shown == remoteShown) return
        remoteShown = shown
        if (!shown && item.hasFocus()) focusHome()
        if (anchor === item) anchor = null
        keepAnchorInPlace()
        if (shown) {
            val at = railRows(order, remote = true).indexOf(RailRow.Entry(NavTarget.REMOTE)) + 1
            items.addView(item, at)
        } else {
            items.removeView(item)
        }
    }

    /**
     * Takes the [next] targets out of the rail and puts the others back in their places. Only these
     * views change; the focused item keeps its focus, a focused item that leaves gives it to Home.
     */
    fun setHidden(next: Set<NavTarget>) {
        if (next == hidden) return
        val leaving = (next - hidden).mapNotNull { itemViews[it] }
        val returning = hidden - next
        if (moving in next) endMove()
        if (leaving.any { it.hasFocus() }) focusHome()
        if (anchor in leaving) anchor = null
        keepAnchorInPlace()
        leaving.forEach(items::removeView)
        hidden = next
        railRows(order, remoteShown, hidden).forEachIndexed { index, row ->
            // 1 = the top spacer.
            if (row is RailRow.Entry && row.target in returning) items.addView(itemViews.getValue(row.target), index + 1)
        }
    }

    /** Moves focus to the phone remote item; false when it is not in the rail. */
    fun focusRemote(): Boolean = remoteShown && pills[NavTarget.REMOTE]?.requestFocus() == true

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
        val moved = moveInRail(order, target, up, hidden)
        if (moved == order) return
        order = moved
        val view = itemViews[target] ?: return
        val at = railRows(order, remoteShown, hidden).indexOf(RailRow.Entry(target)) + 1
        rebuilding = true
        items.removeView(view)
        items.addView(view, at)
        pills[target]?.requestFocus()
        rebuilding = false
    }

    /** Sets the "new episodes" sum of the watching item; 0 hides the badge. The badge fades in and out. */
    fun setWatchingBadge(count: Int) {
        // A fading out badge keeps its last number.
        if (count > 0) badgePill?.text = count.toString()
        if ((count > 0) == (badgeCount > 0)) {
            badgeCount = count
            return
        }
        badgeCount = count
        badgeAnimator?.cancel()
        badgeAnimator = ValueAnimator.ofFloat(badgePresence, if (count > 0) 1f else 0f).apply {
            duration = FADE_MS
            addUpdateListener {
                badgePresence = it.animatedValue as Float
                applyBadge()
            }
            start()
        }
    }

    /** The pill keeps its place while the rail is collapsed, so the label never changes its width on the way. */
    private fun applyBadge() {
        val shown = badgePresence > 0f
        val alphas = badgeAlphas(badgePresence, progress)
        badgePill?.apply {
            alpha = alphas.pill
            visibility = when {
                !shown -> View.GONE
                alphas.pill > 0f -> View.VISIBLE
                else -> View.INVISIBLE
            }
        }
        badgeDot?.apply {
            alpha = alphas.dot
            visibility = if (alphas.dot > 0f) View.VISIBLE else View.INVISIBLE
        }
    }

    /** Moves focus to the Home item; returns false when the rail cannot take focus. */
    fun focusHome(): Boolean = homePill?.requestFocus() ?: false

    /** Fires on every focus move in the window, including moves out of the rail that the ViewGroup child-focus callbacks miss. */
    private val focusListener = ViewTreeObserver.OnGlobalFocusChangeListener { _, _ ->
        if (rebuilding) return@OnGlobalFocusChangeListener
        itemViews.values.firstOrNull { it.hasFocus() }?.let { anchor = it }
        setExpanded(hasFocus())
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        viewTreeObserver.addOnGlobalFocusChangeListener(focusListener)
    }

    /** Screen return: a rail state that still matches the focus is shown at once, without a replay. */
    fun settle() {
        if (hasFocus() != isExpanded) return
        railAnimator?.cancel()
        applyProgress(if (isExpanded) 1f else 0f)
    }

    private fun setExpanded(expanded: Boolean) {
        if (expanded == isExpanded) return
        isExpanded = expanded
        val move = railMove(progress, expanded)
        railAnimator?.cancel()
        railAnimator = ValueAnimator.ofFloat(move.from, move.to).apply {
            duration = move.durationMs
            interpolator = DecelerateInterpolator()
            addUpdateListener { applyProgress(it.animatedValue as Float) }
            start()
        }
    }

    /** Draws the rail, its dim and its shadow at one [value] of 0 (collapsed) .. 1 (expanded). */
    private fun applyProgress(value: Float) {
        progress = value
        val frame = railFrame(value, collapsedWidth, expandedWidth, headerSize)
        val alpha = frame.alpha
        val shown = alpha > 0f
        keepAnchorInPlace()
        headers.forEach { header ->
            header.alpha = alpha
            header.visibility = if (shown) View.VISIBLE else View.GONE
            val params = header.layoutParams as MarginLayoutParams
            params.height = frame.header.height
            params.topMargin = frame.header.top
            params.bottomMargin = frame.header.bottom
            header.layoutParams = params
        }
        (labels + brandName).forEach {
            it.alpha = alpha
            it.visibility = if (shown) View.VISIBLE else View.INVISIBLE
        }
        applyBadge()
        setBackgroundColor(ArgbEvaluator().evaluate(alpha, collapsedColor, expandedColor) as Int)
        dim?.let {
            it.alpha = alpha
            it.visibility = if (shown) View.VISIBLE else View.GONE
        }
        shadow?.let {
            it.alpha = alpha
            it.visibility = if (shown) View.VISIBLE else View.GONE
            it.translationX = frame.width.toFloat()
        }
        layoutParams?.let {
            it.width = frame.width
            layoutParams = it
        }
    }

    /** Header heights move the items: the scroll follows, so the focused item stays where it was. */
    private fun keepAnchorInPlace() {
        val item = anchor?.takeIf { it.isLaidOut } ?: return
        val top = item.top - scroll.scrollY
        scroll.doOnPreDraw { scroll.scrollBy(0, item.top - scroll.scrollY - top) }
    }

    override fun onDetachedFromWindow() {
        viewTreeObserver.removeOnGlobalFocusChangeListener(focusListener)
        railAnimator?.cancel()
        badgeAnimator?.cancel()
        super.onDetachedFromWindow()
    }
}
