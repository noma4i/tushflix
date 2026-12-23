package pub.tushflix.ui

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pub.tushflix.R
import pub.tushflix.data.HiddenContent
import pub.tushflix.data.HiddenSwitch
import pub.tushflix.data.rowValues
import pub.tushflix.model.Item

class LibraryMenuTest {

    private fun labelsOf(rows: List<RailRow>): List<Int> = rows.map {
        when (it) {
            is RailRow.Header -> it.label
            is RailRow.Entry -> it.target.label
        }
    }

    @Test
    fun railOrderHasTwoHeadersAndTheSpecOrder() {
        val rows = railRows()
        assertEquals(
            listOf(
                R.string.search_title, R.string.nav_home, R.string.history_title,
                R.string.nav_section_library,
                R.string.nav_new, R.string.nav_movies, R.string.nav_serials, R.string.nav_anime,
                R.string.nav_concerts, R.string.nav_documovies, R.string.nav_docuserials,
                R.string.nav_tvshows, R.string.nav_sport,
                R.string.nav_section_more,
                R.string.nav_watching, R.string.bookmarks_title,
                R.string.nav_new_episodes, R.string.collections_title,
                R.string.filter_title, R.string.settings_title,
            ),
            labelsOf(rows),
        )
        assertEquals(2, rows.count { it is RailRow.Header })
    }

    @Test
    fun headersSitBeforeTheirBlocks() {
        val rows = railRows()
        val libraryAt = rows.indexOf(RailRow.Header(R.string.nav_section_library))
        val moreAt = rows.indexOf(RailRow.Header(R.string.nav_section_more))
        assertEquals(RailRow.Entry(NavTarget.HISTORY), rows[libraryAt - 1])
        assertEquals(RailRow.Entry(NavTarget.NEWEST), rows[libraryAt + 1])
        assertEquals(RailRow.Entry(NavTarget.SPORT), rows[moreAt - 1])
        assertEquals(RailRow.Entry(NavTarget.WATCHING), rows[moreAt + 1])
        assertEquals(RailRow.Entry(NavTarget.SETTINGS), rows.last())
    }

    @Test
    fun remoteItemLeadsTheRailOnlyWhileTheRemoteIsOn() {
        val order = moveInRail(defaultRailOrder(), NavTarget.SPORT, up = false)
        val off = railRows(order, remote = false)
        val on = railRows(order, remote = true)
        assertEquals(
            listOf(NavTarget.REMOTE, NavTarget.SEARCH, NavTarget.HOME).map { RailRow.Entry(it) },
            on.take(3),
        )
        assertEquals(off, on.drop(1))
        assertFalse(RailRow.Entry(NavTarget.REMOTE) in off)
    }

    @Test
    fun hiddenTargetsLeaveTheRailAndReturnToTheirPlaces() {
        val order = moveInRail(defaultRailOrder(), NavTarget.ANIME, up = true)
        val hidden = hiddenRailTargets(
            HiddenContent(setOf(HiddenSwitch.ANIME, HiddenSwitch.CONCERTS, HiddenSwitch.DOCUMENTARY, HiddenSwitch.TV_SHOWS)),
        )
        val gone = listOf(
            NavTarget.ANIME, NavTarget.CONCERTS, NavTarget.DOCUMOVIES, NavTarget.DOCUSERIALS, NavTarget.TVSHOWS,
        )
        assertEquals(gone.toSet(), hidden)
        val all = railRows(order)
        assertEquals(all - gone.map { RailRow.Entry(it) }.toSet(), railRows(order, hidden = hidden))
        assertEquals(all, railRows(order, hidden = hiddenRailTargets(HiddenContent())))
    }

