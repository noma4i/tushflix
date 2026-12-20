package pub.tushflix.ui

import org.junit.Assert.assertEquals
import org.junit.Test
import pub.tushflix.ui.NavTarget.ANIME
import pub.tushflix.ui.NavTarget.BOOKMARKS
import pub.tushflix.ui.NavTarget.COLLECTIONS
import pub.tushflix.ui.NavTarget.CONCERTS
import pub.tushflix.ui.NavTarget.DOCUMOVIES
import pub.tushflix.ui.NavTarget.DOCUSERIALS
import pub.tushflix.ui.NavTarget.HISTORY
import pub.tushflix.ui.NavTarget.MOVIES
import pub.tushflix.ui.NavTarget.NEWEST
import pub.tushflix.ui.NavTarget.NEW_EPISODES
import pub.tushflix.ui.NavTarget.SERIALS
import pub.tushflix.ui.NavTarget.SPORT
import pub.tushflix.ui.NavTarget.TVSHOWS
import pub.tushflix.ui.NavTarget.WATCHING

class RailOrderTest {

    private val library = listOf(NEWEST, MOVIES, SERIALS, ANIME, CONCERTS, DOCUMOVIES, DOCUSERIALS, TVSHOWS, SPORT)
    private val more = listOf(WATCHING, BOOKMARKS, HISTORY, NEW_EPISODES, COLLECTIONS)

    @Test
    fun resolveNullIsTheSpecOrder() {
        assertEquals(RailOrder(library, more), resolveRailOrder(null))
        assertEquals(RailOrder(library, more), defaultRailOrder())
    }

    @Test
    fun resolveDropsUnknownFixedAndDuplicateNamesAndAppendsMissing() {
        val stored = mapOf(
            NavSection.LIBRARY to listOf("SPORT", "NOPE", "HOME", "MOVIES", "SPORT"),
            NavSection.MORE to listOf("HISTORY", "MOVIES", "WATCHING"),
        )
        val order = resolveRailOrder(stored)
        assertEquals(
            listOf(SPORT, MOVIES, NEWEST, SERIALS, ANIME, CONCERTS, DOCUMOVIES, DOCUSERIALS, TVSHOWS),
            order.library,
        )
        assertEquals(listOf(HISTORY, WATCHING, BOOKMARKS, NEW_EPISODES, COLLECTIONS), order.more)
    }

    @Test
    fun resolveKeepsATargetMovedAcrossSections() {
        val stored = mapOf(
            NavSection.LIBRARY to library.map { it.name } + "BOOKMARKS",
            NavSection.MORE to more.map { it.name },
        )
        val order = resolveRailOrder(stored)
        assertEquals(library + BOOKMARKS, order.library)
        assertEquals(more - BOOKMARKS, order.more)
    }

    @Test
    fun moveInsideASection() {
        val order = defaultRailOrder()
        assertEquals(listOf(MOVIES, NEWEST) + library.drop(2), moveInRail(order, MOVIES, up = true).library)
        assertEquals(listOf(NEWEST, SERIALS, MOVIES) + library.drop(3), moveInRail(order, MOVIES, up = false).library)
        assertEquals(listOf(BOOKMARKS, WATCHING) + more.drop(2), moveInRail(order, BOOKMARKS, up = true).more)
        assertEquals(listOf(WATCHING, HISTORY, BOOKMARKS) + more.drop(3), moveInRail(order, BOOKMARKS, up = false).more)
    }

    @Test
    fun moveCrossesTheSectionBorderBothWays() {
        val order = defaultRailOrder()
        val down = moveInRail(order, SPORT, up = false)
        assertEquals(library - SPORT, down.library)
        assertEquals(listOf(SPORT) + more, down.more)
        val up = moveInRail(order, WATCHING, up = true)
        assertEquals(library + WATCHING, up.library)
        assertEquals(more - WATCHING, up.more)
    }

    @Test
    fun moveAtBothEndsIsNoOp() {
        val order = defaultRailOrder()
        assertEquals(order, moveInRail(order, NEWEST, up = true))
        assertEquals(order, moveInRail(order, COLLECTIONS, up = false))
    }

    @Test
    fun moveThereAndBackRestoresTheOrder() {
        val order = defaultRailOrder()
        val moved = moveInRail(moveInRail(order, SPORT, up = false), SPORT, up = true)
        assertEquals(order, moved)
    }

    @Test
    fun railRowsKeepFixedItemsAndHeaders() {
        val order = moveInRail(defaultRailOrder(), SPORT, up = false)
        val rows = railRows(order)
        assertEquals(RailRow.Entry(NavTarget.SEARCH), rows[0])
        assertEquals(RailRow.Entry(NavTarget.HOME), rows[1])
        assertEquals(RailRow.Header(NavSection.LIBRARY.header), rows[2])
        val moreAt = rows.indexOf(RailRow.Header(NavSection.MORE.header))
        assertEquals(RailRow.Entry(NEWEST), rows[3])
        assertEquals(RailRow.Entry(TVSHOWS), rows[moreAt - 1])
        assertEquals(RailRow.Entry(SPORT), rows[moreAt + 1])
        assertEquals(RailRow.Entry(NavTarget.FILTER), rows[rows.size - 2])
        assertEquals(RailRow.Entry(NavTarget.SETTINGS), rows.last())
        assertEquals(2 + 1 + 8 + 1 + 6 + 2, rows.size)
    }
}
