package pub.tushflix.ui

import androidx.annotation.StringRes
import pub.tushflix.R
import pub.tushflix.model.Item

/**
 * Query of one catalog grid: [type] "" = all types, [genre] null = any. A non-null [shortcut] reads
 * `items/<shortcut>` instead of the items list; [genre] and [sort] do not apply then.
 */
data class CatalogSource(
    val type: String,
    val genre: String? = null,
    val sort: String? = SORT_CREATED,
    val shortcut: String? = null,
) {
    companion object {
        const val SORT_CREATED = "created-"
        const val SORT_UPDATED = "updated-"
    }
}

/** Tabs of the "new episodes" screen (spec 08-local-first L6.12): label and the serials of one type by update. */
val NEW_EPISODE_TABS: List<Pair<Int, CatalogSource>> = listOf(
    R.string.nav_serials to CatalogSource(type = "serial", sort = CatalogSource.SORT_UPDATED),
    R.string.nav_docuserials to CatalogSource(type = "docuserial", sort = CatalogSource.SORT_UPDATED),
    R.string.nav_tvshows to CatalogSource(type = "tvshow", sort = CatalogSource.SORT_UPDATED),
)

/** Tabs of the "newest" screen (spec 08-local-first L6.14): popular, fresh and hot movies as on the site. */
val NEWEST_TABS: List<Pair<Int, CatalogSource>> = listOf(
    R.string.nav_popular to CatalogSource(type = "movie", sort = null, shortcut = "popular"),
    R.string.nav_fresh to CatalogSource(type = "movie", sort = null, shortcut = "fresh"),
    R.string.nav_hot to CatalogSource(type = "movie", sort = null, shortcut = "hot"),
)

/** Tab sets of [CatalogActivity] by the value of its tab-set extra. */
val TAB_SETS: Map<String, List<Pair<Int, CatalogSource>>> = mapOf(
    "new_episodes" to NEW_EPISODE_TABS,
    "newest" to NEWEST_TABS,
)

/** One row of the rail: a section header or a target. */
sealed interface RailRow {
    data class Header(@StringRes val label: Int) : RailRow
    data class Entry(val target: NavTarget) : RailRow
}

/** Rail rows in screen order: 2 top items, then each section (header + its items), then 2 bottom items. */
fun railRows(): List<RailRow> = buildList {
    add(RailRow.Entry(NavTarget.SEARCH))
    add(RailRow.Entry(NavTarget.HOME))
    NavSection.entries.forEach { section ->
        add(RailRow.Header(section.header))
        NavTarget.entries.filter { it.section == section }.forEach { add(RailRow.Entry(it)) }
    }
    add(RailRow.Entry(NavTarget.FILTER))
    add(RailRow.Entry(NavTarget.SETTINGS))
}

/** Sum of the `new` episode counters; a missing counter counts as 0. */
fun newEpisodesTotal(items: List<Item>): Int = items.sumOf { (it.newItem ?: 0).coerceAtLeast(0) }

/** Items that carry new episodes, in source order. */
fun withNewEpisodes(items: List<Item>): List<Item> = items.filter { (it.newItem ?: 0) > 0 }

/** The "+N" card badge; null when the item has no new episode. */
fun newEpisodesBadge(count: Int?): String? = count?.takeIf { it > 0 }?.let { "+$it" }

/** Badge of the watching item: pill with the sum when expanded, dot on the icon when collapsed, nothing at 0. */
data class BadgeState(val pillVisible: Boolean, val dotVisible: Boolean, val text: String)

fun badgeState(count: Int, expanded: Boolean): BadgeState {
    val shown = count > 0
    return BadgeState(
        pillVisible = shown && expanded,
        dotVisible = shown && !expanded,
        text = if (shown) count.toString() else "",
    )
}

/** Items kept ahead of the focus: the next page loads when the focus is within the last 2 grid rows (6 columns). */
const val CATALOG_PREFETCH_ITEMS = 12

/**
 * True when the next page must load: the focus is within [CATALOG_PREFETCH_ITEMS] of the end,
 * and [loadedPage] is below [totalPages] (null total = unknown, keep loading until an empty page).
 */
fun shouldLoadNextPage(focusedIndex: Int, itemCount: Int, loadedPage: Int, totalPages: Int?): Boolean {
    if (focusedIndex < 0 || itemCount <= 0) return false
    if (totalPages != null && loadedPage >= totalPages) return false
    return focusedIndex >= itemCount - CATALOG_PREFETCH_ITEMS
}