    @Test
    fun tabsOfHiddenSourcesAreNotShown() {
        val serials = R.string.nav_serials
        val docu = R.string.nav_docuserials
        val tv = R.string.nav_tvshows
        val cases = listOf(
            emptySet<HiddenSwitch>() to listOf(serials, docu, tv),
            setOf(HiddenSwitch.DOCUMENTARY) to listOf(serials, tv),
            setOf(HiddenSwitch.TV_SHOWS) to listOf(serials, docu),
            setOf(HiddenSwitch.DOCUMENTARY, HiddenSwitch.TV_SHOWS) to listOf(serials),
        )
        cases.forEach { (on, labels) ->
            assertEquals("$on", labels, visibleTabs(NEW_EPISODE_TABS, HiddenContent(on)).map { it.first })
        }
        assertEquals(NEWEST_TABS, visibleTabs(NEWEST_TABS, HiddenContent(HiddenSwitch.entries.toSet())))
    }

    @Test
    fun edgeKeysOfHomeRowsStay() {
        val up = KeyEvent.KEYCODE_DPAD_UP
        val down = KeyEvent.KEYCODE_DPAD_DOWN
        val left = KeyEvent.KEYCODE_DPAD_LEFT
        // first, middle, last, only row: (onFirstRow, onLastRow) to stays for (UP, DOWN, LEFT)
        val cases = listOf(
            (true to false) to listOf(true, false, false),
            (false to false) to listOf(false, false, false),
            (false to true) to listOf(false, true, false),
            (true to true) to listOf(true, true, false),
        )
        cases.forEach { (row, stays) ->
            val (first, last) = row
            assertEquals("$row", stays, listOf(up, down, left).map { homeKeyStays(it, first, last) })
        }
    }

    @Test
    fun sportOpensTheChannelsScreenNotTheCatalog() {
        assertEquals(TVActivity::class.java, NavTarget.SPORT.activity)
        assertNull(NavTarget.SPORT.source)
    }

    @Test
    fun sourceParamsFollowTheSpecTable() {
        val created = CatalogSource.SORT_CREATED
        assertEquals(NEWEST_TABS.first().second, NavTarget.NEWEST.source)
        assertEquals(CatalogSource(type = "movie", sort = created), NavTarget.MOVIES.source)
        assertEquals(CatalogSource(type = "serial", sort = created), NavTarget.SERIALS.source)
        assertEquals(CatalogSource(type = "", genre = "25", sort = created), NavTarget.ANIME.source)
        assertEquals(CatalogSource(type = "concert", sort = created), NavTarget.CONCERTS.source)
        assertEquals(CatalogSource(type = "documovie", sort = created), NavTarget.DOCUMOVIES.source)
        assertEquals(CatalogSource(type = "docuserial", sort = created), NavTarget.DOCUSERIALS.source)
        assertEquals(CatalogSource(type = "tvshow", sort = created), NavTarget.TVSHOWS.source)
    }

    @Test
    fun newEpisodeTabsAreSerialDocuserialTvshowByUpdate() {
        assertEquals(
            listOf(R.string.nav_serials, R.string.nav_docuserials, R.string.nav_tvshows),
            NEW_EPISODE_TABS.map { it.first },
        )
        assertEquals(listOf("serial", "docuserial", "tvshow"), NEW_EPISODE_TABS.map { it.second.type })
        assertTrue(NEW_EPISODE_TABS.all { it.second.sort == "updated-" })
        assertEquals(NEW_EPISODE_TABS.first().second, NavTarget.NEW_EPISODES.source)
    }

    @Test
    fun newestTabsArePopularFreshHotMovies() {
        assertEquals(listOf(R.string.nav_popular, R.string.nav_fresh, R.string.nav_hot), NEWEST_TABS.map { it.first })
        assertEquals(listOf("popular", "fresh", "hot"), NEWEST_TABS.map { it.second.shortcut })
        assertTrue(NEWEST_TABS.all { it.second.type == "movie" })
    }

    @Test
    fun onlyCatalogEntriesCarryASource() {
        NavTarget.entries.forEach { target ->
            assertEquals(target.name, target.activity == CatalogActivity::class.java, target.source != null)
        }
    }

