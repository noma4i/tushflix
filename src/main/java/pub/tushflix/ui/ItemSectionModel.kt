package pub.tushflix.ui

import pub.tushflix.model.Episode
import pub.tushflix.model.Season

internal enum class SectionKind { SEASON, VIDEOS, SIMILAR }

/** One section below page 1 of the item screen. [season] is the season number, [episodes] is empty for similar. */
internal data class ItemSection(
    val key: String,
    val kind: SectionKind,
    val season: Int = 0,
    val episodes: List<Episode> = emptyList(),
)

/**
 * Sections of the item screen (R3.6): one per season that has episodes, last season first; without
 * seasons, several videos make one section; similar items are always last. No section before
 * [detailKnown] (the item detail arrived or its load failed): seasons never land above a shown row.
 */
internal fun itemSections(
    seasons: List<Season>?,
    videos: List<Episode>?,
    hasSimilar: Boolean,
    detailKnown: Boolean,
): List<ItemSection> {
    if (!detailKnown) return emptyList()
    val result = mutableListOf<ItemSection>()
    if (!seasons.isNullOrEmpty()) {
        seasons.mapIndexed { index, season ->
            val number = season.number ?: (index + 1)
            ItemSection("season:$number", SectionKind.SEASON, number, season.episodes.orEmpty())
        }.filterTo(result) { it.episodes.isNotEmpty() }
        result.reverse()
    } else if (videos != null && videos.size > 1) {
        result += ItemSection("videos", SectionKind.VIDEOS, episodes = videos)
    }
    if (hasSimilar) result += ItemSection("similar", SectionKind.SIMILAR)
    return result
}

/** Sections that hold cards: those in the viewport plus one on each side. Tops are in content coordinates. */
internal fun boundSections(tops: List<Int>, heights: List<Int>, scrollY: Int, viewport: Int): IntRange {
    val visible = tops.indices.filter { tops[it] < scrollY + viewport && tops[it] + heights[it] > scrollY }
    if (visible.isEmpty()) return IntRange.EMPTY
    return (visible.first() - 1).coerceAtLeast(0)..(visible.last() + 1).coerceAtMost(tops.lastIndex)
}
