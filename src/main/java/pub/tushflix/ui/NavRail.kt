package pub.tushflix.ui

import android.animation.ValueAnimator
import android.content.Context
import android.content.Intent
import android.util.AttributeSet
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewTreeObserver
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.core.content.ContextCompat
import pub.tushflix.R

/** Rail items in screen order; [activity] null = the current screen (Home). */
enum class NavTarget(
    @DrawableRes val icon: Int,
    @StringRes val label: Int,
    val activity: Class<*>?,
) {
    SEARCH(R.drawable.ic_nav_search, R.string.search_title, SearchActivity::class.java),
    HOME(R.drawable.ic_nav_home, R.string.nav_home, null),
    WATCHING(R.drawable.ic_nav_watching, R.string.isee_title, ISeeActivity::class.java),
    HISTORY(R.drawable.ic_nav_history, R.string.history_title, HistoryActivity::class.java),
    BOOKMARKS(R.drawable.ic_nav_bookmarks, R.string.bookmarks_title, BookmarksActivity::class.java),
    COLLECTIONS(R.drawable.ic_nav_collections, R.string.collections_title, CollectionsActivity::class.java),
    TV(R.drawable.ic_nav_tv, R.string.tv_title, TVActivity::class.java),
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
    private var homePill: View? = null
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
        addSpacer()
        NavTarget.entries.forEach { addItem(it) }
        addSpacer()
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
        addView(View(context), LayoutParams(0, 0, 1f))
    }

    private fun addItem(target: NavTarget) {
        val item = LayoutInflater.from(context).inflate(R.layout.nav_item, this, false)
        val pill = item.findViewById<View>(R.id.nav_pill)
        val label = item.findViewById<TextView>(R.id.nav_label)
        item.findViewById<ImageView>(R.id.nav_icon).setImageResource(target.icon)
        label.setText(target.label)
        labels += label
        if (target == NavTarget.HOME) {
            homePill = pill
            item.findViewById<View>(R.id.nav_marker).visibility = View.VISIBLE
        }
        pill.setOnClickListener {
            val activity = target.activity ?: return@setOnClickListener
            context.startActivity(Intent(context, activity))
        }
        addView(item)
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