    @Test
    fun badgeSumTreatsMissingCounterAsZero() {
        val items = listOf(Item(id = 1, newItem = 3), Item(id = 2, newItem = null), Item(id = 3, newItem = 108))
        assertEquals(111, newEpisodesTotal(items))
        assertEquals(0, newEpisodesTotal(emptyList()))
        assertEquals(0, newEpisodesTotal(listOf(Item(id = 4, newItem = null), Item(id = 5, newItem = 0))))
    }

    @Test
    fun watchingModeKeepsOnlyItemsWithNewEpisodes() {
        val items = listOf(Item(id = 1, newItem = 2), Item(id = 2, newItem = 0), Item(id = 3, newItem = null), Item(id = 4, newItem = 1))
        assertEquals(listOf(1, 4), withNewEpisodes(items).map { it.id })
        assertEquals("+2", newEpisodesBadge(2))
        assertNull(newEpisodesBadge(0))
        assertNull(newEpisodesBadge(null))
    }

    @Test
    fun nextPageLoadsWithinTheLastTwoRows() {
        assertFalse(shouldLoadNextPage(focusedIndex = 37, itemCount = 50, loadedPage = 1, totalPages = 5))
        assertTrue(shouldLoadNextPage(focusedIndex = 38, itemCount = 50, loadedPage = 1, totalPages = 5))
        assertTrue(shouldLoadNextPage(focusedIndex = 49, itemCount = 50, loadedPage = 1, totalPages = 5))
    }

    @Test
    fun nextPageStopsAtTheTotalAndIgnoresNoFocus() {
        assertFalse(shouldLoadNextPage(focusedIndex = 49, itemCount = 50, loadedPage = 5, totalPages = 5))
        assertTrue(shouldLoadNextPage(focusedIndex = 49, itemCount = 50, loadedPage = 1, totalPages = null))
        assertFalse(shouldLoadNextPage(focusedIndex = -1, itemCount = 50, loadedPage = 1, totalPages = 5))
        assertFalse(shouldLoadNextPage(focusedIndex = 0, itemCount = 0, loadedPage = 0, totalPages = 5))
    }

    private fun fill(
        hideAnime: Boolean = true,
        shown: Int = 0,
        extra: Int = 0,
        page: Int = 1,
        total: Int? = null,
        exhausted: Boolean = false,
        nearEnd: Boolean = false,
    ) = shouldFillGap(hideAnime, shown, extra, page, total, exhausted, nearEnd)

    @Test
    fun fillDecision() {
        assertEquals(24, FILL_MIN_CARDS)
        assertEquals(10, FILL_MAX_EXTRA_PAGES)
        assertTrue(fill())
        assertFalse(fill(hideAnime = false, nearEnd = true))
        assertTrue(fill(shown = 23))
        assertFalse(fill(shown = 24))
        assertTrue(fill(shown = 24, nearEnd = true))
        assertTrue(fill(extra = 9))
        assertFalse(fill(extra = 10))
        assertFalse(fill(shown = 30, extra = 10, nearEnd = true))
        assertFalse(fill(page = 5, total = 5))
        assertTrue(fill(page = 4, total = 5))
        assertFalse(fill(exhausted = true))
    }

    @Test
    fun pagesOfOnlyAnimeEndTheRunAfterTenPages() {
        for (nearEnd in listOf(false, true)) {
            var extra = 0
            while (extra <= 100 && fill(extra = extra, page = 1 + extra, nearEnd = nearEnd)) extra++
            assertEquals(10, extra)
        }
    }

    @Test
    fun rowValuesDecideEachRowOnceAndDropGoneKeys() {
        val decided = mutableListOf<String>()
        val decide = { row: String -> decided.add(row); row.startsWith("a") }
        val first = rowValues(listOf("a1", "b1"), { it }, emptyMap(), decide)
        assertEquals(mapOf<Any, Boolean>("a1" to true, "b1" to false), first)
        decided.clear()
        val second = rowValues(listOf("b1", "a2"), { it }, first, decide)
        assertEquals(mapOf<Any, Boolean>("b1" to false, "a2" to true), second)
        assertEquals(listOf("a2"), decided)
    }
}
