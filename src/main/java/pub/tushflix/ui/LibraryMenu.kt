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

/** Order of the movable rail items (spec 07 W6.7): the targets of each section, top to bottom. */
data class RailOrder(val library: List<NavTarget>, val more: List<NavTarget>)

private fun defaultOf(section: NavSection): List<NavTarget> = NavTarget.entries.filter { it.section == section }

/** Default order (W6.1): enum order inside each section. */
fun defaultRailOrder(): RailOrder = RailOrder(defaultOf(NavSection.LIBRARY), defaultOf(NavSection.MORE))

/**
 * Order from the stored names per section. Unknown names, fixed targets and duplicates are dropped;
 * a movable target missing from the stored lists is appended to its default section. Null = default.
 */
fun resolveRailOrder(stored: Map<NavSection, List<String>>?): RailOrder {
    if (stored == null) return defaultRailOrder()
    val seen = mutableSetOf<NavTarget>()
    fun pick(section: NavSection): MutableList<NavTarget> = stored[section].orEmpty().mapNotNull { name ->
        NavTarget.entries.firstOrNull { it.name == name && it.section != null }?.takeIf { seen.add(it) }
    }.toMutableList()
    val library = pick(NavSection.LIBRARY)
    val more = pick(NavSection.MORE)
    NavTarget.entries.filter { it.section != null && it !in seen }.forEach {
        (if (it.section == NavSection.LIBRARY) library else more) += it
    }
    return RailOrder(library, more)
}

/**
 * Moves [target] one slot. Crossing the section border: the last LIBRARY slot down = first MORE slot,
 * the first MORE slot up = last LIBRARY slot. The top and the bottom of the rail stay put (no-op).
 */
fun moveInRail(order: RailOrder, target: NavTarget, up: Boolean): RailOrder {
    val inLibrary = target in order.library
    val list = (if (inLibrary) order.library else order.more).toMutableList()
    val at = list.indexOf(target)
    if (at < 0) return order
    val to = if (up) at - 1 else at + 1
    if (to in list.indices) {
        list[to] = list[at].also { list[at] = list[to] }
        return if (inLibrary) order.copy(library = list) else order.copy(more = list)
    }
    return when {
        inLibrary && !up -> RailOrder(order.library - target, listOf(target) + order.more)
        !inLibrary && up -> RailOrder(order.library + target, order.more - target)
        else -> order
    }
}

/** Rail rows in screen order: 2 top items, then each section (header + its items), then 2 bottom items. */
fun railRows(order: RailOrder = defaultRailOrder()): List<RailRow> = buildList {
    add(RailRow.Entry(NavTarget.SEARCH))
    add(RailRow.Entry(NavTarget.HOME))
    add(RailRow.Header(NavSection.LIBRARY.header))
    order.library.forEach { add(RailRow.Entry(it)) }
    add(RailRow.Header(NavSection.MORE.header))
    order.more.forEach { add(RailRow.Entry(it)) }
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
