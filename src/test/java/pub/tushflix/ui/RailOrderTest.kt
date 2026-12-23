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
    private val more = listOf(WATCHING, BOOKMARKS, NEW_EPISODES, COLLECTIONS)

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
        assertEquals(listOf(WATCHING, BOOKMARKS, NEW_EPISODES, COLLECTIONS), order.more)
    }

    @Test
    fun resolveDropsHistoryStoredInEitherSection() {
        listOf(NavSection.LIBRARY, NavSection.MORE).forEach { section ->
            val names = mapOf(
                NavSection.LIBRARY to library.reversed().map { it.name },
                NavSection.MORE to more.reversed().map { it.name },
            )
            val stored = names + (section to listOf("HISTORY") + names.getValue(section))
            assertEquals(RailOrder(library.reversed(), more.reversed()), resolveRailOrder(stored))
        }
    }

    @Test
    fun historyCannotBeMoved() {
        val order = defaultRailOrder()
        assertEquals(order, moveInRail(order, HISTORY, up = true))
        assertEquals(order, moveInRail(order, HISTORY, up = false))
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
        assertEquals(listOf(WATCHING, NEW_EPISODES, BOOKMARKS) + more.drop(3), moveInRail(order, BOOKMARKS, up = false).more)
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
    fun aMoveGoesPastHiddenNeighbours() {
        val hidden = setOf(ANIME, CONCERTS, TVSHOWS)
        val order = defaultRailOrder()
        val up = moveInRail(order, DOCUMOVIES, up = true, hidden = hidden)
        assertEquals(
            listOf(NEWEST, MOVIES, DOCUMOVIES, SERIALS, ANIME, CONCERTS, DOCUSERIALS, TVSHOWS, SPORT),
            up.library,
        )
        val down = moveInRail(order, SERIALS, up = false, hidden = hidden)
        assertEquals(
            listOf(NEWEST, MOVIES, ANIME, CONCERTS, DOCUMOVIES, SERIALS, DOCUSERIALS, TVSHOWS, SPORT),
            down.library,
        )
        // Only a hidden item below in the section: the next shown slot is across the border.
        val across = moveInRail(order, TVSHOWS, up = false, hidden = setOf(SPORT))
        assertEquals(library - TVSHOWS, across.library)
        assertEquals(listOf(TVSHOWS) + more, across.more)
        // A hidden item at the head of MORE does not hold the way back.
        val parked = RailOrder(library - ANIME, listOf(ANIME) + more)
        val back = moveInRail(parked, WATCHING, up = true, hidden = hidden)
        assertEquals(library - ANIME + WATCHING, back.library)
        assertEquals(listOf(ANIME) + more - WATCHING, back.more)
        // Nothing shown above: the top of the rail stays put.
        assertEquals(order, moveInRail(order, MOVIES, up = true, hidden = setOf(NEWEST)))
    }

    @Test
    fun railRowsKeepFixedItemsAndHeaders() {
        val order = moveInRail(defaultRailOrder(), SPORT, up = false)
        listOf(false, true).forEach { remote ->
            val all = railRows(order, remote)
            if (remote) assertEquals(RailRow.Entry(NavTarget.REMOTE), all.first())
            val rows = if (remote) all.drop(1) else all
            assertEquals(RailRow.Entry(NavTarget.SEARCH), rows[0])
            assertEquals(RailRow.Entry(NavTarget.HOME), rows[1])
            assertEquals(RailRow.Entry(HISTORY), rows[2])
            assertEquals(RailRow.Header(NavSection.LIBRARY.header), rows[3])
            val moreAt = rows.indexOf(RailRow.Header(NavSection.MORE.header))
            assertEquals(RailRow.Entry(NEWEST), rows[4])
            assertEquals(RailRow.Entry(TVSHOWS), rows[moreAt - 1])
            assertEquals(RailRow.Entry(SPORT), rows[moreAt + 1])
            assertEquals(RailRow.Entry(NavTarget.FILTER), rows[rows.size - 2])
            assertEquals(RailRow.Entry(NavTarget.SETTINGS), rows.last())
            assertEquals(3 + 1 + 8 + 1 + 5 + 2, rows.size)
        }
    }
}
