package pub.tushflix.ui

import org.junit.Assert.assertEquals
import org.junit.Test
import pub.tushflix.model.Episode
import pub.tushflix.model.Season
import pub.tushflix.ui.components.sectionScrollOffset

class ItemSectionsTest {

    private val episode = Episode(id = 1)

    private fun keys(seasons: List<Season>?, videos: List<Episode>?, similar: Boolean): List<String> =
        itemSections(seasons, videos, similar, detailKnown = true).map { it.key }

    @Test
    fun sectionsWaitForTheItemDetail() {
        val seasons = listOf(Season(number = 1, episodes = listOf(episode)))
        // Similar arrived first: nothing is shown until the detail is known.
        assertEquals(emptyList<ItemSection>(), itemSections(null, null, hasSimilar = true, detailKnown = false))
        assertEquals(listOf("season:1", "similar"), keys(seasons, null, true))
        // Detail failed: similar alone.
        assertEquals(listOf("similar"), keys(null, null, true))
    }

    @Test
    fun sectionOrder() {
        val seasons = listOf(
            Season(number = 1, episodes = listOf(episode)),
            Season(number = 2, episodes = emptyList()),
            Season(number = 3, episodes = listOf(episode)),
        )
        // Last season first, the empty one skipped, similar last; videos of a serial add nothing.
        assertEquals(listOf("season:3", "season:1", "similar"), keys(seasons, listOf(episode, episode), true))
        // Several videos without seasons: one section.
        assertEquals(listOf("videos", "similar"), keys(emptyList(), listOf(episode, episode), true))
        // A film with one video: similar only, or nothing.
        assertEquals(listOf("similar"), keys(null, listOf(episode), true))
        assertEquals(emptyList<String>(), keys(null, null, false))
    }

    @Test
    fun startEpisodePerSeason() {
        assertEquals(0, startEpisodeIndex(listOf(false, false, false)))
        assertEquals(2, startEpisodeIndex(listOf(true, true, false)))
        // A gap: the one after the last watched.
        assertEquals(3, startEpisodeIndex(listOf(true, false, true, false)))
        assertEquals(2, startEpisodeIndex(listOf(true, true, true)))
        assertEquals(0, startEpisodeIndex(emptyList()))
    }

    @Test
    fun sectionOffsets() {
        // Page 468 high, sections of 183, content bottom padding 12, viewport 540, margin 12.
        val content = 468 + 3 * 183 + 12
        // First section with more below it: header at the margin.
        assertEquals(456, sectionScrollOffset(468, 12, 468 + 4 * 183 + 12, 540))
        // Middle and last: clamped to the end of the content.
        assertEquals(489, sectionScrollOffset(651, 12, content, 540))
        assertEquals(489, sectionScrollOffset(834, 12, content, 540))
        // Content shorter than the viewport does not scroll.
        assertEquals(0, sectionScrollOffset(468, 12, 500, 540))
    }

    @Test
    fun onlySectionsNearTheScreenAreBound() {
        val tops = List(30) { 468 + it * 183 }
        val heights = List(30) { 183 }
        // At rest the first one peeks: it and its neighbour.
        assertEquals(0..1, boundSections(tops, heights, 0, 540))
        // Section 10 near the top: 9 still shows its bottom 12, 11 and 12 follow; one more on each side.
        assertEquals(8..13,boundSections(tops, heights, tops[10] - 12, 540))
        assertEquals(IntRange.EMPTY, boundSections(emptyList(), emptyList(), 0, 540))
    }
}
