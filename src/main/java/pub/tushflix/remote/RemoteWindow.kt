package pub.tushflix.remote

import pub.tushflix.model.Item

internal const val PAGE_SIZE = 24

/**
 * Page [page] of [PAGE_SIZE] cards over server pages of another size. [first] is server page 1;
 * [next] loads server page N and says whether one more follows. Without [next] [first] is everything.
 * [hides] drops cards of the cut page only: offsets count the server cards, so a page can be short or
 * empty while "more" stays.
 */
internal suspend fun window(
    page: Int,
    first: List<Item>,
    hides: (Item) -> Boolean = { false },
    next: (suspend (Int) -> Pair<List<Item>, Boolean>)? = null,
): ItemPage {
    val size = first.size
    if (size == 0) return ItemPage(emptyList(), more = false)
    val offset = (page - 1) * PAGE_SIZE
    var server = if (next == null) 1 else offset / size + 1
    var follows = next != null
    val buffer = ArrayList<Item>()
    if (server == 1) {
        buffer += first
    } else if (next != null) {
        val loaded = next(server)
        buffer += loaded.first
        follows = loaded.second
    }
    val skip = offset - (server - 1) * size
    while (next != null && follows && buffer.size <= skip + PAGE_SIZE) {
        val loaded = next(++server)
        buffer += loaded.first
        follows = loaded.second && loaded.first.isNotEmpty()
    }
    return ItemPage(
        items = buffer.drop(skip).take(PAGE_SIZE).filter { (it.id ?: 0) > 0 && !hides(it) }.map { itemCard(it) },
        more = follows || buffer.size > skip + PAGE_SIZE,
    )
}
